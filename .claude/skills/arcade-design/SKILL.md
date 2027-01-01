---
name: arcade-design
description: Yosemite Arcade's design system for native screens — surfaces, colour roles, focus, tiles, type, wording, and the rules for building from the approved design canvas. Read BEFORE adding or changing any screen, dialog, tile or wording, and use as the checklist when a screen "doesn't look right" or inconsistent.
---

# The design system

The approved spec is the design canvas; its link and local copies (boards, 1920-wide renders, the generator)
are listed in `.claude/OPERATOR.local.md` and live under `design/redesign/`. Every board was approved.
Code home: `Look` (tokens), `LibraryUi`, `Ui`, `Dlg`, `Toasts`, `SettingsKit`, `Motion` (how pop-ups move).
`docs/layout.md` before changing a size, a margin, a grid, a screen that turns, or a phone's game screen: the
rules of `Look`, `Device`, `Hands` and `GameLayout` in full.

## Building from the canvas

- **Get as close as possible**: layout, sizes, colours, type, motion, focus behaviour. Sizes are design
  pixels at 1920 wide, scaled to the screen.
- **Before building, compare the design with what the app can do.** Where the design shows something the app
  has no feature for, drops a feature the app has, or is unclear: collect the questions per screen and ask
  the owner together. Don't guess, don't silently skip.
- **A designed element the app can't do yet is a candidate to build**, not to leave out. Say what it would
  take (small or big; app only, or needs RomM or the server) and let him decide.
- Work screen by screen, shared pieces first. Check each on the TV with a screenshot beside its render.
  Trust the boards over older renders for colour.

## Surfaces and text

Near-neutral dark: page `Look.PAGE`, card `Look.CARD`, raised `Look.RAISED`; text `Look.TEXT`, muted `Look.MUTED`.
See-through layers over a game are made of `Look.VEIL` (`SCRIM`, `CARD_96` ...). Nothing smaller than 17 design px.

**`Look.java` is the one place a colour is chosen.** This page names the constants and does not repeat their
values (it did, and they went stale: it still gave the design board's `#0C0A10` / `#17131F` / `#2A2435` after the
app had moved to `#0C0B0F` / `#18151D` / `#2A2534`). The values quoted below are the purple family and the seats,
there to recognise them by; `Look.java` wins when they differ.

