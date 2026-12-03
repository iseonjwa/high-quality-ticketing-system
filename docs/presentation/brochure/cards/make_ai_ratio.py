# AI 제안 대응 비율(팀 전체) 그림. 사람별 건수는 싣지 않는다.
# 출처: origin/dev docs/ai-judgments/README.md 「팀 공통 판단」 표 212행(11/16 저녁)
#   수용 99, 부분 수용 37, 거부 71(굵게 68 + 굵게 아님 3), 보류 5
# PNG: msedge --headless=new --window-size=1600,900 --force-device-scale-factor=2 --screenshot=<png> <svg URL>
from pathlib import Path

W, H = 1600, 900
DATA = [("수용", 99, "#3B3BD4"), ("부분 수용", 37, "#8C8CF0"), ("거부", 71, "#F59F00"), ("보류", 5, "#C9CDD6")]
TOTAL = sum(n for _, n, _ in DATA)

parts = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">',
         '<style>text{font-family:Pretendard,"Noto Sans KR",sans-serif}</style>',
         f'<rect width="{W}" height="{H}" fill="#FBFBFD"/>',
         '<text x="96" y="150" font-size="64" font-weight="900" fill="#14161E">AI 제안에 어떻게 대응했나</text>',
         f'<text x="96" y="206" font-size="30" font-weight="600" fill="#676C7E">팀 공통 판단 표 {TOTAL}건 기준 · 11/16 저녁 · 팀 전체 비율</text>']

# 100% 막대
x0, y0, bw, bh = 96, 280, W - 192, 120
x = x0
for name, n, color in DATA:
    w = bw * n / TOTAL
    parts.append(f'<rect x="{x:.1f}" y="{y0}" width="{w:.1f}" height="{bh}" fill="{color}"/>')
    pct = n / TOTAL * 100
    if w > 120:
        tc = "#FFFFFF" if name != "보류" else "#373B4A"
        parts.append(f'<text x="{x + w / 2:.1f}" y="{y0 + 76}" text-anchor="middle" font-size="40" font-weight="900" fill="{tc}">{pct:.1f}%</text>')
    x += w

# 범례 4칸
cw = bw / 4
for i, (name, n, color) in enumerate(DATA):
    cx = x0 + cw * i
    pct = n / TOTAL * 100
    parts.append(f'<rect x="{cx:.1f}" y="470" width="28" height="28" rx="6" fill="{color}"/>')
    parts.append(f'<text x="{cx + 44:.1f}" y="494" font-size="32" font-weight="800" fill="#14161E">{name}</text>')
    parts.append(f'<text x="{cx:.1f}" y="586" font-size="84" font-weight="900" fill="{color if name != "보류" else "#676C7E"}">{pct:.1f}%</text>')
    parts.append(f'<text x="{cx:.1f}" y="630" font-size="26" font-weight="600" fill="#676C7E">{n}건</text>')

parts.append('<line x1="96" y1="700" x2="1504" y2="700" stroke="#E1E4EA" stroke-width="2"/>')
parts.append('<text x="96" y="760" font-size="32" font-weight="800" fill="#14161E">세 번 중 한 번은 AI 제안을 거부했고, 거부는 측정·바이트코드·테스트를 근거로 남겼다</text>')
parts.append('<text x="96" y="812" font-size="24" font-weight="600" fill="#676C7E">판단은 제안을 받은 사람이 그 자리에서 기록 · 사람별 기록 수는 싣지 않음 · 거부에는 굵게 표시되지 않은 3건 포함</text>')
parts.append('</svg>')

out = Path(__file__).with_name("ai-ratio.svg")
out.write_text("\n".join(parts), encoding="utf-8")
print(out)
