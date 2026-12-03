# 브로셔 Notion 갤러리 카드 썸네일 13장(1500×688)을 SVG와 PNG(2배)로 만든다.
# 규칙: ../design-kit.md(카드 썸네일, 안전 영역 가로 120·세로 80, 인디고 바탕, 서비스 강조색, 큰 숫자 + 조건 작은 글씨).
# 톤 기준: ../drafts/fable/decisions.py(같은 크기 카드)와 kpi.py. 숫자는 ../census/LEDGER.md 값만 쓰고 SVG 주석에 원장 id를 적는다.
# 카드마다: 왼쪽 위 묶음 칩, 굵은 제목, 큰 숫자(또는 큰 문구), 조건 두 줄, 오른쪽 상징 그림.
# 실행: python make_cards.py          → card-<id>.svg, card-<id>.png, cards-gallery.html, cards-gallery.png
#       python make_cards.py --svg    → SVG와 미리보기 HTML만(Edge 없이)
# PNG는 Edge 헤드리스(--force-device-scale-factor=2)로 찍는다. 미리보기는 갤러리 실제 크기(318×146)로 줄여 한 장에 모은다.
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).parent
EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
W, H = 1500, 688
P, P2, O, GL, INK = "#3B3BD4", "#24248F", "#F59F00", "#63E6BE", "#14161E"
WHITE, GREY, RED_L = "#FFFFFF", "#C9CDD6", "#FF8787"
GATEWAY, QUEUE, SEAT, PAY, LOTTERY, INFRA, AI = "#F59F00", "#74C0FC", "#FF8787", "#63E6BE", "#FFD43B", "#B197FC", "#FFA94D"
TX = 120                   # 글자 왼쪽 끝(안전 영역)
SCX = 1200                 # 상징 그림 중심 x
BASE = 430                 # 큰 숫자 기준선

o = []
made = []


def add(s):
    o.append(s)


def text(x, y, s, size, weight=700, fill=WHITE, anchor="start", opacity=None, extra=""):
    op = f' fill-opacity="{opacity}"' if opacity is not None else ""
    add(f'<text x="{x:.1f}" y="{y:.1f}" font-size="{size}" font-weight="{weight}" text-anchor="{anchor}" fill="{fill}"{op}{extra}>{s}</text>')


def width(s, size):
    """글자 폭 어림(한글 0.93, 그 밖 0.56, 빈칸 0.25). 칩 크기를 잡는 데만 쓴다."""
    return sum(0.25 if ch == " " else 0.93 if ord(ch) > 0x2000 else 0.56 for ch in s) * size


def check(cx, cy, r, color, stroke=WHITE):
    add(f'<circle cx="{cx}" cy="{cy}" r="{r}" fill="{color}"/>')
    k = r / 20
    add(f'<path d="M{cx - 9 * k} {cy + 0.5 * k} L{cx - 2.5 * k} {cy + 7 * k} L{cx + 9.5 * k} {cy - 6 * k}" fill="none" '
        f'stroke="{stroke}" stroke-width="{4.2 * k:.1f}" stroke-linecap="round" stroke-linejoin="round"/>')


def arrow(x0, x1, y, color=WHITE, sw=6, head=12):
    add(f'<path d="M{x0} {y} H{x1}" stroke="{color}" stroke-width="{sw}" stroke-linecap="round"/>')
    add(f'<path d="M{x1 - head} {y - head} L{x1} {y} L{x1 - head} {y + head}" fill="none" stroke="{color}" stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round"/>')


