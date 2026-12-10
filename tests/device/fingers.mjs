// Do the app's on-screen controllers work all the way to the game? With a game running on a phone emulator (or a
// phone on USB), every control of the face on screen is pressed by a real Android touch (adb), upright and sideways,
// while sdl_watch.py runs inside the game's stream seat. For each control it prints what reached the seat's virtual
// pad (which player, which SDL button / hat / axis) next to what the control should send. A picture of each face is
// saved. faces.mjs proves the page; this proves the whole path: finger -> app -> stream -> seat.
//
//   node tests/device/fingers.mjs <adb serial> <out dir> --ssh <server host> --seats /streaming=<seat container>,...
//        [--sides tall,wide] [--name <label for the files>]
//
// Needs: the game already running on that device in Yosemite Arcade with Debug mode on (the controller page's
// DevTools and the event log), the controller shown, ssh to the server (host alias and seat names are in
// .claude/OPERATOR.local.md: never write them into this repo), Node 22+. It changes the device's rotation setting
// while it runs (accelerometer off, upright / sideways) and leaves it upright. It reads only on the server: one
// python process in the seat for the length of the run.
//
// A healthy run prints, per side, one line per control: "ok   A            sent b0   got pad0 b0", then a summary
// "<side>: 12/12 reached the seat as sent". Lines start "BAD" when the press reached another button, another
// player or nothing, "--" for controls that are not gamepad presses (keyboard keys, mouse, trackpad: they reach the
// seat as a keyboard or mouse, which sdl_watch doesn't see). Home is the app's, not the game's: it is pressed last on
// each side and passes when the event log gains a "Game menu: Home on a touch controller" line and nothing reached
// the seat ("ok   Home  opened the game menu, nothing at the seat"); Back (adb keyevent 4) then closes the menu.
// Upright, the screen turns sideways for the menu and back after. Exit 0 when nothing is BAD.
//
// What the numbers mean on the seats' Xbox 360 pads (SDL joystick order): A b0, B b1, X b2, Y b3, LB b4, RB b5,
// Back b6, Start b7, Guide b8, L3 b9, R3 b10; LT axis 2, RT axis 5; left stick axes 0/1, right stick 3/4; D-pad hat
// (1 up, 2 right, 4 down, 8 left). The phone's player N should be padN-1.
import { execFileSync, spawn } from 'node:child_process';
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const args = process.argv.slice(2);
const opt = (k, d) => { const i = args.indexOf('--' + k); return i >= 0 ? args[i + 1] : d; };
const SERIAL = args[0], OUT = args[1];
const SSH = opt('ssh'), SEATS = Object.fromEntries((opt('seats') || '').split(',').filter(Boolean).map(s => s.split('=')));
const SIDES = (opt('sides', 'tall,wide')).split(','), NAME = opt('name', '');
if (!SERIAL || !OUT || SERIAL.startsWith('--') || !SSH || !Object.keys(SEATS).length) {
  console.error('usage: node tests/device/fingers.mjs <adb serial> <out dir> --ssh <server host> --seats /streaming=<container>[,/streaming2=<container>] [--sides tall,wide] [--name label]');
  process.exit(2);
}
const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', '..');
const ASSETS = join(ROOT, 'app', 'assets'), WATCH = join(ROOT, 'tests', 'server', 'sdl_watch.py');
const PKG = 'com.yosemite.arcade', LOG = `/sdcard/Android/data/${PKG}/files/debug-log.txt`, PORT = 9373;
const sleep = ms => new Promise(r => setTimeout(r, ms));
const adb = (...a) => execFileSync('adb', ['-s', SERIAL, ...a], { encoding: 'utf8', env: { ...process.env, MSYS_NO_PATHCONV: '1' } });
const adbBin = (...a) => execFileSync('adb', ['-s', SERIAL, ...a], { maxBuffer: 64 << 20, env: { ...process.env, MSYS_NO_PATHCONV: '1' } });
mkdirSync(OUT, { recursive: true });
const SDK = +adb('shell', 'getprop', 'ro.build.version.sdk').trim() || 0; // (stick drags: see drag below)

