#!/usr/bin/env bash
# 사용: ./round.sh <none|redisson> <라벨>  앱을 그 모드로 다시 띄우고 예열(100/s 20초) 뒤 본 측정을 한다.
set -euo pipefail
cd "$(dirname "$0")"
MODE=$1; LABEL=$2
LOCK_MODE=$MODE docker compose -f compose.yml up -d --force-recreate app >/dev/null 2>&1
for i in $(seq 1 90); do
  curl -fs http://127.0.0.1:38082/actuator/health >/dev/null 2>&1 && break; sleep 1
done

./run.sh "$LABEL-warmup" 100,400,800 10 >/dev/null
docker stats --no-stream --format '{{.Name}} {{.CPUPerc}}' > "results/$LABEL-hoststats-before.txt"
./run.sh "$LABEL"