def frame(cid, group, ledger):
    """바탕, 빛줄기, 왼쪽 위 묶음 칩."""
    o.clear()
    add(f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}" font-family="Pretendard, \'Noto Sans KR\', sans-serif">')
    add(f"<!-- 카드 {cid}. 원장(census/LEDGER.md) id: {ledger} -->")
    add("<defs>")
    add(f'<linearGradient id="bg" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{P}"/><stop offset="1" stop-color="{P2}"/></linearGradient>')
    add('<linearGradient id="beam" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFFFFF" stop-opacity="0.2"/><stop offset="1" stop-color="#FFFFFF" stop-opacity="0"/></linearGradient>')
    add("</defs>")
    add(f'<rect width="{W}" height="{H}" fill="url(#bg)"/>')
    # 빛줄기는 상징 그림 쪽에만 둔다(글자 위로 지나지 않게)
    for x0, x1, x2 in [(1080, 900, 1120), (1230, 1260, 1500)]:
        add(f'<polygon points="{x0 - 6},0 {x0 + 6},0 {x2},{H} {x1},{H}" fill="url(#beam)"/>')
    cw = width(group, 30) + 56
    add(f'<rect x="{TX}" y="82" width="{cw:.0f}" height="56" rx="28" fill="{WHITE}"/>')
    text(TX + cw / 2, 121, group, 30, 800, P, "middle")


def title(s, accent=WHITE):
    """굵은 제목 한 줄. '이름: 설명' 꼴이면 이름을 강조색으로 쓴다."""
    if ": " in s:
        head, rest = s.split(": ", 1)
        s = f'<tspan fill="{accent}">{head}</tspan><tspan dx="18">{rest}</tspan>'
    text(TX - 2, 218, s, 56, 900, WHITE, extra=' letter-spacing="-1.5"')


def big(parts):
    """큰 숫자 한 줄. parts = (글자, 크기, 색, 투명도, 앞 간격)."""
    spans = []
    for s, size, fill, op, dx in parts:
        opa = f' fill-opacity="{op}"' if op is not None else ""
        d = f' dx="{dx}"' if dx else ""
        spans.append(f'<tspan font-size="{size}" fill="{fill}"{opa}{d}>{s}</tspan>')
    add(f'<text x="{TX - 6}" y="{BASE}" font-weight="900" letter-spacing="-3">{"".join(spans)}</text>')


def headline(l1, l2, accent=O):
    """숫자 없는 카드의 큰 문구 두 줄. {…}로 감싼 낱말은 강조색."""
    for y, s in ((338, l1), (BASE + 6, l2)):
        s = s.replace("{", f'<tspan fill="{accent}">').replace("}", "</tspan>")
        text(TX - 4, y, s, 86, 900, WHITE, extra=' letter-spacing="-2.5"')


def warn_icon(x, y):
    """경고 세모(글리프 대신 직접 그린다). (x, y)는 글자 기준선 왼쪽."""
    add(f'<path d="M{x + 13} {y - 22} L{x + 26.5} {y + 2} H{x - 0.5} Z" fill="{O}" stroke="{O}" stroke-width="2.8" stroke-linejoin="round"/>')
    add(f'<rect x="{x + 11.5}" y="{y - 13.5}" width="3" height="8.2" rx="1.5" fill="{P2}"/>')
    add(f'<circle cx="{x + 13}" cy="{y - 1.6}" r="1.85" fill="{P2}"/>')


def conds(lines):
    """조건 줄(작은 글씨). {…}는 전·후 숫자라 굵은 흰 글자, '!'로 시작하면 경고 줄."""
    y = 520 if len(lines) > 1 else 540
    for line in lines:
        if line.startswith("!"):
            warn_icon(TX, y)
            text(TX + 38, y, line[1:], 27, 800, WHITE)
        else:
            s = line.replace("{", f'<tspan font-weight="800" fill-opacity="1">').replace("}", "</tspan>")
            text(TX, y, s, 27, 600, WHITE, opacity=0.78)
        y += 44


