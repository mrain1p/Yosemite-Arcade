---
name: arcade-pads
description: Review, change or add Yosemite Arcade's on-screen controllers ("faces"), both sets: the sideways ones (the phone page beside a TV, and the app held sideways) and the upright ones (the app held upright on a phone). Covers where they are generated, the checks, the browser and phone-emulator walk, proving a press reaches the game on its seat, the server's copy, and what only a person can judge. Use before and after changing a face, adding a console, changing pad_touch.js, phone.html, touchpad.html or the key tables, and for a periodic review of all controllers.
---

# Review the controller faces

Every console family (49, plus the slug map) has two faces in `app/assets`:

| Set | Files | Stage | Used by |
|---|---|---|---|
| Sideways ("wide") | `pad_<F>.html` + `.json` | 844 x 390 | `phone.html` (phones beside a TV, and RomM's copy of it), the app held sideways (see-through over the picture; drawn whole with `solid`) |
| Upright ("tall") | `pad_<F>_tall.html` + `.json` | 390 x `h` (240 to 460), `side` l / c / r per control | `touchpad.html` + `TouchFace` (owned by `StreamTouchPad` in a game), the app held upright |

`pad_index.json` maps a RomM platform slug to a family; an unknown slug gets `Default`. `pad_touch.js` holds the
touch rules both pages use. A review is not done until both sets are checked: they share every control and must
send the same thing.

## Where they come from: generated, never edited by hand

- **The generators are in the repo: `tools/pads/`** (`gen_pads.py`, the part kit `kit.py`, `tall/gen_tall.py` and its
  helpers). Older copies under `design/pads/` are not the source any more: change the ones in `tools/pads/`.
- **After any change: `python tests/pads/regen.py --write`** runs both generators in a throwaway copy and writes
  the faces into `app/assets`. Without `--write` it only compares and ends `PADS OK` or `PADS FAILED`; CI runs that
  (`tests/ci.sh`), so a face edited by hand, or a generator changed without writing the faces again, fails the check.
- **Sideways:** `tools/pads/gen_pads.py`. Run by itself it writes `app/assets/pad_<F>.*` and
  `pad_index.json` **straight into app/assets, whatever argument you give**; the argument only moves the design
  boards (with no argument into `./project` under the current folder) and rewrites `pads.json` beside
  itself (both git-ignored). A healthy run prints the number of boards, three known lines (`SNES: Y overlaps B`,
  `SNES: X overlaps A`, `GameCube: A overlaps kidney Y`: box corners, the drawings keep a gap), then the board list.
  It always exits 0 unless a label or drawing rule is broken.
- **Upright:** `tools/pads/tall/gen_tall.py` runs `gen_pads.py`'s families in memory (it splits that file on the
  lines `BOARDS = []` and `# 32 How touch works`: never rename them) and writes `tools/pads/tall/out/` plus the
  boards (`board.html`, `sheet.html`, git-ignored). `regen.py --write` copies its faces into the app; by hand it is
  `cp tools/pads/tall/out/pad_*_tall.* app/assets/`. Layout rules and the board's history: `tools/pads/tall/NOTES.md`.
- A change to a family in `gen_pads.py` changes both faces: `regen.py --write` does both, then run the checks.
- A console's slugs are the `systems` list of its `board(...)`. The first board that claims a slug wins; a second
  claim is silently ignored. Faces stay flat in `app/assets`: a subfolder broke on Windows (aapt2 stored a backslash).

## What a control sends

`idx` in the json: a number is a standard gamepad button, the same position a RetroArch core reads as its RetroPad:

| idx | Gamepad | RetroPad | idx | Gamepad | RetroPad |
|---|---|---|---|---|---|
| 0 | south (A) | B | 8 | select | Select |
| 1 | east (B) | A | 9 | start | Start |
| 2 | west (X) | Y | 10 / 11 | stick clicks | L3 / R3 |
| 3 | north (Y) | X | 12-15 | D-pad up, down, left, right | D-pad |
| 4 / 5 | LB / RB | L / R | 16 | home: the app's game menu | never sent to the game |
| 6 / 7 | LT / RT | L2 / R2 | 17 | "extra" | **lost**: the app drops it, the stream server drops it from the https page |

- `"a2+"` etc.: a stick direction held as a button (N64 C buttons, ColecoVision 9 / 0). `"key:<name>"`: a keyboard
  key, which must be in **both** key tables (`StreamInput.keysym` and `phone.html` `KEYSYM`), or it silently sends
  nothing. `"mouse:1"` left, `"mouse:3"` right. `"pointer"`: a trackpad. On a console with a touch screen (3DS, Switch:
  `StreamTouchPad.touchScreen`) the app turns a trackpad into absolute points inside that screen and draws the
  pointer as a ring (`SeatPointer`): the seat draws none. Elsewhere it is the seat's relative mouse. **The Switch face has no touch pad or Touch key** (Michael, 2026-12-10: they bent the premier face out of shape; any touch for a phone beside a TV must not move a single button, and goes to him as a side-by-side first).
  **Nor have the DS and 3DS** (Michael, 2026-12-11, "Switch style"): every face is the console's buttons only. A touch
  screen is the bar's Touch: on the phone's own game screen the picture itself; beside a TV (the phone page, the app's
  controller screen) the whole controller area becomes one surface (`PadTouch.touchSurface`). How it touches is
  `PadTouch.touchKind` / `TouchFace.touchKind`: the DS by melonDS's own pointer (a trackpad with `stylus: [2, 3, 7]`:
  finger speed is the right stick's tilt, back to 0 when the finger stops, a tap is R2), so any player on any TV; the
  3DS, Switch and Vita by the TV's mouse (`m,` / `mb,` on its page, room frame `0x56`), so the TV that started the game.
