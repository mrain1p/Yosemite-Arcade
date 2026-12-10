// Reach score: where every controller's main pieces land on real screen sizes, in millimetres, with the same
// placing rule the app and the phone page use (pad_touch.js PadTouch.place). No browser, no device: a few seconds.
//
//   node tests/pads/reach.mjs [assets dir] [--family F] [--set wide|tall|both] [--spread 0|1|2|3|all] [--pic 4:3|16:9|0]
//                            [--json out.json]
//
// Per face, device and Spread: the main controls' centres in from the nearest side edge (reach, mm), how far apart
// the two hands' main controls are (span, mm), the smallest main control (mm), how far each hand moved in (design px)
// and the scale. Sideways the face lies over the game's picture in the app (drawn as large as it fits, in the middle):
// cover is how much of a picture of shape --pic (default 4:3; 0: none, as beside a TV) lies under the face's pieces,
// in %, with the hands kept to the bars beside it (pad_touch.js offPicture). Flags: "edge" when a main control's centre is under EDGE_MM from the side of the screen (the thumb
// works bent there), "small" under SMALL_MM, "shrunk" when Close drew the face smaller. The summary counts the flags
// per Spread: a change to a face or to the rule should not add any. Exit 0, or 2 on a bad argument.
// What feels right in the hand is a person's call (skill arcade-pads): this measures, it does not judge comfort.
import fs from 'fs';
import path from 'path';
import vm from 'vm';

const args = process.argv.slice(2);
const opt = (k, d) => { const i = args.indexOf(k); return i >= 0 ? args[i + 1] : d; };
const assets = args[0] && !args[0].startsWith('--') ? args[0] : 'app/assets';
const fam = opt('--family'), set = opt('--set', 'both'), spreadArg = opt('--spread', 'all'), jsonOut = opt('--json');
const picArg = opt('--pic', '4:3'), pic = picArg === '0' ? 0 : picArg.split(':').reduce((a, b) => a / b);
if (!(pic >= 0)) { console.error('bad --pic'); process.exit(2); }
if (!['wide', 'tall', 'both'].includes(set) || !['0', '1', '2', '3', 'all'].includes(spreadArg)) { console.error('bad argument'); process.exit(2); }
const spreads = spreadArg === 'all' ? [0, 3, 1, 2] : [+spreadArg];

// pad_touch.js as the pages load it
const win = {};
vm.runInNewContext(fs.readFileSync(path.join(assets, 'pad_touch.js'), 'utf8'), { window: win, Math, Infinity, document: {} });
const PT = win.PadTouch;
const MM = 160 / 25.4, EDGE_MM = 15, SMALL_MM = 7, MAX = 1.12;

// screens in dp (css px), held the way each set is used
export const DEVICES = [
  { id: 'phone-16x9', name: '16:9 phone', w: 360, h: 640 },
  { id: 'phone', name: 'Phone', w: 393, h: 852 },
  { id: 'phone-long', name: 'Long phone (20:9)', w: 412, h: 915 },
  { id: 'fold-closed', name: 'Fold, closed', w: 368, h: 905 },
  { id: 'fold-open', name: 'Fold, open', w: 750, h: 870 },
  { id: 'tablet', name: 'Tablet', w: 800, h: 1280 },
];

const families = fs.readdirSync(assets).filter(f => /^pad_[A-Za-z0-9]+\.json$/.test(f) && f !== 'pad_index.json')
  .map(f => f.slice(4, -5)).filter(f => !fam || f === fam).sort();
if (!families.length) { console.error('no such family: ' + fam); process.exit(2); }

