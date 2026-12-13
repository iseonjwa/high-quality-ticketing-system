# [측정 전용] 회차 폴더 하나를 읽어 원값을 한 줄 JSON으로 낸다. 사용: python measure/analyze.py measure/raw/<회차>
import sys, os, re, gzip, csv, json, glob
sys.stdout.reconfigure(encoding="utf-8")
d = sys.argv[1]
R = os.path.basename(d.rstrip("/"))
root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(d))))
out = {"run": R}
# cgroup v1 1초 표본
cg = []
for line in open(os.path.join(d, "cg.log"), encoding="utf-8", errors="replace"):
    left = line.split("|")[0].split()
    if len(left) >= 7 and left[1].isdigit():
        cg.append([int(x) if x.isdigit() else None for x in left[:7]])
if cg:
    us = [r[1] for r in cg if r[1]]
    out["cg_samples"] = len(cg)
    out["mem_usage_peak_MiB"] = round(max(us) / 2**20, 1)
    out["mem_max_usage_MiB"] = round(max(r[2] or 0 for r in cg) / 2**20, 1)
    out["mem_rss_peak_MiB"] = round(max(r[4] or 0 for r in cg) / 2**20, 1)
    out["failcnt_last"] = cg[-1][3]
    out["oom_kill_last"] = max(r[6] or 0 for r in cg)
# NMT 총 committed
nmt = [int(m.group(1)) for m in re.finditer(r"Total: reserved=\d+KB, committed=(\d+)KB", open(os.path.join(d, "nmt.log"), encoding="utf-8", errors="replace").read())]
out["nmt_samples"] = len(nmt)
out["nmt_committed_peak_MiB"] = round(max(nmt) / 1024, 1) if nmt else None
txt = open(os.path.join(d, "nmt.log"), encoding="utf-8", errors="replace").read()
# 마지막 성공 NMT의 범주별 committed(가장 큰 것들)
blocks = txt.split("=== ")
for b in reversed(blocks):
    if "Total: reserved" in b:
        cats = re.findall(r"-\s+([A-Za-z ]+?) \(reserved=\d+KB, committed=(\d+)KB", b)
        out["nmt_last_top"] = {k.strip(): round(int(v) / 1024, 1) for k, v in sorted(cats, key=lambda x: -int(x[1]))[:6]}
        break
# docker 이벤트
ev = open(os.path.join(d, "events.log"), encoding="utf-8", errors="replace").read().split("\n")
out["events"] = {a: sum(1 for l in ev if f" {a} " in l) for a in ("oom", "die", "start", "kill")}
# 재시작·OOMKilled
ia = json.load(open(os.path.join(d, "inspect-after.json"), encoding="utf-8"))[0]
out["RestartCount"] = ia["RestartCount"]; out["OOMKilled"] = ia["State"]["OOMKilled"]
# 차단기 열림(게이트웨이 로그의 상태 전환 WARN)
gl = open(os.path.join(d, "gateway.log"), encoding="utf-8", errors="replace").read()
out["breaker_to_open"] = len(re.findall(r"차단기 상태 전환 from=\S+ to=OPEN", gl))
out["breaker_to_half_open"] = len(re.findall(r"to=HALF_OPEN", gl))
out["oome_in_log"] = len(re.findall(r"OutOfMemoryError", gl))
# k6 본 측정 원자료: 단계별 성공(200) p95·건수·상태 분포
files = [l.strip() for l in open(os.path.join(d, "k6-files.txt"), encoding="utf-8")]
raw = [f for f in files if f.endswith("raw.csv.gz")]
if raw:
    p = os.path.join(root, raw[0]) if not os.path.isabs(raw[0]) else raw[0]
    rows = []
    with gzip.open(p, "rt", encoding="utf-8") as f:
        r = csv.DictReader(f)
        for x in r:
            if x["metric_name"] == "http_req_duration" and "auth_path" in (x.get("extra_tags") or "") + (x.get("name") or "") + x.get("url", ""):
                rows.append((float(x["timestamp"]), float(x["metric_value"]), x["status"]))
    if rows:
        t0 = min(t for t, _, _ in rows)
        # 단계: 0~35 1000, 35~70 쉼, 70~105 2000, 105~140 쉼, 140~175 3000 (상승 5초 포함)
        stages = {"1000": (5, 35), "2000": (75, 105), "3000": (145, 175)}
        res = {}
        for k, (a, b) in stages.items():
            sel = [(v, s) for t, v, s in rows if a <= t - t0 < b]
            ok = sorted(v for v, s in sel if s == "200")
            st = {}
            for _, s in sel:
                st[s] = st.get(s, 0) + 1
            res[k] = {"n": len(sel), "ok": len(ok), "ok_p95_ms": round(ok[int(len(ok) * 0.95) - 1], 1) if ok else None,
                      "rate_per_s": round(len(sel) / 30, 1), "status": st}
        out["k6"] = res
summ = [f for f in files if f.endswith("summary.json")]
if summ:
    p = os.path.join(root, summ[0]) if not os.path.isabs(summ[0]) else summ[0]
    m = json.load(open(p, encoding="utf-8"))["metrics"]
    out["dropped_iterations"] = m.get("dropped_iterations", {}).get("count", 0)
    out["vus_max_seen"] = m.get("vus", {}).get("max")
print(json.dumps(out, ensure_ascii=False))
