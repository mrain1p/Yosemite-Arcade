# Yosemite Arcade

<img src="docs/img/yosemite-arcade.png" alt="Yosemite Arcade: a mountain with a flag on top and four players on the way up" width="640">

[![Latest release](https://img.shields.io/github/v/release/mrain1p/Yosemite-Arcade?label=release)](../../releases/latest)
[![Buy me a coffee on Ko-fi](https://img.shields.io/badge/Ko--fi-Buy%20me%20a%20coffee-FF5E5B?logo=ko-fi&logoColor=white)](https://ko-fi.com/mrain1p)

**Your game collection on the TV, your friends in the room, and a controller in every pocket.**

Yosemite Arcade connects to your own self-hosted [RomM](https://github.com/rommapp/romm) server and puts
your personal game collection on the TV, made for a remote or a game controller. Phones join in as
controllers or as a whole handheld, and friends on other TVs play in your game, talk and see each other.
Someone who runs their own RomM server can be your friend too: you see when each other is online, message
and invite each other to games, and nobody gets an account on the other's server ([how](docs/friends.md)).
For **Android TV, Google TV, Fire TV**, and **Android phones and tablets**.

<p align="center">
  <b><a href="https://mrain1p.github.io/Yosemite-Arcade/">See what it does</a></b> ·
  <b><a href="https://mrain1p.github.io/Yosemite-Arcade/guide/">The guide</a></b> ·
  <b><a href="https://mrain1p.github.io/Yosemite-Arcade/guide/install.html">Install</a></b> ·
  <b><a href="https://mrain1p.github.io/Yosemite-Arcade/guide/troubleshooting.html">When something doesn't work</a></b>
</p>

<a href="https://mrain1p.github.io/Yosemite-Arcade/#video"><img src="docs/video/together.gif" alt="Friends join your game from their own TV or phone: coloured lines run from each friend to your TV, three couches, across town and 400 miles away, joined in one game" width="100%"></a>

<sub>Eight seconds from <a href="https://mrain1p.github.io/Yosemite-Arcade/#video">the one-minute video</a>.</sub>

<img src="docs/img/home.png" alt="Home: continue playing, jump back in, your consoles" width="100%">

<sub>Every game, cover, studio, console name and person in these pictures is made up for the pictures.</sub>

**It is not an emulator and contains none.** It ships with no games, no system files, no catalogue and no
store, and it keeps no games on the device: it starts empty and shows only what is on the server whose
address you enter. An unofficial community app, not affiliated with the RomM project or with any console maker.

## How quick it is

Button press to picture, the full round trip, in milliseconds. Lower is better; measured 2026-12-23:

| App | TV Streamer<br><sub>5 GHz Wi-Fi</sub> | Fire TV Stick<br><sub>2.4 GHz Wi-Fi</sub> | Phone<br><sub>home Wi-Fi</sub> | Phone<br><sub>away, mobile data</sub> |
|---|:---:|:---:|:---:|:---:|
| **Yosemite Arcade** | **about 80** | **about 100** | **about 75** | **about 115** |
| Moonlight | level | 16 slower | 7 slower | – |
| Artemis | – | – | 6 slower | – |
| Steam Link | 26 slower | – | 6 slower | 14 slower |
| RomM web player | – | – | 5 slower | 14 slower |

<sub>– not timed. Gaps under about 10 ms are too small to feel. How it was measured and what the numbers leave out:
[Latency](https://mrain1p.github.io/Yosemite-Arcade/guide/latency.html).</sub>

## What you need

- **A RomM server you run yourself** (5.4.1 or newer; 5.5 for everything), with your own games in it.
- **A RomM account for each person.**
- **An Android TV, Google TV or Fire TV** (Android 7 or newer), or an Android phone or tablet.
- **Stream seats on the server** for most of the app: streamed games, joining a friend's game, voice and cameras.

The whole list, and what works without stream seats: [What your server needs](https://mrain1p.github.io/Yosemite-Arcade/guide/server.html).

## Install

The download link, always the newest version:
`https://github.com/mrain1p/Yosemite-Arcade/releases/latest/download/YosemiteArcade.apk`

Step by step for [Google TV, Fire TV and phones](https://mrain1p.github.io/Yosemite-Arcade/guide/install.html).
After the first install the app updates itself.

## The guide

| | |
|---|---|
| [Phones](https://mrain1p.github.io/Yosemite-Arcade/guide/phones.html) | A phone as a controller, as a handheld, and as the second screen of a DS |
| [Parties and playing together](https://mrain1p.github.io/Yosemite-Arcade/guide/together.html) | Invite people, fill four seats, talk and see each other |
| [Playing](https://mrain1p.github.io/Yosemite-Arcade/guide/playing.html) | Starting a game, the game menu, saves |
| [Four players on one TV](https://mrain1p.github.io/Yosemite-Arcade/guide/players.html) | Controllers, phones and who sits where |
| [Your library](https://mrain1p.github.io/Yosemite-Arcade/guide/library.html) | Home, consoles, collections and search |
| [Profiles and sign-in](https://mrain1p.github.io/Yosemite-Arcade/guide/profiles.html) | One RomM account per person |
| [Latency](https://mrain1p.github.io/Yosemite-Arcade/guide/latency.html) | Measured delay per device |
| [Good to know](https://mrain1p.github.io/Yosemite-Arcade/guide/good-to-know.html) | Small things, and the limits of the beta |
| [Safety, privacy and rights](https://mrain1p.github.io/Yosemite-Arcade/guide/safety.html) | What the app can reach and keeps |
| [Every controller](https://mrain1p.github.io/Yosemite-Arcade/controllers/) | The on-screen controller of each console |

## The project

[Report a problem or suggest something](../../issues/new/choose) · [What's new](CHANGELOG.md) ·
[Privacy](PRIVACY.md) · [Security](SECURITY.md) · [Contributing](CONTRIBUTING.md) ·
[Building it yourself](https://mrain1p.github.io/Yosemite-Arcade/guide/project.html#build) ·
[License](LICENSE) (GPL 3.0) · [Buy me a coffee](https://ko-fi.com/mrain1p)
