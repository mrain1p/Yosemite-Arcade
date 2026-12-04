# Yosemite Arcade

<img src="docs/img/yosemite-arcade.png" alt="Yosemite Arcade: a mountain with a flag on top and four players on the way up" width="640">

[![Buy me a coffee on Ko-fi](https://img.shields.io/badge/Ko--fi-Buy%20me%20a%20coffee-FF5E5B?logo=ko-fi&logoColor=white)](https://ko-fi.com/mrain1p)

An unofficial community TV player for [RomM](https://github.com/rommapp/romm), the self-hosted
game library. For Android TV and Google TV (Fire TV later). Not affiliated with the RomM project.

Yosemite Arcade puts your own RomM server on the big screen, made for a remote or a game controller.
Nothing is downloaded to the TV: you browse RomM and play through RomM's own stream player or its
in-browser emulator. It ships with no server, no games and no catalogue.

## What it does

- **Home screen:** your server front and centre (status, which systems stream and which play on the
  TV), covers from your library (recently played, favorites, recently added), who's signed in,
  controllers, connection, and the settings as a row of round buttons.
- **RomM on a TV:** a TV-sized layout, a clear focus ring, remote and controller navigation that
  goes through RomM's own behaviour, and fixes for the places a mouse was assumed.
- **Games:** streams and in-browser games, with a TV game menu (hold Back on the remote, hold
  Select on a controller): save/load state, mute, stream settings (volume, Gaming Mode, invite
  links as QR codes), save and quit.
- **Controllers:** up to four players with sticky slots, rumble, and a controller test screen.
- **One server, two addresses:** a home address (used whenever it answers) and an away address,
  each with its own http/https setting, and one sign-in shared by both.
- **Phone sign-in:** scan a QR code and type your RomM password on your phone, not the TV.
- **Updates:** the app checks this repository's releases and can download and install a new
  version itself, after checking it (see Safety).

## Install

1. Download `YosemiteArcade.apk` from [Releases](../../releases/latest).
2. Install it on the TV: with the **Downloader** app (enter the release link), or from a computer
   with `adb install YosemiteArcade.apk`.
3. Open Yosemite Arcade, find your RomM server on the network or enter its address, and sign in.

Later versions install from inside the app: **Updates & about › Check for updates**.

## Safety

- The app only opens your RomM server's own pages (plus a single sign-on provider while signing
  in). Links that lead elsewhere are blocked rather than leaving you stranded on a website.
- Web pages get no access to the TV's files or to other apps' data.
- No backups of app data leave the TV (`allowBackup` is off).
- An update is installed only if the download is Yosemite Arcade, newer than the installed version,
  **signed with the same key** as the installed app, and matches the SHA-256 checksum published
  with the release. Android's own installer then checks the signature again and asks you to
  confirm.

## Privacy

Yosemite Arcade collects nothing and sends nothing to its developer. See [PRIVACY.md](PRIVACY.md).

## Build

No Gradle: Java + the Android SDK command-line tools.

```powershell
.\build.ps1          # Windows
```
```sh
./build.sh           # Linux
```

Needs JDK 17, Android SDK build-tools 35+ and `platforms;android-34`. On the first run the build
downloads its few libraries (androidx webkit/core, zxing) from Google's and Maven Central's
repositories into `libs/`. Signing uses a keystore you provide (`arcadetv-test.keystore` +
`.keystore-pass`, both git-ignored).

Releasing: `.\release.ps1` builds, writes `YosemiteArcade.apk.sha256`, and publishes a GitHub release
for the version in `app/AndroidManifest.xml` (needs the GitHub CLI, `gh`).

## License

MIT. See [LICENSE](LICENSE). RomM is a separate project with its own license; Yosemite Arcade contains none of its code.

## Support

Yosemite Arcade is free. If it's useful to you, you can
[buy me a coffee on Ko-fi](https://ko-fi.com/mrain1p) ☕
