#!/bin/bash
# seat-check.sh : say which of the hand-made fixes inside a stream seat container are still there.
#
# The seats (the containers that run the emulators for streaming) carry a few fixes that were made by editing
# files inside the container. Those edits survive a restart, but a re-create or an image update drops them
# without a word. Run this after either, and before blaming the app for a black screen or a wrong pad.
# What each fix is and how to redo it is in the owner's private notes (seat-changes); skill: arcade-server.
#
#   SSH_HOST=<ssh alias> SEATS="<container1> <container2> ..." tests/server/seat-check.sh
#
#   VERBOSE=1        also print what was read for each check (file path, the keys and values found)
#   DOCKER="..."     the docker command on the host when it is not plain "docker"
#   PYTHON=...       the python 3 on this PC (default: python3, then python)
#   SSH_OPTS="..."   extra options for ssh
#
# IT NEVER CHANGES ANYTHING. Every step is a read: `docker exec <seat> true | find | cat | stat` and
# `docker inspect`. Nothing is written on the server, nothing is restarted, no file is copied in.
# The files are read over ssh (one command per ssh call) and looked at on this PC.
#
# One line per check:
#   OK       <seat>: <what>      the fix is there
#   MISSING  <seat>: <what>      it is not: redo it (ask the owner first; every server change needs a yes)
#   UNKNOWN  <seat>: <what>      could not tell (file moved, layout changed, no python here): look by hand
# Exit code: 1 when anything is MISSING; 2 when a seat could not be read at all or the call was wrong; else 0.
#
# The retroarch_platforms.json checks need python 3 on this PC (the file is read here, not on the server).

set -u

usage() {
  echo 'usage: SSH_HOST=<ssh alias> SEATS="<container1> <container2> ..." tests/server/seat-check.sh' >&2
  echo '       (reads only; VERBOSE=1 shows what was read)' >&2
}
if [ -z "${SSH_HOST:-}" ] || [ -z "${SEATS:-}" ]; then usage; exit 2; fi
DOCKER="${DOCKER:-docker}"
VERBOSE="${VERBOSE:-0}"

PY=""
for p in ${PYTHON:-} python3 python; do
  if "$p" -I -c "import json" >/dev/null 2>&1; then PY="$p"; break; fi
done

tmp=$(mktemp -d) || exit 2
trap 'rm -rf "$tmp"' EXIT

ok=0; missing=0; unknown=0; unread=0

say() { # say STATUS seat "what (note)"
  case "$1" in
    OK) ok=$((ok + 1));;
    MISSING) missing=$((missing + 1));;
    *) unknown=$((unknown + 1));;
  esac
  printf '%-8s %s: %s\n' "$1" "$2" "$3"
}
detail() { [ "$VERBOSE" = "1" ] && printf '           %s\n' "$1"; return 0; }

# One read on the server: one ssh call, one command. Its output goes to the file $1, its errors to $tmp/err.
# Returns the command's own exit code (255 = ssh itself failed).
rd() {
  local out="$1"; shift
  # shellcheck disable=SC2086
  ssh -n -o BatchMode=yes -o ConnectTimeout=15 ${SSH_OPTS:-} "$SSH_HOST" "$*" >"$out" 2>"$tmp/err"
}
why() { tr -d '\r' <"$tmp/err" | tr '\n' ' ' | cut -c1-160; }

# ---- retroarch_platforms.json (the broker's list of RetroArch consoles: core and core options per console) ----
# Read on this PC. The file's exact layout is not assumed: the console's entry is looked up by its slug, then
# the keys are searched inside that entry. An entry that can't be found is UNKNOWN, not MISSING.
read -r -d '' PLATFORMS_PY <<'PYEOF'
import json, sys

verbose = len(sys.argv) > 1 and sys.argv[1] == "1"
problem = sys.argv[2] if len(sys.argv) > 2 else ""

DS = [("nds", "Nintendo DS"), ("nintendo-dsi", "Nintendo DSi")]
CHECKS = [
    ("sega-pico", "Sega Pico: core picodrive (black picture without it)", [("core", "core", "picodrive")]),
    ("sega32", "32X: six-button pads (picodrive_input1 / 2)",
     [("eq", "picodrive_input1", "6 button pad"), ("eq", "picodrive_input2", "6 button pad")]),
    ("psx", "PlayStation: left stick steers as the D-pad, pads 1-4",
     [("eq", "swanstation_Controller%d_AnalogDPadInDigitalMode" % n, "true") for n in (1, 2, 3, 4)]),
]
for slug, name in DS:
    CHECKS.append((slug, name + ": layout label off", [("eq", "melonds_show_current_layout", "disabled")]))
    # the notes record these three only as "mic_state / lid_state / camera_state": matched by the end of the key
    CHECKS.append((slug, name + ": mic / lid / camera labels off",
                   [("end", "mic_state", "disabled"), ("end", "lid_state", "disabled"), ("end", "camera_state", "disabled")]))

