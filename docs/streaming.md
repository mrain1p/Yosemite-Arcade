# The stream player: a game's life, its picture, seats and its end

> **At a glance**
>
> - **A busy console** offers clear choices: go back into your own game, save and quit it, or pick another.
> - **A game ends one way at a time,** whichever signal comes first, and **your save is never thrown away**.
> - **One connection at a time:** a reconnect takes over cleanly, and every player keeps their seat.
> - **Picture, seats and controllers, mic and camera:** how each works and the measurements behind it.
> - **A phone as just the controller** for a game on a TV.

How the native player's classes work together: the contracts that cross classes, with the measurements and past
faults that explain them. Read the part you are about to change before touching `StreamActivity` or anything it
wires. The map of the classes is in `docs/architecture.md`; what goes over the wire is in
`docs/stream-protocol.md`; a class's own header says how it behaves. Tests named here are in `tests/unit/`.

## Starting: a console that is busy

- `Lockout`: your own game still running on a console: the busy screen's choices, saves and quits under way, and
  ends just over (`over`, `recent`, `transitional`) that a new claim waits out. A device that goes back into a game,
  or saves and quits it, tells my other devices privately (`game-moved`, `game-ended`); only the screen holding that
  very claim, never a guest, heeds it (`aboutMyGame`).
