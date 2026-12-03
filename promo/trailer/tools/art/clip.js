// node clip.js <clips.json> <outdir> [only]   renders gameplay clips (3D world + HUD) to mp4 via ffmpeg
const { chromium } = require('playwright'); const fs = require('fs'); const path = require('path'); const { spawn } = require('child_process');
const HUD = `
window.SEAT = ['#9b4dff', '#3b82f6', '#22b07d', '#f7a24b'];
window.hud = (ctx, kind, t, w, h, views, o) => {
  const S = h / 720, R = (x, y, ww, hh, r, c) => { ctx.fillStyle = c; ctx.beginPath(); ctx.roundRect(x, y, ww, hh, r); ctx.fill(); };
  const T = (s, x, y, px, c, al, f) => { ctx.font = (f || '400 ') + px + 'px ' + (o.font || 'Lilita'); ctx.textAlign = al || 'left'; ctx.textBaseline = 'alphabetic';
    ctx.lineWidth = px * .16; ctx.strokeStyle = 'rgba(0,0,0,.75)'; ctx.lineJoin = 'round'; ctx.strokeText(s, x, y); ctx.fillStyle = c; ctx.fillText(s, x, y); };
  if (kind === 'race') {
    const pos = o.pos || [1, 3, 2, 4], ord = ['', 'ST', 'ND', 'RD', 'TH'];
    views.forEach((v, k) => {
      const s = S * (views.length > 1 ? .62 : 1), x = v.x, y = v.y;
      if (views.length > 1) { R(x + 14 * s, y + 14 * s, 64 * s, 40 * s, 10 * s, SEAT[v.i]); T('P' + (v.i + 1), x + 46 * s, y + 46 * s, 30 * s, '#fff', 'center'); }
      T('LAP ' + (o.lap || 2) + '/3', x + (views.length > 1 ? 92 : 30) * s, y + 50 * s, 34 * s, '#fff');
      const p = pos[v.i]; T(pos[v.i] + '', x + v.w - 92 * s, y + 92 * s, 96 * s, p === 1 ? '#ffd23f' : '#fff', 'right');
      T(ord[p], x + v.w - 30 * s, y + 60 * s, 40 * s, p === 1 ? '#ffd23f' : '#fff', 'right');
      const sp = Math.round(118 + 18 * Math.sin(t * 1.7 + v.i * 2) + v.i * 3);
      T(sp + '', x + v.w - 96 * s, y + v.h - 30 * s, 64 * s, '#fff', 'right'); T('km/h', x + v.w - 30 * s, y + v.h - 32 * s, 26 * s, '#ffd23f', 'right');
      // item box
      ctx.strokeStyle = 'rgba(255,255,255,.85)'; ctx.lineWidth = 4 * s; ctx.beginPath(); ctx.roundRect(x + 30 * s, y + v.h - 110 * s, 80 * s, 80 * s, 16 * s); ctx.stroke();
      R(x + 30 * s, y + v.h - 110 * s, 80 * s, 80 * s, 16 * s, 'rgba(0,0,0,.35)'); T(['🚀', '🧲', '💨', '⭐'][(v.i + Math.floor(t / 1.5)) % 4], x + 70 * s, y + v.h - 50 * s, 46 * s, '#fff', 'center');
    });
    if (views.length === 4) { ctx.fillStyle = '#000'; ctx.fillRect(w / 2 - 2, 0, 4, h); ctx.fillRect(0, h / 2 - 2, w, 4); }
    if (views.length === 2) { ctx.fillStyle = '#000'; ctx.fillRect(0, h / 2 - 2, w, 4); }
  } else if (kind === 'brawl') {
    const a = .78 - .25 * Math.min(1, t / 3), b = .62 - .2 * Math.min(1, Math.max(0, t - 1) / 3);
    [[0, a, o.names[0], '#ff5470'], [1, b, o.names[1], '#3bc7ff']].forEach(([k, v, n, c]) => {
      const x = k ? w - 30 * S - 480 * S : 30 * S; R(x, 34 * S, 480 * S, 34 * S, 8 * S, 'rgba(0,0,0,.55)');
      R(k ? x + 480 * S * (1 - v) + 4 * S : x + 4 * S, 38 * S, (480 * S - 8 * S) * v, 26 * S, 6 * S, c);
      T(n, k ? x + 480 * S : x, 104 * S, 34 * S, '#fff', k ? 'right' : 'left'); T(k ? 'P2' : 'P1', k ? x - 12 * S : x + 492 * S, 62 * S, 28 * S, SEAT[k], k ? 'right' : 'left');
    });
    T(Math.max(0, 61 - Math.floor(t * 2)) + '', w / 2, 76 * S, 64 * S, '#fff', 'center');
  } else if (kind === 'party') {
    const pts = [[12, 5], [9, 7], [14, 3], [10, 6]], nm = ['Sam', 'Riley', 'Casey', 'Alex'];
    [[30, 30], [w - 330 * S, 30], [30, h - 120 * S], [w - 330 * S, h - 120 * S]].forEach(([x, y], k) => {
      x = k % 2 ? x : x * S; y = k < 2 ? y * S : y; R(x, y, 300 * S, 90 * S, 20 * S, 'rgba(0,0,0,.5)'); R(x + 12 * S, y + 15 * S, 60 * S, 60 * S, 30 * S, SEAT[k]);
      T(nm[k][0], x + 42 * S, y + 58 * S, 34 * S, '#fff', 'center'); T(nm[k], x + 86 * S, y + 42 * S, 28 * S, '#fff');
      T('★ ' + pts[k][1] + '   ● ' + (pts[k][0] + Math.floor(t * (k + 1) % 3)), x + 86 * S, y + 76 * S, 26 * S, '#ffd23f');
    });
    T('TURN ' + (o.turn || 7) + '/15', w / 2, 60 * S, 44 * S, '#fff', 'center');
  } else if (kind === 'space') {
    T('SCORE ' + String(124500 + Math.floor(t * 830) * 10).padStart(7, '0'), 30 * S, 56 * S, 36 * S, '#fff');
    R(30 * S, h - 60 * S, 300 * S, 22 * S, 6 * S, 'rgba(0,0,0,.5)'); R(33 * S, h - 57 * S, 230 * S, 16 * S, 4 * S, '#3bc7ff'); T('SHIELD', 30 * S, h - 72 * S, 24 * S, '#bfe8ff');
    T('×' + (3) + '  ▲', w - 30 * S, 56 * S, 36 * S, '#ffd23f', 'right');
  } else if (kind === 'adventure') {
    T('★ ' + (o.stars || 42), 30 * S, 60 * S, 44 * S, '#ffd23f'); T('♥♥♥', w - 30 * S, 60 * S, 44 * S, '#ff5470', 'right');
    T('◆ ' + (118 + Math.floor(t * 4)), 30 * S, 112 * S, 32 * S, '#7ef0ff');
  }
};`;
(async () => {
  const [specFile, outDir, only] = process.argv.slice(2);
  const clips = JSON.parse(fs.readFileSync(specFile, 'utf8')).filter(c => !only || only.split(',').includes(c.name));
  fs.mkdirSync(outDir, { recursive: true });
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--allow-file-access-from-files'] });
  const p = await b.newPage(); p.on('pageerror', e => console.log('ERR', e.message));
  await p.goto('file://' + path.join(__dirname, 'art.html')); await p.waitForFunction('window.ready', null, { timeout: 60000 });
  await p.addScriptTag({ content: HUD }); await p.evaluate(() => document.fonts.ready);
  await p.evaluate(async () => { for (const f of ['Lilita', 'Luckiest', 'Russo', 'Audiowide', 'Bungee']) await document.fonts.load('40px ' + f); });
  for (const c of clips) {
    const w = c.w || 1280, h = c.h || 720, fps = c.fps || 30, n = Math.round(c.dur * fps);
    const ff = spawn('ffmpeg', ['-y', '-loglevel', 'error', '-f', 'image2pipe', '-framerate', String(fps), '-i', '-', '-c:v', 'libx264', '-preset', 'medium', '-crf', '18', '-pix_fmt', 'yuv420p', path.join(outDir, c.name + '.mp4')]);
    const t0 = Date.now();
    for (let f = 0; f < n; f++) {
      const t = c.t + f / fps * (c.speed || 1);
      const d = await p.evaluate(([c, t, w, h]) => {
        const views = c.split === 4 ? [0, 1, 2, 3].map(i => ({ cam: c.cam, i, x: (i % 2) * w / 2, y: Math.floor(i / 2) * h / 2, w: w / 2, h: h / 2 }))
          : c.split === 2 ? [0, 1].map(i => ({ cam: c.cam, i, x: 0, y: i * h / 2, w, h: h / 2 })) : [{ cam: c.cam, i: c.i || 0, x: 0, y: 0, w, h }];
        const gl = frame(c.world, c.opts || {}, t, w, h, views);
        const cv = window._cv || (window._cv = document.createElement('canvas')); cv.width = w; cv.height = h;
        const ctx = cv.getContext('2d'); ctx.drawImage(gl, 0, 0);
        if (c.hud) hud(ctx, c.hud, t - c.t, w, h, views, c.hudOpts || {});
        return cv.toDataURL('image/jpeg', .93);
      }, [c, t, w, h]);
      ff.stdin.write(Buffer.from(d.split(',')[1], 'base64'));
    }
    ff.stdin.end(); await new Promise(r => ff.on('close', r));
    console.log('clip', c.name, n, 'frames', ((Date.now() - t0) / 1000).toFixed(1) + 's');
  }
  await b.close();
})();
