---
name: arcade-server
description: Work on the owner's RomM server and stream seats — read logs and config, change which consoles stream, fix an emulator on a seat, upgrade RomM, redo seat changes after a container was re-created. Use for any server-side task, when a console won't start or shows a black screen, and after any update of the RomM or stream-server images.
---

# The server side

The app is only half the product; the other half is a RomM container, its database, and the stream "seats"
(containers running a desktop with emulators; three of them). Host, ssh line, container names, folders and backups are in
`.claude/OPERATOR.local.md`. `$ROMM`, `$SEAT1`, `$SEAT2`, `$SEAT3` below mean the containers named there.

## The rule

**Reading is free; every change needs the owner's yes, each time.** Logs, config and database surveys need no
asking. Editing config, restarting a container, deleting a state, upgrading an image, creating a user: ask
first, say what it changes and how to undo it, and back up the file (`<name>.bak-<date>`) before editing.
Never touch the server's other users or their games.

**Every seat is the same.** A player lands on whichever seat is free, so a setting, file or fix made on one seat is
made on all of them in the same sitting, then compared: `tests/server/seat-check.sh` for the container layer, and
the settings folders side by side (Eden's `qt-config.ini` key by key; files an emulator writes itself, such as
shader caches, per-game files and window positions, may differ). A seat that is busy gets it as soon as it is free;
say which seat is still owed.

## Reading

- One command per ssh call (the Docker host's shell is not a normal Linux login shell).
- Stream launches, emulator exits and refused input: `docker logs --since 30m $SEAT1`.
- RomM's own log: `docker logs --since 30m $ROMM`. "Application shutdown" lines are a worker being recycled.
- RomM's config: `/romm/config/config.yml` inside `$ROMM`. `streaming.containers[].platforms` is
  `slug: emulator` per console, the same list on every seat. RomM re-reads the file; no restart for most keys.
- Database surveys, read-only: pipe SQL to the database container's shell using its own
  `$MYSQL_USER / $MYSQL_PASSWORD / $MYSQL_DATABASE`.
- Python inside `$ROMM` can call RomM's own handlers (used to end an orphaned stream session or delete a bad
  state the way RomM itself would). Changes: ask first.
- To press buttons in a seat's game by script, as the test account and without a device:
  `design/server/seatpad/` (its README has the button numbers and the traps). RomM keeps the in-game save of
  such a run even when it ends without a save state, so remove them as that account: `POST /api/saves/delete
  {"saves":[ids]}` (states: `/api/states/delete {"states":[ids]}`) with its permanent token, which has
  `assets.write` since 2026-12-11. `delsaves.py` there does the same from inside RomM.

## Changes that live in the container layer

These survive a restart but **not a re-create or an image update**. Since 2026-12-27 each seat puts them back
itself at every start: its `/custom-cont-init.d` is a NAS folder (`seat-files/init.d`, mounted read-only by the
compose file) whose script `20-yosemite-arcade-fixes` redoes every row below when it is missing (log:
`docker logs <seat> | grep yosemite-arcade`). Sources: `design/server/seat-init/`; after changing them, the files
they share with the hand redo, or a minimum version, run `design/server/seat_init_upload.sh` (seats use it at their
next start). After a re-create or image update still run `tests/server/seat-check.sh`: a new image can move a file
the script edits. A file the script (or you) puts into the broker's package must be readable by the seat's own
user, not just root: a 750 copy stopped the broker on every seat (2026-12-27). Try a start-up change in a throwaway
container from the seat image and import the broker there **as `abc`**, then start a real game after the re-create. `design/server/seat-changes.md` has the exact edits (item 11 is the start-up script).