// ---- what the game screen says: the face and the seat ----
const log = adb('shell', 'cat', LOG);
const faceLine = [...log.matchAll(/Touch controller: player (\d+) \(([^)]+)\)/g)].pop();
const seatLine = [...log.matchAll(/(?:Native stream|Controller only): connecting via \S+ (\/\S+)/g)].pop(); // (the game, or the controller screen)
if (!faceLine) { console.error('stopped: no "Touch controller: player" line in the event log (game running, Debug mode on, controller shown?)'); process.exit(1); }
const PLAYER = +faceLine[1], FAM = faceLine[2], STATION = seatLine ? seatLine[1] : '/streaming', SEAT = SEATS[STATION];
if (!SEAT) { console.error('stopped: the game is on ' + STATION + ', which --seats does not name'); process.exit(1); }
const label = NAME || FAM;
console.log(`face ${FAM} · player ${PLAYER} · seat ${STATION}`);

// ---- what a control should do at the seat ----
const BTN = { 0: 0, 1: 1, 2: 2, 3: 3, 4: 4, 5: 5, 8: 6, 9: 7, 10: 9, 11: 10 }, HAT = { 12: 1, 13: 4, 14: 8, 15: 2 };
// the newest Home line with its time: the log keeps its last 600 lines, so a count of them can stand still
const MENU_LINE = /.*Game menu: Home on a touch controller/g;
const menuLines = () => (adb('shell', 'cat', LOG).match(MENU_LINE) || ['']).pop();
const AX = [0, 1, 3, 4];
function want(idx) {
  if (typeof idx === 'number') {
    if (idx === 16) return 'menu'; // Home: the app's game menu, nothing at the seat
    if (idx in BTN) return 'b' + BTN[idx];
    if (idx in HAT) return 'hat' + HAT[idx];
    if (idx === 6) return 'ax2+';
    if (idx === 7) return 'ax5+';
    return 'b?' + idx;
  }
  const m = /^a([0-3])([+-])$/.exec(String(idx));
  if (m) return 'ax' + AX[+m[1]] + m[2];
  return null; // key:, mouse:, pointer: not a pad
}

// ---- the controller page, through the app's DevTools (Debug mode) ----
async function page() {
  const pid = adb('shell', 'pidof', PKG).trim().split(/\s+/)[0];
  try { execFileSync('adb', ['-s', SERIAL, 'forward', '--remove', 'tcp:' + PORT], { stdio: 'ignore' }); } catch (e) { }
  adb('forward', 'tcp:' + PORT, 'localabstract:webview_devtools_remote_' + pid);
  const list = await (await fetch(`http://127.0.0.1:${PORT}/json/list`)).json();
  const t = list.find(x => /touchpad\.html/.test(x.url));
  if (!t) throw new Error('no controller page among the app\'s web views');
  const ws = new WebSocket(t.webSocketDebuggerUrl);
  await new Promise((r, j) => { ws.onopen = r; ws.onerror = j; });
  let seq = 0; const wait = {};
  ws.onmessage = m => { const d = JSON.parse(m.data); if (d.id && wait[d.id]) { wait[d.id](d); delete wait[d.id]; } };
  const ev = async expr => {
    const id = ++seq;
    ws.send(JSON.stringify({ id, method: 'Runtime.evaluate', params: { expression: expr, returnByValue: true } }));
    const d = await new Promise(r => { wait[id] = r; });
    if (d.result && d.result.exceptionDetails) throw new Error(JSON.stringify(d.result.exceptionDetails).slice(0, 300));
    return d.result && d.result.result ? d.result.result.value : undefined;
  };
  return { ev, close: () => ws.close() };
}

const WHERE = `JSON.stringify((function () {
  var st = document.getElementById('stage'), R = st.getBoundingClientRect(), sc = R.width / st.offsetWidth;
  return { W: innerWidth, H: innerHeight, dpr: devicePixelRatio, sc: sc, tall: document.body.className, c: window.__m.controls.map(function (c) {
    var q = function (a) { return st.querySelector('[' + a + '="' + c.n + '"]'); }, el, x, y;
    el = c.t === 'kidney' ? q('data-kid') : c.t === 'dpad' ? (q('data-dpad') || q('data-cap')) : c.t === 'stick' ? q('data-cap') : q('data-c');
    if (!el) return { n: c.n, none: 1 };
    if (c.t === 'kidney') { var p = el.querySelector('path'), L = p.getTotalLength(), m = p.getPointAtLength(L / 2), s = new DOMPoint(m.x, m.y).matrixTransform(p.getScreenCTM()); x = s.x; y = s.y; }
    else { var r = el.getBoundingClientRect(); x = r.left + r.width / 2; y = r.top + r.height / 2; }
    return { n: c.n, x: x, y: y, name: c.label || el.getAttribute('aria-label') || (el.closest('[aria-label]') || {getAttribute: function () { return ''; }}).getAttribute('aria-label') || '' };
  }) };
})())`;

