// Pretend gamepad for RomM's stream page (Selkies in two nested frames). Run in the top page through Chrome's
// debugger (cdp.py). Adds the pad once, then makes window.__N presses (default 40), Down then Up, one a second,
// and returns each press time (the device's wall clock, the same clock screenrecord --bugreport stamps).
(async () => {
  const f = document.querySelector('iframe').contentWindow.frames[0];
  const blank = () => ({ id: 'Bench pad (STANDARD GAMEPAD)', index: 0, connected: true, mapping: 'standard',
    timestamp: f.performance.now(), axes: [0, 0, 0, 0],
    buttons: Array.from({ length: 17 }, () => ({ pressed: false, touched: false, value: 0 })) });
  if (!f.__bench) {
    f.__bench = { pad: blank() };
    f.navigator.getGamepads = () => [f.__bench.pad, null, null, null];
    const ev = new f.Event('gamepadconnected'); ev.gamepad = f.__bench.pad; f.dispatchEvent(ev);
  }
  const b = f.__bench;
  const set = (i, v) => { const p = JSON.parse(JSON.stringify(b.pad));
    p.buttons[i] = { pressed: v, touched: v, value: v ? 1 : 0 }; p.timestamp = f.performance.now(); b.pad = p; };
  const two = n => String(n).padStart(2, '0');
  const fmt = d => two(d.getHours()) + ':' + two(d.getMinutes()) + ':' + two(d.getSeconds()) + '.' +
    String(d.getMilliseconds()).padStart(3, '0');
  const n = +(window.__N || 40), out = [];
  for (let k = 0; k < n; k++) {
    const btn = k % 2 === 0 ? 13 : 12;           // standard mapping: 12 up, 13 down
    out.push(fmt(new Date())); set(btn, true);
    await new Promise(r => setTimeout(r, 100)); set(btn, false);
    await new Promise(r => setTimeout(r, 900));
  }
  return out.join('\n');
})()