# Sharper 3D on a 1080p stream: without these the cores draw at the console's own size
CHECKS.append(("psx", "PlayStation: 5x size, true colour, polygon fix",
               [("eq", "swanstation_GPU_ResolutionScale", "5"), ("eq", "swanstation_GPU_TrueColor", "true"),
                ("eq", "swanstation_GPU_PGXPEnable", "true")]))
CHECKS.append(("n64", "Nintendo 64: drawn at 1440x1080", [("eq", "mupen64plus-43screensize", "1440x1080")]))
for slug, name in DS:
    CHECKS.append((slug, name + ": 3D drawn at 4x (OpenGL)",
                   [("eq", "melonds_render_mode", "opengl"), ("eq", "melonds_opengl_resolution", "4")]))
CHECKS.append(("psp", "PSP: drawn at 1920x1088", [("eq", "ppsspp_internal_resolution", "1920x1088")]))

# Consoles the image's table does not have: the whole entry was added by hand, so "no entry" means MISSING.
ADDED = {"acpc", "pocket-challenge-v2"}
CHECKS.append(("acpc", "Amstrad CPC: entry added, core cap32", [("core", "core", "cap32")]))
# .m3u first: a game folder's .m3u carries the start command for a disk that does not start by itself
CHECKS.append(("acpc", "Amstrad CPC: .m3u first in the extension list",
               [("eq", "extensions", "['.m3u', '.dsk', '.sna', '.cdt', '.cpr']")]))
# .m3u first: a multi-disk game folder is launched from its playlist, so the core gets every disk of the game
CHECKS.append(("amiga", "Amiga: .m3u first in the extension list",
               [("eq", "extensions", "['.m3u', '.adf', '.adz', '.dms', '.ipf', '.hdf', '.hdz', '.lha']")]))
# 2 MB chip memory: a playlist fills four drives, which use up an Amiga 500's own chip memory
CHECKS.append(("amiga", "Amiga: 2 MB chip memory (puae_chipmem_size 4)", [("eq", "puae_chipmem_size", "4")]))
CHECKS.append(("pocket-challenge-v2", "Pocket Challenge V2: entry added under RomM's slug, core mednafen_wswan",
               [("core", "core", "mednafen_wswan")]))
# a game's score on the picture's first line sat flush on the edge: the core draws its top and bottom border
CHECKS.append(("sg1000", "SG-1000: top and bottom border shown (genesis_plus_gx_overscan top/bottom)",
               [("eq", "genesis_plus_gx_overscan", "top/bottom")]))
# a cartridge dumped in two parts is a game folder of .0 + .1; EmuSCV boots the .0 and reads the .1 beside it
CHECKS.append(("epoch-super-cassette-vision", "Super Cassette Vision: .0 in the extension list (two-part carts)",
               [("eq", "extensions", "['.cart', '.bin', '.rom', '.0']")]))
# consoles only MAME runs: their RomM folders carry MAME's system names; softlists off so the file is the cartridge
ADDED |= {"casio-pv-1000", "creativision", "rca-studio-ii", "visicom"}
for slug, name in (("casio-pv-1000", "PV-1000"), ("creativision", "CreatiVision"), ("rca-studio-ii", "RCA Studio II"), ("visicom", "Visicom")):
    CHECKS.append((slug, name + ": entry added, core mame, softlists off",
                   [("core", "core", "mame"), ("eq", "mame_softlists_enable", "disabled")]))
# seven more, 2026-12-10 (seat-changes 1k): six on MAME (folders gmaster, pockchal, supracan; vsmile, leapster, beena)
ADDED |= {"vsmile", "leapster", "beena", "super-acan", "hartung", "pocket-challenge-w", "studybox"}
for slug, name in (("vsmile", "V.Smile"), ("leapster", "Leapster"), ("beena", "Beena"), ("super-acan", "Super A'Can"),
                   ("hartung", "Game Master"), ("pocket-challenge-w", "Pocket Challenge W")):
    CHECKS.append((slug, name + ": entry added, core mame, softlists off",
                   [("core", "core", "mame"), ("eq", "mame_softlists_enable", "disabled")]))
# Study Box: Mesen; the tapes are .studybox (Mesen spots the tape by its header; BIOS system/StudyBox.bin)
CHECKS.append(("studybox", "Study Box: entry added, core mesen", [("core", "core", "mesen")]))
# three more, 2026-12-11 (seat-changes 1l). Game.com has two cartridge slots (cart1 / cart2), so a loose file cannot
# start: each game is a folder with a one-line .cmd launch file, and .cmd is the entry's only extension.
ADDED |= {"game-dot-com", "adventure-vision", "casio-loopy"}
CHECKS.append(("game-dot-com", "Game.com: entry added, core mame, starts the game's .cmd launch file",
               [("core", "core", "mame"), ("eq", "extensions", "['.cmd']")]))