- A D-pad's idx is `[up, down, left, right]`. A stick has `axes` `[0,1]` (left) or `[2,3]` (right), optional
  `click`, optional `digital` (works as a D-pad).
- A face with any key, mouse or pointer control gets the keyboard-and-mouse seat (`StreamParty.padHasKeys`, which
  reads the **sideways** json). Lose those entries and the console silently loses its keyboard.
- In the TV's menus a phone's idx 0 is OK and idx 1 is Back (`Phones.buttonKey`).
- **Home (16) is the app's, never the game's, and it is not on any face** (Michael, 2026-12-09: "shouldnt it just go
  in the action bar?"): `gen_pads.py`'s `btn` drops idx 16 (`gen_tall.py` skips `Home` / `Guide`). Each page's bar has
  it instead: the app's bar has Menu; the phone page's bar has Menu (`#tvMenuBtn`) while it plays on a TV, sending
  what Home sent (`b,16` on the TV's page; room frame `0x52` on RomM's copy opened from a TV's QR,
  `docs/stream-protocol.md`), which opens or closes the game menu (`StreamMenu.homePressed`). Away from a TV the
  phone page's controller button (the pad icon: its controller settings) is its only menu. A real controller's
  Home / Guide still opens the menu; `StreamInput.externalInput` drops it as a safety net.
- `python tests/pads/check_faces.py --map <F> [--set tall]` prints a family's controls in words (gamepad and
  RetroPad names, OK and Back in the TV's menus) with the comments above its `board(...)` in `gen_pads.py`. Only 14
  of 49 families have such notes about their core; for the rest, use the core's own documentation. Which emulator
  runs a console: RomM's `/api/streaming/config` (`label`), read with the test account (skill `arcade-server`).
- Family names are case-sensitive everywhere (`NES`, `GameCube`, `PS4`: the file name after `pad_`).

## Spread: where each hand's pieces sit (one rule, never per face)

Every control has a `side` (`l` / `c` / `r`) in both jsons, and every drawn piece adds `var(--tl)`, `--tc` or `--tr`
to its `left` (a piece spanning both hands keeps each edge with its hand). `gen_pads.py` sets them at write time
(`sided_parts`: by the control a piece belongs to; pills, keys, trackpads, Home and small middle buttons are `c`);
`gen_tall.py` sets them per `put`. `PadTouch.place(map, W, {w, h, tall, scale, spread})` in `pad_touch.js` decides
how far each hand moves, the same for the phone page, `touchpad.html` (both ways up, `solid` too), the checks and the lab:
- The controller's settings are one strip under the bar on every page (`PadTouch.band`, words in `PadTouch.WORDS` /
  `VALUES`; the app's game menu > Controller > Settings and `TouchFace.SIZE_NAMES` etc. use the same words). The app's
  page sends a change through `ArcadePad.pref` (`TouchFace.setPref`), and the owner puts the face in again at once.
  Size (`PadTouch.SIZE`, `TouchFace.SIZE`, `Store.padSize`, `arcade.padSize`): sideways `PadTouch.sideScale`,
  upright the app's room (`stackedHeight` / `uprightHeight` with the size) and `opts.max` times it. Upright Size
  multiplies the size the window gives (`stackedScale`), so Bigger narrows the picture a little where the room under
  a full-width picture is what sizes the face (an open Fold); it used to cap only the phone's size, which a Fold never
  reached: all three sizes drew the same face (owner, 2026-12-10).
  Height (`Store.padLift`, `TouchFace.LIFT_DP`, upright only): the face is sized for the window less the lift and the
  lift lies under it inside the controller's room (`TouchFace.stackedRoom`); `touchpad.html` draws the stage on down to
  the view's foot, so the face's body fills it (it was an empty dark strip). On a phone the whole controller goes up;
  where the room is tight (a Fold) the face is drawn a little smaller instead.
- The player's Spread (the settings strip, the app's game menu;
  `Store.padSpread`, `arcade.padSpread`): 0 Wide (as drawn), 1 Auto (default), 2 Close, 3 Medium (added 2026-12-10,
  numbered last so kept choices keep their meaning). A tap goes Auto, Wide, Medium, Close (`PadTouch.ORDER` /
  `PadTouch.next`, `TouchFace.SPREAD_ORDER` / `next`; the unit test `SpreadHasAMediumStepAndKeepsTheOldChoices` keeps
  the two in step). Medium is halfway between Wide and Close: 17 mm, drawn down to 92.5 % at most; over the game 17.5 mm
  from the edge and 87.5 %. Auto is a fixed 24 mm target, not a pick between the others.
