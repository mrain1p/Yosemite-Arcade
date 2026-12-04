# ui.py : print the texts of a uiautomator dump, top to bottom, with the focused item marked.
# tv.sh runs it after every key sequence; on its own:
#
#   adb shell uiautomator dump /sdcard/ui.xml && adb pull /sdcard/ui.xml
#   python -X utf8 tests/device/ui.py ui.xml
#
# Env UI_MAX = how many lines to print (default 60).
# A healthy run prints one line per text on screen ("  >> " in front of the focused view and everything
# inside it), then "FOCUS: <texts inside the focused view> <its bounds>", or "FOCUS: none".
# "no ui dump" = the file is missing or not XML (uiautomator fails while a stream or a web view is in front).
import sys, os, xml.etree.ElementTree as ET
try:
    t = ET.parse(sys.argv[1])
except Exception as e:
    print("no ui dump", e); sys.exit()
def tx(n):
    return (n.get("text") or "").strip().replace("\n", " / ")
foc = None
for n in t.iter("node"):
    if n.get("focused") == "true":
        foc = n
inside = set(id(c) for c in foc.iter("node")) if foc is not None else set()
out = [("  >> " if id(n) in inside else "     ") + tx(n)[:120] for n in t.iter("node") if tx(n)]
print("\n".join(out[:int(os.environ.get("UI_MAX", "60"))]))
if foc is not None:
    print("FOCUS:", " | ".join(tx(c) for c in foc.iter("node") if tx(c))[:200] or "(no text)", foc.get("bounds"))
else:
    print("FOCUS: none")
