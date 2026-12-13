#!/usr/bin/env bash
# 추가 확인 두 가지.
# 1) Redis 정지: 모드마다 Redis를 멈춘 채 100/s 20초, 다시 켜고 5초 뒤 100/s 20초.
# 2) UNIQUE(lottery_id, user_id)를 뺀 상태에서 모드마다 800/s 30초(같은 사용자 동시 2건 10%)를 돌려 중복 행을 센다.
set -euo pipefail
cd "$(dirname "$0")"
restart() {
  LOCK_MODE=$1 docker compose -f compose.yml up -d --force-recreate app >/dev/null 2>&1
  for i in $(seq 1 90); do curl -fs http://127.0.0.1:38082/actuator/health >/dev/null 2>&1 && break; sleep 1; done
  ./run.sh "extra-$1-warmup" 100,400,800 10 >/dev/null
}
for mode in none redisson; do
  restart "$mode"
  docker stop entrylock-redis-1 >/dev/null
  ./run.sh "redisdown-$mode" 100 20 || true
  docker start entrylock-redis-1 >/dev/null
  until docker exec entrylock-redis-1 redis-cli ping 2>/dev/null | grep -q PONG; do sleep 1; done
  sleep 5
  ./run.sh "redisback-$mode" 100 20 || true
done
MSYS_NO_PATHCONV=1 docker exec entrylock-postgres-1 psql -U test -d reservation -c \
  "ALTER TABLE lottery_entries DROP CONSTRAINT uq_lottery_entries_lottery_user"
for mode in none redisson; do
  restart "$mode"
  ./run.sh "nounique-$mode" 800 30
done
echo EXTRA_DONE