const main = c => c.t === 'dpad' || c.t === 'stick' || c.t === 'kidney' || (c.t === 'btn' && c.idx !== 16);
function size(c) {
  if (c.t === 'btn') return Math.min(c.d, c.h || c.d);
  if (c.t === 'dpad') return c.s; if (c.t === 'stick') return c.B; if (c.t === 'kidney') return c.w;
  return Math.min(c.w || 40, c.h || 40);
}
function score(map, faceW, faceH, W, H, tall, spread) {
  // sideways as the pages do it: the height allows it, at most SIDE_MAX (place() fits the width)
  const scale = tall ? Math.min(W / faceW, MAX) : PT.SIDE_MAX ? Math.min(H / 390, PT.SIDE_MAX) : Math.min(W / 844, H / 390);
  const p = PT.place(map, W, { w: faceW, h: faceH, tall, scale, spread, pic: tall ? 0 : pic, H });
  const xs = { l: [], r: [] }; let small = Infinity;
  for (const c of map.controls) {
    const x = (c.x != null ? c.x : c.cx) + (p.sh[c.side] || 0), sx = p.ox + x * p.s;
    if (main(c) && (c.side === 'l' || c.side === 'r')) xs[c.side].push(sx);
    if (main(c)) small = Math.min(small, size(c) * p.s / MM); // (Start / Select pills are small on purpose)
  }
  const reachL = xs.l.length ? Math.min(...xs.l) / MM : null, reachR = xs.r.length ? (W - Math.max(...xs.r)) / MM : null;
  const reach = Math.min(reachL ?? Infinity, reachR ?? Infinity);
  const span = xs.l.length && xs.r.length ? (Math.max(...xs.r) - Math.min(...xs.l)) / MM : null;
  const flags = [], cover = tall || !pic ? null : covered(map, p, W, H);
  if (reach !== Infinity && reach < EDGE_MM) flags.push('edge');
  if (small < SMALL_MM) flags.push('small');
  if (p.s < scale - 1e-3) flags.push('shrunk');
  return { reach: reach === Infinity ? null : +reach.toFixed(1), span: span && +span.toFixed(1), small: +small.toFixed(1),
    k: Math.round(p.k), s: +p.s.toFixed(3), cover, flags };
}
/** Sideways: the share of the picture (as the app draws it) under any piece of the face, in %. */
function covered(map, p, W, H) {
  let pw = W, ph = W / pic; if (ph > H) { ph = H; pw = ph * pic; }
  const px = (W - pw) / 2, py = (H - ph) / 2, oy = H - 390 * p.s, G = 3;
  const bx = map.controls.map(c => { const b = piece(c), d = p.sh[c.side] || 0, m = (p.sh.m && p.sh.m[c.n]) || [0, 0, 0];
    return [p.ox + (b[0] + d + m[0]) * p.s, oy + (b[1] + m[1]) * p.s, p.ox + (b[2] + d + m[0] + m[2]) * p.s, oy + (b[3] + m[1]) * p.s]; });
  let hit = 0, all = 0;
  for (let y = py + G / 2; y < py + ph; y += G) for (let x = px + G / 2; x < px + pw; x += G) {
    all++; if (bx.some(b => x >= b[0] && x <= b[2] && y >= b[1] && y <= b[3])) hit++;
  }
  return Math.round(100 * hit / all);
}
/** A piece's box in design px, as drawn (pad_touch.js box()). */
function piece(c) {
  let w, h, x = c.x0 ?? c.x, y = c.y;
  if (c.t === 'kidney') { w = h = 2 * c.r + c.w; x = c.cx0 ?? c.cx; y = c.cy; }
  else if (c.t === 'btn') { w = c.d; h = c.h || c.d; } else if (c.t === 'dpad') { w = h = c.s; }
  else if (c.t === 'stick') { w = h = c.B; } else { w = c.w || 40; h = c.h || 40; if (c.angle) w = h = Math.max(w, h); }
  return [x - w / 2, y - h / 2, x + w / 2, y + h / 2];
}

const rows = [], count = {};
for (const f of families) {
  for (const which of set === 'both' ? ['wide', 'tall'] : [set]) {
    const file = path.join(assets, 'pad_' + f + (which === 'tall' ? '_tall' : '') + '.json');
    if (!fs.existsSync(file)) continue;
    const map = JSON.parse(fs.readFileSync(file, 'utf8'));
    if (!map.controls.some(c => c.side)) { console.error(file + ': no "side" on its controls (regenerate the faces)'); process.exit(2); }
    const faceW = which === 'tall' ? (map.w || 390) : 844, faceH = which === 'tall' ? (map.h || 300) : 390;
    for (const d of DEVICES) {
      const W = which === 'tall' ? d.w : d.h, H = which === 'tall' ? d.h : d.w; // sideways: held on its side
      for (const sp of spreads) {
        const r = { family: f, set: which, device: d.id, spread: sp, ...score(map, faceW, faceH, W, H, which === 'tall', sp) };
        rows.push(r);
        for (const fl of r.flags) count[sp + ' ' + fl] = (count[sp + ' ' + fl] || 0) + 1;
      }
    }
  }
}

const pad = (s, n) => String(s ?? '-').padEnd(n);
console.log(pad('family', 14) + pad('set', 5) + pad('device', 12) + 'spread  reach  span   small  move  scale  cover  flags');
for (const r of rows) {
  console.log(pad(r.family, 14) + pad(r.set, 5) + pad(r.device, 12) + pad(PT.SPREAD_NAMES[r.spread], 8) + pad(r.reach, 7) +
    pad(r.span, 7) + pad(r.small, 7) + pad(r.k, 6) + pad(r.s, 7) + pad(r.cover == null ? '' : r.cover + '%', 7) + r.flags.join(' '));
}
const wideRows = rows.filter(r => r.cover != null);
if (wideRows.length) console.log('\nSideways over a ' + picArg + ' picture: ' + spreads.map(sp => {
  const c = wideRows.filter(r => r.spread === sp).map(r => r.cover);
  return PT.SPREAD_NAMES[sp] + ' covers ' + (c.reduce((a, b) => a + b, 0) / c.length).toFixed(1) + '% on average, ' + Math.max(...c) + '% at most';
}).join(' | '));
console.log('\n' + rows.length + ' layouts. Flags per Spread: ' +
  spreads.map(sp => PT.SPREAD_NAMES[sp] + ' ' + ['edge', 'small', 'shrunk'].map(k => k + ' ' + (count[sp + ' ' + k] || 0)).join(', ')).join(' | '));
if (jsonOut) fs.writeFileSync(jsonOut, JSON.stringify(rows, null, 1));