def bars(items, unit=None):
    """전후 막대. 0에서 시작, 막대 위에 값. items = (값, 값 글자, 아래 이름, 색)."""
    base, top, bw, gap = 438, 220, 112, 56
    mx = max(v for v, *_ in items)
    x = SCX - (len(items) * bw + (len(items) - 1) * gap) / 2
    for v, vt, label, fill in items:
        h = top * v / mx
        add(f'<rect x="{x:.1f}" y="{base - h:.1f}" width="{bw}" height="{h:.1f}" rx="8" fill="{fill}"/>')
        text(x + bw / 2, base - h - 14, vt, 40, 900, WHITE, "middle")
        text(x + bw / 2, base + 34, label, 24, 800, WHITE, "middle", 0.85)
        x += bw + gap
    if unit:
        text(SCX, 150, unit, 22, 700, WHITE, "middle", 0.75)


def save(cid):
    add("</svg>")
    (HERE / f"card-{cid}.svg").write_text("\n".join(o), encoding="utf-8")
    made.append(cid)


# ───────── T1 Gateway ─────────
frame("T1", "트러블슈팅", "③ (Gateway 동시 처리 상한: 제때 끝낸 요청 1,304 → 1,696건/초 +30%, 초당 2,000건, 같은 날 1회, 성공률 89.04 → 85.17%)")
title("Gateway: 같은 서버로 제때 끝낸 요청", GATEWAY)
big([("+30", 200, GATEWAY, None, 0), ("%", 112, GATEWAY, None, 6)])
conds(["{1,304 → 1,696건/초} · 초당 2,000건 · 같은 날 1회", "대신 성공률 {89.04 → 85.17%}"])
bars([(1304, "1,304", "전", GREY), (1696, "1,696", "후", GATEWAY)], "제때 끝낸 요청(건/초)")
save("T1")

# ───────── T2 대기열 ─────────
frame("T2", "트러블슈팅", "3-2 보조 1 (입장 속도 초당 50 유지 96.7%, 3,000명, 120초, 1회)")
title("대기열: 번호표로 줄 세우기", QUEUE)
big([("96.7", 200, QUEUE, None, 0), ("%", 112, QUEUE, None, 6)])
conds(["입장 속도 초당 50 유지", "3,000명 · 120초 · 1회"])
# 상징: 줄 선 사람들(점)이 문을 지나 일정한 간격으로 들어가는 모습
gy = 330
for r in range(3):
    for c in range(4):
        add(f'<circle cx="{1010 + c * 52}" cy="{gy - 52 + r * 52}" r="19" fill="{WHITE}" fill-opacity="{0.3 + 0.12 * c:.2f}"/>')
add(f'<path d="M1222 {gy - 120} V{gy - 34} M1222 {gy + 34} V{gy + 120}" stroke="{WHITE}" stroke-width="12" stroke-linecap="round"/>')
arrow(1196, 1256, gy, WHITE, 6, 11)
for c in range(2):
    add(f'<circle cx="{1296 + c * 60}" cy="{gy}" r="21" fill="{QUEUE}"/>')
save("T2")

# ───────── T3 좌석 선점 ─────────
frame("T3", "트러블슈팅", "② (좌석·선점 단계 실패 403·310명대 → 24·12명, 약 20분의 1, 같은 날 묶음 비교, 각 2회)")
title("좌석 선점: 좌석·선점 단계 실패", SEAT)
big([("약", 76, WHITE, 0.92, 0), ("20", 200, SEAT, None, 12), ("분의", 96, SEAT, None, 6), ("1", 200, SEAT, None, 10)])
conds(["{403·310명대 → 24·12명}", "같은 날 묶음 비교 · 각 2회"])
# 상징: 좌석 배치도. 붉은 칸(실패)이 하나만 남은 모습
for r in range(4):
    for c in range(5):
        x, y = 1040 + c * 66, 200 + r * 66
        if (r, c) == (1, 3):
            add(f'<rect x="{x}" y="{y}" width="52" height="52" rx="12" fill="{SEAT}"/>')
            add(f'<path d="M{x + 17} {y + 17} l18 18 M{x + 35} {y + 17} l-18 18" stroke="{P2}" stroke-width="5" stroke-linecap="round"/>')
        else:
            add(f'<rect x="{x}" y="{y}" width="52" height="52" rx="12" fill="{WHITE}" fill-opacity="{0.9 if (r + c) % 3 else 0.45}"/>')