| Where (inside each seat) | What | Why |
|---|---|---|
| broker package `retroarch_platforms.json` | `sega-pico` core `picodrive`; `sega32` six-button pads; `psx` D-pad on the left stick; DS layout / mic / lid / camera labels off | black screen on Pico; pad defaults; on-screen labels |
| same file | whole entries added: `acpc` (core `cap32`, `.m3u` first in its extensions: start files for disks that don't autostart) and `pocket-challenge-v2` (the image's `benesse-pocket-challenge-v2` entry under RomM's slug) | the table had no entry for these slugs, so the games could not stream |
| same file | `amiga`: `.m3u` moved to the front of its extensions | a multi-disk game folder starts from its playlist, so the core gets every disk; with `.m3u` last the seat starts disk 1 alone |
| same file | `amiga` core options: `puae_chipmem_size` `"4"` (2 MB chip memory; `"2"` would cut an Amiga 1200 to 1 MB) | a playlist fills four drives and they use up an Amiga 500's own chip memory, so a game stops loading |
| same file | `epoch-super-cassette-vision`: `.0` added to its extensions | two-part carts are a folder of `.0` + `.1`; EmuSCV boots the `.0` |
| same file | entries `casio-pv-1000`, `creativision`, `rca-studio-ii`, `visicom` on core `mame` (softlists off) | consoles only MAME runs; see "MAME" below |
| same file | entries `game-dot-com` (core `mame`, `.cmd` only), `adventure-vision`, `casio-loopy` (core `mame`) | consoles only MAME runs; Game.com: see "MAME" below |
| same file | `sg1000` core options: `genesis_plus_gx_overscan` `"top/bottom"` | a score on the picture's first line sat flush with the screen edge |
| same file | sharper 3D, as core options: `psx` `swanstation_GPU_ResolutionScale` `"5"`, `GPU_TrueColor` and `GPU_PGXPEnable` `"true"`; `n64` `mupen64plus-43screensize` `"1440x1080"`; `nds` and `nintendo-dsi` `melonds_render_mode` `"opengl"`, `melonds_opengl_resolution` `"4"`; `psp` `ppsspp_internal_resolution` `"1920x1088"` | the cores draw at the console's own size (240p, 640x480, 256x192, 480x272) on a 1080p stream. A game that glitches at the larger size: take that console's keys out again. Pictures: `design/server/sharpness/` |
| broker package `emulators/azahar.py` | launch line `-f` (fullscreen) instead of `-w` | Azahar's menu bar and title bar showed above the 3DS picture; with `-f` and Azahar's Esc / F11 keys emptied (config folder) it stays fullscreen through resizes |
| `/usr/bin/eden` (real binary at `/usr/bin/eden.real`) | `design/server/eden-launch-wrapper.sh`: sets Eden's external content folder to the launched game's own folder, then starts Eden | with the whole library there, Eden decoded every update/DLC file before each start: 2+ minutes of black screen. (`seat-changes.md` 5) |
| broker package `emulators/vita3k.py` + two lines in `emulators/__init__.py` | our own PS Vita launcher, `design/server/vita3k.py`; Vita3K itself, its `libs/` folder and the firmware sit in the config folder (`design/server/vita3k_setup.sh`) | the image has no Vita launcher. (`seat-changes.md` 6). Vita3K must start through the seat's loader with `APPDIR` set: its AppImage loader drops the seat's input interposer (pads dead) and without `APPDIR` the picture is black |
| `/custom-cont-init.d/10-clear-x-locks` | deletes `/tmp/.X*-lock` and `/tmp/.X11-unix/X*` before the desktop starts (the image runs that folder at start-up) | stale locks survive a restart and push Xwayland to `:1` / `:2`; the broker starts emulators on `:0`, so Dolphin (GameCube, Wii) aborts with exit -6. Broke 2026-12-08, fixed 2026-12-10. (`seat-changes.md` 7) |
| `/opt/azahar` | Azahar 2127.1.1 (image had 2127.1; the image's kept as `/opt/azahar-<version>`) | 2127.1.1 fixes a slowdown with "Disable Right Eye Rendering" (`seat-changes.md` 8) |
| `/opt/lichii` | Lichii build-715 (image had build-457; kept as `/opt/lichii-457`) | readied for a Switch move (`seat-changes.md` 9) |

**Three scripts cover every row, so nothing is redone from memory** (all in `design/server/`, run from the project
folder in Git Bash):
1. Before a re-create or image update: `seat_capture.sh`. It sorts each seat's `docker diff` with `seat-layer.txt`
   (ours / the image's own), saves every file of ours to the backups folder (`seat-capture-<stamp>/`), and
   exits 1 on anything nobody wrote down. Don't re-create a seat while it reports UNKNOWN.
2. After it: `seat_redo.sh <seat> dry`, then `go`, one seat at a time. It redoes every row above: the broker
   files through `seat_redo_all.py` (edits keys in the new image's own files, never copies an old file over),
   the Eden wrapper, the Vita launcher, the X-lock script, and Azahar / Lichii from the verified downloads in
   the `seat-files` folder beside the backups (paths: `.claude/OPERATOR.local.md`) when the image's build is older than the minimum in `seat-check.sh`.
   Each step acts only if its change is missing. `go` refuses while a game runs and never restarts the seat.
3. Restart the seat (check below first), then `tests/server/seat-check.sh`, then stream one game per changed part.
Read the new image's files against the old ones first: a new image can add an entry or option of its own (0.16.1
added `core_option_seeds` to the DS entries), and the scripts keep those.
**A new change inside a container** goes, in the same sitting, into `seat-changes.md`, this table, `seat-layer.txt`,
`seat_redo.sh`, the start-up script (`seat-init/20-yosemite-arcade-fixes`, then `seat_init_upload.sh`) and a check
in `seat-check.sh`; a newer hand-installed emulator also into `seat-files/` (with its
sha256 checked against the publisher's) and the minimum in `seat-check.sh`. Otherwise the next capture flags it.
The broker reads `retroarch_platforms.json` at start-up only: restart every seat after editing.
**Before any seat restart:** look for a running game (RomM `/api/activity`, or the emulator processes in each seat)
in one call, read the answer, and only then restart in a separate call. Never send the check and the restart in
the same batch: on 2026-12-10 that cut a Mario Kart 64 game on the TV that the check had shown. Tell any other
session using the seats first.
The seats run `ghcr.io/romm-streaming/romm-webstation` since 2026-12-06 (the linuxserver `webstation:romm` tag
stopped getting the stream server's fixes). That image has its own window manager: the old 3DS window rule
and AppRun edit are not needed and not redone.
Since 2026-12-21 the seats run v0.18.0 (broker 0.18.0). What changed for us:
- The broker starts Azahar through the `/usr/bin/azahar` symlink, and Azahar's AppRun then exits 1 (every 3DS
  start died after a few seconds). The seats' shared compose environment sets `AZAHAR_BIN: /opt/azahar/AppRun`;
  seat-check checks it. Drop it once the image fixes the symlink.
- The broker pins RetroArch's pacing keys in `broker.cfg` (`video_vsync` false, `audio_sync` true,
  `vrr_runloop_enable` true, `video_refresh_rate` 60, `video_frame_delay_auto` false). They outrank
  `retroarch.cfg`, so vsync is now off on every RetroArch game (it was on). `RETROARCH_STREAM_PACING=0` in the
  seats' environment turns that off. Latency numbers measured before 2026-12-21 were taken with vsync on.
- Another session's Eden hand trials (`eden_hand_try.py`) don't reserve a seat in RomM. Before a re-create, also
  check this PC for running trial scripts, not just the seat's processes.

## Changes that live in the seats' config folder (survive re-creates)

- RetroArch `retroarch.cfg`: `input_auto_game_focus = "1"` (every key goes to the game, never to RetroArch's
  hotkeys; "2", detect, missed MSX and ZX Spectrum, where Space fast-forwarded and Esc closed the game unsaved),
  `input_exit_emulator = "nul"` and `input_audio_mute = "nul"`. The broker saves and quits through stdin, not keys.
- RetroArch remap for the PlayStation core: DualShock device on all four ports.
- RetroArch `config/PicoDrive/sega-pico.cfg` on **every** seat: `run_ahead_secondary_instance = "false"`. PicoDrive
  aborts (exit -6, black picture) on every Sega Pico game when run-ahead uses a second instance, which
  `PicoDrive.cfg` turns on (fine for 32X). A file named after the games' folder applies to that console only.
- Azahar `qt-config.ini`: update check off (value **and** its `\default=false`: a citra-style config ignores
  a value while its default flag is true), Vulkan instead of OpenGL (OpenGL presented black), status bar off,
  Exit Fullscreen (Esc) and Fullscreen (F11) shortcuts emptied (otherwise a game's Esc drops the seat out of
  fullscreen and the menu bar returns).
- Cemu: update check off.
- Eden (Switch): the owner's `prod.keys` and `title.keys` in `/config/.local/share/eden/keys/` on **every**
  seat. Never print or commit their contents.
- Eden `qt-config.ini` (each with its `\default=false`; edit only while Eden is not running, it rewrites the
  file on exit; backup `qt-config.ini.bak-20261205`): `gui_force_x11=true` and `gui_hide_backend_warning=true`
  (without them a "Wayland detected" question blocks every launch and the stream stays on Eden's empty
  window), `check_for_updates=false`, `resolution_setup=3` (1x, log `Res1X`; since 2026-12-06,
  backup `qt-config.ini.bak-20261206-res1x`: Eden v0.2.1 hangs some Unity games, A Short Hike and Overboard!, on
  "Launching..." at any other size, and the stream is 1080p anyway; a game can go back to 2x with a per-game
  `custom/<tid>.ini` `[Renderer]` `resolution_setup\use_global=false`, `\default=false`, `=6`),
  `max_anisotropy=5` (16x), `use_asynchronous_shaders=true`. Players 1-4 come bound to the seat's four
  virtual pads; buttons are by position (right-hand button = Switch A). `use_vsync=1` (Mailbox; backup
  `qt-config.ini.bak-20261206-vsync`): with the default FIFO, Eden waits on the seat's virtual screen and a game's
  video player drops every frame (GTA Vice City's intro black for 82 s; single-core "fixed" it only by slowing the
  game's clock). Firmware 22.0.0 (from the owner's Switch) is in `nand/system/Contents/registered/` on **every**
  seat; the log says "Installed firmware: 22.0.0". Without it Mario Kart 8 Deluxe stands on "Select a Mii" with
  every box empty. Miis P1-P4 are in `nand/system/save/8000000000000030/MiiDatabase.dat`, written by
  `design/library/eden_add_miis.py` (dry/go; refuses while Eden runs). The Eden binary is `/usr/bin/eden` on
  the romm-streaming image. OpenGL does not start on the seats ("Unable to create main openGL context").
  To see a seat's screen: run `screenshot.capture_frame()` from `webstation_broker` with the seat's own python
  as `abc` (`docker exec -i <seat> with-contenv s6-setuidgid abc /lsiopy/bin/python3 -`); `xwd` returns nothing.
- Eden's on-screen keyboard (a game asking for a name), same `qt-config.ini` on **every** seat (backup
  `qt-config.ini.bak-20261207-kbd`): `[LibraryApplet] swkbd_applet_mode=1` (LLE: the firmware's own keyboard, drawn
  inside the game; needs the installed firmware) and `[UI] theme=colorful_dark`, each with its `\default=false`.
  With Eden's own keyboard (`0`) the highlight stays on "1" while the D-pad moves an unseen cursor: Eden's keyboard
  is a second window and the seat's desktop never gives it the focus. With the light theme (`colorful`) on the
  seats' dark desktop every Eden dialog has white letters on pale keys. On the keyboard: A types, B deletes, Plus
  is OK, X cancels. The log line that proves it: `LibraryApplet.swkbd_applet_mode: LLE`.
- A game that asks for controller setup (Diablo III at boot), same file on **every** seat (backup
  `qt-config.ini.bak-20261207-applet`): `[UI] disableControllerApplet=true` with its `\default=false`. Eden then
  picks the setup itself ("ReconfigureControllers: ... deducing the best configuration" in its log) instead of
  opening its Controller Applet window, which a stream can't answer: the game waited on it for ever. Games with
  their own Joy-Con file (`custom/<tid>.ini`) are not affected.
- Games that take no Pro Controller get their own Eden per-game file, `custom/<tid>.ini` in the same folder,
  on **every** seat (backup of Eden's own Super Mario Party file on seats 1 and 3: `<tid>.ini.bak-20261207`;
  `<tid>.ini.bak-20261207.none` marks "no file before"): Super Mario Party `010036B0034E4000` (single Right
  Joy-Cons held sideways, four players), Pokémon Let's Go Pikachu `010003F003A34000` and Eevee `0100187003A36000`
  (one Right Joy-Con upright). Without it Eden v0.2.1 unplugs every Pro Controller player at boot and its
  "Controller Applet" window waits over the game with OK grey (log `CreateLibraryApplet: called with
  applet_id=12`). Eden reads a player from a per-game file only when that player's `profile_name` there is not
  empty, and then takes type, connected and every binding from that file (a binding left out becomes a keyboard
  key), so each player needs a full set: `design/server/joycon_games.py <seat> --check|--dry|--go|--undo` builds it
  from the seat's own global lines (buttons by position, sideways stick turned a quarter, Minus held = shake for
  the motion sensors) and never writes `qt-config.ini`. Adding a game is one line in its `GAMES`, with the id from
  the file's own title id. `--go` / `--undo` refuse while Eden runs. Eden rewrites these files on exit and keeps
  the setup. To try a per-game file without writing it: `eden_hand_try.py ... @customfile=<tid>=<local file>`.
  In play (RomM launch, 2026-12-07): Super Mario Party turns the sideways Joy-Con itself, so the pad's right button
  confirms and the bottom one goes back, as on a Switch; L+R answers its "Press SL + SR". Let's Go first asks for
  full controllers, then single Joy-Cons, then disconnects players 1-2 itself; A reconnects player 1 as a Right
  Joy-Con and the game goes on.
- Switch touch: a click on Eden's window is a touch (`touchscreen_enabled=true`, `mouse_enabled=false`, Eden's
  defaults), **docked too**: the app's `m,` picks menu items in Pokémon Café ReMix docked (2026-12-10). So no game
  needs a seat change for touch. Only a handheld-only game is changed (his yes, 2026-12-10; he does not want 720p
  for games where touch is optional): docked it keeps a "designed to be played only in handheld mode... remove your
  system from the dock" banner over the top. Such a game gets `custom/<tid>.ini` on **every** seat: `[System]`
  `use_docked_mode\use_global=false`, `\default=false`, `=0`, and `[Renderer]` `resolution_setup` the same three with
  `=5` (1.5x: handheld is 1280x720, so 1920x1080; log `Res3_2X`). Today only Café ReMix `010072400E04A000` (no file
  before: marker `<tid>.ini.bak-20261210-handheld.none`; undo = delete the file). Proof: the log lines
  `System.use_docked_mode: Handheld` and `Renderer.resolution_setup: Res3_2X`, and no banner. Clubhouse Games
  `010047700D540000` crashed itself (2162-0001) on leaving its title twice one morning, then ran fine twice the same
  afternoon (see `design/backlog.md`): a crash there is not proof the game is broken on Eden.
