# Architecture

> **At a glance**
>
> - **What it is:** a client for your RomM server on Android TV, Google TV, Fire TV, phones and tablets: native
>   screens for the library, its **own low-latency stream player**, and RomM's website for in-browser games.
> - **How it's built:** plain Java in one package, built by two short scripts with **pinned tool versions**.
>   No Gradle.
> - **The 16 rules** below are the promises every change keeps: streaming only, one way to call RomM, old
>   Android works, a save is never lost, one look.
> - **The map** after them says which classes do what, in **ten areas** that a check keeps from tangling further.
> - **Going deeper:** each area has its own doc, linked at the end.

Yosemite Arcade is an Android TV / Google TV / Fire TV client for a [RomM](https://github.com/rommapp/romm)
server. Native 10-foot screens on RomM's API, its own low-latency stream player, and a WebView kept only for
in-browser (EmulatorJS) games and RomM's full website. Gradle-free Java: `build.ps1` / `build.sh` run
aapt2, javac, d8, zipalign and apksigner directly. The tools are exactly the versions `tools/versions.txt` names (a build stops on
any other; why there is no Gradle build: `docs/gradle-assessment.md`). `tests/ci.sh` is every check: compile, old
Android, unit tests, the controllers against their generators (`tests/pads/regen.py`), Android Lint
(`tests/lint.sh`, known findings in `tests/lint-baseline.xml`) and an unsigned build.

Sources: `app/java/com/yosemite/arcade/` (one flat package), page layers in `app/assets/`, native sound in
`app/jni/arcadeaudio.c`. This page holds the rules that cut across classes and a map of where things are. How an
area's classes work together is in its own doc (`docs/layout.md`, `docs/streaming.md`, `docs/people.md`): read the
one for the area you change. A class's own header says how it behaves. Tests named below are in `tests/unit/`.

## The rules that cut across everything

These are the invariants. A change that breaks one is wrong even when it works.

1. **Streaming-only.** Nothing is downloaded to the TV; games, saves and states live on the server and go
   through RomM's own API and behaviour.
2. **One HTTP client for signed-in calls.** Every RomM call that carries a sign-in goes through `RommApi`;
   `Auth.apply` adds the sign-in, and only to that server's own origins (`Auth.origins`, one spelling:
   `Romm.origin`; never an address saved without having answered as it, `Store.Server.unsure`, until it does).
   Who is signed in on the device for a server is one value, `Auth.SignIn`, with one writer,
   `Auth.replace`. A refusal is told apart by `RommApi.Reply`. Never build any of this a second time. Which calls
   go plain, the token, CSRF and lean lists: `docs/people.md`. Checks: `ASignInIsOneServersOwnAndChangesWhole`,
   `TheSignInTokenGoesToEveryAddressOfItsServer`, `AnAddressThatDidntAnswerGetsNoSignInUntilItAnswersAsThatServer`,
   `ARefusalSaysWhyItWasRefused`,
   `AGameListAsksOnlyForWhatItsScreenReads`.
3. **One address decision.** `Library.choose(server)` is the home-or-away ladder; `Library.streamIntent` is the
   one place a stream route is worked out, and `WsRoute` the one place a websocket's. Don't work either out a
   second time. An address is taken (and its sign-in sent) only when RomM there answers as this server
   (`Store.Server.answersAs`): by its mark for one saved without having answered, by most of its consoles
   (`Store.Server.consoles`, learnt at each answer) for one on a local network or plain http, where the same
   address can be anyone's on another Wi-Fi. RomM 5.6 names its consoles only to who is signed in: there its own
   covers tell it (`Witness`: a few pictures' SHA-1s learnt while signed in, asked for again without a sign-in;
   `Store.Server.strangeTo`, `Romm.hidesConsoles`). The website view opens only such an address too (`PageSite`). Checks:
   `AWebsocketAddressIsWorkedOutOnce`, `AHomeAddressIsThisServerOnlyWithItsConsoles`, `ARommThatHidesItsConsolesIsKnownByItsCovers`,
   `TheWebsiteViewKnowsItsServerByOrigin`, `OnlyMyOwnDevicesTeachTheAwayAddress`.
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
   releases the console. Check: `AServerErrorIsNotARefusedSave`. RomM 5.6's "busy with the room" (409 "changing
   games", `StreamSession.busy`) is no refusal: asked again, and a save still answered so at the last try is not
   followed by a release (the game stays, `End.busy`). Check: `ASaveAndQuitAsksAgainWhileRommIsBusyWithTheRoom`.   The save call is sent once per try (`RommApi` unrepeated: Android never sends it again by itself). A try with no
   answer, or one RomM answers "not saved", is settled by RomM's list of states (`StreamSession.listedSince`) before
   anything is said; an answer that is not RomM's own (`rommsAnswer`) says nothing and frees nothing. "The game
   stopped" tries a save first (`freesAfterStop`). Checks: `ASaveAndQuitReachesRommOncePerTry`,
   `ASaveATryWithNoAnswerMadeIsFoundOnRommsList`, `OnlyRommsOwnAnswerSaysSavedOrOver`.