save("T3")

# ───────── T4 결제 ─────────
frame("T4", "트러블슈팅", "①, 3-4 (결제 서버 강제 종료 F1: PG 원장 승인 34건 = 결제 DB 승인 34건, SAGA 보상 약 0.14초 시연 1건)")
title("결제: 결과를 모를 때도 돈과 예매 일치", PAY)
big([("34", 200, PAY, None, 0), ("=", 150, WHITE, None, 26), ("34", 200, PAY, None, 26)])
conds(["결제 서버 강제 종료 뒤 PG 원장 승인 34건 = DB 34건", "거절 뒤 약 0.14초에 좌석 반환(시연 1건)"])
# 상징: PG 원장과 DB가 같다는 표시
for cx, label in ((1070, "PG"), (1300, "DB")):
    add(f'<rect x="{cx - 75}" y="250" width="150" height="150" rx="28" fill="{WHITE}"/>')
    text(cx, 346, label, 60, 900, P, "middle")
add(f'<path d="M1163 312 H1207 M1163 340 H1207" stroke="{PAY}" stroke-width="10" stroke-linecap="round"/>')
text(1070, 438, "원장", 24, 800, WHITE, "middle", 0.85)
text(1300, 438, "결제 기록", 24, 800, WHITE, "middle", 0.85)
save("T4")

# ───────── T5 추첨 자동결제 ─────────
frame("T5", "트러블슈팅", "④ (추첨 자동결제 당첨 약 2,000건 약 11분 → 4분 안 100%, 처리 초당 3.2 → 9.4건 약 3배, 측정일 다름 11/10 → 11/13)")
title("추첨 자동결제")
big([("약", 76, WHITE, 0.92, 0), ("3", 200, LOTTERY, None, 12), ("배", 112, LOTTERY, None, 6)])
conds(["2,000건 {약 11분 → 4분 안 100%} · 처리 초당 {3.2 → 9.4건}", "!측정일 다름(11/10 → 11/13)"])
bars([(3.2, "3.2", "전", GREY), (9.4, "9.4", "후", LOTTERY)], "처리(초당 건)")
save("T5")

# ───────── T6 넘지 못한 한계 ─────────
frame("T6", "트러블슈팅", "3-5, 1-b (추첨 직후 선점 p95 +90% 미달 1회, 오픈 순간 대기열 진입이 상한 거절의 약 87% 미해결)")
title("넘지 못한 한계")
big([("미달", 84, WHITE, None, 0), ("1", 190, O, None, 14), ("·", 84, WHITE, 0.6, 22), ("미해결", 84, WHITE, None, 22), ("1", 190, O, None, 14)])
conds(["추첨 직후 선점 p95 +90%(1회)", "오픈 순간 대기열 진입이 상한 거절의 약 87%"])
# 상징: 넘지 못한 벽(점선 위로 못 간 화살표)
add(f'<path d="M1050 250 H1350" stroke="{WHITE}" stroke-width="8" stroke-linecap="round" stroke-dasharray="26 20"/>')
for cx, top in ((1120, 300), (1280, 330)):
    add(f'<path d="M{cx} 440 V{top}" stroke="{O}" stroke-width="12" stroke-linecap="round"/>')
    add(f'<path d="M{cx - 24} {top + 24} L{cx} {top} L{cx + 24} {top + 24}" fill="none" stroke="{O}" stroke-width="12" stroke-linecap="round" stroke-linejoin="round"/>')
save("T6")

