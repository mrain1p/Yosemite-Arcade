---
name: arcade-review
description: Run the periodic health pass on Yosemite Arcade — a whole-app code review by area, the security pass, failure tests, a first-run pass, memory and smoothness numbers, and pruning of stale notes. Use when asked to review the app or the project as a whole, on the scheduled health check, and before a milestone release. For a single change, use the built-in /code-review instead.
---

# The periodic health pass

`/code-review` reviews a change. This reviews what is already there, and the project around it. Run the
parts the moment calls for; a full pass is all seven. Findings go in one dated file,
`design/review/review-<date>.md`, as a table with a **status** column (open, fixed in <version>, accepted
with a reason, deferred), so a decision is made once.

## 1. Code review by area

One reviewer per area, in parallel, each told to read the area's files and `docs/architecture.md`, and to
report only defects with a concrete failure (input or state → wrong result). Then **check every finding
yourself against the code** before it reaches the list; an unchecked finding is a rumour.

| Area | Files |
|---|---|
| Streaming | `StreamActivity`, `StreamSession`, `SelkiesSocket`, `VideoPipe`, `AudioEngine`, `StreamInput`, `ExtraSeat`, `StreamScreens`, `PlayMenu`, `SaveArchives`, `app/jni` |
| Library | `LibraryActivity`, `Home*`, `Games*`, `Browse*`, `Search*`, `Game*`, `QuickActions`, `Library`, `ImageCache` |
| Together | `Hangout`, `Party*`, `Messages`, `PlayingWatch`, `Presence`, `Together*`, `RoomLink`, `RoomMedia`, `LocalMedia` |
| Players and phones | `PadBridge`, `Phones`, `PhoneHub`, `PagePhones`, `StreamParty`, `SettingsPlayers`, `assets/phone.html` |
| Sign-in and profiles | `Auth`, `SignIn*`, `PasswordSignIn`, `PhoneLogin`, `Profiles*`, `Romm`, `RommApi`, `Store`, `Updates` |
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

## 3. Failure tests

The screens people see when things go wrong are the least tested. Use `tests/device/faultproxy.mjs` (a
proxy between the emulator and the server that can drop, slow or cut on command) and the server-side
session delete to see each: no picture in 10 s, connection lost mid-game, session ended by an admin, console
busy, memory-card question, slow game rows, server unreachable, sign-in expired, host gone from a party.

## 4. First-run and random-press

- Wipe the emulator's app data and go through setup as a stranger: find a server, sign in, first game.
- `adb shell monkey -p com.yosemite.arcade --pct-nav 60 --pct-majornav 20 --pct-syskeys 0 -v 3000` on the
  **emulator with the test account only**. Random presses can start streams, send messages or reset the app.

## 5. Numbers

`tests\device\after-release.ps1`: errors and crashes since the last pass, memory after opening and closing
each main screen (leaks matter on a 32-bit TV), slow frames per screen. Compare with the last pass's table.

## 6. The outside

Run `arcade-upstream` (RomM changes, requests that landed) and the seat check in `arcade-server`.

## 7. Prune

- `CLAUDE.md` stays short: anything that grew there moves to a skill, a doc or `design/history.md`.
- Each skill: is every line still true? Delete what the code or RomM made stale.
- `design/untested.md`: tick what was proven, with the version. `design/backlog.md`: move done items down.
- Memory notes: merge duplicates, drop what a skill now holds.

## Report

Lead with what a player could hit today. For each finding: where, what goes wrong, how big the fix is.
Separate "this breaks a written rule" from "I would have done it differently"; only the first is a finding.
End with what was checked and found fine, so the next pass doesn't re-walk it.
