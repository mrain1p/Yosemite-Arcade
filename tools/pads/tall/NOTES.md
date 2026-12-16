# Upright controller faces: notes

Made as design boards for Michael's yes; since c19b95b (2026-12-05) the app uses them: `out/pad_*_tall.*` are copied by
hand into `app/assets/` (`cp out/pad_*_tall.* ../../../app/assets/`). How to review both sets: skill `arcade-pads`.

## Files

| File | What |
|---|---|
| `board.html` | The board for Michael: every face in an outline of the closed Fold, picture on top; the open Fold at the end |
| `sheet.html` | Every face at full size with its touch areas dashed (for checking, not for Michael) |
| `gen_tall.py` | The generator. `python gen_tall.py` writes `out/` and both pages |
| `out/pad_<Family>_tall.html` / `.json` | The face and its touch map, same format as `app/assets/pad_<Family>.*` plus `w`, `h` and a `side` per control |
| `check_tall.py` | The check (below). `python check_tall.py -v` prints the numbers per family |
| `make_board.py`, `render.mjs` | Build the two pages; render them to `shots/*.png` with a headless Chrome |

## How it is built

- `gen_tall.py` runs the family descriptions of `../gen_pads.py` in memory (its "write the files" part cut off) and records
  every drawing call. Each family then has a short layout function (`@lay('NES', 272, ...)`) that places each control
  again with the sideways generator's own drawing code: same colours, labels, `idx`, look. Only places and sizes change.
- A control the layout does not place stops the run, so nothing can be dropped by accident. The check proves the
  same set of controls on both faces.
- Printed labels (A / B under Game Boy buttons, "Start" under the N64 button...) follow their control.

## The stage

- **390 wide.** An upright phone is 360 to 412 dp wide. So one unit is about one dp, and the sizes below are close to
  real finger sizes. On a narrower screen everything shrinks with it: 360 dp gives 0.92, so a 44 button is 41.
  The closed Fold's width depends on the model (older ones are narrower, about 345 dp: 0.88); read it off his phone in
  step 0 of the plan. If it is that narrow, the smallest buttons (44) are the ones to watch.
- **Height per family, 240 to 460.** A fixed height would waste picture on simple pads: a NES needs 272, a two-stick pad
  about 400, the Amiga 460. The face sits at the bottom where thumbs rest; the picture takes what is left above the
  small bar. On the closed Fold (about 390 x 910 dp) a 4:3 picture gets its full width up to a face of about 520,
  so every face here leaves the picture at full width there.
- **The open Fold** (about 750 x 870 dp, almost square): the same face, not a bigger one. Each control carries a `side`:
  left-hand pieces stay at the left edge, right-hand pieces move to the right edge, middle pieces stay centred
  (`--tr` / `--tc` in the html; the app would add the same offset to `x` for touch). Each thumb finds its buttons at
  the same place as on the closed phone. The board shows this for six families and compares it with today's sideways
  face shrunk under the picture (smaller buttons, a slightly bigger picture).

## Rules used

- Left-hand group and right-hand group side by side, middle gap closed; shoulders and triggers in one row on top
  (four across for two-trigger pads, two wide ones otherwise); Start / Select under or between the groups.
