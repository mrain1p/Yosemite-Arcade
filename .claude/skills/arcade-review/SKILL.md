---
name: arcade-review
description: Run the periodic health pass on Yosemite Arcade — a whole-app code review by area, the security pass, every combination of devices and people, every press, save and screen, failure tests, a first-run pass, numbers, the untested list, and pruning of stale notes. Use when asked to review the app or the project as a whole, on the scheduled health check, and before a milestone release. For a single change, use the built-in /code-review instead.
---

# The periodic health pass

`/code-review` reviews a change. This reviews what is already there, and the project around it. Run the
parts the moment calls for; a full pass is all ten. Findings go in one dated file,
`design/review/review-<date>.md`, as a table with a **status** column (open, fixed in <version>, accepted
with a reason, deferred), so a decision is made once.

## 1. Code review by area

One reviewer per area, in parallel, each told to read the area's files, `docs/architecture.md` and the area doc
it points to (`docs/layout.md`, `docs/streaming.md`, `docs/people.md`), and to
report only defects with a concrete failure (input or state → wrong result). Give reviewers the code, never an
earlier pass's conclusions: an anchored reviewer confirms what it was told. Then **check every finding
yourself against the code** before it reaches the list; an unchecked finding is a rumour. A new file that fits
no row joins the nearest one; add a row when an area grows (`ls app/java/com/yosemite/arcade`).

| Area | Files |
|---|---|
| Streaming | `StreamActivity`, `StreamStart`, `StreamRunning`, `StreamSession`, `SelkiesSocket`, `VideoPipe`, `FrameShow`, `AudioEngine`, `StreamInput`, `OwnSlots`, `StreamScreens`, `PlayMenu`, `app/jni` |
| Stats and saves | `StreamStats`, `StatsVerdict`, `SaveArchives`, `SavePicture*`, `StreamSavePicture`, `PlaySessions` |
| Phone game screen and controllers | `StreamTouchPad`, `TouchFace`, `GameLayout`, `PadActivity`, `PadLink`, `PadLan`, `assets/touchpad.html`, `assets/pad_touch.js`, `assets/pad_*.json` |
| Cameras and calls | `Camera*` (`CameraPlace`, `CameraSend`, `CameraState`), `PartyCall`, `assets/call.html` |
| Library | `LibraryActivity`, `Home*`, `Games*`, `Browse*`, `Search*`, `Game*`, `QuickActions`, `Library`, `ImageCache` |
| Together | `Hangout`, `Party*`, `Messages`, `PlayingWatch`, `Presence`, `Together*`, `RoomLink`, `RoomMedia`, `LocalMedia` |
| Players and phones | `PadBridge`, `Phones`, `PhoneHub`, `PagePhones`, `StreamParty`, `SettingsPlayers`, `assets/phone.html` |
| Sign-in and profiles | `Auth`, `SignIn*`, `PasswordSignIn`, `PhoneLogin`, `Profiles*`, `Romm`, `RommApi`, `Store`, `Updates` |
| First run and invites | `Welcome*`, `FirstRun`, `SetupSteps`, `SetupTips`, `DeviceCheckActivity`, `Invite*` |
| Website layer | `MainActivity`, `assets/tv.js`, `assets/padshim.js`, `PageAudio` |

Look hardest for what has bitten before: work on the main thread, a lock held across a codec or network
call, a retry that could lose a save, an identity change that forgets a running party, an API newer than
Android 7.1, a second copy of a decision that has one home (address choice, stream route, HTTP client).

## 2. Security pass

The standing risks, each re-read against the current code:

- The LAN pages (`PhoneHub`, `PhoneLogin`, `JoinActivity`): secret path length, what an unauthenticated
  device on the same Wi-Fi can do, and that the phone sign-in page carries a password over plain http on
  the LAN (accepted for now; say so each pass).
- The `ArcadeTV` page bridge: which origins get it, what a page can ask native code to do.
- WebView: file and content access off, navigation limited to the server's origins and the sign-in provider.
- Where tokens and cookies are kept (`Store`, `Profiles`), and that `Auth.apply` never sends them elsewhere.
- The updater: package, newer code, same signing certificate, published hash, all checked before install.
- Debug hooks work only with debug mode on. The event log on shared storage: no tokens, passwords or codes.
- Exported components in the manifest; the foreground service's stated reason.
- What the hangout broadcasts versus sends privately.

## 3. Every combination of devices

Play together is many pairings, and the one a change was built on is rarely the one that breaks. Walk each row
(skill `arcade-two-device` says how), with the same five checks each time: it joins; everyone gets the seat they
should; presses reach the game; sound, camera and voice come through; chat works; it ends with no seat held on the
server. Then the same rows as a **party** (room → game → back to the room).

