# [측정 전용] prom.log(5초 표본)에서 auth-redis 차단기 호출 누적값을 읽어 10초 창(표본 2칸) 실패 비율 최대값을 낸다.
# 실제 비율 = failed/(failed+successful). 가상 비율 = (failed+ignored)/(failed+ignored+successful): 거절을 실패로 셌다면.
import sys, re, collections
sys.stdout.reconfigure(encoding="utf-8")
for d in sys.argv[1:]:
    s = collections.defaultdict(dict); rej = 0
    for line in open(d + "/prom.log", encoding="utf-8", errors="replace"):
        m = re.match(r'(\d+) resilience4j_circuitbreaker_calls_seconds_count\{.*kind="(\w+)",name="auth-redis"\} ([\d.]+)', line)
        if m: s[int(m.group(1))][m.group(2)] = float(m.group(3))
        m = re.match(r'\d+ gateway_in_flight_rejected_total\{.*\} ([\d.]+)', line)
        if m: rej = max(rej, float(m.group(1)))
    ts = sorted(t for t in s if {"failed", "successful", "ignored"} <= set(s[t]))
    b1 = (0, 0); b2 = (0, 0)
    for a, b in zip(ts, ts[2:]):
        d_ = {k: s[b][k] - s[a][k] for k in ("failed", "successful", "ignored")}
        if min(d_.values()) < 0: continue
        tot = d_["failed"] + d_["successful"]; tot2 = tot + d_["ignored"]
        if tot >= 500 and d_["failed"] / tot > b1[0]: b1 = (d_["failed"] / tot, int(tot))
        if tot2 >= 500 and (d_["failed"] + d_["ignored"]) / tot2 > b2[0]: b2 = ((d_["failed"] + d_["ignored"]) / tot2, int(tot2))
    best = (round(b1[0] * 100, 1), b1[1], round(b2[0] * 100, 1), b2[1])
    last = s[ts[-1]] if ts else {}
    print(d.split("/")[-1], "10초창 실패비율 최대(차단기가 센 값)%", best[0], "창 호출", best[1], "거절을 실패로 셌다면 최대%", best[2], "창 호출", best[3],
          "누적 failed", int(last.get("failed", 0)), "ignored", int(last.get("ignored", 0)), "successful", int(last.get("successful", 0)), "inflight거절", int(rej))
