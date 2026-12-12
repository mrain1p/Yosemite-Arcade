"""Every pop-up the app can show, read out of the source: where it is, what kind, its words, and what looks off.

    python tests/popups.py                 a table by kind, with the flagged ones marked
    python tests/popups.py --flags         only the ones a rule flags
    python tests/popups.py --json          the same as JSON (the review page reads this)

It finds the calls that put something over a screen: questions and menus (Dlg.confirm, Ui.dialog, Dlg.Builder),
short notes (Toasts.show / person, Overlays.notice, a screen's own notice()), and cards from other people
(PlayingWatch's card / artCard / gameCard). Words are the string literals of the call; anything worked out while
the app runs shows as "…". It reads code, so it lists what CAN show, not what did. The rules it flags by are at
the bottom (FLAGS): each is a rule of the pop-up standard in the arcade-design skill.
"""
import json, os, re, sys

SRC = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "java", "com", "yosemite", "arcade")
SKIP = {"Popups.java", "PopupsActivity.java"}  # the samples are not pop-ups of the app
PLUMBING = {"Ui.java", "Overlays.java", "Toasts.java", "Dlg.java"}  # the homes: a call there with no words of its own is not a pop-up

CALLS = [  # (regex that ends at the opening bracket, kind)
    (r"Dlg\.confirm\(", "question"),
    (r"(?:Ui\.dialog|new Dlg\.Builder)\(", "dialog"),
    (r"Toasts\.(?:show|person)\(", "note"),
    (r"Overlays\.notice\(", "note in a game"),
    (r"(?<![\w.])(?:host|h|screen|notes)\.notice\(", "note in a game"),
    (r"(?<![\w.])(?:card|artCard)\(a, \"", "card"),
    (r"PlayingWatch\.gameCard\(", "card in a game"),
]


def call_end(s, i):
    """Index just past the bracket that closes the one before s[i]."""
    depth, q = 1, None
    while i < len(s):
        c = s[i]
        if q:
            if c == "\\": i += 1
            elif c == q: q = None
        elif c in "\"'": q = c
        elif c == "(": depth += 1
        elif c == ")":
            depth -= 1
            if depth == 0: return i + 1
        i += 1
    return i


def split_args(a):
    out, depth, q, cur = [], 0, None, ""
    i = 0
    while i < len(a):
        c = a[i]
        if q:
            cur += c
            if c == "\\": i += 1; cur += a[i]
            elif c == q: q = None
        elif c in "\"'": q = c; cur += c
        elif c in "([{": depth += 1; cur += c
        elif c in ")]}": depth -= 1; cur += c
        elif c == "," and depth == 0: out.append(cur.strip()); cur = ""
        else: cur += c
        i += 1
    if cur.strip(): out.append(cur.strip())
    return out


LIT = re.compile(r'"((?:[^"\\]|\\.)*)"')


def words(expr):
    """The literals of an expression joined, with … where the app fills something in."""
    if expr is None: return ""
    parts = LIT.findall(expr)
    if not parts: return "…" if expr.strip() not in ("null", "") else ""
    rest = LIT.sub("", expr).strip(" +()")
    txt = "…".join(p for p in parts) if rest else "".join(parts)
    txt = txt.encode().decode("unicode_escape", "ignore") if "\\u" in txt else txt
    return txt.replace('\\"', '"').replace("\\n", " ")


def chain(s, end):
    """The builder calls that follow a dialog: .setMessage(...).setItems(...) ... up to show()/create()."""
    got, i = {}, end
    while True:
        m = re.match(r"\s*\.(\w+)\(", s[i:])
        if not m: break
        j = call_end(s, i + m.end())
        got.setdefault(m.group(1), []).append(s[i + m.end():j - 1])
        i = j
    return got


