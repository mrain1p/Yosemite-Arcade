# Yosemite Arcade trailer (formerly Arcade TV)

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
node assets2.js               # Talk screen and the SNES, Genesis, N64, PlayStation, GameCube and Wii pads
python3 music2.py music2.wav
PAGE=trailer2.html MUSIC=music2.wav node render.js arcade-tv-trailer-2.mp4
```

`node stills.js 4 12.5` writes single frames to check (set `PAGE=trailer2.html` for version 2).

## Final version (Yosemite Arcade, 60 s)

`trailer5.html` with `music5.py`. It uses no real game assets and no drawn copies of the app. The screens are the
app's real Activities, rendered by its own code against a test RomM that holds a made-up library of 15
original games. The gameplay is original low-poly 3D in those games' worlds. The phone screens are the app's
own `phone.html` and controller pads. How each part is made is in `tools/README.md`.

The story:
- cold open on gameplay;
- signing in from the phone;
- **profiles (new in 0.25.7)**: "Who's playing?";
- the home screen, consoles and a game page;
- Press play;
- four seats, with a Bluetooth pad or a phone;
- 4-player split screen;
- friends joining from their own homes;
- Play together and parties;
- cameras and chat over the game;
- a montage of N64, PlayStation, GameCube, Wii, PS2 and Dreamcast games;
- the end card: **Coming soon, for Android devices** (no link yet).

```sh
node assets3.js
python3 music5.py music5.wav
PAGE=trailer5.html MUSIC=music5.wav DUR=60 node render.js yosemite-arcade-trailer.mp4
```

It needs `final/clips/` and `final/frames/` (git-ignored, made by `tools/`); `final/screens/`, `final/covers/`
and the phone captures are committed.

## 60 second draft (the plan in PLAN.md)

Built from the current screens to judge the story and pacing; the screens get recaptured once the redesign
ships. `trailer3.html` reuses pieces of versions 1 and 2 (it was assembled from them, and stands alone).

```sh
node assets.js && node assets2.js
python3 music3.py music3.wav
PAGE=trailer3.html MUSIC=music3.wav DUR=60 node render.js arcade-tv-trailer-60s-draft.mp4
```

## 60 second draft 2

Tighter cut of the draft above: a cold open (friends' cameras and chat over the game), shorter captions,
closer shots of the screens, and an end card with a QR code to this repo.

```sh
node assets.js && node assets2.js
python3 music4.py music4.wav
PAGE=trailer4.html MUSIC=music4.wav DUR=58 node render.js arcade-tv-trailer-draft2.mp4
```

### Real gameplay and box art

Drop your own files into `media/` and render again; anything missing falls back to the drawn placeholders.
Everything in `media/` is git-ignored, so game footage and covers never get committed.

- `media/gameplay/`: up to 4 clips (`.mp4`, `.webm` or `.mov`), used in name order:
  1. the game after Play is pressed (also the cold open),
  2. the game behind the camera tiles and chat,
  3. the game on the phone's Watch screen,
  4. the trailer pop-up on the game page.

  With fewer than 4, they repeat. Clips of 5–10 s work best; they are muted (the soundtrack plays over them).
- `media/covers/`: box art (`.jpg`, `.png`, `.webp`). The file name becomes the game's name on screen,
  e.g. `Super Mario Sunshine.jpg`; the first one is the featured game.
- `media/game.json` (optional): details for the featured game's page, so the placeholder ones aren't shown
  next to real art. Any field can be left out:

  ```json
  { "eyebrow": "GAMECUBE · 2002", "chips": ["Jul 19, 2002", "1 player", "Platformer"],
    "igdb": "92", "launchbox": "4.5 / 5", "summary": "One or two sentences about the game." }
  ```

  The screenshots row and the details block further down the page are still drawn placeholders.