for slug, name in (("adventure-vision", "Adventure Vision"), ("casio-loopy", "Casio Loopy")):
    CHECKS.append((slug, name + ": entry added, core mame, softlists off",
                   [("core", "core", "mame"), ("eq", "mame_softlists_enable", "disabled")]))

def out(status, what, note=""):
    print("%s\t%s\t%s" % (status, what, note))

def info(text):
    if verbose:
        print("INFO\t%s\t" % text)

if not problem:
    try:
        data = json.loads(sys.stdin.buffer.read().decode("utf-8", "replace"))
    except Exception as e:
        problem = "the file is not readable JSON (%s)" % ascii(str(e))[:80]
if problem:
    for slug, what, _ in CHECKS:
        out("UNKNOWN", "retroarch_platforms.json: " + what, problem)
    sys.exit(0)

NAME_KEYS = ("slug", "platform", "platform_slug", "fs_slug", "name", "id")

def find_entry(node, slug, path="", depth=0):
    """The console's entry: a dict key equal to the slug, or an item that names it. Breadth first, 4 levels."""
    queue = [(node, path, depth)]
    while queue:
        n, p, d = queue.pop(0)
        if isinstance(n, dict):
            if slug in n:
                return n[slug], (p + " > " if p else "") + slug
            for k in NAME_KEYS:
                if n.get(k) == slug:
                    return n, p or "(top)"
            for k, v in n.items():
                if isinstance(v, list) and slug in v and k.lower() in ("slugs", "platforms", "aliases"):
                    return n, p or "(top)"
            if d < 4:
                for k, v in n.items():
                    if isinstance(v, (dict, list)):
                        queue.append((v, (p + " > " if p else "") + str(k), d + 1))
        elif isinstance(n, list) and d < 4:
            for i, v in enumerate(n):
                if isinstance(v, (dict, list)):
                    queue.append((v, "%s[%d]" % (p, i), d + 1))
    return None, ""

def walk(node, path=""):
    if isinstance(node, dict):
        for k, v in node.items():
            p = (path + " > " if path else "") + str(k)
            yield str(k), v, p
            for x in walk(v, p):
                yield x
    elif isinstance(node, list):
        for i, v in enumerate(node):
            for x in walk(v, "%s[%d]" % (path, i)):
                yield x

def norm(v):
    if isinstance(v, bool):
        return "true" if v else "false"
    return str(v).strip().lower()

def flat(v):
    if isinstance(v, (list, tuple)):
        return [s for x in v for s in flat(x)]
    if isinstance(v, dict):
        return [s for x in v.values() for s in flat(x)]
    return [norm(v)]

for slug, what, wants in CHECKS:
    label = "retroarch_platforms.json: " + what
    entry, where = find_entry(data, slug)
    if entry is None:
        if slug in ADDED:
            out("MISSING", label, "no entry for '%s': add it again" % slug)
        else:
            out("UNKNOWN", label, "no entry for '%s' found in the file: its layout may have changed" % slug)
        continue
    if isinstance(entry, dict):
        info("%s: entry at [%s], keys %s" % (slug, where, ascii(sorted(str(k) for k in entry.keys()))[:300]))
    else:
        info("%s: entry at [%s] = %s" % (slug, where, ascii(entry)[:200]))
    bad, unsure, seen = [], [], []
    for kind, key, want in wants:
        if kind == "core":
            if isinstance(entry, dict):
                exact = [(k, v, p) for k, v, p in walk(entry) if k == "core"]
                cands = exact or [(k, v, p) for k, v, p in walk(entry)
                                  if "core" in k.lower() and "option" not in k.lower() and not isinstance(v, dict)]
            else:
                cands = [("(value)", entry, where)]
            vals = [s for _, v, _ in cands for s in flat(v)]
            for k, v, p in cands:
                seen.append("%s = %s" % (p, ascii(v)[:120]))
            if not cands:
                unsure.append("no core field in the entry")
            elif not any(want in s for s in vals):
                bad.append("core is %s" % ascii(vals)[:80])
            continue
        hit = None
        for k, v, p in walk(entry):
            if (kind == "eq" and k == key) or (kind == "end" and k.endswith(key)):
                hit = (k, v, p)
                break
        if hit is None:
            if kind == "eq":
                bad.append("%s is not set" % key)
            else:
                unsure.append("no key ending in '%s' (its exact name was not recorded)" % key)
            continue
        seen.append("%s = %s" % (hit[2], ascii(hit[1])[:60]))
        if norm(hit[1]) != want:
            bad.append("%s is %s, wanted \"%s\"" % (hit[0], ascii(hit[1])[:40], want))
    if bad:
        out("MISSING", label, "; ".join(bad))
    elif unsure:
        out("UNKNOWN", label, "; ".join(unsure))
    else:
        out("OK", label)
    for s in seen:
        info(s)
PYEOF

