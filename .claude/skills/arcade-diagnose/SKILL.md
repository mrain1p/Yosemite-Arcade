---
name: arcade-diagnose
description: Work out why something went wrong in Yosemite Arcade — a game won't start, black picture, no input, sound gaps, stuck loading, a frozen game, a crash, "the other person can't join", an in-browser game that bounces back. Starts from the app's event log and the stream seat's log rather than from reading code. Use for any report of a bad, stuck or strange session.
---

# Diagnose a bad session

**Start from the records, not from the code.** Three of them, in this order:

1. **The app's event log** on the device (release builds too):
   `adb shell cat /sdcard/Android/data/com.yosemite.arcade/files/debug-log.txt`
   That copy exists only while Debug mode is on (Settings > Updates & about). File missing: switch Debug mode
   on; the whole history kept inside the app (600 lines) is written there at once.
   Each stream ends with one line, `Native stream ended (...)`: frames to the screen, lost frames, sound
   delay, dropouts, gaps, keyframe reasons, the sound output's name (`AAudio shared` on a Google TV Streamer means
   its fast output was taken: about 190 ms instead of 12, until the TV restarts; `adb shell dumpsys media.aaudio`
   shows an exclusive endpoint nobody holds), the sound queue while sound played, the picture's average kbps, and
   the picture pacing: Lowest delay, the default (`lowest delay: N frames held a refresh (two came for one), N let go
   ..., N of the held reported shown` or `lowest delay: no frames held ...`), or Smooth's cost when picked (`frames
   waited N ms for their refresh, two waiting N%, N refreshes found none`). A game
   that sits silent (a demo, a title screen) has no sound packets: its sound figures are the output alone.
   Party, phone, library and sign-in events are there too.
2. **The stream seat's log** on the server (`arcade-server`): launches, the emulator's exit code, refused input.
3. **RomM's log**: claims, save pulls, aborted launches.

Do not assert a cause you have not measured. Build a check that goes **red** on the symptom first; the owner
will come back with a counter-observation and be right.

## Read the symptom

| What you see | What it usually is |
|---|---|
| Controller or phone does nothing in a stream; seat log says `DENIED gamepad input ... does not match slot N` | Input sent on a gamepad index the server didn't give this connection. Seats are mapped in `StreamInput`; an extra local player on the host takes one more slot for the TV's own connection (event log `asked for player N on our own connection`, then `our seat: players 1, 2`; seat log `slot change: 1 -> [1,2]`). |
| Held buttons let go every few seconds; seat log "Neutralizing gamepad slot (heartbeat lost)" | Pad heartbeat (`js,h`) older than 2 s. |
| "Connection lost" or 401 right at the start when another game is already running | The game was put on the second seat; something used the first seat's path. `StreamSession.station`. |
| "The game file is missing" before anything is claimed | RomM's `missing_from_fs` is set on the game: the file is gone from the library folder (the 2026-12 Wii U folder was empty). Nothing on the seat to fix. |
| "The game didn't start ... Its file may be missing" after "Starting"; app log "RomM couldn't start ... (session ended/404 before the game ran)" | The seat refused the launch (file missing from disk: "rom path does not exist", in the seat log) and RomM dropped the session, or the seat still ran an earlier game. |
| "No picture" | App log line has frames in / handed to the screen / rendered / keyframes. Frames in 0 at 10 s: nothing reached the TV (network, seat). Frames in but none rendered for 30 s (keyframes asked every 2 s): the decoder, often a phone's software one. |
| Every claim fails with "a session is already active" | An orphaned session on the seat after a failed claim/release. End it the way RomM does (ask first). |
| A Switch game stops taking every button while its picture stays (often on a dialog); the seat log shows the pad accepted and no `DENIED` | The game died inside Eden, which keeps showing its last picture. `ExceptionRaised` in the seat's `/config/.local/share/eden/log/eden_log.txt`; the next Switch start on that seat overwrites it (the one before is `eden_log.txt.old.txt`), so copy it first. |
| Black picture, 0 fps | The emulator exited or crashed on that file (exit code in the seat log), a missing BIOS, or a core that doesn't work for that console. |
| "The game stopped" on the problem page; app log "no picture and no sound for N s while the seat kept the connection" | The emulator died on the seat ("exited while the session was open" in its log). Its own output is `/config/<emulator>.log` in the seat. Dolphin `exit code -6` with "qt.qpa.xcb: could not connect to display :0" there: the seat's Xwayland came up on another display after a restart (stale `/tmp/.X*-lock` files; the session's real one is `DISPLAY` in `/config/.XDG/selkies-session-env.json`), while the broker always points emulators at `:0`. Every GameCube and Wii start fails on that seat. |
| No picture, decoder error at start | The server fell to a software 4:4:4 10-bit encode; the SETTINGS message must say full colour and 10-bit off. |
| Game freezes when it saves; a state that only ever shows "Decompressing State..." | A save state started with a **newer** in-game save than it was made with. `SaveArchives` + `makeRestored` pair them; check which archive RomM restored. The frozen state itself is unusable. |
| "Newer in-game save" offered when nothing was saved | Compare the game's own files (`SaveArchives.card`), never RomM's `content_hash`. |
| Every end line says `over 0 s of sound`, on several devices and seats | Usually the test games, not the sound: they sit on a silent screen (NES Zelda resumed on its name-entry screen, Battle City's title; `new 0 0 0` frames beside `sound packets 0 0 0` is a still, silent picture). Before calling it a fault start a game with music from its first second (SNES A Link to the Past, Start fresh): `sound packets` near 100 a second in the app's log and a loud `design/server/seatpad/snd.sh <seat>` mean sound is fine (2026-12-11: reported as "no sound since this morning", was this). |
| Sound gaps or sound behind the picture | Read the session line. Many gaps with a rising queue target = network stalls (2.4 GHz Wi-Fi); steady large delay on a Fire TV = surround re-encoding (set PCM). The player adds delay only after dropouts. |
| Dropped frames in bursts | Wi-Fi. Ping the server from the device at that moment. |
| Detailed stats "30 of 60 fps on screen" while "dropped" barely moves | The screen let them go, not the app: two frames handed over before one refresh's cut-off, only the newer is shown (Wi-Fi pairs 28 ms then 5 ms apart, Streamer 2026-12-10). The end line's "frames to the screen" against "reported shown" is the real loss; in Lowest delay its "lowest delay: N frames held" says whether `FrameHold` ran (none held on a device that says no cut-off). |
| A friend's voice isn't heard in a game | Both devices' logs. The hearer's `Voice:` lines say why it isn't played (People setting, by the TV here, away, decoder, sound output, only silence, a sound output that never started) or `playing <name>: sound comes out` (said only once the output's play position moves, not when a bit is written); `Room:` says how each phone's marker was read. The talker's `Your mic:` lines: on at the start or why off, sending, Android silencing it, only zeros, bits not sent (backed up: refused in a row by a connected room; or the room not connected for 5 s). No `Voice:` line at all for them: no voice frame arrived. |
| Game shown small in the middle of the picture | The emulator's own viewport on the seat, not the app. |
| In-browser game opens and bounces straight back | A token-only sign-in: RomM's player redirected to its sign-in page. The device needs the website sign-in. |
| In-browser game slow; sound stretched | 32-bit WebView on the TV. Check the emulated frame rate in the page; prefer streaming that console. |
| "Out of memory: Cannot allocate Wasm memory" | Big cores can't run in a 32-bit WebView. |
| Library stuck on "Loading your library..." | RomM's game-row queries can take minutes after a game was played. The app shows without them; the log says which query was slow. |
| OK "does nothing" on a screen | Touch mode after an adb tap (test artefact), a pop-up window holding focus, or a controller press swallowed while a seat waits. |
| Messages and parties unavailable | No device with the website sign-in has opened the hangout; token-only devices can join but not open it. |
| Friend's device shows nothing for several seconds | Token-only device: no live socket, it polls. |
| A blank cover that never loads | A stored picture that doesn't decode (it is dropped and refetched) or a `?ts=` value with a raw space. |
| App crashes only on the Fire TV | An API newer than Android 7.0. `tests\api24.ps1`. |
| App freezes on quitting a stream | A lock held across `MediaCodec.stop()`. Read `dumpsys dropbox --print data_app_anr`. |
| The party dropped someone after they pressed Home | The cached-app freezer; the party service must be running. |

## Then

- Reproduce on the smallest setup: one device, the test account, a small game.
- Fix the cause at the place the rule lives (`docs/architecture.md`), not at the symptom.
- If the fix works around RomM, add it to `design/upstream/watch.md` with the request that would retire it.
- Add the symptom to the table above when it cost more than an hour to find.

## What counts as done

The log lines that show the cause, the check that went red before and green after, the device it was seen
on, and what you could not reproduce.
