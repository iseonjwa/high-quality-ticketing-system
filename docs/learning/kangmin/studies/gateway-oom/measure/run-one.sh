#!/usr/bin/env bash
# [측정 전용] E3 회차 하나. Gateway를 새로 만들고 → 수집기 시작 → 웜업 100/s 60초 → 본 측정 1000,0,2000,0,3000(각 상승 5초+30초).
# 사용: INFLIGHT_ENABLED=false|true [INFLIGHT_MAX=64] [AUTH_IGNORE_EXCEPTIONS='[]'] bash measure/run-one.sh <회차 이름> <SCHEDULE_ID>
set -uo pipefail
export MSYS_NO_PATHCONV=1
R=${1:?회차}; SID=${2:?SCHEDULE_ID}
ROOT=/c/Users/Ptah/IdeaProjects/hqts-gateway-oom; cd "$ROOT"
OUT=$ROOT/measure/raw/$R; mkdir -p "$OUT"
C="docker compose -p gwoom -f compose.yml -f measure/compose.gwoom.yml"
JDK=eclipse-temurin:21-jdk-alpine
log=$OUT/run.log
say() { echo "$(date -u +%H:%M:%S.%3N) $*" | tee -a "$log"; }
say "회차 $R INFLIGHT_ENABLED=${INFLIGHT_ENABLED:-true} INFLIGHT_MAX=${INFLIGHT_MAX:-64} AUTH_IGNORE=${AUTH_IGNORE_EXCEPTIONS:-기본} SID=$SID 커밋 $(git log --oneline -1)"
$C up -d --no-deps --force-recreate --wait gateway >> "$log" 2>&1 || { say "gateway 기동 실패"; exit 1; }
CID=$(docker inspect -f '{{.Id}}' gwoom-gateway-1)
say "gateway 컨테이너 $CID"
docker inspect gwoom-gateway-1 > "$OUT/inspect-before.json"
# Eureka 등록과 라우트 캐시가 잡히도록 기다린다
sleep 25
# 수집기 1: 1초 간격 cgroup(v1) 메모리 + VM 전체 CPU(/proc/stat). 컨테이너 재시작(OOM)에도 같은 경로라 끊기지 않는다
docker rm -f gwoom-cg >/dev/null 2>&1
docker run -d --name gwoom-cg --privileged -v /sys/fs/cgroup:/cg:ro alpine sh -c "
d=/cg/memory/docker/$CID
while :; do
  t=\$(date +%s%3N)
  u=\$(cat \$d/memory.usage_in_bytes 2>/dev/null); m=\$(cat \$d/memory.max_usage_in_bytes 2>/dev/null); f=\$(cat \$d/memory.failcnt 2>/dev/null)
  rss=\$(awk '\$1==\"total_rss\"{print \$2}' \$d/memory.stat 2>/dev/null); cache=\$(awk '\$1==\"total_cache\"{print \$2}' \$d/memory.stat 2>/dev/null)
  ok=\$(awk '\$1==\"oom_kill\"{print \$2}' \$d/memory.oom_control 2>/dev/null)
  cpu=\$(head -1 /proc/stat)
  echo \"\$t \$u \$m \$f \$rss \$cache \$ok | \$cpu\"
  sleep 1
done" > /dev/null
# 수집기 2: docker 이벤트(oom, die, start)
timeout 900 docker events --filter container=gwoom-gateway-1 --filter event=oom --filter event=die --filter event=start --filter event=kill \
  --format '{{.TimeNano}} {{.Action}} {{json .Actor.Attributes}}' > "$OUT/events.log" 2>&1 &
EV=$!
# 수집기 3: 10초 간격 NMT summary(JRE 이미지에 jcmd가 없어 같은 PID 공간에 붙은 JDK 컨테이너로 부른다)
( while :; do
    t=$(date +%s%3N)
    pid=$(docker exec gwoom-gateway-1 pidof java 2>/dev/null)
    uid=100:101
    echo "=== $t pid=$pid" >> "$OUT/nmt.log"
    [ -n "$pid" ] && MSYS_NO_PATHCONV=1 timeout 8 docker run --rm --pid container:gwoom-gateway-1 --user "$uid" -v gwoom_gwoom-jtmp:/tmp $JDK jcmd "$pid" VM.native_memory summary >> "$OUT/nmt.log" 2>&1
    sleep 8
  done ) &
NMT=$!
# 수집기 4: 5초 간격 Gateway 지표(차단기 상태·실패 원인·상한 거절·JVM 메모리)
( while :; do
    t=$(date +%s%3N)
    curl -s -m 3 http://127.0.0.1:28180/actuator/prometheus | grep -E '^(resilience4j_circuitbreaker_state\{.*auth-redis|resilience4j_circuitbreaker_calls_seconds_count\{.*auth-redis|resilience4j_circuitbreaker_not_permitted|gateway_auth_redis_failures_total|gateway_in_flight|resilience4j_bulkhead_available|jvm_memory_used_bytes|jvm_memory_committed_bytes|jvm_buffer_memory_used_bytes|jvm_threads_live|process_cpu_usage|reactor_netty_connection_provider|jvm_gc_pause_seconds_(count|sum))' | sed "s/^/$t /" >> "$OUT/prom.log"
    sleep 5
  done ) &
PR=$!
# 수집기 5: docker stats(발생기 k6, gateway, 전체)
( while :; do
    t=$(date +%s%3N)
    docker stats --no-stream --format '{{.Name}} {{.CPUPerc}} {{.MemUsage}}' | sed "s/^/$t /" >> "$OUT/stats.log"
  done ) &
ST=$!
export SKIP_ENTER=1 BASE_URL=http://gateway:8080 K6_DOCKER_NETWORK=gwoom_default SCHEDULE_ID=$SID USERS=${USERS:-10000} PRE_VUS=${PRE_VUS:-1000} MAX_VUS=${MAX_VUS:-6000}
say "웜업 100/s 60초"
STAGES=100 STAGE_SECONDS=60 K6_RAW_CSV=0 bash loadtest/k6/run.sh scenarios/g1-gateway-auth.js > "$OUT/k6-warm.txt" 2>&1; say "웜업 끝 exit=$?"
sleep 10
say "본 측정 시작 1000,0,2000,0,3000"
STAGES=1000,0,2000,0,3000 STAGE_SECONDS=30 bash loadtest/k6/run.sh scenarios/g1-gateway-auth.js > "$OUT/k6-measure.txt" 2>&1; say "본 측정 끝 exit=$?"
sleep 20
kill $NMT $PR $ST 2>/dev/null; kill $EV 2>/dev/null
docker logs gwoom-cg > "$OUT/cg.log" 2>&1; docker rm -f gwoom-cg >/dev/null
docker inspect gwoom-gateway-1 > "$OUT/inspect-after.json"
docker logs gwoom-gateway-1 > "$OUT/gateway.log" 2>&1
docker run --rm --privileged alpine dmesg 2>/dev/null | grep -iE 'oom|killed process|memory cgroup' > "$OUT/dmesg-oom.txt"
grep -h 'results/g1' "$OUT"/k6-*.txt >> "$log"
ls -t loadtest/k6/results/g1-gateway-auth-* | head -6 > "$OUT/k6-files.txt"
say "끝 RestartCount=$(docker inspect -f '{{.RestartCount}}' gwoom-gateway-1) OOMKilled=$(docker inspect -f '{{.State.OOMKilled}}' gwoom-gateway-1)"
