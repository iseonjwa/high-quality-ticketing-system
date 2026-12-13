"""[측정 전용, AI 작성] 처리량 측정: 공연 상세 캐시 3안(none, redis, local)의 최대 처리량 비교.

사용(worktree 루트에서): python measure/run_tp.py gateway | gatewayopen | direct
- gateway: Gateway 기본 설정(동시 처리 상한 64) 그대로
- gatewayopen: Gateway 동시 처리 상한만 10000으로 올린 보조 측정(환경변수, 저장소 코드는 그대로)
- 둘 다: 앱 재기동 한 번마다 닫힌 부하(VU 50/100/200 각 60초) 뒤 열린 부하 단계(초당 500~ 각 30초, 기준을 못 넘으면 멈춤)
- direct : Gateway를 우회해 reservation-service:8082에 직접(닫힌 부하 VU 100 하나)
회차 순서는 ①②③ 번갈아 3라운드. 재기동·워밍업(15초)은 매 회차 같다.
"""
import csv
import datetime as dt
import json
import os
import re
import sys
import threading
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import run_b as rb  # noqa: E402

RAW, ROOT, PROJECT = rb.RAW, rb.ROOT, rb.PROJECT
OUT = RAW / "tp"
WARMUP_S, CLOSED_S, OPEN_S, GAP_S = 15, 60, 30, 5
CLOSED_VUS = [50, 100, 200]
OPEN_RATES = [500, 1000, 2000, 3000, 4000, 6000, 8000, 12000]
QUIET_LIMIT, QUIET_MAX = 20, 900
NETWORK = f"{PROJECT}_default"


def k6(label, concert, target, **env):
    OUT.mkdir(parents=True, exist_ok=True)
    base = "http://host.docker.internal:8280" if target.startswith("gateway") else "http://reservation-service:8082"
    args = ["docker", "run", "--rm", "--name", f"{PROJECT}-k6"]
    if target == "direct":
        args += ["--network", NETWORK]
    args += ["-v", f"{ROOT / 'measure' / 'k6'}:/scripts:ro", "-v", f"{OUT}:/out",
             "-e", f"BASE_URL={base}", "-e", f"CONCERT_ID={concert}"]
    for k, v in env.items():
        args += ["-e", f"{k}={v}"]
    args += ["grafana/k6:1.0.0", "run", "--quiet", "--summary-export", f"/out/{label}.json", "/scripts/throughput.js"]
    rb.sh(args, check=False)
    return json.loads((OUT / f"{label}.json").read_text(encoding="utf-8"))["metrics"]


class HikariSampler:
    """앱 컨테이너의 Hikari 대기·사용 연결 수 최대값을 1초마다 본다."""

    def __init__(self, name):
        self.name, self.pending, self.active, self.stop_flag = name, 0, 0, False
        self.t = threading.Thread(target=self._run, daemon=True)
        self.t.start()

    def _run(self):
        while not self.stop_flag:
            text = rb.sh(["docker", "exec", self.name, "curl", "-fsS", "http://localhost:9080/actuator/prometheus"], check=False)
            for key, attr in (("hikaricp_connections_pending", "pending"), ("hikaricp_connections_active", "active")):
                m = re.search(r"^" + key + r"\{[^}]*\} ([\d.]+)", text, re.M)
                if m:
                    setattr(self, attr, max(getattr(self, attr), float(m.group(1))))
            time.sleep(1)

    def stop(self):
        self.stop_flag = True
        self.t.join(timeout=5)


