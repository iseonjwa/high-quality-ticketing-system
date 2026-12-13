"""[측정 전용, AI 작성] 실험 B: 공연 상세 캐시 3안(none, redis, local)을 같은 조건으로 번갈아 잰다.

사용(worktree 루트에서): python measure/run_b.py main | two | burst
부하는 팀 k6 시나리오 loadtest/k6/scenarios/b1d-concert-detail.js를 그대로 쓴다(Gateway 8280 경유).
"""
import csv
import datetime as dt
import json
import os
import re
import subprocess
import sys
import threading
import time
import urllib.request
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", line_buffering=True)
ROOT = Path(__file__).resolve().parent.parent
RAW = ROOT / "measure" / "raw"
K6_OUT = RAW / "k6"
ENV_FILE = ROOT.parent / "high-quality-ticketing-system" / ".env"
PROJECT = "cachechoice"
COMPOSE = ["docker", "compose", "-p", PROJECT, "--env-file", str(ENV_FILE),
           "-f", "compose.yml", "-f", "measure/compose.cachechoice.yml"]
PG = f"{PROJECT}-postgres-reservation-1"
REDIS = f"{PROJECT}-redis-1"
GATEWAY = f"{PROJECT}-gateway-1"
BASE = "http://127.0.0.1:8280"
RATE, DURATION, WARMUP, STABLE = 300, 60, 10, 20


def sh(args, env=None, stdin=None, check=True):
    p = subprocess.run(args, cwd=ROOT, env={**os.environ, **(env or {})}, input=stdin,
                       capture_output=True, text=True, encoding="utf-8", errors="replace")
    if check and p.returncode != 0:
        raise RuntimeError(f"{' '.join(args[:6])}... exit={p.returncode}\n{p.stderr[-3000:]}")
    return p.stdout


def psql(sql):
    return sh(["docker", "exec", "-i", PG, "sh", "-c",
               'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d reservation -qAt -F"|"'], stdin=sql).strip()


def app_names(n):
    ids = sh(COMPOSE + ["ps", "-q", "reservation-service"]).split()
    names = sorted(sh(["docker", "inspect", "-f", "{{.Name}}", i]).strip().lstrip("/") for i in ids)
    if len(names) != n:
        raise RuntimeError(f"reservation-service {len(names)}대 (기대 {n})")
    return names


def get(path):
    try:
        with urllib.request.urlopen(BASE + path, timeout=5) as r:
            return r.status, r.read().decode()
    except Exception as e:  # noqa: BLE001
        return getattr(e, "code", 0), ""


def seed():
    sh(COMPOSE + ["up", "-d", "--wait", "gateway", "reservation-service"], env={"CACHE_MODE": "local"})
    psql("CREATE EXTENSION IF NOT EXISTS pg_stat_statements;")
    found = psql("SELECT id FROM concerts WHERE title='캐시 측정 공연';")
    if found:
        return int(found.splitlines()[0])
    venue = psql("INSERT INTO venues (name, created_at, updated_at) VALUES ('캐시 측정 공연장', now(), now()) RETURNING id;")
    concert = psql("INSERT INTO concerts (title, description, version, created_at, updated_at) VALUES "
                   "('캐시 측정 공연', '캐시 선택 측정용 공연 설명', 0, now(), now()) RETURNING id;")
    for day in (10, 11, 12, 13, 14):
        psql("INSERT INTO schedules (concert_id, venue_id, starts_at, open_at, version, created_at, updated_at) VALUES "
             f"({concert}, {venue}, date_trunc('second', now()) + interval '{day} days', "
             "date_trunc('second', now()) + interval '1 day', 0, now(), now());")
    return int(concert)


def metrics(name):
    text = sh(["docker", "exec", name, "curl", "-fsS", "http://localhost:9080/actuator/prometheus"])
    out = {}
    for line in text.splitlines():
        if line.startswith("cachechoice_"):
            key, value = line.rsplit(" ", 1)
            out[key.split("{")[0]] = float(value)
        elif line.startswith("http_server_requests_seconds_count") and 'uri="/api/v1/concerts/{concertId}"' in line:
            out["http_detail_count"] = out.get("http_detail_count", 0) + float(line.rsplit(" ", 1)[1])
    return out