| # | Setup | Here? |
|---|---|---|
| 1 | One TV and its controller | yes |
| 2 | TV + a phone as controller in the room: the app (PadActivity), the home-Wi-Fi page, the https page | yes |
| 3 | Two local players on one TV (two controllers, or controller + phone: one more slot on the TV's own connection) | yes |
| 4 | TV host + a guest TV away | in part: the Fire TV through the server's web address stands in for "away" |
| 5 | TV host + a guest on the phone app, away | yes |
| 6 | Phone host + TV guest | yes |
| 7 | Phone vs phone, both on the app | yes: start the second phone AVD (`pickwick_phone2`, port 5558); stop any emulator not needed first, the PC's memory is tight |
| 8 | Two local + two away (a TV with two local players, two guests elsewhere) | never run: three or more devices together; needs people for the real case |
| 9 | A guest with their own phone as controller for their own TV | yes (TV + Fire TV + phone) |
| 10 | A friend without the app: the phone page only, from away | yes (the page in a browser) |
| 11 | A guest on mobile data | needs a real phone |
| 12 | An in-browser game + phones in the room | yes |
| 13 | The Fire TV as host and as guest in 4-6 (Android 7, the slowest box) | yes |
| 14 | The same account on two devices | yes. Another console: both games run, RomM refuses nothing. The same console: RomM answers 409 and the app must say why and offer Back, Go back in, Save and quit it (hold the first game from the PC with `tests/server/seatplay.py`) |

Say which rows were walked and which wait for people; never claim a row that wasn't.

## 4. Every press, every save, every screen

- **Input:** every console's controller, every button and both sticks in all four directions, proven at the seat
  (skill `arcade-pads`, `fingers.mjs`), in the phone app and on the phone page. A stick direction once looked
  dead in a fake-phone run: settle each doubt at the seat.
- **Saves round trip** per kind of console: one with save states, one without (Switch, 3DS, Wii U, Vita: the
  game's own save), an in-browser game, and stream → in-browser → stream on one game. Save and quit, resume, the
  right progress each time, no false warning.
- **Screens on the real devices:** every TV screen on the real TV (edges: nothing cut, nothing oddly far in;
  `--ez edges true` shows the TV's cut), and the phone upright and sideways, a 360 dp phone, a tablet, an open
  Fold (`wm size` / `wm density`, put back after). Compare with the approved design (skill `arcade-design`).

## 5. Failure tests

The screens people see when things go wrong are the least tested. Use `tests/device/faultproxy.mjs` (a
proxy between the emulator and the server that can drop, slow or cut on command) and the server-side
session delete to see each: no picture in 10 s, connection lost mid-game, session ended by an admin, console
busy, memory-card question, slow game rows, server unreachable, sign-in expired, host gone from a party.

What the proxy cannot do, each found the slow way:
- It is a new server to the app, and the app soon learns that server's away address from another person's app in
  the hangout. `down` then shows nothing: the app uses the away address. Run `down` and `stall` right after adding
  it, or read the log for "names this server's away address".
- The stream passes through it only with its https side set up (`--also 443=...`, `fakedns.mjs`, the emulator
  started with `-dns-server 127.0.0.1`: `tests/device/README.md`, "The game's stream through it"). Without that, `cut`
  only cuts RomM's API calls. To end a game from outside, delete the test account's own session from the PC
  (`DELETE /api/streaming/sessions/<slug>?claimed_at=...&save=false` with its token).
- A game claimed through it cannot hand its save to RomM at the end (the seat uploads to the address the claim came
  in on). Use the test account and a game whose save does not matter.
- Airplane mode on an emulator does not cut a running stream.

## 6. First-run and random-press

- Wipe the emulator's app data and go through setup as a stranger: find a server, sign in, first game.
  Wipe only `arcade_shots` (never a signed-in emulator: the first run offers sign-in by phone page or typed
  password, never the code, and the token hook sits behind Debug mode, so a wiped one cannot be signed in again
  without a password). Run it against the made-up library (`tests/device/demolib.py`, address `10.0.2.2:8099`):
  it accepts any made-up name and password, so the whole run to the library can be walked. No game streams
  through it; the first game is the one part still owed. The emulator's own "Set up Google TV" prompt may cover the
  app once: Cancel it and start the app again.
- `adb shell monkey -p com.yosemite.arcade --pct-nav 75 --pct-majornav 8 --pct-syskeys 0 --pct-touch 0 --pct-motion 0 --pct-trackball 0 --throttle 150 -v 3000` on the
  **emulator with the test account only**. Random presses can start streams, send messages or reset the app.
  Keys only: random taps leave a TV emulator in touch mode for good (no focus, the remote does nothing in the app
  until the emulator restarts). It ends with a game running: quit it without saving, and say which saves it left.

## 7. Numbers

`tests\device\after-release.ps1`: errors and crashes since the last pass, memory after opening and closing
each main screen (leaks matter on a 32-bit TV), slow frames per screen. Stream numbers on the TV and the Fire
TV: time to first picture, sound delay, frames dropped per second in fast motion on Lowest delay and on Smooth.
Measure on today's build; an old log is a hint, never the number. Compare with the last pass's table.

Press to picture, our app only, on both TVs (and a phone when one is plugged in): the latency kit
(`tests/device/latency/README.md`, our app needs no gaming PC), same scene as `docs/latency.md`'s table (RetroArch's menu over the running game). More than
15 ms worse than that table on the same device: find out why before the release. Rerun the other apps only after a
change to how we stream, or once a year; then update the table and its date.

## 8. The outside

Run `arcade-upstream` (RomM changes, requests that landed) and the seat check in `arcade-server`.

## 9. Prune

- `CLAUDE.md` stays short: anything that grew there moves to a skill, a doc or `design/history.md`.
- Each skill: is every line still true? Delete what the code or RomM made stale.
- `design/backlog.md`: move done items down.
- Memory notes: merge duplicates, drop what a skill now holds.

## 10. The untested list

Run every entry of `design/untested.md` an agent can check ("An agent can check" part); tick what passes with
the version, write what failed. Leave the "Needs Michael" part as a short list for him. Run one emulator at a
time unless a row needs two; the PC runs out of memory with three.

## Report

Lead with what a player could hit today. For each finding: where, what goes wrong, how big the fix is.
Separate "this breaks a written rule" from "I would have done it differently"; only the first is a finding.
End with what was checked and found fine, so the next pass doesn't re-walk it.
