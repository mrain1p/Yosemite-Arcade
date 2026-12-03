// Renders each made-up game's cover (with title), 3 screenshots and a background into lib/<id>/
const { chromium } = require('playwright'); const fs = require('fs'); const path = require('path');
const games = JSON.parse(fs.readFileSync(path.join(__dirname, 'games.json'))), only = process.argv[2];
(async () => {
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--allow-file-access-from-files'] });
  const p = await b.newPage(); p.on('pageerror', e => console.log('ERR', e.message));
  await p.goto('file://' + path.join(__dirname, 'art.html')); await p.waitForFunction('window.ready');
  await p.evaluate(() => Promise.all(['Luckiest', 'Titan', 'Russo', 'Bungee', 'Lilita', 'BlackOps', 'Audiowide'].map(f => document.fonts.load(`80px ${f}`))));
  const save = (f, d) => fs.writeFileSync(f, Buffer.from(d.split(',')[1], 'base64'));
  for (const g of games) {
    if (only && g.id !== only) continue;
    const dir = path.join(__dirname, 'lib', g.id); fs.mkdirSync(dir, { recursive: true });
    const cover = await p.evaluate(g => {
      const W = 600, H = 840, src = frame(g.world, g.opts, g.t, W, H, [{ cam: 'cover', i: 0, x: 0, y: 0, w: W, h: H }]);
      const c = document.createElement('canvas'); c.width = W; c.height = H; const x = c.getContext('2d');
      x.drawImage(src, 0, 0);
      // top shade for the title, bottom vignette
      let gr = x.createLinearGradient(0, 0, 0, 300); gr.addColorStop(0, 'rgba(0,0,0,.55)'); gr.addColorStop(1, 'rgba(0,0,0,0)'); x.fillStyle = gr; x.fillRect(0, 0, W, 300);
      gr = x.createLinearGradient(0, H - 160, 0, H); gr.addColorStop(0, 'rgba(0,0,0,0)'); gr.addColorStop(1, 'rgba(0,0,0,.45)'); x.fillStyle = gr; x.fillRect(0, H - 160, W, 160);
      // title: fit to width, up to two lines
      const words = g.title.split(' '); let lines = [g.title];
      x.font = `100px ${g.font}`;
      if (x.measureText(g.title).width > W * .84 && words.length > 1) { const k = Math.ceil(words.length / 2); lines = [words.slice(0, k).join(' '), words.slice(k).join(' ')]; }
      let size = 110; for (const l of lines) { x.font = `100px ${g.font}`; size = Math.min(size, 100 * W * .86 / x.measureText(l).width); }
      let y = 40;
      x.save(); x.translate(W / 2, 0); x.rotate(-.035);
      for (const l of lines) {
        y += size * .95; x.font = `${size}px ${g.font}`; x.textAlign = 'center';
        x.lineJoin = 'round'; x.lineWidth = size * .2; x.strokeStyle = g.stroke; x.strokeText(l.toUpperCase ? l : l, 0, y);
        x.shadowColor = 'rgba(0,0,0,.35)'; x.shadowOffsetY = size * .06;
        const f = x.createLinearGradient(0, y - size * .8, 0, y); f.addColorStop(0, g.fill[0]); f.addColorStop(1, g.fill[1]); x.fillStyle = f; x.fillText(l, 0, y);
        x.shadowColor = 'transparent';
      }
      if (g.sub) { const s = size * .42; y += s * 1.25; x.font = `${s}px ${g.font}`; x.lineWidth = s * .22; x.strokeStyle = g.stroke; x.strokeText(g.sub, 0, y); x.fillStyle = '#fff'; x.fillText(g.sub, 0, y); }
      x.restore();
      // players badge
      if (g.players !== '1') { x.font = '700 22px Inter'; const t = g.players.replace('-', '–') + ' PLAYERS', w = x.measureText(t).width + 28; x.fillStyle = 'rgba(0,0,0,.55)'; x.beginPath(); x.roundRect(W - w - 22, H - 58, w, 38, 19); x.fill(); x.fillStyle = '#fff'; x.textAlign = 'left'; x.fillText(t, W - w - 8, H - 31); }
      return c.toDataURL('image/png');
    }, g);
    save(path.join(dir, 'cover.png'), cover);
    const shots = [['chase', g.t + 2, 0], ['chase', g.t + 6.5, 0], ['wide', g.t + 9, 0]];
    for (let k = 0; k < shots.length; k++) {
      const [cam, t, i] = shots[k];
      save(path.join(dir, `screenshot${k + 1}.jpg`), await p.evaluate(([g, cam, t, i]) => frame(g.world, g.opts, t, 1280, 720, [{ cam, i, x: 0, y: 0, w: 1280, h: 720 }]).toDataURL('image/jpeg', .9), [g, cam, t, i]));
    }
    save(path.join(dir, 'fanart.jpg'), await p.evaluate(g => frame(g.world, g.opts, g.t + 12, 1920, 1080, [{ cam: 'wide', i: 0, x: 0, y: 0, w: 1920, h: 1080 }]).toDataURL('image/jpeg', .88), g));
    console.log('done', g.id);
  }
  await b.close();
})();
