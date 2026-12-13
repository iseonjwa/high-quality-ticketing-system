# 사용: python summarize.py results/<라벨>-summary.json ...  단계별 요청 수, 달성 처리량, p95, 응답 코드 수를 표로 낸다.
import json, re, sys
for path in sys.argv[1:]:
    m = json.load(open(path, encoding='utf-8'))['metrics']
    stages = sorted({int(x) for k in m for x in re.findall(r'stage:(\d+)', k)})
    for st in stages:
        codes = {}
        for k, v in m.items():
            g = re.fullmatch(rf'entry_results\{{stage:{st},code:(.+)\}}', k)
            if g and v.get('count'):
                codes[g.group(1)] = v['count']
        dur = m.get(f'entry_duration{{stage:{st}}}', {})
        dup = m.get(f'entry_duration{{stage:{st},kind:dup}}', {})
        drop = m.get(f'dropped_iterations{{scenario:r{st}}}', {}).get('count', 0)
        print(f"{path.split('/')[-1].replace('-summary.json','')}\t{st}/s\treq={sum(codes.values())}\t"
              f"p95={dur.get('p(95)',0):.1f}ms\tp99={dur.get('p(99)',0):.1f}\tdup_p95={dup.get('p(95)',0):.1f}\t"
              f"dropped={drop}\t{codes}")