def segment(ctx, kind, level, seconds):
    mode, rnd, target, concert, names, sampler, writer, handle, run_info = ctx
    label = f"{target}-{mode}-r{rnd}-{kind}{level}"
    hik = HikariSampler(names[0])
    start = time.time()
    env = {"MODE": kind, "DURATION_SECONDS": seconds}
    env["VUS" if kind == "closed" else "RATE"] = level
    m = k6(label, concert, target, **env)
    end = time.time()
    hik.stop()
    avg = sampler.averages(start + 4, end - 1)
    peak = sampler.peaks(start + 4, end - 1)
    d = m["http_req_duration{api:detail}"] if "http_req_duration{api:detail}" in m else m["http_req_duration"]
    failed = m["http_req_failed"]
    fail_rate = failed.get("value", failed.get("rate", 0))
    n = m["iterations"]["count"]
    gw = f"{PROJECT}-gateway-1"
    row = {
        "time": f"{dt.datetime.fromtimestamp(start):%H:%M:%S}", "target": target, "mode": mode, "round": rnd,
        "kind": kind, "level": level, "seconds": seconds, "requests": n,
        "ok_rps": round(n * (1 - fail_rate) / seconds, 1), "dropped": m.get("dropped_iterations", {}).get("count", 0),
        "fail_rate": round(fail_rate, 5),
        "fail_503": m.get("status_503", {}).get("count", 0), "fail_other": m.get("status_other_fail", {}).get("count", 0), "p50_ms": round(d["med"], 2), "p95_ms": round(d["p(95)"], 2),
        "p99_ms": round(d["p(99)"], 2), "max_ms": round(d["max"], 2),
        "db_cpu_avg": round(avg.get(rb.PG, (0, 0))[0], 1), "db_cpu_max": round(peak.get(rb.PG, 0), 1),
        "app_cpu_avg": round(sum(avg.get(x, (0, 0))[0] for x in names), 1),
        "app_cpu_max": round(max(peak.get(x, 0) for x in names), 1),
        "gateway_cpu_avg": round(avg.get(gw, (0, 0))[0], 1), "gateway_cpu_max": round(peak.get(gw, 0), 1),
        "redis_cpu_avg": round(avg.get(rb.REDIS, (0, 0))[0], 1),
        "k6_cpu_avg": round(avg.get(f"{PROJECT}-k6", (0, 0))[0], 1),
        "hikari_pending_max": hik.pending, "hikari_active_max": hik.active,
        "other_cpu_avg": round(sum(v[0] for name, v in avg.items() if not name.startswith(PROJECT + "-")), 1),
        "quiet_wait_s": run_info["waited"], "other_cpu_before": run_info["other_before"],
    }
    if writer[0] is None:
        writer[0] = csv.DictWriter(handle, fieldnames=list(row))
        if handle.tell() == 0:
            writer[0].writeheader()
    writer[0].writerow(row)
    handle.flush()
    print(" ".join(f"{k}={v}" for k, v in row.items()), flush=True)
    return row


def peaks(self, start, end):
    per_second = {}
    for t, name, cpu in self.rows:
        if start <= t <= end:
            per_second.setdefault((name, int(t)), []).append(cpu)
    out = {}
    for (name, _), values in per_second.items():
        out[name] = max(out.get(name, 0), sum(values) / len(values))
    return out


rb.StatsSampler.peaks = peaks


def wait_quiet(label):
    started, quiet = time.time(), 0
    while quiet < 2 and time.time() - started < QUIET_MAX:
        quiet = quiet + 1 if rb.other_cpu() < QUIET_LIMIT else 0
        time.sleep(5)
    waited = round(time.time() - started)
    before = round(rb.other_cpu(), 1)
    print(f"[대기] {label}: {waited}s 조용함={quiet >= 2} 직전 다른 컨테이너 CPU 합={before}%", flush=True)
    return waited, before


def one_run(target, mode, rnd, concert, writer, handle):
    label = f"{target}-{mode}-r{rnd}"
    waited, before = wait_quiet(label)
    names = rb.recreate(mode, 1, concert)
    sampler = rb.StatsSampler()
    k6(f"{label}-warmup", concert, target, MODE="closed", VUS=50, DURATION_SECONDS=WARMUP_S)
    rb.snapshot(f"{label} 시작")
    info = {"waited": waited, "other_before": before}
    ctx = (mode, rnd, target, concert, names, sampler, writer, handle, info)
    try:
        if target == "direct":
            segment(ctx, "closed", 100, CLOSED_S)
        else:
            for vus in CLOSED_VUS:
                segment(ctx, "closed", vus, CLOSED_S)
                time.sleep(GAP_S)
            for rate in OPEN_RATES:
                row = segment(ctx, "open", rate, OPEN_S)
                time.sleep(GAP_S)
                if row["p95_ms"] >= 100 or row["fail_rate"] >= 0.01 or row["dropped"] > rate * OPEN_S * 0.05:
                    break  # 기준을 처음 못 넘은 단계에서 멈춘다(그 단계의 값도 기록)
    finally:
        sampler.stop()
        rb.snapshot(f"{label} 끝")


def main():
    target = sys.argv[1]
    os.environ["GW_INFLIGHT"] = "10000" if target == "gatewayopen" else "64"
    concert = rb.seed()
    path = RAW / f"tp-{target}.csv"
    writer, done = [None], set()
    if path.exists():
        with open(path, encoding="utf-8", newline="") as h:
            done = {(r["mode"], int(r["round"])) for r in csv.DictReader(h)}
    with open(path, "a", encoding="utf-8", newline="") as handle:
        for rnd in range(1, 4):
            for mode in ("none", "redis", "local"):
                if (mode, rnd) not in done:
                    one_run(target, mode, rnd, concert, writer, handle)
    rb.sh(rb.COMPOSE + ["up", "-d", "--wait", "--no-deps", "--force-recreate", "reservation-service"],
          env={"CACHE_MODE": "local"})


if __name__ == "__main__":
    main()
