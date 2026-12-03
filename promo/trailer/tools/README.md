# Tools behind the final trailer

The final trailer (`../trailer5.html`) uses no real game assets. Everything on screen is either the app's own
screens or original art made here:

- **App screens** (`../final/screens/`) are the app's real Activities. Robolectric draws them on the JVM with
  native graphics against a test RomM, at 1920x1080 TV size. Only the name shown changes, to "Yosemite Arcade".
- **Games** are 15 made-up titles (`art/games.json`). Their covers, screenshots, fanart and the Turbo Tanuki
  manual are rendered from low-poly three.js worlds (`art/worlds.js`).
- **Gameplay** (`../final/clips/`, git-ignored) is the same worlds, played back with a HUD (`art/clip.js`).
- **Phone screens** (`../final/phone_*.png`, `pad_*.png`) are the app's `assets/phone.html` and
  `assets/pad_*.html` (`../assets3.js`).

## 1. Original art (`art/`)

```sh
cd art && npm install
node gen.js                       # lib/<id>/cover.png, screenshot1-3.jpg, fanart.jpg for each game
node clip.js clips.json out/clips # gameplay clips (1280x720, 30 fps)
node shot.js racer chase 3 1280 720 out/x.png   # one frame, for checking
```

Fonts are OFL display fonts from @fontsource; three.js renders in headless Chromium (SwiftShader).

## 2. Test RomM (`romm/`)

RomM 5.4.1 (`rommapp/romm`) with MariaDB 11, both on the host network (`IPV4_ONLY=true`). The setup:

- `/romm/library/roms/<platform>/`: one empty file per game (names in `roms/*/files.txt`), the ES-DE
  `gamelist.xml` next to them, and `media/` holding the art from step 1. The metadata source is gamelist.xml.
- `/romm/config/config.yml`: `romm/config.yml` (excludes `media/`, and streams GameCube, Wii, PS2,
  Dreamcast and PSP so they show "Streamed").
- Users `sam`, `riley`, `casey` and `alex`, all admins, all with password `arcade1234`. Sam has play
  sessions for Turbo Tanuki (rom 8), so it's "Continue playing".
- After a scan, run `romm/meta.sql` against the database. It adds the screenshots, ratings, player counts,
  how-long-to-beat times and play modes that gamelist.xml can't carry.
- Upload the manual to rom 8 (multipart `file=`). Register a device for Riley and post
  `/api/activity/heartbeat {rom_id: 8, device_id}`, so "Playing now" shows Riley. It expires after a few
  minutes, so post it again before rendering those screens.
- `/etc/hosts`: `127.0.0.1 romm.home`. The app shows the server's address, and this name reads better.

## 3. App screens (`robo/`)

A Maven project that runs the app's code under Robolectric 4.14.1 (SDK 35, `@GraphicsMode(NATIVE)`,
qualifiers `w960dp-h540dp-land-television-xhdpi`). Before running it, set it up as follows:

- `../sdk/android-15/aapt2` and `../sdk/android-34/android.jar` relative to `robo/`, or set `WORK`.
- `robo/libs/`: the classes.jar of androidx webkit 1.18.0, core 1.1.0, test monitor 1.7.2 and espresso
  idling-resource 3.6.1, plus annotation-jvm 1.8.1, jspecify 1.0.0 and zxing core 3.5.3.
- `robo/android-all/`: `android-all-instrumented-15-robolectric-12650502-i7.jar`, fetched with
  `mvn dependency:copy`. The tests run with `robolectric.offline=true`.
- In `src/test/resources/com/android/tools/test_config.properties`, replace `ROBO_DIR` with the absolute
  path of `robo/`.

```sh
cd robo
sh sync.sh       # copies app/ (renamed on screen), builds resources + R.java, applies the demo-only tweaks
./shot.sh home LibraryActivity "" "snap:home0 DPAD_UP snap:homeUp DPAD_DOWN DPAD_RIGHT snap:homeRow1"
./shot.sh game GameActivity "rom=8"
X="-Ddemo.pads=true" ./shot.sh players PlayersActivity "" "" 8000
X="-Ddemo.party=true -Ddemo.pads=true" ./shot.sh party PartyActivity "" "" 15000
mvn -q test -Dtest=Shots#profiles -Dshots.dir=$PWD/shots
```

`Shots.seed()` signs the TV in the way the app does:
- one server ("Game room");
- four profiles, each with its own RomM token and web sign-in cookies;
- Sam active;
- the clock at 8:42 pm.

`keys` drives the screen with remote/controller keys and takes `snap:` captures on the way.

The demo flags are needed because a JVM has no real controllers and no party server:
- `demo.pads` shows four controllers in the seats as connected.
- `demo.party` fills a party: Sam hosting, with Riley, Casey and Alex.

## 4. The trailer

```sh
cd ..                          # promo/trailer
node assets3.js                # phone Join/Talk screens and pads into final/
python3 music5.py music5.wav
# frames for frame-exact playback: final/frames/<clip>/0001.jpg ... from each clip
for f in final/clips/*.mp4; do n=$(basename $f .mp4); mkdir -p final/frames/$n; ffmpeg -i $f -q:v 3 final/frames/$n/%04d.jpg; done
PAGE=trailer5.html MUSIC=music5.wav DUR=60 node render.js yosemite-arcade-trailer.mp4
```
