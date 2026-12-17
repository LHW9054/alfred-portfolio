#!/usr/bin/env python3
"""데모 앱용 일본어 Localizable.strings 만들기.

alfred/ios 의 Swift 코드에서 한국어 글을 모아 ja_app.py 번역표와 맞춘다.
  python3 i18n/make-strings.py <alfred 폴더> <출력 .strings>
번역이 없는 글은 끝에 목록으로 알려 준다(그 글은 데모 앱에서 한국어로 보임).
SwiftUI 의 Text("…\\(n)…") 은 키가 "%lld"/"%@" 로 바뀌므로 둘 다 넣는다.
"""
import itertools
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from ja_app import JA  # noqa: E402

KO = re.compile(r"[\uac00-\ud7a3]")


def literals(code):
    """한 줄에서 "..." 글자 덩어리를 \\( ... ) 째로 꺼냄 (괄호 안의 따옴표도 견딤)"""
    out, i, n = [], 0, len(code)
    while i < n:
        if code.startswith("//", i):
            break
        if code[i] != '"':
            i += 1
            continue
        j, buf, parts = i + 1, "", []
        while j < n and code[j] != '"':
            if code.startswith("\\(", j):
                depth, k = 1, j + 2
                while k < n and depth:
                    depth += {"(": 1, ")": -1}.get(code[k], 0)
                    k += 1
                parts.append(buf)
                buf = ""
                j = k
                continue
            if code[j] == "\\" and j + 1 < n:
                buf += code[j:j + 2]
                j += 2
                continue
            buf += code[j]
            j += 1
        parts.append(buf)
        out.append(parts)
        i = j + 1
    return out


def esc(s):
    return s.replace("\\", "\\\\").replace('"', '\\"').replace("\n", "\\n")


def main():
    root, dest = Path(sys.argv[1]), Path(sys.argv[2])
    files = sorted(root.glob("ios/App/*.swift")) + sorted(root.glob("ios/Shared/*.swift")) + sorted(root.glob("ios/Widget/*.swift"))
    entries, missing = {}, []
    for f in files:
        for line in f.read_text().splitlines():
            for parts in literals(line):
                ko = "{}".join(parts)
                if not KO.search(ko):
                    continue
                ja = JA.get(ko)
                if ja is None:
                    if ko not in missing:
                        missing.append(ko)
                    continue
                holes = len(parts) - 1
                ja_parts = ja.split("{}")
                if len(ja_parts) != holes + 1:
                    missing.append(ko + "  (자리 수가 다름)")
                    continue
                for specs in itertools.product(["%@", "%lld", "%lf"], repeat=holes) if holes else [()]:
                    key = parts[0] + "".join(s + p for s, p in zip(specs, parts[1:]))
                    val = ja_parts[0] + "".join(f"%{k + 1}${s[1:]}" + p for k, (s, p) in enumerate(zip(specs, ja_parts[1:])))
                    entries[key] = val
    # \( L("…") ) 처럼 글 안에 들어 있는 L 도 확인
    for f in files:
        for ko in re.findall(r'L\("((?:[^"\\]|\\.)*)"\)', f.read_text()):
            if KO.search(ko) and ko not in JA and ko not in missing:
                missing.append(ko)
    # 코드에서 못 찾은 번역(서버가 보내는 분류·띠 이름 등)도 넣어 둠 — L(…) 로 보여 줄 때 쓰임
    for ko, ja in JA.items():
        if "{}" not in ko:
            entries.setdefault(ko, ja)
    dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_text("".join(f'"{esc(k)}" = "{esc(v)}";\n' for k, v in entries.items()), encoding="utf-8")
    # 한국어는 코드의 글 그대로: 빈 번역표만 있으면 앱이 한국어를 고를 수 있음
    ko_dest = dest.parent.parent / "ko.lproj" / dest.name
    ko_dest.parent.mkdir(parents=True, exist_ok=True)
    ko_dest.write_text("", encoding="utf-8")
    print(f"일본어 {len(entries)}줄 → {dest}")
    if missing:
        print(f"번역 없음 {len(missing)}개 (데모 앱에서 한국어로 보임):")
        for m in missing:
            print("  ", m)


if __name__ == "__main__":
    main()
