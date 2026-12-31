# Contributing to Yosemite Arcade

Thanks for wanting to help. This page says how to build the app, how to check a change, and the few rules every
change keeps. For a bug or an idea, [open an issue](../../issues/new/choose) first: the forms ask for what is needed
to reproduce it. For a larger change, an issue before the code saves you work: it may touch one of the rules below.

## Build it

No Gradle: the build is two scripts that call the Android tools directly (why: [docs/gradle-assessment.md](docs/gradle-assessment.md)).

```powershell
.\build.ps1                 # Windows, signed with your own key
```
```sh
./build.sh --unsigned       # Linux or Git Bash, no key needed
```

- **Tools:** exactly the versions [tools/versions.txt](tools/versions.txt) names: JDK 17, Android SDK build-tools,
  `platforms;android-34`, and the NDK for the native sound library (without it the app uses Java's audio). The
  build stops, saying which, on any other version.
- **Libraries:** the first build downloads the few it needs into `libs/` and checks each against its SHA-256 in
  [libs.txt](libs.txt).
- **Signing:** with your own keystore (`arcadetv-test.keystore` and `.keystore-pass`, both git-ignored). A build
  signed with your key can't install over a published copy: uninstall that first.

## Check it

- **Every check:** `tests/ci.sh` (compile, old-Android API use, unit tests, the generated controllers, Android
  Lint, an unsigned build). GitHub runs the same script on every push and pull request; it must pass.
- **Before each commit, on Windows:** `git config core.hooksPath tests/hooks` once per checkout. The hook runs the
  compile, old-Android and unit-test checks on exactly what you are committing, and refuses the commit if one fails.
- **Unit tests:** plain Java in `tests/unit/`, one class per behaviour, named as a sentence
  (`ASaveTheServerAlreadyRemovedCountsAsRemoved`). Run them with `tests\unit\run.ps1`. A fix comes with the test that would
  have caught it.
- **UI tests:** `tests/ui/` drives the app on an Android emulator against a pretend RomM; no server needed. Read
  [tests/ui/README.md](tests/ui/README.md). They wipe the app's data, so they refuse a real device.
- **On a device:** for anything you can see or hear, run it on a TV or an emulator before calling it done. Say in
  the pull request what you ran and what you couldn't.

## The rules every change keeps

[docs/architecture.md](docs/architecture.md) starts with 16 rules. A change that breaks one is wrong even when it
works; if your change seems to need to, raise it in an issue first. The ones people meet most:

- **Streaming only.** Games, saves and states live on the RomM server; nothing is downloaded to the device to run.
- **One way to call RomM.** Every signed-in call goes through `RommApi`, and the sign-in only ever goes to that
  server's own addresses.
- **Old Android is real.** The app runs on Android 7.0 (API 24) and a Fire TV on 7.1. Anything newer sits behind
  an `SDK_INT` check; `tests/api24.ps1` enforces it.
- **No network work on the main thread.**
- **A save is never thrown away** by a retry or an error.
- **One look.** Colours, sizes and type come from `Look`; the design rules are in [docs/layout.md](docs/layout.md).
- **Internal names stay.** The package name, the `ArcadeTV` bridge and log tag, saved setting names and the like
  are never renamed: installed copies depend on them.
- **No telemetry.** The app talks only to the services [PRIVACY.md](PRIVACY.md) lists. A change that adds one
  updates that page in the same pull request.

The code is one flat Java package, but every class belongs to one of ten areas listed in
[tests/areas.txt](tests/areas.txt). A unit test fails when a change adds a new tie from one area to another;
if the new tie is right, add it to [tests/area-ties.txt](tests/area-ties.txt) and say why in the pull request.

## Where things are

- `app/java/com/yosemite/arcade/`: the app. Each class's header says what it does.
- `app/assets/`: the pages and on-screen controllers. The controllers (`pad_*.html`, `pad_*.json`) are generated
  by `tools/pads/`: change the generator and run it, never the files themselves (`tests/pads/regen.py` checks).
  The same goes for the block of colours at the top of `phone.html`, `touchpad.html`, `call.html` and `friend.html`:
  it is written from `Look.java` by `python tools/colours.py`, and a unit test fails on a colour typed into a page.
- `docs/`: how the parts work together. Start with [docs/architecture.md](docs/architecture.md), then the doc for
  the area you change.
- `tests/`: the checks above, plus `tests/device/` (tools for testing on a real TV and phones).

## Pull requests

- **Small, one concern each.** A fix and a tidy-up are two pull requests.
- **No change a player would notice** unless that is the point of it. If it is, add a short note for players under
  `## Next` in [CHANGELOG.md](CHANGELOG.md), in plain words.
- **Don't change the version number**; releases are made by the maintainer ([RELEASING.md](RELEASING.md)).
- **No addresses, keys or tokens** in code, tests, docs or commit messages. Use made-up ones (`romm.example.com`,
  `192.168.0.10`).

By contributing you agree that your work is published under the project's license, the GPL 3.0 ([LICENSE](LICENSE)).