def recreate(mode, n, concert):
    sh(COMPOSE + ["up", "-d", "--wait", "--no-deps", "--force-recreate", "--scale", f"reservation-service={n}",
                  "reservation-service"], env={"CACHE_MODE": mode})
    names = app_names(n)
    for name in names:
        if f"concert.detail-cache.mode={mode}" not in sh(["docker", "logs", name]):
            raise RuntimeError(f"{name}: 기동 로그에서 mode={mode}를 확인하지 못함")
    # Gateway가 새 인스턴스로 넘어갈 때까지: STABLE초 동안 실패가 없고, 모든 인스턴스가 요청을 받아야 한다
    started, ok_since = time.time(), None
    while True:
        code, _ = get(f"/api/v1/concerts/{concert}")
        ok_since = (ok_since or time.time()) if code == 200 else None
        if ok_since and time.time() - ok_since >= STABLE:
            if n == 1 or all(metrics(x).get("http_detail_count", 0) > 0 for x in names):
                return names
        if time.time() - started > 240:
            raise RuntimeError("Gateway 경유 200이 안정되지 않음")
        time.sleep(0.2)


def k6(label, concert, seconds):
    K6_OUT.mkdir(parents=True, exist_ok=True)
    env = {"BASE_URL": "http://host.docker.internal:8280", "CONCERT_ID": str(concert),
           "RATE": str(RATE), "DURATION_SECONDS": str(seconds)}
    args = ["docker", "run", "--rm", "--name", f"{PROJECT}-k6",
            "-v", f"{ROOT / 'loadtest' / 'k6'}:/scripts:ro", "-v", f"{K6_OUT}:/out"]
    for k, v in env.items():
        args += ["-e", f"{k}={v}"]
    args += ["grafana/k6:1.0.0", "run", "--quiet", "--summary-export", f"/out/{label}.json",
             "/scripts/scenarios/b1d-concert-detail.js"]
    sh(args, check=False)  # 임계값 위반(exit 99)도 결과는 남긴다
    return json.loads((K6_OUT / f"{label}.json").read_text(encoding="utf-8"))["metrics"]


class StatsSampler:
    """docker stats 스트림을 받아 컨테이너별 CPU%를 초 단위로 모은다(다른 작업의 컨테이너 포함)."""

    def __init__(self):
        self.rows = []
        self.proc = subprocess.Popen(["docker", "stats", "--format", "{{.Name}}|{{.CPUPerc}}"],
                                     stdout=subprocess.PIPE, text=True, encoding="utf-8", errors="replace")
        self.thread = threading.Thread(target=self._read, daemon=True)
        self.thread.start()

    def _read(self):
        for line in self.proc.stdout:
            line = re.sub(r"\x1b\[[0-9;]*[A-Za-z]", "", line).strip()
            m = re.match(r"^([\w.-]+)\|([\d.]+)%$", line)
            if m:
                self.rows.append((time.time(), m.group(1), float(m.group(2))))

    def stop(self):
        self.proc.kill()
        self.thread.join(timeout=5)

    def averages(self, start, end):
        per_second = {}
        for t, name, cpu in self.rows:
            if start <= t <= end:
                per_second.setdefault((name, int(t)), []).append(cpu)
        by_name = {}
        for (name, _), values in per_second.items():
            by_name.setdefault(name, []).append(sum(values) / len(values))
        return {name: (sum(v) / len(v), len(v)) for name, v in by_name.items()}


def cgroup_cpu(name):
    return int(sh(["docker", "exec", name, "cat", "/sys/fs/cgroup/cpuacct/cpuacct.usage"])) / 1e9


def snapshot(label):
    with open(RAW / "load-snapshots.txt", "a", encoding="utf-8") as f:
        f.write(f"===== {dt.datetime.now():%Y-%m-%d %H:%M:%S} KST {label}\n")
        f.write(sh(["docker", "ps", "--format", "{{.Names}} {{.Image}} {{.Status}}"]))
        f.write(sh(["docker", "stats", "--no-stream"]))


STATS_SQL = """
with s as (select query, calls, total_exec_time from pg_stat_statements
           where dbid=(select oid from pg_database where datname='reservation'))
select
 coalesce(sum(calls) filter (where query ilike '%from concerts%' and query ilike '%c1_0.id=$1%' and query not ilike '%schedules%'),0),
 coalesce(sum(calls) filter (where query ilike '%from schedules%' and query ilike '%venue%' and query ilike '%concert_id%'),0),
 coalesce(sum(calls),0), round(coalesce(sum(total_exec_time),0)::numeric,1)
from s where query not ilike '%pg_stat_statements%';
"""


def other_cpu():
    out = sh(["docker", "stats", "--no-stream", "--format", "{{.Name}}|{{.CPUPerc}}"])
    # 컨테이너가 뜨거나 내려가는 순간에는 CPU 칸이 "--"라서 숫자인 줄만 더한다
    values = re.findall(r"^(?!" + PROJECT + r"-)[^|\n]+\|([\d.]+)%", out, re.M)
    return sum(float(v) for v in values)


def wait_quiet(label, limit=80, max_wait=600):
    """다른 작업의 컨테이너 CPU 합이 limit% 아래가 두 번 이어질 때까지 기다린다. max_wait를 넘기면 그대로 잰다."""
    started, quiet = time.time(), 0
    while quiet < 2 and time.time() - started < max_wait:
        quiet = quiet + 1 if other_cpu() < limit else 0
        time.sleep(5)
    waited = round(time.time() - started)
    print(f"[대기] {label}: {waited}s, 조용함={quiet >= 2}")
    return waited