# ───────── D6 서비스는 3개로 ─────────
frame("D6", "결정", "ADR 0034 (서비스 5 → 3: User·Reservation·Payment, 대기열·추첨은 모듈, AI 상담은 따로. 측정값 아님)")
title("서비스는 3개로")
big([("5", 200, WHITE, 0.55, 0), ("→", 130, WHITE, None, 22), ("3", 200, O, None, 22)])
conds(["처음 안 5개 → User·Reservation·Payment", "대기열·추첨은 모듈, AI 상담은 따로 · 측정값 아님"])
# 상징: 흐린 상자 5개가 또렷한 상자 3개로
for i in range(5):
    add(f'<rect x="{1026 + i * 72}" y="200" width="56" height="56" rx="14" fill="{WHITE}" fill-opacity="0.35"/>')
add(f'<path d="M{SCX} 276 V318" stroke="{WHITE}" stroke-width="6" stroke-linecap="round"/>')
add(f'<path d="M{SCX - 12} 308 L{SCX} 320 L{SCX + 12} 308" fill="none" stroke="{WHITE}" stroke-width="6" stroke-linecap="round" stroke-linejoin="round"/>')
for i in range(3):
    add(f'<rect x="{1056 + i * 104}" y="344" width="80" height="80" rx="18" fill="{WHITE}"/>')
    add(f'<rect x="{1076 + i * 104}" y="378" width="40" height="12" rx="6" fill="{O if i == 1 else P}"/>')
save("D6")

# ───────── C1 화면으로 보는 이선좌 ─────────
frame("C1", "화면", "원장 숫자 없음(화면 소개). 목업은 drafts/fable/flow.py의 네 화면을 썸네일 크기로 단순화")
title("화면으로 보는 이선좌")
headline("선착순 {3장},", "추첨 {1장}")
conds(["대기열 → 좌석 → 결제", "추첨은 당첨되면 자동결제"])
PW_, PH_, PG_ = 122, 250, 30
px0, py0 = 1380 - (4 * PW_ + 3 * PG_), 196


def phone(i, label):
    x = px0 + i * (PW_ + PG_)
    add(f'<rect x="{x}" y="{py0}" width="{PW_}" height="{PH_}" rx="22" fill="{INK}"/>')
    add(f'<rect x="{x + 7}" y="{py0 + 7}" width="{PW_ - 14}" height="{PH_ - 14}" rx="16" fill="{WHITE}"/>')
    add(f'<rect x="{x + 18}" y="{py0 + 22}" width="12" height="12" rx="3" fill="{P}"/>')
    add(f'<rect x="{x + 36}" y="{py0 + 25}" width="34" height="6" rx="3" fill="{INK}" fill-opacity="0.8"/>')
    text(x + PW_ / 2, py0 + PH_ + 36, label, 25, 800, WHITE, "middle")
    return x, py0


# 대기열: 내 순번(굵은 막대)과 진행 막대
x, y = phone(0, "대기열")
add(f'<rect x="{x + 28}" y="{y + 92}" width="66" height="22" rx="6" fill="{INK}"/>')
add(f'<rect x="{x + 20}" y="{y + 134}" width="82" height="9" rx="4.5" fill="#E1E4EA"/>')
add(f'<rect x="{x + 20}" y="{y + 134}" width="50" height="9" rx="4.5" fill="{P}"/>')
add(f'<rect x="{x + 20}" y="{y + 168}" width="82" height="48" rx="8" fill="#F4F5F8"/>')
# 좌석: 좌석 칸과 고른 자리
x, y = phone(1, "좌석")
for r in range(5):
    for c in range(5):
        col = P if (r, c) in ((2, 2), (3, 3)) else ("#C2255C", "#C2255C", "#D9480F", "#D9480F", "#2B8A3E")[r] if (r * 5 + c) % 4 else "#E1E4EA"
        add(f'<rect x="{x + 21 + c * 17}" y="{y + 58 + r * 17}" width="13" height="13" rx="3" fill="{col}"/>')
add(f'<rect x="{x + 20}" y="{y + 168}" width="82" height="48" rx="8" fill="#EEEEFB"/>')
check(x + PW_ / 2, y + 192, 13, P)
# 결제: 좌석 두 줄, 합계, 결제 단추
x, y = phone(2, "결제")
for k in range(2):
    add(f'<rect x="{x + 20}" y="{y + 60 + k * 36}" width="82" height="28" rx="7" fill="#F4F5F8"/>')
    add(f'<rect x="{x + 26}" y="{y + 68 + k * 36}" width="12" height="12" rx="3" fill="#D9480F"/>')