- `StreamSpotWait`: a "busy" answer for a game that isn't ours is "No free spot right now", with what holds the
  consoles as far as RomM said (`ClaimAnswer.holders`: the game the 409 names, who RomM's activity says streams it and
  the console's other streamed games; never someone hidden; nothing when the 409 names no game); the wait claims
  nothing meanwhile, and a spot got after it stopped is given straight back (`StreamSpotWait.came`). Check:
  `NoFreeSpotNamesOnlyWhatRommSaysHoldsTheConsoles`.

## How a game comes to be over

- `GameEnd` (plain Java, one state): how a game came to be over. Whichever way comes first (the host's frame,
  `game-over`, `session_ended`, a 404, a drop asked about, `game-ended`) moves it once; later ways only add what
  they know; the one end that waits a moment for its word is kept there too (`waitWith`, `takeWaiting`).
  `StreamGameOver` (one per game screen) acts on it: the hangout's `game-over`, `game-moved` and `game-ended`, a
  heartbeat's 404 (`own`), the ask after a drop (`ask`), the host's word to the room (`word`), and your own game's
  emulator stopped on the seat (`stopped`: `EmulatorStop`, plain Java, judges it from the picture: nothing at all, no
  frame and no sound, with the connection up, while a still picture of a running game keeps sending copies; the console
  is freed without a save state and the problem page says "The game stopped"). Its waits are its constants (`HOST_WORD_MS`, `OWN_WORD_MS`, `ASK_ANSWER_MS`, `ASK_EVERY_MS`); a fault
  that ends a running game is saved and quit like any end (`problemPage`). An end counts (`End.over`: `game-ended`
  sent, `Lockout.over` kept) only when RomM answered it, or answered 404 and its status calls the game over too;
  otherwise the game is left running (`End.held`).
- The end of a game others were in: the host tells the room before it quits (`RoomLink.sayEnding`, frame `0x54`)
  and the hangout's `game-over`. A guest leaves on either, on the room's `session_ended`, or when RomM and the seat,
  asked after a drop, say the game is over (`HostCheck`, plain Java; `StreamGameOver.ask`). "<host> ended the
  game" only on the host's app's own word, else "The game has ended"; a guest has nothing to save. Then `PlayedWith`
  (plain Java) decides the card: who played (People who held a seat, never a phone by this TV: `StreamParty.met`,
  `RoomLink.seatedNow`, `PlayedWith.seated`), "Stay together" (`stayHow`, `inviteToTake`), "Join the party",
  "Message ...". In the party's own game nobody gets one. A corner card on a TV, a sheet upright
  (`Dlg.Builder.setCorner`), over the game's art (`StreamScreens.Launch.backdrop`). On a TV the card goes back after
  `StreamEndCard.CARD_MS` with no key; on a phone or tablet it stays until Back, a choice or leaving (screen off is
  leaving; it lets the screen sleep), and the dark around it does nothing. A press that began before it settled is let
  go (`Dlg.Builder.setSettle`, `Hands.settled`). The game screen takes no touch while closing.
- `IdleWatch` (plain Java): "Are you still playing?" after `Store.stillPlayingMinutes` with no input
  (`StreamInput.usedAt`, `IdleWatch.played`), only for the host's game, in front, with nobody else in it;
  `StreamActivity.stillPlaying` saves and quits it; the next screen says so in a dialog
  (`PartyService.gameClosedIdle`).

## Saves, and the game's last picture

- `SaveArchives` and `SaveVersions` (plain Java): which in-game save is really different. Archives by their game
  files, a RetroArch game's bare `.srm` saves by RomM's `content_hash`, one newest-first list
  (`SaveVersions.written`); the start screen's in-game save card is its first. Tidy up never takes what RomM
  restores next for any of the game's emulators (`SaveArchives.restoredEach`), and a core's first empty save is no
  save (`SaveVersions.blank`).
- The start button's words (`GameData`): it says Resume only with a save state or in-game save to continue
  (`GameData.resumes`), and "pick where to start" only when the start screen will offer a newer in-game save
  (`offeredSave`, `playWordsAgain`); Home and a console's Resume say the same (`LibraryFeed.resumes`).
- The game's last picture for its in-game save. RomM gives an archive or a bare save no picture, so the host keeps
  the game's picture while it shows (`FrameGrab`: a PixelCopy of the game's own part, a DS's upper screen; a device
  whose decoder output can't be read drops what it had, `FrameGrab.Kept`). Once the end ended the game on RomM,
  `SavePictureUpload` (a thread that outlives the screen) puts it on the save the game filed (`PUT /api/saves/{id}`)
  only as `SavePicture` (plain Java) decides: mine, this game's, filed after the claim
  (`SavePictureUpload.claimed`), no picture yet, and different from every save it may have started with
  (`SaveArchives.card`, `SavePicture.same`). Never a guest's, never over a picture. The same job tells an open game
  page when RomM has filed what the end saved (`SavePictureUpload.Listener`). Tidy up keeps the copy holding the
  picture (`SaveVersions.picturedCopy`); a bare save starts the game with it only where the console takes a picked
  save (`supports_save_picker`).

## One connection at a time

- `SelkiesSocket`: the websocket client; where each connection goes is `WsRoute`'s (plain Java). A socket ends once
  (`SelkiesSocket.ended`). **One connection at a time:** a connection is closed when it is replaced, and its owner
  hears only the current one (`StreamActivity.current`, `SeatLink`); a new `StreamInput` closes the old one first
  (`StreamInput.close`) and takes over its seat map, last player numbers and slot books (`StreamInput.takeOver`), so
  each player here keeps the seat it played on through a reconnect (a fresh map swapped two players' characters); until
  the new connection names its seats the map stays as it was. With no network (`Reach.offline`) the stream's tries wait for it.
- On a phone or tablet the stream connection is bound to the network it was made on (`SelkiesSocket.network`), and the
  stats and the start rate read that one (`StreamStats.network`, `NetState.on`), not the default. When Android's default
  network changes (`StreamNet`, `NetSwitch`, `StreamNetMove.networkChanged`), the stream moves: onto Wi-Fi or a cable
  after 2 s; onto mobile data only once nothing came for 1 s on the old one, or no picture for 3 s from an emulator
  that draws every frame (`EmulatorStop.drawsEveryFrame`: a ScummVM still scene sends none), never while stepped away
  without the picture (coming back reconnects anyway); at once when the old one is gone, at the change or while the
  stream still stays on it (its connection closes with it: `onClosed` moves instead of counting a drop). A move that
  settles comes no sooner than 10 s after the last one; a move off a stalled or gone connection goes at once (waiting
  would freeze the game). A stream between tries tries again at once on the new network, and the game's room follows
  (`RoomLink.networkMoved`); the game's RomM calls ask again where RomM answers (`apiElsewhere`), and a stream that went to that address (the away
  address isn't https) goes to the new one at its next connect, its room too (`RoomLink.moveTo`). A Wi-Fi that Android keeps as the default while it carries nothing is still only noticed
  after 15 s of silence. A TV doesn't watch.

## Video

- Video: `FrameAck` (plain Java, the host's frame acks in the web client's four fields, `StreamActivity.ackTick`),
  `VideoPipe` (what each frame is and the pacing, on the network thread), `FrameFeed` (plain Java, frames waiting
  for the decoder), `VideoDecoder` (the decoder and its two threads), `FrameShow`, `VideoStats` (lock order: decoder,
  then feed or pace), `Decoders` (the decoder for the codec a keyframe names), `FrameRate`, `QueueWait`, `StartRate`
  (plain Java each; the rate a game opens at and reached is `StreamStats.openRate` / `rate`). A decoder that falls behind never makes the player call frames lost at once: `DecodeGate`
  (plain Java; `DecoderHold`) lets a frame go only after a backlog has stood a while, never a keyframe;
  `DecodePace` (plain Java) has the host ask for fewer frames (`DECODE_PACE`) while it stays behind and takes it
  off while it decodes nothing (`StreamActivity.restPace`), since it caps everyone's picture; a pace is decided and
  sent in one step (`VideoPipe.paceSay`). A `LOST_FRAME` or a keyframe acts on the encoder every viewer shares, so
  they are kept for real losses: with others in the game, an ask to mend a picture waits 3, 6, then 8 s (`KeyAsk`;
  alone, the host's asks go as before), and where a frame let go would cost everyone a keyframe the backlog may stand
  1 s first (`DecodeGate.SHARED_HOLD_MS`): `docs/stream-protocol.md`. A new picture size tells the screen (`Listener.onSize`).
  **How a decoded frame reaches the screen** (`FrameShow`): the screen takes a frame at a cut-off once per refresh, and
  of two handed over before the same cut-off it shows only the newer (Android reports the other neither shown nor
  dropped). Lowest delay is the default; Smooth is the player's choice (game menu, Picture & sound; it applies from the
  next game, `StreamActivity.pacedNow`). Measured on a Fold on mobile data (2026-12-13): Lowest delay 50 ms median
  press-to-picture and 1.5% dropped, Smooth 79 ms and 4.4%; on a Wi-Fi TV Lowest delay is about 10 ms sooner. Frame rate
  Auto's leaving out tiny copies of a 30 fps game (`FrameShow.skips`, `VideoPipe.evenCadence`) happens only under Smooth.
  **The screen's own rate** (`ScreenRate`, plain Java): the picture asks the screen for 60 Hz, except under Lowest delay
  on a phone or tablet whose screen offers a whole multiple of 60 (120, 240): then that. Measured on a Galaxy Z Fold
  (2026-12-23, home Wi-Fi, same sitting): press to picture 104 / 104 ms at 60 Hz, 90 / 84 at 120. Smooth, TVs and
  90 / 144 Hz screens keep 60.
  Smooth hands over one frame per refresh from a line of at most two (about 20 ms). Lowest delay hands each
  over the moment it is decoded, with one exception (`FrameHold`, plain Java): the second of two that came for the same
  refresh waits until just after the first one's cut-off and is shown one refresh later instead of being lost. Never
  more than one waits, never longer than that refresh (a newer frame takes its place; the waiting one counts as
  dropped). A frame alone at its refresh never waits, so nothing is added while frames come evenly. A held frame can
  make the next even one meet it, and so on: that line is kept only while arrivals still bunch (one within 250 ms),
  then the next frame goes at once and the screen lets the held one go (counted). The cut-off is the screen's own
  word: Android 13's frame-timeline deadline, before that the display's presentation deadline and app vsync offset,
  taken 1.5 ms later than said (judged late it costs a short wait, judged early nothing is gained or lost); a device
  that says neither holds nothing. The Detailed stats say `lowest delay, N held`; the end line says what was held and
  let go. Measured on the Streamer (2026-12-10, Wi-Fi): frames came in pairs 28 ms then 5 ms apart for seconds at a
  time and Lowest delay showed 30 of 60.
- The format (`CodecChoice`, plain Java). **Off for players since 2026-12-14** (`CodecChoice.FOR_PLAYERS`; his
  word: only with a payoff a player sees): every game asks H.264 and a device learns nothing. Measured on this code:
  the Fire TV Stick 4K fails the trial (18.5 ms a frame against 7.7), the Streamer passes (4.8 against 5.4) and gains
  nothing at home (press to picture 113 ms against 112). Debug mode's `--es codec auto` lets a device's games choose
  as follows. No setting, nothing for the server owner: H.264 as always, H.265 only when
  (a) the seat encodes it on its graphics card (`server_settings`' `encoder_backends`, kept per server; unknown counts
  as no), (b) this device decodes it well, and (c) nobody else sees the picture: not a guest, nobody in the room who
  takes the picture (`StreamParty.othersSeePicture`), not the party's game, and the room has listed who is in it (a
  game gone back into or a reconnect may have guests before the list; a fresh start has nobody until it says so; a
  game reopened to let someone in or to seat again those it dropped is not alone). Joining allowed alone does not
  count, nor phones that are only controllers (a newcomer must seem to see the picture for 2 s before the game moves:
  a phone is listed a moment before it says it is a controller). (b) is learnt per decoder name,
  device-wide in `Store` (a firmware update with another decoder learns again; no hardware H.265 decoder, never):
  a game with a minute or more of H.264 adds to the device's H.264 decode time (a running average of the last five);
  with that known and no verdict, the next game that may is the trial: from its first H.265 frame 3 s skipped, then
  the decode time over 20 s. Over max(H.264 x 1.5, H.264 + 4 ms), or over 12 ms whatever H.264 takes, is too slow: back to H.264 at once and
  never again on this device; else good, and a good verdict is checked again at each later H.265 game's end. Frames that come for 5 s
  with none decoded also go back; only in the trial, with no H.265 frame ever decoded and no way left to open the
  decoder (`Decoders.ATTEMPTS`), is that a bad verdict too. H.265 is asked only at a
  game's first connect; in the game it only moves back to H.264 (someone else sees the picture, the trial, the seat
  says software in `stream_info`, or this connection's seat says it has no hardware H.265), never forward again; a
  reconnect asks what the game is on. A seat seen streaming H.265 in software is kept so for a day (`CodecChoice.keep`):
  its `server_settings` goes on naming the card, which it found at its own start. A game that ends on H.265 sends
  `h264enc` once more before it closes: the seat keeps the host's encoder as its own default for the next one.
  The move sends the same SETTINGS with only the encoder changed (`docs/stream-protocol.md`, "The format"): a short
  hitch for everyone. Debug mode's `--es codec <encoder>` still wins and teaches nothing. The overlay's decode figure says
  "H.265 decode" while H.265 plays; the end line says `decoder X (H.265)` and, when it moved, `H.265 -> H.264 at N s
  (why)`. Debug mode logs what the seat said and why a game asked what it asked.
- Network delay: `NetDelay` (plain Java) times a ping on the game's stream socket every 2 s (from the ack thread,
  `StreamActivity.ackTick`; the pong through `WsSlot`, so only the current connection's counts). The overlay's `delay N
  ms` is the median of the last 15 (upright on a phone the pill shows it in place of Mbps); the end line says `network
  delay over N pings: M ms median / P ms for the slowest tenth, worst W ms`. A late pong counts with its real time. It
  is not judged: the verdict (`StatsVerdict`) stays the picture's and the sound's evenness.
- Press to picture (Debug mode only, for trials): F12 in a running game (`adb shell input keyevent KEYCODE_F12`)
  starts `DelayProbe` (its plain-Java figures and comparison are `PressToPicture`'s); F12 again stops it. It presses
  player 1's button through `StreamInput.probeButton` (the lowest slot someone plays on a seat, else the remote's
  fallback pad; rule 10 holds) N times (default 20, down and up in turn, one unscored warm-up press first), and times
  each to the first PixelCopy of the game's SurfaceView that shows something the picture did not show in the 600 ms
  before the press (each pixel's own range of luma over that time, so a cursor that spins or blinks in its place is
  no change and its arrival in a new place is one; a mean against a grid of cells read 150 ms in one game and 300 in
  the next on Mario Kart 64's pause menu, this rule 72 to 81 over four runs), on its own thread (`arcade-probe`; never the vsync thread, no decoder lock). It ends where the changed frame was
  handed to the display: Android's key delivery and the screen's own delay are not in it. The event log gets one line
  with median, mean, min, max, down and up apart, the time to the socket, the first new frame's arrival (a still
  picture's only), timeouts and a copy's round trip, the seat's own encode and capture-to-send figures (`_stats,1`,
  `docs/stream-protocol.md`), and what it ran under (Smooth or Lowest delay as set, decoder and codec, network delay,
  route, extra settings); a second line has each press. A menu, the app leaving, a reconnect, a new picture size or the
  game's end stops it, and what was measured is still logged, marked stopped early. A start command sets its plan:
  `--es probe "n=20,keys=down/up,region=x0:y0:x1:y1"` (keys also `a/b`, `start`; the region in fractions of the game's
  picture).
- Extra SETTINGS (Debug mode only, for trials): `--es settings '{"video_streaming_mode":true}'` sends those keys over the
  app's own on every connect of a game of your own ('' clears; `StreamPicture.trialKeys`). The app always sends
  Turbo off otherwise, since the seat keeps a key until a client sends it again; it never sends `video_crf` or
  `use_paint_over_quality` itself (a `video_crf` trial is followed by a seat restart). While a trial has Turbo on,
  `EmulatorStop` is not asked: Turbo streams a dead emulator's desktop too, so its quiet never comes.

## Seats and input

- **The TV remote is never a player.** It works menus and holds no seat; no screen lists or counts it. With
  nobody here a TV's game screen says so with the phone code (`StreamActivity.nobodyNote`, `PageNotes.nobody`,
  `Overlays.nobodyCard`; aside while a corner card is up, `PlayingWatch.cardsOn` / `Corner`). A phone's own touch
  controls are a player.
