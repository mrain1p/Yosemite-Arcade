# Yosemite Arcade

<img src="docs/img/yosemite-arcade.png" alt="Yosemite Arcade: a mountain with a flag on top and four players on the way up" width="640">

[![Latest release](https://img.shields.io/github/v/release/mrain1p/Yosemite-Arcade?label=release)](../../releases/latest)
[![Buy me a coffee on Ko-fi](https://img.shields.io/badge/Ko--fi-Buy%20me%20a%20coffee-FF5E5B?logo=ko-fi&logoColor=white)](https://ko-fi.com/mrain1p)

Yosemite Arcade connects to your own self-hosted [RomM](https://github.com/rommapp/romm) server at home
and puts your personal game collection on the TV, made for a remote or a game controller. For Android TV,
Google TV and Fire TV.

Yosemite Arcade is a client for a RomM server you run yourself, the way a Plex or Jellyfin app is a client
for a media server: the library and the games are on your server, and this is the screen in front of it.
It is a library browser and a stream player. **It is not an emulator and contains none.** It ships with no
games, no system files, no catalogue and no store, and it cannot download anything: it starts empty and
shows only what is on the server whose address you enter.

An unofficial community app, not affiliated with the RomM project or with any console maker.

<img src="docs/img/home.png" alt="Home: continue playing, jump back in, your consoles" width="100%">
<p>
  <img src="docs/img/game.png" alt="A game page: play, who can join, screenshots" width="49%">
  <img src="docs/img/console.png" alt="A console's page: resume, all games, continue playing" width="49%">
</p>
<p>
  <img src="docs/img/players.png" alt="Players and controllers: four seats on the mountain, and a code to scan with a phone" width="49%">
  <img src="docs/img/welcome.png" alt="The welcome screen asks where your RomM server is" width="49%">
</p>

The games, covers, studios and console names in these pictures are made up for the pictures.

## What it does

- **Your library, TV-sized.** Home, Consoles, Collections and Search, with box art in each console's own
  shape. A game page with save states, in-game saves, manuals and screenshots.
- **Two ways to play.** Streamed games run on your server, and only the picture and sound come to the TV.
  In-browser games open in RomM's own web player, shown on the TV. The app picks the way your server
  offers for each console.
- **A game menu made for the couch.** Save and load states, save and quit, picture and sound options,
  who is playing. Hold Back on the remote or Select on a controller.
- **Up to four players on one TV.** Controllers keep their seat. A phone becomes a controller by scanning
  a code: no app to install, and the touch pad is drawn for the console you are playing.
- **Play together.** See who on your server is playing, join their game from your own TV, send messages
  and invites, start a party, talk and see each other.
- **Profiles.** Several RomM accounts on one TV, with a "Who's playing?" screen.
- **Sign in without typing on the TV.** Scan a code and type your password on your phone, or approve the
  TV from a device that is already signed in.
- **Updates itself.** The app checks this repository's releases and installs a new version after checking
  it (see [Safety](#safety)).

What changed in each version: [CHANGELOG.md](CHANGELOG.md).

## What you need

The short version: a RomM server with your own games gets you the library and RomM's web player. An https
address and a stream seat on the server get you streamed games and joining each other's games. A phone with
the app gets you a microphone and a camera.

### The server, step by step

Each step adds to the one before.

| Your server has | What works in Yosemite Arcade |
|---|---|
| **1. RomM, reachable at home** (a plain `http://` address is fine) and an account | The whole library: Home, Consoles, Collections, Search, favourites, game pages.<br>In-browser games, for the systems RomM's web player covers.<br>Up to four players with controllers and phones.<br>Profiles. Messages, invites and parties between the TVs on your server. |
| **2. An https address** (a domain with a certificate, usually through a reverse proxy) | Everything above from outside your home.<br>The address streamed games need (step 3).<br>A few bigger systems in the browser (see the note below). |
| **3. One stream seat** (RomM's game streaming, with one streaming container) | Streamed games: the server runs the game, the TV shows it.<br>Joining: a friend on their own TV plays in your game.<br>Voice and cameras during a game.<br>**One game at a time on the whole server.** The next person sees "The console is in use". |
| **4. More stream seats** | One game per seat at the same time: two TVs can play two different games. Each seat is set up the same way. |

- **RomM version.** Built and tested against RomM 5.4.1 to 5.5. Messages to someone whose app is closed,
  "Because you played" and the library filters need 5.5. Signing in with a code needs 5.4 or newer.
- **Streaming is RomM's feature, not this app's.** Which consoles stream and what runs them is set up on
  the server, in RomM's `config.yml` and on the stream seats. Follow
  [RomM's documentation](https://docs.romm.app) for that; Yosemite Arcade reads from RomM which consoles
  stream and shows those games with a Play button.
- **A few bigger systems in the browser** (PSP, DOS and 3DS at the time of writing) need three things
  together: an https address, a recent Android System WebView on the TV (version 156 or newer), and a
  `Document-Isolation-Policy` header that your proxy adds to RomM's player pages. Without them the app
  streams these if your server does, or says they can't run here.
- **Account.** An ordinary RomM user is enough for everything on this page. One thing needs an
  administrator account: a message to someone whose app is closed.

### The TV

- Android TV, Google TV or Fire TV with **Android 7 or newer** (Fire OS 6 and up).
- On the same network as the server, or anywhere once the server has an https address.
- For streams: **5 GHz Wi-Fi or a network cable.** 2.4 GHz Wi-Fi stalls now and then.
- A TV box that runs 32-bit apps only (the Google TV Streamer is one) has less room for the bigger
  systems in its browser. Stream those instead.
  **Settings › Updates & about › This TV** tells you what your device can do.

### Controllers and players

| You have | What you can do |
|---|---|
| Only the TV's remote | Browse everything, start a game and watch. In a party, a host with only the remote watches and the first friend is Player 1. |
| One game controller | Play. Bluetooth controllers and anything else the TV sees as a game controller. |
| Two to four controllers | Two to four players on this TV. Each controller keeps its seat and its own options (button labels, rumble, sticks). |
| A phone on the same Wi-Fi as the TV | A touch controller: scan the code on **Players & controllers**. Nothing to install, any phone with a browser. On systems with a keyboard or a touch screen the phone gives you those too. |
| Controllers and phones mixed | Up to four players in total. |

Pairing a Bluetooth controller happens inside the app on Android 12 and newer. On older TVs and on Fire TV
the app opens the TV's own Bluetooth settings.

### Playing together and talking

| To | You need |
|---|---|
| See who is playing on your server | Nothing extra. |
| Send messages and invites, be in a party | Both people have Yosemite Arcade open. At least one device in the group signed in with a password (the phone sign-in or typing on the TV), not only with a code. |
| Reach someone whose app is closed | RomM 5.5 and an administrator account on the sending side. |
| Join someone's game | A stream seat (step 3 above). Each person has **their own RomM account**: RomM never lets an account join its own game. The game is set to **Others can join: Open**. |
| Hear your friends and see their cameras | Nothing extra. Every TV in the party plays them. |
| Talk | A microphone. TVs rarely have one, so: **an Android phone with Yosemite Arcade installed**, or a USB microphone or webcam plugged into the TV box. |
| Be seen | A camera: the same phone with the app, or a USB webcam on the TV box. |
| Play with friends who are not at your home | An https address for your server. They install Yosemite Arcade on their own TV or Android phone and sign in with their own account. |

- A phone that only scanned the code (the browser page) is a controller. For its microphone and camera,
  install the app on it.
- Android asks for the microphone and camera the first time you switch them on. Both are off until you do.
- Before and between games, the party's devices call each other directly. On the same network that just
  works. Across the internet it uses the connection helpers set in RomM (`EJS_NETPLAY_ICE_SERVERS`); a
  phone on mobile data may not get through. During a game, voice and cameras travel with the stream, so
  they work wherever the stream works.
- In-browser games are for the people in front of that TV. Friends elsewhere can't join them.

## Install

1. Download `YosemiteArcade.apk` from [Releases](../../releases/latest).
2. Put it on the device:
   - **Google TV / Android TV:** with the **Downloader** app (enter the release link), or from a computer
     with `adb install YosemiteArcade.apk`.
   - **Fire TV:** the same, after switching on **Settings › My Fire TV › Developer options › Install
     unknown apps** for Downloader.
   - **Android phone:** open the release link in the phone's browser and install the file. The app is laid
     out for a TV, so on a phone it is there for the party: your voice, your camera, messages.
3. Open Yosemite Arcade, let it find your RomM server on the network or enter its address, and sign in.

Later versions install from inside the app: **Settings › Updates & about › Check for updates**.

## Good to know

- **A stream has no pause.** The game runs on the server; Save and quit keeps your place.
- **Sound late or choppy?** Set the TV box's sound to Stereo or PCM instead of surround / Dolby, and
  switch on the TV's Game mode. Settings › Streaming & picture has a 720p stream for slow connections.
- **Fire TV app list.** After an update, "Your Apps & Channels" can show an old or empty picture for the
  app until the Fire TV restarts. The app itself is fine.
- **A few consoles have no save states.** A closed game there can't be opened to others afterwards.

More, with what to try: [docs/troubleshooting.md](docs/troubleshooting.md).

## Content and rights

Yosemite Arcade supplies no games and no way to obtain any. It has no catalogue, no store, no search
beyond your own server and no download: nothing is saved on the TV. On first launch it is empty.

It is meant for a library that is yours: games you own and have backed up yourself, homebrew, and games
that are free to share. What is in a RomM library, and the right to have it there, is
the responsibility of whoever runs that server.

It is not an emulator and does not include one. A streamed game runs on your server, with the software
you installed there; the app shows the picture and sends your controller. An in-browser game opens in
RomM's own web player, which your server provides. The app brings neither.

This project does not condone or assist copyright infringement, and the app is not built in a way that
would help: there is nothing to search, nothing to download and nothing to share.

Console and game names are trademarks of their owners and appear only where needed to say what works.
Yosemite Arcade is not affiliated with or endorsed by RomM or by any console or game maker.

## Safety

- The app only opens your RomM server's own pages (plus a single sign-on provider while signing in).
  Links that lead elsewhere are blocked.
- Web pages get no access to the TV's files or to other apps' data.
- No backups of app data leave the TV (`allowBackup` is off).
- An update is installed only if the download is Yosemite Arcade, newer than the installed version,
  **signed with the same key** as the installed app, and matches the SHA-256 checksum published with the
  release. Android's own installer then checks the signature again and asks you to confirm.

## Privacy

Yosemite Arcade collects nothing and sends nothing to its developer. See [PRIVACY.md](PRIVACY.md).

## Problems and ideas

[Open an issue](../../issues/new/choose). The form asks for the app version, the device and the RomM
version, because every setup is different. Problems with the library itself, scanning, metadata or the
stream server belong to [RomM](https://github.com/rommapp/romm/issues).

## Build

No Gradle: Java and the Android SDK command-line tools.

```powershell
.\build.ps1          # Windows
```
```sh
./build.sh           # Linux
```

Needs JDK 17, Android SDK build-tools 35+ and `platforms;android-34`. On the first run the build downloads
its few libraries (androidx webkit/core, zxing) from Google's and Maven Central's repositories into
`libs/`. Signing uses a keystore you provide (`arcadetv-test.keystore` + `.keystore-pass`, both
git-ignored).

An app store's copy: `.\build.ps1 -Store` (or `./build.sh --store`) builds `YosemiteArcade-store.apk`, the
same code without the permission to install a download, so it never looks for or installs its own
updates; the store does that. `.\build.ps1 -Bundle` builds the same copy as `YosemiteArcade.aab`, the app
bundle Google Play takes (Windows only for now). Listing texts and pictures for the stores are in
[store/](store/).

Releasing: `.\release.ps1` builds, writes `YosemiteArcade.apk.sha256`, and publishes a GitHub release for
the version in `app/AndroidManifest.xml` (needs the GitHub CLI, `gh`).

How the code is put together: [docs/architecture.md](docs/architecture.md). What the app learned about
RomM's API and its stream server: [docs/romm-api.md](docs/romm-api.md),
[docs/stream-protocol.md](docs/stream-protocol.md).

## License

MIT. See [LICENSE](LICENSE). RomM is a separate project with its own license; Yosemite Arcade contains
none of its code.

## Support

Yosemite Arcade is free. If it's useful to you, you can
[buy me a coffee on Ko-fi](https://ko-fi.com/mrain1p) ☕