**The web pages take their colours from `Look.java` too.** `phone.html`, `touchpad.html`, `call.html` and
`friend.html` each carry a block of CSS variables between two marker comments, one per constant
(`Look.GREEN_BG` is `--green-bg`). After changing a colour in `Look.java`, run `python tools/colours.py`; never
edit a block, and never type a colour into a page: write `var(--raised)`. A colour of the accent family is always
its variable (`var(--accent)`, `var(--lavender)`, `rgba(var(--accent-rgb),.4)`), because inside the app
`Look.webAccent()` sets those to the accent the player picked (the touch controller and the call page).
`phone.html` runs in a phone's own browser: it carries every accent of the setting (a second block the same script
writes; run it after changing `UiPrefs.ACCENT_COLORS` or `Look.applyAccent` too) and the TV says which by its id
(`PhoneHub`'s info, `&ac=` in the link). Seat colours never follow the accent: `var(--p1)` to `var(--p4)`. A colour a page needs that `Look`
does not have goes into `tests/colours-known.txt` with its reason, after checking `Look` has none for that job. The
site under `docs/` keeps its own lighter lavender and board surfaces, each listed there. The unit test
`WebPagesTakeTheirColoursFromLook` fails on a stale block, a typed-in colour or an unlisted one.

**Margins on a TV: the safe area.** TVs that overscan cut the picture's edges, and adb screenshots never show it:
judge by distance. Anything seen or pressed keeps 40 design px from the sides and 32 from the top and bottom
(`Look.SAFE_X` / `SAFE_Y`, the default): Michael's LG cuts 16-24 px, measured with coloured 8 px bands. A player
moves the line for their own TV in Settings › Streaming & picture › Screen edges (`ScreenEdgesActivity`; debug hook
`--ez edges true`): white marks drawn `Look.EDGE_MIN` (8) outside the line, nudged until they touch the screen's edges.
So the line is a runtime value: read `Look.SAFE_X` / `SAFE_Y` / `HINTS_H` where used, never into a `static final`. A
new margin from an edge is `Look.safeX` / `safeY`, never a smaller literal. The line is a floor, never added on top of a screen's own margin; most designed margins (96 at the sides)
are already further in. Don't raise it to Google's 5% (96 / 54): 0.27.49 did, and every page lost room for a fault
that was one camera tile 14 px from the edge. Only backgrounds, art and the game's picture run to the edge; a
sideways row may scroll past it. The hints bar is `Look.HINTS_H` (100 at the default line, taller for a larger one) high with its keys centred. Check a screen
with `uiautomator dump`: no node with text or focus
nearer the edge than that. The accent follows the user's accent setting (`Look.applyAccent`); take
colours from `Look`, never as literals.

## Colour means something

| Role | Colour | Used for |
|---|---|---|
| Primary | brand purple, full weight (gradient `#B13BFF` → `#9205F2` → `#7A03CF`, soft glow, white text) | the one main action of a screen. **One per screen.** |
| Live | green `#3DDC97` | people who are here now and joining them: Join, playing-now dots, connected, checks, progress |
| Loss | red `#FF6B81` | anything that loses or removes: Quit without saving, Remove, Reset, Sign out. Outline button or red text row; the red row in a confirm dialog |
| Warning | amber, as a left stripe | things to know before going on |
| Secondary | raised neutral button | everything else that is a button |
| Tertiary | text only | least important |
| Chosen | lavender bold text on a lavender-tinted fill (`LibraryUi.onFill`) | the open tab, the chosen filter or option. Never white-filled. |

**A group of tabs or choices is one pill cut into sections by thin lines** (`LibraryUi.sections`, `sectionLook`;
`seg()` uses them): the chosen section is filled edge to edge, rounded only at the pill's own ends, and the
focus ring has the section's shape. Never a pill inside a pill. LB / RB are quiet outlined keys outside the
pill, at its ends. In the game menu the two tabs are halves across the panel. The top bar's right-hand items
share one pill, divided by the same lines, without fills of their own; the player (face, name, small arrow) is
a chip of its own at the far end.

Switches are a track and knob (purple when on). **Focus is a white ring**, always, and never clipped by its
container's padding. Seat colours: P1 `#9205F2`, P2 `#2F7BF6`, P3 `#1FA97A`, P4 `#FFB86B`; an empty seat is
a dashed circle with its number.

## Tiles

A few deliberate shapes per screen with a hero first row, not one tile style everywhere. Use judgment per
screen; don't flip a whole screen to another style without asking. Rows end in an "All · N" tile. A console's
count is games, not files. Covers are the console's real box art. A cover is never cropped to a fixed box. The
player picks the style (Settings, Cover shape; `Covers`): "Box's own shape" (default) = same height, as wide as
the art, via `Covers.into` for row tiles and page covers, and a console's grid takes that console's shape;
"Same size" = equal tiles with the whole art on a blurred copy of itself (`Library.cover`). Mixed grids and
small thumbnails always use `Library.cover`.

Upright on a phone, tiles come in four families (`Device.COVER`, `WIDE_COVER`, `CARD`, `WIDE_CARD`) and every
grid or line of them is counted by `Device.grid`: covers three to a line (a console's grid of wide boxes, N64 or
SNES, two), consoles and collection banners two (banners 2:1, names on two lines), a card laid out sideways one.
The tiles share the line, so a 360 dp phone and a 411 dp one show the same count; never use a TV tile's width as
the narrowest a phone allows (that gave one huge console banner a line). Rows that scroll sideways keep their
tiles. Bands (People are playing, Random pick) line their items up with the page's edge like every other row.

## How things behave

- **Resume goes straight in.** The start screen appears only when there is a choice to make (a newer
  in-game save, a memory card question, no state) or the owner has set "Always ask".
- **Quitting returns to where the game was started.**
- **OK opens, Y makes it a favorite (a heart on the cover), hold OK is "More"** on every cover; "Play now" is the
  first row of More. Random game is a button.
- **By finger, a tap on a cover opens its page;** only a button that says so starts a game (Resume, Play, a save
  tile, Join, a game in Play together's Host row, whose hint says "Tap one to start it"). Nothing moves under a
  finger: late data waits for the hand to lift (`afterHandsOff`) and a start control gets `Hands.guard`, a card
  that joins a game when tapped anywhere (a person playing, an invite) too.
- **Tabs open on OK, Down or LB/RB, not on focus.** Up and Down move by rows and a row remembers its item.
  Back steps out one level and never into a sign-in page.
- **A console in use** offers: Try again, Pick another game, Play on this TV instead (this phone / tablet in the
  hand), Back. **In use by your own game** (the app closed during it, or another device started it) it offers
  instead: Go back in · Save and quit it · Back (another game of yours: Go back to that game · Save and quit
  it, then start this one · Back). No names in the buttons. Started on another device: Back first and focused.
  A party launch has no Go back in.
- **The game menu has two tabs** (LB / RB, or OK on one): Game (this game, its picture, quitting) and Party
  (seats, talk, the party). After a message card or an ask to join it opens on Party, on the answer.
- **Invites live in Players & invites**: On this TV (On this phone / tablet in the hand), On your server, Elsewhere.
- **Invite means "into what I am doing now"**: in a game, into the game; otherwise into the party, which the first
  invite creates. Play together has three cards by where the other person is: On this TV, People, Messages.
  Upright on a phone it is a tab ("Together") and reads top down by what is live: what waits for you, who is
  playing, then the three cards as short rows (People, Messages, On this phone), who is on, open parties, Host a
  game, and your own switches last.
- **Dialogs** are the app's own card (`Dlg`), open on the safe choice ("Stay", "Cancel"), and a
  form opens without the keyboard; OK on a field brings it up.
- **Notices come to you**, all in the bottom right corner: a corner card with "Hold OK to ..." for anything about
  other people; a note (the pill, `Toasts`) for results. Neither takes focus. The rules are under "Pop-ups" below. The one corner card that does is a decision with a safe
  default: the end of a game others were in ("Sam ended the game" / "Played with Sam and Alex": Back first and
  focused, Stay together or Join the party, Message; `Dlg.Builder.setCorner`, a sheet upright on a phone). It
  never blocks: Back or 10 s goes back to where the game was started.
- **Empty is a state**: say what would fill it ("It's quiet on your server"). In the library its note is
  `LibraryUi.emptyNote` (shown and hidden with `LibraryUi.say`), never a hand-made line.
- A waiting or loading screen says what it is waiting for, and anything over a few seconds shows steps.

## Pop-ups

Three families, each with one code home, so a pop-up is never drawn by hand in a screen. `Popups.java` holds one
sample of every kind; a new kind gets a sample there.

| What it is | Where | Built by |
|---|---|---|
| A question, a menu, a form, a code to scan: it needs an answer | centre card on the dark (a sheet upright on a phone) | `Dlg` (`Ui.dialog`, `Dlg.confirm`) |
| A note: the result of your own press, or news that needs no answer | bottom right pill | `Toasts` (`Overlays.notice` / `person` over a game) |
| From another person: playing, invite, message, an answer | bottom right card | `PlayingWatch` (`card`, `artCard`, `gameCard`) |

- **One corner.** Everything that comes to you is bottom right, on one line (`Look.noticeBottom`) at one margin
  (`Look.safeX(…, 48)`); a note sits above the cards that are up. Nothing pops up on the left (the game menu is there).
  Top right is only for standing status (the controllers' badge, the "hold Back" hint).
- **One motion** (`Motion`): arriving fades in while settling (a card or note rises 24, a question's card grows from
  94% while the dark fades in), going fades out. Nothing appears or vanishes at once. A new moving piece uses `Motion`,
  never its own numbers.
- **A note says what happened, then what to do.** Write it `"What happened  ·  what to do"` or as two sentences: the
  pill shows a heading and a quieter line under it (`NoteWords.split`). A chat line is `"Name:  words"`. It stays as
  long as its words take to read (`NoteWords.readMs`), so don't pad times by hand.
- **A note's mark says its kind**: a tick when it worked (`Toasts.OK`), "!" when it didn't (`Toasts.WARN`: anything
  with couldn't, didn't, can't), the person's initial when it is about a person (`Toasts.person`, `Overlays.person`).
- **A list of things to do has an icon on each row**, red on the row that leaves or removes (`setDangerItem`). Bare
  words only for lists of names (people, consoles, games, phrases to send).
- **A pop-up that waits shows it** (`setBusy`: the moving line), and says what it waits for.
- **A code to scan is always the one card** (`PlayMenu.bigQr`): the code, what it is for, two steps (scan and tap, what happens then), what it needs.
- Check: `python tests/popups.py --flags` lists the pop-ups in the source that break these; `tests/device/popups.sh`
  photographs every sample, and `popups_sheet.py before after` lays two runs side by side.

## Wording

Plain words, the player's point of view, no jargon. One name per thing, used everywhere:
"Players & controllers", "Others can join: Open / Closed", "Visibility: Visible / Hidden", "Play together",
"party", "Save and quit", "Quit without saving". Say what a choice will do when it isn't obvious
("Open to others · restarts the game"). Player labels show the seat a person really has in the game.
Wording in store or public text: avoid "wrapper"; it is a client for RomM.
The device is never written out: `Device.here` ("this TV" / "this phone" / "this tablet"), `Device.hereCap`, and
`Device.kind` ("the TV" on a page read on another phone). Wording that only fits a TV (the remote, Ethernet, Game
mode, 4K) sits in a `Device.tv()` branch with its own touch wording, so a TV's text never changes. Other people's
devices are unknown: neutral words in the hand ("on their own", "Not streamed"). `tests\wording.ps1` lists every
literal that still says TV.

## Mechanics that fail silently

- A horizontally scrolling row that is empty takes focus itself: make it not focusable.
- `View.setTag(key, ...)` needs an app resource id; a plain int crashes.
- A `Dlg` is its own window: keys sent into the activity never reach it.
- Rebuilding tabs can hand focus to a tab whose focus listener switches back: guard re-entry.
- Build heavy lower sections of a screen after the first frame.
- Never make a screen wait on RomM's slow list queries; show what you have and merge the rest.

## Before you call it done

Screenshot on the TV beside the render; focus visible on every item and reachable with the remote alone;
one primary; red only on loss; text sizes; the screen with no data; the screen with very long names.