add(f'<rect x="{x + 54}" y="{y + 146}" width="48" height="12" rx="4" fill="{INK}"/>')
add(f'<rect x="{x + 20}" y="{y + 176}" width="82" height="34" rx="8" fill="{P}"/>')
add(f'<rect x="{x + 40}" y="{y + 190}" width="42" height="6" rx="3" fill="{WHITE}"/>')
# 추첨: 당첨 체크와 자동결제 카드
x, y = phone(3, "추첨")
check(x + PW_ / 2, y + 96, 26, "#2B8A3E")
add(f'<rect x="{x + 32}" y="{y + 136}" width="58" height="10" rx="5" fill="{INK}"/>')
add(f'<rect x="{x + 20}" y="{y + 168}" width="82" height="48" rx="8" fill="#F4F5F8"/>')
add(f'<rect x="{x + 28}" y="{y + 180}" width="34" height="24" rx="5" fill="{INK}"/>')
add(f'<rect x="{x + 33}" y="{y + 187}" width="9" height="7" rx="2" fill="{O}"/>')
# 화면 사이 화살표(선착순 세 화면)와 추첨 앞 가름 점선
for i in range(2):
    ax = px0 + (i + 1) * PW_ + i * PG_ + PG_ / 2
    add(f'<path d="M{ax - 6} {py0 + 113} L{ax + 6} {py0 + 125} L{ax - 6} {py0 + 137}" fill="none" stroke="{WHITE}" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>')
dx_ = px0 + 3 * PW_ + 2.5 * PG_
add(f'<path d="M{dx_} {py0 + 10} V{py0 + PH_ - 10}" stroke="{WHITE}" stroke-opacity="0.6" stroke-width="3" stroke-linecap="round" stroke-dasharray="3 10"/>')
save("C1")

# ───────── C2 AI 예매 상담과 운영자 화면 ─────────
frame("C2", "화면", "원장 숫자 없음(화면 소개). 조건 줄: 규정 문서 7개, 출처 인용, 장애 시 검색 모드")
title("AI 예매 상담과 운영자 화면")
headline("상담이 멈춰도", "{예매는 그대로}")
conds(["규정 문서 7개 · 출처 인용 · 장애 시 검색 모드"])
# 상징: 질문 말풍선과 출처가 붙은 답 말풍선
add(f'<path d="M1150 196 h190 a26 26 0 0 1 26 26 v44 a26 26 0 0 1 -26 26 h-10 l14 26 l-44 -26 h-150 a26 26 0 0 1 -26 -26 v-44 a26 26 0 0 1 26 -26 z" fill="{WHITE}" fill-opacity="0.35"/>')
add(f'<rect x="1156" y="226" width="150" height="12" rx="6" fill="{WHITE}"/>')
add(f'<rect x="1156" y="252" width="96" height="12" rx="6" fill="{WHITE}"/>')
add(f'<path d="M1046 322 h230 a26 26 0 0 1 26 26 v84 a26 26 0 0 1 -26 26 h-170 l-44 26 l14 -26 h-30 a26 26 0 0 1 -26 -26 v-84 a26 26 0 0 1 26 -26 z" fill="{WHITE}"/>')
add(f'<rect x="1052" y="352" width="200" height="12" rx="6" fill="{P}"/>')
add(f'<rect x="1052" y="378" width="150" height="12" rx="6" fill="{P}" fill-opacity="0.55"/>')
add(f'<rect x="1052" y="408" width="92" height="30" rx="15" fill="{AI}"/>')
text(1098, 430, "출처", 20, 800, INK, "middle")
save("C2")

