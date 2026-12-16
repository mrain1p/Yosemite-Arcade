"""The shape of RomM's answers, with every value blanked: which fields an answer has and what kind each is.

    ROMM_URL=http://your-server:port ROMM_TOKEN_FILE=path/to/token.txt python tests/ui/shapes.py [game id] [game id with saves]

Only reads (GET), as an ordinary account. Writes tests/ui/shapes/<name>.json: field names and kinds, never a value
(a string becomes "", a number 0, a list keeps one blanked item, a map whose keys are data becomes {}). The pretend
server (mockromm.py) fills these with a made-up library, and the contract tests (contract.py) compare them with a
real RomM's answers, so the pretend server can't drift from the real one unseen.
Read every file it wrote before committing: the repo is public and nothing of a real library belongs in it.
"""
import json, os, sys, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
# name -> path ({rom} is a game's id). The first item of a list answer is the shape; "items" pages keep their frame.
PATHS = {
    "heartbeat": "/api/heartbeat",
    "user": "/api/users/me",
    "platforms": "/api/platforms",
    "roms": "/api/roms?limit=1&order_by=name&order_dir=asc",
    "rom": "/api/roms/{rom}",
    "stats": "/api/stats",
    "config": "/api/config",
    "collections": "/api/collections",
    "collections_virtual": "/api/collections/virtual?type=collection&limit=1",
    "streaming_config": "/api/streaming/config",
    "saves": "/api/saves?rom_id={rom}",
    "states": "/api/states?rom_id={rom}",
    "notifications": "/api/notifications",
    "recommendations": "/api/recommendations?limit=1",
    "filter_values": "/api/roms/filter-values?platform_ids=1",
    "play_sessions": "/api/play-sessions?limit=1",
}
# Maps whose KEYS are data (a server's own folders, cores, bindings, a person's settings): kept as empty maps.
DATA_MAPS = {"FS_PLATFORM_SLUGS", "EJS_CORES", "EJS_NIGHTLY_CORES", "PLATFORMS_BINDING", "PLATFORMS_VERSIONS", "EJS_DEFAULT_CORES",
             "EJS_SETTINGS", "EJS_CONTROLS", "emulator_labels", "ra_progression", "ui_settings", "char_index",
             "SCAN_ARTWORK_PRIORITY_OVERRIDES", "CONVERTO_LIBRARY_TARGETS", "platform_formats", "data",
             "igdb_metadata", "moby_metadata", "ss_metadata", "launchbox_metadata", "hasheous_metadata",
             "flashpoint_metadata", "hltb_metadata", "gamelist_metadata", "manual_metadata", "ra_metadata",
             "merged_ra_metadata", "libretro_metadata", "tgdb_metadata", "sgdb_metadata"}


def blank(v, key=""):
    if isinstance(v, dict):
        if key in DATA_MAPS:
            return {}
        return {k: blank(x, k) for k, x in sorted(v.items())}
    if isinstance(v, list):
        first = next((x for x in v if isinstance(x, dict)), None)
        return [blank(first, key)] if first is not None else []
    if isinstance(v, bool):
        return False
    if isinstance(v, (int, float)):
        return 0
    if isinstance(v, str):
        return ""
    return None


def keys(v, at=""):
    """Every field's path and kind, for comparing two shapes: {"items[].name": "str", ...}."""
    out = {}
    if isinstance(v, dict):
        for k, x in v.items():
            out.update(keys(x, at + "." + k if at else k))
        if not v:
            out[at] = "map"
    elif isinstance(v, list):
        if v:
            out.update(keys(v[0], at + "[]"))
        else:
            out[at] = "list"
    else:
        out[at] = "null" if v is None else type(v).__name__
    return out


def fetch(base, token, path):
    q = urllib.request.Request(base + path, headers={"Authorization": "Bearer " + token, "Accept": "application/json"})
    with urllib.request.urlopen(q, timeout=120) as r:
        return json.loads(r.read())


def load(name):
    with open(os.path.join(HERE, "shapes", name + ".json"), encoding="utf-8") as f:
        return json.load(f)


if __name__ == "__main__":
    base = os.environ.get("ROMM_URL", "").rstrip("/")
    tf = os.environ.get("ROMM_TOKEN_FILE", "")
    if not base or not tf:
        sys.exit("Set ROMM_URL and ROMM_TOKEN_FILE first (see the top of this file).")
    token = open(tf).read().strip()
    rom = sys.argv[1] if len(sys.argv) > 1 else str(fetch(base, token, PATHS["roms"])["items"][0]["id"])
    saved = sys.argv[2] if len(sys.argv) > 2 else rom   # a game this account has saves and save states for
    for name, path in PATHS.items():
        try:
            got = fetch(base, token, path.replace("{rom}", saved if name in ("saves", "states") else rom))
        except Exception as e:
            print("skipped %s: %s" % (name, e)); continue
        with open(os.path.join(HERE, "shapes", name + ".json"), "w", encoding="utf-8", newline="\n") as f:
            json.dump(blank(got), f, indent=1, sort_keys=True); f.write("\n")
        print("wrote", name)