9. **RomM publishes stream activity itself.** The app never reports a stream as "playing"; it only controls
   whether in-browser play is shared.
10. **Guests send guest messages only.** A joined player, or one in from a friend's invite link, never sends the
    host-only stream messages (`CLIENT_FRAME_ACK`, `LOST_FRAME`, `DECODE_PACE`, the picture size: SETTINGS'
    `initialClientWidth` / `Height` and `r,`, the absolute mouse `m,`) and only uses the gamepad indexes of the seats it
    was given. It never gives or takes a slot itself: for one more it asks the host (`RoomLink.askSeat`;
    `docs/streaming.md`, "Seats and input"). In `StreamActivity` that is one question, `guest()`, which asks
    `StreamRole`. Checks: `NoPadGoesOutBeforeOurSeatIsKnown`, `AGamesPhaseMovesOnlyThroughItsMoves`.
11. **Private things are sent privately.** Every hangout kind has one row in `Kinds`: whether it may come through
    the room, whether it waits for a screen, who may send it. Only a newcomer's first `here` is broadcast; the
    rest goes to each connection privately (`Hangout.sendEach`) or to named connections. A kind not in `Kinds` is
    dropped, and a message counts under the name RomM lists for its sender's connection, never one written in it
    (`Hangout.senderName`). A party knows its people by connection (`Party.at`, `hostKey`). In full:
    `docs/people.md`. Checks: `EachMessageKindHasOneRule`, `OnlyHereGoesToEveryone`,
    `APartyTrustsOneConnectionPerPerson`.