platform_lines() { # platform_lines seat problem-or-empty   (the file, when there is one, is $tmp/platforms.json)
  local seat="$1" problem="$2" st what note src="$tmp/platforms.json"
  if [ -z "$PY" ]; then
    say UNKNOWN "$seat" "retroarch_platforms.json (all its checks): needs python 3 on this PC (set PYTHON=...)"
    return
  fi
  [ -n "$problem" ] && src=/dev/null
  while IFS=$'\t' read -r st what note; do
    note=${note%$'\r'}; what=${what%$'\r'}
    case "$st" in
      INFO) detail "$what";;
      OK|MISSING|UNKNOWN) say "$st" "$seat" "$what${note:+ ($note)}";;
    esac
  done < <("$PY" -I -c "$PLATFORMS_PY" "$VERBOSE" "$problem" <"$src" 2>"$tmp/pyerr")
  if [ -s "$tmp/pyerr" ]; then
    say UNKNOWN "$seat" "retroarch_platforms.json: the reader on this PC failed ($(tr -d '\r' <"$tmp/pyerr" | tail -n 1 | cut -c1-120))"
  fi
}

check_platforms() {
  local seat="$1" path=""
  rd "$tmp/find" "$DOCKER exec $seat find /lsiopy/lib -name retroarch_platforms.json"
  path=$(tr -d '\r' <"$tmp/find" | grep 'webstation_broker' | head -n 1)
  [ -n "$path" ] || path=$(tr -d '\r' <"$tmp/find" | head -n 1)
  if [ -z "$path" ]; then # the broker's python moved: look on the whole container disk (not on mounted folders)
    rd "$tmp/find" "$DOCKER exec $seat find / -xdev -name retroarch_platforms.json"
    path=$(tr -d '\r' <"$tmp/find" | head -n 1)
  fi
  case "$path" in
    /*) case "$path" in *[!A-Za-z0-9_./+-]*) path="";; esac;;
    *) path="";;
  esac
  if [ -z "$path" ]; then
    platform_lines "$seat" "retroarch_platforms.json was not found in the container: the broker may keep its consoles elsewhere now"
    say UNKNOWN "$seat" "retroarch_platforms.json: loaded by the broker (file not found)"
    return
  fi
  detail "file: $path"
  if ! rd "$tmp/platforms.json" "$DOCKER exec $seat cat $path" || [ ! -s "$tmp/platforms.json" ]; then
    platform_lines "$seat" "could not read $path ($(why))"
    say UNKNOWN "$seat" "retroarch_platforms.json: loaded by the broker (file not read)"
    return
  fi
  platform_lines "$seat" ""

  # The broker reads the file at start-up only: an edit made after the seat last started is not in effect yet.
  loaded_check "$seat" "$path" "retroarch_platforms.json: loaded by the broker (the seat started after the file's last edit)"
}

loaded_check() { # loaded_check seat path what : OK when the seat started after the file's last edit
  local seat="$1" path="$2" what="$3" mtime started verdict
  if [ -z "$PY" ]; then say UNKNOWN "$seat" "$what (needs python 3 on this PC)"; return; fi
  rd "$tmp/mtime" "$DOCKER exec $seat stat -c %Y $path"
  rd "$tmp/started" "$DOCKER inspect --format {{.State.StartedAt}} $seat"
  mtime=$(tr -d '\r' <"$tmp/mtime" | head -n 1)
  started=$(tr -d '\r' <"$tmp/started" | head -n 1)
  detail "file last edited (epoch): ${mtime:-?}   seat started: ${started:-?}"
  verdict=$("$PY" -I -c '
import re, sys
from datetime import datetime, timezone
try:
    m = re.match(r"(\d{4})-(\d\d)-(\d\d)T(\d\d):(\d\d):(\d\d)", sys.argv[2])
    start = datetime(*[int(x) for x in m.groups()], tzinfo=timezone.utc).timestamp()
    print("late" if int(sys.argv[1]) > start + 1 else "fine")
except Exception:
    print("unsure")
' "$mtime" "$started" 2>/dev/null | tr -d '\r')
  case "$verdict" in
    fine) say OK "$seat" "$what";;
    late) say MISSING "$seat" "$what (the file was edited after the seat started: the broker still runs the old values until the seat is restarted)";;
    *) say UNKNOWN "$seat" "$what (could not read the two times)";;
  esac
}


# ---- azahar.py (the broker's 3DS launcher) ----
# Started fullscreen (-f) instead of windowed (-w): fullscreen hides Azahar's menu bar and the window title bar,
# which otherwise sit on top of the 3DS picture. (The old labwc window rule and AppRun edit retired 2026-12-06.)
check_azahar() {
  local seat="$1" path="" what="3DS: Azahar starts fullscreen (azahar.py launch line -f)"
  rd "$tmp/find" "$DOCKER exec $seat find /lsiopy/lib -name azahar.py"
  path=$(tr -d '
' <"$tmp/find" | grep 'webstation_broker/emulators' | head -n 1)
  case "$path" in /*) case "$path" in *[!A-Za-z0-9_./+-]*) path="";; esac;; *) path="";; esac
  if [ -z "$path" ] || ! rd "$tmp/azahar.py" "$DOCKER exec $seat cat $path" || [ ! -s "$tmp/azahar.py" ]; then
    say UNKNOWN "$seat" "$what (azahar.py not found or not read)"
    say UNKNOWN "$seat" "azahar.py: loaded by the broker (file not read)"
    return
  fi
  detail "file: $path"
  if grep -qF 'cmd = [binary, "-f", str(rom_path)]' "$tmp/azahar.py"; then say OK "$seat" "$what"
  elif grep -qF 'cmd = [binary, "-w", str(rom_path)]' "$tmp/azahar.py"; then say MISSING "$seat" "$what (still windowed: -w)"
  else say UNKNOWN "$seat" "$what (the launch line changed: look by hand)"; fi
  loaded_check "$seat" "$path" "azahar.py: loaded by the broker (the seat started after the file's last edit)"
}

# ---- /usr/bin/eden (container layer) ----
# A wrapper points Eden's external content folder at the launched game's own folder before each start; without it
# Eden reads every update/DLC file of the whole library first (2+ minutes of black screen).
check_eden_wrapper() {
  local seat="$1" what="Switch: Eden reads only the launched game's folder (/usr/bin/eden wrapper)"
  if ! rd "$tmp/eden" "$DOCKER exec $seat sh -c 'head -c 4000 /usr/bin/eden; echo; test -x /usr/bin/eden.real && echo REAL-OK'"; then
    say UNKNOWN "$seat" "$what (not read)"; return
  fi
  if grep -q 'external_content_dirs' "$tmp/eden" && grep -q '^REAL-OK' "$tmp/eden"; then say OK "$seat" "$what"
  else say MISSING "$seat" "$what (install design/server/eden-launch-wrapper.sh; see seat-changes.md 5)"; fi
}

# ---- RetroArch's own settings (config folder; survives a re-create) ----
# Every key goes to the game: with game focus on "detect" (2) MSX and ZX Spectrum lost Space to fast-forward and an
# Esc closed the game without saving. Esc never quits (the broker quits through stdin), F9 never mutes.
check_retroarch_cfg() {
  local seat="$1" f=/config/.config/retroarch/retroarch.cfg
  if ! rd "$tmp/ra.cfg" "$DOCKER exec $seat cat $f" || [ ! -s "$tmp/ra.cfg" ]; then
    say UNKNOWN "$seat" "RetroArch settings (retroarch.cfg not read)"; return
  fi
  local key want what
  for kv in 'input_auto_game_focus|"1"|keys go to the game, not RetroArch (game focus on)' \
            'input_exit_emulator|"nul"|Esc does not close RetroArch' \
            'input_audio_mute|"nul"|F9 does not mute RetroArch' \
            'audio_latency|"32"|sound buffer 32 ms (default 64)'; do
    key=${kv%%|*}; want=${kv#*|}; what=${want#*|}; want=${want%%|*}
    if grep -qE "^$key = $want\$" "$tmp/ra.cfg"; then say OK "$seat" "RetroArch: $what"
    else say MISSING "$seat" "RetroArch: $what ($key should be $want)"; fi
  done
}

# ---- RetroArch run-ahead, 1 frame on a second copy of the core (config folder; survives a re-create) ----
# The 8- and 16-bit cores whose save states are exact: one frame (about 17 ms) less between a press and the picture.
# Same three lines in each core's own file under config/<core>/; RetroArch reads them at every launch.
check_runahead() {
  local seat="$1" d=/config/.config/retroarch/config core n=0 miss=""
  if ! rd "$tmp/ra.ahead" "$DOCKER exec $seat sh -c 'for c in Mesen Snes9x \"Genesis Plus GX\" Gambatte \"Beetle PCE\" \"Beetle SuperGrafx\" PicoDrive \"Beetle WonderSwan\" \"Beetle NeoPop\"; do f=\"$d/\$c/\$c.cfg\"; if grep -q \"^run_ahead_enabled = .true.\" \"\$f\" 2>/dev/null && grep -q \"^run_ahead_frames = .1.\" \"\$f\" && grep -q \"^run_ahead_secondary_instance = .true.\" \"\$f\"; then echo \"OK \$c\"; else echo \"NO \$c\"; fi; done'"; then
    say UNKNOWN "$seat" "RetroArch: run-ahead 1 frame on the 8/16-bit cores (not read)"; return
  fi
  n=$(grep -c '^OK ' "$tmp/ra.ahead")
  miss=$(grep '^NO ' "$tmp/ra.ahead" | cut -c4- | tr '\n' ',' | sed 's/,$//')
  detail "run-ahead files present for $n of 9 cores"
  if [ "$n" -eq 9 ]; then say OK "$seat" "RetroArch: run-ahead 1 frame on the 8/16-bit cores"
  else say MISSING "$seat" "RetroArch: run-ahead 1 frame on the 8/16-bit cores (missing: $miss; see seat-changes.md)"; fi
}

# ---- Eden's own settings (config folder; survives a re-create) ----
# A game that asks for a name shows the firmware's own keyboard, drawn inside the game: Eden's own keyboard is a
# second window that never gets the focus on a seat, so its highlight stays on "1" while the D-pad moves an unseen
# cursor. The dark theme keeps Eden's other dialogs readable on the seats' dark desktop (white letters on pale keys
# with the light one). A game that asks for controller setup (Diablo III) gets the seat's pads as they are: Eden's
# own Controller Applet is a desktop window a stream can't answer, and the game waited on it for ever.
# Eden rewrites the file on exit and keeps both values.
check_eden_cfg() {
  local seat="$1" f=/config/.config/eden/qt-config.ini
  if ! rd "$tmp/eden.ini" "$DOCKER exec $seat cat $f" || [ ! -s "$tmp/eden.ini" ]; then
    say UNKNOWN "$seat" "Switch: Eden's settings (qt-config.ini not read)"; return
  fi
  local key want what
  for kv in "swkbd_applet_mode|1|the Switch's own keyboard for names (not Eden's window)" \
            "disableControllerApplet|true|controller setup answered by itself (no Controller Applet window)" \
            "theme|colorful_dark|Eden's dark theme (readable dialogs)"; do
    key=${kv%%|*}; want=${kv#*|}; what=${want#*|}; want=${want%%|*}
    if tr -d '\r' <"$tmp/eden.ini" | grep -qxF "$key=$want"; then say OK "$seat" "Switch: $what"
    else say MISSING "$seat" "Switch: $what ($key should be $want, with $key\\default=false)"; fi
  done
}

# ---- Dolphin shows each frame without waiting for the next one (config folder; survives a re-create) ----
# Immediate XFB: about 10 ms less press to picture on Mario Kart: Double Dash (230 -> 217/222 ms, 2026-12-18).
check_dolphin_xfb() {
  local seat="$1" f=/config/.config/dolphin-emu/GFX.ini
  if ! rd "$tmp/gfx.ini" "$DOCKER exec $seat cat $f" || [ ! -s "$tmp/gfx.ini" ]; then
    say UNKNOWN "$seat" "GameCube: Dolphin's GFX.ini not read"; return
  fi
  if tr -d '\r' <"$tmp/gfx.ini" | grep -qx 'ImmediateXFBEnable = True'; then say OK "$seat" "GameCube: Immediate XFB on"
  else say MISSING "$seat" "GameCube: Immediate XFB ([Hacks] ImmediateXFBEnable = True in GFX.ini)"; fi
}

# ---- Eden per-game files for games that take no Pro Controller (config folder; survives a re-create) ----
# Super Mario Party wants single Joy-Cons held sideways, Pokemon Let's Go one held upright. Without its own file such
# a game makes Eden unplug every Pro Controller player, and Eden's controller window waits over the game with OK
# grey. The full check (every binding) is design/server/joycon_games.py <seat> --check; this one reads player 1.
# Eden rewrites the files on exit and keeps both lines.
check_eden_joycon() {
  local seat="$1" d=/config/.config/eden/custom
  local g tid prof name
  for g in "010036B0034E4000|JoyconRightSideways|Super Mario Party" \
           "010003F003A34000|JoyconRightUpright|Pokemon Let's Go, Pikachu!" \
           "0100187003A36000|JoyconRightUpright|Pokemon Let's Go, Eevee!"; do
    tid=${g%%|*}; prof=${g#*|}; name=${prof#*|}; prof=${prof%%|*}
    if ! rd "$tmp/jc.ini" "$DOCKER exec $seat sh -c 'cat $d/$tid.ini 2>/dev/null; true'"; then
      say UNKNOWN "$seat" "Switch: $name's own Joy-Con setup (custom/$tid.ini not read)"; continue
    fi
    if tr -d '\r' <"$tmp/jc.ini" | grep -qxF "player_0_profile_name=$prof" \
       && tr -d '\r' <"$tmp/jc.ini" | grep -qxF "player_0_type=3"; then
      say OK "$seat" "Switch: $name's own Joy-Con setup"
    else
      say MISSING "$seat" "Switch: $name's own Joy-Con setup (custom/$tid.ini; redo with joycon_games.py <seat> --go)"
    fi
  done
}

# ---- PS Vita (Vita3K) ----
# The launcher is our own module in the broker (container layer: an image update drops it). Vita3K itself, its
# library folder and the firmware live in the config folder. A seat without them refuses Vita games.
check_vita3k() {
  local seat="$1" what
  what="PS Vita: Vita3K launcher registered (emulators/vita3k.py + __init__.py)"
  if ! rd "$tmp/v3k" "$DOCKER exec $seat sh -c 'D=\$(ls -d /lsiopy/lib/python3*/site-packages/webstation_broker/emulators); test -f \$D/vita3k.py && echo FILE-OK; grep -c vita3k \$D/__init__.py; true'"; then
    say UNKNOWN "$seat" "$what (not read)"
  elif grep -q '^FILE-OK' "$tmp/v3k" && [ "$(tail -1 "$tmp/v3k")" -ge 2 ] 2>/dev/null; then say OK "$seat" "$what"
  else say MISSING "$seat" "$what (see seat-changes.md 6)"; fi
  what="PS Vita: Vita3K and firmware in the config folder"
  if ! rd "$tmp/v3kd" "$DOCKER exec $seat sh -c 'test -x /config/vita3k/squashfs-root/shared/bin/Vita3K && echo BIN-OK; test -d /config/vita3k/libs && echo LIBS-OK; test -d /config/.local/share/Vita3K/Vita3K/vs0/sys/external && echo FW-OK; true'"; then
    say UNKNOWN "$seat" "$what (not read)"; return
  fi
  if grep -q BIN-OK "$tmp/v3kd" && grep -q LIBS-OK "$tmp/v3kd" && grep -q FW-OK "$tmp/v3kd"; then say OK "$seat" "$what"
  else say MISSING "$seat" "$what (run vita3k_setup.sh in the seat)"; fi
}