- **Watch or play, any time** (`WatchChoice`; the game menu's Party tab: "Just watch" / "Take a seat"). Watching is
  for the whole device: its controllers and finger controller send nothing and it holds no seat
  (`StreamInput.sitOut`, `OwnSlots.sitOut`: every slot back after `OUT_MS`, the last one too), so it is not offered
  while phones play through the device, and a phone that scans in ends it. A guest says its choice to the host's
  room (`RoomLink.WATCHES` / `PLAYS`, `StreamSeating.sayKind`, again on every room connect): the host takes a
  watcher's seats and gives it none (`holdsNoSeat`), seats one that asks to play at once, or answers `SEAT_NONE`
  and the guest goes on watching (`guestSeatRefused`). A device that never chose says nothing and is seated as
  ever. The choice sticks within a party (by `Party.id`).
- `StreamInput`: controllers and phones to stream gamepad messages; packs local players onto free seats; a player
  keeps its seat while it plays. The TV remote is never a player; it moves the TV's own seat only until someone here
  drives player 1 (`remoteKey`, `p1Taken`, `dropFallback`).
  **One connection per device, however many play there.** A second controller or phone on the host's TV plays on the
  TV's own stream connection: the host's room gives that connection one more gamepad slot (`assign_slot` with our own
  publicId, `RoomLink.claimOwn`; the lowest slot nobody in the room holds, one ask at a time) and the stream socket's
  `ROLE_UPDATE` names the new list; a slot no player here has used for 30 s goes back (`release_slot`,
  `RoomLink.releaseOwn`), one kept while nobody plays here (the TV's own seat). **A TV with only its remote plays on
  no seat, so a guest takes its player 1** (`RoomLink.guestSlot`: the lowest slot nobody plays on; this TV's slots
  count only while a controller or phone plays here, `StreamInput.heldSlots`), by this TV or elsewhere: the host
  watches and the friend plays, as a party's seats say. Someone picking up a controller at the TV then gets the next
  free seat, and a host left with no seat and nobody here (the guest left) asks for its own again as soon as nobody in
  the room holds player 1 (`StreamInput.OWN_SEAT`). From 2026-12-10 to 12-11 a guest elsewhere was kept off the TV's
  seat: with a remote-only host nobody was player 1. The books are `OwnSlots`' (plain Java);
  `StreamInput.OwnRoom` is the hook, the host's only (a guest's slots are the host's to give). The slots belong to the
  host's token, so they outlive a reconnect and the app (the next `AUTH_SUCCESS` names them; unused ones go back 30 s
  later). `assign_slot` adds on this server, so it is only ever sent for a free slot; nothing moves a player by it.
  A player whose slot went (ROLE_UPDATE without it) sends nothing there (the server let that pad go) and asks again.
  **A guest's device too, through the host.** Only the host (the room's controller) may give or take a slot, so a
  guest's TV or phone with more players than seats asks it over the room (`FRAME_SEAT`, `RoomLink.askSeat`; the same
  `OwnSlots` books, `StreamInput.OwnRoom.asksHost`), and only once it holds a seat: its first is `RoomLink.seatGuests`'
  doing, as before. The host (`RoomLink.seatAsk`, books in `GuestSeats`, plain Java) knows who asked by the media id
  the server stamped, gives the lowest free slot the game reads (`GameFacts.maxPlayers`; none past it) with
  `assign_slot` and that guest's publicId, one ask one slot, or answers "none" to that guest alone; the guest's
  `ROLE_UPDATE` names the longer list. A slot the guest's players left 30 s ago goes back the same way (`giveBack`; the
  host sends `release_slot` only for a spare slot that guest holds, never its last). The host never takes a guest's
  slot on its own: only when the guest leaves (the server frees a member's slots when its room socket closes;
  `seatGuests` unseats one offline for 20 s). Its own give-backs (`OwnSlots`, a reconnect, a restart) only ever count
  the slots of its own connection. A host that never answers (an older app, RomM's web player) leaves the extra
  player waiting: three asks, then one a minute (`OwnSlots.TRIES`), and the event log says why. Every reader of a
  room `slot` reads a list (`RoomLink.slotsOf`): a guest with two seats is two players in the people lists
  ("Sam · player 2", "Sam · player 3"; `RoomLink.people`), "players 2 and 3" in its join line and its own game menu.
  Phones as controllers (`PadSeat`) and the https phone page keep connections of their own: they are other devices.
- Home (button 16) is on no touch face: each bar has Menu instead, which opens that TV's game menu
  (`StreamMenu.homePressed`, room frame `0x52`). It never goes to the seat as Guide
  (`StreamInput.externalInput` drops it). A real controller's Home is not touched by this.

## Mic, camera and voices

- `StreamParty` (phones, room, invites, adding players; `Ui.share` for a code on a phone), `RoomLink` (the stream
  room: who is here, chat, seating guests; never itself among the others, `isMe`; the stream server's own lines are
  never chat, `fromServer`), `RoomMedia` (others' voices and cameras, decoded off the room socket's reader; a tile's
  decoder made on a thread of its own and made again if it failed, `TileDecode`; your own "You" tile only while
  someone else is in the game; a camera the tiles have no room for asks the main thread again only after something
  changed, its frames dropped where they arrive meanwhile, `TileAsks`). Contracts:
  - **Where the tiles go** is `CameraPlace`'s: `docs/layout.md`, "Camera tiles".
  - **A voice is left unplayed** only for a phone by this device's own TV, one that sent back this TV's own number
    (`RoomLink.scannedHere`; a controller-only phone: any TV's number, `PadSeat.besideTv`), by the People setting
    (`RoomMedia.heard`), and while stepping away. The same "by this TV" (`RoomMedia.Person.here`) decides which tile
    gives way to a friend elsewhere (`RoomMedia.giveWay`). Each stop says why once in the event log (`Voice:`,
    `Your mic:`; `MicWatch`, plain Java); each voice is fed by `VoiceFeed` (plain Java).
- `LocalMedia` (our mic and camera; its work is `MicSend`, `CameraSend` and `SelfView`), `MineControl` (a game
  screen's mic, camera, "You" and Android's questions, `ASK_MIC` / `ASK_CAM`). The camera's own thread opens,
  configures and closes it, following the latest switch (`CameraState`, plain Java: one phase, each start a `Run`).
  **One camera at a time in the app:** a new open waits until no other `LocalMedia` holds a camera
  (`CameraState.gate`, at most `GATE_CAP_MS`; the party call waits at the same gate). The camera counts as on only
  from its first encoded picture (`Sink.state`, `Sink.selfChanged`, `canPreview`, `CameraState.onAgain`,
  `CameraState.picture`); one that fails opens once more when Android says it is free (`awaitFree`,
  `AVAILABLE_CAP_MS`), then goes off where you see it (`Sink.camStopped`); the mic likewise (`Sink.micStopped`,
  `MicWatch.failed`). The encoder hands out its pictures by its own callback; whether they come is watched once a
  second (`CameraState.WATCH_MS`; a watch late past that is the thread held up, not the camera). On a phone or
  tablet `CameraTurn` (`CameraTurn.use`, `CHECKED`) turns the picture upright with `CameraFrame`'s geometry; on a TV's webcam "You" is drawn from a texture of its own (`SelfView.Texture`),
  turned by `CameraFrame.selfView`, never sent (`selfPicture`). Whether mic and camera start on is `MediaStart`'s (plain Java,
  the choice in `Store`): off in every new party and every new game, on every device, until switched on there; what was
  switched carries only between a party and a game (`MediaStart.newParty` / `newGame`, `Store.mediaOff`). While either is
  on in a party's call, every menu screen shows it (`PartyCall`'s live mark). Nothing starts while the player
  has stepped away (`MineControl.away`).

