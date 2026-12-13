# AI 작성: 처리량 측정 CSV(measure/raw/tp-*.csv)를 표로 정리한다.
# 사용: python measure/summarize_tp.py            -> 표를 measure/raw/tp-tables/*.md 로 쓰고 요약을 출력
#       python measure/summarize_tp.py --render   -> RESULT-throughput.tmpl.md 의 {{이름}} 자리를 표로 채워 RESULT-throughput.md 를 쓴다
import csv
import os
import re
import statistics as st
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
RAW = os.path.join(HERE, "raw")
OUT = os.path.join(RAW, "tp-tables")
MODES = ["none", "redis", "local"]
MODE_NAME = {"none": "① 캐시 없음", "redis": "② Redis 공유", "local": "③ 로컬+SharedLoad"}
TRACKS = {
    "gateway": "A. Gateway 기본값(동시 처리 상한 64)",
    "gatewayopen": "B. Gateway 상한 해제(보조)",
    "direct": "C. Gateway 우회(reservation-service 직접)",
}
P95_LIMIT = 100.0
FAIL_LIMIT = 0.01
DROP_LIMIT = 0.05  # 보낼 건수 대비 dropped 비율


def load(track):
    rows = list(csv.DictReader(open(os.path.join(RAW, f"tp-{track}.csv"), encoding="utf-8")))
    for r in rows:
        for k in ("round", "level", "seconds", "requests", "dropped", "fail_503", "fail_other"):
            r[k] = int(float(r[k]))
        for k in ("ok_rps", "fail_rate", "p50_ms", "p95_ms", "p99_ms", "max_ms", "db_cpu_avg", "app_cpu_avg",
                  "gateway_cpu_avg", "k6_cpu_avg", "redis_cpu_avg", "hikari_pending_max", "other_cpu_avg",
                  "other_cpu_before", "quiet_wait_s"):
            r[k] = float(r[k])
    return rows


def pick(rows, **kw):
    return [r for r in rows if all(r[k] == v for k, v in kw.items())]


def f(v, d=1):
    return f"{v:,.{d}f}"


def pct(v):
    return f"{v * 100:.2f}%"


def step_pass(r):
    sent = r["requests"] + r["dropped"]
    return r["p95_ms"] <= P95_LIMIT and r["fail_rate"] < FAIL_LIMIT and (r["dropped"] / sent if sent else 0) <= DROP_LIMIT


def closed_raw(rows):
    out = ["| 변형 | 회차 | VU | 달성 RPS | p50 ms | p95 ms | p99 ms | 실패율 | 503 | 그 밖의 실패 | DB CPU% | 앱 CPU% | Gateway CPU% | k6 CPU% | Hikari 대기 최대 | 다른 컨테이너 CPU 직전 |",
           "|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|"]
    for m in MODES:
        for lv in sorted({r["level"] for r in rows if r["kind"] == "closed"}):
            for r in sorted(pick(rows, mode=m, kind="closed", level=lv), key=lambda x: x["round"]):
                out.append(f"| {MODE_NAME[m]} | {r['round']} | {lv} | {f(r['ok_rps'])} | {f(r['p50_ms'], 2)} | {f(r['p95_ms'], 2)} | {f(r['p99_ms'], 2)} | {pct(r['fail_rate'])} | {r['fail_503']:,} | {r['fail_other']:,} | {f(r['db_cpu_avg'], 0)} | {f(r['app_cpu_avg'], 0)} | {f(r['gateway_cpu_avg'], 0)} | {f(r['k6_cpu_avg'], 0)} | {f(r['hikari_pending_max'], 0)} | {f(r['other_cpu_before'])}% |")
    return "\n".join(out)


def closed_agg(rows):
    out = ["| 변형 | VU | 달성 RPS 평균 | 중앙값 | p50 ms 평균 | p95 ms 평균 | 중앙값 | p99 ms 평균 | 중앙값 | 실패율 평균 | 중앙값 | DB CPU% | 앱 CPU% | Gateway CPU% | k6 CPU% | Hikari 대기 최대 |",
           "|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|"]
    for m in MODES:
        for lv in sorted({r["level"] for r in rows if r["kind"] == "closed"}):
            g = pick(rows, mode=m, kind="closed", level=lv)
            if not g:
                continue
            mean = lambda k: st.mean(r[k] for r in g)
            med = lambda k: st.median(r[k] for r in g)
            out.append(f"| {MODE_NAME[m]} | {lv} | {f(mean('ok_rps'))} | {f(med('ok_rps'))} | {f(mean('p50_ms'), 2)} | {f(mean('p95_ms'), 2)} | {f(med('p95_ms'), 2)} | {f(mean('p99_ms'), 2)} | {f(med('p99_ms'), 2)} | {pct(mean('fail_rate'))} | {pct(med('fail_rate'))} | {f(mean('db_cpu_avg'), 0)} | {f(mean('app_cpu_avg'), 0)} | {f(mean('gateway_cpu_avg'), 0)} | {f(mean('k6_cpu_avg'), 0)} | {f(max(r['hikari_pending_max'] for r in g), 0)} |")
    return "\n".join(out)