- Auto moves each hand in until its main controls' centres (D-pad, sticks, face buttons) are 24 mm in from the
  screen's side (Close 34 mm), never closer than 10 design px to another hand's piece (`room`), and the left and
  right hands' drawings never closer than `HANDS_GAP` (28 design px, about 4 mm on a 16:9 phone: at 10 the Switch's
  D-pad well and right stick collar nearly touched, which no real controller does; 2026-12-13). Pieces as drawn
  count, not only their touch boxes: each json has `ink`, the boxes each hand draws (D-pad wells, button sockets, the
  SNES plate; `drawn_boxes` in `gen_pads.py`, both generators write it). Drawings keep 10 px, or as close as the face
  draws them if that is less (Michael, 2026-12-10: the upright SNES D-pad ran into the button plate). Close may also draw
  the face down to 85 % to get there. Held upright Auto may draw it down to 95 % (`TALL_AUTO_SHRINK`): upright faces
  are packed edge to edge, so their hands can't come in otherwise. Millimetres are css px / (160 / 25.4).
- Upright on a wider screen the spare width goes between the hands; Wide leaves them at the edges as before.
- **Sideways in the app, over the game** (`touchpad.html` not solid; the app gives the picture's shape as `pic`,
  `StreamTouchPad.sideways`), `place` hands off to `offPicture`: each hand moves on its own, in by Spread only up to
  the picture's edge, out toward the screen's edge until clear of the picture but no closer than 15 mm (Wide) or
  20 mm (Auto) from a main control's centre to the edge, and the face drawn smaller (Wide 85 %, Auto 90 %, never a main
  control under 7.5 mm) when that is still not enough. Close keeps the thumbs first and ignores the picture. A hand
  drawn closer to the edge than the floor comes in to it, but never onto another piece: it stops `GAP` short of the
  middle pieces beside it and `HANDS_GAP` short of the other hand (`rooms`; 2026-12-14: on a 640 x 360 phone the
  WonderSwan's X2 lay on Y4). `reach.mjs` shows such a hand as "edge" on the 16:9 phone: nearer the side, not on a key. The phone page (no picture) and upright are unchanged.
  Measured 2026-12-08 over a 4:3 picture: Auto covers 12 % of the picture on average (was 17 %), Wide 10 % (was 16 %).
  Two-stick faces (PlayStation, N64, Xbox, Switch, PS4) gain least: their sticks are drawn toward the middle, so the
  hand as a whole can't clear the picture.
- **Sideways with a DS or 3DS's lower screen on the controller phone** (`PadActivity` + `PadScreen`, Touch on, by a
  TV that touches for it; `touchpad.html` option `shell`, Michael 2026-12-11: it should look like the console's
  lower half, the display dead centre with a little margin, the buttons out at the edges). The face's own backdrop
  is drawn solid over the whole screen with a hole for the touch screen (`TP.hole`), not see-through. `offPicture`
  puts each hand `SHELL_EDGE[spread]` css px from the screen's edge (Wide 20, Auto 24, Medium 40, Close 60: Close
  never puts a button on the screen here). The app then sizes the touch screen from what the page really drew
  (`A.drawn` -> `TouchFace.drawnFace`, `PadScreen.between`): in the middle always, as wide as the nearer hand
  allows, both sides alike, so hands further out mean a larger screen. Select with no free bottom corner on its
  side (the 3DS: the D-pad is there) goes beside Start (`tuck`). The Screens pill is left out (`noScreens`).
  **The body has a hinge strip** (Michael, 2026-12-14: the flat slab "didn't look like a DS", a 3DS's ZL stacked over L
  "won't fit well"): 52 css px along the top (`#hinge`, `PadTouch.HINGE`, `PadActivity.HINGE_DP`: keep the three the
  same), the bar in its middle, never folded, and the shoulders side by side in its corners (`tuck`, narrowed to fit
  beside the bar). The screen lies under it in a shallow tray (`#frame`'s shadow). Select goes beside Start under the
  buttons, else the left corner, else over Start (a 3DS on a 640 px phone). `PadScreen.between` takes the hinge as
  `top`, and its sizes are Android dp (`Look.dp`), which are the page's css px; `Look.px` is design px and made the
  hinge half as tall as drawn.
  To look at it: skill `arcade-two-device`, "The app as a controller", a DS game, the bar's Touch, turn sideways;
  the pictures of the first pass are `tests/device/shots/secondscreen/` (git-ignored).
- **The phone emulator's software decoder smears a moving lower screen** when started with its hardware decoder off
  (`-feature -HardwareDecoder`) and the host lets frames go: fixed in the app (`DecodeGate.chainOnly`), but the
  picture then freezes between keyframes there. That is the emulator, not the feature: judge smoothness on a real
  phone.
- **The pieces that move on their own** (same screen, `pad_touch.js` `tuck`, Michael 2026-12-08: "the triggers should
  hug the top"): the shoulder buttons go up against the top edge and into the bar beside the picture, side by side
  when they fit, else stacked (the outer one, a trigger, on top), as wide as the bar but never under 12 mm; with no
  bar (16:9) they still hug the top, side by side. Select (left) and Start (right) go down
  into a bar's bottom corner, only where the bar has room clear of every other piece. A way that would touch another
  piece is not taken. `place` returns them as `sh.m[n] = [left, top, width]` design px; the page sets
  `--m<n>x / y / w`, which `gen_pads.py` (`MOVED`) adds to those pieces' left, top and width, and `frame` moves their
  touch areas the same. The stage is `overflow: visible` there: a moved piece may sit above the face. The bar's folded
  purple line sits at the top's middle, the corners being the shoulders'. While the bar is open (a few seconds) it
  lies over the left shoulder buttons. With them: Auto covers 10.4 % of a 4:3 picture on average (12.0 % before),
  Wide 8.7 % (10.2 %); 16:9 Auto 12.6 % (13.6 %).
- A check that compares the json's places with the page must add each hand's move: read `--tl` / `--tc` / `--tr` off
  `#stage` (faces.mjs and padcams.mjs do; a raw-json check fails as soon as Auto moves anything).
- **Sideways with nothing behind the face** (the phone page, the app's controller-only screen, Close over the game;
  Michael 2026-12-09: no "shrink the whole interface like in MS Paint and leave it floating in the middle"): the
  pages give `place` the scale the height allows, at most `PadTouch.SIDE_MAX` (1.15: a phone's size, so the buttons
  stay thumb-sized on a tablet), and `place` puts the spare width between the hands (`extra`, as upright); on a
  screen narrower than the face the hands come together as far as their pieces allow (`room(.., raw)`) and its middle
  pieces stay on the screen (`edgeRoom`: they move by half of what is missing, so a keypad tray or a key row drawn
  near a side slid off it; 2026-12-14), and only then is the face drawn smaller. The stage is drawn `844 + extra` wide (its backdrop stretches) and always at the bottom;
  the phone page's bar is the screen's top, full width. Over the game the face is never wider than the screen.
  `phonepage.mjs` shoots the phone page on a 16:9 phone, a tablet and a window too.
- **To change how controllers sit, change the numbers or the rule in `place`, not a face.** Then run `reach.mjs`
  and compare its flag counts before and after.
- **Upright, the bar rides on the face.** The app sizes the controller's room for the face at full size; Spread then
  draws it up to 5 % (Auto), 7.5 % (Medium) or 15 % (Close) smaller. That room is above the bar, clear (`--bt`,
  `touchpad.html` `rise`); it was a dark strip between the bar and the shoulders on 56 of 58 faces (2026-12-15).
  The chat's sheet and the menu's bar keep the bar at the view's top.
- **Upright on a phone (360 to 412 dp) there is no room to move**: the upright faces are drawn edge to edge, so
  Auto barely moves them (D-pads and sticks about 6 to 10 mm from the side). Only Close helps (by drawing smaller).
  Fixing that means more margin in `gen_tall.py`'s layouts.

## The pad lab and the reach score

- `node tests/pads/reach.mjs [assets] [--family F] [--set wide|tall|both] [--spread 0|1|2|3|all] [--pic 4:3|16:9|0] [--json out]`: every
  face on six screen sizes (16:9 phone, phone, long phone, Fold closed and open, tablet) with the real `place` rule,
  in mm: reach (main controls' centres in from the side), span, smallest main control, the move and the scale;
  flags `edge` (< 15 mm), `small` (< 7 mm), `shrunk`. A few seconds, no browser. The last line counts the flags per
  Spread: a change should not add any. Sideways it also gives `cover`, the % of a picture of shape `--pic` (default
  4:3, as the app over the game) under the face's pieces, with a summary line per Spread: a change should not raise it.
  It measures geometry; it does not judge comfort.
- **Tapping the app's real page in a browser** (no device, no seat): open any page of the lab's server, fetch
  `/app/assets/touchpad.html`, put `<base href="/app/assets/">` and a stub `window.ArcadePad` (its `b(i, v)` logs
  presses; `ready`, `keep`, `bar`, `chat` and the rest empty) at the top of its head, `document.write` it, set the
  viewport (`resize_window`, 915 x 412 a long phone), then `TP.load(html, json, {tall: false, see: .8, pic: 4/3,
  spread: 1})`, add `fold` to the body, and dispatch pointerdown / up at each `[data-c]`'s centre: every control
  must send its idx. Done 2026-12-08 for all 49 faces at 915 x 412 and 732 x 412, 4:3 and 16:9.
- `tests/pads/lab.html`: the same faces drawn on those screens (phone page, app over a picture, upright under a
  picture), Spread picker, a purple band 15 to 40 mm in from each side where thumbs work easily, a dot on each main
  control, the numbers under each screen. Serve the project root (`python -m http.server 8791 --bind 127.0.0.1`)
  and open `/tests/pads/lab.html#family=GBA&set=app&spread=1&pic=4:3&devices=phone-long,fold-open` (`devices`
  optional; `pic` the game picture's shape under "app over the picture").
  The address names what shows; a change of address alone does not reload the page.
  Its upright view keeps the face at its phone size, and the app's own fitting (`TouchFace.stackedScale`) can draw it
  a little smaller. A person looking at the faces should start here.

## The review, in order

Run everything from the project root, in Git Bash (`cmp`, the `/`-paths; with `MSYS_NO_PATHCONV=1` where an
argument starts with `/`). A review of a few families runs each tool once per family (`--family` takes one).

1. **Static check, both sets** (under 15 s, no device):
   `python tests/pads/check_faces.py [-v] [--family F] [--set wide|tall|both] [--assets DIR]`. It checks: the same
   controls on both faces (name and what it sends, counted), inside the stage, thumb sizes, gaps, every point of a
   drawing presses its own control (a port of `pad_touch.js`'s `score()` / `hit()`), the slug map, every html element
   has its json control and back, the upright `side` and a pill's turn agree between html and json, idx well formed,
   nothing past button 16, every key in both key tables, every upright face 390 wide. Exit 0 clean, 1 on a failure,
   2 on a bad argument. KNOWN near-misses (GameCube A, SNES corners) are listed, not failed; a KNOWN line that stops
   showing up is a warning. It reads positions from the json only: a button moved in the html alone passes here
   and is caught in step 2. `-v` prints numbers per face. It checks that an idx is well formed, not that it is the
   right button for the console: that is step 4.
   Also `python -B tools/pads/tall/check_tall.py` (checks `out/`, the upright source; all 49 families, no options,
   about a minute) and `python tests/pads/regen.py`: every face in `app/assets` is what the generators write
   (CI runs it too, so drift between a generator and its faces fails the check).
2. **Browser check, every control pressed** (about 5 minutes for everything, seconds per family, needs Chrome):
   `node tests/device/faces.mjs app/assets <scratch>/faces [--family F] [--set wide|app|tall|solid|both|all] [--shots]`.
   `wide` is the phone page (`phone.html` with a pretend hub), `app` the app held sideways (`touchpad.html` at
   915 x 412, also checking nothing sits under its bar), `tall` the app upright at 390 and 820 wide, `solid` the
   controller-only screen (`touchpad.html` with `{solid: true, hide: false}`: sideways drawn whole, its empty top band
   under a full-width bar strip, and upright at 390 and 820); `all` (the default) runs the four. Each control is touched at the centre of its drawing: what the page sent must match its
   idx, its own drawing must light (else the report names the one that did), and the drawing must sit within 6
   design px of its touch area (drawings sit up to 4 px off for their depth). Upright it also checks each drawing
   moves with its touch area on a wide screen. A slow tap is tried again up to three times and counted. `--shots`
   gives `wide-`, `app-`, `tall-<F>-390` and `tall-<F>-820` pictures (the `app-` ones look pale: the see-through face
   over a white page). The `app` set also notes `in the cameras' corner: <control>` for any control (not a
   shoulder) drawn under the first camera tile (RoomMedia, top right); a note, not a failure. Three more views are
   measured without pressing ("fits"): the phone page and the controller-only screen on a 16:9 phone (667 x 375),
   where nothing drawn may end past the left or right edge, and the app over a 4:3 game on an 800 x 360 phone at
   Auto, where no control may lie on one of another hand (2026-12-14: a face wider than the screen slid its middle
   pieces off both sides; the Genesis's X stayed behind under Y). Keep the out folder in scratch, not in the repo. A healthy run's summary has
   `fits 0 out`, `0 script errors` and `0 families with problems` (then the run time) and exits 0. It tests the working copy:
   say so when `app/assets` holds uncommitted edits.
3. **Look at them.** `reach.mjs` first (where things land, in mm), then the pad lab for the families it flags, then
   the pictures from step 2, and for the upright set the boards: `tools/pads/tall/render.mjs`
   always overwrites `tools/pads/tall/shots/`; for a review that must not write there, copy `render.mjs`,
   `board.html` and `sheet.html` to scratch and run the copy (the pages are self-contained). Board pictures older
   than `sheet.html` are stale. A family's sheet: search the `data-shot` blocks in `sheet.html`. For a full review
   of all families, a team of reviewers, each with one sheet of faces, the sideways originals and the touch maps,
   and every finding handed to a second reviewer told to refute it (the upright boards: 63 findings held, 19
   thrown out); for a few families one reviewer is enough. Look first at: anything
   but a shoulder in the top-right corner of the app's sideways face (design x 700-844, y 0-110: friends' camera
   tiles lie there over the pad), merged button sockets, labels on the frame line, two things one thumb works together placed under the same thumb, Home
   within reach of a stick, a tight middle column, a banner covering a control.
4. **Meaning.** For a changed or new family, and in a periodic review for each streamed one:
   `check_faces.py --map <F>` against what the console's core reads (the `gen_pads.py` notes where there are any,
   the core's own documentation). Faces have been wrong this way before (see Traps).
5. **In the app** (the phone emulator `$PHONE`, skill `arcade-verify`): install, Debug mode on (Settings, Updates &
   about), open a game. `adb shell settings put system accelerometer_rotation 0` then `user_rotation 0` (upright)
   or `1` (sideways). On the phone emulator `adb shell input tap` works (never on a TV); `dv`-style screenshots
   shrunk to 1200 are half size, so double what you read off them. With Debug mode on, the pad's web view is open
   to DevTools and the event log says `Touch controller: player N (<Family>)`.
6. **A press reaches the game.** The whole path at once: `tests/device/fingers.mjs <serial> <scratch out> --ssh
   <server host> --seats /streaming=<seat 1>,/streaming2=<seat 2>` (names in `.claude/OPERATOR.local.md`, run
   with `MSYS_NO_PATHCONV=1`) with a game running in the app (Debug mode on, controller shown): it presses every
   control of the face by real touches, upright and sideways, while `sdl_watch.py` runs in the game's seat, and
   prints per control what reached which player's pad, `ok` / `BAD`, plus a picture of each side. Keys, mouse and
   trackpad print `--` (they reach the seat as a keyboard or mouse, which the watch doesn't see). About a minute
   per family once the game runs. A `BAD` that moves to another control on a second run is the emulator (slow
   `adb` swipes, a stalled emulator GPU on a busy PC), not the face; one that stays put is real. Turn the
   emulator's Mic and Camera off on the controller bar first, and stop other emulators: less load, fewer of those.
   **Start the phone emulator with `-feature -HardwareDecoder`** for this. Its own H.264 decoder
   (`c2.goldfish.h264.decoder`) decodes on the PC's graphics chip; with it, a long run crashed the emulator ("bad
   color buffer handle", then access violations in `qemu-system-x86_64`, every time a PlayStation game played),
   stalled it, and lost about one stick click in three and some stick drags. With the feature off the app uses the
   phone's software decoder (`c2.android.avc.decoder`, the log's "Native stream: picture ... decoder" line says
   which): no crash, and every control landed. `-gpu swiftshader_indirect` and `-no-window` did not help. One
   exception: Switch (Eden) shows "No picture" with the software decoder (its loading screen sends 2 or 3 frames in
   10 s and that decoder holds them back); test Switch with the feature on. By hand instead: press on the phone emulator, or `tests/device/padtest.mjs`
   (the sideways phone page only, from the game's phone code: `Label`, `Label#2` for a repeated label,
   `drag:Label:dx:dy`), and watch the game or run `tests/server/sdl_watch.py` during the stream (its header says
   how). `tests/server/sdl_pads.py` lists the seat's four virtual pads, also on an idle seat; fewer than four means
   the input hook did not load. Seen: A 0, B 1, X 2, Y 3, Select 6, Start 7, D-pad as hat; a game's host on pad
   0, a phone guest on the pad of its seat. What the emulator then does with it is the emulator's binding on the
   seat (skill `arcade-server`).
7. **The server's copy.** RomM serves `phone.html`, `friend.html`, `pad_touch.js`, `pad_kit.css`, `pad_index.json` and the sideways `pad_*`
   files to phones away from the TV, at the away address plus `/arcade-tv/` (in `.claude/OPERATOR.local.md`).
   `node tests/device/servercopy.mjs <that url> [assets dir]` (from the project root) compares all of them with
   `app/assets` by SHA-256, reading only. It ends `N files: N same, 0 different, 0 missing` and exits 0; a `.json`
   or `.js` the server answers with a web page counts as missing (an `.html` only when it is the server's
   not-found page). Compare an older version with `git show <commit>:app/assets/<file>`, not `git archive`
   (line endings differ).
   Any sideways change means uploading again: a server change, so it needs the owner's yes. `?v=` only stops a phone
   using its cached copy; it uploads nothing. `release.ps1` runs this comparison and refuses a release while the server's copy is stale.
   **The public gallery** (`docs/controllers/`, live at the project's GitHub Pages site under `controllers/`,
   linked from the README and the landing page) is a copy too: after any face change run
   `python tests/pads/make_gallery.py` from the project root and commit `docs/controllers/` with the change. It was
   left behind for the DS, 3DS and Game.com faces from 2026-12-11 to 2026-12-13.
8. **Write it down.** Findings fixed: `design/history.md`. Findings left: `design/backlog.md`. What only a person
   can check: `design/untested.md`.

## Traps already paid for

- **The app's sideways bar folds away.** Over the picture (`touchpad.html`, not `solid`) the bar slides up 4 s after
  it was last needed and leaves a purple line at the top left (`#grip`); a touch on the line brings it back; a new
  message puts a dot on it. It never folds while the game menu or the chat is open. Folding tells the app nothing:
  the page keeps saying the bar's own right edge (`A.bar`) and does not lay out again. Paid for: reporting the line's
  edge moved the app's message strip (`StreamActivity.noteSlot`) left over the L shoulder, which then lost every
  touch, and re-laying out at the fold dropped a press under way (fingers.mjs, GBA L, 2026-12-08).
  On Git Bash pass `MSYS_NO_PATHCONV=1`, or `--seats /streaming=...` turns into a Windows path ("the game is on
  /streaming, which --seats does not name"). Many presses "got nothing" with "Stream room: the connection dropped" in
  the log is the emulator's stream, not the face: run plain main the same way before blaming a change.
  `fingers.mjs` waits `FINGERS_SETTLE` ms (default 3500) after turning the screen: 9000 presses after the fold. Pictures of the `app` set taken
  in the first 4 s show the bar.

- **Faces must send what the core reads.** The 0.17 audit found eight wrong: Atari 2600 without Reset / Select,
  5200 fire swapped, ColecoVision keypad, Spectrum fire, WonderSwan's Y pad, Virtual Boy's right D-pad, the NGP
  stick (digital), the DS stick click (melonDS closes the lid). Arcade labels fit Street Fighter layouts only.
- **GameCube:** the face follows Dolphin (B west, X east). Do not change the seats' `GCPadNew.ini`: pads 2 to 4
  only look different.
- **DS / 3DS:** touch is its own control; test it apart from A (on the 3DS, Touch and A once both fired).
- **The 3DS face is a New 3DS** (2026-12-11): C-Stick (right stick) and ZL / ZR (triggers), because the seats' Azahar
  binds them (`docs/stream-protocol.md`, the 3DS line). The four buttons sit no lower than they do: beside a touch
  screen (`shell`) Select and Start go under them, and a lower diamond squeezed them against A and B. The C-Stick
  makes the right hand wider, so the lower screen on the controller phone is a little narrower than a DS's.
- **`check_tall.py` reads the sideways faces from the main folder's `app/assets`**, also when you work in a worktree:
  a sideways face changed only in the worktree is reported as "not on the sideways face". Run it with its `ASSETS`
  pointed at the worktree, or after the change is on main.
- **One pressed button is drawn in.** Most faces draw one button already pressed (a design-board demo baked in);
  it still darkens when pressed. Known, not a bug unless the owner says so.
- **`check_tall.py` must follow `pad_touch.js`.** It and `check_faces.py` carry a copy of the touch rules; change
  the rules and change both copies, or their "pass" means nothing. (`check_faces.py` copies only `score()` / `hit()`;
  `check_tall.py` runs `pad_touch.js`'s own `place()`, so `room()`'s gaps need no copy.)
- **Every part is drawn by the part kit** (`tools/pads/kit.py`, "Tactile", matte; Michael 2026-12-13). Its shared CSS
  is `app/assets/pad_kit.css`, written by `gen_pads.py`, loaded once by `touchpad.html` and `phone.html` (and the
  pad lab, the gallery, the upright board); a face's html carries only each part's colours as CSS variables. A face
  opened without it draws as bare boxes. A press is one class, `on`, on the control's root (`pad_touch.js visual`);
  a D-pad adds `data-dir` (u, r, d, l, two letters on a diagonal); a stick tilts its `[data-cap]`. Over the game the
  stage gets class `og` and `--see` (the player's Over the game: .3 / .62 / .8): caps turn to glass, labels white,
  plates, wells and `.deco` hidden. The PhoneHub serves `pad_*.css` too; the server's copy needs `pad_kit.css`.
- **Rules the 2026-12-14 polish round put in the generators** (change the rule, never one face):
  - *Press:* one glow rule (`kit.glowc` / `bloom`): a coloured cap glows in its own colour, everything else white
    (on a light shell a soft dark glow under a white bloom, `NEUTRAL_GLOW`: it has to hold about 1.5:1 against the
    shell 10 px outside the socket, past the thumb, as a coloured glow does); no app accent on a face. A pressed
    D-pad tilts as one piece toward the pressed side (CSS on `.capg`; the PlayStation's four keys sink one by one),
    the arm shades from the hub out, and the well's rim lights as an arc beyond the thumb (70° for one direction,
    one arc across both arms on a diagonal; round the key's outer end on the PlayStation), in the ring's own
    strength, ending inside `HANDS_GAP` so it never reaches the other hand's stick.
  - *Light on light:* a pale cap on a pale shell of nearly its tone gets its form from `cap_vars` (`light_on_light`):
    a top that falls from near white to a clear shade, a wide soft core shadow low on the cap, a longer contact
    shadow, a fainter edge and a shallower socket, still matte. Form on the cap and under it, never a darker line
    round it: that reads as an outlined circle. The Wii's white buttons are the test.
  - *Letters:* `Board.finish` picks each cluster's ink (white where it reads, else a deep shade of the cap's hue); no
    per-face letter colours. A word on a round cap is one size (`WORD`); a one-word shoulder label is in capitals.
  - *Shoulders sideways:* `SHOULDER_ROW` keeps every shoulder socket 12 under the bar.
  - *Pills:* `above=True` prints the caption over the pill (NES, DualShock 4); `shape='rect' | 'arrow'` are the first
    DualShock's SELECT and START. Sticks: `nub=True` (a `NUB` px nub in a thumb-sized box), `disc=True` (slide pad),
    `knob=True` (a short stick's dome), `arcstick(round_=True)` (a round boot, no octagon).
  - *Over the game:* dark glass (`og_glass`, L at most .30) with the console's colour in a 2 px ring and the letter;
    keys take the lightest glass so a keypad on the picture lets it show through. Nothing is moved or hidden for
    it (Michael, 2026-12-14: covering the game is sometimes unavoidable; best effort only). Every HTML label there
    has a real 1 px dark outline under its halo (four shadows; on a key's light glass over a bright frame the halo
    alone was not enough), a drawn legend (the keypads' `*`) a halo stroke (`.gh`) under a `currentColor` stroke.
    A plate that keeps an outline there (`panel(og='line')`, the WonderSwan's) is not `.deco`: the pages hide
    every `.deco` over the game.
  - *Upright insets:* `gen_tall.py` `SIDE` (14) from the left, right and bottom edges, `EDGE` (12) from the top;
    `put()` holds a piece to it, `row()` narrows a row to it, `FOOT` adds 2 under every face but the frozen Switch;
    `check_tall.py` `INSET_SIDE` measures it. Only top-level Board calls are replayed upright: a text drawn inside
    another brush (`slider`) has to be printed again with `t.text`.
  - *A middle decoration counts as ink for Spread* (`drawn_boxes`): the Wii U's screen outline is no wider than − and
    + under it, or Close draws the whole face smaller (`reach.mjs` showed two new "small"). A turned piece counts as
    the box round it as drawn (turned, round corners): the WonderSwan's plates stand on a corner.
  - *Sides:* a small button in the middle band is a middle piece (Start, − and +) unless it belongs to a hand's
    cluster of buttons (`cluster_sides`: the Genesis's and Saturn's X); upright, `side=` on `put`.
- **The key tables are two:** `StreamInput.keysym` and `phone.html`'s `KEYSYM`. A key added to one only works on
  one path. The unit test `ThePhonePageAndTheAppKnowTheSameKeys` fails on any difference in names or numbers (it
  runs on every commit that touches `app/`): add a key to both.
- **Fake-phone scripts drift.** `padrun.sh` walks the game menu by keys (Party tab > first free seat > A phone for
  the QR; bottom of the Game tab > Quit without saving > yes). A menu change moves them: it stops at "NO QR" and
  says "STILL IN THE GAME" rather than press on; fix `QR_KEYS` / `QUIT_KEYS` then. It assumes the host alone with
  player 2 free. Run one script at a time: they share ports and output files.
  Ports in use: phonepage 8765 / 9333, lanphone 9334 (and 9222), padtest 9335, faces 8767 / 9339, render 9347,
  dbg 9361, fingers 9373, WebView DevTools 9222.
- **Emulator pictures lie.** The phone emulator's video decodes with glitches and its camera video is black; the
  game menu looks zoomed in its screenshots. None of that is a face problem.
- **A console without a family gets Default.** Add its slug to the right `board(...)` in `gen_pads.py`.
- **PS4's Touchpad sends 8 (Back), as Share does.** The seat's pad is an Xbox 360 pad with no touchpad, and
  shadPS4 reads its Back as the touchpad press (17 was dropped by the app). PS4 is not on the server's streamed
  list yet: when it is, check a touchpad press in a game that uses it (step 4).
- **Open findings as of 2026-12-06** (so a review knows they are not new): Switch's Capture was dropped (no game can read it) and the WiiU sticks were nudged off X. The server's copy is
  behind until the upload after the next release (the owner said yes): `phone.html`, `pad_touch.js`,
  `pad_index.json` and the changed sideways faces; until then phones on RomM's copy still send Home to the seat.
- **The top right of the app's sideways face is the cameras' corner** (touchpad.html moved its bar left for it).
  Atari 2600, Atari 5200, Arcadia, Supervision and 3DS were laid out to the edges with that corner kept clear;
  the R / RB shoulders already there are the accepted exception.
- **The phone page places its cameras around the face.** On the https copy, while playing, friends' pictures and
  your own sit in a strip (`#padCams`) where no touch reaches (`PadTouch.at`), no drawing and no note is; with no
  room, fewer or none show. A face that fills its middle shrinks or hides them: after changing a face run
  `node tests/device/padcams.mjs app/assets [--family F]` (no TV; every tile clear of every touch area, at six
  sideways sizes and two upright).
- **Each tool has its job.** `faces.mjs` proves what a touch sends and lights on the page; `check_faces.py` that the
  faces agree and every key name exists; `fingers.mjs` that a finger in the app reaches the right pad at the seat.
  Whether an idx is the right button for the console is a person's step 4.

## What only a person can judge

Thumb reach and size on a real phone (closed and open Fold), D-pad diagonals, the floating stick, sliding between
buttons, vibration, the finger-to-game delay, a real phone browser (Android and iPhone), and whether a button
means the right thing in a game without on-screen hints. Put each on `design/untested.md` with what a pass looks
like; don't mark it done from a simulation.

## What counts as done

Both checks pass (or every failure is explained and written down), the browser check has pressed every control of
every changed family in both sets, the changed faces have been looked at, a changed family's meaning was checked
against its core, a press was seen reaching a game when the mapping changed, and the server copy is either the same
or waiting on the owner's yes, said out loud.
