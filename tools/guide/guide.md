# Yosemite Arcade

<img src="docs/img/yosemite-arcade.png" alt="Yosemite Arcade: a mountain with a flag on top and four players on the way up" width="640">

[![Latest release](https://img.shields.io/github/v/release/mrain1p/Yosemite-Arcade?label=release)](../../releases/latest)
[![Buy me a coffee on Ko-fi](https://img.shields.io/badge/Ko--fi-Buy%20me%20a%20coffee-FF5E5B?logo=ko-fi&logoColor=white)](https://ko-fi.com/mrain1p)

**Your game collection on the TV, your friends in the room, and a controller in every pocket.**

Yosemite Arcade connects to your own self-hosted [RomM](https://github.com/rommapp/romm) server and puts
your personal game collection on the TV, made for a remote or a game controller. Phones join in as
controllers or as a whole handheld, and friends on other TVs play in your game, talk and see each other.
For **Android TV, Google TV, Fire TV**, and **Android phones and tablets**.

<p align="center">
  <b><a href="#features">Features</a></b> ·
  <b><a href="#what-you-need">What you need</a></b> ·
  <b><a href="#install">Install</a></b> ·
  <b><a href="#first-launch">First launch</a></b> ·
  <b><a href="#good-to-know">Good to know</a></b> ·
  <b><a href="#safety-and-privacy">Safety &amp; privacy</a></b> ·
  <b><a href="#content-and-rights">Content &amp; rights</a></b> ·
  <b><a href="#build">Build</a></b>
  <br>
  📱 <a href="#phones">Phones</a> ·
  🎉 <a href="#parties-and-playing-together">Parties</a> ·
  🎮 <a href="#playing">Playing</a> ·
  🕹️ <a href="#four-players-on-one-tv">Four players</a> ·
  🎛️ <a href="#consoles-with-an-on-screen-controller">Consoles</a> ·
  📚 <a href="#your-library">Library</a> ·
  👤 <a href="#profiles-and-sign-in">Profiles</a>
</p>

Yosemite Arcade is a client for a RomM server you run yourself, the way a Plex or Jellyfin app is a client
for a media server: the library and the games are on your server, and this is the screen in front of it.
It is a library browser and a stream player. **It is not an emulator and contains none.** It ships with no
games, no system files, no catalogue and no store, and it keeps no games on the device: it starts empty and
shows only what is on the server whose address you enter. An unofficial community app, not affiliated with
the RomM project or with any console maker.

> ### ⚠️ Before you install: what you need
>
> | | Needed for | |
> |---|---|---|
> | **A [RomM](https://github.com/rommapp/romm) server** you run yourself (5.4.1 or newer; 5.5 for everything), with your own games in it | Everything. Without it the app shows nothing. | **Required** |
> | **A RomM account for each person** | Signing in, and playing together: RomM never lets one account join its own game | **Required** |
> | **An Android TV, Google TV or Fire TV** (Android 7 or newer), **or an Android phone or tablet** | Running the app | **Required** |
> | **Stream seats on the server** (RomM's game streaming, set up on the server; see [below](#what-streaming-needs)) | Streamed games (on the TV and on a phone), joining a friend's game, voice and cameras during a game | **Needed for most of the app** |
> | **A reverse proxy** in front of RomM and its stream seats, and for use away from home **an https address** (a domain with a certificate) | Streaming (the proxy; plain http is fine at home), anything from outside your home (https) | Needed for streaming |
> | A game controller, or any phone with a browser | Playing (the TV remote only works the menus) | Recommended |
> | 5 GHz Wi-Fi or a network cable for the TV | Smooth streams | Recommended |
>
> **No stream seats?** You still get the whole library, and the games RomM's own browser player can run on the TV,
> with controllers and phones. Every other console shows **Can't play here yet**. [What works without one](#without-stream-seats).

<img src="docs/img/home.png" alt="Home: continue playing, jump back in, your consoles" width="100%">

<sub>Every game, cover, studio, console name and person in these pictures is made up for the pictures. The phone,
party and in-game pictures are drawn from the app's own screens and controllers.</sub>

## Features

### Phones

**A controller in every pocket, a handheld in every hand.**

<p>
  <img src="docs/img/phone-mode.png" alt="Phone mode held upright: Sam, Alex and Jo on camera above the game, the controller below, Mic and Camera switched on" width="23%">
  <img src="docs/img/phone-controller.png" alt="A phone as a GameCube-style controller in its browser: Player 2, Mic on, Camera on, Chat with two new messages" width="74%">
</p>

- **Any phone is a controller.** Scan the code on the TV and the phone becomes a touch controller drawn
  for the console you are playing: a Genesis pad for Genesis, an N64 pad for N64. More than fifty consoles
  have [their own](#consoles-with-an-on-screen-controller). Nothing to install, any phone with a browser.
  It holds its D-pad and works the TV's menus between games too.
- **Upright or sideways.** Every controller is drawn twice, once for a phone held upright and once for
  sideways. Turn the phone and it follows.
- **Rumble in your hand.** When the game rumbles for your player, your phone vibrates, and only yours.
- **More than buttons.** Home computers get the phone's keyboard and a mouse. DS, 3DS, Switch and PS Vita
  games get the touch screen: tap **Touch** in the bar and the controller becomes a touch surface that
  moves a pointer on the TV. The phone shows the game's cover and the party chat, and has **Mic and Camera
  buttons**, so someone playing on a phone can talk and be seen without installing anything
  ([needs the phone page on your server](#the-phone-page-on-your-server)).
- **Phone mode: play on the phone itself.** Install the app on an Android phone or tablet and it becomes
  a handheld: every screen of the TV app, laid out for a thumb when you hold it upright, with Back and the
  tabs always in reach. Start a streamed game and the
  console's controller sits under the picture when you hold the phone upright, or see-through over it
  sideways. The bar has Menu, Chat, Mic and Camera, and your friends' cameras fill the room above the
  picture. With **Touch** on, a finger on the picture touches a DS, 3DS, Switch or Vita game's screen.
  Foldables keep everything running when they open or close. A Bluetooth or clip-on controller works too.
- **Step away and come back.** Leave the app in the middle of a game on a phone, for a call say, and the
  game waits five minutes for you before it saves and quits.
- **The app is a controller too.** A phone with the app can scan a TV's code from Play together and be
  that game's controller, with no picture.
- **A DS or 3DS in two pieces: the top screen on the TV, the lower screen in your hand.** With the app as
  the controller of a DS or 3DS game, turn on **Touch** and your phone shows the console's lower screen.
  Your finger is the stylus, right where you touch, and the TV shows the top screen alone, as large as
  it fits. Hold the phone sideways and it looks like the console's lower half: the screen in the middle,
  the buttons at the edges, and **Spread** moves them out for a bigger screen. Touch off puts both
  screens back on the TV.

<p>
  <img src="docs/img/second-screen.png" alt="A DS game in two pieces: the TV shows the top screen alone; under it a phone held sideways looks like the console's lower half, the touch screen in the middle with a finger on its map, the D-pad and buttons at the edges" width="62%">
</p>

- **Notifications on a phone.** Messages, invites and "Can I join?" arrive as notifications with Reply,
  Join and Allow right on them.
- **An on-screen controller that fits your hands.** One settings strip, the same in the app and on the phone
  page: the console's own look or a plain pad, size, spread, height, how see-through it is over the game, how bright,
  and how strong the vibration is.
- **Phones count as players.** A phone takes a real seat (P1 to P4), and everyone in the party sees it.

### Parties and playing together

<img src="docs/img/party.png" alt="The party screen on the TV: Riley, Sam and Alex on camera in their seats, seat 4 free, the chat with reactions, and the host's pick up next with Start for everyone" width="100%">

- **See who is playing.** Play together shows everyone on your server, what they are playing, and whether
  their game is open to join.
- **Join a friend's game from your own TV.** Their game, your controller, a real player seat. The host
  decides: Open lets friends straight in; Closed means they ask first, and the host gets a card to let
  them in.
- **Watch or play.** Joining asks "Join as a player" or "Watch". Watching takes no player seat, and the
  game menu's Party tab switches between "Just watch" and "Take a seat" at any time.
- **Couch and far away in one game.** Each TV in a game can seat several of its own players: two on your
  couch and two at a friend's place play the same game, on the same four seats. A second controller or a
  phone at the friend's TV gets its seat from the host by itself.
- **Parties.** Invite friends and a party starts. The party screen shows the four seats, who has which,
  and the controllers and phones behind them. Parties stay open when you leave the app, and someone dropped by
  a connection gap comes back in by themselves.
- **Messages and quick reactions.** Private messages, invites and party chat, with a row of one-press
  reactions (👍 😂 🎉 😮 ❤️ GG). A message during a game arrives as a corner card, and the game menu opens
  on it with Reply ready. When others have joined your game, its chat goes to all of them.
- **After the game.** A card names who you played with, with **Stay together** to carry on as a party.
- **Voice and cameras.** Talk and see each other before, between and during games. Every TV in the party
  plays the others' voices and shows their cameras. Your microphone and camera: an Android phone with the
  app, a phone controller, or a USB mic or webcam on the TV box. You see your own picture among the
  others. During a game the cameras use empty room
  first; where there is none you choose: over the game, in a strip, how see-through, and whether quiet
  people fade.
- **Hidden when you want.** Keep playing without showing up in anyone's list.
- **A face people know.** Settings › Your profile › Profile picture has some 250 drawings (in color or plain) and 500
  emoji, each on a color you pick, or keep your letter. "Surprise me" picks for you. It is your picture for everyone
  on your server, in the app and on RomM's website.
- **Friends on other servers.** Someone with their own RomM server can be your friend too
  ([how](#friends-on-other-servers)).

#### How a party goes

1. **Invite.** From Play together or a person's card, invite someone on your server. Whoever invites is the
   **host**. They get a card, accept, and land in the party room with you.
2. **The party room.** Everyone sees the four seats, everyone's camera and the chat. Anyone can suggest a game
   from the library; the host picks one.
3. **Everyone in.** The host presses Start for everyone. The game starts on the host's stream seat, and every
   TV and phone in the party joins it with a real player seat (P1 to P4: controllers and phones together).
4. **Back to the room.** Save and quit takes the whole party back to the party room for the next game.

- **Who may join.** The host sets the game: **Open** (anyone on your server walks in), **Closed** (people ask,
  the host gets a card to let them in) or **Invite only**.
- **Four players a game.** Seats are P1 to P4, the same four on every TV in the party.
- **Friends with only a phone** install the app and play on the phone; friends with no app at all can still
  play on a phone controller beside a TV that is in the party.
- **One game per person per console.** RomM runs one game per person on each console: you can't run two
  GameCube games yourself at the same time. Different people can each stream GameCube at once, one seat each,
  as long as the server has a free seat for it.

<img src="docs/img/tv-game.png" alt="A game on the TV with the party in it: Sam, Alex and Jo on camera in the top-right corner, Sam talking, and Sam's message in a card at the bottom right" width="100%">

<sub>During a game: the party on camera in the corner, and a message as a card you answer from the game menu.</sub>

### Friends on other servers

Someone who runs their own RomM server can be your friend. You see when each other is online, message each other and
invite each other into streamed games. Nobody gets an account on the other's server or sees its library.

1. **Make a link.** Play together › People › **Add friend**. Share it from a phone, or show its code on the TV. It works
   once, for ten minutes.
2. **Your friend opens it** in their app: on a phone, paste it or tap it; on a TV, Add friend › **Got a link**. Keep both
   apps open until it says you are friends.
3. **Play.** Friends are marked **Other server** in the list and in "Invite who?" during a game. An invite gives them the
   picture and a player seat in your game.

- **You choose what friends see:** online and what you play, online only (the default), or offline. Remove takes you off
  each other's lists; Block also ignores their links from then on.
- **What it needs:** one sign-in with your password on the device you add friends from, and an https address for a friend
  outside your home. A friend link carries your server's address, so give it only to people you know.
- **Not yet:** parties and voice with friends on other servers. The friends list stays on the device you made it on.

Everything about it, for players and for someone who runs a server: [docs/friends.md](docs/friends.md).

### Playing

<img src="docs/img/game.png" alt="A game page: play, who can join, save states and screenshots" width="100%">

- **Whatever your server plays.** From the Atari 2600 to the Switch: any console your RomM server streams,
  or its web player runs, plays here. More than fifty have their own on-screen controller
  ([the list](#consoles-with-an-on-screen-controller)); home computers get a keyboard and DOS a mouse.
- **Its own stream player.** Streamed games run on your server and only picture and sound travel, through
  a low-latency player built for TV boxes. 1080p, or 720p for weak Wi-Fi; a connection test tells you
  which. In-browser games open in RomM's own web player, full screen on the TV. The app picks whichever
  way your server offers for each console.
- **The picture your way.** Lowest delay (the default) or Smooth, three steps of picture quality (Lighter, Standard,
  Sharper), its own choice for mobile data, and stats on screen if you want the numbers. Frame rate and
  volume are in the game menu. On a 4K TV you choose between quicker menus and the TV's own 4K.
- **The emulator's own menu.** For the settings only the emulator has, the game menu opens it, and the
  remote or a controller works it.
- **Too big for the TV's browser? Stream it.** A game the in-browser player can't run on this device
  offers the stream instead, when your server has one.
- **Rumble.** A game that rumbles makes your controller rumble: a Bluetooth or USB controller on the TV,
  a phone used as a controller, and a phone playing on its own screen. Each player feels only their own.
  One switch turns it off.
- **Holds through a Wi-Fi dropout.** The app waits for the network and comes back by itself, with your
  player number and the buttons you were holding.
- **No free seat? Wait for one.** When every seat for a console is busy, the app says what is playing
  there, and can wait and start your game by itself.
- **A game menu made for the couch.** Two tabs: **Game** (resume, save and load states, picture and sound,
  save and quit) and **Party** (the four seats, the chat, reactions, voice and camera, who may join).
  Hold Back on the remote or Select on a controller.
- **Saves you can trust.** Save states, in-game saves, and Resume that brings you back to your newest one.
  Resume goes straight in, or asks which save every time if you prefer. A save state starts with the
  memory card that belongs to it. A save that fails tells you so.
  Delete a single save state from the game's page; Tidy up clears the old copies RomM keeps.
- **Are you still playing?** A game nobody has touched for a while asks, then saves and closes by itself,
  so a console left running is free for others and your place is kept. You choose how long, or never.
- **Pick a version.** A game with several releases (regions, revisions) starts the one you prefer, or pick
  another from its menu.
- **RomM's own website too.** Everything RomM's site has that the app's screens don't, inside the app and
  working with the remote. Hold Back for the Yosemite Arcade menu there too. You set its page size, and
  an internet radio address plays quietly while you browse there.
- **Multi-disc games.** Start on any disc or disk, and change discs in a PlayStation game while you play
  without losing your memory card.

### Four players on one TV

<img src="docs/img/players.png" alt="Players and controllers: four seats on the mountain, and a code to scan with a phone" width="100%">

- **Seats that stay put.** Up to four controllers and phones, mixed. Each controller keeps its seat and its
  own options: Xbox or Nintendo button labels, and inverted sticks. **Test this controller** draws a
  controller that lights up as you press, with its player number and battery.
- **Friends can still join.** Seats your couch doesn't use are free for friends on their own TVs and phones.
- **Pair without leaving the app.** On Android 12 and newer, "Pair a controller" finds Bluetooth
  controllers itself, even in the middle of a game.
- **Players & controllers** shows the four seats lit in their player colors, with the phone code always
  on the page.

### Your library

<img src="docs/img/console.png" alt="A console's page: resume, all games, continue playing" width="100%">

- **Home** with Continue playing, Jump back in, "Because you played" and Recommended for you.
  **Consoles**, **Collections** and **Search**, with filters and sorting.
- **Box art in its own shape.** Wide N64 boxes, square Game Boy ones, tall GameCube ones, or equal tiles
  if you prefer.
- **A game page** with play time, save states and in-game saves (each with its own picture), manuals,
  screenshots, trailers and RetroAchievements badges (yours first). Favourite any game
  with one button from anywhere.
- **Your own collections**, made on the TV.
- **Make it yours.** Which rows Home shows and in what order, the artwork behind it, an accent color,
  titles, region flags, console badges and completion bars on covers, menu sounds, where the app starts,
  and an idle screen that slowly shows artwork from your library.
- **Fits your TV.** If your TV cuts off the edges of the picture, **Screen edges** fits the app inside them.
- **Screen readers** read the icon buttons by name.

### Profiles and sign-in

<img src="docs/img/welcome.png" alt="The welcome screen asks where your RomM server is" width="60%">

- **Profiles.** Several RomM accounts on one TV, with a "Who's playing?" screen.
- **Sign in without typing on the TV.** Scan a code and type your password on your phone, or approve the
  TV from a device that is already signed in.
- **Finds your server.** The app looks for RomM on your network, or you enter its address.
- **A guided first run.** Pick your server, sign in with your phone, then a quick **Check** of the server,
  its streamed games, this device, its Wi-Fi and, on a TV, the picture, sound and controllers, with a tip
  where something could be better.
- **Home and away.** A server has a home address and, for away from home, an https address. The app uses whichever reaches it,
  with one sign-in for both.
- **Several servers.** Yours and a friend's, side by side. Each keeps its own people, messages and settings.
- **Invites.** Got an invite to a friend's server? Open it in the app, check the address, and make your
  account right there ([how](#first-launch)).
- **Updates itself.** The app looks for a new version every few hours and each time you open
  Settings, Updates & about, tells you when one is out, and installs it only after checking it (see
  [Safety and privacy](#safety-and-privacy)). New versions come out early first: turn on **Early versions** there to get
  each one as soon as it is out, or leave it off for the proven ones.

What changed in each version: [CHANGELOG.md](CHANGELOG.md).

## Latency

Button press to picture, the full round trip: the press goes to the server, the game reacts, the new picture comes
back and shows on the screen. Milliseconds, lower is better, measured 2026-12-23:

| App | TV Streamer<br><sub>5 GHz Wi-Fi</sub> | Fire TV Stick<br><sub>2.4 GHz Wi-Fi</sub> | Phone<br><sub>home Wi-Fi</sub> | Phone<br><sub>away, mobile data</sub> |
|---|:---:|:---:|:---:|:---:|
| **Yosemite Arcade** | **about 80** | **about 100** | **about 75** | **about 115** |
| Moonlight | level | 16 slower | 7 slower | –¹ |
| Artemis | – | – | 6 slower | –¹ |
| Steam Link | 26 slower | –² | 6 slower | 14 slower |
| RomM web player | – | – | 5 slower | 14 slower |

<sub>Level: within 3 ms. Gaps under about 10 ms are too small to feel and close to run-to-run noise. TV Streamer: Google TV Streamer; phone: Galaxy Z Fold. ¹ Needs a VPN away from home; not timed. ² The Fire TV can't record Steam Link's picture.</sub>

**How it was measured**

- **Yosemite Arcade's numbers:** a controller press, timed by the app itself (20 presses a run, two runs or more) plus
  the device's own record of when each picture reaches its screen.
- **The other apps:** they have no timer of their own, so every app, ours included, was tested from outside the same
  way: the device pressed a button 80 times and recorded its own screen. That test reads 35 to 50 ms high for every
  app alike, so the table shows only how far each app's median is from ours in it.

**Conditions**

- **All apps:** same server, graphics card and emulator (RetroArch, Mupen64Plus-Next); Mario Kart 64 running with
  RetroArch's Quick Menu open over it; 1080p, 60 fps, H.264; nothing else streaming. Our runs, Moonlight's and Artemis's alternated; the rest
  followed the same night.
- **The press:** on home Wi-Fi the device sends every app's press to the server the same way. On 5G that can't reach
  the server, so each app makes its own: taps on our pad, arrow keys in Steam Link, a pretend gamepad inside the web
  page (that page is timed this way on Wi-Fi too).
- **Yosemite Arcade:** Lowest delay, stats line and Debug mode off; the https address.
- **Moonlight, Artemis:** Sunshine in a test container beside the seats; frame pacing "lowest latency"; Artemis with
  Ultra Low Latency on.
- **Steam Link:** Steam in the same container; client on Fast, 1080p, H.264 (with H.265, its default on the
  Streamer, 162); on 5G through Steam's own relay.
- **RomM web player:** RomM's own stream page in Chrome, same seat as ours.

**Caveats**

- The game is most of each number. The table is a quick-reacting screen (the emulator's menu, about 45 ms on the
  server alone). A slow-reacting game adds its own time: Mario Kart 64's pause menu reads about 130 on the Streamer,
  150 on the Fire TV, 110 on the phone at home and 145 on mobile data.
- The TV's own processing and a controller's radio delay come on top.
- Setup matters more than the app: 5 GHz Wi-Fi or a cable, the TV's Game mode, stereo sound.

The raw numbers of both tests, their spread and the method: [docs/latency.md](docs/latency.md).

### How Yosemite Arcade cuts delay

**Picture**
- Its own player: the hardware decoder in low-latency mode, drawn straight to the screen.
- Each frame is shown as soon as it's decoded (Lowest delay, the default). Smooth holds 1–2 frames for bunchy Wi-Fi.
- On a phone or tablet with a 120 Hz screen, the screen runs at 120: about 15 ms sooner on a Galaxy Z Fold.
- Asks the TV to switch to game mode by itself, and matches the screen's frame rate to the game.
- Tells the server how fast it really decodes, so a slow TV gets fewer frames instead of a queue.

**Controls**
- Controller presses skip Android's usual wait for the next screen refresh.
- Presses leave at once instead of being bundled with other network traffic.

**Sound**
- Android's fast sound output, straight to the sound hardware where the device allows it.
- The sound queue grows only after a dropout, then shrinks back.

**Device**
- Marked as a game, so a phone's own Game mode or Game Booster treats it as one.
- Holds Wi-Fi in low-latency mode while a game runs.
- The stream's network, picture and sound work run at the highest priority Android gives an app.

**On the server**
- Run-ahead on 8- and 16-bit consoles.
- GameCube draws each frame at once (Dolphin's Immediate XFB): about 10 ms less on Mario Kart: Double Dash.

### Tried and dropped

- **H.265:** no faster on the Streamer, twice as slow to decode on the Fire TV.
- **Turbo encoding, a lower-quality encode, fewer swapchain images, smaller sound buffers or packets:** no gain.
- **UDP instead of the websocket:** every server owner would have to open ports.
- **N64 run-ahead, frame delay, fewer swapchain images, another graphics driver:** no change. Run-ahead can't work
  there: RetroArch turns it off because the N64 core's save states aren't exact enough.
- **Switch (Eden) vsync Immediate instead of Mailbox, 3DS (Azahar) vsync off:** no change.

## What you need

The short version: a RomM server with your own games gets you the library, RomM's web player, and phones
as controllers. A stream seat behind a reverse proxy gets you streamed games, joining each other's games, and
playing on a phone. An https address adds all of that away from home. A phone with the app gets you a microphone
and a camera.

### The server, step by step

Each step adds to the one before.

| Your server has | What works in Yosemite Arcade |
|---|---|
| **1. RomM, reachable at home** (a plain `http://` address is fine) and an account | The whole library: Home, Consoles, Collections, Search, favourites, game pages.<br>In-browser games, for the systems RomM's web player covers.<br>Up to four players with controllers and phones.<br>Profiles. Messages, invites and parties between the TVs on your server. |
| **2. An https address** (a domain with a certificate, usually through a reverse proxy) | Everything above from outside your home.<br>A few bigger systems in the browser (see the note below). |
| **3. One stream seat** (RomM's game streaming, with one streaming container), reached through a reverse proxy (see [What streaming needs](#what-streaming-needs)) | Streamed games: the server runs the game, the TV or phone shows it.<br>Joining: a friend on their own TV or phone plays in your game.<br>Voice and cameras during a game.<br>**One game at a time on the whole server.** The next person sees "The console is in use". |
| **4. More stream seats** | One game per seat at the same time: two TVs can play two different games. Each seat is set up the same way. |

- **RomM version.** Built and tested against RomM 5.4.1 to 5.5.x. Ready for 5.6: checked against its first test version. Messages to someone whose app is closed,
  "Because you played" and the library filters need 5.5. Signing in with a code needs 5.4 or newer.
- **A certificate you made yourself** works once it is installed on the phone or TV (tried on a phone; not every
  TV has a menu to install one). Until then the app says "The server's security certificate isn't trusted."
- **Single sign-on** works: a server with no password sign-in opens RomM's own sign-in page in the app, and you
  carry on from there.
- More detail on streaming: [What streaming needs](#what-streaming-needs).
- **A few bigger systems in the browser** (PSP, DOS and 3DS at the time of writing) need three things
  together: an https address, a recent Android System WebView on the TV (version 156 or newer), and a
  `Document-Isolation-Policy` header that your proxy adds to RomM's player pages. Without them the app
  streams these if your server does, or says they can't run here.
- **Account.** An ordinary RomM user is enough for everything on this page. One thing needs an
  administrator account: a message to someone whose app is closed. Each person who plays together needs
  **their own RomM account**.

### What streaming needs

Streaming is RomM's feature, not this app's. Yosemite Arcade has no emulator; it shows what your server's stream
seats send and sends your controller back.

- **A stream seat** is a container next to RomM that runs the emulators and streams the picture and sound. The
  app is built and tested against the `ghcr.io/romm-streaming/romm-webstation` image (Selkies streaming). Set it
  up with [RomM's documentation](https://docs.romm.app): which consoles stream, and which emulator runs each, is
  set in RomM's `config.yml` and on the seat.
- **A reverse proxy in front.** The app finds each seat at your server's address plus the seat's path
  (`/streaming`, for example). RomM's own port doesn't serve those paths: it answers with its website. So put RomM
  and its seats behind one reverse proxy and give the app the proxy's address. At home that can be plain `http://`
  with no certificate; away from home it has to be https.
- **One seat runs one game at a time.** One seat: one game on the whole server. Two seats: two games at once, and
  so on. RomM also runs at most one game per person on each console.
- **Your server does the work.** The games run on the server, so it needs the power for them. Older consoles
  need little; GameCube, Wii, PS2, Switch and the like need a strong processor, more so with several seats.
- **Only what the seats are set up for.** A console streams when its emulator is installed and set up on the
  seat, with any system files it needs. Some (PS Vita, for one) need an emulator the image doesn't bring.
- The app reads from RomM which consoles stream and gives those games a **Play** button. Nothing to set in the
  app.

### Without stream seats

| Works | Doesn't |
|---|---|
| The whole library: Home, Consoles, Collections, Search, game pages, favourites | Consoles RomM's browser player doesn't cover: they show **Can't play here yet** |
| Games RomM's browser player covers (mostly older consoles), on the TV or on a phone with the app | Joining a friend's game from another TV or phone: in-browser games are for the people in front of that screen |
| Up to four players on one TV, with controllers and phones | Bigger consoles (GameCube, PS2, Switch and the like) |
| Profiles, messages, invites, parties and party calls | |

A console that can't play says so on its tile and its games, and Play explains why ("your server doesn't stream
it and there's no browser player for it"). The app doesn't walk you through setting up streaming: that's done on
the server, with RomM's documentation.

### Consoles with an on-screen controller

The phone controller has a layout for each of these, upright and sideways. Any other console gets a plain pad.
**[See every controller](https://mrain1p.github.io/Yosemite-Arcade/controllers/)**, held either way, and tap a button to see what it sends.
Which of them you can **play** depends on your server: what its stream seats are set up for, and what RomM's
browser player covers.

3DO · Amiga · Arcade · Arcadia 2001 · Atari 2600 · Atari 5200 · Atari 7800 · Atari ST · Atari Jaguar · Adventure Vision ·
Atari Lynx · Casio Loopy · Casio PV-1000 · ColecoVision · Dreamcast · Fairchild Channel F · Game.com · Hartung Game Master ·
Game Boy / Color · Game Boy Advance · GameCube · Genesis / Mega Drive · Intellivision · Master System ·
MSX · N64 · Neo Geo · Neo Geo Pocket · NES · Nintendo DS · Nintendo 3DS · Odyssey 2 · PC Engine ·
PlayStation · PS4 · PSP · PS Vita · Sega Pico · Pokémon Mini · RCA Studio II · Saturn · SG-1000 · Super Cassette Vision · SNES · Super A'Can · Supervision · Switch ·
Vectrex · V.Smile · Virtual Boy · Wii · Wii U · WonderSwan · Xbox · ZX Spectrum · Commodore and Amstrad home computers
(keyboard) · DOS and ScummVM (mouse)

### The TV

- Android TV, Google TV or Fire TV with **Android 7 or newer** (Fire OS 6 and up).
- On the same network as the server, or anywhere once the server has an https address.
- For streams: **5 GHz Wi-Fi or a network cable.** 2.4 GHz Wi-Fi stalls now and then.
- A TV box that runs 32-bit apps only (the Google TV Streamer is one) has less room for the bigger
  systems in its browser. Stream those instead.
  **Settings › Updates & about › This TV** tells you what your device can do.

### The phone or tablet

| To | You need |
|---|---|
| Use it as a controller for a TV | Any phone with a browser, on the same Wi-Fi as the TV. Nothing to install. |
| Talk and be seen from the controller | The phone page on your server (below), or the app installed on an Android phone. |
| Play on the phone itself (phone mode) | An Android phone or tablet with **Android 7 or newer** and the app installed, plus a stream seat (step 3). Wi-Fi at home, or anywhere the https address reaches; mobile data works where the stream gets through. |

### Controllers and players

| You have | What you can do |
|---|---|
| Only the TV's remote | Browse everything, start a game and watch. The remote works the menus and is never a player: the first controller or phone is Player 1 (in a party, the first friend). With nobody else here, its arrows and OK still work in the game. |
| One game controller | Play. Bluetooth controllers and anything else the TV sees as a game controller. |
| Two to four controllers | Two to four players on this TV. Each controller keeps its seat and its own options (button labels, sticks). Rumble is one switch for all of them. |
| A phone on the same Wi-Fi as the TV | A touch controller: scan the code on **Players & controllers**. On systems with a keyboard or a touch screen the phone gives you those too. |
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
| Talk | A microphone. TVs rarely have one, so: **an Android phone with Yosemite Arcade installed**, a phone controller with the phone page on your server, or a USB microphone or webcam plugged into the TV box. |
| Be seen | A camera: the same phone, or a USB webcam on the TV box. |
| Play with friends who are not at your home | An https address for your server. They install Yosemite Arcade on their own TV or Android phone and sign in with their own account. A friend with only a phone plays on the phone. |

- Your microphone and camera start **off** in every new party and every new game, on every device. Switch one on
  and it stays on between that party and its games, then is off again next time. While either is on, a green
  **Mic on** / **Camera on** mark stays at the top right of every screen.
- Android asks for the microphone and camera the first time you switch them on.
- Before and between games, the party's devices call each other directly. On the same network that just
  works. Across the internet it uses the connection helpers set in RomM (`EJS_NETPLAY_ICE_SERVERS`). Two
  devices that still can't reach each other (a phone on mobile data, a strict router) send their voices
  through your RomM server instead, with nothing to set up; the tile says "Voice only", since cameras
  need the direct connection. During a game, voice and cameras travel with the stream, so they work
  wherever the stream works.
- In-browser games are for the people in front of that TV. Friends elsewhere can't join them.

### The phone page on your server

Optional. A phone that scans the code gets its controller from the TV itself. That page has no microphone
and no camera, because a browser only allows those on an https address. To give phone controllers Mic and
Camera buttons, serve a copy of the app's phone page from your RomM server's https address:

- Copy `app/assets/phone.html` and every `app/assets/pad_*` file from this repository (same version as the
  app) so that your reverse proxy serves them at `https://your-romm-address/arcade-tv/`.
- That's all: the app looks for `/arcade-tv/phone.html` on its own and, when it is there, the codes it
  shows point to it. Copy the files again when you update the app.
- RomM 5.5 switches scripts off in its own resources folder, so serve the files from your proxy, not from
  there.

## Install

You install the file from this page once, and from then on the app updates itself.

**The download link** (always the newest version):
`https://github.com/mrain1p/Yosemite-Arcade/releases/latest/download/YosemiteArcade.apk`

### Google TV and Android TV

1. Install **Downloader** (by AFTVnews) from the Play Store on the TV.
2. Allow it to install apps: **Settings › Apps › Security & restrictions › Unknown sources**, switch on
   Downloader. (On some TVs: Settings › Device preferences › Security & restrictions.)
3. Open Downloader, type the download link above, and install.

### Fire TV

1. Install **Downloader** from the Amazon Appstore (search "Downloader").
2. **Settings › My Fire TV › Developer options › Install unknown apps**, switch on Downloader. No
   Developer options? Go to **Settings › My Fire TV › About**, select your device's name seven times,
   then go back.
3. Open Downloader, type the download link above, and install.

### Android phone or tablet

1. Open the download link in the phone's browser.
2. Open the downloaded file. The first time, Android asks to allow your browser to install apps: allow it.
3. Install. On a phone the app is a handheld: the library by finger, streamed games with the controller on
   screen, and your voice, camera and messages in the party.

### If Google Play Protect asks about it

Yosemite Arcade is not in an app store yet, so Google has never seen it and may ask before or after the install.
This is Android checking an app it doesn't know, not a fault it found.

- **"Scan app?"** or **"App scan recommended"**: choose **Scan app**. It takes a few seconds, then **Install**.
  (The scan sends the app file to Google. **Install without scanning** works too.)
- **"Unsafe app blocked"** or **"Blocked by Play Protect"**: open **More details**, then **Install anyway**.
- A Fire TV has no Play Protect and doesn't ask.

Not sure the file is the real one? [Check the download](#check-the-download-optional) against the release page
first. Updates from inside the app are checked for you: same signing key and a matching checksum, or they are refused.

### From a computer

With the TV or phone in developer mode and on the same network:

```sh
adb connect <device-address>
adb install YosemiteArcade.apk
```

### Check the download (optional)

Each release has `YosemiteArcade.apk.sha256` next to the app. To compare on a computer:

```powershell
Get-FileHash YosemiteArcade.apk -Algorithm SHA256
```

## First launch

1. **Find your server.** The app looks for RomM on your network. If it doesn't find it, type the address,
   with the port if RomM has one (`http://192.168.x.x:8080`), or your https address.
2. **Sign in.** Scan the code with your phone and type your password there (the phone must be on the same
   Wi-Fi), or type on the TV.
3. **Check and make it yours.** A new TV or phone runs a quick check (server, streamed games, this device,
   Wi-Fi, and on a TV the picture, sound and controllers), then asks the few choices that matter:
   Visibility, who can join, accent color, cover shape, menu sounds. Skip it any time.
4. **Add players.** **Players & controllers** (the controller button at the top) pairs controllers and
   shows the code for phones.
5. **More people on this TV?** Each one adds their own RomM account as a profile, and the TV asks
   "Who's playing?".
6. **Play together.** In the top bar: who is playing, invites, messages and parties.

**Got an invite to a friend's server?** On an Android phone or tablet: copy the invite link from their message,
open Yosemite Arcade and press **Got an invite?** (or Settings › Server & sign-in › Add a server › **Use an
invite**, or share the message to Yosemite Arcade). The app shows the server's address large: only add servers
from people you know. Press **Add this server**, then make your account right there (a username and a password;
email optional), or sign in if you have one. On a TV, **Got an invite?** shows a code: scan it with your phone,
paste the invite on the page that opens, check the server on the TV, and make your account on the phone. Your
friend's address on its own works too.

**Updating:** the app looks every few hours. When a new version is out it says so once, and an **Update** chip
stays in the library until you install it. **Settings › Updates & about** checks again every time you open it.
It shows what's new before you install. With **Early versions** on, it also offers each new version before it goes to everyone.

**Removing:** uninstall it like any other app. Nothing else is left on the device: games, saves and
favourites live on your RomM server.

## Good to know

- **Touch from a phone beside the TV.** DS touch works for every player on any TV. 3DS, Switch and Vita
  touch works from the TV that started the game.
- **A stream has no pause.** The game runs on the server; Save and quit keeps your place.
- **Sound late or choppy?** Set the TV box's sound to Stereo or PCM instead of surround / Dolby, and
  switch on the TV's Game mode. Settings › Streaming & picture has a 720p stream for slow connections.
- **Something wrong?** **Settings › Updates & about › Recent errors & events** shows what the app
  noticed.

More, with what to try: [When something doesn't work](docs/troubleshooting.md).

## Beta: known limits

Yosemite Arcade is in beta. It was built and tested on one server and a handful of devices, so your setup may
show something new: [tell us](../../issues/new/choose). Known today:

- **One game per seat, and one per person per console.** In-browser games are for the people in front of that TV.
- **A few consoles have no save states.** A closed game there can't be opened to others afterwards.
- **Hidden hides you in the app only.** RomM's own website still shows a streamed game you are playing to the
  people on your server.
- **Party cameras between two phones on mobile data may not show.** Before a game, voices then go through
  your RomM server and the tile says "Voice only"; a camera needs a direct connection, or a relay (TURN) named
  in `EJS_NETPLAY_ICE_SERVERS`. During a game both travel with the stream.
- **RomM keeps a game's newest 50 save states.** Older ones are removed by your server, not by the app.
- **Not tested yet:** a TV on a network cable, a certificate you made yourself on a TV (it works on a phone),
  and RomM older than 5.4.1. Android 7.0 was run on emulators only; the oldest real device tested runs 7.1.

## Safety and privacy

- The app only opens your RomM server's own pages (plus a single sign-on provider while signing in).
  Links that lead elsewhere are blocked.
- Web pages get no access to the device's files or to other apps' data.
- No backups of app data leave the device (`allowBackup` is off).
- An update is installed only if the download is Yosemite Arcade, newer than the installed version,
  **signed with the same key** as the installed app, and matches the SHA-256 checksum published with the
  release. Android's own installer then checks the signature again and asks you to confirm.
- **Yosemite Arcade collects nothing and sends nothing to its developer.** Voice, cameras and messages go
  between your own devices, through your server and the connection helpers it is set up with (public ones when
  it names none). A friend on another server is reached through that friend's server. A game's trailer plays from YouTube. Who the app talks to, in full: [PRIVACY.md](PRIVACY.md).
- **Opening your server to the internet is your call and your risk.** Everything works on a plain `http://` address
  at home (streaming through a proxy, see [What streaming needs](#what-streaming-needs)). Only give RomM an internet-facing https address if you know how to run one
  safely: a reverse proxy with a real certificate, strong passwords, and RomM and the proxy kept up to date.
- Is it safe to run? What the app can use on your device, what it protects, and how to report a problem: [SECURITY.md](SECURITY.md).

## Content and rights

Yosemite Arcade supplies no games and no way to obtain any. It has no catalogue, no store, no search
beyond your own server and no download: nothing is saved on the device. On first launch it is empty.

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

Needs exactly the tools [tools/versions.txt](tools/versions.txt) names (the build stops on any other version):
JDK 17, Android SDK build-tools 35.0.0 and `platforms;android-34` (and NDK 30.0.16248370 for the native sound
library; without one the app uses Java's audio). On the first run the build downloads its few libraries
(androidx webkit/core, zxing; listed with their SHA-256 in [libs.txt](libs.txt)) from Google's and Maven
Central's repositories into `libs/`, and refuses a file whose checksum doesn't match. Signing uses a keystore
you provide (`arcadetv-test.keystore` + `.keystore-pass`, both git-ignored); a build signed with another key
can't install over a published copy. `./build.sh --unsigned` builds without a key.

Checks: `tests/ci.sh` runs every check (compile, old-Android API use, unit tests, the generated controllers, Android Lint, an unsigned build); GitHub
runs it on every push. On Windows, `tests\precommit.ps1` runs the same checks before each commit.

The on-screen controllers (`app/assets/pad_*.html` and `.json`) are generated, not hand-written: change their
generator in `tools/pads/` and run it (`tests/pads/regen.py` checks the files are what it writes).

Contributing: [CONTRIBUTING.md](CONTRIBUTING.md) says how to build, check and send a change, and the rules every
change keeps.

Releasing: `.\release.ps1` builds, writes `YosemiteArcade.apk.sha256`, and publishes the version in
`app/AndroidManifest.xml` as an early version (a GitHub pre-release, offered only to copies with Early versions
on); `.\release.ps1 -Promote` later makes it the release everyone gets. It refuses unless CI passed on that
exact commit. The checklist: [RELEASING.md](RELEASING.md) (needs the GitHub CLI, `gh`).

How the code is put together: [docs/architecture.md](docs/architecture.md). What the app learned about
RomM's API and its stream server: [docs/romm-api.md](docs/romm-api.md),
[docs/stream-protocol.md](docs/stream-protocol.md).

## Made with AI

This project was made possible with AI. Its code, tests and documentation were written with an AI coding
assistant and directed, reviewed and tested on real TVs and phones by its maintainer.

## License

GNU General Public License, version 3 (GPL 3.0). See [LICENSE](LICENSE). Copyright (C) 2026 Yosemite
Arcade contributors. You may use, change and share the app; a changed copy you pass on must come with its
source under the same license. Versions up to and including 0.27.20 were published under the MIT license
and stay under it.

The app includes androidx.webkit, androidx.core and ZXing, under the Apache License 2.0: see
[THIRD-PARTY-NOTICES](THIRD-PARTY-NOTICES). The app shows the same notices under Settings, Updates & about,
Third-party licenses.

RomM is a separate project with its own license; Yosemite Arcade contains none of its code.

## Support

Yosemite Arcade is free. If it's useful to you, you can
[buy me a coffee on Ko-fi](https://ko-fi.com/mrain1p) ☕
