const { chromium } = require('playwright');
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 1920, height: 1080 } });
  await p.addInitScript(`window.MEDIA = ${JSON.stringify(require('./media.js')())}`);
  p.on('pageerror', e => console.log('ERR', e.message));
  await p.goto('file://' + __dirname + '/' + (process.env.PAGE || 'trailer.html'));
  await p.evaluate(() => document.fonts.ready);
  const times = process.argv.slice(2).map(Number);
  for (const t of times) {
    await p.evaluate(t => render(t), t);
    await p.screenshot({ path: `${process.env.PRE || 'still'}_${t}.jpg`, quality: 70 });
  }
  await b.close();
})();