# ---- The seat's display (GameCube, Wii and every X program) ----
# The broker starts emulators on display :0. Lock files left in /tmp survive a restart, so Xwayland can come up on
# :1 or :2 instead, and Dolphin then aborts at start (exit -6, "could not connect to display :0"). A start-up script
# in /custom-cont-init.d clears them before the desktop starts (container layer: a re-create drops it).
check_xlocks() {
  local seat="$1" what="Display: stale X locks cleared at start, the seat's screen on :0"
  if ! rd "$tmp/xl" "$DOCKER exec $seat sh -c 'test -x /custom-cont-init.d/10-clear-x-locks && echo SCRIPT-OK; ps -eo args | grep -q \"^Xwayland :0 \" && echo X0-OK; true'"; then
    say UNKNOWN "$seat" "$what (not read)"
  elif grep -q SCRIPT-OK "$tmp/xl" && grep -q X0-OK "$tmp/xl"; then say OK "$seat" "$what"
  else say MISSING "$seat" "$what (see seat-changes.md 7; restart the seat after)"; fi
}

# ---- The seat puts its own fixes back at every start ----
# /custom-cont-init.d is a folder on the Docker host, mounted into every seat, and its second script redoes every
# container-layer change above when it is missing. Without the mount a re-create or image update loses them all
# until someone runs the redo by hand (it happened 2026-12-16 and 2026-12-24).
check_selfheal() {
  local seat="$1" what="Start-up: the seat puts its own fixes back (start-up folder mounted from the host)"
  if ! rd "$tmp/sh" "$DOCKER exec $seat sh -c 'test -x /custom-cont-init.d/20-yosemite-arcade-fixes && echo SCRIPT-OK; grep -q \" /custom-cont-init.d \" /proc/mounts && echo MOUNT-OK; test -f /seat-files/init/seat_redo_all.py && echo FILES-OK; true'"; then
    say UNKNOWN "$seat" "$what (not read)"
  elif grep -q SCRIPT-OK "$tmp/sh" && grep -q MOUNT-OK "$tmp/sh" && grep -q FILES-OK "$tmp/sh"; then say OK "$seat" "$what"
  else say MISSING "$seat" "$what (the two seat-files mounts are not in the seat's compose block: the next re-create loses every fix)"; fi
}