def one_run(mode, rnd, n, concert, writer, handle):
    label = f"{mode}-x{n}-r{rnd}"
    waited = wait_quiet(label)
    names = recreate(mode, n, concert)
    k6(f"{label}-warmup", concert, WARMUP)
    snapshot(f"{label} 시작")
    before = {x: metrics(x) for x in names}
    sh(["docker", "exec", REDIS, "redis-cli", "CONFIG", "RESETSTAT"])
    psql("SELECT pg_stat_statements_reset();")
    watched = names + [PG, REDIS, GATEWAY]
    cpu0 = {x: cgroup_cpu(x) for x in watched}
    sampler = StatsSampler()
    latency = {}

    def probe():
        time.sleep(30)
        latency["v"] = sh(["docker", "exec", REDIS, "redis-cli", "--latency"], check=False).strip()

    t = threading.Thread(target=probe)
    t.start()
    start = time.time()
    m = k6(label, concert, DURATION)
    end = time.time()
    t.join()
    sampler.stop()
    cpu1 = {x: cgroup_cpu(x) for x in watched}
    q = psql(STATS_SQL).split("|")
    (RAW / "pgss").mkdir(exist_ok=True)
    (RAW / "pgss" / f"{label}.txt").write_text(psql(
        "select calls, round(total_exec_time::numeric,1), replace(query, chr(10), ' ') from pg_stat_statements "
        "order by calls desc limit 30;"), encoding="utf-8")
    commands = sh(["docker", "exec", REDIS, "redis-cli", "INFO", "commandstats"])
    (RAW / "redis").mkdir(exist_ok=True)
    (RAW / "redis" / f"{label}.txt").write_text(commands, encoding="utf-8")
    calls = {k.lower(): int(v) for k, v in re.findall(r"cmdstat_([\w|]+):calls=(\d+)", commands)}
    after = {x: metrics(x) for x in names}
    snapshot(f"{label} 끝")

    def delta(key):
        return sum(after[x].get(key, 0) - before[x].get(key, 0) for x in names)

    def mean_ms(timer):
        count = delta(f"cachechoice_{timer}_seconds_count")
        return round(delta(f"cachechoice_{timer}_seconds_sum") / count * 1000, 3) if count else ""

    def max_ms(timer):
        values = [after[x].get(f"cachechoice_{timer}_seconds_max") for x in names]
        values = [v for v in values if v is not None]
        return round(max(values) * 1000, 3) if values else ""

    # 앞 5초는 k6 컨테이너 기동 구간이라 CPU 평균에서 뺀다
    avg = sampler.averages(start + 5, end - 1)
    d = m.get("http_req_duration{api:detail}") or m["http_req_duration"]
    failed = m["http_req_failed"]
    row = {
        "time": f"{dt.datetime.fromtimestamp(start):%H:%M:%S}", "mode": mode, "instances": n, "round": rnd,
        "requests": m["iterations"]["count"], "dropped": m.get("dropped_iterations", {}).get("count", 0),
        "fail_rate": round(failed.get("value", failed.get("rate", 0)), 5),
        "p50_ms": round(d["med"], 2), "p95_ms": round(d["p(95)"], 2), "p99_ms": round(d["p(99)"], 2),
        "max_ms": round(d["max"], 2),
        "q_concert_calls": q[0], "q_schedule_calls": q[1], "db_calls_total": q[2], "db_exec_ms_total": q[3],
        "db_cpu_pct": round(avg.get(PG, (0, 0))[0], 2),
        "app_cpu_pct": round(sum(avg.get(x, (0, 0))[0] for x in names), 2),
        "redis_cpu_pct": round(avg.get(REDIS, (0, 0))[0], 2),
        "gateway_cpu_pct": round(avg.get(GATEWAY, (0, 0))[0], 2),
        "cpu_samples": avg.get(PG, (0, 0))[1],
        "db_cpu_s": round(cpu1[PG] - cpu0[PG], 2),
        "app_cpu_s": round(sum(cpu1[x] - cpu0[x] for x in names), 2),
        "redis_cpu_s": round(cpu1[REDIS] - cpu0[REDIS], 2),
        "quiet_wait_s": waited,
        "other_containers_cpu_pct": round(sum(v[0] for name, v in avg.items()
                                              if not name.startswith(PROJECT + "-")), 2),
        "redis_get_calls": calls.get("get", 0),
        "redis_set_calls": calls.get("set", 0) + calls.get("setex", 0) + calls.get("psetex", 0),
        "redis_cmds_total": sum(calls.values()),
        "app_redis_get_mean_ms": mean_ms("redis_get"), "app_redis_get_max_ms": max_ms("redis_get"),
        "app_redis_set_mean_ms": mean_ms("redis_set"), "app_deserialize_mean_ms": mean_ms("deserialize"),
        "redis_cli_latency_min_max_avg_n": latency.get("v", "").replace("\n", " "),
        "requests_per_instance": "/".join(str(int(after[x].get("http_detail_count", 0)
                                                  - before[x].get("http_detail_count", 0))) for x in names),
    }
    if writer[0] is None:
        writer[0] = csv.DictWriter(handle, fieldnames=list(row))
        if handle.tell() == 0:
            writer[0].writeheader()
    writer[0].writerow(row)
    handle.flush()
    print(" ".join(f"{k}={v}" for k, v in row.items()))


