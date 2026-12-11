# Architecture

Yosemite Arcade is an Android TV / Google TV / Fire TV client for a [RomM](https://github.com/rommapp/romm)
server. Native 10-foot screens on RomM's API, its own low-latency stream player, and a WebView kept only for
in-browser (EmulatorJS) games and RomM's full website. Gradle-free Java: `build.ps1` / `build.sh` run
aapt2, javac, d8, zipalign and apksigner directly.

Sources: `app/java/com/yosemite/arcade/` (one flat package), page layers in `app/assets/`, native sound in
`app/jni/arcadeaudio.c`. A class's own header says how it behaves; this page holds the rules that cut across
classes and a map of where things are. Tests named below are in `tests/unit/`.

## The rules that cut across everything

These are the invariants. A change that breaks one is wrong even when it works.

1. **Streaming-only.** Nothing is downloaded to the TV; games, saves and states live on the server and go
   through RomM's own API and behaviour.
2. **One HTTP client for signed-in calls.** Every RomM call that carries a sign-in goes through `RommApi`;
   `Auth.apply` adds the sign-in (cookies, CSRF header, bearer token) and only to that server's own origins: home,
   away, and the one `Library` reached after one of them redirected (same host, http -> https), compared in one
   spelling (`Romm.origin`, also for "already saved", `Store.byAddress`). The few plain calls to RomM outside it
   carry no sign-in: the heartbeat probes (`Romm.probe`, `ServerForm`, `HomeActivity`'s console count,
   `ConnectionTestActivity`'s timing and speed test), the phone page's check (`StreamParty.phonePageAt`),
   `CoreCache`'s emulator cores, and `PasswordSignIn`'s login exchange, which is what makes a sign-in.
   Every signed-in device holds its own token, the web sign-in's person's (`Auth.ensureToken`). Who is signed in on
   the device for a server is one value, `Auth.SignIn`, with one writer, `Auth.replace`; an answer about a sign-in
   is filed only while its `Auth.Stamp` still holds, under the one lock `Auth.WHO`. The cookie path mends its own
   CSRF pair (`RommApi.keepCsrf` / `freshCsrf`). A refusal is told apart by `RommApi.Reply`: `signedOut()` (401),
   `csrf()`, `forbidden()` (any other 403). A list of games goes out without the extras its screen doesn't read
   (`RommApi.lean`; a caller that reads providers' raw data says so with `RommApi.withProviders`). Never build any
   of this a second time. Checks: `ASignInIsOneServersOwnAndChangesWhole`,
   `TheSignInTokenGoesToEveryAddressOfItsServer`, `ARefusalSaysWhyItWasRefused`,
   `AGameListAsksOnlyForWhatItsScreenReads`.
3. **One address decision.** `Library.choose(server)` is the home-or-away ladder; `Library.streamIntent` is the
   one place a stream route is worked out, and `WsRoute` the one place a websocket's. Don't work either out a
   second time. Check: `AWebsocketAddressIsWorkedOutOnce`.
4. **Old Android is real.** `minSdk` is 24 (Android 7.0) and a Fire TV on Android 7.1 (API 25) is in use. Anything
   newer than API 24 sits behind an `SDK_INT` check. `tests/api24.ps1` enforces this on commit.
5. **The version lives in two places** that move together: `app/AndroidManifest.xml` (`versionCode`,
   `versionName`) and `BuildInfo.VERSION`. A `versionCode` is never reused. `tests/version.ps1` checks it on commit.
6. **The signing key never changes.** A different key means every installed copy must be uninstalled.
7. **No network on the main thread,** and anything that writes to a socket from several places goes through
   one sender thread (`SelkiesSocket`) or one writer per phone with a short queue (`PhoneHub`: a phone that stops reading is closed, the others never wait). Nor files listed or deleted (`MainActivity.keepCores`: `Work.DISK`),
   nor a camera's encoder polled (`CameraSend` takes its pictures by the encoder's own callback).
8. **A save is never thrown away by a retry.** A save-and-exit that got no answer or a server error (5xx) is
   asked again; it is never followed by a release. Only a real refusal (4xx), or RomM saying it saved but did
   not free the console, is. `StreamSession.end` is the one place this is decided. Back during a claim
   releases the console. Check: `AServerErrorIsNotARefusedSave`.
9. **RomM publishes stream activity itself.** The app never reports a stream as "playing"; it only controls
   whether in-browser play is shared.
10. **Guests send guest messages only.** A joined player, or one in from a friend's invite link, never sends the
    host-only stream messages (`CLIENT_FRAME_ACK`, `LOST_FRAME`, `DECODE_PACE`, the picture size: SETTINGS'
    `initialClientWidth` / `Height` and `r,`, the absolute mouse `m,`) and only uses the gamepad indexes of the seats it
    was given. It never gives or takes a slot itself: for one more it asks the host (`RoomLink.askSeat`, below). In
    `StreamActivity` that is one question, `guest()`, which asks `StreamRole`. Checks:
    `NoPadGoesOutBeforeOurSeatIsKnown`, `AGamesPhaseMovesOnlyThroughItsMoves`.
11. **Private things are sent privately.** Every hangout kind has one row in `Kinds`: whether it may come through
    the room, whether it waits for a screen, who may send it, and whether its `host` is its sender. Only a
    newcomer's first `here` is broadcast; beacons, `party-open`, `party-closed` and `game-over` go to each
    connection privately (`Hangout.sendEach`); messages, invites and party state go to named connections.
    Receiving follows the same rule: a kind not in `Kinds` is dropped, a non-room kind that arrives as a broadcast is
    dropped, and every message counts under the name RomM lists for its sender's connection, never one written in
    it (`Hangout.senderName`; a broadcast from a connection RomM doesn't list is dropped, a `here` waits for the
    list). `Party.message` checks each party kind's sender once (`Kinds.partySenderOk`); an invite-only party takes
    only people on the host's invited list (`Party.allow`, `mayJoin`) and refuses the rest (`party-refused`).
    A person can be on several devices: a party knows its people by connection (`Party.at`, `hostKey`), so what a
    device outside the party answers never counts for the one inside, and it trusts one connection per person
    once known (another under the same name takes over only when the known one is gone, `Party.takesOver`; real
    proof waits on RomM, romm#5850). Checks: `EachMessageKindHasOneRule`, `OnlyHereGoesToEveryone`,
    `APartyTrustsOneConnectionPerPerson`.
12. **Changing who you are asks first, and one place does it.** Profile switch, sign-out, sign-in as someone
    else, server switch and reset all go through `Party.askFirst`, because they end or leave a running party.
    `Who.server(...)` makes a server the one in use and `Who.person(...)` marks another person (or nobody) on it.
    Both forget what the app keeps in memory by game id, person or server (`Who.forgetKept`) and move the hangout;
    a server switch also puts the person's own settings back with their profile on the server left
    (`Profiles.serverChanged`), and a person change closes RomM's live feed. Nothing else calls `Store.setActive` or
    `Hangout.server` / `whoChanged`. A new cache keyed by game id or by person is added to `forgetKept`; one filled
    by a request drops an answer that lands after a `forgetKept` (a generation, as `LibraryFeed` does). Only a profile
    switch and Reset start a new process (`Profiles.restart`; Reset itself is `Profiles.reset`).
    **Where a setting lives is in `Prefs`**: every preferences file (Reset empties each one), a person's own keys
    with their type (`Prefs.PERSON`, swapped with the profile), and the keys kept under a server's id (removing the
    server takes them). A new file, per-person setting or per-server key is added there. Check:
    `EachSettingHasOneOwner`.
13. **One look.** Colours, sizes and type come from `Look`; sizes are design pixels at 1920 wide, scaled
    (`Look.k`, from `Device.width`); Android's own dp (`Look.dp`) only for what lies over a web page, the game or the
    camera. The accent family (`Look.applyAccent`) is read from `Look` where it is used, never copied into a static. Only a TV is 1080 design px tall: a page takes the height there is, and layout
    never reads the display's own size (`Device.width` / `Device.height` instead). A screen that turns with the
    phone has a design pixel of fixed size on the glass (`Device.kFor`: density x `Device.HAND_DP`) and one of two
    forms (`Look.form`): NARROW upright on a phone, and on a window tall as well as wide (an open Fold, a tablet
    upright: `Device.formFor(width, height)`, at least `TALL_FROM` high and under `FULL_WIDTH` across); WIDE
    otherwise (1920 design px scaled to the window), which a TV always is and a phone held sideways keeps. A dialog
    goes by its width alone (`formFor(width)`): a sheet on a phone, a card on a Fold. The game screen and
    `PadActivity` count design px from the long side (`Device.unitWidth`), so what is drawn over the game keeps its
    sideways size.
    Upright on a phone a TV size is never shown as it is: text has a floor (`Device.handText`: 24 design px for the
    smallest, 28 for body, nothing shrinks; `Look.text`); every control is at least `Look.HAND_N` (80) high, the
    floor `LibraryUi.hand` applies (chips, icon buttons, menu rows, choice pills, dialog rows and buttons);
    `Look.TAP_N` (88) is the larger tap size of the few controls a screen has one of, at its edges and in its bars (the
    Back bar's arrow, the typing bars and fields, the bottom tabs, a game page's heart); the two differ on purpose (many
    80s fit a list, see `Look`); the side margin is `Look.edge` (40); a screen's main button is 96, and
    a choice pill takes the card's width (`LibraryUi.fill`). Every grid and line of tiles is counted by
    `Device.grid` from a few tile families (`Device.COVER`, `WIDE_COVER`, `CARD`, `WIDE_CARD`): the tiles share the
    line and never overlap, and a grid by finger (`BrowseUi.AutoGrid.fill`) has its owner build its cells at the
    width it worked out; never a TV tile's width as the narrowest a phone allows. Buttons that belong together share
    one line (`LibraryUi.buttonUnder`, `stackButton`, `roundButton`). A new control goes through these, never a bare
    TV height.
    One primary (purple) action per screen; green means live people; red means something is lost; focus is a white
    ring.
    **A TV keeps to its safe area.** Many TVs zoom the picture (overscan) and cut its edges, so on a TV everything that
    must be seen or pressed stays `Look.SAFE_X` (40 by default) design px from the sides and `Look.SAFE_Y` (32) from the
    top and bottom (the player can move the line for their TV: Settings › Streaming & picture › Screen edges,
    `ScreenEdgesActivity`; the values in force, and the hints bar's height that follows them, are set only by
    `Look.setEdges`, at the process's start and on Save, and are never copied into another static): text, buttons, rows, the top bar, the hints bar's keys (`Look.HINTS_H`), corner cards, toasts, the scan card,
    camera tiles (`CameraPlace.onTv`), the game menu, corner dialogs, the stream's stats. A margin from an edge is
    `Look.safeX` / `safeY` (the TV's floor on a TV only; phones and tablets keep their own). Backgrounds, backdrops, the
    game's picture and full-bleed art still fill the screen; a row that scrolls sideways may run past it, its focused
    item inside. Check: `TvScreensKeepEverythingInsideTheSafeArea`.
    **Nothing moves under a finger.** Late data that moves a page (a row, a count, Resume, a game's saves) goes
    through `TvActivity.afterHandsOff`: by finger it is drawn once no finger is down and `Hands.QUIET_MS` after the
    last lift, and a redraw keeps the place (`Look.anchor` / `restore`), never jumping to the first item. A section
    that comes in late above others makes what goes under it wait rather than push it down
    (`GameData.belowSavesWait`). A control that starts or joins a game by a plain tap (Resume, Play, a save, Join, a
    person playing, an invite) gets `Hands.guard`: it ignores a touch that came down before it had stood still
    `Hands.GRACE_MS`; a redraw that puts the same control for the same thing back in place doesn't start the wait
    again (`guard`'s third argument). A TV runs it all at once, as before. Checks: `UprightPagesKeepTextReadable`,
    `UprightGridsFillTheLineWithoutOverlapping`, `AStartButtonTakesNoTapItWasNotThereFor`,
    `AGamePageDrawsNothingTheSavesWouldPushDown`.
14. **Assets are flat.** aapt2 on Windows stores asset sub-folders with backslashes and Android can't open
    them, so `pad_N64.html`, not `pads/N64.html`.
15. **Internal names stay.** Package `com.yosemite.arcade`, the page bridge object `ArcadeTV`, the logcat tag
    `ArcadeTV`, the `arcade_tv` invite key, prefs names and the keystore alias are not user-visible and are
    not renamed. Nor is `HomeActivity`, the launcher component: a TV's pinned app tile and the debug hooks name it.
    Class names are otherwise free, and mean one thing: `Home*` (`HomePage`, `HomeRows`, `HomeBackdrop`) is the
    library's Home tab only; what serves all its tabs is `Library*` (`LibraryFeed`, `LibraryTiles`).
16. **One check for TV or hand-held.** `Device.tv()` / `Device.touch()`, nowhere else. Every hand-held
    difference sits behind it, so a TV runs the code it always ran.
    Turning: on hand-held a screen is never rebuilt for a new window size (a Fold opening): `TvActivity` scales the
    built screen to the new width. A screen that turns (`TvActivity.turns()`, `Device.Turning`) re-arranges what it
    has (`TvActivity.onResize`) and keeps its place (`Look.anchor` / `restore`); it never builds itself again from
    scratch and never asks the server again for a turn. The party screen is the one exception: it is drawn whole on
    every party change anyway, upright in a layout of its own (`PartyActivity.renderNarrow`, its typing bar kept);
    the two layouts place the same pieces (a tile's stage, Up next's card, the covers' row, the chat's lines), built
    once each, and differ only in where they put them.
    The game screen turns from loading to the end; a turn only lays its pages out again (`Launch.arrange`,
    `ResumePicker.again`), never runs a step, claim or save again.
    The manifest gives each screen its hand-held way up, the value `Device.orientationFor` asks for (`fullUser` for
    a screen that turns, `sensorLandscape` for one that doesn't, none on a see-through screen), so a phone opens it
    the way it ends; `Device.turn` only corrects it (on a near-square window, `Device.square`, every screen turns
    freely; a screen may hold itself sideways a moment, `TvActivity.heldSideways`) and keeps a TV sideways. A new
    screen gets both. A screen with a field along the bottom upright sets `SOFT_INPUT_ADJUST_NOTHING` and rides it
    on the keyboard (`Device.keyboardHeight`). Words that say how to do something come from
    `Device.say(c, keys, finger)`. Checks: `EachScreenOpensTheWayItEnds`, `ScreensTurnWithoutChangingSize`,
    `AnOpenFoldTurnsEveryScreen`.

## Map by area

### Start and shell
- `HomeActivity`: launcher (the name is the component's, rule 15; not the Home tab). First-run setup (adding a server through `ServerForm`), then the start screen (library
  by default). Hosts the debug-mode start hooks (`--ei firstRun 3|4|5` opens a first-run step).
- The first run after the sign-in: `FirstRun` (plain rules in one place: the step a device still owes, one `Store` key,
  owed and never done, so an updated install never sees it; owed by the first-run screen and by an invite on a device
  with no server, never by Add someone; a sign-in started while it is owed carries `FirstRun.EXTRA` and never shows the
  typed code; opened once signed in by `HomeActivity`, `InviteActivity` and the library's safety net).
  `WelcomeActivity` hosts its steps as pages (`WelcomePage`: `WelcomeCheck`, `WelcomeYours`, `WelcomeTour`), keeps the
  step reached, and shares the server's check and the person with them; Back on Check leaves the app with the step
  still owed (rule 12). `SetupSteps` is the step header for every first-run screen (a TV's stepper, four bars upright)
  and the buttons pinned at a step's foot. `WelcomeArt` draws the tilted tiles behind the TV's first-run screen.
- `TvActivity`: base of every native screen. Controller A/B, Fire TV remote aliases, corner-card keys first
  (`PlayingWatch.key`), idle screen, sounds, display mode; in the hand the form, `onResize`, `fit`, `afterHandsOff`,
  and one more frame once Android has brought the window in (`onEnterAnimationComplete`). Getting around upright is
  the base's job: Android's navigation bar stays (`Device.keepsBack`, `Ui.browsing`), a Back bar carries the arrow
  and the screen's name (`backTitle()`, `backFloats()`), and five tabs stay along the bottom of lists and game pages
  (`underTab()`, `LibraryUi.tabsFor`, `LibraryUi.tabsBelow`; `backBar()` takes their room, `backRoom`, `tabRoom`).
  Together's tab carries how many play or are in your party (`TopBar.live`, `setTogether`); a page keeps the tab it
  came from lit (`TvActivity.place`). Sideways a Back arrow sits in the top left (`sideBackWanted`); a TV has none
  of this.
- `Hands`: by finger nothing moves under a hand (`quietIn`, `guard`; rule 13).
- `RestartActivity`: runs in its own process to kill and restart the app after a profile switch.
- `Prefs`: every preferences file and who keeps what in it (rule 12). The main file is shared by `Store` (servers,
  settings, player seats, stream notes), `UiPrefs` (look-and-feel settings), `Profiles` and `TogetherData`;
  `GameCounts`, `LibraryConsoles` (the console order), `Notify`, `Outbox` and `SetupTips` each have a small file of
  their own, named in `Prefs.FILES`.

### Library (native screens on RomM's API)
- `LibraryActivity` (Home / Consoles / Collections tabs; shows without the slow game rows and merges them later;
  owns the frame, tabs, redraw and load round), its parts `HomePage`, `HomeRows`, `HomeBackdrop`,
  `LibraryConsoles`, `LibraryCollections`, `LibraryFocus`, `LibraryFetch`. How a game plays here is decided in one
  place, `Library.how` (streamed, here, nowhere, unknown), its words in `How`. `Library`: server address, streamed
  consoles, play and stream intents, picture memory cache. `LibraryFeed` (the RomM queries behind all three
  tabs; RomM's virtual collections asked in one place, `LibraryFeed.virtual`), `LibraryTiles` (the tabs' tiles),
  `LibraryUi` (the native screens' widgets: text, buttons, chips, a cover's marks and veil, info tags, icon tiles,
  top bar; the values they use are `Look`'s; the tool screens' pieces are `ToolsUi`, Settings' `SettingsKit`, and
  `Ui` only window helpers and the dp widgets over pages), `FlowRow` (children that wrap). A new collection is made by one dialog,
  `QuickActions.newCollection`. Each screen keeps its own tile shapes on purpose; what they share is the decision
  and the marks.
- What RomM's data says, read once for every screen (plain Java): `Marks` (flags, languages, the line under a
  cover: one flag table), `GameFacts` (released, players, ages, files, size, times to beat), `PlaySessions` (play
  time, counted the same on every screen).
- `Consoles` (plain Java): a console's facts in one row per slug: its cover tag, Search's chip name, its board hue
  and tile hue, whether RomM plays it in the browser. Adding a console is one row; `BrowseUi.shortName` / `chipName`
  / `hue`, `LibraryTiles.hue` and `Library.playsOnTv` read it and fall back to RomM's name.
- `GamesActivity` (a console, a collection or any filter as rows or a grid), `BrowseUi`, `BrowseData`, `CollectionsActivity`, `LetterGrid` (the frame both list pages share: header, grid, letter
  slider, empty note; the header sits in front of its grid, `BrowseUi.follow`, `LetterGrid.placeUnderHeader`; a turn
  re-arranges both through `LetterGrid.arrange`; the per-screen narrow and wide controls stay the screen's own),
  `BrowseUi.listGrid` (the list pages' grid, Search's results too: by finger an `AutoGrid` counted by `Device.cells`,
  on a TV fixed columns), `LibraryUi.emptyNote` / `say` (the one note for a page or list that is empty or couldn't
  load: a Library tab's, a list page's, Search's),
  `GameCounts` (games per console, asked once and first: `OneAsk`, plain Java).
- `Versions`: which copy of a grouped game a tile opens (Settings, "Preferred version"); only lists asked with
  `Library.GROUPED` swap, by `Library.Game.listed` (`Versions.swaps`); a swapped tile carries the shown copy's
  region and languages (`LibraryFeed.extraOf`).
- `SearchActivity`, `SearchFilters`.
- `GameActivity` (data, refresh, drawing order and focus) and its sections `GameHero`, `GameStart`, `GameSaves`,
  `GameShots`, `GameAbout`, `GameMore`. `GameData`: the game page's data; `gone` tells a game removed (404) from no
  answer; `GameData.shots` decides Screenshots (RomM's, the title screen, then yours; never a save-state
  thumbnail); a save or state with no picture shows a stand-in (`GameData.standIn` / `LibraryUi.standIn`,
  `standInPicture`). The start button says Resume only with a save state or in-game save to continue
  (`GameData.resumes`), and "pick where to start" only when the start screen will offer a newer in-game save
  (`offeredSave`, `playWordsAgain`); Home and a console's Resume say the same (`LibraryFeed.resumes`).
  `QuickActions` (hold OK on a cover), `ManualActivity`.
- `SaveArchives` and `SaveVersions` (plain Java): which in-game save is really different. Archives by their game
  files, a RetroArch game's bare `.srm` saves by RomM's `content_hash`, one newest-first list
  (`SaveVersions.written`); the start screen's in-game save card is its first. Tidy up never takes what RomM
  restores next for any of the game's emulators (`SaveArchives.restoredEach`), and a core's first empty save is no
  save (`SaveVersions.blank`).
- `TrailerPlayer` + `assets/trailer.html`: YouTube's own player through its IFrame API, driven from the app
  (`cmd()` / `st()` by `evaluateJavascript`, no bridge object). Two contracts other classes keep:
  **nothing of ours that stays is drawn over the player** (while `TrailerPlayer.isUp` the corner cards wait,
  `PlayingWatch.trailer`; the party call's camera strip hides, `PartyCall.trailer`; the idle screen waits; only a
  toast may pass over it), and **the player's WebView is never clipped** (Fire OS 6 draws the video black inside a
  clip that isn't a plain rectangle). Nothing is preloaded while the page is browsed, no key of ours reaches the
  page behind it (`TrailerPlayer.controlKey`), and nothing sends the player out to YouTube: a video that can't play
  here says so (`errorWords`). Its time line under the video is `TrailerPlayer.Line`. In the hand it plays full
  screen, held sideways (`TvActivity.heldSideways`).

### Streaming (the native player)
- `StreamActivity`: the session's life: prepare, start screen, claim, connect, play, menu, quit. It wires its parts
  together, each keeping its own state: `StreamParty`, `StreamAway` (a phone's wait), `StreamMenuPanels`,
  `StreamIdle`, `StreamStats`, `StreamSavePicture`, `StreamEndCard`, `StreamSpotWait`, `StreamGameOver`. No picture after connecting
  is judged by `PictureWait` (plain Java): sound but no frame blames the server, only nothing at all the network.
  Where the game is, is `GamePhase` (plain Java, written only by its moves); whose game it is, is `StreamRole`. The
  game's own connection is a `WsSlot` (`StreamActivity.link`). How a start reads RomM's answers is `ClaimAnswer`
  (plain Java). Your mic and camera in a game are `MineControl`'s.
- `StreamSession`: RomM's streaming API (claim, status, heartbeat, save-and-exit, release, states; rule 8).
- `Lockout`: your own game still running on a console: the busy screen's choices, saves and quits under way, and
  ends just over (`over`, `recent`, `transitional`) that a new claim waits out. A device that goes back into a game,
  or saves and quits it, tells my other devices privately (`game-moved`, `game-ended`); only the screen holding that
  very claim, never a guest, heeds it (`aboutMyGame`).
- `StreamSpotWait`: a "busy" answer for a game that isn't ours is "No free spot right now", with what holds the
  consoles as far as RomM said (`ClaimAnswer.holders`: the game the 409 names, who RomM's activity says streams it and
  the console's other streamed games; never someone hidden; nothing when the 409 names no game); the wait claims
  nothing meanwhile, and a spot got after it stopped is given straight back (`StreamSpotWait.came`). Check:
  `NoFreeSpotNamesOnlyWhatRommSaysHoldsTheConsoles`.
- `Reach` (plain Java words): RomM not reached at all (offline, or the server doesn't answer) versus an answer
  RomM gave. Only code 0 counts as not reached.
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
  (`Dlg.Builder.setCorner`), over the game's art (`StreamScreens.Launch.backdrop`).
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
- `IdleWatch` (plain Java): "Are you still playing?" after `Store.stillPlayingMinutes` with no input
  (`StreamInput.usedAt`, `IdleWatch.played`), only for the host's game, in front, with nobody else in it;
  `StreamActivity.stillPlaying` saves and quits it; the next screen says so in a dialog
  (`PartyService.gameClosedIdle`).
- `SelkiesSocket`: the websocket client; where each connection goes is `WsRoute`'s (plain Java). A socket ends once
  (`SelkiesSocket.ended`). **One connection at a time:** a connection is closed when it is replaced, and its owner
  hears only the current one (`StreamActivity.current`, `SeatLink`); a new `StreamInput` closes the old one first
  (`StreamInput.close`) and takes over its seat map, last player numbers and slot books (`StreamInput.takeOver`), so
  each player here keeps the seat it played on through a reconnect (a fresh map swapped two players' characters); until
  the new connection names its seats the map stays as it was. With no network (`Reach.offline`) the stream's tries wait for it.
- Video: `FrameAck` (plain Java, the host's frame acks in the web client's four fields, `StreamActivity.ackTick`),
  `VideoPipe` (what each frame is and the pacing, on the network thread), `FrameFeed` (plain Java, frames waiting
  for the decoder), `VideoDecoder` (the decoder and its two threads), `FrameShow`, `VideoStats` (lock order: decoder,
  then feed or pace), `Decoders` (the decoder for the codec a keyframe names), `FrameRate`, `QueueWait`, `StartRate`
  (plain Java each; the rate a game opens at and reached is `StreamStats.openRate` / `rate`). A decoder that falls behind never makes the player call frames lost at once: `DecodeGate`
  (plain Java; `DecoderHold`) lets a frame go only after a backlog has stood a while, never a keyframe;
  `DecodePace` (plain Java) has the host ask for fewer frames (`DECODE_PACE`) while it stays behind and takes it
  off while it decodes nothing (`StreamActivity.restPace`), since it caps everyone's picture; a pace is decided and
  sent in one step (`VideoPipe.paceSay`). A `LOST_FRAME` or a keyframe acts on the encoder every viewer shares, so
  they are kept for real losses. A new picture size tells the screen (`Listener.onSize`).
  **How a decoded frame reaches the screen** (`FrameShow`): the screen takes a frame at a cut-off once per refresh, and
  of two handed over before the same cut-off it shows only the newer (Android reports the other neither shown nor
  dropped). Smooth hands over one frame per refresh from a line of at most two (about 20 ms). Lowest delay hands each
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
- `AudioEngine` + `NativeAudio` + `app/jni/arcadeaudio.c`: Opus to a low-latency output with an adaptive queue; asks
  again for the fast output when it got the shared one (`tryFast`, `Store.fastSoundSeen`); an engine that stops by
  itself says so (`died`) and is replaced.
- `StreamInput`: controllers and phones to stream gamepad messages; packs local players onto free seats; a player
  keeps its seat while it plays. The TV remote is never a player; it moves the TV's own seat only until someone here
  drives player 1 (`remoteKey`, `p1Taken`, `dropFallback`).
  **One connection per device, however many play there.** A second controller or phone on the host's TV plays on the
  TV's own stream connection: the host's room gives that connection one more gamepad slot (`assign_slot` with our own
  publicId, `RoomLink.claimOwn`; the lowest slot nobody in the room holds, one ask at a time) and the stream socket's
  `ROLE_UPDATE` names the new list; a slot no player here has used for 30 s goes back (`release_slot`,
  `RoomLink.releaseOwn`), one kept while nobody plays here (the TV's own seat). **The TV's own seat is never a guest's
  elsewhere** (`RoomLink.guestSlot`: a guest gets the next free slot besides the controller line's, even while
  nobody plays at the TV); only a phone by this TV (it scanned this TV's code, `scannedHere`: it plays on this screen)
  may take it. A host left with no seat and nobody here (that phone left) asks for its own again as soon as nobody in
  the room holds player 1 (`StreamInput.OWN_SEAT`). Until 2026-12-10 a guest elsewhere was given the TV's player 1 and
  the TV never got a seat back. The books are `OwnSlots`' (plain Java);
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
- `StreamScreens` (loading, start screen, stats overlay; `StatsVerdict` words it), `PlayMenu` (the game menu: Game and
  Party tabs; an open Party tab is drawn again when who is here changes, `StreamActivity.peopleChanged`,
  `StreamParty.shownAs`, the focus kept by label, `PlayMenu.focusSpot` / `placeAgain`; which panel is open is its
  `PlayMenu.Kind`, never its title). The Players panels of both game menus are `PlayersKit`'s,
  and so is what a player taking or leaving a seat says (`joined`, `left`).
- `StreamParty` (phones, room, invites, adding players; `Ui.share` for a code on a phone), `RoomLink` (the stream
  room: who is here, chat, seating guests; never itself among the others, `isMe`; the stream server's own lines are
  never chat, `fromServer`), `RoomMedia` (others' voices and cameras, decoded off the room socket's reader; a tile's
  decoder made on a thread of its own and made again if it failed, `TileDecode`; your own "You" tile only while
  someone else is in the game; a camera the tiles have no room for asks the main thread again only after something
  changed, its frames dropped where they arrive meanwhile, `TileAsks`). Contracts:
  - **Where the tiles go** is `CameraPlace`'s (plain Java; on a phone or tablet's game screen part of `GameLayout`'s
    plan, `stackedPicture` then `stackedTiles`, put there by `RoomMedia.apply`; a TV's `RoomMedia.side`, the
    controller screen's `box`; placed again by `RoomMedia.Host.cameras`). A tile never lies over the on-screen
    controller (`TouchFace.keep`, `CameraPlace.clearOf`). The phone page keeps that rule by a method of its own
    (`placeCams`, free cells searched from the middle); the two differ on purpose and neither is ported to the other.
    Free space first; else the setting Others' cameras
    (`Store`, per device): over the game (fading while quiet, `CameraPlace.talking`), in a strip, or Auto (a strip
    from two players here: `StreamInput.playersHere`, `RoomLink.Events.seatedHere`, `StreamActivity.playersChanged`).
    Opening the game menu never moves the picture.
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
  the choice in `Store`): a TV off until turned on, a phone on until turned off. Nothing starts while the player
  has stepped away (`MineControl.away`).
- `GameChat` (plain Java): where a game's chat line goes. `StationApi` (the stream server's session API; `slots`),
  `SetupTips`. A controller phone's own stream connection (`PadSeat`, `SeatLink`) asks for no picture (`STOP_VIDEO`);
  it still takes in the game's sound, and its room connection everyone's voices and cameras, and drops them: the seat
  refuses `STOP_AUDIO` from a viewer, and the room has no way to join without the media (`docs/stream-protocol.md`).
  A second player on a TV costs none of that: it rides the TV's own connection (`StreamInput`, above).

### Playing together
- `PlayingWatch` (who is playing; the corner card), `Presence` (RomM activity, notifications, live socket).
- `Hangout` (a RomM netplay room used as the message bus between devices), `Kinds` (rule 11), `Messages`.
- `Party`, `PartyActivity`, `PartyService` (keeps a party alive in the background; on a phone it also holds the
  running game or the controller screen's seat; the screen that held last owns it, `KeeperOwner`), `PartyCall` +
  `assets/call.html` (voice and video between games). The party's hooks into a running game have one owner, the
  game screen that set them (`Party.gameScreenIn` / `gameScreenOut`).
- `TogetherActivity`, `TogetherData`, `TogetherUi`, `JoinActivity` (join with a link; on a phone Paste instead of
  the code to scan).
- `InviteLinks` (plain Java): a friend's invite link found in any text, never a TV's controller code; its console
  (`InviteLinks.console`) picks the guest's face and picture shape (`StreamActivity.consoleSlug`). `LinkActivity`: a
  link shared or tapped in another app goes to `JoinActivity` (a server invite to `InviteActivity`); on in the manifest
  so Share works before the app was ever opened, switched off on a TV by `ArcadeApp` (rule 16).
- `ServerInvite` (plain Java): an invite to someone's server, RomM's own `https://host/register?token=...` link, found
  in any text (or a server's address on its own, in the invite field). https only (http for a home address), never
  with a user name in it, never a game's invite or a controller code (and those readers never take one). What the
  token says about itself (sender, expiry) is shown as "says", never trusted; it also holds RomM's account rules
  (`accountProblem`) and reads RomM's register answers into words. `InviteActivity`: the one screen for every way in
  (first run's "I have an invite", Add a server's "Use an invite", Share, Join's Paste): the host shown large, then
  saving as `ServerForm.decide` says (a server saved under that address is used, never renamed; a home-only copy is
  asked about), then the switch (`Who.serverAsked`: never under a game, the party asked first; Back before signing
  in returns to the server in use; signed in there already: Add someone), then the account. A phone: `SignInActivity`
  with `EXTRA_INVITE` opens on "Make your account" (`PasswordSignIn.register`: RomM's register, then the password
  sign-in) while RomM says the invite is good (`PasswordSignIn.inviteState`), else on the sign-in. A TV: a QR to
  `PhoneLogin`'s page, which takes the pasted invite (stage PASTE), waits while the TV shows the host (WAIT), then
  makes the account or signs in (MAKE / SIGNIN): one page, one scan. The app keeps only the address: the token goes
  only to RomM's register, never to the log or the store.
- A phone's chat (nothing on a TV): `ChatStore` (history per server and person; `Hangout.deliver` keeps every
  incoming message), `ChatLog` (plain Java, limits and unread), `ChatActivity` (the chat screen; a person's line
  through the hangout or `Outbox`, a party's through `Party.say`). A chat message that goes at once asks for a `got`
  receipt and waits in `Outbox` if none comes (`wid` shown once, `wrote`). A TV keeps the dialogs (`Messages`), and
  `TogetherData`'s inbox stays as it is; it keeps nothing back, but asks for the same receipt where the other app gives
  them and says "Not delivered" without one (`Messages.sendWatched`).
- `Notify` (a phone's Android notifications; each carries who it was for, `ChatStore.who`, and a profile or server
  switch clears them). A tap goes through `NotifyOpen`, a see-through screen that never stops a running game; a
  Reply goes to `NotifyReceiver`, which sends it itself (`Outbox.sendNow`: at once, or kept until they are on).
  An ask to join that Android can't show (the app's notifications off, `Notify.shows`) is answered at once with
  `later` (the asker's ask stands, `PlayingWatch`) and waits for the game's card when its player is back.
  Nothing on a TV.
- `Outbox` + `OutboxQueue` (plain Java): on a phone a message to someone who isn't on waits and goes once they say
  "here".

### Players, controllers and phones
- **The TV remote is never a player.** It works menus and holds no seat; no screen lists or counts it. With
  nobody here a TV's game screen says so with the phone code (`StreamActivity.nobodyNote`, `PageNotes.nobody`,
  `Overlays.nobodyCard`; aside while a corner card is up, `PlayingWatch.cardsOn` / `Corner`). A phone's own touch
  controls are a player.
- `PadBridge`: controllers to a standard gamepad state, four sticky seats, per-controller options; player 1 first
  (`keptForController`). A phone is seated by one rule everywhere (`Seats.pick`); "switched on" is one check,
  `Seats.controllersOn` (real controllers only: Debug mode's fake one is never on and holds no seat until it plays). `Buttons`: the standard buttons' one table. `RumbleGate` (plain Java) thins a game's
  rumble per seat.
- `Seats`: who holds players 1-4 before a game; in a game the truth is `StreamParty.whoIsHere`.
- `Covers`: how game covers are shaped (`Library.cover`); `CoverStandIn`, the one stand-in for a missing cover
  (`Covers.into` / `same`), never while a cover is still being asked for (`TogetherData.lookedUp`).
- `Pairing`: pairs a Bluetooth controller inside the app (Android 12+, a dialog). `PadNotice`,
  `ControllerTestActivity`, `SettingsPlayers`.
- `Phones` (one phone page for the whole app; lobby between games), `PhoneHub` (LAN http + websocket; its words
  both ways are `LanWords`, plain Java, which `PadLan` speaks as a phone; seating, freeing and moving a phone take one
  lock, a move between games asks the host first, `Host.seatsMovable`), `Ui.callAndWait`, `PagePhones` (phones in
  in-browser games), `Lan` (shared LAN-page pieces).
- `assets/phone.html` and `pad_<Family>.html/json`, `pad_index.json` (touch pads per console; generated; on its
  https copy the camera tiles stay where no touch reaches, `placeCams`, `PadTouch.at`, and so do its toasts,
  `placeToast`, `placeNote`). `assets/pad_touch.js`: the touch rules for a face, one copy for `phone.html` and
  `touchpad.html`. `pad_<Family>_tall.html/json`: the upright faces (generated by `design/pads/tall/gen_tall.py`).
  Skill `arcade-pads` owns the details.
- `TouchFace`: a console's face on a phone or tablet's own screen (`touchpad.html` in a WebView; presses go to
  `TouchFace.Sink`). The page's bar is told only of differences (`TouchFace.bar` / `TP.bar`; its player chip,
  `TouchFace.player`). Chat upright is a sheet in the face's place, as tall as the keyboard
  (`TouchFace.chatSheet`, `Store.padKeyboard`), so nothing moves when typing starts; sideways it ends above the
  keyboard (`TouchFace.keyboardOver`). Where that whole sheet doesn't fit under the game's picture (an open Fold) it is
  brief instead (`TouchFace.chatBrief`, `briefSheet`: the reactions in one line, in the room under the picture) and,
  like the sideways panel, ends above the keyboard while typing. Comfort per device: `Store.padLift`, `padBuzz`, `padSee`.
- **A phone or tablet's game screen is laid out by one plan,** `GameLayout.plan` (plain Java): from plain values
  (`GameLayout.In`, filled by `StreamActivity.layoutIn`: the window, the cut-out, stacked or sideways, the
  controller's room, shown or hidden, the menu and its sheet, the chat and the keyboard, the cameras and the setting,
  Touch) it returns every place at once (`GameLayout.Plan`: the picture and the stream's view behind it, the
  controller's view, its bar on the menu, the chat's sheet, the camera tiles, the message strip's slot, a DS's touch
  zone). The views only apply it (`StreamActivity.placePicture`, `StreamTouchPad.apply` / `placeZone`,
  `RoomMedia.apply`, `PhoneNotes.Host.slot`); none works out a place of its own, and something new on that screen gets
  its place from the plan. **Nothing there moves for something else:** the picture never moves for the menu or the
  chat (the menu keeps the room the picture had, `GameLayout.under`; the chat's sheet is sized from the picture's
  foot, `GameLayout.chatSheet`, and lies over it only while typing in a brief chat:
  `TheChatNeverCoversThePictureWhereItDoesntFitUnderIt`), the upright menu is the controller's room (`GameLayout.menuSheet` /
  `menuHeight`; the bar alone stays on top, `barOnly`; made again on a turn, `StreamActivity.reopenMenu`), the tiles
  wait in the corner while the menu or the chat takes their room and leave the strip its band (`GameLayout.noteBand`), and the
  strip never lies over the controller, a touched lower screen or a tile. Each past "X no longer moves Y" fix is a
  test: `NothingOnAPhonesGameScreenMovesForSomethingElse`.
- `StreamTouchPad`: the game's controller on a phone or tablet (one more phone player for `StreamInput`) and the
  picture's shape (`shape()`); what it adds to the plan is `layoutIn`. Upright and on a near-square window
  (`GameLayout.stacked`) the picture sits at the top, full width (`StreamActivity.topInset`, `GameLayout.place`), the
  face at the bottom, others' cameras between. The face's size comes from the window alone (`room()`,
  `TouchFace.stackedScale`, `TouchFace.MAX`, `PHONE_DP`, `PHONE_GIVE`, `MIN`). Sideways the picture is in the middle
  (`GameLayout.middle`) with the face over it, each hand kept off the picture (`StreamTouchPad.sideways`,
  `pad_touch.js` `offPicture`, `tuck`). Half folded like a laptop (`Hinge`) the controller takes the half below the
  fold. DS, 3DS and Switch: Touch (`Store.gameTouch`) lays a zone over the touch screen (a DS's lower screen, the
  whole Switch picture) that is the seat's absolute mouse (`touchScreen()`, `desk()`, `StreamInput.pointerAt`); a
  finger on the face's own controls stays the face's (`StreamTouchPad.onFace`, the face's `keep`). Touch is off until
  the bar's button turns it on, per console. With the picture on the phone the face leaves out its touch pad and
  Touch key (`TouchFace.screenPad`; touchpad.html `leaveOutScreenPad`), what sat under the pad on its side moves up
  into its place (`TouchFace.risesBy`: the 3DS's Select and Start), and an upright face ends under its last control
  (`TouchFace.faceHeight(.., noPad)`): the picture is what is touched. Upright, a DS / 3DS shows both screens wherever
  they fit at least 3/4 as wide as the upper one alone (`GameLayout.bothFit`), Touch on or off; else the upper screen
  alone sits on the controller, so no strip of the lower one shows. The controller is sized for the upper screen
  either way (`StreamActivity.padShape`): the hand button never moves anything. A trackpad
  (the 3DS face on a phone beside a TV; the Switch face has none, on purpose: Michael 2026-12-10, it bent the face out of shape) moves a pointer the app keeps inside that
  touch screen and sends as absolute points (`StreamInput.setTouchZone`, `StreamActivity.touchZone`); the seat draws
  no pointer, so `SeatPointer` draws a ring there over the picture for a few seconds (host only: a guest's mouse moves
  nothing). A tap on the game
  brings a hidden controller back (`StreamActivity.tapOnGame`; with a Switch's zone up, a tap beside the picture); Back closes an open chat first (`TouchFace.chatOpen`, `closeChat`). Its seat is
  `StreamInput.slotFor`: a guest the host hasn't seated yet only watches (`WAIT`, not "every seat is in use"), and
  the controller comes up by itself when the seat arrives (`StreamTouchPad.seatsChanged`); a guest is told its seat
  or, after `SEAT_WAIT_MS`, that it watches (`StreamActivity.seatNotice`).
- Controller only (a phone as the controller of a game on a TV): `PadLink` reads the TV's code or a pasted link;
  `PadSeat` takes a seat of its own on the stream server (`StationApi.seat`); `QrScanner` reads the code with the
  back camera and closes it before handing on. `PadActivity` is the screen: a plain `Activity`, closed at once on a
  TV; it turns (`Device.Turning`) and counts from the long side (`Device.LongSide`). `PadRoute` (plain Java) sends
  presses to the TV's menu while it is open. Leaving the app keeps the seat a while
  (`PartyService.holdGame(..., PadActivity.class)`). It drives a `PadConn`: `PadSeat`, or `PadLan` for the TV's
  local code (one of the TV's own phones through `PhoneHub`; no room, so no mic, camera or voices). Neither route
  changes anything on the TV. Offered on a phone or tablet only (`PadLink.controllerCode`). Debug hook:
  `HomeActivity --es padlink '<code>'`.
- Notes on a phone's game and controller screens (`StreamActivity`, `PadActivity`, each a `PhoneNotes.Owner`)
  **never lie over the controller, its bar or the keyboard**: one at a time in a see-through strip (`PhoneNotes`)
  in free room the screen names (`slot()`; on the game screen `GameLayout`'s plan, `TouchFace.Sink.barMoved`,
  `NoteQueue.across`). Every way in leads there: `Overlays.notice`, any toast (`Toasts.place`), the game's chat lines
  (`StreamActivity.lineIn`) and its message and party cards (`StreamActivity.card`; a TV keeps its corner cards,
  `PlayingWatch.gameCard`). `NoteQueue` (plain Java) decides the order: a spoken line before any notice; one
  conversation per line (`NoteQueue.PARTY` / `GAME`; the open chat takes only its own, `Host.chatConv`,
  `StreamActivity.chatLines`); a notice that must be seen is kept (`keep`); a newer notice of a kind replaces the
  older (`NoteQueue.notice(..., kind)`; `StreamActivity.seatNotice`, `SEAT_WAIT_MS`). Unread lines count on the bar's
  Chat (`TouchFace.unread`, `TP.unread`).
- Home (button 16) is on no touch face: each bar has Menu instead, which opens that TV's game menu
  (`StreamActivity.homePressed`, room frame `0x52`). It never goes to the seat as Guide
  (`StreamInput.externalInput` drops it). A real controller's Home is not touched by this.

### Sign-in and profiles
- `Auth`, `SignInActivity`, `PasswordSignIn`, `PhoneLogin`, `Profiles`, `ProfilesActivity`. Every change of who is
  signed in is one `Auth.replace(server, SignIn)`; it clears and writes only that server's origins (`Auth.origins`).
  `Profiles` writes under the same lock and checks its `Auth.Stamp` (`Profiles.become`: active profile, settings and
  sign-in in one step). A username and password sign in one way, `PasswordSignIn` (typed, from a phone, or the page
  `PhoneLogin` serves). A sign-in made on one address is shared to the other (`Auth.shareBoth(s, first)`,
  `Library.reachedOn`). "Add someone" keeps who it started from (`addingFrom`); an unfinished add is undone at the
  next start (`Profiles.finishAdding`).
- `Romm` (server probe, address normalising, fingerprint), `Discovery`, `ServersActivity`. An address is its origin:
  `Romm.clean` drops any path; `Romm.origin` is its one spelling; `Romm.hostOf` reads a host `java.net.URI` won't.
- `ServerForm` (adding a server, one way for first run and Settings): `check`, `decide`, `merge` / `create`, the
  dialogs.

### RomM in a WebView (in-browser games and the full website)
- `MainActivity`: the WebView host (the view, keys, notes), with `PageLife`, `PageChange`, `PageRoutes`, `PageSite`,
  `PageBridge`, `PageGameMenu` and `PageQuickMenu` (both PlayMenus, the one menu system over the website;
  `PlayMenu.home`), `PagePhoneSignIn`, `PageBanner`, `PageKeys`, `PageNotes`. The website's clicks are the native screens'
  `UiSounds`. RomM's router is found in one place (tv.js `__arcadeRoute`);
  tv.js and padshim.js log "Page layer: ..." when something they rely on in RomM is missing.
- `assets/tv.js` (page layer on the server's origins) and `assets/padshim.js` (virtual gamepads in every frame;
  RomM's web stream player isn't used). The `ArcadeTV` bridge hears every frame, but only `hello` is taken from a
  frame off the server's own addresses (`PageSite.ours`: one list, `Auth.origins`, scheme, host and port; the
  bridge's kinds and senders are one table, `PageBridge`). Game sound, a typed password and `tv.js` go only to those
  pages; the website gets no permission and no third-party cookies. `DebugLog.add` cuts every `token=` / `code=` /
  `ticket=` value from a log line. After an in-browser game the page process is ended only on a TV with no party and
  no trailer up (`mayEndPageProcess`).
- `PageAudio` (native sound for in-browser games), `BackgroundMusic`, `Overlays`, `RommPictures` (a RomM
  picture decoded through `ImageCache`, for any screen). An in-browser game's sound comes
  over the `ArcadeTV` bridge, so it reaches the app on the main thread, and that is not what makes a gap: an in-browser
  game runs on WebView's frame clock, which the app's main thread drives, so a held main thread stops the game and
  its sound together. Measured on the Google TV Streamer (2026-12-10): a 300 ms hold gave a 300 ms gap and one dropout
  either way, with the chunks taken on WebView's own bridge thread (`@JavascriptInterface`) instead; that call cost
  the game's thread 1.3 ms a chunk against 0.1 ms for `postMessage`. Keep the main thread free instead.
- tv.js polls only where it must: what matters only on an in-browser game's page (the game filling the screen, the
  2 s game check) runs only there, started and stopped at RomM's route changes (`onRoute`, `whilePlayer`, fed by the
  history hooks and `popstate`).
- `CoreCache`: the app's copy of EmulatorJS's emulator cores (an http page has no Cache API). Emulator code only,
  never a game; kept per scheme, never a CDN core fetched over plain http, and only whole (`CoreCache.whole`). Made
  and sized off the main thread (`MainActivity.keepCores`: it reads the settings and may list and delete files).

### Shared look and pieces
- Background work runs on `Work`'s pools (NET, FEED, PICS, SOON, SLOW, DISK); work that keeps its order uses a
  `Work.lane`. The stream's real-time threads stay their own. A screen hears of a change through `Listeners` (it adds
  and removes its own); a hook with one owner says so (`Party.gameScreenIn` / `gameScreenOut`,
  `PartyService.holdGame` / `dropGame`, `PlayingWatch`). `Ui.alive` is the one "still there" check for late work,
  the game screen's too; only a screen deciding about its own end asks `isFinishing` (its `onStop` / `onDestroy`,
  `StreamEndCard.leaving`, `StreamAway.swiped`), since a screen already finishing must still save and quit.
- `Device` (TV or phone / tablet, the window's size, full screen on hand-held; the device's name in player text:
  `here` / `hereCap` / `kind`, never "this TV" written out).
- `Look` (tokens; `form`, `edge`, `dw`, `grid`, `text`; `anchor` / `restore`), `Ui`, `Dlg` (pop-ups), `Toasts`,
  `Icons`, `UiSounds` (the native screens' sounds; never played on the main thread: `SoundHandOff` gives each to
  a thread of its own and drops one while the last is still there, since Android can hold a play for seconds),
  `IdleScreen`, `SettingsKit` (the Settings screens' cards and
  rows: `tog`, `link`, `choice` / `choiceUnder`, `switchLink`, `fixedRow`, `lined`, `lineUp` / `follows`),
  `ToolsUi`, `ImageCache`.

### Settings and tools
- `ArcadeApp`: the process's first class. While Debug mode is on, Android logs main-thread network, unclosed
  streams and leaked screens (`adb logcat -s StrictMode`); log only.
- `SettingsActivity` is the frame (rail, keys, focus, rebuilding a section; opened on a section by `EXTRA_SECTION`, Players &
  controllers by `SettingsActivity.players`); each section is a page of its own
  (`SettingsPage`): `SettingsServer`, `SettingsHome`, `SettingsPlayers`, `SettingsStreaming`, `SettingsWeb`,
  `SettingsAbout`. A page builds its rows with `SettingsKit`, never by hand. `ServerCheck`: the server in use's
  check. `NetState`: the device's network, and the one ladder for a Wi-Fi signal and band.
- `DeviceCheckActivity` (This TV), `ConnectionTestActivity`, `DebugActivity`, `DebugLog` (the event log),
  `LicencesActivity` (Third-party licences: the libraries' notices, which the build copies from
  `THIRD-PARTY-NOTICES` into the app's assets; the libraries themselves are pinned with their SHA-256 in `libs.txt`),
  `Updates` (GitHub releases, verified before install; `Updates.newer`), `UpdateFlow` (the one download and the
  hand-over to the installer; outlives its screen). A store's copy (`build.ps1 -Store`: the manifest without
  `REQUEST_INSTALL_PACKAGES`) never checks or installs: every update screen and chip asks `Updates.own` first. One
  source tree; the manifest line is the only difference.

## Where to read more

- Stream protocol and RomM's streaming API as the app uses them: `docs/stream-protocol.md`.
- RomM API facts the app depends on: `docs/romm-api.md`.
- How-to and paid-for traps: the skills in `.claude/skills/`.