// ---- the seat's pads, watched over ssh while we press ----
function watch(seconds) {
  const cmd = `docker exec -i -u abc -e LD_PRELOAD=/usr/lib/selkies_input_interposer.so:/opt/lib/libudev.so.1.0.0-fake -e HOME=/config -e XDG_RUNTIME_DIR=/config/.XDG ${SEAT} /lsiopy/bin/python3 - ${seconds}`;
  const p = spawn('ssh', [SSH, cmd], { stdio: ['pipe', 'pipe', 'pipe'] });
  p.stdin.end(readFileSync(WATCH));
  const lines = []; let t0 = 0, buf = '';
  const opened = new Promise(r => p.stdout.on('data', d => {
    buf += d;
    let i; while ((i = buf.indexOf('\n')) >= 0) {
      const l = buf.slice(0, i).trim(); buf = buf.slice(i + 1);
      if (/^opened/.test(l)) { t0 = Date.now(); r(l); }
      const m = /^([\d.]+) pad(\d) buttons=\[([^\]]*)\] hat=(\d+) axes=\(([^)]*)\)/.exec(l);
      if (m) lines.push({ t: +m[1], pad: +m[2], b: m[3] ? m[3].split(',').map(Number) : [], hat: +m[4], ax: m[5].split(',').map(Number) });
    }
  }));
  const done = new Promise(r => p.on('close', r));
  return { opened, done, lines, t0: () => t0, stop: () => p.kill() };
}

// rest value of each axis per pad: the most common one seen
function rest(lines) {
  const out = {};
  for (const pad of new Set(lines.map(l => l.pad))) {
    const ls = lines.filter(l => l.pad === pad), n = ls[0].ax.length;
    out[pad] = Array.from({ length: n }, (_, k) => {
      const cnt = {}; ls.forEach(l => { cnt[l.ax[k]] = (cnt[l.ax[k]] || 0) + 1; });
      return +Object.entries(cnt).sort((a, b) => b[1] - a[1])[0][0];
    });
  }
  return out;
}
function seen(lines, from, to, rs) {
  const got = new Set();
  for (const l of lines) {
    if (l.t < from || l.t > to) continue;
    l.b.forEach(b => got.add(`pad${l.pad} b${b}`));
    [1, 2, 4, 8].forEach(h => { if (l.hat & h) got.add(`pad${l.pad} hat${h}`); });
    // a trigger (axes 2 and 5) rests at -10 but reads 0 until the page first sends it: neither is a press
    l.ax.forEach((v, k) => {
      let r = (rs[l.pad] || [])[k] ?? 0;
      if (k === 2 || k === 5) { if (v === 0 || v === -10) return; r = -10; }
      if (Math.abs(v - r) >= 3) got.add(`pad${l.pad} ax${k}${v > r ? '+' : '-'}`);
    });
  }
  return [...got];
}

