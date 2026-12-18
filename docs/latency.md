# How fast is it? Measurements and what we do about delay

The README has the short version. This page has the numbers behind it, how they were taken, what the app does to
keep delay down, and what was tried and dropped.

## Press to picture, against Moonlight and Steam Link (2026-12-18)

Mario Kart 64, paused, the cursor moved between "Continue game" and "Quit": 40 presses a run, one a second.
Medians, with the middle 80% of presses in brackets. Every app streamed 1080p at 60 fps.

| TV | Wi-Fi | Yosemite Arcade | Moonlight (Apollo) | Steam Link |
|---|---|---|---|---|
| Google TV Streamer | 5 GHz | **153 / 156 ms** (129–191), Lowest delay | 160 ms (144–184) | 182 ms (162–206), Fast |
| Fire TV Stick 4K | 2.4 GHz | **167 ms** (134–204), Lowest delay; 158 ms on Smooth | 174 ms (157–193) | not timed (see below) |

**Phone** (Galaxy Z Fold, upright, playing on its own screen, presses as taps on the on-screen D-pad, our app only):

| Network | Yosemite Arcade |
|---|---|
| Home Wi-Fi, 5 GHz | **127 ms** (110–145) |
| Mobile data, 5G, away from home (through the https address) | **158 ms** (130–186) |

- **Same game, same emulator, same save.** Our app streams from a stream seat (RetroArch in a container on the
  server). Moonlight and Steam Link stream from a gaming PC on the same network, wired, running the same RetroArch
  version, the same N64 core with the seat's core options, and the same save state.
- **Most of each number is the game.** Mario Kart's menus run at 30 fps and take a few frames to answer. On the seat
  alone, with no network and no TV, the same menu answered in 79 to 110 ms (2026-12-14). What streaming adds on top
  is the gap between that and the table.
- **Each app's own defaults matter.** Left alone, Moonlight streamed 1440p at 40 Mbps on the Streamer (224 ms) and
  720p at 10 Mbps on the Fire TV. The table uses 1080p for every app. Steam Link was set to Fast, 1080p (its default
  on that TV was Enhanced 4K).
- **Steam Link on the Fire TV:** not in Amazon's store. Installed by hand (the same version as on the Streamer)
  it streams, but the Fire TV's own screen recording sees only grey where its picture is, so this method can't time it.
- **Not in the numbers:** the controller's own radio hop and the TV panel's own delay. Both are the same for every
  app on a TV.
- **The noise:** each TV records at about 33 fps, so a reading can be up to one frame (30 ms) late, the same for all
  apps. Runs differ by 10 to 15 ms from one to the next; compare within a row.

### Earlier figures (in-app probe, 2026-12-13/14)

The app's own probe (Debug mode, F12 in a game) times a press to the app's own decoded picture, before the TV's
compositor. Same game and menu: Streamer 112 ms, Fire TV 139 to 146 ms. On a phone on mobile data (a Galaxy Fold):
Lowest delay 50 ms median, Smooth 79 ms, timed on another game screen, so not comparable with the tables.

## How it was measured

No camera. The TV records its own screen with its own clock stamped on every frame, and makes the presses itself,
writing the same clock at each one. On a phone the presses are finger taps on the on-screen controller. Our app on a TV gets real remote presses through its whole input path. Moonlight and
Steam Link take presses only from real controllers, so each press goes over the network to a small listener on the
gaming PC that presses the key there. The kit, with a how-to and the traps: [`tests/device/latency/`](../tests/device/latency/README.md).

## What the app does about delay

- **Its own player, not a browser.** The stream (Selkies on the seat) is decoded with Android's hardware decoder in
  low-latency mode, with the low-latency keys of each chip maker (MediaTek, Qualcomm, Amlogic, Exynos, HiSilicon),
  and drawn straight to the screen.
- **Lowest delay by default.** Each frame is shown the moment it is decoded. Smooth (the player's choice) holds one or
  two frames, about 20 ms, so motion stays even on Wi-Fi that delivers frames in bunches.
- **No fixed sound cushion.** Sound plays through the TV's low-latency output where it has one, and its queue grows
  only after a dropout, then shrinks again.
- **The TV in game mode.** The app asks the TV for its low-latency picture mode (ALLM), sets the screen to the
  stream's frame rate, and holds Wi-Fi in its low-latency mode during a game.
- **The seat paces itself to the TV.** The app tells the seat how fast it really decodes, so a slow TV gets fewer
  frames instead of a growing queue; it acknowledges every frame so the seat can see the network fill up.
- **Run-ahead on the seats** for the 8- and 16-bit consoles, which takes one frame of the game's own delay away.
- **Advice instead of tricks:** 5 GHz Wi-Fi or a cable, the TV's Game mode, and plain stereo sound (a TV set to
  re-encode everything as surround adds delay). The first-run Check says so where it applies.

## Tried and dropped

- **H.265.** Built, with a per-device trial. On the Streamer it was no faster (113 against 112 ms); on the Fire TV
  its decoder took 18.5 ms a frame against 7.7. Off for players; it may come back where it clearly pays.
- **Turbo encoding and a lower-quality encode (crf):** no change beyond the noise on the Fire TV.
- **Fewer swapchain images on the seat:** no change beyond the noise. Taken back.
- **A smaller sound buffer on the Fire TV** (24 ms): it grew back to 32 within minutes on 2.4 GHz.
- **Smaller sound packets from the seat:** sound arrives in lumps at the picture's pace, so it would not come sooner.
- **A UDP stream instead of the websocket:** every server owner would have to open and forward ports; not done.
