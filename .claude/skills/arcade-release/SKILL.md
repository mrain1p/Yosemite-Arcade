---
name: arcade-release
description: Cut a Yosemite Arcade release — bump the version in both places, write the changelog entry, build, publish the GitHub release the in-app updater reads, and record what was and wasn't tested. Use when asked to release, ship, publish or cut a version.
---

# Release Yosemite Arcade

The in-app updater reads GitHub releases of `mrain1p/Yosemite-Arcade` and installs `YosemiteArcade.apk` only
when the package, a newer `versionCode`, the same signing certificate and the published SHA-256 all check out.
So a release is the APK, its `.sha256`, and notes people will read on their TV.

**A release goes out in two steps** (since 2026-12-15; the checklist is `RELEASING.md`, read it each time):
`.\release.ps1` publishes an **early version** (a GitHub pre-release), which only copies with Settings › Updates &
about › Early versions on are offered; `.\release.ps1 -Promote` later makes it the full release everyone gets.
"Release it" from the owner means step 1 unless he says promote; say in the report that it is an early version and
what promoting it waits for. The owner's own devices need Early versions on to be offered step 1.

## Between releases: finished work goes to `main`, unreleased

The owner's rule since 2026-12-11: a release is cut when he asks for one, not per fix. Work is kept safe by
committing it, so a session commits and pushes its own finished work without being asked:

1. Work in your own worktree on a branch cut from `origin/main`, never in the main folder (other sessions'
   unfinished files sit there).
2. When a piece is finished and the four checks pass, commit it. Leave the version alone. What players should
   read goes under a `## Next` heading at the top of `CHANGELOG.md` (make the heading when it is not there).
3. `git fetch`, `git rebase origin/main`, then `git push origin HEAD:main`. A refused push means `main` moved:
   fetch, rebase and push again. A conflict under `## Next` keeps both sessions' lines.
4. Write what was not seen on a device into `design/untested.md`; the device pass happens once, before the release.

Unfinished work is committed too, on its branch, and not pushed to `main`.

**Trying `main` on the real devices:** `tests\device\install-all.ps1` from the main folder (it holds the signing
key) builds and installs on every device adb reaches. Only when the owner asks for it: it stops the app on each
device. The build keeps the last release's number, so each device is still offered the next release.

## The motion

When the owner asks for a release:

1. **Check nothing collides.** `git fetch --tags`, `gh release list --limit 5`, `git log --oneline -5 origin/main`.
   Another session may have released while you worked. Two releases have shipped with the same `versionCode`
   before; it is never reused. Build from `origin/main` as it is now: it holds every session's finished work.
2. **Bump both places together:** `versionCode` and `versionName` in `app/AndroidManifest.xml`, and
   `BuildInfo.VERSION`. `tests\version.ps1 -Release` confirms they match and that the code is above every tag.
3. **Turn `## Next` into the entry:** rename the heading to this version and date, and edit what sessions left
   there into one story (see below). `release.ps1` publishes that entry as the notes and refuses while a
   `## Next` section is left.
4. **Verify on a device** (`arcade-verify`): one pass for everything since the last release, led by
   `design/untested.md`. Start it with `tests/device/startcheck.sh emu <rom id>` (the game-start pass, seven
   minutes, must end `START CHECK OK`). Report what you saw.
5. **Commit.** Subject style: `0.26.9: players are labelled with the seat they really have in the game` —
   version, then the effect in plain words. The commit check (git's own hook, `tests\hooks`) runs the version,
   compile, old-Android and unit checks on exactly what is staged.
6. **Push `main`**, then **`.\release.ps1`** (`-DryRun` first shows what it would do): builds, writes the SHA-256,
   creates pre-release `v<version>` with both files, tagged on the commit it built. It refuses when the folder has
   uncommitted changes (they would be built into an APK its tag doesn't contain: another session's unfinished
   files, say), when this commit isn't GitHub's `main` yet, when the release already exists, when a check fails,
   when GitHub's own `check` job has not passed on exactly this commit (it waits up to 25 minutes while the job
   runs, so push first and let it), or when 7 early versions already sit above the full release (promote one).
   The rules it applies to GitHub's answers are in `tests\_release.ps1`, tested by `tests\release.ps1`.
7. `git fetch --tags`: the tag was made on GitHub.
8. **Write it down:** a new section at the top of `design/history.md` (what changed, how it was verified,
   what was not), and every "not tested" item into `design/untested.md`.

## The changelog entry

Short and for the person holding the remote. A heading per release (`## 0.26.9 · 2026-12-04`), then a bold
lead-in per item with a sentence behind it: what's new, what's fixed, in their words. No class names, no
measurements, no mechanism tours; those belong in `design/history.md` and commit messages. Releases cut
within hours of each other share one story: the newer entry absorbs the earlier bullets.

## Traps already paid for

