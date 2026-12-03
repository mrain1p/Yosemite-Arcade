# Arcade TV trailer

A ~30 second promo video (1920x1080, 30 fps), rendered from code:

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
