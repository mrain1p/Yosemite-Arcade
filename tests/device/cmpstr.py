# cmpstr.py : did a mechanical code move lose or change anything? Compares every string literal ("...") in
# the old version of some Java files (read from git) with the ones in the files as they are now, as
# multisets: a literal that was there 3 times must still be there 3 times, wherever it moved to.
# Written after a class split whose search-and-replace had rewritten text INSIDE strings
# ("/streaming/api/a.session/context"): it compiled, and a feature was dead.
#
#   python tests/device/cmpstr.py [--rev REV] --old PATH [PATH...] --new FILE [FILE...]
#   python tests/device/cmpstr.py --old app/java/com/yosemite/arcade/StreamActivity.java \
#          --new app/java/com/yosemite/arcade/StreamActivity.java app/java/com/yosemite/arcade/StreamParty.java
#
# --old = repo paths as they were at REV (default HEAD; read with `git show REV:PATH`, run it from the repo
# root), --new = the files on disk now. Run it BEFORE committing the move.
#
# A healthy run prints "only in old:" and "only in new:" with nothing under either, and exits 0.
# Anything listed (exit 1) is a string that vanished, appeared, or changed count: explain each one.
# It sees string literals only: not character literals, numbers, names, or the order things run in.
import argparse, io, re, subprocess, sys
from collections import Counter

ap = argparse.ArgumentParser(description="compare string literals before and after a mechanical move")
ap.add_argument("--rev", default="HEAD", help="git revision holding the old files (default HEAD)")
ap.add_argument("--old", nargs="+", required=True, help="repo paths of the files before the move")
ap.add_argument("--new", nargs="+", required=True, help="files on disk after the move")
args = ap.parse_args()

sys.stdout.reconfigure(errors="replace")   # a Windows console can't print every character
st = re.compile(r'"(?:\\.|[^"\\\n])*"')
old = ""
for p in args.old:
    r = subprocess.run(["git", "show", args.rev + ":" + p], capture_output=True)
    if r.returncode != 0:
        sys.exit("git show %s:%s failed: %s" % (args.rev, p, r.stderr.decode("utf-8", "replace").strip()))
    old += r.stdout.decode("utf-8")
new = "".join(io.open(p, encoding="utf-8").read() for p in args.new)
a, b = Counter(st.findall(old)), Counter(st.findall(new))
gone, came = a - b, b - a
print("only in old:"); [print("  ", k[:150], ("x%d" % n) if n > 1 else "") for k, n in gone.items()]
print("only in new:"); [print("  ", k[:150], ("x%d" % n) if n > 1 else "") for k, n in came.items()]
sys.exit(1 if gone or came else 0)