- Eden updates and DLC come from the library, not from an install: `Paths\external_content_dirs\size=1` and
  `Paths\external_content_dirs\1\path=/romm/library/roms/switch` in the same `qt-config.ini` on **every** seat
  (backup `qt-config.ini.bak-20261205-extdirs`). A Switch game is a folder: base file on top, updates in
  `update/`, DLC in `dlc/`. Eden's launcher starts `.xci` / `.nsp` only, never a `.7z`. Proof an update is in:
  the log line "Booting game ... | <version>". Eden reads every file under that setting before each start, so
  the seats' `/usr/bin/eden` wrapper (table above) narrows it to the launched game's folder per launch; the file
  itself still names the whole library. A Switch start that sits black for minutes with a long gap in Eden's log
  between "Host Swap" and "Installed firmware" is that scan: check the wrapper first. To try every game:
  `design/library/eden_sweep.py <seat> 45 <out folder>` (resumable, waits while the seat is in use).
- Adding Switch downloads: `design/library/switch_import.sh` (unpack, junk, then placement) with
  `design/library/switch_audit.py` beside it on the NAS. Placement goes by the **title id inside each .nsp**
  (000 game, 800 update, else DLC), never by words in the name: many add-ons and scene updates don't say
  "DLC" or "update". `switch_audit.py` alone is a read-only check; `--fix` moves, never deletes.
  A big batch: first `design/library/switch_unpack_parallel.sh 6` (six folders at once, ~8x faster; unpacks and
  checks only), then `switch_import.sh go`, which then finds every archive already unpacked. Each run skips a
  folder touched in the last 6 minutes, so one more run after a pass is what confirms "247 checked, 0 skipped".
  RomM scans new folders on its own, often mid-unpack: afterwards refresh the new entries by id, and point any
  entry whose folder the import renamed at the new name (`fs_name`, `fs_name_no_tags`, `fs_name_no_ext`, `name`)
  instead of letting a rescan add a duplicate. Over ssh, stop a run by pid: `pkill -f <script>` matches its own
  ssh shell.
