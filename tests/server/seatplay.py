"""Play one game on a stream seat from the PC, press keyboard keys or the mouse there, and take the seat's own pictures.
For seat checks with no TV in the way: does a keyboard game take the keys, does a fix on a seat show.

  python tests/server/seatplay.py <search words> <platform slug> <out prefix> [options]

  --rom ID          pick this rom among the search results
  --disc FILEID     start on this disc (a RomM file id of a multi-disc game), as the app's disc picker does
  --boot SECS       wait before the first picture (default 15)
  --keys ROUNDS     rounds split by ';', a seat picture after each round. A round is selkies messages split by '|':
                    'kd,<keysym>' / 'ku,<keysym>' key down / up, 'm2,dx,dy,mask,scroll' relative mouse, 'wait:MS'.
                    Key names work in place of keysyms: 'tap:Return' = down, 120 ms, up ('tap:space', 'tap:F1', ...).
  --burst           send a few window-size changes in the first connection (resize check)
  --gap SECS        disconnect for SECS, connect again, take a picture (reconnect check)
  --hold SECS       wait before the last picture (default 40)

Needs (environment, never written into this repo; the real values are in .claude/OPERATOR.local.md):
  ROMM_URL      the server as the PC reaches it, e.g. http://<host>:<port>
  ROMM_ORIGIN   the https address the stream rooms are served under (the stream server refuses other origins)
  SEAT_SSH      ssh alias of the Docker host, for the seat pictures (read only: one python process in the seat)
  TOKEN_FILE    a file holding the test account's token (where it lives: .claude/OPERATOR.local.md)

It claims as the test account, keeps the session alive, and ends with save-and-exit into the test account's own
autosave slot. Nothing on the server is changed beyond that session."""
import base64, json, os, subprocess, sys, threading, time, urllib.parse, urllib.request

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
need = [k for k in ('ROMM_URL', 'ROMM_ORIGIN', 'SEAT_SSH', 'TOKEN_FILE') if not os.environ.get(k)]
if len(sys.argv) < 4 or need:
    print(__doc__); print('missing:', ' '.join(need) or 'arguments'); sys.exit(2)
BASE, ORIGIN, SSH = os.environ['ROMM_URL'].rstrip('/'), os.environ['ROMM_ORIGIN'].rstrip('/'), os.environ['SEAT_SSH']
TOKEN = open(os.environ['TOKEN_FILE']).read().strip()
words, slug, out = sys.argv[1], sys.argv[2], sys.argv[3]


def opt(name, default):
    return sys.argv[sys.argv.index(name) + 1] if name in sys.argv else default


burst, gap, hold, boot = '--burst' in sys.argv, int(opt('--gap', 0)), int(opt('--hold', 40)), int(opt('--boot', 15))
rid = int(opt('--rom', 0))
KEYS = {'Return': 65293, 'Enter': 65293, 'Escape': 65307, 'Esc': 65307, 'Tab': 65289, 'BackSpace': 65288,
        'space': 32, 'Left': 65361, 'Up': 65362, 'Right': 65363, 'Down': 65364, 'Shift_L': 65505,
        'Control_L': 65507, 'Alt_L': 65513, **{'F%d' % i: 65469 + i for i in range(1, 13)}}


def expand(rd):
    """'tap:Return|kd,65|wait:80|ku,65' -> plain selkies messages."""
    msgs = []
    for m in rd.split('|'):
        if m.startswith('tap:'):
            k = m[4:]; sym = KEYS.get(k, ord(k) if len(k) == 1 else None)
            if sym is None: sys.exit('unknown key name ' + k)
            msgs += ['kd,%d' % sym, 'wait:120', 'ku,%d' % sym]
        else:
            msgs.append(m)
    return '|'.join(msgs)


rounds = [expand(r) for r in opt('--keys', '').split(';') if r]
SETTINGS = json.dumps({'encoder': 'h264enc', 'framerate': 60, 'video_bitrate': 16000, 'audio_bitrate': 128000,
                       'rate_control_mode': 'cbr', 'useCssScaling': False, 'displayScale': 1,
                       'video_fullcolor': False, 'video_10bit': False}, separators=(',', ':'))


def api(method, path, body=None, timeout=60):
    req = urllib.request.Request(BASE + path, method=method, data=None if body is None else json.dumps(body).encode(),
                                 headers={'Authorization': 'Bearer ' + TOKEN, 'Content-Type': 'application/json'})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            t = r.read().decode(); return r.status, (json.loads(t) if t.strip() else {})
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()[:400]