# ───────── A1 AI 판단은 사람이 한다 ─────────
frame("A1", "AI", "origin/dev ai-judgments 공통 표 11/16 저녁: 212건 중 거부 71건(굵게 68 + 3) 33.5%")
title("AI 판단은 사람이 한다")
big([("212", 124, WHITE, None, 0), ("건 중", 62, WHITE, 0.92, 8), ("거부", 62, WHITE, None, 22), ("71", 200, AI, None, 14), ("건", 100, AI, None, 4)])
conds(["팀 공통 판단 표 기준 33.5%", "수용 46.7% · 부분 수용 17.5% · 보류 2.4%"])
# 상징: 212건 가운데 71건(33.5%)을 채운 고리
R = 92
C = 2 * 3.141592653589793 * R
add(f'<circle cx="1250" cy="330" r="{R}" fill="none" stroke="{WHITE}" stroke-opacity="0.3" stroke-width="34"/>')
add(f'<circle cx="1250" cy="330" r="{R}" fill="none" stroke="{AI}" stroke-width="34" stroke-dasharray="{C * 71 / 212:.1f} {C:.1f}" transform="rotate(-90 1250 330)"/>')
text(1250, 322, "거부", 26, 800, WHITE, "middle", 0.85)
text(1250, 362, "33.5%", 36, 900, WHITE, "middle")
save("A1")

# ───────── A2 AI가 틀렸던 사례 ─────────
frame("A2", "AI", "7-2 #2 (AI 추천 SKIP LOCKED 구현 뒤 C2 500건 성공 83 → 56건, lock_timeout 50ms는 78·87건, 로컬)")
title("AI가 틀렸던 사례")
big([("83", 130, WHITE, 0.7, 0), ("→", 110, WHITE, None, 16), ("56", 200, AI, None, 16), ("건", 100, AI, None, 4)])
conds(["AI 추천 SKIP LOCKED를 구현해 잰 선점 성공 수 · 500건 · 로컬", "잠금 대기 50ms로 78·87건"])
bars([(83, "83", "전", GREY), (56, "56", "AI 추천", AI)], "선점 성공(건)")
save("A2")

# ───────── A3 Synthetic Data ─────────
frame("A3", "AI", "2절 (Synthetic Data: LLM이 설계한 가상 사용자 3,000명, 시나리오 비교이며 개선 전후가 아님)")
title("Synthetic Data")
headline("균일 부하가 놓친", "{오픈 몰림}", AI)
conds(["LLM이 설계한 가상 사용자 3,000명", "시나리오 비교(개선 전후 아님)"])
# 상징: 평평한 균일 부하(점선)와 오픈 순간 솟는 몰림(실선). 모양만 보이는 그림이라 눈금·값이 없다
add(f'<path d="M1030 440 H1370" stroke="{WHITE}" stroke-opacity="0.5" stroke-width="4" stroke-linecap="round"/>')
add(f'<path d="M1040 368 H1360" stroke="{WHITE}" stroke-opacity="0.85" stroke-width="6" stroke-linecap="round" stroke-dasharray="16 14"/>')
add(f'<path d="M1040 430 C1080 430 1088 210 1112 210 C1140 210 1150 400 1200 414 C1260 428 1300 430 1360 430" fill="none" stroke="{AI}" stroke-width="10" stroke-linecap="round"/>')
text(1362, 350, "균일", 22, 800, WHITE, "end", 0.85)
text(1140, 206, "오픈", 22, 800, AI)
save("A3")