# PicoDrive aborts (exit -6) on Sega Pico games when run-ahead uses a second instance, which the core's own file
# turns on for 32X. A content-folder file beside it turns the second instance off for the sega-pico folder only.
check_pico_runahead() {
  local seat="$1" what="Sega Pico: run-ahead without a second instance (PicoDrive/sega-pico.cfg; games crash at start without it)"
  if ! rd "$tmp/pico" "$DOCKER exec $seat sh -c 'grep -s \"^run_ahead_secondary_instance\" /config/.config/retroarch/config/PicoDrive/sega-pico.cfg; true'"; then
    say UNKNOWN "$seat" "$what (not read)"
  elif grep -q 'false' "$tmp/pico"; then say OK "$seat" "$what"
  else say MISSING "$seat" "$what"; fi
}

# The broker is what starts every game; it runs as the seat's own user. A file put into its package that this user
# cannot read stops it at import and every start on the seat fails at once (2026-12-27, a 750 copy of vita3k.py).
check_broker_up() {
  local seat="$1" what="Launcher: the broker is running (it could read every file in its package)"
  if ! rd "$tmp/br" "$DOCKER exec $seat sh -c 'ps -eo args | grep -q \"[w]ebstation-broker\" && echo BROKER-OK; true'"; then
    say UNKNOWN "$seat" "$what (not read)"
  elif grep -q BROKER-OK "$tmp/br"; then say OK "$seat" "$what"
  else say MISSING "$seat" "$what (docker logs $seat | grep -A3 Traceback)"; fi
}

