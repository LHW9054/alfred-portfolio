#!/usr/bin/env python3
"""포트폴리오 데모용 가짜 데이터 만들기 (12/15)

실제 사람·금액·가게와 상관없는 숫자예요. 같은 날 다시 돌리면 같은 값이 나와요(난수 씨앗 고정).

  python3 make-data.py files          → local-data/ledger-2026.json · ledger-2027.json (가계부 처음 값)
  python3 make-data.py push [주소]     → 지갑·고정지출·습관·주짓수·몸무게·D-day 를 데모 서버에 넣음
                                              (기본 http://localhost:8200, 이 맥 안에서는 열쇠 없이 들어감)
"""
import datetime as dt
import json
import random
import sys
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
TODAY = dt.date.today()
R = random.Random(2026)
TS = 2  # updated_at = 2: 서버가 처음 만든 기본 행(1)은 이기고, 데모에서 화면으로 고치면 항상 그 값이 이김


def ch(table, row_id, **data):
    return {"kind": table, "id": row_id, "updatedAt": TS, "deleted": False, "data": data}


def d(x):
    return x.isoformat()


# ───────────────────────── 가계부 처음 값 (Numbers 양식) ─────────────────────────
def ledger_2026():
    rows = []

    def row(m, tbl, cat, label, amount, qty=None, total=None):
        r = {"month": m, "tbl": tbl, "cat": cat, "label": label, "amount": amount, "qty": qty}
        if tbl == "ASSET":
            r["total"] = total
        rows.append(r)

    price = 26000
    for m in range(1, 13):
        row(m, "INCOME", "고정수입", "給与", 265000)
        row(m, "INCOME", "변동수입", "賞与金" if m in (6, 12) else "通勤手当", 380000 if m in (6, 12) else 7400)
        row(m, "INCOME", "기타수입", "年末調整" if m == 12 else "-", 18000 if m == 12 else 0)
        for label, amt in (("관리비", 7400 + R.randrange(0, 4000, 100)), ("통신비", 2970), ("교통비", 4000 + R.randrange(0, 3000, 100)),
                           ("구독비", 1180), ("식재료", 32000 + R.randrange(0, 5800, 100)), ("운동", 9800), ("미용", 4400 if m % 2 else 0), ("옷", R.choice([0, 0, 3990, 6990]))):
            row(m, "JPY_EXP", "LIFE", label, amt)
        if m in (3, 8, 11):
            row(m, "JPY_EXP", "EXTRA", {3: "家電の買い替え", 8: "夏の旅行", 11: "家族へのプレゼント"}[m], {3: 24800, 8: 46000, 11: 11500}[m])
        row(m, "SAVE", "S_SAVE1", "생활안전금", 57000)
        row(m, "SAVE", "S_SAVE1", "비상사태용", 26000)
        row(m, "SAVE", "S_SAVE2", "현금", 20000)
        row(m, "SAVE", "S_YOUTH", "적금A", 287000)
        row(m, "SAVE", "S_HOUSING", "적금B", 97000)
        row(m, "KRW", "IN", "円から両替", 386000)
        row(m, "KRW", "OUT", "積立へ振替", 386000)
        price = int(price * (1 + R.uniform(-0.02, 0.04)))
        qty = 10 + m
        row(m, "ASSET", "투자", "全世界株式インデックス", price, float(qty), price * qty)
        row(m, "ASSET", "투자", "현금", 0, None, 143000 + m * 20000)
    return {
        "year": 2026, "form": "2026", "source": "demo",
        "setting": {"base_month": TODAY.month if TODAY.year == 2026 else 12, "tight_threshold": 20000},
        "goals": {"INCOME": 3650000, "SAVE": 1270000, "KRW": 4800000},
        "carryover": [{"key": "S_SAVE1", "amount": 113000}, {"key": "S_SAVE2", "amount": 26000},
                      {"key": "S_YOUTH", "amount": 1460000}, {"key": "S_HOUSING", "amount": 600000}],
        "rows": rows,
    }


