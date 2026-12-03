// Captures the app's real phone screens (assets/phone.html join page, assets/pad_SNES.html controller) at 2x.
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');
const ASSETS = path.join(__dirname, '..', '..', 'app', 'assets');
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 });
  await p.goto('file://' + path.join(ASSETS, 'phone.html'));
  await p.waitForTimeout(400);
  await p.evaluate(() => {
    document.getElementById('game').textContent = 'Star Courier';
    const c = document.getElementById('console'); if (c) c.textContent = 'Super Nintendo · Streamed from your server';
    document.getElementById('name').value = 'Sam';
  });
  await p.screenshot({ path: path.join(__dirname, 'phone_join.png') });
  const p2 = await b.newPage({ viewport: { width: 844, height: 390 }, deviceScaleFactor: 2 });
  const html = fs.readFileSync(path.join(ASSETS, 'pad_SNES.html'), 'utf8');
  await p2.setContent(`<body style="margin:0;background:#C7C5CB;overflow:hidden"><div style="position:relative;width:844px;height:390px;transform-origin:0 0;transform:scale(${844/850})">${html}</div></body>`);
  await p2.screenshot({ path: path.join(__dirname, 'phone_pad.png') });
  await b.close();
})();
