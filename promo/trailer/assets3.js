// Final version captures (into final/): the phone's Join and Talk screens (assets/phone.html, filled with sample people and chat)
// and the controller pads for several consoles (assets/pad_*.html), at 2x.
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');
const ASSETS = path.join(__dirname, '..', '..', 'app', 'assets');
const out = f => path.join(__dirname, 'final', f);
const RENAME = () => { const w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT); while (w.nextNode()) w.currentNode.nodeValue = w.currentNode.nodeValue.replace(/Arcade TV/g, 'Yosemite Arcade'); };
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 });
  await p.goto('file://' + path.join(ASSETS, 'phone.html'));
  await p.waitForTimeout(300);
  const rects = await p.evaluate(() => {
    document.querySelectorAll('section').forEach(s => s.classList.remove('on'));
    document.getElementById('talk').classList.add('on');
    document.getElementById('talkEyebrow').textContent = 'TALKING · 4 HERE';
    document.getElementById('talkGame').textContent = 'Turbo Tanuki: Double Drift';
    const people = [['Sam (you)', '#C08CFF', '#2b1a4a'], ['Riley', '#3DDC97', '#123a2c'], ['Casey', '#FFB86B', '#4a2a12'], ['Alex', '#6EC6FF', '#12304a']];
    const tiles = document.getElementById('tiles');
    tiles.innerHTML = '';
    people.forEach(([n, c, bg], i) => {
      const t = document.createElement('div'); t.className = 'tile';
      const cv = document.createElement('canvas'); cv.width = 320; cv.height = 240;
      const x = cv.getContext('2d');
      const g = x.createLinearGradient(0, 0, 0, 240); g.addColorStop(0, bg); g.addColorStop(1, '#0B0612'); x.fillStyle = g; x.fillRect(0, 0, 320, 240);
      x.fillStyle = 'rgba(255,255,255,.06)'; x.fillRect(200, 30, 90, 70); x.fillRect(30, 40, 50, 120); // room shapes
      x.fillStyle = c; x.beginPath(); x.ellipse(160, 250, 105, 80, 0, Math.PI, 0); x.fill(); // shoulders
      x.beginPath(); x.arc(160, 112, 52, 0, Math.PI * 2); x.fill(); // head
      x.fillStyle = 'rgba(0,0,0,.25)'; x.beginPath(); x.arc(160, 112, 52, 0.2, Math.PI - 0.2); x.fill();
      t.appendChild(cv);
      const nm = document.createElement('div'); nm.className = 'nm'; nm.textContent = (i === 3 ? '🎙 ' : '') + n; t.appendChild(nm);
      tiles.appendChild(t);
    });
    const msgs = document.getElementById('talkMsgs');
    msgs.innerHTML = [['Riley', 'gg that last lap was wild'], ['Casey', 'rematch? I call the blue kart'], ['Alex', 'joining from my parents\' place 👋'], ['Sam', 'starting the party now']]
      .map(([n, m]) => `<div><b>${n}</b> ${m}</div>`).join('');
    document.getElementById('tMic').textContent = '🎤 Mic on';
    document.getElementById('tCam').textContent = '📷 Camera on';
    return [...tiles.children].map(t => { const r = t.getBoundingClientRect(); return [r.left, r.top, r.width, r.height]; });
  });
  await p.evaluate(RENAME); await p.screenshot({ path: out('phone_talk.png') });
  await p.reload(); await p.waitForTimeout(400);
  await p.evaluate(COVER => { document.getElementById('game').textContent = 'Turbo Tanuki: Double Drift'; const c = document.getElementById('console'); if (c) c.textContent = 'Nintendo GameCube · Streamed from your server'; document.getElementById('name').value = 'Riley';
    const $ = id => document.getElementById(id);
    $('live').classList.remove('off'); $('liveText').textContent = 'Playing now';
    $('console').textContent = 'Nintendo GameCube · on Sam’s TV';
    $('art').style.background = 'none'; $('glow').style.background = 'url(' + COVER + ') center / cover';
    $('cover').src = COVER; $('cover').hidden = false; $('artTitle').hidden = true;
    const seat = ['#9205F2', '#2F7CF6', '#1FA97A', '#F5A04A'];
    $('avs').innerHTML = [['S', 0], ['C', 1], ['A', 2]].map(([l, i]) => `<b style="background:${seat[i]}">${l}</b>`).join('') + '<b class="free">1</b>';
    ['play', 'watch', 'talkBtn'].forEach(x => { if ($(x)) $(x).hidden = false; }); $('roomTitle').textContent = 'Sam, Casey and Alex are in'; $('roomSub').textContent = 'You get Player 4'; $('room').hidden = false;
  }, 'file://' + require('path').join(__dirname, 'final', 'cover.png'));
  await p.waitForTimeout(400);
  await p.evaluate(RENAME); await p.screenshot({ path: out('phone_join.png') });
  fs.writeFileSync(out('phone_talk.json'), JSON.stringify(rects));
  const p2 = await b.newPage({ viewport: { width: 844, height: 390 }, deviceScaleFactor: 2 });
  for (const pad of ['GameCube', 'PlayStation', 'N64', 'Wii', 'Dreamcast']) {
    const html = fs.readFileSync(path.join(ASSETS, `pad_${pad}.html`), 'utf8');
    const shell = JSON.parse(fs.readFileSync(path.join(ASSETS, `pad_${pad}.json`), 'utf8')).shell || '#C7C5CB';
    await p2.setContent(`<body style="margin:0;background:${shell};overflow:hidden"><div style="position:relative;width:844px;height:390px;transform-origin:0 0;transform:scale(${844 / 850})">${html}</div></body>`);
    await p2.screenshot({ path: out(`pad_${pad}.png`) });
  }
  await b.close();
})();