def ledger_2027():
    plan = {"INC_FIXED": 268000, "INC_VAR": 7400, "JS_CASH_LIFE": 20000, "JS_CASH_EMERG": 10000, "JS_STOCK": 14000,
            "JS_GOLD": 5000, "EX_FX": 38000, "EX_UTIL_ELEC": 5300, "EX_UTIL_GAS": 4000, "EX_LIFE_TRANS": 5000,
            "EX_LIFE_SUB": 1180, "EX_LIFE_GYM": 9800, "EX_LIFE_BEAUTY": 2200, "EX_GROC": 25000, "EX_SPEC_CLOTHES": 3000,
            "EX_SPEC_LOTTO": 0, "KS_KAKAO": 47000, "KS_YOUTH": 287000, "KS_HOUSING": 97000}
    entries = []
    for m in range(1, 13):
        for code, amt in plan.items():
            if code == "INC_VAR" and m in (6, 12):
                amt = 380000
            entries.append({"month": m, "code": code, "label": "", "amount": amt})
    return {
        "year": 2027, "source": "demo",
        "setting": {"base_month": 1, "tight_threshold": 20000},
        "goals": {"CASH": 360000, "STOCK": 180000, "GOLD": 57000, "Q1": 3, "Q2": 3, "Q3": 3, "Q4": 3},
        "carryover": [{"key": "KS_YOUTH", "amount": 5100000}, {"key": "KS_HOUSING", "amount": 1800000},
                      {"key": "KS_KAKAO", "amount": 287000}],
        "entries": entries,
    }


# ───────────────────────── 지갑 · 습관 · 운동 · 일정 ─────────────────────────
CATS = [("식비", ["コンビニ", "スーパー", "オンライン"], (380, 1470)), ("카페·간식", ["コンビニ", "カフェ"], (150, 650)),
        ("생활", ["ドラッグストア", "ダイソー"], (110, 2200)), ("교통", ["駅"], (180, 600)), ("취미", ["オンライン", "本屋"], (800, 3500))]


