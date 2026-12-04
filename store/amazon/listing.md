# Amazon Appstore (Fire TV) listing: copy-paste fields

The file to upload is `YosemiteArcade-store.apk` (`.\build.ps1 -Store`): the copy that never updates itself.

| Field in the Amazon console | File |
|---|---|
| Small icon, 114 x 114 | `store/graphics/amazon-icon-114.png` |
| Large icon, 512 x 512 | `store/graphics/amazon-icon-512.png` |
| Fire TV app icon, 1280 x 720 | `store/graphics/tv-banner-1280x720.png` |
| Fire TV background, 1920 x 1080 (no words: the store writes over it) | `store/graphics/firetv-background-1920x1080.png` |
| Screenshots, 1920 x 1080 | `store/screenshots/01` to `05` (every game, cover and console name in them is made up) |

## App title

    Yosemite Arcade: RomM client

## Short description (max 1200 chars, shown on device)

Yosemite Arcade connects to your own self-hosted RomM server at home and puts your personal game
collection on the Fire TV, made for the remote or a game controller. RomM is the open-source game-library
server people run on their own hardware. Browse your library by console and collection, open a game page,
and play: your server runs the game and streams the picture to the TV. Up to four players with
controllers, or with phones as controllers by scanning a code. See who on your server is playing, join
them, send messages and talk. No games, no catalogue and no store are included: the app starts empty and
shows only what is on your own server. No ads, no analytics, no account with us. This is a third-party
community app with no affiliation with RomM.

## Long description

Yosemite Arcade is a television client for RomM, the open-source game-library server that people run on
their own hardware at home. It connects to your own self-hosted RomM server and puts your personal game
collection on the Fire TV, made for the remote or a game controller.

It is a client, in the same sense as a Plex or Jellyfin app: the server and the library belong to whoever
runs them, and this is the screen in front of it.

WHAT IS AND IS NOT INCLUDED

No games ship with this app. There is no catalogue, no store, no search beyond your own server, and no
download: nothing is saved on the Fire TV. The app is empty on first launch and asks for the address of
your RomM server and your account on it.

Yosemite Arcade is not an emulator and contains none. A streamed game runs on your own server, with the
software you installed there; the app shows the picture and sends your controller. Where your server
offers RomM's own web player, the app shows that page from your server.

YOUR LIBRARY

Home, Consoles, Collections and Search, laid out for a television. Continue where you left off, see what
was added, mark favourites. A page for every game with your save states, screenshots and details. Several
people can each have their own profile on one TV.

PLAY

Pick a game and press Play: your server runs it and streams it to the TV with low delay. A game menu made
for the couch: save and quit, load a save, picture and sound options.

PLAYERS

Up to four players on one TV. Controllers keep their seat. A phone becomes a controller by scanning a
code on the TV: nothing to install on the phone.

PLAY TOGETHER

See who on your server is playing. Join a friend's game from your own TV, send messages and invites,
start a party, and talk. The microphone and camera are used only when you switch them on in a party.

WHAT YOU NEED

A RomM server that you host yourself, and an account on it. Streamed games also need an https address
for the server and RomM's game streaming set up on it. Details:
https://github.com/mrain1p/Yosemite-Arcade#what-you-need

PRIVACY

No ads, no analytics, no telemetry, no account with the developer. Nothing is sent anywhere except to the
server you add. Privacy policy: https://github.com/mrain1p/Yosemite-Arcade/blob/main/PRIVACY.md

CONTENT AND RIGHTS

Yosemite Arcade supplies no games and no way to obtain any. It is meant for a library that is yours:
games you own and have backed up yourself, homebrew, and games that are free to share. What is in a RomM
library, and the right to have it there, is the responsibility of whoever runs that server.

This project does not condone or assist copyright infringement, and the app is not built in a way that
would help: there is nothing to search, nothing to download and nothing to share.

Yosemite Arcade is an unofficial, open-source community client for RomM. It is not affiliated with or
endorsed by the RomM project or by any console or game maker. Source code:
https://github.com/mrain1p/Yosemite-Arcade

## Product feature bullets

- Connects to your own self-hosted RomM server to play your personal game collection
- Ships empty: no games, no catalogue, no store, no downloads
- Your library on the TV: consoles, collections, search, a page for every game
- Your server runs the game and streams it to the Fire TV with low delay
- Up to four players; phones become controllers by scanning a code

## Keywords

    romm, self-hosted, game library, home server, game streaming, client, controller, retro

## Category

    Games > Utilities (or Utilities, if a game category asks for content ratings of included games: none are included)

## Content rating answers

No included content. No violence, no gambling, no purchases, no ads. User-to-user messages, voice and
camera exist between people on the same private server (answer "yes" to user interaction; there is no
public chat and no strangers: everyone has an account on the owner's own server).

## Testing instructions for the reviewer

Fill the three values in the Appstore console only. They are not written in this repository.

    Yosemite Arcade is a client for a self-hosted server. It ships with no content and shows nothing until
    it is connected to one, so we run a small demo server for review. Its library holds only homebrew
    games that their authors allow anyone to share.

    Server address:  <demo server address>
    User name:       <reviewer user>
    Password:        <reviewer password>

    1. Open Yosemite Arcade. On "Where is your RomM server?" choose "Type an address", enter the server
       address above and choose Check, then Next.
    2. On the sign-in screen choose "Type it on the TV" and enter the user name and password.
    3. The library opens. Move with the remote; OK opens a game's page; Play starts it.
    4. Hold Back for the game menu; "Quit without saving" leaves the game.

    Everything works with the Fire TV remote. A game controller is optional.
