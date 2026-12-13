#!/usr/bin/env bash
# 사용: ./run.sh <라벨> [RATES] [STAGE_SECONDS]
# 새 추첨을 만들고 k6를 같은 compose 네트워크에서 돌린 뒤, 요약 JSON과 DB 집계를 results/<라벨>.*에 남긴다.
set -euo pipefail
cd "$(dirname "$0")"
LABEL=$1; RATES=${2:-100,400,800}; STAGE_SECONDS=${3:-30}
psql() { MSYS_NO_PATHCONV=1 docker exec -i entrylock-postgres-1 psql -U test -d reservation -qtAX "$@"; }

LOTTERY_ID=$(psql <<'SQL'
WITH c AS (INSERT INTO concerts (title, version, created_at, updated_at) VALUES ('entry-lock-study', 0, now(), now()) RETURNING id),
v AS (INSERT INTO venues (name, created_at, updated_at) VALUES ('entry-lock-study', now(), now()) RETURNING id),
s AS (INSERT INTO schedules (concert_id, venue_id, starts_at, open_at, version, created_at, updated_at)
      SELECT c.id, v.id, now() + interval '30 day', now() + interval '10 day', 0, now(), now() FROM c, v RETURNING id)
INSERT INTO lotteries (schedule_id, source_grade, seat_count, waitlist_count, max_per_entry, entry_start_at, entry_end_at,
                       draw_at, seed, status, created_at, updated_at)
SELECT s.id, 'S', 100, 50, 2, now() - interval '1 hour', now() + interval '2 hour', now() + interval '3 hour',
       decode(repeat('00', 32), 'hex'), 'OPEN', now(), now() FROM s RETURNING id;
SQL
)
LOTTERY_ID=$(echo "$LOTTERY_ID" | tr -d '[:space:]')
docker exec entrylock-redis-1 redis-cli CONFIG RESETSTAT >/dev/null 2>&1 || true
echo "[$LABEL] lottery=$LOTTERY_ID rates=$RATES stage=${STAGE_SECONDS}s start=$(date -u +%FT%TZ)"

MSYS_NO_PATHCONV=1 docker run --rm --network entrylock_default -v "$(pwd -W 2>/dev/null || pwd)":/work -w /work \
  -e LOTTERY_ID="$LOTTERY_ID" -e RATES="$RATES" -e STAGE_SECONDS="$STAGE_SECONDS" \
  grafana/k6:1.0.0 run --quiet --summary-export "results/$LABEL-summary.json" entry-load.js \
  > "results/$LABEL-k6.log" 2>&1 || echo "k6 exit $?"

psql > "results/$LABEL-db.txt" <<SQL
SELECT 'rows', count(*) FROM lottery_entries WHERE lottery_id = $LOTTERY_ID;
SELECT 'distinct_users', count(DISTINCT user_id) FROM lottery_entries WHERE lottery_id = $LOTTERY_ID;
SELECT 'dup_users', count(*) FROM (SELECT user_id FROM lottery_entries WHERE lottery_id = $LOTTERY_ID
  GROUP BY user_id HAVING count(*) > 1) d;
SQL
docker exec entrylock-redis-1 redis-cli INFO commandstats | grep -E "^cmdstat_(eval|evalsha|publish)" | tr -d "" | sed "s/^/redis /" >> "results/$LABEL-db.txt" || true
echo "[$LABEL] end=$(date -u +%FT%TZ)"; cat "results/$LABEL-db.txt"