- `.nsz` (compressed `.nsp`) never starts on a seat: the broker's Eden launcher takes `.xci` / `.nsp` / `.nca` /
  `.nro` only. Before the import, `design/library/switch_nsz.sh` (its header has the `docker run` line) turns each
  back into its exact original `.nsp` in a throwaway container from the seat image, with seat 1's `prod.keys`
  mounted read-only; nothing is installed on the NAS or a seat. Never mount the library at `/lib` in that
  container (it hides the image's libraries: "exec /usr/bin/bash: no such file or directory"). **Never run `nsz`
  with `-w` / `--overwrite` (or `--rm-old-version`) on a folder that holds other files:** it deletes every file
  whose name carries the same `[<id>][v<n>]` tag as the one it writes, language packs named with the game's id
  included (2026-12-09 it deleted Hogwarts Legacy's game and three packs; no recycle bin). The script writes each
  file into its own empty folder, then moves it. Eden v0.2.1 itself refuses an `.nsz` ("missing a Program-type
  NCA"). `switch_import.sh` reports any `.nsz` left. Send scripts to the NAS with `tr -d '\r' < <file> | ssh yosemite "cat > /tmp/switch-tools/<name>"`: the
  Windows copies have CRLF endings, which the NAS's bash refuses, and `scp` to the NAS writes nothing. Downloads also bring things that are not for the library: translation mods
  (`atmosphere/` folders plus an older update; Eden ignores both), a game's art book / soundtrack app (its own
  `...000` id), PC tools, music. Move those to `the games folder/_removed-switch-<date>/`. A "collection"
  folder of separate games (SEGA AGES) gets one folder per game; before keeping a game, check its title id is
  not already in the library under another name. Before any step that can remove or overwrite, list the batch's
  files; afterwards compare the list with the library and the holding folder.
- Covers: the app's tiles crop every cover to fill them, so an eShop icon (square, ~300 px, often LaunchBox) or a
  3:4 IGDB cover looks wrong on a Switch tile (box is 1:1.62). Download-only games have no box on ScreenScraper.
  Order used 2026-12-09: ScreenScraper `box-2D` (raw `ss_service.search_games`, since RomM's own name search
  drops many), else a SteamGridDB 600x900 grid, else the IGDB cover; stored through
  `fs_resource_handler.get_cover(..., overwrite=True)` and `url_cover` / `path_cover_*`. Back up the cover folders
  first. An UPDATE rescan of such an entry can bring the old cover back.
- Library clean-up, console by console: plan, standard and ledger in `design/library/cleanup-ledger.md`. Tools
  (run in `$ROMM` with `/src/.venv/bin/python`, from `/backend`): `aside.py` (file to `_not-listed/<kind>/`, entry
  removed RomM's way, refuses an entry with saves / states / a play record), `set_fields.py` (ids or names
  through `update_rom`, regroups versions, `scan` refreshes those entries only), `find_match.py` (read-only IGDB /
  ScreenScraper candidates). Traps: RomM groups "Other versions" by **any** shared source id, so one wrong id
  (TGDB, Hasheous) joins two different games; a shown name cannot be locked (only `url_cover` / `url_manual`), and
  with `region_mode: prefer_rom_tags` an update scan gives a "(Japan)" file IGDB's Japanese-script title; a 64DD
  `.ndd` does not stream (Mupen64Plus-Next wants cartridge + disk through its subsystem, the broker passes one
  file). Japanese N64 boxes are portrait, US ones landscape: both are right. `cover_sheets.py <slug> <folder>`
  (on the PC) puts every cover on contact sheets: look at each, size and shape cannot tell a PS2 box from a
  GameCube one. `set_cover.py` stores a picture as a locked cover (`frame:` for a seat picture of a box-less demo).
  Move library files **inside `$ROMM`**: as the NAS login user, `mv` into a console folder fails. A GameCube
  developer disc (`NDDEMO`-style id) can lack the magic word `C2 33 9F 3D` at 0x1C and Dolphin exits 1 on it;
  writing those 4 bytes makes it boot.
  Which id joins a wrong "Other versions" group: `rom_identity_keys` (provider 0 IGDB, 1 Moby, 2 ScreenScraper,
  3 LaunchBox, 4 RetroAchievements, 5 Hasheous, 6 TGDB), grouped by provider + provider_id with more than one rom_id; clear that id
  on the wrong entry, then `regroup_siblings`. Names with quotes or `&` through ssh into the container: write
  NUL-separated arguments to a file in the container and run `xargs -0 <python> <script> ... < file`.
  To rename a library file, never `mv` it: RomM then sees one game gone and a new one, and saves, matches and
  cover stay with the old entry. Use `design/library/renamefs.py` (copy into `romm`, run from `/backend`): it does
  what RomM's own edit does (moves the file, keeps the row, re-parses region tags, moves `rom_files` paths).
- Renaming a game's folder after RomM saw it leaves the old file name as the title, and no rescan replaces it
  (RomM keeps a stored name that is no longer a placeholder of the current file name). Set its `name` to the new
  `fs_name_no_tags`, then refresh that entry: `scan_platforms([platform], get_enabled_metadata_sources(),
  ScanType.UPDATE, roms_ids=[...])` in the RomM container, inside `utils.context.initialize_context()`. Never
  pass an empty `roms_ids`: that refreshes the whole platform. A stored `igdb_id` is fetched by id, so a game
  the name search misses can be matched by storing the id checked with `get_matched_roms_by_name`.
- Eden is offline and decodes video on the processor, on **every** seat (same `qt-config.ini`, backup
  `qt-config.ini.bak-20261205-airplane`): `airplane_mode=true` and `nvdec_emulation=1`, each with its
  `\default=false`. Online, a game that signs in to its publisher hangs on a black screen (GTA Vice City at
  Rockstar's sign-in); with GPU decoding (`nvdec_emulation=2`) Eden died once with exit -11 when a game started a
  video (later trials with CUDA decoding on the same seat ran through without a crash; still black). A "Userspace PANIC" as the last lines of Eden's log is the game being shut down, not a crash.
- Eden's Switch clock is US Eastern on **every** seat (same `qt-config.ini`, backup `qt-config.ini.bak-20261213-tz`):
  `time_zone_index=9` (`Est5Edt`, follows daylight saving) with its `\default=false`. The default, 0 "Auto", does not
  read the container's `TZ` and gives games UTC (Tomodachi Life showed 3:51 a.m. at 10:51 p.m.).
- To try an Eden setting without touching a seat's file: `design/library/eden_hand_try.py` (temporary copy of
  the settings). It does not reserve the seat; a RomM launch by someone else lands on top of it. From Git Bash run
  it with `MSYS_NO_PATHCONV=1`, or the `/romm/...` path is rewritten to `C:/Program Files/Git/romm/...` and the
  tool answers "missing". The first trial on a seat may sit about 100 s before "Eden starting" (library scan);
  later ones boot in 2 s, but the scan comes back often: give a trial 200 s. qt-config.ini names Eden's folders by
  full path (`load_directory`, `nand_directory`, ...): override those keys, not XDG_DATA_HOME; a trial folder that
  does not exist sends Eden back to the real one (the tool now creates it). A game that reads its RomFS as raw
  storage logs offsets, not file names, under `Service.FS:Trace`. "LayeredFS patches applied" in the log = a mod
  is active. Eden never reads a game's `atmosphere/contents/<tid>/` folder (a real Switch's SD layout); try one
  with `@tid=<tid> @mod=<that folder>`. To keep one for normal starts, link it on **every** seat as
  `/config/.local/share/eden/load/<tid>/<name>` -> the folder under `/romm/library/...` (lives in `/config`, so it
  survives a re-create; GTA V port, 2026-12-11). The log filter is the `log_filter="*:Info Service.PCTL:Trace ..."` key. A game video that runs its full length but stays black: count `NVDEC Submit` per second against
  `IocCtrlEventWait syncpt_id=1` in a `Service.NVDRV:Debug` log; slow graphics fences point at presentation (vsync).
- BIOS files go in RetroArch's `system` folder on **every** seat, keeping sub-folders. The list of what is
  missing: `design/bios/BIOS-list.md`.
- `capsimg.so` (64-bit Linux build) sits in that same `system` folder on **every** seat. Without it the Amiga
  core reads no `.ipf` disk: every Amiga game stays on the Kickstart "insert disk" hand.

## Adding a console to streaming

1. The broker must know it (`retroarch_platforms.json` lists the RetroArch ones; other emulators have their
   own launcher). A console that is missing there, or listed under another slug than RomM's, gets an entry
   with `design/server/add_seat_consoles.py` (container layer). The broker downloads a core it does not have
   at the first launch; no install step.
2. Add `slug: emulator` to every seat in RomM's `config.yml` (back up first).
3. Stream one game on the TV: picture, sound, input. Check the phone pad family for that console
   (`pad_index.json`); a new family is generated, not hand-written.
4. Missing BIOS shows as a core that exits at once in the seat's log.

MAME (core `mame`, tested 0.289 by hand on a seat 2026-12-10) for consoles no other core runs:
- It takes the **console from the game's parent folder name**, which must be MAME's system name. So the NAS folders
  are `pv1000`, `crvision`, `studio2`, `visicom`, mapped back to RomM's slugs in `config.yml` `system.platforms`
  (the broker leaves `mame` games uncached, so the folder name survives). All four stream; so do `advision` and
  `casloopy` since 2026-12-11.
- To give a console's folder MAME's name: `design/library/platform_folder.py <RomM slug> <new folder> dry|go` in the
  RomM container. It writes the mapping, renames `roms/` and `bios/`, and moves the platform and its entries through
  RomM's own update functions, which keep each entry's path hash right. Plain SQL on `fs_path` leaves that hash stale.
- Studio II and Visicom are keypad consoles and look dead until started: power-up shows RAM noise (Studio II) or
  plain green (Visicom); **F3** is the console's reset, then a keypad key picks the game. Keypad A is Q W E / A S D /
  Z X C (1-9) and Left Alt (0); MAME's notes: Studio II carts usually start with Q, Visicom carts with S (5),
  Gambler I with C (9). MAME misses 120 ms key taps: hold a key ~400 ms in `seatplay.py --keys` (`kd`/`ku`).
- With `mame_softlists_enable` on it looks the file name up in a software list the seats don't have and fails;
  with it `disabled` it loads the file as the cartridge.
- A console with more than one cartridge slot (Game.com: `cart1` / `cart2`) cannot start from a loose file: the core
  can only say `-cart` and MAME answers "unknown option: -cart". Each game is then a folder holding the cartridge and
  a one-line `<name>.cmd` (`gamecom -cart1 "<name>.tgc"`), the seat entry's only extension is `.cmd`, and the RomM
  folder keeps its own name. `design/library/gamecom_fold.py` makes the folders; `entry_to_folder.py` moves the entries.
- Game.com's touch screen does not work on the seats (MAME reads it from its own grid artwork; a stream click does
  not land there), its home screen is touch only, and MAME's driver reads Button A-D from the keyboard only. So
  every Game.com `.cmd` ends in `-ctrlrpath /config/.config/retroarch/system/mame/ctrlr -ctrlr gamecom_pad`: that
  controller file (`design/server/mame-ctrlr/gamecom_pad.cfg`, on each seat's config folder) adds pad 0-3 to A-D,
  Select to Menu, Start to Pause, and makes pad L (or key T) a touch on the Cartridge icon's spot, which is what
  starts a game. Sound / Reset stay keys S / N. Without the tail a game sits on the home screen.
- A MAME console that ignores the pad: read what MAME really binds with `design/server/seatpad/inlist.sh` (a
  driver with its own `PORT_CODE` has no pad binding). To get the exact names for a controller file, bind in
  MAME's menu in a test stream and read `<console>.cfg` from the test save. A touch grid can be bound cell by
  cell (`<port tag=":GRID.n" type="OTHER" mask="..">`).
- Scripted keys or clicks need a real stream (`design/server/seatpad/`): RetroArch runs on Wayland, `xdotool` reaches nothing.
- A single-slot console's game must be a plain file in the console's folder: in a folder of its own it shows
  nothing (the core then takes the game's folder for the console). A game dumped as several chips is joined into
  the one file MAME's own list describes (`hash/<console>.xml`), as `design/library/loopy_join.py` did.
- Before judging sound, read the driver's last line in MAME's source (`src/mame/.../<console>.cpp`):
  `MACHINE_NO_SOUND` means silence is MAME's, as on the Casio Loopy. `design/server/seatpad/snd.sh <seat>` measures
  what the seat is playing.
- Tab opens MAME's own menu in a stream. A setting made there (Machine Configuration, e.g. the Loopy's Controller =
  Mouse) is written to `saves/MAME/mame/cfg/<console>.cfg`, which the seat packs into that player's save of that
  game: it returns for that player and game only. The seat's choice among a game's files follows the order of the
  entry's `extensions`.
- BIOS as MAME's own zip (`<system>.zip`, chip files under MAME's names, split from the No-Intro file) in
  `system/mame/bios/`. Adventure Vision and Casio Loopy each need a chip
  no No-Intro file holds (`cop411l-kcn_n.u8`, `hd6437021.lsi302`): their zips are MAME's own, from the owner.