# ───────── I1 인프라·배포·관측 ─────────
frame("I1", "인프라", "3-6 (main 머지 → 배포 완료 4분 35초, 11/5 릴리스 실측, 실패 시 직전 버전 자동 되돌림)")
title("인프라·배포·관측")
big([("4", 200, INFRA, None, 0), ("분", 100, INFRA, None, 6), ("35", 200, INFRA, None, 18), ("초", 100, INFRA, None, 6)])
conds(["main 머지 → 배포 완료 · 11/5 실측", "실패하면 직전 버전 자동 되돌림"])
# 상징: 머지에서 배포 완료까지 한 줄, 실패하면 되돌아가는 점선
ny = 300
add(f'<path d="M1086 {ny} H1314" stroke="{WHITE}" stroke-width="8" stroke-linecap="round"/>')
add(f'<circle cx="1070" cy="{ny}" r="34" fill="{WHITE}"/>')
add(f'<circle cx="1070" cy="{ny}" r="13" fill="{P}"/>')
check(1330, ny, 34, INFRA, P2)
text(1070, ny - 54, "머지", 24, 800, WHITE, "middle", 0.9)
text(1330, ny - 54, "배포 완료", 24, 800, WHITE, "middle", 0.9)
add(f'<path d="M1330 {ny + 50} C1330 {ny + 120} 1070 {ny + 120} 1070 {ny + 56}" fill="none" stroke="{WHITE}" stroke-opacity="0.8" stroke-width="5" stroke-linecap="round" stroke-dasharray="12 12"/>')
add(f'<path d="M1058 {ny + 70} L1070 {ny + 54} L1082 {ny + 70}" fill="none" stroke="{WHITE}" stroke-opacity="0.8" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>')
text(SCX, ny + 144, "실패 시 되돌림", 22, 800, WHITE, "middle", 0.85)
save("I1")

# 갤러리 카드 실제 크기(318×146) 미리보기
TITLES = {"T1": "Gateway: 같은 서버로 제때 끝낸 요청", "T2": "대기열: 번호표로 줄 세우기", "T3": "좌석 선점: 좌석·선점 단계 실패",
          "T4": "결제: 결과를 모를 때도 돈과 예매 일치", "T5": "추첨 자동결제", "T6": "넘지 못한 한계", "D6": "서비스는 3개로",
          "C1": "화면으로 보는 이선좌", "C2": "AI 예매 상담과 운영자 화면", "A1": "AI 판단은 사람이 한다", "A2": "AI가 틀렸던 사례",
          "A3": "Synthetic Data", "I1": "인프라·배포·관측"}
cells = "".join(f'<div class="c"><img src="card-{c}.png" width="318" height="146"><p>{c} · {TITLES[c]}</p></div>' for c in made)
(HERE / "cards-gallery.html").write_text(
    '<!doctype html><meta charset="utf-8"><style>body{margin:0;padding:24px;width:1352px;background:#FBFBFD;display:flex;flex-wrap:wrap;gap:16px;'
    "font-family:Pretendard,'Noto Sans KR',sans-serif}.c{width:318px;background:#fff;border:1px solid #E1E4EA;border-radius:10px;overflow:hidden}"
    ".c img{display:block}.c p{margin:0;padding:10px 12px;font-size:14px;font-weight:600;color:#14161E;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}</style>" + cells,
    encoding="utf-8")
print("svg ok", len(made))


def shot(src, png, w, h, scale):
    """Edge 헤드리스로 찍는다. 파일을 쓰기 전에 돌아오는 때가 있어 생길 때까지 기다리고, 안 생기면 다시 시도한다."""
    png.unlink(missing_ok=True)
    for _ in range(3):
        subprocess.run([EDGE, "--headless=new", "--disable-gpu", f"--window-size={w},{h}", f"--force-device-scale-factor={scale}",
                        f"--screenshot={png}", src.as_uri()], stderr=subprocess.DEVNULL, stdout=subprocess.DEVNULL)
        for _ in range(20):
            if png.exists() and png.stat().st_size > 0:
                return
            time.sleep(0.5)
    raise SystemExit(f"PNG 실패: {png.name}")


if "--svg" not in sys.argv:
    for c in made:
        shot(HERE / f"card-{c}.svg", HERE / f"card-{c}.png", W, H, 2)
    rows = -(-len(made) // 4)
    shot(HERE / "cards-gallery.html", HERE / "cards-gallery.png", 1400, 24 * 2 + rows * 188 + (rows - 1) * 16, 1)
    print("png ok")