- Thumb sizes: main buttons 50 to 112 across; small buttons (Home, Capture, round Start buttons, the N64's C buttons,
  the WonderSwan's second pad) 44 to 48; the GameCube's curved X and Y are 38 thick but long; D-pads 130 to 150;
  sticks 100 to 150 (the floating stick grabs where the thumb lands anyway); keys at least 44 x 40; Start / Select
  pills at least 56 x 28; shoulders 40 high. At least 4 units between drawings; button sockets do not touch.
- The real pad's arrangement wherever it fits: Nintendo A right / B bottom, PlayStation symbols, Sega's two rows of three,
  SNES plate, GameCube A with X / Y around it, N64 C diamond above A / B.
- Two-stick pads: the main pieces in the upper row (left stick or D-pad as on the real pad, the face buttons), the second
  pieces in the lower row (D-pad or left stick, right stick), spread apart so the thumbs do not meet, Home / Select / Start
  down the middle.
- Keypads: beside the stick (3 x 4) when the right side is free, otherwise as two rows of six underneath.
- Home computers: the Commodore face keeps stick and fire on top, keys below (it is only 316 high). The tall ones (Amiga,
  Atari ST, MSX) are turned round: keys on top, the mouse pad across the full width in the middle, stick and fire at the
  bottom, because on a face 400+ high the top is out of reach for steady play.
- Where a thumb works two things together, they go to different thumbs (3DS: hold Touch with the left thumb, drag on the
  pad with the right).
- **One inset (2026-12-13, review N4 / S7):** everything drawn (sockets, rings, collars, caps and their ledge, captions,
  printed words, plates and trays) keeps 12 (`EDGE`) from all four edges of the stage. The shoulder row's sockets start
  at 12, so the body starts at `O = 63`; `sh4` is 80 / 74 / 74 / 80 wide with its sockets 6 apart, `sh2` two of 150
  (156 before: 150 keeps the gap between the hands, so Close and Medium can still bring them in). A caption under the
  bottom row gets height added to the face, never a smaller control. Drawings of two controls keep 6 apart (a caption
  10), as sideways.
- **D-pad socket s + 14 upright** (`DPAD_WELL`; sideways s + 22), so the left hand keeps its margin without a smaller
  D-pad.
- **The json's `ink`** (what `pad_touch.js` `room()` keeps apart) has each pill's socket and caption upright too, as
  sideways: a Spread never slides a caption under the other hand's pieces.
- **A piece that spans both hands** (`panel(..., span=True)`: the NES plate, the Arcade panel) follows both: its left by
  `--tl`, its width by `--tr - --tl`, so on a wide screen it stays as far from both edges.
- **Keypads** (`keypad()`): rows of six keys 52 wide on one tray, 8 round the keys and 8 under their ledge; digits read
  1 to 9 in order (SCV: 1-6 / 7 8 9 0 CL EN).
- **The Switch is frozen** (Michael: no Switch control moves or resizes): it keeps the first shoulder row (sockets 5 from
  the edges, ZL / L and R / ZR sockets 2 into each other). The check reports these as known, not failed.

## The check (`check_tall.py`)

Per family, against the sideways json in `app/assets` (read only): the same controls (type, idx, axes, click, label,
colour); every drawing 6 units inside the stage; the minimum sizes above; at least 4 units between any two drawings;
and, with a port of `phone.html`'s own touch rules (`score()` / `hit()`), every point of a control's drawing presses that
control and nothing else. Touch areas are larger than the drawings and may meet between two controls (the page gives
the point to the nearer one), but none reaches into another control's drawing.

Since 2026-12-13 it also reads what each face draws (`out/_ink.json`, written by `gen_tall.py`, the same outlines
`gen_pads.py`'s own drawing check uses) and checks:
- **inset**: every drawing, captions and plates included, 12 inside all four edges;
- **drawn**: two controls' drawings 6 apart (a caption 10), every printed letter nearest its own control, wordmarks 6
  from controls, no plate edge through a control;
- **span**: a piece that follows both hands has equal gutters (within 2) at 820 wide, every Spread (with
  `pad_touch.js`'s own `place()`);
- **keypad**: the digits 1 to 9 of a keypad read in ascending order;
- **rows**: three or more like pieces (buttons, pills, keys) evenly spaced on one line stay evenly spaced (within 2)
  under Auto at 360, 390 and 412 wide (shoulder rows part with the hands on purpose).
**Result: 58 of 58 pass** (the Switch's 8 drawn / inset lines are reported as known).

The phone page's touch rules are unchanged: it reads `x`, `y`, sizes and `idx` exactly as today. The app reads the
stage size from `w` / `h` and applies the `side` offset on a screen wider than 390 (`touchpad.html` `layout()`,
`pad_touch.js` `frame()`), built 2026-12-05.

## Needs Michael's eye

**His answers, 2026-12-05:** DS, 3DS and Wii U show only the main screen upright: no second screen taking room.
Later the same day: "i think the gamepads are good". So questions 1, 2 and 4 to 6 below are closed as drawn; reopen one
only if his thumbs on the real Fold say otherwise.

Decisions (each is a question only he can answer, most only with the phone in his hands):
1. **Two-stick pads** (PlayStation, PS4, Xbox, Switch, Wii, Default; Wii U the other way round): the second row (D-pad
   or left stick, right stick) sits low, near the bottom edge. On the PlayStation face the left stick is in that lower row,
   and PS2 / PS3 games steer with it. Comfortable, or swap the D-pad and the left stick?
2. **Amiga, Atari ST, MSX**: turned round, keys on top, stick and fire at the bottom. Upright is a squeeze for these;
   is upright worth offering for them, or sideways only?
3. ~~DS and 3DS: two screens stacked leave a small picture.~~ **Answered:** only the top screen, cut out of the
   picture like the black bars (DS 4 : 3, 3DS 5 : 3), so it is full width. Wii U: only the TV picture; the GamePad's
   screen is not drawn on the upright face. The touch controls stay (nothing dropped) and touch the lower screen
   without seeing it. DS: Screens switches the seat's layout when a game needs the lower screen. 3DS: no such button
   yet; that is for the wiring step, once it is known what Azahar offers.
4. **Open Fold, the middle pieces** (Select, Start, Home, N64 Z, the computer keys and mouse pad) stay in the middle of a
   748-wide screen, out of easy reach of both thumbs. Leave them, or tie each to a side (e.g. NES Select left, Start right)?
5. **N64**: A and B under the C buttons, as on the real pad. Or A and B on top?
6. **Arcade**: six buttons at 52 across, the smallest main buttons of the set (they have to fit beside the stick).

Worth a look, no decision needed (each is marked "Look at this one" on the board):
- GameCube: the tightest face; X hugs the right edge, B sits between the two rows.
- Neo Geo, Vectrex: four buttons in a row do not fit beside the stick, so two rows of two.
- Genesis, Saturn: X Y Z at 50, A B C at 58, so both rows fit beside the D-pad.
- SNES: the letters are printed on the buttons (no room around the plate).
- WonderSwan: both direction pads stacked on the left, Y on top as on the console.
- Intellivision: Top action moved to the right thumb's corner; Pause and Swap hands to the left.
- Jaguar, Odyssey 2: the keypad as two rows of six under the pad.
- PS4: the touchpad gets its own row with Share and Options, so the face is tall (428).
- Arcade: Coin and Start up top, as on a cabinet.

## How it was checked

1. `check_tall.py` over all 49 (above): passes.
2. Both pages rendered to pictures with a headless Chrome (`render.mjs`, `shots/`) and looked at face by face.
3. An independent review: 9 fresh reviewers, each with one sheet of faces, the sideways originals and the touch maps;
   every finding re-checked by a second reviewer told to refute it. 63 findings held, 19 were thrown out. Applied:
   merged button sockets (Genesis, Saturn, Master System, SG-1000, Vectrex, 3DO, Amiga), labels on the frame line
   (Game Boy, SG-1000, GameCube, NES), N64 D-pad back above the stick, Amiga / Atari ST stick and fire moved to the
   bottom (MSX the same, my call), WonderSwan Y pad on top, 3DS Touch key to the left thumb, Wii minus / plus side by
   side, the two-stick middle column spaced out, Home on the PS4 moved out of the sticks' reach, several heights trimmed,
   and every false number or vague sentence on the board.

## Not checked

- Thumb feel: reach, button size, whether the lower row of the two-stick pads is comfortable. Only his hands on the
  real phone can tell. The sizes are numbers, not a feel.
- The picture shapes on the board are my guess per console, only there to show the room; the app's table of shapes
  is a later step.
- The small bar above the face (Menu, Chat, Mic, Hide pad) is a stand-in, not designed here.
- Half-folded Fold (picture on the upright half, controller on the flat half): not drawn.
