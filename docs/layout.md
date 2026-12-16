# Layout: one look, on a TV and in the hand

> **At a glance**
>
> - **One look everywhere:** colours, sizes and type come from one place (`Look`), designed at 1920 wide and
>   scaled to each screen.
> - **TVs keep to a safe area,** so nothing is cut off at the edges; players can move it in **Screen edges**.
> - **Phones are upright first:** tiles, grids and lists are counted for the hand, and **nothing moves under a
>   finger**.
> - **TV or hand-held** is decided in one place, and screens turn without losing your place.
> - **A phone's game screen** has one plan for where the picture, the controller, the menu, chat and cameras go.

The detail behind rules 13 and 16 of `docs/architecture.md`, and where everything goes on a phone or tablet's
game screen. Read it before changing a size, a margin, a grid, a screen that turns, anything drawn over the game,
or anything on a phone's game or controller screen. Colour roles, tiles and wording as design are the
`arcade-design` skill's; a class's own header says how it behaves. Tests named here are in `tests/unit/`.

## One look (rule 13)

### Sizes and forms

**One look.** Colours, sizes and type come from `Look`; sizes are design pixels at 1920 wide, scaled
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

### Upright on a phone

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

### A TV keeps to its safe area

**A TV keeps to its safe area.** Many TVs zoom the picture (overscan) and cut its edges, so on a TV everything that
must be seen or pressed stays `Look.SAFE_X` (40 by default) design px from the sides and `Look.SAFE_Y` (32) from the
top and bottom (the player can move the line for their TV: Settings › Streaming & picture › Screen edges,
`ScreenEdgesActivity`; the values in force, and the hints bar's height that follows them, are set only by
`Look.setEdges`, at the process's start and on Save, and are never copied into another static): text, buttons, rows, the top bar, the hints bar's keys (`Look.HINTS_H`), corner cards, toasts, the scan card,
camera tiles (`CameraPlace.onTv`), the game menu, corner dialogs, the stream's stats. A margin from an edge is
`Look.safeX` / `safeY` (the TV's floor on a TV only; phones and tablets keep their own). Backgrounds, backdrops, the
game's picture and full-bleed art still fill the screen; a row that scrolls sideways may run past it, its focused
item inside. Check: `TvScreensKeepEverythingInsideTheSafeArea`.

### Nothing moves under a finger

**Nothing moves under a finger.** Late data that moves a page (a row, a count, Resume, a game's saves) goes
through `TvActivity.afterHandsOff`: by finger it is drawn once no finger is down and `Hands.QUIET_MS` after the
last lift, and a redraw keeps the place (`Look.anchor` / `restore`), never jumping to the first item. A section
that comes in late above others makes what goes under it wait rather than push it down
(`GameData.belowSavesWait`). A control that starts or joins a game by a plain tap (Resume, Play, a save, Join, a
person playing, an invite) gets `Hands.guard`: it ignores a touch that came down before it had stood still
`Hands.GRACE_MS`; a redraw that puts the same control for the same thing back in place doesn't start the wait
again (`guard`'s third argument). A pop-up that comes up under a hand still playing (the end-of-game card) uses
`Dlg.Builder.setSettle`: a touch or key whose press began before it had arrived and stood `Hands.ARRIVE_MS` +
`Hands.GRACE_MS` (`Hands.settled`) is let go, on every device. A TV runs the rest all at once, as before. Checks:
`UprightPagesKeepTextReadable`, `UprightGridsFillTheLineWithoutOverlapping`, `AStartButtonTakesNoTapItWasNotThereFor`,
`AGamePageDrawsNothingTheSavesWouldPushDown`.

## TV or hand-held, and turning (rule 16)

**One check for TV or hand-held.** `Device.tv()` / `Device.touch()`, nowhere else. Every hand-held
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

## Getting around on a hand-held screen

- `TvActivity`: base of every native screen. Controller A/B, Fire TV remote aliases, corner-card keys first
  (`PlayingWatch.key`), idle screen, sounds, display mode; in the hand the form, `onResize`, `fit`, `afterHandsOff`,
  and one more frame once Android has brought the window in (`onEnterAnimationComplete`). Getting around upright is
  the base's job: Android's navigation bar stays (`Device.keepsBack`, `Ui.browsing`), a Back bar carries the arrow
  and the screen's name (`backTitle()`, `backFloats()`), and five tabs stay along the bottom of lists and game pages
  (`underTab()`, `LibraryBar.tabsFor`, `LibraryBar.tabsBelow`; `backBar()` takes their room, `backRoom`, `tabRoom`).
  Together's tab carries how many play or are in your party (`TopBar.live`, `setTogether`); a page keeps the tab it
  came from lit (`TvActivity.place`). Sideways a Back arrow sits in the top left (`sideBackWanted`); a TV has none
  of this.
- `Hands`: by finger nothing moves under a hand (`quietIn`, `guard`; rule 13).

## List pages

- `GamesActivity` (a console, a collection or any filter as rows or a grid), `BrowseUi`, `BrowseData`, `CollectionsActivity`, `LetterGrid` (the frame both list pages share: header, grid, letter
  slider, empty note; the header sits in front of its grid, `BrowseUi.follow`, `LetterGrid.placeUnderHeader`; a turn
  re-arranges both through `LetterGrid.arrange`; the per-screen narrow and wide controls stay the screen's own),
  `BrowseUi.listGrid` (the list pages' grid, Search's results too: by finger an `AutoGrid` counted by `Device.cells`,
  on a TV fixed columns), `LibraryUi.emptyNote` / `say` (the one note for a page or list that is empty or couldn't
  load: a Library tab's, a list page's, Search's),
  `GameCounts` (games per console, asked once and first: `OneAsk`, plain Java).

## A phone or tablet's game screen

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
- The picture's place upright is the player's: Top (the default), Middle or Bottom, in the controller's settings (its
  strip and the game menu's Controller panel; `Store.picPlace`, `CameraPlace.stackedPicture`'s `at`). Others' cameras keep to the room left: under a
  picture at the top or in the middle, above one at the bottom. The game menu never moves it.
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
  alone sits on the controller, so no strip of the lower one shows; in a game's room too, others' cameras then
  taking the room above it (`GameLayout.stackedPicture`, `CameraPlace.stackedPicture`'s `sits`), and the game menu's
  height reads the same picture (`GameLayout.menuHeight`). The controller is sized for the upper screen
  either way (`StreamActivity.padShape`): the hand button never moves anything. A trackpad
  (the 3DS face on a phone beside a TV; the Switch face has none, on purpose: Michael 2026-12-10, it bent the face out of shape) moves a pointer the app keeps inside that
  touch screen and sends as absolute points (`StreamInput.setTouchZone`, `StreamActivity.touchZone`); the seat draws
  no pointer, so `SeatPointer` draws a ring there over the picture for a few seconds (host only: a guest's mouse moves
  nothing). A tap on the game
  brings a hidden controller back (`StreamActivity.tapOnGame`; with a Switch's zone up, a tap beside the picture); Back closes an open chat first (`TouchFace.chatOpen`, `closeChat`). Its seat is
  `StreamInput.slotFor`: a guest the host hasn't seated yet only watches (`WAIT`, not "every seat is in use"), and
  the controller comes up by itself when the seat arrives (`StreamTouchPad.seatsChanged`); a guest is told its seat
  or, after `SEAT_WAIT_MS`, that it watches (`StreamActivity.seatNotice`).
- `TouchFace`: a console's face on a phone or tablet's own screen (`touchpad.html` in a WebView; presses go to
  `TouchFace.Sink`). The page's bar is told only of differences (`TouchFace.bar` / `TP.bar`; its player chip,
  `TouchFace.player`). Chat upright is a sheet in the face's place, as tall as the keyboard
  (`TouchFace.chatSheet`, `Store.padKeyboard`), so nothing moves when typing starts; sideways it ends above the
  keyboard (`TouchFace.keyboardOver`). Where that whole sheet doesn't fit under the game's picture (an open Fold) it is
  brief instead (`TouchFace.chatBrief`, `briefSheet`: the reactions in one line, in the room under the picture) and,
  like the sideways panel, ends above the keyboard while typing. While the chat is open the stats overlay is hidden,
  as behind the game menu (`StreamActivity.statsShown`: sideways the panel lies in its corner). Comfort per device:
  `Store.padLift`, `padBuzz`, `padSee`.

### Notes on the game and controller screens

- The controller screen with a DS or 3DS's lower screen (`PadActivity.arrange`, `PadScreen`; Touch on, by a TV that
  touches for it). Upright: the lower screen stands on the bar and the controller, full width
  (`GameLayout.place`), the header above it giving way when the screen would be under 3/4 of the width
  (`PIC_LEAST`); the face leaves out its Screens pill (`noScreens`: there is nothing to swap). Sideways it looks
  like the console's lower half: the console's body all over the screen (touchpad.html `shell`, the face's own
  backdrop, drawn solid with a hole where the screen is: `TP.hole`), the touch screen dead centre
  (`PadScreen.between`) with `SIDE_MARGIN_DP` of body above and below and `SIDE_GAP_DP` off the nearer hand's
  buttons, and the hands out at the screen's edges (`pad_touch.js` `SHELL_EDGE`, by Spread: Wide furthest out, the
  screen largest; Close furthest in). The screen is as wide as the nearer hand lets it be, both sides alike, from
  what the page really drew (`TouchFace.drawnFace`); the shoulder buttons in the top corners and the folded bar
  don't count. Select with no free corner on its own side (the 3DS: the D-pad is there) goes beside Start. A finger
  that comes down on a control is the face's, also while another is on the screen (`PadScreen.dispatch`); anywhere
  else on the screen it is the touch, but never while the chat or the TV's menu is open.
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

## Camera tiles

- **Where the tiles go** is `CameraPlace`'s (plain Java; on a phone or tablet's game screen part of `GameLayout`'s
  plan, `stackedPicture` then `stackedTiles`, put there by `RoomMedia.apply`; a TV's `RoomMedia.side`, the
  controller screen's `box`; placed again by `RoomMedia.Host.cameras`). A tile never lies over the on-screen
  controller (`TouchFace.keep`, `CameraPlace.clearOf`). The phone page keeps that rule by a method of its own
  (`placeCams`, free cells searched from the middle); the two differ on purpose and neither is ported to the other.
  Free space first; else the setting Others' cameras
  (`Store`, per device): over the game (fading while quiet, `CameraPlace.talking`), in a strip, or Auto (a strip
  from two players here: `StreamInput.playersHere`, `RoomLink.Events.seatedHere`, `StreamActivity.playersChanged`).
  Opening the game menu never moves the picture.

## The trailer player

- `TrailerPlayer` + `assets/trailer.html`: YouTube's own player through its IFrame API, driven from the app
  (`cmd()` / `st()` by `evaluateJavascript`, no bridge object). Two contracts other classes keep:
  **nothing of ours that stays is drawn over the player** (while `TrailerPlayer.isUp` the corner cards wait,
  `PlayingWatch.trailer`; the party call's camera strip hides, `PartyCall.trailer`; the idle screen waits; only a
  toast may pass over it), and **the player's WebView is never clipped** (Fire OS 6 draws the video black inside a
  clip that isn't a plain rectangle). Nothing is preloaded while the page is browsed, no key of ours reaches the
  page behind it (`TrailerPlayer.controlKey`), and nothing sends the player out to YouTube: a video that can't play
  here says so (`errorWords`). Its time line under the video is `TrailerPlayer.Line`. In the hand it plays full
  screen, held sideways (`TvActivity.heldSideways`).