- Headless test without the stream: `retroarch -v --config <own cfg with null video/audio/input> -L <core> <rom>`
  in a scratch folder; it writes `config/MAME/MAME.opt` in the seat's RetroArch folder: delete it after.

## Upgrading RomM

1. Database dump and copies of the compose file and config into the backups folder, named with the date.
2. Change the image tag; re-create only the RomM container.
3. Library loads on the TV; then run the `arcade-upstream` pass (drift check).
4. Roll back = the old tag and that dump.

## After the NAS restarts: seats need /dev/nvidia-modeset

The seats pass `/dev/nvidia-modeset` through, and Debian creates `/dev/nvidia0`, `nvidiactl` and `nvidia-uvm` at boot
but never that one. On 2026-12-12 all three seats stayed `Exited (128)` after a restart: `docker inspect` said
`error gathering device information while adding custom device "/dev/nvidia-modeset": no such file or directory`,
and Docker does not retry that error. Fixed for good the same day: the unit `nvidia-modeset-node.service`
(`nvidia-modprobe -c0 -u -m`, `Before=docker.service`, enabled; Michael installed it, it needs his sudo). If a seat
is down after a restart anyway: `nvidia-modprobe -m` (setuid, no sudo) then `docker start` the three seats, then
`seat-check.sh`.