async function side(which) {
  adb('shell', 'settings', 'put', 'system', 'accelerometer_rotation', '0');
  adb('shell', 'settings', 'put', 'system', 'user_rotation', which === 'tall' ? '0' : '1');
  await sleep(+(process.env.FINGERS_SETTLE || 3500));
  const p = await page();
  try {
    // (the page's way up is a class on body; sideways the bar's fold adds "fold" beside it)
    const isIt = `document.body.classList.contains(${JSON.stringify(which)})`;
    for (let i = 0; i < 20 && !(await p.ev(isIt)); i++) await sleep(500);
    const cls = await p.ev('document.body.className');
    if (!(await p.ev(isIt))) return { side: which, bad: 1, lines: [`the controller page is "${cls}", not ${which}: is the controller shown?`] };
    const map = JSON.parse(readFileSync(join(ASSETS, `pad_${FAM}${which === 'tall' ? '_tall' : ''}.json`), 'utf8'));
    await p.ev('window.__m = ' + JSON.stringify(map) + '; 1');
    const at = JSON.parse(await p.ev(WHERE));
    const size = adb('shell', 'wm', 'size').match(/(\d+)x(\d+)/g).pop().split('x').map(Number);
    const sw = which === 'tall' ? Math.min(...size) : Math.max(...size), sh = which === 'tall' ? Math.max(...size) : Math.min(...size);
    const ox = sw - at.W * at.dpr, oy = sh - at.H * at.dpr; // the page sits at the bottom (upright) or fills the screen
    const shot = join(OUT, `${label}-${which}.png`);
    writeFileSync(shot, adbBin('exec-out', 'screencap', '-p'));
    // the presses: [name, want, adb args]
    const P = [], home = [], px = (x, y) => [Math.round(ox + x * at.dpr), Math.round(oy + y * at.dpr)];
    const hold = (x, y, ms = 350) => { const [a, b] = px(x, y); return ['shell', 'input', 'swipe', a, b, a, b, ms].map(String); };
    // a quick tap (a stick click must be under 220 ms; a 90 ms swipe through adb can take longer on an emulator)
    const tapAt = (x, y) => { const [a, b] = px(x, y); return ['shell', 'input', 'tap', a, b].map(String); };
    // A stick drag is touch steps of its own (Android 11+ `input motionevent`): down at the centre, half way, all the
    // way, held there, then up. `input swipe` moves the finger only while its own clock runs and lifts it at the end
    // point without a last move: on a busy emulator it stalls mid-drag, then lifts at once, so the page saw the stick
    // a tenth of the way out and the seat nothing (Switch "stick right", 2026-12-10; the page's own pointer events
    // showed it). Older Androids keep the swipe.
    const drag = (x, y, dx, dy) => {
      const [a, b] = px(x, y), [m, n] = px(x + dx / 2, y + dy / 2), [c, d] = px(x + dx, y + dy);
      if (SDK < 30) return ['shell', 'input', 'swipe', a, b, c, d, 900].map(String);
      return ['shell', `input motionevent DOWN ${a} ${b}; input motionevent MOVE ${m} ${n}; input motionevent MOVE ${c} ${d}; sleep 0.3; input motionevent UP ${c} ${d}`];
    };
    for (const c of map.controls) {
      const w = at.c.find(q => q.n === c.n), nm = (w && w.name) || c.t + ' ' + c.n;
      if (!w || w.none) { P.push([nm, 'drawn', null]); continue; }
      const k = at.sc;
      if (c.t === 'dpad') {
        const idx = c.idx || [12, 13, 14, 15], a = c.s * 0.3 * k;
        [['up', 0, -a], ['down', 0, a], ['left', -a, 0], ['right', a, 0]].forEach(([d, dx, dy], i) => P.push([nm + ' ' + d, want(idx[i]), hold(w.x + dx, w.y + dy)]));
      } else if (c.t === 'stick') {
        const R = c.B * 0.30 * k * 1.25;
        if (c.digital) { const idx = c.idx || [12, 13, 14, 15]; P.push([nm + ' right', want(idx[3]), drag(w.x, w.y, R, 0)]); P.push([nm + ' up', want(idx[0]), drag(w.x, w.y, 0, -R)]); }
        else { const ax = c.axes || [0, 1]; P.push([nm + ' right', 'ax' + AX[ax[0]] + '+', drag(w.x, w.y, R, 0)]); P.push([nm + ' up', 'ax' + AX[ax[1]] + '-', drag(w.x, w.y, 0, -R)]); }
        if (c.click != null) P.push([nm + ' click', want(c.click), tapAt(w.x, w.y)]);
      } else if (c.t === 'trackpad') P.push([nm, null, hold(w.x, w.y, 90)]);
      else (want(c.idx) === 'menu' ? home : P).push([nm, want(c.idx), hold(w.x, w.y)]);
    }
    P.push(...home); // last: Home opens the game menu, which hides the controller
    // Each adb press blocks for its own length plus adb's start-up, so the presses are timed as they happen and
    // each one's window runs to the start of the next. The watcher gets far more time than needed and is
    // stopped after the last press.
    const GAP = 1600, w = watch(P.length * 4 + 20);
    await Promise.race([w.opened, sleep(20000)]);
    if (!w.t0()) return { side: which, bad: 1, lines: ['the seat watcher did not start (ssh, seat name, or LD_PRELOAD)'] };
    await sleep(800);
    const times = [], menus = {};
    for (const [i, [nm, wnt, a]] of P.entries()) {
      const before = wnt === 'menu' ? menuLines() : 0;
      times.push((Date.now() - w.t0()) / 1000);
      if (a) adb(...a);
      await sleep(Math.max(0, GAP - 400));
      if (wnt === 'menu') {
        await sleep(1500);
        menus[i] = menuLines() !== before;
        if (menus[i]) { adb('shell', 'input', 'keyevent', '4'); await sleep(3000); } // Back closes it (upright, the screen turns back); in a game Back would open it
        else await sleep(1000);
      }
    }
    times.push((Date.now() - w.t0()) / 1000 + 0.8);
    await sleep(1200);
    w.stop();
    await w.done;
    const rs = rest(w.lines), out = [];
    let ok = 0, n = 0, bad = 0;
    const pad = 'pad' + (PLAYER - 1);
    P.forEach(([nm, wnt], i) => {
      const got = seen(w.lines, times[i] - 0.2, times[i + 1] - 0.2, rs), g = got.join(' ') || 'nothing';
      if (wnt === 'drawn') { out.push(`BAD  ${nm.padEnd(18)} not drawn on the face`); bad++; return; }
      if (wnt == null) { out.push(`--   ${nm.padEnd(18)} keyboard / mouse   got ${g}`); return; }
      n++;
      if (wnt === 'menu') {
        const good = menus[i] && !got.length;
        if (good) ok++; else bad++;
        out.push(good ? `ok   ${nm.padEnd(18)} opened the game menu, nothing at the seat`
          : `BAD  ${nm.padEnd(18)} ${menus[i] ? 'opened the game menu' : 'no "Game menu: Home" line in the event log'}, got ${g} at the seat`);
        return;
      }
      const good = got.includes(`${pad} ${wnt}`) && got.every(x => x.startsWith(pad));
      if (good) ok++; else bad++;
      out.push(`${good ? 'ok ' : 'BAD'}  ${nm.padEnd(18)} sent ${wnt.padEnd(6)} got ${g}`);
    });
    out.push(`${which}: ${ok}/${n} reached the seat as sent` + (w.lines.length ? '' : ' (the watcher saw no change at all: is the stream running on that seat?)'));
    return { side: which, bad, lines: out, shot, raw: w.lines };
  } finally { p.close(); }
}