def run_matrix(path, plan, n, concert):
    writer = [None]
    done = set()
    if path.exists():  # 중간에 끊기면 이미 CSV에 있는 회차는 건너뛰고 이어서 잰다
        with open(path, encoding="utf-8", newline="") as handle:
            done = {(r["mode"], int(r["round"])) for r in csv.DictReader(handle)}
    with open(path, "a", encoding="utf-8", newline="") as handle:
        for mode, rnd in plan:
            if (mode, rnd) not in done:
                one_run(mode, rnd, n, concert, writer, handle)


def burst(concert):
    """만료 순간마다 DB에 간 공연 조회 수. Postgres 문장 로그의 시각으로 센다(로그 부담이 있어 지연은 안 본다)."""
    results = {}
    for mode in ("redis", "local"):
        recreate(mode, 1, concert)
        k6(f"burst-{mode}-warmup", concert, WARMUP)
        psql("ALTER SYSTEM SET log_min_duration_statement = 0;\nSELECT pg_reload_conf();")
        since = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        try:
            m = k6(f"burst-{mode}", concert, 30)
        finally:
            psql("ALTER SYSTEM RESET log_min_duration_statement;\nSELECT pg_reload_conf();")
        p = subprocess.run(["docker", "logs", "--since", since, PG], capture_output=True, text=True,
                           encoding="utf-8", errors="replace")
        times = []
        for line in (p.stdout + p.stderr).splitlines():
            found = re.match(r"^(\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3}) \S+ \[\d+\] LOG:\s+duration: [\d.]+ ms\s+"
                             r"execute [^:]*: (.*)$", line)
            if found and "from concerts" in found.group(2) and "c1_0.id=$1" in found.group(2):
                times.append(dt.datetime.strptime(found.group(1), "%Y-%m-%d %H:%M:%S.%f"))
        times.sort()
        clusters = []
        for t in times:
            if clusters and (t - clusters[-1][-1]).total_seconds() <= 0.3:
                clusters[-1].append(t)
            else:
                clusters.append([t])
        sizes = [len(c) for c in clusters]
        spans = [round((c[-1] - c[0]).total_seconds() * 1000) for c in clusters]
        results[mode] = {"requests": m["iterations"]["count"], "concert_queries": len(times),
                         "expiry_clusters": len(clusters), "cluster_sizes": sizes, "cluster_span_ms": spans}
        print(mode, json.dumps(results[mode]))
    (RAW / "burst.json").write_text(json.dumps(results, indent=1), encoding="utf-8")


def main():
    what = sys.argv[1]
    RAW.mkdir(parents=True, exist_ok=True)
    concert = seed()
    print("concert id", concert)
    if what == "smoke":
        bodies = {}
        for mode in ("none", "redis", "local"):
            recreate(mode, 1, concert)
            body = json.loads(get(f"/api/v1/concerts/{concert}")[1])
            again = json.loads(get(f"/api/v1/concerts/{concert}")[1])
            for payload in (body, again):
                payload.pop("traceId", None)
                payload.get("data", payload).pop("serverTime", None)
            bodies[mode] = again
            print(mode, "두 번 응답 같음" if body == again else "두 번 응답 다름",
                  json.dumps(again, ensure_ascii=False)[:600])
        print("세 변형 응답 동일:", bodies["none"] == bodies["redis"] == bodies["local"])
    elif what == "main":
        run_matrix(RAW / "exp-b.csv", [(m, r) for r in range(1, 6) for m in ("none", "redis", "local")], 1, concert)
    elif what == "two":
        run_matrix(RAW / "exp-b-two.csv", [(m, r) for r in range(1, 4) for m in ("redis", "local")], 2, concert)
        sh(COMPOSE + ["up", "-d", "--wait", "--no-deps", "--force-recreate", "--scale", "reservation-service=1",
                      "reservation-service"], env={"CACHE_MODE": "local"})
    elif what == "burst":
        burst(concert)


if __name__ == "__main__":
    main()
