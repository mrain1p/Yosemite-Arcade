# Arcade TV trailer: what the next version highlights

A draft built from the current screens is in `trailer3.html` (see README). Every TV and phone screen gets recaptured from the new UI, so
nothing below depends on the current look.

## The message

**Game night with your RomM library: on the couch or from anywhere.**
Up to 4 players, any mix of people in the room and friends far away. No controller? Use your phone.

## Storyboard (~60 s, three acts, cuts on the beat)

The music builds with the acts: a light intro for the library, the full beat when the games start, and the
biggest section for playing together. ★ marks the scenes that also make the 30 s cut.

### Act 1: your library (0–17 s)

| # | Time | Headline | What's on screen |
|---|---|---|---|
| 1 ★ | 0–4 s | **Game night. From anywhere.** | Logo hit over the menu music. |
| 2 | 4–7 s | **Set up in seconds.** | The TV finds the RomM server on the network; a phone scans the QR code and signs in. No typing on the TV. |
| 3 ★ | 7–11 s | **Your whole library, on the big screen.** | The new home screen: Continue playing, recently played, favorites. A quick focus move shows it's made for a remote or controller (just a moment this time). |
| 4 ★ | 11–14 s | **Every console on your server.** | Fast wall of consoles. GameCube, Wii and PS2 up front, plus NES, SNES, N64, Genesis, Dreamcast, PlayStation, PSP, GBA, Saturn, Neo Geo, Arcade… |
| 5 ★ | 14–17 s | **Every game, fully loaded.** | The new game page, camera moving over it: art, release date, players, genres, IGDB and LaunchBox scores, summary, screenshots, developer, publisher, your rating and progress. The trailer pops up and plays; the manual turns a page. |

### Act 2: play (17–33 s)

| # | Time | Headline | What's on screen |
|---|---|---|---|
| 6 | 17–21 s | **Stream it, or play it right on the TV.** | Resume pressed, straight into a game. |
| 7 | 21–24 s | **Save, load, pick up where you left off.** | The in-game menu (hold Back / Select): save state, load state, stream settings. Save states live in RomM, the same on every device. |
| 8 ★ | 24–29 s | **Up to 4 players. Couch or remote.** | P1–P4 fill in: P1 controller on the couch, P2 phone on the couch, P3 a friend's phone in another city, P4 a friend on another Arcade TV. Each slot is labelled *on the couch* or *remote*. |
| 9 ★ | 29–33 s | **No controller? No problem.** | A Bluetooth controller connects, then a phone becomes the controller with the right layout for each console: GameCube → Wii → PlayStation (PS2) → SNES. |

### Act 3: together (33–52 s)

| # | Time | Headline | What's on screen |
|---|---|---|---|
| 10 | 33–36 s | **See who's playing. Jump in.** | "Sam is playing Turbo Tanuki · Hold OK to join" card in the bottom right; OK, and you're in. |
| 11 ★ | 36–41 s | **Invite friends from anywhere.** | Invite links / QR going out from the TV to friends in other places; each lights up as they join to play or to watch. |
| 12 ★ | 41–47 s | **Talk, see and chat. On the TV or your phone.** | The game on the TV with friends' cameras as tiles in the top-right corner, their voices on the TV speakers and chat popping up in the lower left, over the game. Then the phone's Talk screen (camera tiles, speaking outline, messages), plus a phone watching the game. |
| 13 ★ | 47–52 s | **Throw a party.** | The party screen and messages, "Jo asks to join", Accept, Start for everyone. |

### End card (52–60 s)

"Game night with your RomM library. Couch or anywhere." Chips: *Up to 4 players* · *Phones as controllers* ·
*Voice, video & text* · *Every console* · *Collects nothing* · *Free & open source*. GitHub link. Disclaimer:
unofficial, not affiliated with RomM, games not included. Music holds, then fades.

### The 30 s cut

Scenes marked ★ (1, 3, 4, 5, 8, 9, 11, 12, 13 and a shorter end card), each trimmed to about 3 s. Same
captures, same music, no extra work beyond the edit.

