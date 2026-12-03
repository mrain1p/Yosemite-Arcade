# Arcade TV trailer: what the next version highlights

On hold until the new UI graphics land. Every TV and phone screen gets recaptured from the new UI, so
nothing below depends on the current look.

## The message

**Game night with your RomM library: on the couch or from anywhere.**
Up to 4 players, any mix of people in the room and friends far away. No controller? Use your phone.

## Storyboard (~30 s, cuts on the beat)

| # | Time | Headline | What's on screen |
|---|---|---|---|
| 1 | 0–3 s | **Game night. From anywhere.** | Logo hit. |
| 2 | 3–7 s | **Every game, fully loaded.** | The new game page, camera moving over it: art, console and year, release date, players, genres, IGDB and LaunchBox scores, summary, Trailer, Manual, screenshots, developer, publisher, your rating and progress. |
| 3 | 7–10 s | **Every console on your server.** | Fast wall of consoles. GameCube, Wii and PS2 up front, plus NES, SNES, N64, Genesis, Dreamcast, PlayStation, PSP, GBA, Saturn, Neo Geo, Arcade… |
| 4 | 10–15 s | **Up to 4 players. Couch or remote.** | P1–P4 fill in: P1 controller on the couch, P2 phone on the couch, P3 a friend's phone in another city, P4 a friend's controller on another Arcade TV. Each slot is labelled *on the couch* or *remote*. |
| 5 | 15–19 s | **No controller? No problem.** | A phone becomes the controller, and its layout matches each console: GameCube → Wii → PlayStation (PS2) → SNES. A Bluetooth controller connecting gets a quick shot too. |
| 6 | 19–23 s | **Invite friends from anywhere.** | Invite links / QR going out from the TV to friends in other places; each one lights up as they join as a player or a viewer. |
| 7 | 23–26 s | **Talk, see and chat.** | The phone's Talk screen: camera tiles, speaking outline, text messages. A second phone watching the game. |
| 8 | 26–28 s | **Throw a party.** | The party screen, "Jo asks to join", Accept. |
| 9 | 28–31 s | **End card** | "Game night with your RomM library. Couch or anywhere." Chips: *Up to 4 players* · *Phones as controllers* · *Voice, video & text* · *Every console* · *Free & open source*. GitHub link. Disclaimer: unofficial, not affiliated with RomM, games not included. |

Compared with the last version: the TV remote and focus ring drop to a passing moment, the 4-player
scene comes back as couch + remote, and "No controller? No problem." gets its own scene.

## What to capture from the new UI

When the new graphics are ready, these screens are needed (real captures, or I rebuild them from the new
design files):

- [ ] Game page, full (scrolled top to bottom) for a game with rich metadata
- [ ] Consoles tab / console tiles (with GameCube, Wii, PS2 in the library)
- [ ] Players screen showing 4 slots, ideally a mix of controller and phone
- [ ] Invite screen on the TV (QR code / invite a player)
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
| Watch on a phone | `phone.html`: "Watch: See the game on this phone" |
| Parties, Ask to join, invites, messages | 0.22.0 release; `PartyActivity`, "asks to join", Accept / Not now |
| Game details | `GameActivity`: release date, players, genres, IGDB rating, LaunchBox score, summary, trailer, manual, screenshots, developers, publishers, franchises, your rating / status / difficulty / completion |
| Bluetooth controllers | Controllers that pair with the TV through Android work as P1–P4 |

## Still to decide

- The tagline: "Couch or anywhere" vs. "From anywhere".
- Remote play may need the server reachable from outside (the away address, https for phone mic and camera).
  Decide whether the end card needs a small "remote play needs your server reachable from outside" note.
- Formats: 16:9 for Reddit / YouTube; a 9:16 cut for Shorts / Reels?
- Music: keep the synth track, or use one you pick.