def scan():
    rows = []
    for name in sorted(os.listdir(SRC)):
        if not name.endswith(".java") or name in SKIP: continue
        s = open(os.path.join(SRC, name), encoding="utf-8").read()
        for rx, kind in CALLS:
            for m in re.finditer(rx, s):
                line_start = s.rfind("\n", 0, m.start()) + 1
                before = s[line_start:m.start()]
                if before.lstrip().startswith(("//", "*", "/*")) or re.search(r"\b(static|private|void)\b[^;=]*$", before): continue
                end = call_end(s, m.end())
                args = split_args(s[m.end():end - 1])
                line = s.count("\n", 0, m.start()) + 1
                r = {"file": name, "line": line, "kind": kind, "title": "", "body": "", "buttons": [], "rows": "", "tone": "", "ms": ""}
                if kind == "question":
                    r["title"], r["body"] = words(args[1]), words(args[2])
                    r["buttons"] = [words(args[3]), words(args[4])]
                    r["tone"] = "loses something" if len(args) > 5 and args[5] == "true" else ""
                elif kind == "dialog":
                    c = chain(s, end)
                    r["title"] = words(args[1]) if len(args) > 1 else ""
                    r["body"] = words((c.get("setMessage") or c.get("setSubtitle") or [None])[0])
                    for b in ("setNegativeButton", "setNeutralButton", "setPositiveButton"):
                        if b in c: r["buttons"].append(words(split_args(c[b][0])[0]))
                    if "setSingleChoiceItems" in c: r["rows"] = "pick one"
                    elif "setMultiChoiceItems" in c: r["rows"] = "pick several"
                    elif "setItems" in c: r["rows"] = "rows with icons" if len(split_args(c["setItems"][0])) > 2 else "rows, words only"
                    if "setView" in c: r["rows"] = (r["rows"] + " + " if r["rows"] else "") + "a form or picture"
                    if "setCorner" in c: r["kind"] = "corner question"
                    if "show" not in c and "create" not in c and not re.match(r"\s*\)?\s*[;)]", s[end:end + 4]): pass
                elif kind.startswith("note"):
                    texts = [a for a in args if LIT.search(a)] or args[-1:]
                    first = args[0]
                    text_arg = next((a for a in args if LIT.search(a)), None)
                    if text_arg is None:  # the words come from a variable
                        text_arg = args[1] if kind == "note" and len(args) > 1 else args[2] if "Overlays" in m.group(0) and len(args) > 2 else args[0]
                    r["title"] = words(text_arg) or "…"
                    tone = re.search(r"Toasts\.(OK|WARN|INFO)", s[m.end():end])
                    r["tone"] = {"OK": "it worked", "WARN": "it didn't", "INFO": ""}.get(tone.group(1), "") if tone else ""
                    ms = [a for a in args if re.fullmatch(r"[\d_]+", a)]
                    r["ms"] = ms[-1].replace("_", "") if ms else ""
                else:  # card: (a, eyebrow, who, [rom…], title, sub, hint, …)
                    lits = [words(a) for a in args[1:] if LIT.search(a)]
                    r["tone"] = lits[0] if lits else ""
                    r["title"] = " · ".join(l for l in lits[1:] if l)
                if name in PLUMBING and r["title"] in ("", "…") and not r["body"]: continue  # it only passes words on
                r["longest"] = max((len(x) for x in r["title"].split("…")), default=0) if " ? " in s[m.end():end] else len(r["title"])
                rows.append(r)
    rows.sort(key=lambda r: (ORDER.index(r["kind"]) if r["kind"] in ORDER else 9, r["file"], r["line"]))
    for r in rows: r["flags"] = [name for name, test in FLAGS if test(r)]
    return rows


ORDER = ["question", "corner question", "dialog", "note", "note in a game", "card", "card in a game"]

SAYS_FAILED = re.compile(r"\b(couldn.t|didn.t|can.t|isn.t|not saved|no free|not sent|without)\b", re.I)
ASKS_YOU = re.compile(r"\b(try again|start it|sign in|scan|pair it|type |pick |open the|press|leave it first|see )", re.I)

FLAGS = [  # (what the page says, the test)
    ("long for a note", lambda r: r["kind"].startswith("note") and r["longest"] > 90),
    ("says it failed, not marked as a warning", lambda r: r["kind"] == "note" and not r["tone"] and SAYS_FAILED.search(r["title"])),
    ("asks you to do something, as plain words", lambda r: r["kind"].startswith("note") and ASKS_YOU.search(r["title"]) and len(r["title"]) > 60),
    ("no tone", lambda r: r["kind"] == "note" and not r["tone"] and not SAYS_FAILED.search(r["title"]) and re.search(r"\b(saved|removed|added|cleared|sent|picked)\b", r["title"], re.I)),
    ("rows of words only", lambda r: r["rows"] == "rows, words only"),
    ("a question with no explanation", lambda r: r["kind"] == "question" and not r["body"]),
    ("only an OK", lambda r: r["kind"] == "dialog" and r["buttons"] == ["OK"]),
]


def main():
    rows = scan()
    if "--json" in sys.argv:
        json.dump(rows, sys.stdout, ensure_ascii=False, indent=1)
        return
    only = "--flags" in sys.argv
    kind = None
    shown = 0
    for r in rows:
        if only and not r["flags"]: continue
        if r["kind"] != kind:
            kind = r["kind"]
            n = sum(1 for x in rows if x["kind"] == kind)
            print(f"\n== {kind} ({n})")
        said = r["title"] + (" | " + r["body"] if r["body"] else "") + (" [" + " / ".join(r["buttons"]) + "]" if r["buttons"] else "")
        extra = " ".join(x for x in (r["rows"], r["tone"], (r["ms"] + " ms") if r["ms"] else "") if x)
        print(f"{r['file']}:{r['line']}  {said[:230]}" + (f"  ({extra})" if extra else "") + ("   << " + "; ".join(r["flags"]) if r["flags"] else ""))
        shown += 1
    flagged = sum(1 for r in rows if r["flags"])
    print(f"\n{len(rows)} pop-ups, {flagged} flagged" + (f", {shown} shown" if only else ""))


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    main()
