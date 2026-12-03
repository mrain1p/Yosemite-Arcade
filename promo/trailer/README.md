# Arcade TV trailer

Two ~30 second promo videos (1920x1080, 30 fps), rendered from code:

- `trailer.html`: every frame is drawn by `render(t)`, so the result is the same on every run. The screens
  copy the app's look (LibraryUi's palette and sizes). The phone shots are the app's real `phone.html` and
  `pad_SNES.html`. The games and their covers are made up.
- `music.py`: an original 120 bpm synth track, cut to the scene changes, mixed with the app's own
  `nav_move` / `nav_select` sounds.

Needs Node with Playwright (Chromium), Python 3 with numpy, and ffmpeg.

```sh
cd promo/trailer
node assets.js              # capture the phone screens
python3 music.py music.wav  # build the soundtrack
node render.js arcade-tv-trailer.mp4
```

Preview one frame by opening `trailer.html` in a browser and calling `render(12.5)` in the console.

## Version 2

Leans on playing together: game details, every console, Bluetooth and phone controllers, friends joining from
anywhere, voice / video / text on the phone, and parties with Ask to join.

```sh
node assets2.js               # Talk screen and the SNES, Genesis, N64 and PlayStation pads
python3 music2.py music2.wav
PAGE=trailer2.html MUSIC=music2.wav node render.js arcade-tv-trailer-2.mp4
```

`node stills.js 4 12.5` writes single frames to check (set `PAGE=trailer2.html` for version 2).