let bad = 0;
const report = { face: FAM, player: PLAYER, station: STATION, sides: [] };
try {
  for (const s of SIDES) {
    const r = await side(s);
    console.log('\n' + s + (r.shot ? ' (picture: ' + r.shot + ')' : ''));
    r.lines.forEach(l => console.log('  ' + l));
    bad += r.bad;
    report.sides.push(r);
  }
  // the picture alone, sideways, controller hidden: shows the game's real shape in the stream (what the upright
  // layout cuts to, StreamTouchPad.shape) and anything the controller hid
  if (SIDES[SIDES.length - 1] === 'wide') {
    try {
      const p = await page();
      await p.ev("document.getElementById('hide').click(); 1");
      p.close();
      await sleep(2000);
      const clean = join(OUT, `${label}-clean.png`);
      writeFileSync(clean, adbBin('exec-out', 'screencap', '-p'));
      console.log('\npicture alone (controller hidden): ' + clean);
      report.clean = clean;
      // and back: a tap on the picture shows the controller again (StreamTouchPad.show), so the next run finds it
      // (a run after one that left it hidden pressed an empty screen: every press "got nothing")
      const [sw, shh] = adb('shell', 'wm', 'size').match(/(\d+)x(\d+)/g).pop().split('x').map(Number);
      adb('shell', 'input', 'tap', String(Math.round(Math.max(sw, shh) / 2)), String(Math.round(Math.min(sw, shh) / 3)));
      await sleep(1500);
    } catch (e) { console.log('\nno picture-alone shot: ' + e.message); }
  }
} finally {
  try { adb('shell', 'settings', 'put', 'system', 'user_rotation', '0'); } catch (e) { }
}
writeFileSync(join(OUT, `${label}.json`), JSON.stringify(report, null, 1));
process.exit(bad ? 1 : 0);