# ---- Emulators we updated by hand past the image's own build (container layer) ----
# An image update or re-create brings the image's build back; if that is older than ours, put ours back
# (seat_redo.sh does). A newer build in the image is fine: then the hand update is no longer needed.
AZAHAR_MIN="2127.1.1"   # 2026-12-21: fixes Disable Right Eye Rendering slowing games down
LICHII_MIN="715"        # 2026-12-18: build-715 (Lichii 2026.12.1)
at_least() { [ "$(printf '%s\n%s\n' "$2" "$1" | sort -V | head -n 1)" = "$2" ]; } # at_least <have> <min>
check_versions() {
  local seat="$1" have what
  what="3DS: Azahar at least $AZAHAR_MIN"
  if ! rd "$tmp/azv" "$DOCKER exec $seat sh -c 'grep -aoP \"\\d{4}-\\d\\d-\\d\\dT[\\d:]{8}Z\\x00\\K\\d{4}\\.\\d+(\\.\\d+)?\" /opt/azahar/usr/bin/azahar | head -n 1'"; then
    say UNKNOWN "$seat" "$what (not read)"
  else
    have=$(tr -d '\r\n' <"$tmp/azv"); detail "Azahar: ${have:-?}"
    if [ -z "$have" ]; then say UNKNOWN "$seat" "$what (no version found in the binary)"
    elif at_least "$have" "$AZAHAR_MIN"; then say OK "$seat" "$what ($have)"
    else say MISSING "$seat" "$what (has $have)"; fi
  fi
  # Since broker 0.18.0 Azahar is started through the /usr/bin/azahar symlink, and its AppRun then looks for its
  # hooks next to the symlink and exits 1. AZAHAR_BIN (compose, shared seat settings) points at the real path.
  what="3DS: Azahar started by its real path (AZAHAR_BIN, or a broker that defaults to it)"
  if ! rd "$tmp/azb" "$DOCKER exec $seat sh -c 'echo BIN=\$AZAHAR_BIN; grep -ho \"AZAHAR_BIN\\\", \\\"[^\\\"]*\" /lsiopy/lib/python3*/site-packages/webstation_broker/emulators/azahar.py'"; then
    say UNKNOWN "$seat" "$what (not read)"
  else
    detail "$(tr '\n' ' ' <"$tmp/azb")"
    if grep -q '^BIN=/opt/azahar/AppRun' "$tmp/azb" || grep -q '"/opt/azahar/AppRun' "$tmp/azb"; then say OK "$seat" "$what"
    else say MISSING "$seat" "$what (add AZAHAR_BIN: /opt/azahar/AppRun to the seats' environment; seat-changes.md 10)"; fi
  fi
  what="Switch: Lichii at least build-$LICHII_MIN"
  if ! rd "$tmp/lcv" "$DOCKER exec $seat sh -c '/usr/bin/lichii --version 2>/dev/null | grep -o \"build-[0-9]*\" | tail -n 1'"; then
    say UNKNOWN "$seat" "$what (not read)"
  else
    have=$(tr -d '\r\n' <"$tmp/lcv"); have="${have#build-}"; detail "Lichii: build-${have:-?}"
    if [ -z "$have" ]; then say UNKNOWN "$seat" "$what (no version answer)"
    elif at_least "$have" "$LICHII_MIN"; then say OK "$seat" "$what (build-$have)"
    else say MISSING "$seat" "$what (has build-$have)"; fi
  fi
}

for seat in $SEATS; do
  case "$seat" in
    *[!A-Za-z0-9_.-]*) echo "seat-check: '$seat' is not a container name" >&2; exit 2;;
  esac
  if ! rd "$tmp/alive" "$DOCKER exec $seat true"; then
    unread=1
    say UNKNOWN "$seat" "nothing checked: the container could not be read ($(why))"
    continue
  fi
  check_platforms "$seat"
  check_azahar "$seat"
  check_eden_wrapper "$seat"
  check_retroarch_cfg "$seat"
  check_runahead "$seat"
  check_eden_cfg "$seat"
  check_dolphin_xfb "$seat"
  check_eden_joycon "$seat"
  check_vita3k "$seat"
  check_xlocks "$seat"
  check_selfheal "$seat"
  check_broker_up "$seat"
  check_pico_runahead "$seat"
  check_versions "$seat"
done

echo "seat-check: $ok ok, $missing missing, $unknown unknown (read only; nothing was changed)"
[ "$missing" -gt 0 ] && exit 1
[ "$unread" -gt 0 ] && exit 2
exit 0
