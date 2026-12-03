// node shot.js <world> <cam> <t> <w> <h> <out.png> [optsJSON]
const { chromium } = require('playwright'); const fs = require('fs'); const path = require('path');
(async () => {
  const [world, cam, t, w, h, out, opts] = process.argv.slice(2);
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--allow-file-access-from-files'] });
  const p = await b.newPage(); p.on('console', m => console.log('page:', m.text())); p.on('pageerror', e => console.log('ERR', e.message));
  await p.goto('file://' + path.join(__dirname, 'art.html')); await p.waitForFunction('window.ready', null, { timeout: 60000 });
  const d = await p.evaluate(([world, cam, t, w, h, opts]) => frame(world, JSON.parse(opts || '{}'), +t, +w, +h, [{ cam, i: 0, x: 0, y: 0, w: +w, h: +h }]).toDataURL('image/png'), [world, cam, t, w, h, opts]);
  fs.writeFileSync(out, Buffer.from(d.split(',')[1], 'base64')); await b.close(); console.log('wrote', out);
})();