def open_raw(rows):
    out = ["| 변형 | 회차 | 목표 RPS | 달성 RPS | dropped | p50 ms | p95 ms | p99 ms | 실패율 | 503 | 그 밖의 실패 | 통과 | DB CPU% | 앱 CPU% | Gateway CPU% | k6 CPU% | Hikari 대기 최대 |",
           "|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|"]
    for m in MODES:
        for rd in (1, 2, 3):
            for r in sorted(pick(rows, mode=m, kind="open", round=rd), key=lambda x: x["level"]):
                out.append(f"| {MODE_NAME[m]} | {rd} | {r['level']:,} | {f(r['ok_rps'])} | {r['dropped']:,} | {f(r['p50_ms'], 2)} | {f(r['p95_ms'], 2)} | {f(r['p99_ms'], 2)} | {pct(r['fail_rate'])} | {r['fail_503']:,} | {r['fail_other']:,} | {'O' if step_pass(r) else 'X'} | {f(r['db_cpu_avg'], 0)} | {f(r['app_cpu_avg'], 0)} | {f(r['gateway_cpu_avg'], 0)} | {f(r['k6_cpu_avg'], 0)} | {f(r['hikari_pending_max'], 0)} |")
    return "\n".join(out)


def open_agg(rows):
    out = ["| 변형 | 목표 RPS | 잰 회차 수 | 달성 RPS 중앙값 | p50 ms 중앙값 | p95 ms 중앙값 | p99 ms 중앙값 | 실패율 중앙값 | dropped 합 | 통과 회차 |",
           "|---|---|---|---|---|---|---|---|---|---|"]
    for m in MODES:
        for lv in sorted({r["level"] for r in rows if r["kind"] == "open"}):
            g = pick(rows, mode=m, kind="open", level=lv)
            if not g:
                continue
            med = lambda k: st.median(r[k] for r in g)
            out.append(f"| {MODE_NAME[m]} | {lv:,} | {len(g)} | {f(med('ok_rps'))} | {f(med('p50_ms'), 2)} | {f(med('p95_ms'), 2)} | {f(med('p99_ms'), 2)} | {pct(med('fail_rate'))} | {sum(r['dropped'] for r in g):,} | {sum(step_pass(r) for r in g)}/{len(g)} |")
    return "\n".join(out)


def saturation(rows):
    """회차별 포화 처리량: 오른쪽으로 가며 처음 실패하는 단계 직전까지의 최대 통과 단계."""
    res = {}
    for m in MODES:
        per = []
        for rd in (1, 2, 3):
            steps = sorted(pick(rows, mode=m, kind="open", round=rd), key=lambda x: x["level"])
            best = 0
            for s in steps:
                if step_pass(s):
                    best = s["level"]
                else:
                    break
            per.append(best)
        res[m] = per
    return res


def sat_table(rows):
    sat = saturation(rows)
    out = ["| 변형 | 1회차 | 2회차 | 3회차 | 중앙값 |", "|---|---|---|---|---|"]
    for m in MODES:
        p = sat[m]
        out.append(f"| {MODE_NAME[m]} | {p[0]:,} | {p[1]:,} | {p[2]:,} | {int(st.median(p)):,} |")
    return "\n".join(out)


def quiet_table(all_rows):
    out = ["| 측정 | 회차 | 시작 전 다른 컨테이너 CPU 합 | 기다린 시간(초) |", "|---|---|---|---|"]
    for track, rows in all_rows.items():
        for m in MODES:
            for rd in (1, 2, 3):
                g = pick(rows, mode=m, round=rd)
                if not g:
                    continue
                out.append(f"| {track}-{m} | {rd} | {f(g[0]['other_cpu_before'])}% | {f(g[0]['quiet_wait_s'], 0)} |")
    return "\n".join(out)


def main():
    os.makedirs(OUT, exist_ok=True)
    all_rows = {t: load(t) for t in TRACKS}
    parts = {}
    for t, rows in all_rows.items():
        parts[f"{t}_closed_raw"] = closed_raw(rows)
        parts[f"{t}_closed_agg"] = closed_agg(rows)
        if t != "direct":
            parts[f"{t}_open_raw"] = open_raw(rows)
            parts[f"{t}_sat"] = sat_table(rows)
            parts[f"{t}_open_agg"] = open_agg(rows)
    parts["quiet"] = quiet_table(all_rows)
    for k, v in parts.items():
        open(os.path.join(OUT, f"{k}.md"), "w", encoding="utf-8").write(v + "\n")
    if "--render" in sys.argv:
        tmpl = open(os.path.join(HERE, "RESULT-throughput.tmpl.md"), encoding="utf-8").read()
        text = re.sub(r"\{\{(\w+)\}\}", lambda m: parts[m.group(1)], tmpl)
        open(os.path.join(HERE, "RESULT-throughput.md"), "w", encoding="utf-8").write(text)
        print("RESULT-throughput.md 작성")
    else:
        for t in TRACKS:
            print("==", t)
            print(parts[f"{t}_closed_agg"])
            if t != "direct":
                print(parts[f"{t}_sat"])
                print(parts[f"{t}_open_agg"])


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