## Things that look broken and aren't

- "save upload ... failed: All connection attempts failed" on every stream exit: by design. RomM pulls the
  saves itself right after ("pull_exit_saves ... Successfully completed").
- Cemu (Wii U) "no state file to pull": it has no save states.
- A GameCube pad 2-4 mapping that reads differently from pad 1: same physical layout.
- A game that streams black at 0 fps: check that exact file in the seat's log before blaming the app. A
  patched or bad dump can crash the core on every launch; another copy of the game works.
- "rom path does not exist" from the broker: the file is gone from the library folder while RomM still lists it.
- An Amiga game folder that stops at `Unable to load ...: Error code 103` while its boot disk alone loads: the
  playlist fills four drives, and they use up an Amiga 500's chip memory. First check the seat still has the
  2 MB chip memory setting (table above; `seat-check.sh`). With it set and a game still short of memory, name
  that game's playlist `<folder> (A1200).m3u` and rescan it; the core reads the model from the name. Tags
  that need a Kickstart the seats lack (`(A500PLUS)`, `(A600)`) end on a grey screen.

## What counts as done

What you read, what you changed (file, old value, new value, backup name), how you checked it on a real
stream, and how to undo it. Add any container-layer change to the table above and to
`design/server/seat-changes.md` in the same sitting, or it will be lost at the next image update.
