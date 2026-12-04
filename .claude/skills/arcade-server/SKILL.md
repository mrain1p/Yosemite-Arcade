---
name: arcade-server
description: Work on the owner's RomM server and stream seats — read logs and config, change which consoles stream, fix an emulator on a seat, upgrade RomM, redo seat changes after a container was re-created. Use for any server-side task, when a console won't start or shows a black screen, and after any update of the RomM or stream-server images.
---

# The server side

The app is only half the product; the other half is a RomM container, its database, and two stream "seats"
(containers running a desktop with emulators). Host, ssh line, container names, folders and backups are in
`.claude/OPERATOR.local.md`. `$ROMM`, `$SEAT1`, `$SEAT2` below mean the containers named there.

## The rule

**Reading is free; every change needs the owner's yes, each time.** Logs, config and database surveys need no
asking. Editing config, restarting a container, deleting a state, upgrading an image, creating a user: ask
first, say what it changes and how to undo it, and back up the file (`<name>.bak-<date>`) before editing.
Never touch the server's other users or their games.

## Reading

- One command per ssh call (the Docker host's shell is not a normal Linux login shell).
- Stream launches, emulator exits and refused input: `docker logs --since 30m $SEAT1`.
- RomM's own log: `docker logs --since 30m $ROMM`. "Application shutdown" lines are a worker being recycled.
- RomM's config: `/romm/config/config.yml` inside `$ROMM`. `streaming.containers[].platforms` is
  `slug: emulator` per console, the same list on both seats. RomM re-reads the file; no restart for most keys.
- Database surveys, read-only: pipe SQL to the database container's shell using its own
  `$MYSQL_USER / $MYSQL_PASSWORD / $MYSQL_DATABASE`.
- Python inside `$ROMM` can call RomM's own handlers (used to end an orphaned stream session or delete a bad
  state the way RomM itself would). Changes: ask first.

## Changes that live in the container layer

These survive a restart but **not a re-create or an image update**. After either, check each and redo it.
`design/server/seat-changes.md` has the exact edits; `tests/server/seat-check.sh` reports which are missing.

| Where (inside each seat) | What | Why |
|---|---|---|
| broker package `retroarch_platforms.json` | `sega-pico` core `picodrive`; `sega32` six-button pads; `psx` D-pad on the left stick; DS layout / mic / lid / camera labels off | black screen on Pico; pad defaults; on-screen labels |
| same file | whole entries added: `acpc` (core `cap32`) and `pocket-challenge-v2` (the image's `benesse-pocket-challenge-v2` entry under RomM's slug) | the table had no entry for these slugs, so the games could not stream |
| `/defaults/labwc.xml` | window rule for Azahar: no decoration, maximised | 3DS started in a small window |
| `/opt/azahar/AppRun` | `QT_QPA_PLATFORM=wayland` | 3DS picture |

The broker reads `retroarch_platforms.json` at start-up only: restart both seats after editing.
Don't send labwc a reload signal on a live seat; the stream service then refuses connections until restart.

## Changes that live in the seats' config folder (survive re-creates)

- RetroArch `retroarch.cfg`: `input_auto_game_focus = "2"` (keyboard cores get the keys, not RetroArch's
  hotkeys) and `input_audio_mute = "nul"`.
- RetroArch remap for the PlayStation core: DualShock device on all four ports.
- Azahar `qt-config.ini`: update check off (value **and** its `\default=false`: a citra-style config ignores
  a value while its default flag is true), Vulkan instead of OpenGL (OpenGL presented black), status bar off.
- Cemu: update check off.
- BIOS files go in RetroArch's `system` folder on **both** seats, keeping sub-folders. The list of what is
  missing: `design/bios/BIOS-list.md`.

## Adding a console to streaming

1. The broker must know it (`retroarch_platforms.json` lists the RetroArch ones; other emulators have their
   own launcher). A console that is missing there, or listed under another slug than RomM's, gets an entry
   with `design/server/add_seat_consoles.py` (container layer). The broker downloads a core it does not have
   at the first launch; no install step.
2. Add `slug: emulator` to both seats in RomM's `config.yml` (back up first).
3. Stream one game on the TV: picture, sound, input. Check the phone pad family for that console
   (`pad_index.json`); a new family is generated, not hand-written.
4. Missing BIOS shows as a core that exits at once in the seat's log.

## Upgrading RomM

1. Database dump and copies of the compose file and config into the backups folder, named with the date.
2. Change the image tag; re-create only the RomM container.
3. Library loads on the TV; then run the `arcade-upstream` pass (drift check).
4. Roll back = the old tag and that dump.

## Things that look broken and aren't

- "save upload ... failed: All connection attempts failed" on every stream exit: by design. RomM pulls the
  saves itself right after ("pull_exit_saves ... Successfully completed").
- Cemu (Wii U) "no state file to pull": it has no save states.
- A GameCube pad 2-4 mapping that reads differently from pad 1: same physical layout.
- A game that streams black at 0 fps: check that exact file in the seat's log before blaming the app. A
  patched or bad dump can crash the core on every launch; another copy of the game works.
- "rom path does not exist" from the broker: the file is gone from the library folder while RomM still lists it.

## What counts as done

What you read, what you changed (file, old value, new value, backup name), how you checked it on a real
stream, and how to undo it. Add any container-layer change to the table above and to
`design/server/seat-changes.md` in the same sitting, or it will be lost at the next image update.