## Changes for the next version (after draft 2)

- **Well-known games, not old ones.** Real covers and gameplay of popular titles from your own RomM library
  (it already has the covers), dropped into `media/` (see README). No Atari or SNES up front: the library,
  the console wall and the "Continue playing" hero lead with N64, PlayStation, GameCube, Wii, PS2 and newer.
  The drawn game scene loses the 16-bit pixel look.
- **Couch co-op, locally or remotely from friends' homes, made obvious.** After P1–P4 fill in, cut to the same
  game on three TVs in three homes at once: *Your couch* (P1 controller, P2 phone), *Riley's place* (P3 phone),
  *Jo's place* (P4 on their own Arcade TV), with cameras in each corner. Headline along the lines of
  **"Couch co-op. From any couch."** / "Your place or theirs".
- **Bluetooth back in the controller line:** "Bluetooth pad or your phone".

## What to capture from the new UI

When the new graphics are ready, these screens are needed (real captures, or I rebuild them from the new
design files):

- [ ] Server found on the network + the phone sign-in QR
- [ ] Home screen (Continue playing, rows)
- [ ] Game page, full (scrolled top to bottom) for a game with rich metadata, with the trailer pop-up and the manual
- [ ] In-game menu (save / load state)
- [ ] Consoles tab / console tiles (with GameCube, Wii, PS2 in the library)
- [ ] Players screen showing 4 slots, ideally a mix of controller and phone
- [ ] Invite screen on the TV (QR code / invite a player)
- [ ] A game on the TV with camera tiles (top right) and chat notices (lower left) showing over it
- [ ] The "Playing now" card (bottom right) and the library's Playing now row
- [ ] Phone: join page, controller pads (GameCube, Wii, PlayStation, SNES), Talk screen, Watch
- [ ] Party screen and the Ask to join prompt
- [ ] New logo / icon and any new colours or fonts

## Claims checked against the code

| Claim | Where it comes from |
|---|---|
| Up to 4 players | README: "up to four players with sticky slots" |
| Phone as controller, layout per console | `assets/pad_*.html`. `pad_index.json` maps 112 console IDs: GameCube, Wii and Wii U have their own pads; PS2 (and PS3) use the PlayStation pad |
| Friends join from anywhere | `phone.html`: "Links work from anywhere while this game is running"; player and viewer links |
| Voice, video, text | `phone.html` Talk screen: mic, camera, messages |
| Cameras and chat over the game on the TV | `RoomMedia`: friends' voices through the TV speakers, cameras as small tiles in the top-right corner of the game. `StreamParty`: chat messages shown as notices over the game |
| See who's playing, join with one press | `PlayingWatch`: a card in the bottom right when someone starts playing or a game can be joined; hold OK to join |
| Sign in from your phone, server found automatically | `PhoneLogin` (QR code, type the password on the phone), `Discovery` (finds RomM on the home network) |
| Save states kept in RomM | `GameActivity`: "saved in RomM: the same on every device"; pick a save state to start from |
| Trailer and manual on the TV | `TrailerPlayer` (pop-up over the game page), `ManualActivity` (the PDF a page at a time) |
| Collects nothing | PRIVACY.md |
| Watch on a phone | `phone.html`: "Watch: See the game on this phone" |
| Parties, Ask to join, invites, messages | 0.22.0 release; `PartyActivity`, "asks to join", Accept / Not now |
| Game details | `GameActivity`: release date, players, genres, IGDB rating, LaunchBox score, summary, trailer, manual, screenshots, developers, publishers, franchises, your rating / status / difficulty / completion |
| Bluetooth controllers | Controllers that pair with the TV through Android work as P1–P4 |

## Still to decide

- The tagline: "Couch or anywhere" vs. "From anywhere".
- Remote play may need the server reachable from outside (the away address, https for phone mic and camera).
  Decide whether the end card needs a small "remote play needs your server reachable from outside" note.
- Formats: 60 s for YouTube and the README, 30 s for Reddit. A 9:16 version for Shorts / Reels?
- Music: keep the synth track, or use one you pick.