12. **Changing who you are asks first, and one place does it.** Profile switch, sign-out, sign-in as someone
    else, server switch and reset all go through `Party.askFirst`, because they end or leave a running party.
    Sign in, Remove server and "Save and sign out" also ask `Who.stillInGame` (a save still being tried belongs to
    the person it was made for). A screen left open underneath learns of a switch on its return: `TvActivity`
    compares `Who.mark` and calls `whoChanged()`; a screen that keeps a person's or server's things overrides it
    (`TogetherActivity`, `ChatActivity`). A sign-in or account form goes only to the server it was opened for, and a
    sign-in whose screen was left does not land (`PasswordSignIn.Wanted`).
    `Who.server(...)` makes a server the one in use and `Who.person(...)` marks another person (or nobody) on it;
    both forget what the app keeps in memory by game id, person or server (`Who.forgetKept`). A new cache keyed
    that way is added to `forgetKept`. A class's fields that are forgotten together live as plain fields of one
    private nested `Kept`, held in `private static volatile Kept kept`, and its `forget` replaces the object (`kept =
    new Kept()`), so a field added there is forgotten without being named (`SearchFilters`, `PlayingWatch`,
    `LibraryFeed`, `TogetherData`, `Presence`, `IdleScreen`, `Favorites`, `QuickActions`, `Hangout`). A method that
    touches several takes `final Kept k = kept` once and a background answer writes into the `k` it started with (an
    answer another class asks for carries it, as `Favorites.now()` / `learn`); a lock, an epoch (`gen`) and an object
    whose forget keeps work in flight stay outside. `forget` only replaces the object: it takes no lock a read holds
    (it runs on the main thread). An answer that would show something (a card, a menu, a list) is dropped when
    `k != kept` by then; one that arrives with an address is kept only when that address is the server in use's
    (`Auth.ours`: a read asked before a switch and carried out after it has the last server's). **Where a setting lives is in `Prefs`**; a new file, per-person setting or
    per-server key is added there. In full: `docs/people.md`. Check: `EachSettingHasOneOwner`.
13. **One look.** Colours, sizes and type come from `Look`, in the web pages too (the block of variables
    `tools/colours.py` writes into each from `Look.java`; `Look.webAccent` hands a page inside the app the accent
    the player picked, and `phone.html` in a browser is told its id by `PhoneHub`'s info or the link's `&ac=`); sizes are design pixels at 1920 wide, scaled
    (`Look.k`), and layout reads `Device.width` / `Device.height`, never the display's own size. Upright on a
    phone a TV size is never shown as it is: text and controls have floors (`Look.text`, `LibraryUi.hand`) and
    every grid is counted by `Device.grid`. On a TV everything seen or pressed stays inside the safe area
    (`Look.safeX` / `safeY`). By finger nothing moves under a hand (`TvActivity.afterHandsOff`, `Hands.guard`).
    One primary (purple) action per screen; green means live people; red means something is lost; focus is a white
    ring. In full, before any change to a size, margin, grid or control: `docs/layout.md`. Checks:
    `TvScreensKeepEverythingInsideTheSafeArea`, `UprightPagesKeepTextReadable`,
    `UprightGridsFillTheLineWithoutOverlapping`, `AStartButtonTakesNoTapItWasNotThereFor`,
    `AGamePageDrawsNothingTheSavesWouldPushDown`.
14. **Assets are flat.** aapt2 on Windows stores asset sub-folders with backslashes and Android can't open
    them, so `pad_N64.html`, not `pads/N64.html`.
15. **Internal names stay.** Package `com.yosemite.arcade`, the page bridge object `ArcadeTV`, the logcat tag
    `ArcadeTV`, the `arcade_tv` invite key, prefs names and the keystore alias are not user-visible and are
    not renamed. Nor is `.HomeActivity`, the launcher entry (purple's, the default; `AppIcon`): a TV's pinned app tile
    names it. The start screen behind it is `StartActivity`; the debug hooks come in by `DebugStart` (only adb can open it:
    it needs android.permission.DUMP), which hands them on with a key of this process, so they work in any accent.
    Class names are otherwise free, and mean one thing: `Home*` (`HomePage`, `HomeRows`, `HomeBackdrop`) is the
    library's Home tab only; what serves all its tabs is `Library*` (`LibraryFeed`, `LibraryTiles`).
16. **One check for TV or hand-held.** `Device.tv()` / `Device.touch()`, nowhere else. Every hand-held
    difference sits behind it, so a TV runs the code it always ran. On hand-held a screen is never rebuilt for a
    new window size or a turn: it re-arranges what it has (`TvActivity.onResize`), keeps its place and never asks
    the server again. A new screen gets its hand-held way up in the manifest and in `Device.orientationFor`. In
    full: `docs/layout.md`. Checks: `EachScreenOpensTheWayItEnds`, `ScreensTurnWithoutChangingSize`,
    `AnOpenFoldTurnsEveryScreen`.

## Map by area

**The areas have borders, kept by a check.** The app is one Java package, so the compiler lets any class use any
other. `tests/areas.txt` files every class under one of ten areas: `core` (what everything stands on: RomM calls,
storage, logging, the device) and `ui` (the look and shared pieces) at the bottom, then `shell`, `auth`, `library`,
`stream`, `players`, `together`, `web`, `settings`. Any area may use `core` and `ui`. Every other use of another
area's class is a tie, and the ties that exist are listed in `tests/area-ties.txt`.
`NoAreaGrowsANewTieToAnother` (a commit check) fails when a change adds one. So:

- **A new class goes on a line of `tests/areas.txt`** in the same change.
- **A new tie is a decision, not an accident**: if a feature really needs another area's class, add the line to
  `tests/area-ties.txt` in the same change. Prefer what the other area already offers to others.
- **`core` and `ui` use nothing above them.** The lines that start `core ->` and `ui ->` are debts from before the
  check; don't add to them. A shared piece that needs something from a feature takes it as a value or a callback.
- A tie that is gone comes off the list. The list should only get shorter.

The sections below are by subject and older than the file: where they differ on which area a class is in,
`tests/areas.txt` is right.

### Start and shell
- `StartActivity`: where the app starts; the launcher opens it through one entry per accent colour (`AppIcon`; purple's
  is named `.HomeActivity`, rule 15). First-run setup (adding a server through `ServerForm`), then the start screen (library
  by default). Reads the debug-mode start hooks (`--ei firstRun 3|4|5` opens a first-run step) when they came in by
  `DebugStart`, the door only adb can open (Phase 5 X5).
- The first run after the sign-in: `FirstRun` (plain rules in one place: the step a device still owes, one `Store` key,
  owed and never done, so an updated install never sees it; owed by the first-run screen and by an invite on a device
  with no server, never by Add someone; a sign-in started while it is owed carries `FirstRun.EXTRA` and never shows the
  typed code; opened once signed in by `StartActivity`, `InviteActivity` and the library's safety net).
  `WelcomeActivity` hosts its steps as pages (`WelcomePage`: `WelcomeCheck`, `WelcomeYours`, `WelcomeTour`), keeps the
  step reached, and shares the server's check and the person with them; Back on Check leaves the app with the step
  still owed (rule 12). `SetupSteps` is the step header for every first-run screen (a TV's stepper, four bars upright)
  and the buttons pinned at a step's foot. `WelcomeArt` draws the tilted tiles behind the TV's first-run screen.
- `TvActivity`: base of every native screen. Controller A/B, Fire TV remote aliases, corner-card keys first
  (`PlayingWatch.key`), idle screen, sounds, display mode; in the hand the form, `onResize`, `fit`,
  `afterHandsOff`, the Back bar and the five bottom tabs (`docs/layout.md`, "Getting around on a hand-held
  screen"). `Hands`: by finger nothing moves under a hand (rule 13).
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
  hints bar; the values they use are `Look`'s; the library's top bar and a phone's bottom tabs are `LibraryBar`, made beside it; which marks a game's cover gets is `CoverMarks`; the tool screens' pieces are `ToolsUi`, Settings' `SettingsKit`, and
  `Ui` only window helpers and the dp widgets over pages), `FlowRow` (children that wrap). A new collection is made by one dialog,
  `QuickActions.newCollection`. Each screen keeps its own tile shapes on purpose; what they share is the decision
  and the marks.
- What RomM's data says, read once for every screen (plain Java): `Marks` (flags, languages, the line under a
  cover: one flag table), `GameFacts` (released, players, ages, files, size, times to beat), `PlaySessions` (play
  time, counted the same on every screen).
- `Consoles` (plain Java): a console's facts in one row per slug: its cover tag, Search's chip name, its board hue
  and tile hue, whether RomM plays it in the browser. Adding a console is one row; `BrowseUi.shortName` / `chipName`
  / `hue`, `LibraryTiles.hue` and `Library.playsOnTv` read it and fall back to RomM's name.
- `GamesActivity` (a console, a collection or any filter as rows or a grid), `BrowseUi`, `BrowseData`,
  `CollectionsActivity`, `LetterGrid` (the frame both list pages share) and `BrowseUi.listGrid` (their grid,
  Search's results too): `docs/layout.md`, "List pages". `LibraryUi.emptyNote` / `say` (the one note for a page or
  list that is empty or couldn't load), `GameCounts` (games per console, asked once and first: `OneAsk`, plain
  Java).
- `Versions`: which copy of a grouped game a tile opens (Settings, "Preferred version"); only lists asked with
  `Library.GROUPED` swap, by `Library.Game.listed` (`Versions.swaps`); a swapped tile carries the shown copy's
  region and languages (`LibraryFeed.extraOf`).
- `SearchActivity`, `SearchFilters`.
- `GameActivity` (data, refresh, drawing order and focus) and its sections `GameHero`, `GameStart`, `GameSaves`,
  `GameShots`, `GameAchievements` (RetroAchievements badges, yours first: `Achievements`, plain logic; your progress comes from `ra_progression` on `/api/users/me`, asked only for a game with achievements), `GameAbout`, `GameMore` (its More rows' order and when each is asked for: `MoreRows`, plain Java). `GameData`: the game page's data; `gone` tells a game removed (404) from no
  answer; `GameData.shots` decides Screenshots (RomM's, the title screen, then yours; never a save-state
  thumbnail); a save or state with no picture shows a stand-in (`GameData.standIn` / `LibraryUi.standIn`,
  `standInPicture`). `QuickActions` (hold OK on a cover), `ManualActivity`.
- `SaveArchives` and `SaveVersions` (plain Java): which in-game save is really different, and what the start
  button says: `docs/streaming.md`, "Saves, and the game's last picture".
- `SaveStates`: deleting one of your save states (the game page, hold OK on its tile, asked first). Only a state
  RomM lets go directly; one in a save line of RomM's own player is left and the page says so.
- `TrailerPlayer` + `assets/trailer.html`: YouTube's own player through its IFrame API, driven from the app. Two
  contracts other classes keep, **nothing of ours that stays is drawn over the player** and **the player's WebView
  is never clipped**: `docs/layout.md`, "The trailer player".

### Streaming (the native player)
How these work together, with the measurements behind them: `docs/streaming.md`.
- `StreamActivity`: the session's life: prepare, start screen, claim, connect, play, menu, quit. It wires its parts
  together, each keeping its own state.
  - Its parts: `StreamStart` (your own game's start, from the picked start to a claimed console that is ready: the
    save's memory card, the claim and its waits; its header says what each way out leaves on the server),
    `StreamRunning` (a game of yours RomM still runs on this console: the busy page, going back in, save and quit it).
    Both run whole in the unit tests against a scripted RomM with the start's own clock (`StreamStart.clock`,
    `tests/unit/StartRig`): `AStartClaimsThenWaitsForTheRoomThenConnects`, `BackDuringAStartGivesTheConsoleBackUnsaved`,
    `AFailedStartIsTriedAgainWithTheSameSave`, `YourRunningGameIsGoneBackIntoOrSavedFirst` and their neighbours;
    `StreamParty`, `StreamAway` (a phone's wait), `StreamMenu` (the game menu: its Game and Party tabs and what
    their rows do), `StreamMenuPanels`, `StreamChat` (the conversation: the party's chat or the game's own),
    `StreamHangout` (other devices on the server: "can I join?", letting someone in, opening a running game to
    others), `StreamSeating` (this device's seats, a guest's seat in words, watching or playing), `StreamPlacing`
    (where the picture, the controller and the cameras go), `StreamNetMove` (a phone's stream follows its network),
    `StreamFormat` (H.264 or H.265 for this game), `StreamIdle`, `StreamStats`,
    `StreamSavePicture`, `StreamEndCard`, `StreamSpotWait`, `StreamGameOver`, `MineControl` (your mic and camera in
    a game).
  - The decisions it asks (plain Java): `GamePhase` (where the game is; written only by its moves), `StreamRole`
    (whose game it is), `ClaimAnswer` (how a start reads RomM's answers), `PictureWait` (no picture after
    connecting: sound but no frame blames the server, only nothing at all the network), `GameShows` (when a starting
    game counts as running: sound, a moving picture, or 15 s of connected time; never while reconnecting), `LowBattery`
    (the low-battery note, once a game per controller).
  - The game's own connection is a `WsSlot` (`StreamActivity.link`).
- `StreamSession`: RomM's streaming API (claim, status, heartbeat, save-and-exit, release, states; rule 8).
- A busy console: `Lockout` (your own game still running there, and ends just over that a new claim waits out),
  `StreamSpotWait` ("No free spot right now", with what holds the consoles as far as RomM said).
- `Reach` (plain Java words): RomM not reached at all (offline, or the server doesn't answer) versus an answer
  RomM gave. Only code 0 counts as not reached.
- How a game comes to be over: `GameEnd` (plain Java, one state: whichever way comes first moves it once),
  `StreamGameOver` (one per game screen, acts on it), `EmulatorStop` (the emulator stopped on the seat),
  `HostCheck` (a guest asks after a drop), `PlayedWith` (the card after a game others were in), `IdleWatch`
  ("Are you still playing?").
- The game's last picture for its in-game save: `FrameGrab` (keeps it), `SavePicture` (plain Java, decides),
  `SavePictureUpload` (a thread that outlives the screen).
- `SelkiesSocket`: the websocket client; where each connection goes is `WsRoute`'s (plain Java). **One connection
  at a time:** a connection is closed when it is replaced, and its owner hears only the current one
  (`StreamActivity.current`, `SeatLink`). On a phone or tablet the game's connection keeps to the network it was made
  on and moves when Android's default changes: `StreamNet` (the default network during a hand-held game), `NetSwitch`
  (plain Java, when to move).
- Video: `FrameAck`, `NetDelay` (the stream path's round trip), `VideoPipe`, `FrameFeed`, `VideoDecoder`,
  `FrameShow` and `FrameHold` (how a decoded frame reaches the screen), `VideoStats`, `Decoders`, `FrameRate`, `ScreenRate`,
  `QueueWait`, `StartRate`, `DecodeGate` (`DecoderHold`), `DecodePace`, `KeyAsk`. A `LOST_FRAME` or a keyframe acts
  on the encoder every viewer shares, so they are kept for real losses. H.264 or H.265 for a game: `CodecChoice`
  (plain Java; off for players, every game asks H.264). Debug mode's press-to-picture probe (F12):
  `DelayProbe`, its figures `PressToPicture` (plain Java).
- `AudioEngine` + `NativeAudio` + `app/jni/arcadeaudio.c`: Opus to a low-latency output with an adaptive queue; asks
  again for the fast output when it got the shared one (`tryFast`, `Store.fastSoundSeen`); an engine that stops by
  itself says so (`died`) and is replaced.
- `StreamInput`: controllers and phones to stream gamepad messages; packs local players onto free seats; a player
  keeps its seat while it plays. **One connection per device, however many play there**: the slot books are
  `OwnSlots`' (plain Java), the host's books of what it gives guests `GuestSeats`' (plain Java).
- `StreamScreens` (loading, start screen, stats overlay; `StatsVerdict` words it), `PlayMenu` (the game menu: Game and
  Party tabs; an open Party tab is drawn again when who is here changes, `StreamMenu.peopleChanged`,
  `StreamParty.shownAs`, the focus kept by label, `PlayMenu.focusSpot` / `placeAgain`; which panel is open is its
  `PlayMenu.Kind`, never its title). The Players panels of both game menus are `PlayersKit`'s,
  and so is what a player taking or leaving a seat says (`joined`, `left`).
- `StreamParty` (phones, room, invites, adding players; `Ui.share` for a code on a phone), `RoomLink` (the stream
  room: who is here, chat, seating guests; never itself among the others, `isMe`; the stream server's own lines are
  never chat, `fromServer`), `RoomMedia` (others' voices and cameras, decoded off the room socket's reader;
  `TileDecode`, `TileAsks`, `VoiceFeed`). Where the camera tiles go is `CameraPlace`'s (plain Java):
  `docs/layout.md`, "Camera tiles".
- `LocalMedia` (our mic and camera; its work is `MicSend`, `CameraSend` and `SelfView`), `MineControl` (a game
  screen's mic, camera, "You" and Android's questions), `CameraState` (plain Java: one phase, each start a `Run`),
  `CameraTurn` and `CameraFrame` (the picture upright), `MediaStart` (whether they start on), `MicWatch`. **One
  camera at a time in the app** (`CameraState.gate`).
- `GameChat` (plain Java): where a game's chat line goes. `StationApi` (the stream server's session API; `slots`),
  `SetupTips`.

### Playing together
- `PlayingWatch` (who is playing; the corner card), `Presence` (RomM activity, notifications, live socket).
- `Hangout` (a RomM netplay room used as the message bus between devices), `Kinds` (rule 11), `Messages`.
- `Friends` (friends on other RomM servers: a room per person, a profile-only key each way; docs/people.md),
  with its plain rules `FriendLinks`, `FriendOffers`, `FriendAdd`, `FriendKinds`, `FriendBook`, and its pop-ups
  `FriendsUi`. `assets/friend.html`: what a friend link shows in a browser (uploaded to the server beside
  `phone.html`).
- `Party`, `PartyActivity`, `PartyService` (keeps a party alive in the background; on a phone it also holds the
  running game or the controller screen's seat; the screen that held last owns it, `KeeperOwner`), `PartyCall` +
  `assets/call.html` (voice and video between games; `assets/call_relay.js`: voice through the hangout while the
  direct call hasn't connected, tried by `tests/call/relay.mjs`). The party's hooks into a running game have one owner, the
  game screen that set them (`Party.gameScreenIn` / `gameScreenOut`).
- `TogetherActivity`, `TogetherData`, `TogetherUi`, `JoinActivity` (join with a link; on a phone Paste instead of
  the code to scan).
- `InviteLinks` (plain Java): a friend's invite link found in any text, never a TV's controller code; its console
  (`InviteLinks.console`) picks the guest's face and picture shape (`StreamActivity.consoleSlug`). `LinkActivity`: a
  link shared or tapped in another app goes to `JoinActivity` (a server invite to `InviteActivity`); on in the manifest
  so Share works before the app was ever opened, switched off on a TV by `ArcadeApp` (rule 16).
- `ServerInvite` (plain Java): an invite to someone's server, RomM's own `https://host/register?token=...` link,
  found in any text. `InviteActivity`: the one screen for every way in. The app keeps only the address, never the
  token. `docs/people.md`, "An invite to someone's server".
- A phone's chat (nothing on a TV): `ChatStore`, `ChatLog` (plain Java), `ChatActivity`, `Outbox` + `OutboxQueue`
  (plain Java; a message to someone who isn't on waits). `Notify`, `NotifyOpen`, `NotifyReceiver` (a phone's
  Android notifications). `docs/people.md`.

### Players, controllers and phones
- **The TV remote is never a player.** It works menus and holds no seat; no screen lists or counts it. A phone's
  own touch controls are a player. `docs/streaming.md`, "Seats and input".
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
  in-browser games), `Lan` (shared LAN-page pieces). Between games a phone works the menus like the remote, but in
  Settings only Players & controllers (its seat) and Back (`Phones.mayPressInSettings`); its code is replaced after
  30 minutes with no phone (`Phones.IDLE_MS`). Check: `APhoneCodeWorksSeatsNotSettings`.
- `assets/phone.html` and `pad_<Family>.html/json`, `pad_index.json` (touch pads per console; generated; on its
  https copy the camera tiles stay where no touch reaches, `placeCams`, `PadTouch.at`, and so do its toasts,
  `placeToast`, `placeNote`). `assets/pad_touch.js`: the touch rules for a face, one copy for `phone.html` and
  `touchpad.html`; `assets/pad_kit.css`: how every face's parts look, press and sit over the game (the part kit,
  written by `gen_pads.py`), loaded once by both. `pad_<Family>_tall.html/json`: the upright faces (generated by `tools/pads/tall/gen_tall.py`). `python tests/pads/regen.py` checks that every face is what the generators in `tools/pads/` write (CI runs it); `--write` writes them.
  Skill `arcade-pads` owns the details.
- On a phone or tablet's own game screen (`docs/layout.md`, "A phone or tablet's game screen"): **one plan**,
  `GameLayout.plan` (plain Java), places everything and the views only apply it; `StreamTouchPad` (the game's
  controller there, one more phone player for `StreamInput`), `TouchFace` (a console's face, `touchpad.html` in a
  WebView), `Hinge`, `SeatPointer`, `PhoneNotes` and `NoteQueue` (plain Java; notes never lie over the controller,
  its bar or the keyboard).
- Controller only (a phone as the controller of a game on a TV): `PadLink`, `PadSeat`, `QrScanner`, `PadActivity`,
  `PadRoute` (plain Java), `PadConn` (`PadSeat` or `PadLan`), `PadScreen` (a DS or 3DS's lower screen there, the
  finger on it the touch; the TV shows the upper one alone). `docs/streaming.md`, "A phone as the controller
  only".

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
- `AppIcon`: the logo in the accent colour: the top bar's mark and the Players mountain in the app, and the launcher
  entry (icon, TV banner) outside it, switched only once no screen of ours is up and no party or held game waits,
  since Android closes the task an entry opened when it is turned off. Pictures from `design/logo/build_logo.py`.
- `Look` (tokens; `form`, `edge`, `dw`, `grid`, `text`; `anchor` / `restore`), `Ui`, `Dlg` (pop-ups), `Toasts`,
  `Icons`, `UiSounds` (the native screens' sounds; never played on the main thread: `SoundHandOff` gives each to
  a thread of its own and drops one while the last is still there, since Android can hold a play for seconds),
  `IdleScreen`, `SettingsKit` (the Settings screens' cards and
  rows: `tog`, `link`, `choice` / `choiceUnder`, `switchLink`, `fixedRow`, `lined`, `lineUp` / `follows`),
  `ToolsUi`, `ImageCache`.

### Settings and tools
- `ArcadeApp`: the process's first class. While Debug mode is on, Android logs main-thread network, unclosed
  streams and leaked screens (`adb logcat -s StrictMode`); log only.
- Profile pictures: `FaceActivity` (Settings › Your profile: the chooser, the save to RomM), `FaceArt` (the choices,
  in groups, less the emoji this device cannot draw, and how one is drawn in either style, in colour or plain, also as the PNG RomM keeps), `Faces` (every face goes through `LibraryUi.avatar` and from there
  `Faces.dress`: the letter until the person's picture is known and loaded) and `FaceBook` (plain Java: who has which,
  told by `Presence` and by the hangout's "here"; a picture once known is never unlearnt, the later stamp wins).
- `SettingsActivity` is the frame (rail, keys, focus, rebuilding a section; opened on a section by `EXTRA_SECTION`, Players &
  controllers by `SettingsActivity.players`); each section is a page of its own
  (`SettingsPage`): `SettingsServer`, `SettingsHome`, `SettingsPlayers`, `SettingsStreaming`, `SettingsWeb`,
  `SettingsAbout`; `ScreenEdgesActivity` (a TV's safe-area line, rule 13). A page builds its rows with
  `SettingsKit`, never by hand. `ServerCheck`: the server in use's check. `NetState`: the device's network, and the
  one ladder for a Wi-Fi signal and band.
- `DeviceCheckActivity` (This TV), `ConnectionTestActivity`, `DebugActivity`, `DebugLog` (the event log),
  `LicencesActivity` (Third-party licences: the libraries' notices, which the build copies from
  `THIRD-PARTY-NOTICES` into the app's assets; the libraries themselves are pinned with their SHA-256 in `libs.txt`),
  `Updates` (GitHub releases, verified before install; `Updates.newer`), `UpdateFlow` (the one download and the
  hand-over to the installer; outlives its screen). A store's copy (`build.ps1 -Store`: the manifest without
  `REQUEST_INSTALL_PACKAGES`) never checks or installs: every update screen and chip asks `Updates.own` first. One
  source tree; the manifest line is the only difference.

## Where to read more

- Sizes, forms, the safe area, turning, list pages and a phone or tablet's game screen: `docs/layout.md`.
- The stream player: a busy console, how a game ends, saves, video, seats and input, mic and camera:
  `docs/streaming.md`.
- The sign-in and the one HTTP client, changing who you are, who hears what, invites, chat and notifications:
  `docs/people.md`.
- Stream protocol and RomM's streaming API as the app uses them: `docs/stream-protocol.md`.
- RomM API facts the app depends on: `docs/romm-api.md`.
- How-to and paid-for traps: the skills in `.claude/skills/`.