## A phone as the controller only

- Controller only (a phone as the controller of a game on a TV): `PadLink` reads the TV's code or a pasted link;
  `PadSeat` takes a seat of its own on the stream server (`StationApi.seat`); `QrScanner` reads the code with the
  back camera and closes it before handing on. `PadActivity` is the screen: a plain `Activity`, closed at once on a
  TV; it turns (`Device.Turning`) and counts from the long side (`Device.LongSide`). `PadRoute` (plain Java) sends
  presses to the TV's menu while it is open. Leaving the app keeps the seat a while
  (`PartyService.holdGame(..., PadActivity.class)`). It drives a `PadConn`: `PadSeat`, or `PadLan` for the TV's
  local code (one of the TV's own phones through `PhoneHub`; no room, so no mic, camera or voices). Neither route
  changes anything on the TV. Offered on a phone or tablet only (`PadLink.controllerCode`). Debug hook:
  `DebugStart --es padlink '<code>'`.
- A controller phone's own stream connection (`PadSeat`, `SeatLink`) asks for no picture (`STOP_VIDEO`); it still
  takes in the game's sound, and its room connection everyone's voices and cameras, and drops them: the seat
  refuses `STOP_AUDIO` from a viewer, and the room has no way to join without the media
  (`docs/stream-protocol.md`). A second player on a TV costs none of that: it rides the TV's own connection
  (`StreamInput`, above).
- **A DS or 3DS's lower screen on the controller phone** (`PadScreen`; the app only, by the TV's own code, the TV
  the host). With the bar's Touch on, the phone's stream connection lets the picture come after all
  (`SeatLink.Owner.picture`, `PadSeat.picture`: `START_VIDEO` / `STOP_VIDEO`), a guest's `VideoPipe` decodes it
  (rule 10: it asks for a keyframe, nothing else), and a `TextureView` shows only the lower screen of it
  (`PadScreen.part`, `cut`). A finger on it is a place on the console's touch screen, sent through the room to the TV
  (`FRAME_TOUCH_AT`), which touches there with its own mouse: the seat hears no other. The TV shows the upper screen
  alone meanwhile (`StreamPlacing.placeTv`, `StreamActivity.tvSurface`: the stream's picture drawn larger than the screen, the
  rest off its edge, a black `lowerCover` where a strip of cameras made it smaller) and both again as soon as no phone
  shows it (Touch off, the phone left the app, or said nothing for 6.5 s). The phone asks the TV first
  (`FRAME_SCREEN`); without its answer (an older app, a guest's TV, the Wi-Fi code) Touch stays the trackpad surface.
  Kept per console, the game screen's own choice (`Store.gameTouch`). The game's sound stays the TV's. The browser
  phone page has no picture: its Touch is the trackpad surface. The bar's Touch is the one switch, and the phone
  says each time where the two screens are now (`PadActivity.screenSaid`, the message strip).
