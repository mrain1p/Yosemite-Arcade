# Unit tests

The app's plain logic, run on this PC's JVM. No device, no server, no downloads, no keystore.

```
powershell -ExecutionPolicy Bypass -File tests\unit\run.ps1 [-Repo <checkout>] [-Fresh]
```

The last line is `unit tests: N passed` (exit 0) or `UNIT TESTS FAILED: ...` (exit 1).
About 6-10 s when nothing under `app\` changed (the compiled app is kept in `%TEMP%` and reused), 10-30 s
after an app change. `-Fresh` compiles the app again; `-Repo` tests another checkout's app with these tests.
Tools and `libs\` are found by `tests\_env.ps1`, the same way as for the other checks.

## House style

- **The class name states the claim**: `SameSaveFilesMeanSameCard`, `OlderVersionsSortLower`. One class per
  subject. Test methods say the case: `testTenIsNewerThanNine`.
- **One line on the incident** when a test exists because something broke for real: version, date, what happened
  (the long story is in the project's history notes).
- **No Android at run time.** `android.jar` has no code: every method throws `Stub!`, `org.json` and `TextUtils`
  included. Tests compile against it, and it is last on the classpath when they run. Constants
  (`KeyEvent.KEYCODE_*`) are fine, they are copied in at compile time.
- **Stand-ins (`fakes\`) stay tiny and obvious.** One only when it unlocks a valuable test; a few lines each;
  never a fake of something big (`org.json`, `Context`, views). Today: `Looper`, `Handler` (keeps what was posted;
  a test runs it with `Handler.runPosted()`), `HandlerThread`, `SystemClock` (a test can set the time), `Log`,
  `Base64`, `CookieManager` (no cookies), `Uri` (well-formed addresses only).
- **Never change `app\` to make a test pass.** If the logic can't be reached, it goes on the list below.
- Tests may talk to `Web` (a server on 127.0.0.1 inside the test) and write under the temp folder. Nothing else.
- Addresses and names in tests are made up (`192.168.0.10`, `romm.example.com`). The repo is public.

## Adding a test

1. New file `tests\unit\<ClaimAsAName>.java`, `package com.yosemite.arcade` (so it reaches package-private code).
2. `public static void test...()` methods. Nothing to register: every class in this folder is run.
3. Use `T.eq(expected, actual, "why")`, `T.yes(cond, "why")`, `T.no(cond, "why")`;
   `T.priv(SomeClass.class, "name", args...)` for a private static method; `T.repo()` for a project file.
4. Run `run.ps1`. Check the test can fail: break the expected value once.

**A test that fails because the app is wrong** stays in, and goes on `T.KNOWN_FAILING` with one sentence on
what is wrong. It is shown on every run without failing it, and reported once it passes again.

`waiting\` holds finished tests that can't run yet (not compiled). Each says at the top what unblocks it.

## Suspected app bugs (in `T.KNOWN_FAILING`)

- `StreamInput.remap()`: a phone joining on a lower number than a phone already playing sends its join for a
  gamepad before the other phone's leave for that same gamepad.
- `HomeFeed.ago` / `dayTag`: days are counted as milliseconds / 24 h, so across the day the clocks go forward
  "yesterday" reads "today".

## Needs a small extraction

Logic worth testing that can't be reached from the PC today.

| What | Why not now | Extraction |
|---|---|---|
| `StreamScreens.isoTime` | `StreamScreens` loads `Look`, whose static `PathInterpolator` is Android | move to a plain class; test waits in `waiting\ServerTimesAreReadAsUtc.java` |
| `Library.oneEach`, `Library.Game.from` | `Library`'s static cover cache needs `LruCache` and `Build` | move to a plain class; test waits in `waiting\OneGameShowsOnceInARow.java` |
| `SaveArchives.pairedWith / restored / latest / overview / restoredBefore` | all `org.json` | take plain lists or small value classes instead of `JSONObject` |
| `SaveArchives.readCard` | zip-directory reading sits behind HTTP (tested through `Web`) | split out `(tail bytes) -> card` |
| `SearchActivity.wordByWord` | the "every word is in the name" loop is inline after a fetch | `matchesEveryWord(name, query)` |
| `PhoneHub.Client.message` | phone message reading needs a socket | static `parse(text)` |
| `Phones` (`RELAY.claimSlot`), `StreamParty.phoneHost.claimSlot` | seat choice needs sockets, `Context`, `InputDevice` | static `lobbySeat(taken, pads, prefer, next)` |
| `SelkiesSocket.writeFrame / readLoop` | WebSocket framing needs a socket and `android.os.Process` | static `encode` / `decode` |
| `Party` state changes | `org.json` and `Hangout` throughout | a plain state class under the JSON reading |
| `Hangout.tooOld` | reads a private map filled from the server | pass the versions in |
| `GameCounts` | `SharedPreferences` | counting on a plain map |
| `Profiles.colour` | needs a `Context` | static `colourOf(name)` |
| `StreamInput.onRemoteKey`, controller side of the seat mapping | `KeyEvent`, `InputDevice` (phones cover the same `seatMap`) | key code and source passed as ints |
| `PadBridge` option bits, dead zone | inside `InputDevice` handling | static helpers |
| `HomeFeed.ago`, `TogetherData.ago`, `BrowseUi`, `StreamScreens` day counting | read the clock themselves | one shared `daysAgo(then, now, zone)` |
| `MainActivity` address helpers, `Updates.plain`, `SettingsActivity.splitNotes`, `SearchActivity.plain / rank` | private (tested by reflection) | make package-private |
| `StreamSession.station`, `MainActivity.romIdOf` and friends | `android.net.Uri` (tested through the stand-in) | `java.net.URI` would drop the stand-in |

Not a unit-test matter: the same `versionCode` on two branches. That needs a check against the tags.
