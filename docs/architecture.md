# Architecture

Yosemite Arcade is an Android TV / Google TV / Fire TV client for a [RomM](https://github.com/rommapp/romm)
server. Native 10-foot screens on RomM's API, its own low-latency stream player, and a WebView kept only for
in-browser (EmulatorJS) games and RomM's full website. Gradle-free Java: `build.ps1` / `build.sh` run
aapt2, javac, d8, zipalign and apksigner directly.

Sources: `app/java/com/yosemite/arcade/` (one flat package), page layers in `app/assets/`, native sound in
`app/jni/arcadeaudio.c`.

## The rules that cut across everything

These are the invariants. A change that breaks one is wrong even when it works.

1. **Streaming-only.** Nothing is downloaded to the TV; games, saves and states live on the server and go
   through RomM's own API and behaviour.
2. **One HTTP client.** `RommApi` makes every RomM call. `Auth.apply` adds the sign-in (cookies, CSRF header,
   bearer token) and only to that server's own origins: home, away, and the one `Library` reached after one of
   them redirected (same host, http -> https), compared in one spelling (`Romm.origin`, also for "already saved",
   `Store.byAddress`). Every signed-in device holds its own token, the web sign-in's person's (`Auth.ensureToken`:
   approves one, drops another person's). Who is signed in on the device for a server is one value, `Auth.SignIn`
   (token + web cookies per origin), with one writer, `Auth.replace`; an answer about a sign-in is filed only while
   its `Auth.Stamp` is still true, under the one lock `Auth.WHO`. The cookie path mends its own CSRF pair
   (`RommApi.keepCsrf` / `freshCsrf`).
   A refusal is told apart by `RommApi.Reply`: `signedOut()` (401), `csrf()`, `forbidden()` (any other 403).
   A list of games (`/api/roms?...`) goes out without the extras its screen doesn't read (`RommApi.lean`; a caller
   that reads providers' raw data says so with `RommApi.withProviders`). Never build that rule a second time.
3. **One address decision.** `Library.choose(server)` is the home-or-away ladder; `Library.streamIntent` is the
   one place a stream route is worked out. Don't work either out a second time.
4. **Old Android is real.** `minSdk` is 24 (Android 7.0) and a Fire TV on Android 7.1 (API 25) is in use. Anything newer than
   API 24 sits behind an `SDK_INT` check. `tests/api24.ps1` enforces this on commit.
5. **The version lives in two places** that move together: `app/AndroidManifest.xml` (`versionCode`,
   `versionName`) and `BuildInfo.VERSION`. A `versionCode` is never reused.
6. **The signing key never changes.** A different key means every installed copy must be uninstalled.
7. **No network on the main thread,** and anything that writes to a socket from several places goes through
   one sender thread (`PhoneHub`, `SelkiesSocket`).
8. **A save is never thrown away by a retry.** A save-and-exit that got no answer or a server error (5xx) is
   asked again; it is never followed by a release. Only a real refusal (4xx), or RomM saying it saved but did
   not free the console, is. `StreamSession.end` is the one place this is decided. Back during a claim
   releases the console.
9. **RomM publishes stream activity itself.** The app never reports a stream as "playing"; it only controls
   whether in-browser play is shared.
10. **Guests send guest messages only.** A joined player, or one in from a friend's invite link, never sends the host-only stream messages
    (`CLIENT_FRAME_ACK`, `LOST_FRAME`, `DECODE_PACE`, the picture size: SETTINGS' `initialClientWidth` / `Height` and
    `r,`, the absolute mouse `m,`) and only uses the gamepad index of
    the seat it was given. In `StreamActivity` that is one question, `guest()` (joined, or in by invite), which asks `StreamRole`.
11. **Private things are sent privately.** Every hangout kind has one row in `Kinds`: whether it may come
    through the room, whether it waits for a screen, who may send it, and whether its `host` is its sender.
    Only a newcomer's first `here` is broadcast; beacons, `party-open`, `party-closed` and `game-over` go to
    each connection privately (`Hangout.sendEach`); messages, invites and party state go to named connections.
    Receiving follows the same rule: a kind not in `Kinds` is dropped, a non-room kind that arrives as a
    broadcast is dropped, and every message counts under the name RomM lists for its sender's connection, never
    one written in it (`Hangout.senderName`; a broadcast from a connection RomM doesn't list is dropped, a `here`
    waits for the list). `Party.message` checks each party kind's sender once (`Kinds.partySenderOk`): an
    invite-only party takes only people on the host's invited list (`Party.allow`, `mayJoin`), and refuses the
    rest (`party-refused`). A chat message that goes at once asks for a `got` receipt when the other side gives
    them, and waits in `Outbox` if none comes; a kept message is an ordinary private `msg`, with `wid` (the same
    if it is sent twice: shown once) and `wrote`.
    A person can be on several devices: a party knows its people by connection (`Party.at`, `hostKey`), so
    what a device outside the party answers never counts for the one inside. A party trusts one connection per
    person once known: another one under the same name takes over only when the known one is gone
    (`Party.takesOver`). That name is still the one the device chose; real proof waits on RomM (romm#5850).
12. **Changing who you are asks first.** Profile switch, sign-out, sign-in as someone else, server switch and
    reset all go through `Party.askFirst`, because they end or leave a running party.
    **And one place does the changing.** `Who.server(...)` makes a server the one in use and `Who.person(...)`
    marks another person (or nobody) on it. Both forget what the app keeps in memory by game id, by person or by
    server (`Who.forgetKept`: Home's facts, Play together, the "playing now" cards, favourites, Search's consoles,
    the server card, the kept name, the library's last rows, the idle slideshow, names heard in the hangout) and move
    the hangout. A server switch also puts the person's own settings back with their profile on the server left
    (`Profiles.serverChanged`), and a person change closes RomM's live feed. Nothing else calls `Store.setActive` or
    `Hangout.server` / `whoChanged`. A new cache keyed by game id or by person is added to `forgetKept`; one filled
    by a request drops an answer that lands after a `forgetKept` (a generation, as `HomeFeed` does). Only a
    profile switch and Reset start a new process (`Profiles.restart`; Reset itself is `Profiles.reset`).
    **Where a setting lives is in `Prefs`**: every preferences file (Reset empties each one), a person's own keys with
    their type (`Prefs.PERSON`, swapped with the profile), and the keys kept under a server's id (removing the server
    takes them). A new file, per-person setting or per-server key is added there.
13. **One look.** Colours, sizes and type come from `Look`; sizes are design pixels at 1920 wide, scaled
    (`Look.k`, from `Device.width`). Only a TV is 1080 design px tall: a page takes the height there is, and
    layout never reads the display's own size (`Device.width` / `Device.height` instead). The game screen held
    upright counts design pixels from its long side (`Device.unitWidth`), so what is drawn over the game keeps its
    sideways size (the controller screen, `PadActivity`, counts the same way); a dialog over it upright is a sheet along the bottom (`Device.sheetK`), and its game menu sits in
    the controller's place, exactly as tall (`StreamTouchPad.menuSheet`; what doesn't fit scrolls inside; with the
    controller up its bar stays on top of the sheet, which leaves it its room: `StreamTouchPad.barOnly`), so opening or
    closing it never moves the picture, which sits at the top (on a tablet, where the face stops growing, it takes up to
    half the screen, only out of the empty room under the picture, never over it), and is made again when the phone turns (`StreamActivity.reopenMenu`). It turns from
    loading to the end; a turn only lays its pages out again (`Launch.arrange`, `ResumePicker.again`), never runs a
    step, claim or save again. A screen that turns with the phone (`TvActivity.turns()`, `Device.Turning`) has a design pixel of
    fixed size on the glass in the hand (`Device.kFor`: density x `Device.HAND_DP`), the same held either way, and
    one of two forms (`Look.form`): NARROW upright on a phone (the window's own width, about 820 design px; side
    margin `Look.edge` 40, tap targets `Look.TAP_N`, text floors `Look.text`), WIDE otherwise (1920 design px,
    shown scaled to the window). A TV is always WIDE. A window that is tall as well as wide takes NARROW too
    (`Device.formFor(width, height)`: at least `TALL_FROM` high and under `FULL_WIDTH` across): an open folding
    phone, a tablet held upright. The TV's layout there was 1920 squeezed into 700 to 850 dp; the upright layouts
    fill the width with more tiles to a line. A phone held sideways is wide but short and keeps the TV's layout.
    A dialog still goes by its width alone (`formFor(width)`): a sheet on a phone, a card on a Fold. Upright, every grid and line of tiles is counted by one rule,
    `Device.grid`, from a few tile families (`Device.COVER` three to a line on a phone, `WIDE_COVER` two for a console
    whose boxes are wide, `CARD` two, `WIDE_CARD` one): the tiles share the line and never overlap, and a grid by
    finger (`BrowseUi.AutoGrid.fill`) has its owner build its cells at the width it worked out. Never a TV tile's width
    as the narrowest a phone allows.
    Upright on a phone a TV size is never shown as it is. Text has a floor (`Device.handText`: 24 design px for the
    smallest, 28 for body, nothing shrinks), every control is at least `Look.HAND_N` (80) high through
    `LibraryUi.hand` (chips, icon buttons, menu rows, choice pills, dialog rows and buttons), a screen's main button
    is 96, and a choice pill takes the card's width (`LibraryUi.fill`). Buttons that belong together share one
    line (`LibraryUi.buttonUnder`: a second line of words inside the button; `stackButton`: an icon over a word;
    `roundButton`), not a line each. A new control goes through these, never a bare TV height.
    One primary (purple) action per screen; green means live people; red means something is lost; focus is
    a white ring.
14. **Assets are flat.** aapt2 on Windows stores asset sub-folders with backslashes and Android can't open
    them, so `pad_N64.html`, not `pads/N64.html`.
15. **Internal names stay.** Package `com.yosemite.arcade`, the page bridge object `ArcadeTV`, the logcat tag
    `ArcadeTV`, the `arcade_tv` invite key, prefs names and the keystore alias are not user-visible and are
    not renamed.
16. **One check for TV or hand-held.** `Device.tv()` / `Device.touch()`, nowhere else. Every hand-held
    difference sits behind it, so a TV runs the code it always ran. On hand-held a screen is never rebuilt
    for a new window size (a Fold opening): `TvActivity` scales the built screen to the new width instead. On a
    near-square window (an open Fold, `Device.square`) every screen turns freely, one without an upright layout
    too (its wide layout is about the same size either way up there); `Device.turn` asks again when the window
    changes and when a screen comes back to the front, so closing the Fold upright turns such a screen sideways.
    The manifest gives each screen its hand-held way up, the value `Device.orientationFor` asks for on a phone
    (`fullUser` for a screen that turns, `sensorLandscape` for one that doesn't; none on a see-through screen), so a
    phone opens it the way it ends, with no sideways frame first; `Device.turn` only corrects it (a near-square
    window) and keeps a TV sideways (`SCREEN_ORIENTATION_LANDSCAPE`, from `Device.enter`). A new screen gets both
    (`EachScreenOpensTheWayItEnds` checks the manifest). A screen may hold itself sideways for a moment
    (`TvActivity.heldSideways`: a game page's trailer in the hand); `Device.turn` gives it its own way back after. A
    screen that turns re-arranges what it has (`TvActivity.onResize`: other margins, columns, the top bar or the
    bottom tabs) and keeps its place (`Look.anchor` / `restore`); it never builds itself again from scratch and
    never asks the server again for a turn. The party screen is the one exception: it is drawn whole on every party
    change anyway, and upright it has a layout of its own (`PartyActivity.renderNarrow`: tiles from
    `Device.partyTiles`, a typing bar kept over every redraw so what is typed stays). The chat screen
    (`ChatActivity`) moves its two panes and redraws their rows from the phone's own chat history (never the
    server), its field kept. A screen with a field along the bottom upright sets `SOFT_INPUT_ADJUST_NOTHING` and
    rides it on the keyboard (`Device.keyboardHeight`). Words that say how to do something come from
    `Device.say(c, keys, finger)`.
    **Nothing moves under a finger.** Late data that moves a page (a row, a count, Resume, a game's saves) goes
    through `TvActivity.afterHandsOff`: by finger it is drawn once no finger is down and `Hands.QUIET_MS` after
    the last lift, and a redraw keeps the place (`Look.anchor` / `restore`; at the very top it stays at the top),
    never jumping to the first item. A section that comes in late above others makes what goes under it wait for it
    rather than push it down (a game page's in-game saves: `GameData.belowSavesWait`, at most `BELOW_SAVES_MS`; a slower
    read gets its place kept, `GameSaves.keepSavesPlace`, and a refresh is drawn once its new read is in,
    `GameData.savesSettled`).
    A control that starts a game or joins one by a plain tap (Resume, Play, a
    save state or in-game save, Join, a game to host) gets `Hands.guard`: it ignores a touch that came down before it
    had stood still in its place `Hands.GRACE_MS` (the corner card waits the same); a card that does it on a tap anywhere
    (a person playing, an invite) gets it too, and a page drawn again that puts the same control for the same game,
    save or person back in the same place doesn't start its wait again (`guard`'s third argument says what it starts;
    when that changes, a newer save in the first tile or another person's card in a slot, the wait starts again). A TV runs it all at once, as before.

## Map by area

### Start and shell
- `HomeActivity`: launcher. First-run setup (adding a server through `ServerForm`), then forwards to the start
  screen (library by default). Hosts the debug-mode start hooks.
- `TvActivity`: base of every native screen. Controller A/B, Fire TV remote aliases, corner-card keys first
  (`PlayingWatch.key`), idle screen, sounds, display mode. In the hand: `turns()` (has an upright layout),
  the form it is in, `onResize` when the window changes, `fit` (a wide screen scaled to the window),
  `afterHandsOff` (late data waits for the finger to lift), and one more frame once Android has brought the window in
  (`onEnterAnimationComplete`: frames drawn while it came in, a screen turned while behind another, can stay cut off).
  Getting around upright on a phone is the base's job, not each screen's: Android's navigation bar stays on every
  browsing screen (`Device.keepsBack`, `Ui.browsing`; `Device.measure` takes its room off the page), so Back is one
  swipe or tap; a Back bar along the top carries the arrow and the screen's name (`backTitle()`: "" an arrow
  only, null none, as on the library's tabs; `backFloats()`: the arrow alone over the page's art, a game page, a
  manual); and the tabs stay along the bottom of the lists and game pages under them (`underTab()`: the tab lit, -1
  none; `LibraryUi.tabsBelow`). `backBar()` puts both up and takes their room from the page (`backRoom`, `tabRoom`,
  which `Device.height` subtracts); a screen calls it again when its name changes. A name on the Back bar is not
  repeated in the page's header. The tabs are five upright: Home, Consoles, Collections, Together and Search
  (`LibraryUi.tabsFor`). Together is Play together (the party you are in, when you are in one,
  `LibraryUi.toTogether`); its icon carries how many play or are in your party, green while that is not zero
  (`TopBar.live`, fed by `setTogether`), so the short top row has no people icon. A page remembers the tab it was
  opened from (`TvActivity.place`) and keeps that one lit. Search and Together replace each other instead of
  piling up (each closes when the other opens by its tab). Sideways the navigation bar stays and a Back arrow sits
  in the page's top left corner, in the TV layout's own margin (`sideBackWanted`); on a TV none of this exists. In a list the header is in front of its
  grid by finger (`BrowseUi.follow`): a grid takes every touch on it, so the chips of a header behind it never
  heard a tap; and the first row is seated under the header again when the header's height changes
  (`LetterGrid.placeUnderHeader`).
- `Hands`: by finger nothing moves under a hand: the quiet time after a lift (`quietIn`) and the start guard
  (`guard`: a control that starts a game ignores a touch until it has stood still `GRACE_MS`).
- `RestartActivity`: runs in its own process to kill and restart the app after a profile switch.
- `Prefs`: where settings are kept (files, a person's own keys, a server's keys; Reset and remove-server).
  `Store`: servers, settings, player seats, stream notes, through it. `UiPrefs`: look-and-feel settings.

### Library (native screens on RomM's API)
- `LibraryActivity` (Home / Consoles / Collections tabs; shows without the slow game rows and merges them
  later; it owns the frame, tabs, redraw and load round, its parts are `HomePage`, `HomeRows`, `HomeBackdrop`,
  `LibraryConsoles`, `LibraryCollections`, `LibraryFocus`, `LibraryFetch`). How a game plays here is decided in one
  place, `Library.how` (streamed, here, nowhere, unknown), its words in `How` (one column per kind of place). `HomeFeed`, `HomeTiles`, `LibraryUi` (shared look: text, buttons, chips, controls, a cover's marks and
  the "Can't play here yet" veil, info tags, icon tiles, top bar), `FlowRow` (children that wrap), `Library` (server
  address, streamed consoles, play and stream intents, picture memory cache). A list of RomM's virtual collections
  (franchises, genres, ...) is asked in one place, `HomeFeed.virtual`; a new collection is made by one dialog,
  `QuickActions.newCollection`. Each screen keeps its own tile shapes (Home's, the rows', the grids', the game
  page's are deliberate); what they share is the decision and the marks, not the tile.
- What RomM's data says, read once for every screen (plain Java beside the JSON readers): `Marks` (a region's flag,
  a language's capitals, the line under a cover and the game page's place: one flag table), `GameFacts` (released,
  players, ages, files, size, where from, times to beat, "tonight, 8:40 PM"), `PlaySessions` (one session's
  length, a day or more counts nothing, a game's or a console's total: the game page, Home and a console's page).
- `GamesActivity` (a console, a collection or any filter as rows or a grid), `BrowseUi` (also the consoles' short
  names: the cover tag, Search's chips), `BrowseData`, `CollectionsActivity`, `LetterGrid` (the frame both list
  pages own: header, grid, letter slider, empty note, the turn on a phone; each keeps its adapter, cells and
  controls), `GameCounts` (games per console, not files; a console's page asks first, on threads of its
  own, and once with the library's round: `OneAsk`, plain Java).
- `Versions` (which copy of a grouped game a tile opens: Settings, "Preferred version". Only lists asked with
  `Library.GROUPED` go through it, by `Library.Game.listed` with the list's own address; a favorites or collection
  list never swaps (`Versions.swaps`), a favorited copy is kept like a played one, and a swapped tile carries the
  shown copy's region and languages, never the group head's, `HomeFeed.extraOf`; `Game.from` shows a file as it is).
  The game page tells a game removed from the server (404) apart from no answer (`GameData` `gone`).
- `SearchActivity`, `SearchFilters`.
- `GameActivity` (data, refresh, drawing order and focus; its sections are `GameHero`, `GameStart`, `GameSaves`,
  `GameShots`, `GameAbout`, `GameMore`), `GameData` (the game page; `GameData.shots` decides its Screenshots: RomM's, the title screen,
  then your own gallery ones, never a save-state thumbnail; a save or state tile with no picture of its own, here and on
  the start screen, shows the game's first of those that is not yours, else the cover whole, darkened with its
  section's icon and colour in a corner, `GameData.standIn` / `LibraryUi.standIn`; also when its own can't be loaded; the game page reads it
  once and shares it, `standInPicture`; its start button says Resume only with a save state or an
  in-game save to continue, `GameData.resumes`, never for "played before": every quit files an archive; with a save
  state it says "pick where to start" only when the start screen will offer an in-game save newer than it (the saves
  row's first, not one filed with that state, or a newer unreadable archive: `offeredSave`, told again once the saves
  are read, `playWordsAgain`; a read of an older list of RomM's saves than the page's counts as not read), never for old copies with no save in them; Home's banner
  and a console's Resume say the same, `HomeFeed.resumes`, Resume until it is read), `QuickActions` (hold OK on a cover), `ManualActivity`,
  `TrailerPlayer`, `SaveArchives` (which in-game save is really different: archives by their game files, a RetroArch
  game's bare `.srm` saves by RomM's `content_hash`, one newest-first list, an archive by its quit and a bare save by
  its last write as RomM restores them, `SaveVersions.written`; `SaveVersions`, plain Java, groups them and
  decides Tidy up, which takes a bare save only as a copy of one that stays and never what RomM restores next for
  any of the game's emulators (`SaveArchives.restoredEach`, one per emulator, as the start asks it); the start screen's in-game save card is the
  list's first. The first bare save each core filed of a game may be its empty one, filed at a first quit with nothing
  saved: read once, `SaveVersions.blank`, and then neither shown nor counted for Resume; two different ones of a core
  mean Resume without a read).
- `TrailerPlayer` + `assets/trailer.html`: a game's trailer is YouTube's own player through its IFrame API (embed
  options keep YouTube's bars, end cards and annotations away), driven and read from the app (`cmd()` / `st()` by
  `evaluateJavascript`, no bridge object every frame would see). **Nothing of ours that stays is drawn over the player**: our
  controls sit beside it (`fullBox`); while it is up (`TrailerPlayer.isUp`) the corner cards hide and new ones wait
  as for a dialog (`PlayingWatch.trailer`), the party call's camera strip hides (`PartyCall.trailer`), the idle
  screen waits. Only a toast (a few seconds, lower left) may pass over it. **The player's WebView is never clipped**
  (no outline clip, no round corners, in any layout): Fire OS 6's WebView draws the video black inside a clip that
  isn't a plain rectangle. TV: a card `TV_CARD` of the screen wide, the video 16:9 with square corners `VIDEO_IN` in
  from the card's round edge, our controls under it. Under the video a line (`TrailerPlayer.Line`): Up from the
  controls focuses it (in full screen Up brings it up in room the video gives up for it, never over the picture);
  ◀ ▶ move its knob (`scrubTo`: 5 s, 30 s once held a second), the time shows the knob's, OK or Down goes there and
  plays, Back leaves it. The card's controls are searched for inside the card only (the page behind has nearer
  ones). The moment it opens, the video's own YouTube picture
  (`thumbUrl`, fetched on the Trailer press and never before: nothing is preloaded or warmed up while the page is
  browsed) fills the video's place under the WebView, which is see-through until YouTube's player draws there; it
  goes at the first played frame, and the event log says once "Trailer: playing after N ms" (the picture's and the
  player's times with it).
  In the hand: full screen, the page held sideways while it plays (`TvActivity.heldSideways`, `Device.turn`), the
  controls in the black room beside the video on a tap or a controller's press (a tap is kept from the player, so
  YouTube's own buttons never come up). While it is up no key of ours reaches the page behind it
  (`TrailerPlayer.controlKey`), and one trailer at a time. A video YouTube refuses says so in plain words
  (`errorWords`), on a TV out of full screen back in the card (the video follows its slot whenever the card is laid
  out again), with the focus on Close so OK closes it; the controls that work the video go, only Close is left. A
  slow one's "hasn't loaded yet" note goes if the video comes after all, and the focus back to Play. Nothing sends the player out of the app to YouTube (no Open
  in YouTube, no link out): a video that can't play here says so and is closed.

### Streaming (the native player)
- `StreamActivity`: the session's life: prepare, start screen, claim, connect, play, menu, quit. No picture 10 s
  after connecting is `PictureWait`'s (plain Java): frames but none shown asks for keyframes up to 30 s; sound but no
  frame is the server not sending its picture (waited out to 20 s); only nothing at all blames the network.
  It wires its parts together, each keeping its own state at its top: `StreamParty`, `StreamAway` (a phone's
  5-minute wait), `StreamMenuPanels`, `StreamIdle` ("Are you still playing?"), `StreamStats` (overlay, start log,
  summary), `StreamSavePicture`, `StreamEndCard` (the card after a game others were in), `StreamSpotWait` (the
  free-spot page and its wait). Where the game is, is `GamePhase` (plain Java, written only by its moves); whose game
  it is, is `StreamRole`. The game's own connection is a `WsSlot` (`StreamActivity.link`), as in `SeatLink`. How a
  start reads RomM's answers is `ClaimAnswer` (plain Java). Your mic and camera
  in a game are `MineControl`'s (the controller screen uses the same one).
- `StreamSession`: RomM's streaming API (claim, status, heartbeat, save-and-exit, release, states).
- `Lockout`: your own game still running on a console (the app closed during it, or another device started
  it): the busy screen's choices, the saves and quits under way that a new screen waits for, and the ends just
  over (`over`, `recent`, `transitional`) that a new claim on that console waits out instead of calling it in use.
  A device that goes back into a game, or saves and quits it from the busy screen, tells my other devices privately
  (`game-moved`, `game-ended`); only the screen holding that very claim, never a guest, heeds it (`aboutMyGame`).
  On `game-ended` it lets go with no call to RomM and the party hears the game ended (the host's card too, below).
- A start RomM answers with "busy" for a game that isn't ours is "No free spot right now" (`StreamSpotWait.none`):
  nobody and no game is named. "Wait for a free spot" asks the same start again every 10 s for up to 30 minutes while
  the page is in front (`claim` on the work thread; nothing is claimed meanwhile, so Back leaves nothing behind).
  A look that gets a spot after the waiting was stopped gives it straight back (`spotStopped`). The waiting never
  carries a memory-card answer: a card question is asked again on the start that gets the spot.
- `Reach` (plain Java words): RomM wasn't reached at all: this device is offline, or it is online and the server
  doesn't answer (then the problem page offers the connection test, and stays to come back to: `testing`). Only a
  request that got no answer at all (code 0) counts; an answer RomM gave is "RomM didn't open this game".
  The library's empty page says the same.
  That word comes only once RomM answered the save, so the screen often finds the game over first (a heartbeat's 404,
  or the picture dropping and RomM's status asked, `StreamActivity.askGameOver`): it stops reconnecting and waits
  `OWN_WORD_MS` for the word before "Session ended" (`ownGameOver`), and the word still replaces that screen. An end
  that finds the game over already (`End.overBefore`) never warns the progress may be lost.
- How a game came to be over is `GameEnd` (plain Java, one state: running, the host's end, my own end, saved on
  another device of mine): whichever way comes first (the host's frame, `game-over`, `session_ended`, a 404, a drop
  asked about, `game-ended`) moves it once, and every later way only adds what it knows (the host's word). Its
  waits are its constants (`HOST_WORD_MS`, `OWN_WORD_MS`, `ASK_ANSWER_MS`, `ASK_EVERY_MS`); a fault that ends a
  running game is saved and quit like any end (`problemPage`).
- The end of a game others were in. The host tells the room before it quits (`RoomLink.sayEnding`, frame `0x54` with
  its party, heeded only from the controller's media id), as well as the hangout's `game-over` (with the same word, so
  a guest who missed the frame still knows the host's party). A restart to let someone in says so in its word
  (`restart`): a guest hears "<host> restarts the game to let someone in", no card. A guest leaves on
  either, on the room's `session_ended`, or when RomM's list of open games and the seat, asked after a drop, say the
  game is over and nothing says it runs (`HostCheck`, plain Java; `StreamActivity.askGameOver`; its "Connection lost"
  waits for that answer, `HOST_ASK_MS`): "<host> ended the game" only on the host's app's own word (the frame or
  `game-over`; a word that says RomM had ended the host's game first, `server`, doesn't count), else "The game has ended"
  (`PlayedWith.ended`, `hostEnded`), no retries, no Reconnect, nothing to save (a guest's
  "Connection lost" offers Leave, never Save and quit). Then, and for the host after Save and quit or Quit without
  saving, `PlayedWith` (plain Java) decides the card, only once the game's picture showed here: who played (People
  only, who held a player seat, never a phone that was ever by this TV: `StreamParty.met`, `RoomLink.seatedNow`,
  `PlayedWith.seated`), Back first, "Stay together" (`stayHow`: into my party, the host's party, or a new one, unless
  one of them pressed it first and their party invite waits here, `inviteToTake`; never leaving a party) or "Join the party" for
  a guest outside the party whose game it was, "Message <name>" / "Message the group". In the party's own game its
  members get none: everyone goes back to the party screen. A corner card on a TV, a sheet upright on a phone
  (`Dlg.Builder.setCorner`), over the game's art (`StreamScreens.Launch.backdrop`); Back or 10 s with no key goes
  back to where the game was started. An end counts (`End.over`:
  `game-ended` sent, `Lockout.over` kept) only when RomM answered it, or answered 404 and its status calls the game
  over too; a 404 the status doesn't call over leaves the game running (`End.held`).
- The game's last picture for its in-game save. A game's end files a save archive at every quit, or for a RetroArch
  game with one battery save that save bare (`.srm` under the core's name, when it changed, and at a core's first quit
  of the game always), and RomM gives
  neither a picture. The host keeps the game's picture while it shows (`FrameGrab`: a PixelCopy of the game's SurfaceView, the
  game's own part, a DS or 3DS's upper screen alone, 640 px wide JPEG, on its own thread, never the video's; when the game menu opens and every 30 s;
  a device whose decoder output can't be read says why once and drops the picture it had, `FrameGrab.Kept`, so no
  save gets one from long before the end). Once this end ended the game on RomM,
  `SavePictureUpload` (a thread that outlives the screen) looks at RomM's saves for about a minute and puts the
  picture on the save the game filed (`PUT /api/saves/{id}`, `screenshotFile` named after the save) only as
  `SavePicture` (plain Java) decides: mine, this game's, filed after the claim and before this device's next claim
  of the game (`SavePictureUpload.claimed`), no picture yet, for an archive no save
  state with a picture from the same quit (Save and quit's: the game page shows the archive with it; nothing pairs a
  bare save with a state), and the game's own save files differ from every save it may have
  started with (`SaveArchives.card`; a bare save's `content_hash`;
  an archive and a bare save by the battery save's CRC-32, `SavePicture.same`; the save picked at the claim is kept
  in the claim note, so a game gone back into knows it, and one another device started gets no picture). Never a guest's, never over a picture. One
  event-log line each: "Save picture: added to ..." / "not added (...)". The game page's archive tile shows it
  (`SaveArchives.picture`). The same job, also with no picture to add, tells an open game page when RomM has filed
  what the end saved (its first answered look, the filed save if later, the picture: `SavePictureUpload.Listener`):
  RomM files the in-game save and save state a few seconds after the player is back on the page, so the page's own
  read as it comes back misses them. Tidy up keeps the copy holding the picture
  (`SaveVersions.picturedCopy`: deleting a save drops its picture, and the copies later quits file of the same save
  get none). A bare save's tile shows its own picture, never a state's, and starts the game with it (the claim's
  `save_id`) only where the console takes a picked save (`supports_save_picker`).
- `IdleWatch` (plain Java): "Are you still playing?". A game of your own that nobody touched for
  `Store.stillPlayingMinutes` (10 by default, 0 = never) asks, and `StreamActivity.stillPlaying` saves and quits it
  (the menu's own Save and quit) when nobody answers in two minutes. Input is `StreamInput.usedAt` (a press that
  went to the game: `IdleWatch.played`, so not a release, the keep-alive, a controller coming or going, or a resting
  stick's wobble) and the screen's own keys and touches. Time counts only for the host's game, in front, with
  nobody else in it. The close is told on the next screen by a dialog that stays (`PartyService.gameClosedIdle`),
  not a toast: the player was away when it happened.
- `SelkiesSocket`: the websocket client; where each connection goes is `WsRoute`'s (plain Java: TLS, port, Host,
  the home direct route tried once per route; the stream, an extra seat, the room, the hangout, the live feed). `FrameAck` (plain Java): the host's frame acks in the web client's four
  fields, sent from their own thread (`StreamActivity.ackTick`). `VideoPipe`: what each frame is and the pacing, on the
  network thread; `FrameFeed` (plain Java) the frames waiting for the decoder, `VideoDecoder` the decoder and its two
  threads, `FrameShow` the frames to the screen, `VideoStats` the counters (lock order: decoder, then feed or pace). H.264 is
  what the app asks the seat for; the pipe opens the decoder for whatever codec a keyframe's header names, `Decoders`
  choosing it and its low-latency keys). `FrameRate` (plain Java): a 30 fps game told from the frame sizes. `QueueWait`
  (plain Java) counts what smooth pacing's queue costs for the end line. `StartRate` (plain Java): the bitrate a game opens at. The network thread only
  decides on each frame and queues it; a feed thread waits for the decoder's input and a third takes its output.
  A decoder that falls behind never makes the player call frames lost at once: `DecodeGate` (plain Java) lets a frame go
  only after 6 frames of backlog have stood 250 ms (not counting what the decoder holds even while it keeps up,
  `DecoderHold`), never a keyframe, and a keyframe while behind flushes the decoder
  and starts there; `DecodePace` (plain Java) has the host ask the server for fewer frames (`DECODE_PACE`) while it
  stays behind, and takes the pace off while it decodes nothing (`StreamActivity.restPace`: away, picture hidden, the
  game ending), since it caps everyone's picture. A pace is decided and sent in one step (`VideoPipe.paceSay`): the
  1 s tick, a rest and a new size run on different threads. A `LOST_FRAME` or a keyframe acts on the encoder every viewer shares,
  so they are kept for real losses. Every decoder open at a new size after the first picture tells the screen
  (`Listener.onSize`): the picture's shape, the DS touch area and the save picture follow it.
  A socket ends once: whoever ends it first (the owner's `close`, or the reader) wins, and an owner's close never
  brings an `onClosed` after it (`SelkiesSocket.ended`). **One connection at a time:** a connection is closed when it
  is replaced, and its owner hears only the current one (`StreamActivity.current`, `SeatLink`). A new connection's
  `StreamInput` closes the old one first (`StreamInput.close`: its pending trim of extra seats never runs); an
  `ExtraSeat` connects only once the host's own connection has the server's answer (`ExtraSeat.Owner.hostAnswered`):
  the server seats whoever comes first. With no network at all (`Reach.offline`) the stream's three tries wait for it
  (up to 45 s) and start again from the first when it is back; they are spaced 1, 2, 4 s.
  `AudioEngine` + `NativeAudio` + `app/jni/arcadeaudio.c`: Opus to a low-latency output with an adaptive queue. A game
  that got AAudio's slow (shared) output because the device's one fast output was taken asks for the fast one again
  while it plays (`tryFast`, 5 s then doubling to 5 min) and moves to it; where the device gave the fast one before
  (`Store.fastSoundSeen`) the stats and a tip after the game say that restarting the device frees it. An engine that
  stops by itself (its output won't open again, 50 decoder errors in a row) says so (`died`); the screen's 1 s tick
  logs it and starts a new one, up to 5 times a game.
- `StreamInput`: controllers and phones to stream gamepad messages; packs local players onto free seats; a player keeps its seat while it plays (someone joining or leaving moves nobody). The TV remote is never a player (no seat, never listed); it moves the TV's own seat only until someone here drives player 1 (`remoteKey`, `p1Taken`, `dropFallback`).
- `StreamScreens` (loading, start screen, stats overlay; `StatsVerdict` words it, network and sound apart), `PlayMenu` (game menu: a Game tab and a Party tab in a stream; an open Party tab is drawn again when who is here changes, `StreamActivity.peopleChanged`, `StreamParty.shownAs`, the focus put back on the same row by its label, never by its place, `PlayMenu.focusSpot` / `placeAgain`). The Players panels of both game menus (stream and in-browser) are `PlayersKit`'s
  (its host says whether leaving the screen ends the game); which panel is open is its `PlayMenu.Kind`, never its title.
- `StreamParty` (phones, room, invites, adding players; on a phone a tap on a Friends-elsewhere code sends it with
  Android's share sheet, `Ui.share`, while the game waits its 5 minutes), `RoomLink` (the stream room: who is here,
  chat, seating guests; never itself among the others, `isMe`; someone back within `BACK_MS` never left nor joined, and a
  joiner's line waits a few seconds more for a real name over the server's made-up "User-402", `madeUp`; the stream server's own chat lines as a game exits,
  its "Broker", are never chat or a strip, only the event log, `fromServer`, and the phone page drops them too), `RoomMedia` (others' voices and cameras, decoded on its own thread, never the room socket's reader; a friend
  elsewhere before a phone by the TV; a tile's decoder is made on a thread of its own, never the main thread, and one that failed is made again, `TileDecode`; your own picture,
  "You", on a phone or a TV with a webcam, the smallest and last, shown only while someone else is in the game).
  The tiles' layer lies over the controller and under the loading screen (they are the game's, never over its steps).
  Where the tiles go, how big and how see-through is `CameraPlace`'s (plain Java; `RoomMedia.stacked`, `side`, `box`
  apply it and the screen moves its picture when the plan says, `RoomMedia.Host.cameras` places again). A tile never
  lies over the on-screen controller: the face's page says where a finger works it and what it draws (`TouchFace.keep`,
  from `touchpad.html` with `pad_touch.js`'s own rules), and `CameraPlace.clearOf` moves the tiles to the top-most clear
  spot, smaller, or fewer ("You" gives way first), as the phone page's `placeCams` does. Free space
  first whatever the setting: upright the room under the picture, an open Fold the gap under a wide game, a TV or a
  phone sideways the bar beside a 4:3 picture (right side). Without it the setting Others' cameras decides (`Store`,
  per device; the game menu's Party tab, the controller screen's menu): Over the game (top-right corner, at Camera
  opacity over the game, half that while the person is quiet with Fade quiet cameras on; a voice brings it back at
  once; an open mic that sends only silence is quiet, `CameraPlace.talking`), In a strip (the picture shrinks just enough for a column at the right, or a strip under it upright), Auto
  (over the game while one plays on this device, a strip from two: its controllers and phones, `StreamInput.playersHere`,
  and phones by it on seats of their own in the room, a controller-only phone or the https page,
  `RoomLink.Events.seatedHere`; placed again whenever that changes, `StreamActivity.playersChanged`). Free space and strips
  are solid. All tiles together never take more than two full-size tiles. What kind of place is decided without the
  game menu, so opening it never moves the picture. A voice is left
  unplayed only for a phone by this device's own TV, one that sent back this TV's own number (`RoomLink.scannedHere`,
  host or guest alike; a controller-only phone by a TV: any TV's number, since its TV gone back into a game keeps older
  numbers it can't know, `PadSeat.besideTv`); besides that only the
  People setting (`RoomMedia.heard`) and stepping away silence a voice. Never a phone by another TV (a controller-only
  phone by a TV leaves those to its TV), never a player on their own phone. The same "by this TV"
  (`RoomMedia.Person.here`) decides which camera tile gives way to a friend elsewhere (`RoomMedia.giveWay`).
  Each place a voice stops says why in the event log, once (`Voice:`, `Your mic:`; `MicWatch`, plain Java).
  Each voice has its own AudioTrack fed by `VoiceFeed` (plain Java): Android starts an output only once the part of
  its buffer in use is full, so that part is held at what is queued until sound comes out.
  `LocalMedia` (our mic and camera, what screens call; its work is `MicSend`, `CameraSend` and `SelfView` ("You");
  `MineControl` owns a game screen's mic, camera, "You" and Android's questions, 41 / 42 `ASK_MIC` / `ASK_CAM`;
  the switch returns at once and the
  camera's own thread opens, configures and closes the camera and starts and stops its encoder, never the main thread,
  following the latest switch, `CameraState` (plain Java: one phase, each start a `Run`; a stale callback is a
  `Run` no longer current); one camera at a time in the app: each game makes its own `LocalMedia`
  and the last one's camera closes on its own thread after its game has gone, so a new open waits until no other
  `LocalMedia` holds a camera open, opening or closing (`CameraState.gate`, at most `GATE_CAP_MS`; passing it and
  taking it are one step, and an open Android never answers lets go of it 10 s after its start; the party call's
  camera waits at the same gate while a game's camera closes). The mic says when it fails (`Sink.micStopped`):
  reads that keep failing (`MicWatch.failed`) reopen it once, then it goes off where you see it, and a failed start
  is saved as off. The camera is on
  by its pictures: the others are told it is on (`Sink.state`), "You" shows (`Sink.selfChanged`, `canPreview`) and it
  counts as having run only from the first encoded picture of a start, never at configure (switched off and on before its thread closed it, the start goes on and its thread says "on" again, `CameraState.onAgain`); no picture within 4 s of
  the capture, or none for 3 s, is a failure (`CameraState.picture`, checked with the encoder's drain, the turn's path
  too). A camera that fails opens once more, once Android says that camera is free again (`awaitFree`: after a camera
  service crash that takes seconds; at most `AVAILABLE_CAP_MS`, then tried all the same), and failing again goes off where
  you see it, `Sink.camStopped`, a failed start only when it never ran since switched on. The switch itself shows what
  the player chose, so a camera that is about to start can always be switched off. On a phone or tablet the camera goes through `CameraTurn` (`CameraTurn.use`; on for
  everyone, `CHECKED`), which turns it upright on the graphics chip with `CameraFrame`'s plain geometry and draws "You"
  too; on a TV (a USB webcam), the camera draws "You" beside the encoder's picture, turned and mirrored by
  `CameraFrame.selfView`, into a texture of its own that is part of the capture for the camera's whole life
  (`SelfTexture`): "You" coming or going only moves that texture in or out of a view, never makes the capture again;
  never sent, `selfPicture`. A phone's plain camera, were the turn switched off, shows no "You": it sends you
  sideways, `canPreview`). Whether your mic and camera start on is `MediaStart`'s (plain
  Java) with the choice in `Store`: a TV off until turned on; a phone or tablet on until the person turns one off (one
  state for games, the controller screen and the party's call; Android asked once as a game or party starts, a refusal
  kept as off; a failed start is not a choice), a phone's mic by the TV off until turned on there (a choice of its own); one notice a game or party.
  Nothing starts while the player has stepped away: a room that comes in meanwhile starts mic and camera, and plays
  friends' voices, only once they are back (`mineWaits`, in the game screen and `PadActivity`).
  Where a game's chat line goes is `GameChat`'s (plain Java): on a phone the game's room even alone, as the mic does.
  `ExtraSeat` (a seat of its own for each extra local player; its stream connection is a `SeatLink`, as a phone
  controller's `PadSeat` is), `StationApi` (the stream server's session API; the seat message's slot, `slots`), `SetupTips`.

### Playing together
- `PlayingWatch` (who is playing; the corner card), `Presence` (RomM activity, notifications, live socket).
- `Hangout` (a RomM netplay room used as the message bus between devices), `Kinds` (every message kind it carries, one
  row each: room or private, waits or not, who may send it), `Messages`.
- `Party`, `PartyActivity`, `PartyService` (keeps a party alive in the background; on a phone or tablet it also
  holds the running game, "Playing <game>", so it can wait while the player steps away; or the controller screen's
  seat, whose notification brings back `PadActivity`; the screen that held last owns it, `KeeperOwner`, and only
  that screen counts away, back or lets go), `PartyCall` +
  `assets/call.html` (voice and video between games). The party's hooks into a running game have one owner, the
  game screen that set them (`Party.gameScreenIn` / `gameScreenOut`): a screen that finishes late never clears the
  next one's.
- `TogetherActivity`, `TogetherData`, `TogetherUi`, `JoinActivity` (join with a link; on a phone a Paste link button
  instead of the code to scan, and the field filled from a shared link).
- `InviteLinks` (plain Java): a friend's invite link found in any text (a player link with any station path, or the
  phone page's form given back as a player link; never a TV's controller code with tv=). The form also names its
  console (its g=, kept in the player link made from it as `console=`, `InviteLinks.console`; the stream server reads
  only `invite=`): the guest's controller face and picture shape (`StreamActivity.consoleSlug`); a stream server's own
  player link names none, so Default. `LinkActivity`: an invite
  link shared to the app or tapped in another app goes to `JoinActivity` (Join stays one tap). Off in the manifest
  and switched on by `ArcadeApp` in the hand only, so a TV never offers it. Android 12+ never opens an unchecked web
  link in an app by itself: there Share and Paste are the ways in.
- `ChatStore` (a phone's chat history: messages and party lines, one file per server and person signed in, kept 30
  days; `Hangout.deliver` is where every incoming message is kept) and `ChatLog` (its limits and unread count, plain
  Java). `TogetherData`'s inbox stays as it is (the last day's invites and messages for Play together). Nothing on a TV.
- `ChatActivity` (a phone's chat screen; `ChatStore`'s conversations, one per person and per party, with unread
  counts): upright the list, then a conversation (Back to the list); wide the list beside the conversation. A person's
  line goes through the hangout when they are on, else waits (`Outbox`); a party's through `Party.say`. While a
  conversation is open its messages show there (its `Hangout` listener comes first, and what waited is taken off the
  waiting list), so no corner card or notification for them. On a phone Play together's Messages card, Reply / Message,
  the message and party-line corner cards and a message or party notification open it; a TV keeps the dialogs
  (`Messages`) and never opens it.
- `Notify` (a phone's Android notifications: what waits in `Hangout`'s waiting list while none of our screens is
  visible, party lines, "Sam started ...", the party's end; channels Messages, Game invites, Party news and chat, Asks to join your game).
  Every notification carries who it was for (`ChatStore.who`); a profile or server switch clears them. A tap goes
  through `NotifyOpen`, a see-through screen that never stops a running game (with one alive it only brings it
  forward); so does a Join button (never a broadcast: Android 12+ won't start a screen from one). Join buttons go
  while a game runs. A Reply typed in a notification goes to `NotifyReceiver`, which sends it through the hangout
  itself (`Hangout.send`, not `Messages.send`, so the TV's send path stays as it is). `PartyService`'s ongoing
  notification is separate. While a phone's game waits for its player (the 5-minute wait), "can I join?" is a
  notification on its own channel (Asks to join your game) with Allow (through `NotifyOpen`: the game comes forward and
  lets them in, `StreamActivity.onNewIntent`) and Not now (`NotifyReceiver`, answered by the game). Nothing on a TV.
- `Outbox` + `OutboxQueue` (plain Java): on a phone, a message to someone who isn't on waits (a day at most, 20 a
  person, per server and person signed in) and goes 2 s after they say "here" in the hangout. A TV still says the
  person closed Yosemite Arcade.

### Players, controllers and phones
- **The TV remote is never a player.** It works menus (the app's screens, the game menu, RetroArch's menu) and holds
  no seat; no screen lists it as a player or counts it. The first controller or phone here is player 1, so "Add player
  N" is the seat the joiner gets. With nobody here a TV's game screen says so with the phone code in the bottom right
  (`StreamActivity.nobodyNote`, `PageNotes.nobody`, `Overlays.nobodyCard`; it steps aside while a corner card is
  up in that corner, `PlayingWatch.cardsOn` / `Corner`) and the
  remote's D-pad and OK quietly move the TV's own seat until anyone plays. A phone or tablet's own touch controls are
  a player ("You · this phone"); they are not the remote.
- `PadBridge`: controllers to a standard gamepad state, four sticky seats, per-controller options. Player 1 first: the first controller or phone takes player 1 while nobody has it and no switched-on controller remembered there can take it back (`keptForController`); after that seats are sticky.
  A phone is seated by one rule wherever it is, the lobby between games, a stream, an in-browser game (`Seats.pick`):
  the seat kept for it on Players & controllers, player 1, its own seat from before, the first free, each only where no
  switched-on controller is remembered; then any free seat. "Switched on" is one check, `Seats.controllersOn`
  (Debug mode's fake pads count). `Buttons`: the standard buttons' one table (Android's key, label, a menu's key).
  Rumble for a controller's motor goes through `RumbleGate` (plain Java): at most one start every 80 ms per seat, a
  start that changes nothing left out, a stop at once (a game may send rumble many times a frame).
- `Seats`: who holds players 1-4 before a game (this TV's controllers and phones, and the party's seat order).
  Play together's "On this TV" card and the seat cards of Players & controllers read it; in a game the truth is
  `StreamParty.whoIsHere`.
- `Covers`: how game covers are shaped (the Cover shape setting): a row tile or page cover as wide as its art,
  a console's grid in that console's box shape, or equal tiles with the art whole (`Library.cover`).
  `CoverStandIn`: the one stand-in for a game's cover when it has none or it fails to load, put in by `Covers.into` / `same`
  (and as a Drawable on the start screens, the quick menu and the in-browser game menu); never while a cover is still
  being asked for (`TogetherData.lookedUp`); its words sit above the marks at the cover's foot.
- `Pairing`: pairs a Bluetooth controller inside the app (Android 12+; a dialog, so a running stream keeps
  running). Older Android gets the TV's own Bluetooth settings.
  `PadNotice`, `ControllerTestActivity`, `SettingsPlayers`.
- `Phones` (one phone page for the whole app; lobby between games), `PhoneHub` (LAN http + websocket; its words both
  ways are `LanWords`, plain Java, which `PadLan` speaks as a phone; seating, freeing and moving a phone take one lock,
  and a move between games asks the host first, `Host.seatsMovable`), `Ui.callAndWait` (a phone's seat asked of the main thread),
  `PagePhones` (phones in in-browser games), `Lan` (shared LAN-page pieces).
- `assets/phone.html` and `pad_<Family>.html/json`, `pad_index.json` (touch pads per console; generated). On its
  https copy one set of camera tiles moves between Talk and the controller, where it is a strip in a part of the
  face no touch reaches (`placeCams`, `PadTouch.at`) and only pictures that come in show. Its toasts take no touch, and
  over the controller sideways go where its notes go, clear of every control (`placeToast`, `placeNote`).
- `assets/pad_touch.js`: the touch rules for a controller face, one copy, used by `phone.html` and by `touchpad.html`
  (the controller on the app's own game screen on a phone or tablet). `pad_<Family>_tall.html/json`: the upright faces
  (generated by `design/pads/tall/gen_tall.py`; same touch-map format plus `w`, `h` and a `side` per control).
- `TouchFace`: a console's face on a phone or tablet's own screen (`touchpad.html` in a WebView, its bridge, the face's
  sizes); where the presses go is its owner's (`TouchFace.Sink`). `touchpad.html`'s `solid` option
  draws the sideways face whole under a bar strip (a screen that is only the controller); `hide: false` drops Hide
  (it is on the bar only sideways over the game; upright it is in the game menu's Controller panel).
  The page's bar is told what to show apart from the face (`TouchFace.bar` / `TP.bar`: the player, the time, Chat
  with its count, Mic, Camera, Touch, "the game menu is open"); the owner asks every second and on changes, the page
  hears only of differences. It is quiet on purpose: Menu, then one pill for Chat, Mic, Camera and Touch, each shown
  only when there is someone or something there. The bar's player is a chip in its seat colour (`TouchFace.player`):
  "Player 1", "P1" when the bar is tight; then the time gives way, then the player; the buttons never give way.
  Chat upright is a sheet in the face's place (`TouchFace.chatSheet`): its quick pad is as tall as the keyboard
  (`Store.padKeyboard`, learned when it first shows), which slides over it, so nothing moves when typing starts (the
  window is `SOFT_INPUT_ADJUST_NOTHING` on Android 11+). Sideways it is a panel that ends above the keyboard
  (`TouchFace.keyboardOver`). Comfort, per device: `Store.padLift` (the upright face higher), `padBuzz` (a press's
  buzz), `padSee` (how see-through sideways).
- `StreamTouchPad`: on a phone or tablet, the game's controller on screen (a `TouchFace`; one more phone player for
  `StreamInput`), and the picture's shape upright (`shape()`). Upright and, on a near-square window (an open Fold),
  either way up (`stacked()`) the picture sits at the top, right below the camera cut-out (`StreamActivity.topInset`),
  as wide as the screen (`StreamTouchPad.place`); the face sits at the bottom; others' cameras (`CameraPlace.stacked`)
  take the room between, black without any. Where that room is too thin for a tile (an open Fold, where the full-width
  picture and the controller fill the screen between them; a tablet while its menu fills the room) Others' cameras
  decides: the top-right corner over the picture, or a strip under a picture made just smaller for it; nothing else
  changes the controller's size. The bar's chat upright is a sheet in the controller's place and the empty room above
  it, up to the picture's foot (`StreamTouchPad.sheet`, `TouchFace.chatSheet`): the picture never moves for it, and only
  where even its least doesn't fit under the picture does it reach over the picture's foot. Others' cameras wait in
  the corner meanwhile rather than lie over it (`StreamTouchPad.taken`). While the upright game menu is open the pad's
  layer is the bar alone, standing on the menu's sheet (`barOnly`; `StreamActivity.menuHeight` leaves it its room): the
  page keeps the face's places meanwhile, so neither the picture nor the cameras move. With the controller hidden, a
  tap anywhere on the game brings it back (`StreamActivity.tapOnGame`); Back, or a tap on the game, closes an open
  chat (`TouchFace.chatOpen`, `closeChat`) before anything else. The face's size comes from the window alone (`TouchFace.stackedScale`: never a
  "tablet" setting): as on a phone of that width at most (`TouchFace.MAX`); on a window `TouchFace.PHONE_DP` wide or
  smaller where that would leave the picture narrower than the screen: on a phone down to `TouchFace.PHONE_GIVE` of
  its size, on a window `TouchFace.PHONE_DP` wide or more (an open Fold, a tablet) down to `TouchFace.MIN`; only past
  that does the picture give way (a 16:9 phone with a tall face). `touchpad.html` fits the face to the height it is
  given; where each hand's pieces sit across the width is the player's Spread (`PadTouch.place` in `pad_touch.js`,
  one rule for every face and every page: skill `arcade-pads`). Sideways over the picture the bar folds into a
  purple line after a few seconds (`touchpad.html` `fold`). The picture never moves or changes size for the menu
  (`StreamTouchPad.under`: it keeps the controller's room under it; with the controller hidden, none, and the menu
  lies over the picture's foot where that reaches so far). Hide keeps it at the top, larger where the controller was
  at `TouchFace.MIN` and the picture had given way (a DS shows both screens). Sideways on a phone the
  picture is in the middle (`StreamTouchPad.middle`) and the face lies see-through over it; the page hears the
  picture's shape (`pic`, `StreamTouchPad.sideways`) and keeps each hand to the bar beside it as far as Spread allows
  (`pad_touch.js` `offPicture`); the shoulder buttons hug the top corners and Select / Start the bottom ones,
  in the bars where they fit (`tuck`). Half folded on its side
  like a laptop (`Hinge`: Android 11+'s hinge-angle sensor and the rotation, listened to only while the game screen is
  in front), the controller takes the half below the fold, its face at the bottom, the picture at the top above it.
  DS and 3DS, as host: the bar's Touch (off by default, `Store.gameTouch` per family) shows both screens upright too
  and lays a see-through zone over the lower screen on the picture (`touchScreen()`, placed on every placing of the
  picture); a finger there is the seat's absolute mouse at that point (`desk()`, `StreamInput.pointerAt`).
- Controller only (a phone as the controller in a game on a TV, no picture): `PadLink` reads the TV's code or a pasted
  link (the TV's https phone-page code, a plain player link, or the TV's own Wi-Fi page). `PadSeat` takes a player
  seat of its own on the stream server with it, as the phone page does (`StationApi.seat`; the room, and the stream
  socket for this seat's gamepad only). `QrScanner` reads the TV's code with the back camera (Camera2 into zxing, the
  library that already draws the app's codes) or takes a pasted link; only a code `PadLink` reads is handed on, and the
  camera is closed first (so the front camera is free for `LocalMedia`). Its owner passes on resume / pause and the
  camera question's answer (request 44).
  `PadActivity` is the screen: a plain `Activity` like the game screen (no idle screen, no corner card), closed at once
  on a TV. It turns with the phone (`Device.Turning`) and counts design px from the long side (`Device.LongSide`), so
  its header is one size either way and its menu is a sheet upright. Upright: a header (the game, whose device, the
  player number), friends' cameras (`RoomMedia`), then the face (`TouchFace`) at the bottom; sideways the face fills the
  screen (`solid`), with the camera tiles above it in its free space, never on a control (`CameraPlace.clearOf`). `PadRoute` (plain Java) sends buttons and the left stick to the TV while the TV says its menu is
  open (only for a code with the TV's number), Home to the TV's menu (else this screen's menu). Back opens the menu;
  Leave is asked. Leaving the app keeps the seat 5 minutes (`PartyService.holdGame(..., PadActivity.class)`, the game
  keeper), then gives it back. Debug hook: `HomeActivity --es padlink '<code>'`.
  The screen drives a `PadConn`: `PadSeat`, or `PadLan` for the TV's local code (the party card, Settings › Use a
  phone, a TV that is a guest in a friend's game): one of the TV's own phones through `PhoneHub`, as the phone page's
  LAN mode is (`info` first, so the TV's Join-with-a-link page is refused; then `hello`, `slot`, `wait` between games
  with the number kept, `game` and the new console's face). The TV's own menu takes its presses there by itself; no
  room, so no mic, camera or friends' voices on that route. Neither route changes anything on the TV.
  Offered on a phone or tablet only: Play together › People › "Use this phone as a controller" (the scanner),
  and Join with a link, which sends a TV's own code (`PadLink.controllerCode`: with the TV's number, or its Wi-Fi
  page) to `PadActivity`; a friend's link, also the phone page's form without a TV's number, still joins with the
  picture.
- Messages and notices on a phone's game screen and controller screen (`StreamActivity`, `PadActivity`, each a
  `PhoneNotes.Owner`) never lie over the controller, its bar or the keyboard: one at a time in a see-through strip of a
  line, two for long words (`PhoneNotes`), in free room the screen names (`slot()`): upright just above the bar, under
  the picture (above a DS's touch zone; others' camera tiles leave its band while they still fit at `CameraPlace.MIN`,
  `PhoneNotes.band`); sideways at the top, beside the bar (placed again whenever the page says where
  the bar ends, `TouchFace.Sink.barMoved`; nothing until it has) and left of others' camera tiles
  (`RoomMedia.leftOfTiles`, `NoteQueue.across`). Every way in leads there: `Overlays.notice` and any toast
  (`Toasts.place` hands it on while no pop-up is up), the game's chat lines (`StreamActivity.lineIn`, from the room and
  from phones on the TV's Wi-Fi) and its message and party cards (`StreamActivity.card`; the TV keeps its corner cards,
  `PlayingWatch.gameCard`). `NoteQueue` (plain Java, unit-tested) decides: a line someone says goes before any notice
  and cuts one short; lines never cut each other; a line is in one conversation (the party's chat or the game's own,
  `NoteQueue.PARTY` / `GAME`), and the open chat takes into its list only the one it lists (`Host.chatConv`, as
  `StreamActivity.chatLines`): any other line waits for it to close, and its strip's tap opens the game menu's Party tab,
  where it is answered. Notices are kept about 4 s and go when they waited too long, except one that must be seen
  (someone asking to join, a notice said once: `keep`), which shows up to 12 s, comes back after a line that cut it and
  never grows old; long words show longer (`readMs`). A notice about something that changes (the seat a guest holds)
  is said only as it stands now: a newer one of its kind replaces the one waiting or up (`NoteQueue.notice(..., kind)`);
  a guest's "You're watching" waits `SEAT_WAIT_MS` for the seat the host's app gives after every connect, and a seat
  already said isn't said again after a reconnect (`StreamActivity.seatNotice`). Each line of the conversation the chat lists counts on the bar's
  Chat (`TouchFace.unread`, `TP.unread`; a bar that comes up as the game starts gets the count so far) until the chat
  opens on it (the bar's Chat, a tap on the strip) or the menu's Party tab shows it. The strip takes a tap only when it
  has something to open (a line: its conversation; someone asking to join: the Party tab); otherwise a finger goes
  through it.
- Home (button 16) is on no touch face: each page's bar has Menu instead (the app's bar; the phone page's while it
  plays on a TV, sending button 16 / room frame `0x52`), which opens that TV's game menu
  (`StreamActivity.homePressed`). It never goes to the seat as Guide (`StreamInput.externalInput` drops it) and does
  nothing in in-browser games. A real controller's Home is not touched by this.

### Sign-in and profiles
- `Auth`, `SignInActivity`, `PasswordSignIn`, `PhoneLogin`, `Profiles`, `ProfilesActivity`.
  Every change of who is signed in is one `Auth.replace(server, SignIn)` (a code or password sign-in, sign-out, a
  profile switch or add, removing or re-pointing a server); it clears and writes only that server's origins
  (`Auth.origins`), never another server's. `Profiles` writes under the same lock and checks the `Auth.Stamp` it
  asked RomM with (`Profiles.become`: active profile, settings and sign-in in one step). A username and password
  sign in one way, `PasswordSignIn` (the sign-in screen, typed or from a phone, and the phone page `PhoneLogin`
  serves beside RomM's login page in the website view). A sign-in made on one address is shared to the other from where it was made (`Auth.shareBoth(s, first)`;
  else from the address reached last, `Library.reachedOn`). "Add someone" keeps who it started from in the profiles
  (`addingFrom`); an add that never finished is undone at the next start (`Profiles.finishAdding`).
- `Romm` (server probe, address normalising, fingerprint), `Discovery`, `ServersActivity`. An address is its origin:
  `Romm.clean` drops any path (RomM lives at its address's root); `Romm.origin` is its one spelling (lower case, no
  default port); `Romm.hostOf` reads a host `java.net.URI` won't (`my_nas`), for `origin` and `host` alike.
- `ServerForm` (adding a server, one way for the first-run screen and Settings' Add a server): `check` each typed
  address, `decide` (two servers: refused; neither answers: refused; one is enough, the other saved as typed;
  already saved: used; the same RomM by its mark: asked), `merge` / `create`, and the dialogs.

### RomM in a WebView (in-browser games and the full website)
- `MainActivity`: the WebView host (the view, keys, notes), with `PageLife` (the page's state), `PageChange` (what a
  page move meant), `PageRoutes`, `PageSite`, `PageBridge`, `PageGameMenu` and `PageQuickMenu` (the game menu and the Yosemite Arcade menu: both PlayMenus, the one menu system over the website; `PlayMenu.home` names the sidebar in a panel's crumb), `PagePhoneSignIn`, `PageBanner`, `PageKeys` (the remote's OK held, Back held or
  pressed, Menu, a controller's A/B in its menus), `PageNotes` (hint, badge, nobody card). RomM's
  router is found in one place (tv.js `__arcadeRoute`); tv.js and padshim.js log "Page layer: ..." when something they
  rely on in RomM is missing.
- `assets/tv.js` (page layer on the server's origins) and `assets/padshim.js` (virtual gamepads in every frame;
  nothing else: RomM's web stream player isn't used, so the app has no controls, stats or settings for it).
  The `ArcadeTV` bridge hears every frame, but only `hello` is taken from a frame that isn't on one of the server's
  own addresses (`PageSite.ours`: one list, `Auth.origins`, the address in use and the probe's; scheme, host and
  port, never the host name alone; the bridge's kinds and who may send each are one table, `PageBridge`); game sound, a typed
  password and `tv.js` itself go only to those pages; the website gets no permission and no third-party cookies.
  `DebugLog.add` cuts every `token=` / `code=` / `ticket=` value from a log line.
  After an in-browser game the shared page process is ended only on a TV with no party and no trailer up
  (`mayEndPageProcess`); otherwise only the website's own view goes.
- `PageAudio` (native sound for in-browser games), `BackgroundMusic`, `Overlays`, `HomeData`.
- `CoreCache`: the app's copy of EmulatorJS's emulator cores (`.../cores/*.data` from cdn.emulatorjs.org or the
  server's own EmulatorJS copy), because an http page has no Cache API. Emulator code only, never a game; off with
  the picture cache, cleared by its Clear. Kept per scheme (home http and away https never share a copy), never a
  CDN core fetched over plain http, and only whole: a core sent with no length is kept only when its own format
  says it is complete (`CoreCache.whole`: a 7z's start header, a wasm's sections).

### Shared look and pieces
- Background work runs on `Work`'s pools (NET, FEED, PICS, SOON, SLOW, DISK); work that keeps its order uses a
  `Work.lane`. The stream's real-time threads (video, sound, camera, frame acks, socket readers) stay their own.
  A screen is told about a change through `Listeners` (it adds and removes its own); a hook with one owner says so
  (`Party.gameScreenIn` / `gameScreenOut`, `PartyService.holdGame` / `dropGame`, `PlayingWatch`). `Ui.alive` is the
  one "still there" check for late work (the game screen's end path, which runs in onDestroy, keeps its own).
- `Device` (TV or phone / tablet, the window's size, full screen on hand-held; the device's name in player text:
  `here` / `hereCap` / `kind`, never "this TV" written out).
- `Look` (tokens; `form`, `edge`, `dw`, `grid`, `text` for the upright form; `anchor` / `restore` to keep a
  page's place over a turn), `Ui`, `Dlg` (pop-ups; a window of their own), `Toasts` (on a `PhoneNotes.Owner`
  screen it hands the words to that screen's strip), `Icons`, `UiSounds`, `Sounds`,
  `IdleScreen`, `SettingsKit` (the Settings screens' cards and rows: `tog`, `link`, `choice` / `choiceUnder` for a
  setting with a few choices, `switchLink` for a switch whose OK opens a dialog, `fixedRow`, `lined`, `lineUp` /
  `follows` for a control after its words; a keyed row is remembered for the rebuild), `ToolsUi`, `ImageCache`.

### Settings and tools
- `ArcadeApp`: the process's first class. While Debug mode is on it has Android log network calls on the main
  thread, unclosed streams and leaked screens (`adb logcat -s StrictMode`); log only, off otherwise.
- `SettingsActivity` is the frame (rail, keys, focus, rebuilding a section from what is stored); each section is a
  page of its own, a plain class made once per screen: `SettingsServer`, `SettingsHome`, `SettingsPlayers`,
  `SettingsStreaming`, `SettingsWeb`, `SettingsAbout` (`SettingsPage`). A page builds its rows with `SettingsKit`, never
  by hand. `ServerCheck`: the server in use's check the server card, the Connection card and the footer show.
  `NetState`: the device's network read once, and the one ladder for a Wi-Fi signal and band (Settings, the connection
  test, the setup tips).
- `DeviceCheckActivity` (This TV), `ConnectionTestActivity`, `DebugActivity`, `DebugLog`
  (the event log), `Updates` (GitHub releases, verified before install; `Updates.newer` is "an update is known"),
  `UpdateFlow` (the one download and the hand-over to the installer: it outlives the screen that started it and tells
  the Settings screen in front). A store's copy
  (`build.ps1 -Store`: the manifest without `REQUEST_INSTALL_PACKAGES`) never checks or installs: every update
  screen and chip asks `Updates.own` first. One source tree; the manifest line is the only difference.

## Where to read more

- Stream protocol and RomM's streaming API as the app uses them: `docs/stream-protocol.md`.
- RomM API facts the app depends on: `docs/romm-api.md`.
- How-to and paid-for traps: the skills in `.claude/skills/`.
