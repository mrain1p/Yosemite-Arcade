# UI tests

The app on an emulator, driven like a player would (a TV's remote keys, a phone's taps), against a **pretend RomM**
with a made-up library. No real server, no real games, nothing to sign in to.

| File | What it is |
|---|---|
| `run.py` | Runs the tests on one emulator: `python tests/ui/run.py emulator-5556 [part of a test's name]` |
| `tests.py` | The tests. Each is named for what a player gets. |
| `harness.py` | What tests are written with: press, wait until the screen says something, ask what the server saw. |
| `mockromm.py` | The pretend RomM: 4 consoles, 42 invented games, sign-in, favorites. Switches for "down", "expired", "slow". |
| `mockroom.py` | RomM's hangout room (its netplay socket), switched on with `room`: one other person, **Alex**, who is online, answers "here" and joins a party he is invited to. `heard()` is what the app sent; `say()` has Alex send something. `room` "refuse": no room, and RomM won't let the app open one (as for a code sign-in); `room_at` sets one pretend server's room by port. |
| `shapes/`, `shapes.py` | The fields of RomM's answers with every value blanked, recorded from a real RomM. The pretend server fills these. |
| `contract.py` | What the app needs from RomM, as checks. Runs against the pretend server and against real RomM. |
| `contract/` | A throwaway RomM in Docker for those checks (RomM 5.4.1 and the newest 5.5.x). |

## Running them

1. Start an emulator (a TV one and a phone one are different runs). **Emulators only**: the tests wipe the app's data
   and switch the device's animations off, so `run.py` refuses a real device.
2. Install the build to test: `adb -s emulator-5556 install -r YosemiteArcade.apk`.
3. `python tests/ui/run.py emulator-5556`. It ends with `UI TESTS OK` or `UI TESTS FAILED`; a failed test leaves a
   picture of its screen in `tests/ui/out/`.

On GitHub they run in the **ui** workflow on a TV and a phone emulator after a push that touches the app or the
tests. That workflow is not the check a release waits on: an emulator there fails now and then for reasons that are
not the app's.

## Writing one

- A test never sleeps for a fixed time and never looks at pixels: it presses, then `d.wait("words on the screen")`
  or `d.until("what", lambda: mock.seen("/api/..."))`.
- `d.choose("words")` is OK on that item with a remote and a tap by finger, so one test can serve both devices.
  Mark it `@test("tv")`, `@test("phone")` or `@test()` for both.
- `library(d, mock)` at the top puts the app on Home, signed in as `sam`.
- Leave a setting as you found it (`try` / `finally`).
- The pretend server's sign-in: any name, password `arcade`. These are not anyone's credentials.

## Keeping the pretend server honest

A pretend server can drift from the real one while every test stays green. Three things hold it:

- Its answers start from `shapes/`, recorded from a real RomM (`shapes.py`; values blanked, read each file before
  committing).
- `contract.py` runs against it in every CI run (`tests/ci.sh`), and the same checks run against real RomM 5.4.1 and
  5.5.x in Docker in the **contract** workflow (Mondays, on request, and when its files change).
- A field the app starts to need goes into `contract.py` first; then both servers must give it.

## What these tests don't cover yet

- **Inside a streamed game**: the tests start one (the claim and RomM's status) but there is no pretend stream server,
  so the picture, sound and controls are covered on real devices by `tests/device/startcheck.sh`.
- **Parties beyond invite, join and leave**: picking a game, starting it for everyone, voice and cameras. Those are
  covered by the two-device tools in `tests/device/`.