def shot(seat, name):
    code = ("import base64,sys\nfrom webstation_broker import screenshot\nb=screenshot.capture_frame() or b''\n"
            "sys.stdout.write(base64.b64encode(b).decode())\n")
    p = subprocess.run(['ssh', SSH, 'docker exec -i %s with-contenv s6-setuidgid abc /lsiopy/bin/python3 -' % seat],
                       input=code.encode(), stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
    raw = base64.b64decode(p.stdout.strip() or b'')
    open(name, 'wb').write(raw); print('shot', name, len(raw), flush=True)


def probe(tok, station, secs, extra='', delay=0):
    env = dict(os.environ, STATION=station, EXTRA=extra, EXTRA_DELAY=str(delay))
    r = subprocess.run(['node', os.path.join(ROOT, 'tests', 'device', 'selkies-probe.mjs'), ORIGIN, tok, str(secs), SETTINGS],
                       env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=secs + 50)
    return r.stdout.decode(errors='replace')


st, roms = api('GET', '/api/roms?search_term=%s&limit=20' % urllib.parse.quote(words))
items = roms.get('items', roms) if isinstance(roms, dict) else roms
cand = [r for r in items if r.get('platform_slug') == slug and (not rid or r['id'] == rid)]
if not cand: print('no rom', st, str(roms)[:300]); sys.exit(1)
rom = cand[0]; print('rom', rom['id'], rom.get('name'), flush=True)
body = {'rom_id': rom['id'], 'multiplayer': False}
if opt('--disc', 0): body['disc_file_id'] = int(opt('--disc', 0))
st, c = api('POST', '/api/streaming/sessions', body, timeout=60)
print('claim', st, c if st != 202 else {k: c.get(k) for k in ('platform', 'container', 'label', 'claimed_at')}, flush=True)
if st != 202: sys.exit(1)
plat, cont, ca = c['platform'], c['container'], c['claimed_at']
q = 'container=%s&claimed_at=%s' % (urllib.parse.quote(cont), urllib.parse.quote(ca))
alive = [True]


def beat():
    while alive[0]:
        time.sleep(15)
        if alive[0]: api('POST', '/api/streaming/sessions/%s/heartbeat?%s' % (plat, q))


threading.Thread(target=beat, daemon=True).start()
host = None
for _ in range(90):
    st, s = api('GET', '/api/streaming/sessions/%s/status?claimed_at=%s' % (plat, urllib.parse.quote(ca)))
    if isinstance(s, dict) and s.get('host'): host = s['host']; break
    if isinstance(s, dict) and s.get('status') == 'ended': print('ended', s); break
    time.sleep(2)
print('host ready' if host else 'no host', flush=True)
seat = urllib.parse.urlparse(cont).hostname
try:
    if host:
        u = urllib.parse.urlparse(host); tok = urllib.parse.parse_qs(u.query).get('token', [''])[0]
        station = u.path.rstrip('/') or '/streaming'
        print('station', station, flush=True)
        time.sleep(boot); shot(seat, out + '-a-start.png')
        print('probe:', probe(tok, station, 12, 'r,1280x720|r,1920x1080|r,1024x768|r,1920x1080' if burst else '')[-600:], flush=True)
        time.sleep(4); shot(seat, out + '-b-after-probe.png')
        for n, rd in enumerate(rounds):
            print('keys%d:' % n, probe(tok, station, 8, rd, 2500)[-400:], flush=True)
            time.sleep(1); shot(seat, out + '-k%d.png' % n)
        if gap:
            time.sleep(gap)
            print('probe2:', probe(tok, station, 10, 'r,1920x1080')[-300:], flush=True)
            time.sleep(4); shot(seat, out + '-c-after-gap.png')
        time.sleep(hold); shot(seat, out + '-d-later.png')
finally:
    alive[0] = False
    st, cfg = api('GET', '/api/streaming/config')
    slot = 0
    for cc in (cfg.get('containers', []) if isinstance(cfg, dict) else []):
        if cc.get('platform') == plat: slot = cc.get('capabilities', {}).get('autosave_slot', 0) or 0
    st, e = api('POST', '/api/streaming/sessions/%s/save-and-exit?%s' % (plat, q), {'slot': slot, 'wait': True}, timeout=90)
    print('end', st, str(e)[:200], flush=True)