def changes():
    start = TODAY.replace(day=1) - dt.timedelta(days=62)
    start = start.replace(day=1)
    out = []
    acc = lambda i, name, kind, role, inb, bal, sort, **k: out.append(ch(
        "money_account", i, name=name, kind=kind, role=role, in_budget=inb, opening_balance=bal,
        opening_date=d(start), sort=sort, memo=None, **{"pay_day": None, "pay_account": None, **k}))
    acc("acc-cash", "現金", "CASH", "POCKET", True, 18000, 1)
    acc("acc-main", "給与口座", "BANK", "SAVE", False, 1280000, 3)
    acc("acc-living", "生活費口座", "BANK", "LIVING", False, 11500, 4)
    acc("acc-card", "クレジットカード", "CARD", None, False, 0, 5, pay_day=27, pay_account="acc-living")

    fx = lambda i, name, flow, amt, cur, day, acc_, cat: out.append(ch(
        "money_fixed", i, name=name, flow=flow, amount=amt, currency=cur, pay_day=day, account_id=acc_,
        category=cat, sort=len(out), active=True, memo=None))
    fx("in-salary", "給与", "IN", 265000, "JPY", 15, "acc-main", "월급")
    fx("in-commute", "通勤手当", "IN", 7400, "JPY", 15, "acc-main", "수당")
    fx("fx-elec", "電気代", "OUT", 5200, "JPY", 13, "acc-living", "공과금")
    fx("fx-gas", "ガス代", "OUT", 3900, "JPY", 13, "acc-living", "공과금")
    fx("fx-phone", "通信費", "OUT", 2970, "JPY", 12, "acc-living", "통신")
    fx("fx-yt", "動画サブスク", "OUT", 1180, "JPY", 9, "acc-card", "구독")
    fx("fx-bjj", "ジム会費", "OUT", 9800, "JPY", 12, "acc-living", "운동")
    fx("fx-kr-saving", "韓国の積立", "OUT", 287000, "KRW", 1, None, "적금")

    # 월급날(15일): 월급 → 월급 통장, 용돈 → 현금, 생활비 → 생활비 통장 ('용돈 뺐어요'·'생활비통장에 넣었어요' 누른 것과 같음)
    m = start
    while m <= TODAY:
        pay = m.replace(day=15)
        if pay.weekday() >= 5:
            pay -= dt.timedelta(days=pay.weekday() - 4)   # 주말이면 앞 금요일
        if pay <= TODAY:
            ym = pay.strftime("%Y-%m")
            tx = lambda i, kind, a, to, amt, cat: out.append(ch(
                "money_tx", i, tx_date=d(pay), kind=kind, account_id=a, to_account=to, amount=amt, place=None, item=None,
                category=cat, essential=False, planned=False, bill_month=None, memo=None))
            tx(f"fxtx-{ym}-in-salary", "INCOME", "acc-main", None, 265000, "월급")
            tx(f"demo-pocket-{ym}", "TRANSFER", "acc-main", "acc-cash", 45000, "용돈")
            tx(f"demo-living-{ym}", "TRANSFER", "acc-main", "acc-living", 23000, "생활비")
        # 생활비 통장에서 나가는 고정 지출 (고정지출 화면에서 '지불 완료'로 보임)
        for c in [c for c in out if c["kind"] == "money_fixed"]:
            f = c["data"]
            if f["flow"] != "OUT" or f["currency"] != "JPY" or f["account_id"] != "acc-living" or not f["pay_day"]:
                continue
            due = m.replace(day=f["pay_day"])
            if due <= TODAY:
                out.append(ch("money_tx", f"fxtx-{due.strftime('%Y-%m')}-{c['id']}", tx_date=d(due), kind="EXPENSE",
                              account_id="acc-living", to_account=None, amount=f["amount"], place=None, item=f["name"],
                              category=f["category"], essential=True, planned=False, bill_month=None, memo=None))
        m = (m.replace(day=28) + dt.timedelta(days=5)).replace(day=1)

    # 매일 지출 (현금 위주, 가끔 카드) — 오늘까지
    n = 0
    day = start
    while day < TODAY:   # 오늘은 아래에서 따로 (발표할 때 등급이 🟢 양호로 보이게)
        for _ in range(R.choice([0, 1, 1, 2, 2, 3])):
            cat, places, (lo, hi) = R.choice(CATS)
            card = R.random() < 0.2
            n += 1
            out.append(ch("money_tx", f"demo-tx-{n:04d}", tx_date=d(day), kind="EXPENSE",
                          account_id="acc-card" if card else "acc-cash", to_account=None,
                          amount=R.randrange(lo, hi, 10), place=R.choice(places), item=None, category=cat,
                          essential=cat in ("식비", "교통"), planned=False, bill_month=None, memo=None))
        day += dt.timedelta(days=1)
    for k, (cat, place, amt) in enumerate([("식비", "コンビニ", 540), ("카페·간식", "カフェ", 390)]):
        out.append(ch("money_tx", f"demo-tx-today-{k}", tx_date=d(TODAY), kind="EXPENSE", account_id="acc-cash", to_account=None,
                      amount=amt, place=place, item=None, category=cat, essential=cat == "식비", planned=False, bill_month=None, memo=None))

    # 습관: 기상·금연·금주 (가끔 실패)
    out.append(ch("habit_setting", "me", wake_target="07:00", bed_target="23:30", sleep_hours=7.0,
                  smoke_start=d(TODAY - dt.timedelta(days=46)), drink_start=d(TODAY - dt.timedelta(days=12))))
    slept = {}
    for i in range(181, -1, -1):
        x = TODAY - dt.timedelta(days=i)
        late = i and R.random() < 0.28          # 늦게 잔 날은 공부도 덜 하게 (분석 화면에서 차이가 보이도록)
        slept[x] = not late
        out.append(ch("habit_day", d(x), day=d(x), bed_time=f"0{R.randrange(0, 2)}:{R.randrange(10, 59):02d}" if late else f"23:{R.randrange(0, 29):02d}",
                      wake_time=f"07:{R.randrange(20, 59):02d}" if late else f"06:{R.randrange(35, 59):02d}",
                      no_smoke=i <= 46 or R.random() < 0.8, no_drink=not (i and x.weekday() in (4, 5) and R.random() < 0.45), memo=None))

    # 주짓수
    out.append(ch("bjj_profile", "me", belt="흰띠", stripes=3, started_on=d(TODAY - dt.timedelta(days=330)),
                  last_stripe_on=d(TODAY - dt.timedelta(days=70))))
    techs = ["ガードパス", "腕十字", "三角絞め", "スイープ", "バックテイク", "チョーク", "エスケープ"]
    k = 0
    notes = ["脇を締めるのを忘れない", "呼吸を止めないこと", "組み手を先に取る", None, None]
    for i in range(175, -1, -1):
        x = TODAY - dt.timedelta(days=i)
        if i == 0 or x.weekday() in (1, 3, 5) and R.random() < 0.8:
            k += 1
            out.append(ch("bjj_session", f"demo-bjj-{k:03d}", session_date=d(x), class_type="道着",
                          took_class=True, duration_min=90, techniques=R.choice(techs),
                          sparring_rounds=R.randrange(2, 6), sparring_note=None, memo=R.choice(notes)))
    ws = TODAY - dt.timedelta(days=(TODAY.weekday() - 1) % 7)  # 이번 주 화요일
    out.append(ch("bjj_week", d(ws), week_start=d(ws), title="ガードパスの基本", memo=None, done=False))
    for n, t in enumerate(["バックテイクとチョーク", "ハーフガードからのスイープ", "腕十字の連携", "エスケープ総復習"]):
        w = ws + dt.timedelta(days=7 * (n + 1))
        out.append(ch("bjj_week", d(w), week_start=d(w), title=t, memo=None, done=False))
    for n, t in enumerate(["クローズドガード", "サイドコントロール", "三角絞めの入り方"]):
        w = ws - dt.timedelta(days=7 * (n + 1))
        out.append(ch("bjj_week", d(w), week_start=d(w), title=t, memo=None, done=n != 1))
    out.append(ch("bjj_competition", "demo-comp-1", name="春の交流大会", comp_date=d(TODAY + dt.timedelta(days=101)), location="東京",
                  division="白帯 -70kg", result=None, memo=None))

    # 몸무게
    out.append(ch("body_profile", "me", height_cm=175.0, birth_date="1990-04-01"))
    out.append(ch("body_goal", "current", target_kg=68.0, target_date=d(TODAY + dt.timedelta(days=90)), memo=None))
    kg = 76.6
    for i in range(119, -1, -1):
        x = TODAY - dt.timedelta(days=i)
        kg += R.uniform(-0.34, 0.26)
        if i == 0 or R.random() < 0.8:
            out.append(ch("body_weight", d(x), record_date=d(x), kg=round(kg, 1), memo=None))

    # 식단 (하루 합계)
    meals = ["卵3個・おにぎり / 鶏むね定食 / サラダ", "オートミール / そば / 焼き魚定食", "ヨーグルト / カレー / 豆腐と味噌汁", "トースト / 親子丼 / 鍋"]
    for i in range(29, -1, -1):
        x = TODAY - dt.timedelta(days=i)
        if R.random() < 0.85 or i == 0:
            out.append(ch("body_meal", f"meal-{d(x)}", meal_date=d(x), kcal=R.randrange(1750, 2350, 10), protein=R.randrange(85, 140), memo=R.choice(meals)))

    # 공부: 과목 · 기록 · 단어
    subjects = [("資格試験", "#4f74c4", ["過去問を1回分", "間違えた問題の見直し", "SQLの復習"]), ("英語", "#2f9e78", ["リスニング", "単語50個", "短い記事を読む"]),
                ("プログラミング", "#c98a1b", ["Springのテストを書く", "SwiftUIの練習", "設計の本を読む"])]
    for n, (name, color, _) in enumerate(subjects):
        out.append(ch("study_subject", f"demo-sub-{n + 1}", name=name, color=color, goal_min=30, sort=n + 1, active=True, memo=None))
    k = 0
    for i in range(170, -1, -1):
        x = TODAY - dt.timedelta(days=i)
        if i > 11 and R.random() > (0.72 if slept[x] else 0.35):
            continue
        for name, _, todo in R.sample(subjects, R.choice([1, 1, 2])):
            k += 1
            out.append(ch("study_log", f"demo-study-{k:03d}", study_date=d(x), subject=name, minutes=R.choice([15, 30, 30, 45, 60, 90]), content=R.choice(todo)))
    words = [("improve", "ɪmˈpruːv", "改善する", "Small steps improve your life."), ("consistent", "kənˈsɪstənt", "一貫した", "Be consistent."),
             ("estimate", "ˈestɪmeɪt", "見積もる", "Estimate the cost first."), ("reliable", "rɪˈlaɪəbl", "信頼できる", "A reliable server."),
             ("constraint", "kənˈstreɪnt", "制約", "Work within the constraints."), ("deploy", "dɪˈplɔɪ", "配備する", "We deploy on Fridays?"),
             ("latency", "ˈleɪtənsi", "遅延", "Low latency matters."), ("concise", "kənˈsaɪs", "簡潔な", "Keep it concise."),
             ("trade-off", "ˈtreɪdɔːf", "両立しない関係", "Every design has a trade-off."), ("resolve", "rɪˈzɑːlv", "解決する", "Resolve the conflict.")]
    for n, (w, r, m_, e) in enumerate(words):
        out.append(ch("study_word", f"demo-word-{n + 1:02d}", subject="英語", word=w, reading=r, meaning=m_, example=e,
                      right_cnt=R.randrange(0, 7), wrong_cnt=R.randrange(0, 3), last_quiz=None))

    # 일정
    for n, (days_, hm, title, memo) in enumerate([(0, "19:30", "柔術クラス", None), (1, "10:00", "歯医者", "保険証を忘れない"), (2, "20:00", "オンライン勉強会", "15分だけ発表"),
                                                  (4, "12:00", "友だちとランチ", None), (6, "09:00", "模擬試験", "時計を持っていく"), (9, "18:30", "忘年会", None), (13, "08:40", "出張", "朝の新幹線"), (-3, "11:00", "美容院", None)]):
        x = TODAY + dt.timedelta(days=days_)
        out.append(ch("schedule_event", f"demo-event-{n + 1}", title=title, start_at=f"{d(x)}T{hm}", end_at=None, all_day=False,
                      remind_min=60, memo=memo, done=days_ < 0))

    # D-day
    for i, (title, days, cat, pin) in enumerate((("資格試験", 200, "STUDY", True), ("韓国旅行", 40, "TRAVEL", True),
                                                  ("免許更新", 120, "ETC", False))):
        out.append(ch("schedule_dday", f"demo-dday-{i + 1}", title=title, target_date=d(TODAY + dt.timedelta(days=days)),
                      category=cat, repeat_type="NONE", pinned=pin, memo=None))
    for n, (text, tag) in enumerate([("小さな記録の積み重ねが大きな変化になる", "習慣"), ("完璧より、続けること", "習慣"), ("急いでいる日ほど、ゆっくり始める", "朝"),
                                     ("負けた理由は、次の練習メニュー", "柔術"), ("使う前に、一晩だけ待つ", "お金")]):
        out.append(ch("life_quote", f"demo-quote-{n + 1}", quote_date=d(TODAY - dt.timedelta(days=n * 9)), text=text, tag=tag))
    return out


def main():
    cmd = sys.argv[1] if len(sys.argv) > 1 else "files"
    if cmd == "files":
        out = HERE / "local-data"
        out.mkdir(exist_ok=True)
        (out / "ledger-2026.json").write_text(json.dumps(ledger_2026(), ensure_ascii=False, indent=1))
        (out / "ledger-2027.json").write_text(json.dumps(ledger_2027(), ensure_ascii=False, indent=1))
        print("가계부 처음 값:", out)
    elif cmd == "push":
        url = (sys.argv[2] if len(sys.argv) > 2 else "http://localhost:8200").rstrip("/") + "/api/sync/push"
        if "localhost" not in url and "127.0.0.1" not in url:
            sys.exit("데모 데이터는 이 맥의 데모 서버(localhost)에만 넣어요")
        if ":8100" in url:
            sys.exit("8100 은 개인용 서버예요. 데모 서버(8200)에만 넣어요")
        cs = changes()
        for i in range(0, len(cs), 500):
            req = urllib.request.Request(url, data=json.dumps({"changes": cs[i:i + 500]}).encode(),
                                         headers={"Content-Type": "application/json"})
            print(urllib.request.urlopen(req, timeout=30).read().decode())
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
