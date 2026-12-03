// Renders trailer.html frame by frame (render(t) is deterministic) and pipes PNGs into ffmpeg.
const { chromium } = require('playwright');
const { spawn } = require('child_process');
const FPS = 30, DUR = Number(process.env.DUR || 31);
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 1920, height: 1080 } });
  await p.addInitScript(`window.MEDIA = ${JSON.stringify(require('./media.js')())}`);
  p.on('pageerror', e => console.log('ERR', e.message));
  await p.goto('file://' + __dirname + '/' + (process.env.PAGE || 'trailer.html'));
  await p.evaluate(() => document.fonts.ready);
  const ff = spawn('ffmpeg', ['-y', '-hide_banner', '-loglevel', 'error', '-f', 'image2pipe', '-framerate', String(FPS), '-i', '-',
    '-i', require('path').join(__dirname, process.env.MUSIC || 'music.wav'), '-c:v', 'libx264', '-preset', 'slow', '-crf', '17', '-pix_fmt', 'yuv420p', '-movflags', '+faststart',
    '-c:a', 'aac', '-b:a', '192k', '-shortest', process.argv[2] || 'arcade-tv-trailer.mp4'], { stdio: ['pipe', 'inherit', 'inherit'] });
  const total = FPS * DUR;
  for (let f = 0; f < total; f++) {
    await p.evaluate(t => render(t), f / FPS);
    const buf = await p.screenshot({ type: 'png' });
    if (!ff.stdin.write(buf)) await new Promise(r => ff.stdin.once('drain', r));
    if (f % 150 === 0) console.log('frame', f, '/', total);
  }
  ff.stdin.end();
  await new Promise(r => ff.on('close', r));
  await b.close();
  console.log('done');
})();
