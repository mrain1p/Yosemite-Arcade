# Releasing Yosemite Arcade

A release goes out in two steps. First as an **early version**: a GitHub pre-release that only copies with
Settings › Updates & about › **Early versions** switched on are offered. Then, once it has proven itself, it is
**promoted** to the full release: the one every copy is offered and every new install gets.

A bad early version reaches the few who asked for it. A bad full release reaches everyone, and the app can only
update forwards, so the fix is another release. That is what the two steps are for.

## Step 1: publish the early version

Tick every line before running the script. It checks the ones it can and refuses when one fails.

- [ ] **The version is bumped in both places**: `versionCode` and `versionName` in `app/AndroidManifest.xml`, and
      `BuildInfo.VERSION`. *(checked: `tests\version.ps1 -Release`)*
- [ ] **The changelog has this version's entry**: the `## Next` section in `CHANGELOG.md` renamed to
      `## <version> (<date>)` and edited into words for the person holding the remote. *(checked: refused while
      `## Next` is left, or the section is missing)*
- [ ] **Everything is committed and pushed to `main`.** *(checked: refused on uncommitted changes, or when this
      commit isn't GitHub's `main`)*
- [ ] **CI is green on exactly this commit**: the `check` job on GitHub (compile, old Android, unit tests, the
      release rules, a whole build with the sound library). *(checked: the script asks GitHub, waits while the job
      runs, and refuses on anything but a pass)*
- [ ] **The emulator run is green on exactly this commit**: the `ui-tv` and `ui-phone` jobs on GitHub
      (`.github/workflows/ui.yml`: the app on a TV emulator and a phone emulator, every screen the UI tests walk).
      *(checked: the script waits while they run, about 40 minutes from the start, starts the run when the commit
      has none, and refuses on anything but a pass. An emulator that never came up, twice, is not the app's fault:
      `gh run rerun <run id> --failed`, then release again.)*
- [ ] **The phone page on the server is this commit's.** RomM serves its own copy of `phone.html`, `friend.html`
      and the sideways pads, uploaded by hand. When any of them changed since the last release, upload them first
      (the command is in `.claude/OPERATOR.local.md`), then release. *(checked: `tests/device/servercopy.mjs`
      against the address in `.phone-page-url`, a one-line git-ignored file beside `release.ps1`; refused when a
      file differs or the server doesn't answer. Without that file the script says the copy was not compared.)*
- [ ] **A game starts on an emulator**: `tests/device/startcheck.sh emu <rom id>` must end `START CHECK OK` (the
      emulator run above uses a pretend RomM; this one is the real server). *(not checked by the script)*
- [ ] **Fewer than 7 early versions sit above the full release.** Copies up to 0.27.89 read GitHub's 8 newest
      releases and skip early ones: one more than that and they would find no release at all. *(checked; promote
      one first)*

Then:

```powershell
.\release.ps1 -DryRun
```

```powershell
.\release.ps1
```

The dry run does every check and the build and says what it would publish. The real run publishes
`v<version>` as a pre-release with `YosemiteArcade.apk` and its SHA-256, tagged on the commit it built. It refuses
an APK that is not signed with the key every released copy carries, or that has no sound library.

## Step 2: prove it, then promote

- [ ] **Tested by hand on one TV and one phone**, each updated from inside the app (Early versions on, then
      Updates & about › Check for updates), so the update path itself is part of the test:
  - the update is offered, shows its notes, downloads and installs
  - the library opens and a game starts, plays with sound, and saves on Save and quit
  - whatever this release changed, on the device it changed for
- [ ] **No new errors**: `tests\device\after-release.ps1` on the devices that took it.
- [ ] **It has been out long enough** for what it changed: an hour for a wording fix, a day or two of real play
      for anything in streaming, saves, sign-in or parties.

Then:

```powershell
.\release.ps1 -Promote
```

That makes the newest early version the full release (`-Version 0.27.90` names another). It refuses a release that
is already full, one that lacks its files, and one older than the current full release.

## When something is wrong

- **An early version is bad:** fix it and publish the next early version. Don't promote the bad one. Nobody with
  Early versions off ever saw it.
- **A full release is bad:** the app never installs an older version over a newer one, so there is no rolling
  back. Publish the fix; if it can't wait for the early step, `.\release.ps1 -Full` publishes straight as the full
  release, with every other check still in place.
- **The script refuses:** it says why in one sentence. No refusal has a switch to skip it.

## What never changes

- The signing key. An APK signed with another key can't install over any copy already out there.
- The asset names `YosemiteArcade.apk` and `YosemiteArcade.apk.sha256`: installed copies look for them.
- The rule of 7 above (`$MaxEarly` in `tests\_release.ps1`): the copies it protects are out there for good.