- **The guide and the landing page say what the app does.** `tools/guide/guide.md` (feature tour, install:
  the guide's source; `python tools/guide/build.py` turns it into `docs/guide/`, and `README.md` is only a
  short front page that links there) and `docs/index.html` (the GitHub Pages site) describe what a release ships. A feature added, renamed or
  dropped gets its line there in the same release. When a pictured screen or controller changes, make the
  pictures again with `python design/landing/build.py` (needs Chrome; people and games in them are made up).
  When a controller face changed, `python tests/pads/make_gallery.py` rebuilds the public controller gallery
  (`docs/controllers/`); `git status docs/controllers` after it shows whether it was behind.
- **Other work in this folder.** If the checkout holds someone's unfinished changes, build the release from
  a clean worktree on a branch cut from the last tag plus your commits, then merge to `main`. Stage files by
  name, never `git add -A`, when other work is present.
- **Quotes in notes.** Windows PowerShell 5.1 strips double quotes from arguments to programs. Notes go to
  `gh` through `--notes-file`; `release.ps1` already does.
- **BOM.** `Set-Content -Encoding utf8` writes a BOM and `javac` fails on it. Write files with
  `[IO.File]::WriteAllText` or the Write tool.
- **The signing key** (`arcadetv-test.keystore`, password in `.keystore-pass`) is never changed or regenerated.
  Both files are git-ignored and stay that way.
- **A dev build blocks the updater.** A device carrying a build numbered above the release won't be offered
  it. Say so when you leave one installed.
- **The phone page has a second copy on the server.** RomM serves `app/assets/phone.html` and the `pad_*`
  files to phones that scan the code away from the TV's page (mic and camera need https). A release that
  changes any of them uploads them again (the command is in `.claude/OPERATOR.local.md`; it is a server
  change, so it needs the owner's yes). The link carries `?v=<version>`, so phones fetch the new page.
  `release.ps1` compares the server's copy with the commit (`tests/device/servercopy.mjs`, address in the
  git-ignored `.phone-page-url`) and refuses a stale one: upload first, then release.
- **The emulator run gates a release.** `release.ps1` waits for the `ui-tv` and `ui-phone` jobs
  (`.github/workflows/ui.yml`) on the commit, about 40 minutes when they start from nothing, and starts the run
  when the commit has none. Push the release commit, then start `release.ps1 -DryRun` at once: the wait is the
  same wait. A job that failed because the emulator never came up (it is tried twice) is run again with
  `gh run rerun <run id> --failed`; a failed test is a fault to fix.
- **Renames keep internal names.** See rule 15 in `docs/architecture.md`.
- Native sound library: `build.ps1` step 4b needs the NDK; a missing NDK silently falls back to the slower
  sound path on device.

## A copy for an app store

`.\build.ps1 -Store` (or `./build.sh --store`) builds `YosemiteArcade-store.apk`: the same code, with the
permission to install a download left out of the manifest. `Updates.own` reads that, so this copy never checks
GitHub and never installs anything; Updates & about says the store updates it. Stores refuse an app that
updates itself, and Amazon re-signs the file, so the updater could not work there anyway.

`.\build.ps1 -Bundle` (or `./build.sh --bundle`) builds `YosemiteArcade.aab`: that store copy as an app
bundle, the only form Google Play takes. Amazon takes the APK. Both sign it only with the existing key and
stop if the keystore is missing.

- **Run `tests\device\bundle-check.ps1` on an emulator before any upload.** A bundle is packed by other
  rules than the APK, so a bundle can be broken while the APK from the same code is fine: bundletool
  squeezed the menu sounds, SoundPool could not open them, and the app stopped at its first screen. The
  build now tells bundletool to leave `res/raw` alone; anything new that the app opens straight from its
  package (a sound, a video) needs the same.
- Listing texts: `store/amazon/listing.md`, `store/play/listing.md`, each with a table of which picture
  goes into which field. Pictures: `store/graphics/` (icons, banner, backgrounds; made by
  `design/logo/build_logo.py`, then copied) and `store/screenshots/`.
  The reviewer's server address, user and password go into the store's console only, never into the repo.
- Pictures for a listing show a made-up library: `tests/device/demolib.py` (see `tests/device/README.md`).
  Stores refuse banners and screenshots with transparency: save them as plain RGB.
- What still stands in the way of a first upload is in `design/backlog.md`, "Store build".
- A store upload fixes the signing key for good. That decision is the owner's, before the first upload.
- The store copies build in `build-store\`, so they never disturb a normal build going on in `build\`.

## After publishing

- `gh release view v<version>` shows both files, and "Pre-release" until it is promoted.
- On a device with the previous version and Early versions on: Settings → Updates & about → Check for updates
  offers it ("Early version ready") and shows the notes. With Early versions off it must NOT be offered.
- **Promote** (`.\release.ps1 -Promote`) only when the owner says so, after step 2 of `RELEASING.md`: tested by
  hand on one TV and one phone, updated from inside the app. Then a copy with Early versions off is offered it.
- Error sweep on the devices you can reach: `tests\device\after-release.ps1` (errors and crashes from the
  event log, memory and frame numbers).

## What counts as done

The release page exists with both files, `main` and the tag are pushed, the changelog and history have their
entries, and you have said which devices have the new build installed and which still carry a dev build.
