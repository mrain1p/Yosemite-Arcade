package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.hardware.input.InputManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Base64;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * Arcade TV's own stream player. RomM still runs the session (claim, heartbeat, save-and-exit) and
 * the server streams with Selkies; everything on the TV is native:
 *   SelkiesSocket (websocket) → VideoPipe (hardware low-latency decoder → SurfaceView)
 *                             → AudioEngine (Opus → AAudio low-latency output)
 *   PadBridge → StreamInput (controller messages sent the moment they change)
 * If the native player can't start, it says why (Try again / Back); RomM's web player is only used when the setting is off.
 */
public class StreamActivity extends Activity implements PadBridge.Listener, SelkiesSocket.Listener,
        VideoPipe.Listener {

    static final String EXTRA_ROM = "rom", EXTRA_API = "api", EXTRA_STREAM = "streamOrigin",
            EXTRA_DIRECT = "directHost", EXTRA_NAME = "name",
            EXTRA_STATE = "state", // a save state picked on the game page: start from it, no picker
            EXTRA_INVITE = "invite", // a friend's player link (JoinActivity): join their game as a guest
            // a game someone on this server opened to others (the library's "Playing now" row): join it, no picker
            EXTRA_OPEN = "openToOthers", // this launch can be joined, whatever the setting says
            EXTRA_NEWEST = "newest", // continue from the newest save state without asking (after "Open to others")
            EXTRA_JOIN_PLATFORM = "joinPlatform", EXTRA_JOIN_CONTAINER = "joinContainer", EXTRA_JOIN_HOST = "joinHost",
            EXTRA_PARTY = "party", // the party's game (Party): the others follow the host in and out
            EXTRA_LET_IN = "letIn"; // names who asked to join: invited (and let in) once the reopened game runs

    final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread workThread;
    Handler work;             // RomM API calls, heartbeats
    Store store;
    PadBridge pads;
    StreamSession session;
    SelkiesSocket socket;
    VideoPipe video;
    AudioEngine audio;
    StreamInput input;

    FrameLayout root;
    private SurfaceView surfaceView;
    StreamScreens.Launch launch;
    private StreamScreens.ResumePicker picker;
    StreamScreens.StatsOverlay statsView;
    private android.graphics.Bitmap coverArt;
    String platformName = "", emulator = "";
    StreamScreens.GameMenu panel;
    JSONObject romJson;
    String roomUserToken; // the stream server's token for us (session context), for invites and its menu
    private boolean emuMenuOpen;
    boolean inviteMode;   // a friend's game from an invite link: no RomM at all
    private String inviteLink;
    boolean joined;       // playing in someone else's session (RomM Join): no claim, no saving, Leave  // RetroArch's own menu is showing (we opened it): Back closes it

    int romId;
    String apiOrigin, streamOrigin, directHost, gameName = "";
    /** The game's stream seat path on streamOrigin ("/streaming", "/streaming2", ...): from RomM's host / the invite. */
    volatile String station = "/streaming";
    volatile boolean playing, ending;
    private boolean triedDirect, gotPicture;
    private int reconnects;
    private long openedAt, startedAt;
    private volatile int lastVideoId = -1;
    private volatile long lastVideoAt;
    private long lastKeyRequest;
    private android.net.wifi.WifiManager.WifiLock wifiLock;
    String token;
    // stats bookkeeping
    private long sFramesIn, sFramesShown, sFramesReleased, sBytes, sAt, sDecodeSum, sDecodeCount;
    private final StringBuilder summary = new StringBuilder();
    private final java.util.TreeMap<String, Integer> keyReasons = new java.util.TreeMap<>();
    private int worstSoundMs = -1, soundSum, soundCount;

    private final InputManager.InputDeviceListener deviceListener = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int id) { }
        @Override public void onInputDeviceChanged(int id) { }
        @Override public void onInputDeviceRemoved(int id) { pads.onDeviceRemoved(id); }
    };

    /** Starts the native player for a game. directHost: at home, the NAS address to reach the https name directly. */
    static Intent intent(Context c, int romId, String apiOrigin, String streamOrigin, String directHost) {
        return new Intent(c, StreamActivity.class).putExtra(EXTRA_ROM, romId).putExtra(EXTRA_API, apiOrigin)
                .putExtra(EXTRA_STREAM, streamOrigin).putExtra(EXTRA_DIRECT, directHost);
    }

    // ---- lifecycle ------------------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        Auth.load(this);
        romId = getIntent().getIntExtra(EXTRA_ROM, 0);
        apiOrigin = getIntent().getStringExtra(EXTRA_API);
        streamOrigin = getIntent().getStringExtra(EXTRA_STREAM);
        directHost = getIntent().getStringExtra(EXTRA_DIRECT);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setPreferMinimalPostProcessing(true); // TV game mode (ALLM)
        buildUi();
        Library.trimMemory(); // the library's covers aren't needed during a game: this TV is short on memory
        pads = new PadBridge(this, store.slots());
        // a controller that wakes up mid-game takes a free player, never one a phone or a guest plays as
        pads.setTaken(slot -> { StreamInput in = input; return (in != null && in.isExternal(slot)) || party.guestHeld.contains(slot + 1); });
        ((InputManager) getSystemService(Context.INPUT_SERVICE)).registerInputDeviceListener(deviceListener, main);
        workThread = new HandlerThread("arcade-session");
        workThread.start();
        work = new Handler(workThread.getLooper());
        video = new VideoPipe(this, store.smoothPacing());
        video.autoRate = store.frameRateAuto();
        audio = new AudioEngine();
        session = new StreamSession(apiOrigin, romId);
        startedAt = System.currentTimeMillis();
        inviteLink = getIntent().getStringExtra(EXTRA_INVITE);
        if (inviteLink == null) Hangout.hold(this, this, apiOrigin); // "can I join?" and messages reach us in the game
        partyGame = getIntent().getBooleanExtra(EXTRA_PARTY, false) && Party.in();
        if (partyGame && getIntent().getStringExtra(EXTRA_JOIN_PLATFORM) != null) { // a guest in the party's game
            Party.inGame = true;
            Party.gameOver = () -> {
                if (isFinishing()) return;
                android.widget.Toast.makeText(getApplicationContext(), "The game ended. Back to the party.", android.widget.Toast.LENGTH_LONG).show();
                closeMenu();
                endSession(false, "Party game ended");
                finish();
                if (Party.in()) startActivity(Party.screen(this)); // wherever we came from: everyone meets in the party again
            };
        }
        if (inviteLink != null) {
            inviteMode = true;
            launch.setSteps("Opening the invite", "Taking a seat in your friend's game", "Connecting picture and sound", "Starting");
            work.post(this::prepareInvite);
        } else {
            work.post(this::prepare);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pads != null) pads.reloadOptions();
        hideSystemUi();
        Ui.applyDisplayMode(this);
        updateWifiLock(true);
        main.removeCallbacks(statsTick);
        main.postDelayed(statsTick, 1000);
        Hangout.listen(hang);
        Party.gameLines = partyLines;
    }

    /** Party chat during the game: a notice over the picture (the game menu's Party button answers). */
    private final Party.Lines partyLines = (from, text) ->
            Overlays.notice(this, root, from.isEmpty() ? "Party: " + text : from + ":  " + text, 8000); // (long enough to read)

    /** The game menu's Party view: who is in it, its last lines, Say something, Invite people. */
    private void showParty() {
        if (panel == null || !Party.in()) return;
        java.util.List<String> lines = new java.util.ArrayList<>();
        lines.add((Party.hosting ? "Your party" : Party.host + "'s party") + ":  " + android.text.TextUtils.join(", ", Party.members));
        java.util.List<String[]> chat = Party.chat;
        for (int i = Math.max(0, chat.size() - 4); i < chat.size(); i++) {
            String[] c = chat.get(i);
            lines.add(c[0].isEmpty() ? c[1] : c[0] + ":  " + c[1]);
        }
        if (chat.isEmpty()) lines.add("Nothing said yet");
        String[] labels = {"Say something to the party", "Invite people to the party"};
        Runnable[] actions = {
                () -> { closeMenu(); Messages.pickText(this, "Say what to the party?", Party::say); },
                () -> { closeMenu(); PartyActivity.pickInvite(this); }
        };
        panel.showSub("Party · the game keeps running", panel.withLines(lines.toArray(new String[0]), panel.choiceRow(labels, actions)));
    }

    @Override
    protected void onPause() {
        if (Party.gameLines == partyLines) Party.gameLines = null;
        Hangout.unlisten(hang);
        pads.releaseAll();
        StreamInput in = input;
        if (in != null) in.releaseRemote();
        updateWifiLock(false);
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Leaving the app mid-game (Home button): save and quit right away, like RomM's own page does.
        if (!isFinishing() && !ending) { endSession(true, "Left the app"); finish(); }
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (!ending) endSession(true, "Closed");
        teardown();
        for (String n : asking) answer(n, false, "has ended their game");
        asking.clear();
        if (partyGame) {
            if (Party.hosting && !joined) Party.ended(); // everyone in the party goes back to it
            else { Party.gameOver = null; Party.leftGame(); }
        }
        Hangout.unlisten(hang);
        Hangout.release(this);
        ((InputManager) getSystemService(Context.INPUT_SERVICE)).unregisterInputDeviceListener(deviceListener);
        workThread.quitSafely();
        super.onDestroy();
    }

    private void teardown() {
        pads.setDirect(null);
        // runs twice (ending the session, then onDestroy): everything here must be safe to repeat
        if (input != null) for (ExtraSeat e : input.extraSeats()) e.stop();
        if (socket != null) socket.close();
        if (party.room != null) party.room.stop();
        if (party.roomMedia != null) party.roomMedia.stop();
        LocalMedia mine = party.mine;
        if (mine != null) mine.stop();
        if (party.hub != null) { party.hub.stop(); party.hub = null; }
        video.stop();
        audio.stop();
        updateWifiLock(false);
    }

    // ---- screen ----------------------------------------------------------------------------------

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setFocusable(true);
        setContentView(root);
        surfaceView = new SurfaceView(this);
        root.addView(surfaceView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        surfaceView.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder h) {
                if (Build.VERSION.SDK_INT >= 30) {
                    try { h.getSurface().setFrameRate(60f, android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE); } catch (Exception ignored) { }
                }
                video.setSurface(h.getSurface());
            }
            @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { }
            @Override public void surfaceDestroyed(SurfaceHolder h) { video.setSurface(null); }
        });

        launch = new StreamScreens.Launch(this);
        launch.setSteps("Reserving a console on your server", "Starting the emulator", "Connecting picture and sound",
                "Starting the game");
        root.addView(launch, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        statsView = new StreamScreens.StatsOverlay(this);
        float k = StreamScreens.scale(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        lp.setMargins(Math.round(32 * k), Math.round(28 * k), 0, 0);
        root.addView(statsView, lp);
        statsView.setLevel(store.statsLevel());
        root.requestFocus();
        if (Build.VERSION.SDK_INT >= 30) {
            root.requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_JOYSTICK | InputDevice.SOURCE_CLASS_BUTTON);
        }
    }

    /** Loading step i under way, with a note beside it (main thread or not). */
    private void step(final int i, final String note) {
        main.post(() -> { if (launch != null && !launch.showingProblem()) launch.step(i, note); });
    }

    // ---- 1. session: resume choice, claim, wait for the room ------------------------------------

    /**
     * One tile can stand for several copies of a game (RomM folds them together). Some copies can't be started
     * as they are: a 3DS ".cia" is an installer, and the 3DS emulator only asks whether to install it. When the
     * copy we were given is one of those and another copy can run, that one is used.
     */
    private JSONObject runnableCopy(JSONObject rom) {
        if (rom == null || !"3ds".equals(str(rom, "platform_slug")) || !isInstaller(rom)) return rom;
        org.json.JSONArray others = rom.optJSONArray("sibling_roms");
        for (int i = 0; others != null && i < others.length(); i++) {
            JSONObject s = others.optJSONObject(i);
            if (s == null) continue;
            StreamSession other = new StreamSession(apiOrigin, s.optInt("id"));
            JSONObject o = other.rom();
            if (o != null && !isInstaller(o)) {
                DebugLog.add(this, DebugLog.EVENT, "Native stream: " + str(rom, "fs_name") + " is an installer; starting the copy "
                        + str(o, "fs_name") + " instead");
                romId = other.romId;
                session = other;
                return o;
            }
        }
        return rom;
    }

    private static boolean isInstaller(JSONObject rom) {
        String ext = str(rom, "fs_extension").toLowerCase(java.util.Locale.ROOT);
        if (ext.isEmpty()) { String n = str(rom, "fs_name"); int d = n.lastIndexOf('.'); ext = d < 0 ? "" : n.substring(d + 1).toLowerCase(java.util.Locale.ROOT); }
        return ext.equals("cia") || ext.endsWith(".cia") || str(rom, "fs_name").toLowerCase(java.util.Locale.ROOT).endsWith(".cia");
    }

    private void prepare() {
        JSONObject rom = runnableCopy(session.rom());
        romJson = rom;
        if (rom == null) { main.post(() -> fail("Can't reach your server", "Arcade TV couldn't reach your RomM server.", true)); return; }
        gameName = str(rom, "name");
        if (gameName.isEmpty()) gameName = str(rom, "fs_name_no_ext");
        if (gameName.isEmpty()) gameName = "Game";
        platformName = str(rom, "platform_custom_name");
        if (platformName.isEmpty()) platformName = str(rom, "platform_display_name");
        session.loadConfig(str(rom, "platform_slug"));
        emulator = session.label == null ? "" : session.label;
        Store.Server server = store.active();
        String sn = server == null || server.name == null ? "" : server.name.trim();
        final String serverName = sn.isEmpty() || sn.matches("[0-9.:]+") ? "your server" : sn; // an address isn't a name
        main.post(() -> {
            launch.setGame(gameName, platformName, emulator.isEmpty() ? null : emulator + " · streamed from " + serverName, null);
            launch.rename(0, "Reserving a " + (platformName.isEmpty() ? "game" : platformName) + " console on " + serverName);
            if (!emulator.isEmpty()) launch.rename(1, "Starting " + emulator);
        });
        coverArt = HomeData.image(this, apiOrigin, str(rom, "path_cover_large"), 400, 600);
        main.post(() -> launch.setCover(coverArt));

        String joinPlatform = getIntent().getStringExtra(EXTRA_JOIN_PLATFORM);
        if (joinPlatform != null && !joinPlatform.isEmpty()) { // picked in the library's "Playing now" row
            StreamScreens.Choice c = new StreamScreens.Choice();
            String who = getIntent().getStringExtra(EXTRA_JOIN_HOST);
            c.title = "Join " + (who == null || who.isEmpty() ? "the running game" : who + "'s game");
            c.joinPlatform = joinPlatform;
            c.joinContainer = getIntent().getStringExtra(EXTRA_JOIN_CONTAINER);
            main.post(() -> launch.setSub("Joining " + c.title.replaceFirst("^Join ", "")));
            joinGame(c);
            return;
        }
        // where to start: save states RomM offers for streams, in-game saves when the system can boot from one
        java.util.Set<Integer> pickable = new java.util.HashSet<>();
        for (int id : session.resumableStates()) pickable.add(id);
        int forced = getIntent().getIntExtra(EXTRA_STATE, 0);
        if (forced > 0 && pickable.contains(forced)) { claim(forced, null, null); return; }
        if (getIntent().getBooleanExtra(EXTRA_NEWEST, false) && !pickable.isEmpty()) {
            int newest = 0;
            for (int id : pickable) newest = Math.max(newest, id);
            claim(newest, null, null);
            return;
        }
        java.util.List<StreamScreens.Choice> states = new java.util.ArrayList<>();
        org.json.JSONArray all = pickable.isEmpty() ? new org.json.JSONArray() : session.statesList();
        for (int i = 0; i < all.length(); i++) {
            JSONObject st = all.optJSONObject(i);
            if (st == null || !pickable.contains(st.optInt("id"))) continue;
            StreamScreens.Choice c = new StreamScreens.Choice();
            c.stateId = st.optInt("id");
            c.time = StreamScreens.isoTime(str(st, "updated_at").isEmpty() ? str(st, "created_at") : str(st, "updated_at"));
            c.when = StreamScreens.when(c.time);
            c.title = "Save state · " + lower(c.when);
            JSONObject shot = st.optJSONObject("screenshot");
            c.picUrl = shot == null ? null : str(shot, "download_path"); // picture loaded below
            states.add(c);
        }
        java.util.Collections.sort(states, (x, y) -> Long.compare(y.time, x.time));
        if (states.size() > 9) states = new java.util.ArrayList<>(states.subList(0, 9));
        for (int i = 0; i < states.size(); i++) {
            StreamScreens.Choice c = states.get(i);
            c.picture = HomeData.image(this, apiOrigin, c.picUrl, i == 0 ? 980 : 330, i == 0 ? 380 : 160);
        }
        StreamScreens.Choice save = null;
        if (session.savePicker) {
            org.json.JSONArray saves = session.savesList();
            long newest = 0;
            for (int i = 0; i < saves.length(); i++) {
                JSONObject sv = saves.optJSONObject(i);
                if (sv == null) continue;
                long t = StreamScreens.isoTime(str(sv, "updated_at").isEmpty() ? str(sv, "created_at") : str(sv, "updated_at"));
                if (t < newest) continue;
                newest = t;
                save = new StreamScreens.Choice();
                save.saveId = sv.optInt("id");
                save.time = t;
                save.when = StreamScreens.when(t);
                save.line = "The game's own save from " + lower(save.when) + (saves.length() > 1 ? " (newest of " + saves.length() + ")" : "");
            }
        }
        StreamScreens.Choice join = null;
        org.json.JSONArray js = session.joinable();
        for (int i = 0; i < js.length() && join == null; i++) {
            JSONObject j = js.optJSONObject(i);
            if (j == null) continue;
            join = new StreamScreens.Choice();
            String who = str(j, "host_username");
            long since = StreamScreens.isoTime(str(j, "claimed_at"));
            join.title = "Join " + (who.isEmpty() ? "the running game" : who + "'s game");
            join.line = "Playing since " + lower(StreamScreens.when(since)) + " · you join as another player";
            join.joinPlatform = str(j, "platform");
            join.joinContainer = str(j, "container");
        }
        if (states.isEmpty() && save == null && join == null) { claim(null, null, null); return; }
        final StreamScreens.Choice fresh = new StreamScreens.Choice();
        fresh.title = "Start fresh";
        fresh.line = "From the title screen; your saves stay as they are";
        final StreamScreens.Choice cont = states.isEmpty() ? null : states.get(0);
        if (cont != null) cont.line = (emulator.isEmpty() ? "" : emulator + " · ") + "the newest save state";
        final StreamScreens.Choice inGame = save;
        final java.util.List<StreamScreens.Choice> others = states.size() > 1 ? states.subList(1, states.size()) : null;
        final int total = pickable.size();
        final StreamScreens.Choice joinChoice = join;
        final String warning = cont != null && inGame != null && inGame.time > cont.time + 120_000 // quitting writes both at once
                ? "Your in-game save from " + lower(inGame.when) + " is newer than this state. Continuing from the state may roll that progress back."
                : null;
        // started open for this one game (a party, "Open to others"): the pill says so, and the setting isn't touched
        final boolean forcedOpen = getIntent().getBooleanExtra(EXTRA_OPEN, false);
        main.post(() -> {
            if (isFinishing() || ending) return;
            picker = new StreamScreens.ResumePicker(this, gameName, coverArt, cont, inGame, fresh, others, total, warning,
                    joinChoice, store.playWithOthers() || forcedOpen, c -> {
                if (!forcedOpen) store.setPlayWithOthers(picker.multiplayer);
                root.removeView(picker);
                picker = null;
                if (c.joinPlatform != null) {
                    launch.setSub("Joining " + c.title.replaceFirst("^Join ", ""));
                    work.post(() -> joinGame(c));
                    return;
                }
                launch.setSub(c.stateId != null ? "Continuing from your save state of " + lower(c.when)
                        : c.saveId != null ? "Starting with your in-game save of " + lower(c.when) : "Starting fresh");
                work.post(() -> claim(c.stateId, c.saveId, null));
            });
            root.addView(picker, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            picker.focusFirst();
        });
    }

    private static String lower(String when) {
        return when == null || when.isEmpty() ? "" : Character.toLowerCase(when.charAt(0)) + when.substring(1);
    }

    /**
     * The in-game save filed at the same quit as this state (RomM writes the state, then the save archive a few
     * seconds later). Without it RomM restores the NEWEST in-game save, and a state older than that save leaves
     * the game with a stale picture of its memory card: GameCube games (Pikmin 2) then hang on their next save.
     */
    private Integer pairedSave(int stateId) {
        JSONObject st = session.state(stateId);
        if (st == null) return null;
        long t = StreamScreens.isoTime(str(st, "created_at"));
        if (t <= 0) return null;
        String emu = str(st, "emulator");
        org.json.JSONArray saves = session.savesList();
        Integer best = null;
        long bestGap = Long.MAX_VALUE;
        for (int i = 0; i < saves.length(); i++) {
            JSONObject sv = saves.optJSONObject(i);
            if (sv == null) continue;
            String e = str(sv, "emulator");
            if (!emu.isEmpty() && !e.isEmpty() && !emu.equals(e)) continue;
            long gap = StreamScreens.isoTime(str(sv, "created_at")) - t;
            if (gap < -5_000 || gap > 60_000) continue;
            if (Math.abs(gap) < bestGap) { bestGap = Math.abs(gap); best = sv.optInt("id"); }
        }
        return best;
    }

    private void claim(final Integer stateId, Integer pickedSave, String cardImport) {
        step(0, null);
        openToOthers = store.playWithOthers() || getIntent().getBooleanExtra(EXTRA_OPEN, false);
        // only where RomM lets a game boot from a chosen save: elsewhere (GameCube) it refuses save_id with a 400
        if (stateId != null && pickedSave == null && session.savePicker) {
            pickedSave = pairedSave(stateId);
            if (pickedSave != null) DebugLog.add(this, DebugLog.EVENT, "Native stream: state " + stateId + " starts with the in-game save " + pickedSave + " from the same quit");
        }
        final Integer saveId = pickedSave;
        RommApi.Reply first = session.claim(stateId, saveId, cardImport, openToOthers);
        if (first.code == 400 && saveId != null && stateId != null) {
            // "This emulator always restores the newest save": start from the state alone, as before 0.24.4
            DebugLog.add(this, DebugLog.EVENT, "Native stream: RomM refused the in-game save with the state (" + first.code + "), starting from the state alone");
            first = session.claim(stateId, null, cardImport, openToOthers);
        }
        final RommApi.Reply r = first;
        if (r.code == 409) {
            JSONObject b = r.json();
            JSONObject d = b.optJSONObject("detail") != null ? b.optJSONObject("detail") : b;
            String other = str(d, "rom_name");
            long since = StreamScreens.isoTime(str(d, "claimed_at"));
            String msg = d.optBoolean("draining") ? "The last game on it is still shutting down. Try again in a moment."
                    : (other.isEmpty() ? "Someone else is playing on it." : other + " has been playing on it"
                    + (since > 0 ? " since " + lower(StreamScreens.when(since)) : "") + ".")
                    + " You can play when that game ends.";
            main.post(() -> launch.showProblem("The " + (platformName.isEmpty() ? "game" : platformName) + " console is in use", msg,
                    new String[]{"Try again", "Back"}, new Runnable[]{this::retry, this::leave}));
            return;
        }
        if (r.code == 428) { // RomM found a memory card on the console: keep it or start with a fresh one
            main.post(() -> launch.showProblem("Memory card found",
                    "The console already has a memory card with saves on it. Import it into your RomM library, or erase it and start with a fresh card.",
                    new String[]{"Import this card", "Erase and start fresh", "Back"},
                    new Runnable[]{() -> { launch.step(0, null); work.post(() -> claim(stateId, saveId, "adopt")); },
                            () -> { launch.step(0, null); work.post(() -> claim(stateId, saveId, "discard")); }, this::leave}));
            return;
        }
        if (r.code == 401 || r.code == 403) {
            main.post(() -> fail("Signed out of RomM", "Sign in again (Settings › Server & sign-in), then try again.", false));
            return;
        }
        if (!r.ok()) {
            main.post(() -> fail("The game didn't start", "RomM couldn't start the game (" + r.code + " " + shortBody(r.body) + ").", true));
            return;
        }
        if (ending) { session.release(); return; } // Back while the claim was on its way: free the console
        DebugLog.add(this, DebugLog.EVENT, "Native stream: claimed " + session.platform + " (" + session.label + ") for " + gameName);
        step(1, "Usually about 20 seconds");
        long until = System.currentTimeMillis() + 120_000;
        while (!ending && System.currentTimeMillis() < until) {
            JSONObject s = session.status();
            if (s != null) {
                String host = str(s, "host"); // JSON null while the room is still starting
                String t = StreamSession.token(host);
                if (t != null && "active".equals(str(s, "status"))) { token = t; station = StreamSession.station(host); break; }
                if (s.has("termination") && !s.isNull("termination")) {
                    main.post(() -> fail("The game didn't start", endedText(s.optJSONObject("termination"),
                            "The server stopped the game before it started."), true));
                    return;
                }
                String phase = str(s, "extraction_phase").toLowerCase(java.util.Locale.ROOT);
                step(1, phase.isEmpty() ? "Usually about 20 seconds"
                        : phase.contains("pkg") || phase.contains("install") ? "Installing the game files…" : "Unpacking the game…");
            }
            try { Thread.sleep(500); } catch (InterruptedException e) { return; }
        }
        if (ending) return;
        if (token == null) { main.post(() -> fail("The game didn't start", "The game didn't start in time.", true)); return; }
        work.postDelayed(heartbeat, 15_000);
        work.post(party::loadRoomContext);
        step(2, null);
        main.post(this::connect);
    }

    /**
     * A friend's game from their invite link: the stream server seats us (GET session/context?invite=) and that
     * seat's token opens the stream. No sign-in to their RomM, nothing claimed or saved here.
     */
    private void prepareInvite() {
        Uri u = Uri.parse(inviteLink);
        streamOrigin = u.getScheme() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
        directHost = null;
        station = StreamSession.station(inviteLink);
        String inv = u.getQueryParameter("invite");
        step(0, null);
        java.net.HttpURLConnection c = null;
        int code = 0;
        String body = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(streamOrigin + station + "/api/session/context?invite="
                    + java.net.URLEncoder.encode(inv == null ? "" : inv, "UTF-8")).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            code = c.getResponseCode();
            java.io.InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
            if (in != null) {
                java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                body = o.toString("UTF-8");
            }
        } catch (Exception e) {
            code = 0;
        } finally {
            if (c != null) c.disconnect();
        }
        JSONObject o = null;
        try { if (code == 200 && body != null) o = new JSONObject(body); } catch (Exception ignored) { }
        String t = o == null ? "" : str(o, "userToken");
        if (t.isEmpty()) {
            final String why = code == 0 ? "Arcade TV couldn't reach your friend's server. Check the link and this TV's internet."
                    : code == 409 ? "Your friend's game isn't running any more. Ask them to start it and send a new link."
                    : code == 401 ? "This invite link doesn't work any more. Ask your friend for a new one."
                    : code == 429 ? "Your friend's game is full."
                    : "Your friend's server said no (" + code + ").";
            DebugLog.add(this, DebugLog.ERROR, "Join a friend's game: " + code + " from " + u.getHost());
            main.post(() -> fail("Couldn't join", why, false));
            return;
        }
        joined = true;
        token = t;
        roomUserToken = t;
        gameName = str(o, "gameName");
        session.emulator = str(o, "emulator");
        final String host = str(o, "controllerName");
        final boolean watching = "readonly".equals(str(o, "userPermission"));
        DebugLog.add(this, DebugLog.EVENT, "Join a friend's game: seated in " + gameName + " (" + host + "'s game"
                + (watching ? ", watching" : "") + ")");
        main.post(() -> launch.setGame(gameName.isEmpty() ? "Your friend's game" : gameName, host + "'s game",
                watching ? "Watching" : "Playing as a guest", null));
        work.post(party::loadRoomContext);
        step(2, null);
        main.post(this::connect);
    }

    /** Someone else's game (RomM Join): RomM gives us the room; we connect as another player. */
    private void joinGame(StreamScreens.Choice c) {
        step(0, null);
        RommApi.Reply r = session.join(c.joinPlatform, c.joinContainer);
        // the party's game (or a host who just let us in) may still be getting ready to take players: a few tries
        for (int i = 0; i < 4 && !r.ok() && r.code != 0 && (partyGame || i < 1) && !ending; i++) {
            try { Thread.sleep(3000); } catch (InterruptedException e) { break; }
            r = session.join(c.joinPlatform, c.joinContainer);
        }
        final RommApi.Reply rr = r;
        String host = r.ok() ? str(r.json(), "host") : "";
        String t = StreamSession.token(host);
        if (t == null) {
            main.post(() -> fail("Couldn't join", rr.code == 0 ? "Arcade TV couldn't reach your server."
                    : "That game is no longer open to other players (" + rr.code + ").", false));
            return;
        }
        joined = true;
        token = t;
        station = StreamSession.station(host);
        DebugLog.add(this, DebugLog.EVENT, "Native stream: joined " + c.title);
        // into the stream's room too: that's where the host sees us and hands us a player seat (without it we
        // only watched), and where chat, voices and cameras are
        work.post(party::loadRoomContext);
        step(2, null);
        main.post(this::connect);
    }

    /** AUTH_SUCCESS / ROLE_UPDATE {role, slot}: which gamepad slots this connection may drive. */
    private void seats(String json) {
        try {
            JSONObject o = new JSONObject(json);
            int[] allowed;
            // The host is unrestricted only when the server gives it no slot; since the Dec 2026 stream server it
            // holds one slot like everyone else and other indexes are refused ("DENIED gamepad input").
            if ("controller".equals(o.optString("role")) && (o.isNull("slot") || !o.has("slot"))) allowed = null;
            else {
                Object sl = o.opt("slot");
                java.util.List<Integer> l = new java.util.ArrayList<>();
                if (sl instanceof Number) l.add(((Number) sl).intValue() - 1);
                else if (sl instanceof org.json.JSONArray) for (int i = 0; i < ((org.json.JSONArray) sl).length(); i++) l.add(((org.json.JSONArray) sl).optInt(i) - 1);
                allowed = new int[l.size()];
                for (int i = 0; i < allowed.length; i++) allowed[i] = l.get(i);
            }
            final int[] a = allowed;
            main.post(() -> {
                StreamInput in = input;
                if (in == null) return;
                in.setAllowed(a);
                in.onPadsChanged(pads);
                if (a != null) {
                    String which = a.length == 0 ? "watching (no player seat yet)" : "player " + (a[0] + 1);
                    DebugLog.add(this, DebugLog.EVENT, "Native stream: our seat: " + which);
                    if (inviteMode) Overlays.notice(this, root, a.length == 0 ? "You're watching. The host can give you a player seat." : "You're player " + (a[0] + 1));
                }
            });
        } catch (Exception ignored) { }
    }

    /** "An administrator (admin) ended your streaming session. Reason: …" from RomM's termination. */
    private static String endedText(JSONObject t, String fallback) {
        if (t == null) return fallback;
        String by = str(t, "ended_by"), why = str(t, "reason");
        String m = by.isEmpty() ? fallback : "An administrator (" + by + ") ended your streaming session.";
        return why.isEmpty() ? m : m + " Reason: " + why;
    }

    private volatile boolean openToOthers; // this game was started with joining on

    // ---- other Arcade TVs on the server (the hangout): "can I join?", messages, the party ------------

    boolean partyGame;                                  // the party's game (Party): started for it, or joined from it
    private final java.util.List<String> asking = new java.util.ArrayList<>(); // asked to join, not answered yet

    private final Hangout.Listener hang = (type, from, m) -> {
        String who = from.isEmpty() ? "Someone" : from;
        switch (type) {
            case "ask":
                if (joined || inviteMode || !playing || ending) return false; // not ours to open: they hear "not now"
                if (!asking.contains(from)) asking.add(from);
                DebugLog.add(this, DebugLog.EVENT, who + " asks to join");
                Overlays.notice(this, root, who + " asks to join  ·  open the game menu to let them in");
                return true;
            case "msg":
                lastFrom = from;
                Overlays.notice(this, root, who + ":  " + m.optString("text"));
                return true;
            case "answer":
                Overlays.notice(this, root, who + (m.optBoolean("ok") ? " said yes" : " " + m.optString("text", "can't let you in right now")));
                return true;
            case "invite":
                Overlays.notice(this, root, who + " invites you to " + m.optString("rom_name", "a game") + "  ·  it's waiting for you after this game");
                return false; // the card comes up again on the next of our screens
            case "party-invite":
                Overlays.notice(this, root, who + " invites you to a party  ·  it's waiting for you after this game");
                return false;
            case "game-over": // the host of the game we joined ended it: leave now instead of trying to reconnect
                if (!joined || inviteMode || ending || m.optInt("rom_id") != romId
                        || !from.equalsIgnoreCase(getIntent().getStringExtra(EXTRA_JOIN_HOST))) return false;
                android.widget.Toast.makeText(getApplicationContext(), who + " ended the game", android.widget.Toast.LENGTH_LONG).show();
                closeMenu();
                endSession(false, "The host ended the game");
                finish();
                if (partyGame && Party.in()) startActivity(Party.screen(this));
                return true;
            default:
                return false;
        }
    };
    private String lastFrom; // who wrote last (the menu offers a reply)

    private void answer(String to, boolean ok, String text) {
        try {
            JSONObject b = new JSONObject().put("rom_id", romId).put("ok", ok);
            if (text != null) b.put("text", text);
            Hangout.send("answer", b, to);
        } catch (Exception ignored) { }
    }

    /** An invite to this game; auto: they asked, so their TV joins without asking them again. */
    private void inviteTo(java.util.List<String> names, boolean auto) {
        if (names.isEmpty()) return;
        try {
            JSONObject b = new JSONObject().put("rom_id", romId).put("rom_name", gameName).put("platform", session.platform)
                    .put("container", session.container).put("host", Hangout.me()).put("auto", auto);
            Hangout.send("invite", b, names);
        } catch (Exception ignored) { }
    }

    /** Someone asked to join: open the game to others if it isn't yet (a quick save and restart), then let them in. */
    private void letIn(String name) {
        asking.remove(name);
        DebugLog.add(this, DebugLog.EVENT, "Letting " + name + " in");
        answer(name, true, null);
        if (openToOthers) {
            closeMenu();
            inviteTo(java.util.Collections.singletonList(name), true);
            Overlays.notice(this, root, "Letting " + name + " in…");
            return;
        }
        java.util.ArrayList<String> in = new java.util.ArrayList<>(asking);
        in.add(0, name);
        asking.clear();
        getIntent().putStringArrayListExtra(EXTRA_LET_IN, in);
        reopenForOthers();
    }

    /** The game is up (the loading screen just went away). */
    private void gameRuns() {
        if (joined || inviteMode) return;
        if (partyGame && Party.hosting) Party.started(romId, gameName, session.platform, session.container);
        java.util.ArrayList<String> waitingIn = getIntent().getStringArrayListExtra(EXTRA_LET_IN);
        if (waitingIn != null && openToOthers) {
            getIntent().removeExtra(EXTRA_LET_IN); // once
            inviteTo(waitingIn, true);
            Overlays.notice(this, root, "Letting " + android.text.TextUtils.join(", ", waitingIn) + " in…");
        }
    }

    /**
     * RomM decides "others can join" when a game starts and can't change it afterwards. So opening a running game
     * to others is: quick save, end, and the same game again from that save with joining on. A few seconds.
     */
    private void reopenForOthers() {
        if (ending || joined || inviteMode || session.claimedAt == null) return;
        closeMenu();
        ending = true;
        logSummary("Reopening for others, saved");
        teardown();
        android.widget.Toast.makeText(getApplicationContext(), "Saving, then opening your game to others…", android.widget.Toast.LENGTH_LONG).show();
        final StreamSession s = session;
        new Thread(() -> {
            RommApi.Reply r = s.saveAndExit(true);
            if (r.code == 0) { // no answer: ask once more; never release over a save that may still be running
                try { Thread.sleep(3000); } catch (InterruptedException ignored) { }
                r = s.saveAndExit(true);
            }
            if (r.code >= 400) s.release();
            final boolean saved = r.ok() && r.json().optBoolean("saved", true);
            if (!saved) DebugLog.add(this, DebugLog.ERROR, "Native stream: save before opening to others failed (" + r.code + ")");
            main.post(() -> {
                // this game only: the setting for future games (Settings > Streaming) stays as it is
                Intent again = new Intent(getIntent()).putExtra(EXTRA_NEWEST, saved).putExtra(EXTRA_OPEN, true);
                finish();
                startActivity(again);
            });
        }, "arcade-stream-reopen").start();
    }

    /** Start over: same game, a new claim. */
    private void retry() {
        endSession(false, "Try again");
        Intent again = getIntent();
        finish(); // first: a singleTop screen that isn't finishing would just get the intent itself
        startActivity(again);
    }

    /** Back to the game page (frees anything claimed, without saving). */
    private void leave() {
        endSession(false, "Back before playing");
        finish();
    }

    private final Runnable heartbeat = new Runnable() {
        @Override public void run() {
            if (ending) return;
            JSONObject s = session.heartbeat();
            if (s != null && !"active".equals(s.optString("status", "active"))) {
                main.post(() -> fail("Session ended", endedText(s.optJSONObject("termination"), "Your streaming session ended on the server."), false));
                return;
            }
            work.postDelayed(this, 15_000);
        }
    };

    // ---- 2. connection ---------------------------------------------------------------------------

    /** The one pending (re)connect: scheduling it again replaces the earlier one, so two sockets never run. */
    private final Runnable connectTask = this::connect;
    private int volumePct = 100;

    /** A fresh sound engine (each connection gets one), keeping the volume picked in the menu. */
    private void newAudio() {
        audio.stop();
        audio = new AudioEngine();
        audio.setVolume(volumePct);
    }

    /**
     * The stream server gives each connection one player seat, so a second controller or phone on this TV takes a
     * participant seat of its own ({@link ExtraSeat}); the room seats it as the next free player.
     */
    private final ExtraSeat.Owner seatOwner = new ExtraSeat.Owner() {
        @Override public String invite() { return party.inviteLink("participant"); }
        @Override public void seatChanged(ExtraSeat seat) {
            main.post(() -> {
                if (ending) return;
                StreamInput in = input;
                if (in != null) in.seatChanged();
                if (seat.index >= 0) DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: " + seat.name + " has its own seat: player " + (seat.index + 1));
            });
        }
        @Override public void seatFailed(ExtraSeat seat, String why) {
            main.post(() -> {
                StreamInput in = input;
                if (in != null) in.seatFailed(seat);
                if (ending) return;
                DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: no seat for " + seat.name + " (" + why + ")");
                Overlays.notice(StreamActivity.this, root, "No free player spot for " + seat.name + " (" + why + ")");
            });
        }
    };

    private final StreamInput.Seats seatMaker = name -> {
        if (ending) return null;
        ExtraSeat e = new ExtraSeat(streamOrigin, directHost, name, seatOwner);
        new Thread(e::open, "extra-seat").start();
        return e;
    };

    private void connect() {
        if (ending) return;
        if (socket != null) socket.close(); // an older connection must not keep feeding the decoder
        Uri u = Uri.parse(streamOrigin);
        boolean tls = "https".equals(u.getScheme());
        int port = u.getPort() > 0 ? u.getPort() : (tls ? 443 : 80);
        String host = u.getHost();
        // At home: straight to the NAS for the https name (no router detour), once; then the normal way.
        String tcpHost = (tls && directHost != null && !triedDirect) ? directHost : host;
        if (tcpHost.equals(directHost)) triedDirect = true;
        String b64 = Base64.encodeToString(token.getBytes(StandardCharsets.UTF_8), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        socket = new SelkiesSocket(this);
        socket.silenceTimeoutMs = 15_000; // a stream sends picture or sound all the time: 15 s of nothing = reconnect
        StreamInput before = input;
        input = new StreamInput(socket);
        // the host's TV: players beyond our one seat get seats of their own (kept across a reconnect)
        if (!joined) input.setSeatMaker(seatMaker, before == null ? null : before.extraSeats());
        input.setGuestP1(party.guestHeld.contains(1));
        if (party.hub != null) for (java.util.Map.Entry<Integer, String> e : party.hub.players().entrySet()) {
            input.externalConnect(e.getKey(), e.getValue()); // phone players keep their places after a reconnect
        }
        openedAt = 0;
        socket.connect(tcpHost, port, tls ? host : null, host + (u.getPort() > 0 ? ":" + u.getPort() : ""),
                station + "/stream/api/websockets", new String[]{"selkies", "selkies.token." + b64}, streamOrigin);
        if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: connecting via " + tcpHost + " " + station);
    }

    @Override
    public void onOpen(String protocol) {
        openedAt = System.currentTimeMillis();
        try {
            JSONObject s = new JSONObject().put("encoder", "h264enc").put("framerate", 60)
                    .put("video_bitrate", 16000).put("audio_bitrate", 128000).put("rate_control_mode", "cbr")
                    .put("useCssScaling", false).put("displayScale", 1)
                    // TV hardware decoders take only 4:2:0 8-bit H.264; a browser that picked full colour / 10-bit
                    // leaves those on, and H.264 10-bit then falls to software x264 4:4:4 the TV can't decode
                    .put("video_fullcolor", false).put("video_10bit", false);
            socket.sendText("SETTINGS," + s);
        } catch (Exception ignored) { }
        if (!joined) socket.sendText("r,1920x1080"); // a guest seat may not size the host's display
        audio.start();
        step(3, null);
        main.post(() -> {
            pads.setDirect(input);
            input.onPadsChanged(pads);
            main.removeCallbacks(ackTick);
            main.post(ackTick);
            main.removeCallbacks(keepAlive);
            main.postDelayed(keepAlive, 500);
            main.removeCallbacks(pictureWatchdog);
            if (!gotPicture) main.postDelayed(pictureWatchdog, 10_000);
        });
    }

    /** Frame acks: the server slows the picture down when they stop (backpressure). On the main thread: never behind a slow API call. */
    private final Runnable ackTick = new Runnable() {
        @Override public void run() {
            if (ending || socket == null) return;
            int id = lastVideoId;
            if (id >= 0 && !joined) socket.sendText("CLIENT_FRAME_ACK " + id + " " + Math.max(0, (System.nanoTime() - lastVideoAt) / 1_000_000));
            main.postDelayed(this, 50);
        }
    };

    private final Runnable keepAlive = new Runnable() {
        @Override public void run() {
            if (ending || input == null) return;
            input.keepAlive();
            // The stream server releases a pad's held buttons when its last heartbeat is > 2.0 s old
            // (selkies key_stale_window); every 2 s raced that and cut held sticks/buttons mid-game.
            main.postDelayed(this, 500);
        }
    };

    private final Runnable pictureWatchdog = () -> {
        if (!gotPicture && !ending) {
            DebugLog.add(this, DebugLog.ERROR, "Native stream: no picture 10 s after connecting (decoder "
                    + video.decoderName() + ", frames in " + video.framesIn + ")");
            giveUp("No picture", inviteMode || joined ? "The picture from the other player's game didn't arrive."
                    : "The game started on your server, but its picture didn't reach this TV. Check the TV's network and try again.");
        }
    };

    @Override
    public void onText(String t) {
        if (t.startsWith("rumble,")) {
            String rt = t;
            StreamInput in0 = input;
            if (in0 != null) {   // the stream's gamepad index -> our pad (a guest seat may be player 2-4)
                String[] f = t.split(",");
                try { int local = in0.localFor(Integer.parseInt(f[1].trim())); if (local < 0) return; f[1] = String.valueOf(local); rt = android.text.TextUtils.join(",", f); } catch (Exception ignored) { }
            }
            final String rumbleMsg = rt;
            if (store.rumble()) main.post(() -> StreamInput.rumble(rumbleMsg, pads));
            if (party.hub != null) {
                String[] f = t.split(",");
                try { party.hub.rumble(Integer.parseInt(f[1].trim()), Math.round(Float.parseFloat(f[4]))); } catch (Exception ignored) { }
            }
            return;
        }
        if (t.contains("\"server_settings\"") && t.startsWith("{")) { noteServerSettings(t); return; }
        if (t.startsWith("AUTH_SUCCESS,") || t.startsWith("ROLE_UPDATE,")) seats(t.substring(t.indexOf(',') + 1));
        if (t.startsWith("AUTH_SUCCESS") || t.startsWith("MODE ") || t.startsWith("{\"type\": \"stream_resolution\"")
                || t.startsWith("{\"type\":\"stream_resolution\"")) {
            if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: " + (t.length() > 120 ? t.substring(0, 120) : t));
        }
    }

    @Override
    public void onBinary(byte[] d, int len) {
        if (len < 1) return;
        int type = d[0] & 0xFF;
        if (type == 0x04 && len > 12) {
            lastVideoId = ((d[2] & 0xFF) << 8) | (d[3] & 0xFF);
            lastVideoAt = System.nanoTime();
            video.onFrame(d, len);
        } else if (type == 0x01) {
            audio.offer(d, len);
        }
    }

    @Override
    public void onClosed(String why) {
        main.post(() -> {
            if (ending) return;
            pads.setDirect(null);
            newAudio();
            DebugLog.add(this, DebugLog.NETWORK, "Native stream: connection lost (" + why + ")");
            if (openedAt == 0 && triedDirect && reconnects == 0) { reconnects++; connect(); return; } // direct route refused: normal route
            if (reconnects < 3) {
                reconnects++;
                launch.setVisibility(View.VISIBLE);
                launch.step(2, "Connection lost, reconnecting…");
                main.removeCallbacks(connectTask);
                main.postDelayed(connectTask, 1000);
            } else if (playing) {
                // mid-game: RomM's web player would fight the same network, and switching to it drops the
                // game unsaved. Stay, and let the player decide.
                launch.setVisibility(View.VISIBLE);
                launch.showProblem("Connection lost", "The connection to your server keeps dropping. Check the TV's network, then reconnect. "
                                + "Save and quit stores your game if the server can still be reached.",
                        new String[]{"Reconnect", "Save and quit"}, new Runnable[]{this::reconnectNow, this::saveAndQuit});
            } else {
                giveUp("Connection lost", "The connection to your server kept dropping before the game showed. Check the TV's network and try again.");
            }
        });
    }

    /**
     * The stream server lists its settings on connect. When that list changes (a container update), say so
     * in the event log, so new server features get noticed (see design/stream-parity.md).
     */
    private void noteServerSettings(String json) {
        try {
            JSONObject s = new JSONObject(json).optJSONObject("settings");
            if (s == null) return;
            java.util.TreeSet<String> now = new java.util.TreeSet<>();
            java.util.Iterator<String> it = s.keys();
            while (it.hasNext()) now.add(it.next());
            String joined = android.text.TextUtils.join(",", now), before = store.streamServerSettings();
            if (joined.equals(before)) return;
            store.setStreamServerSettings(joined);
            if (before.isEmpty()) return; // first stream: just remember
            java.util.TreeSet<String> old = new java.util.TreeSet<>(java.util.Arrays.asList(before.split(",")));
            java.util.TreeSet<String> added = new java.util.TreeSet<>(now), gone = new java.util.TreeSet<>(old);
            added.removeAll(old);
            gone.removeAll(now);
            DebugLog.add(this, DebugLog.EVENT, "Stream server settings changed:"
                    + (added.isEmpty() ? "" : " new " + added) + (gone.isEmpty() ? "" : " gone " + gone));
        } catch (Exception ignored) { }
    }

    // ---- VideoPipe.Listener ---------------------------------------------------------------------

    @Override
    public void needKeyframe(String why) {
        long now = System.currentTimeMillis();
        String reason = why;
        synchronized (keyReasons) { Integer n = keyReasons.get(reason); keyReasons.put(reason, n == null ? 1 : n + 1); }
        if (now - lastKeyRequest < 500 || socket == null) return;
        lastKeyRequest = now;
        socket.sendText("REQUEST_KEYFRAME");
        if (store.debug() && playing) DebugLog.add(this, DebugLog.EVENT, "Native stream: asked for a keyframe (" + why + ")");
    }

    @Override
    public void lostFrame(int id) {
        if (socket != null && !joined) socket.sendText("LOST_FRAME " + id); // host-only, like frame acks
    }

    @Override
    public void onFirstFrame(int w, int h) {
        main.post(() -> {
            gotPicture = true;
            reconnects = 0;
            firstFrameAt = System.currentTimeMillis();
            DebugLog.add(this, DebugLog.EVENT, "Native stream: picture " + w + "x" + h + " after "
                    + (firstFrameAt - startedAt) / 1000 + " s · decoder " + video.decoderName() + " · sound " + audio.output);
            launch.step(3, "Usually a few seconds");
            main.post(waitForGame);
        });
    }

    /**
     * The first frames are the server's desktop while the emulator opens its window. The game is running
     * once it makes a sound (the desktop is silent); a game that stays quiet shows after 15 s anyway.
     */
    private long firstFrameAt, busyBytes, busyAt;
    private int busyWindows;
    private final Runnable waitForGame = new Runnable() {
        @Override public void run() {
            if (ending || launch.showingProblem()) return;
            // a silent start (many 8-bit title screens): the picture gives it away. The server's desktop with an
            // empty emulator window is a still image (a few hundred bytes a frame); a running game keeps sending.
            long now = System.currentTimeMillis(), bytes = video == null ? 0 : video.bytesIn;
            if (busyAt == 0) { busyAt = now; busyBytes = bytes; }
            else if (now - busyAt >= 500) {
                boolean busy = bytes - busyBytes >= 20_000; // about 320 kbit/s or more
                busyWindows = busy && now - firstFrameAt > 2000 ? busyWindows + 1 : 0;
                busyAt = now; busyBytes = bytes;
            }
            boolean moving = busyWindows >= 4; // two seconds of steady picture
            if (audio.packetsIn > 0 || moving || now - firstFrameAt > 15_000) {
                playing = true;
                party.startPhoneHub();
                gameRuns();
                launch.setVisibility(View.GONE);
                root.requestFocus();
                DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: game running after "
                        + (System.currentTimeMillis() - startedAt) / 1000 + " s" + (audio.packetsIn > 0 ? "" : moving ? " (picture moving, no sound yet)" : " (no sound yet)"));
                return;
            }
            main.postDelayed(this, 200);
        }
    };

    // ---- 3. ending -------------------------------------------------------------------------------

    /**
     * save = save-and-exit (autosave slot; RomM waits for the emulator to confirm), else release
     * without saving. The call finishes in the background, also after this screen is gone.
     */
    private void endSession(boolean save, String why) {
        if (ending) return;
        ending = true;
        logSummary(why + (save ? ", saved" : ", not saved"));
        teardown();
        final StreamSession s = session;
        if (s.claimedAt == null) return; // never claimed
        if (openToOthers && !joined && !inviteMode) { // the people who joined leave at once (else they retry a while)
            try { Hangout.send("game-over", new JSONObject().put("rom_id", romId), (java.util.List<String>) null); } catch (Exception ignored) { }
        }
        new Thread(() -> {
            RommApi.Reply r = save ? s.saveAndExit(true) : s.release();
            if (save && r.code == 0) {
                // no answer (slow save, Wi-Fi blink): the server may still be saving. Ask once more; never
                // follow an unanswered save with a release, which would throw the save away.
                try { Thread.sleep(3000); } catch (InterruptedException ignored) { }
                r = s.saveAndExit(true);
            }
            if (save && r.code >= 400) s.release(); // RomM refused the save: at least free the console
            if (save && r.ok() && !r.json().optBoolean("saved", true)) {
                main.post(() -> android.widget.Toast.makeText(getApplicationContext(),
                        "The emulator didn't confirm the save. Your latest progress may not be stored.", android.widget.Toast.LENGTH_LONG).show());
                DebugLog.add(this, DebugLog.ERROR, "Native stream: the emulator didn't confirm the save on quit");
            }
            if (!r.ok()) DebugLog.add(this, DebugLog.ERROR, "Native stream: " + (save ? "save and quit" : "release")
                    + " failed (" + r.code + " " + shortBody(r.body) + ")");
        }, "arcade-stream-end").start();
    }

    private void saveAndQuit() {
        closeMenu();
        endSession(true, "Save and quit");
        Overlays.notice(this, root, "Saving and quitting…");
        finish();
    }

    private void quitWithoutSaving() {
        closeMenu();
        endSession(false, "Quit without saving");
        finish();
    }

    /** A problem on the launch screen (also mid-game: the stream stops and the screen comes back). */
    private void fail(String heading, String message, boolean offerWeb) {
        if (isFinishing()) return;
        DebugLog.add(this, DebugLog.ERROR, "Native stream: " + heading + ": " + message);
        if (playing) { endSession(false, "Error: " + message); playing = false; }
        if (picker != null) { root.removeView(picker); picker = null; }
        closeMenu();
        launch.showProblem(heading, message, new String[]{"Try again", "Back"}, new Runnable[]{this::retry, this::leave});
    }

    /** The stream can't be shown: free the console (nothing is saved: no game was running) and say so. */
    private void giveUp(String heading, String message) {
        if (isFinishing()) return;
        endSession(false, heading);
        fail(heading, message, false);
    }

    // ---- menu -------------------------------------------------------------------------------------

    /**
     * The in-game menu (board "Stream · In-game menu"). It only offers what this game's emulator supports
     * (RomM's stream config and the stream server's session context). The game keeps running: RomM has no pause.
     */
    void openMenu() {
        if (panel != null) { closeMenu(); return; }
        StreamInput held = input;
        if (held != null) held.releaseRemote(); // the menu takes the remote's key-ups from here
        StreamScreens.GameMenu m = new StreamScreens.GameMenu(this, gameName.isEmpty() ? "Game menu" : gameName,
                "Game menu · the game keeps running", "B or Back resumes");
        m.tile("Resume", "Back to the game", Icons.PLAY, this::closeMenu);
        if (playing && session.liveStates && !joined) {
            m.tile("Save state", "Quick save, like RomM's own", "M5 3h11l3 3v13a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM8 3v5h7V3M7 14h10v7H7z",
                    () -> stateAction(true));
            m.tile("Load state", "Back to your quick save", "M3 12a9 9 0 1 0 3-6.7M3 4v5h5M12 8v4l3 2", () -> stateAction(false));
        }
        org.json.JSONArray discs = discFiles();
        if (session.discSwap && discs.length() > 1) {
            m.tile("Swap disc", discs.length() + " discs", "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4z", () -> showDiscs(discs));
        } else if (session.manualDiscSwap && discs.length() > 1) {
            m.tile("Swap disc", "From the emulator's menu", "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4z",
                    () -> Overlays.notice(this, root, "This emulator changes discs from its own menu"));
        }
        boolean retroarch = "retroarch".equalsIgnoreCase(session.emulator);
        if (retroarch && roomUserToken != null && !inviteMode && !joined) { // the host's emulator: not a guest's to open
            m.tile(emuMenuOpen ? "Close emulator menu" : "Emulator menu", emuMenuOpen ? "Back to the game" : "RetroArch's own settings",
                    "M4 6h16M4 12h16M4 18h16", this::emulatorMenu);
        }
        if (!asking.isEmpty() && !joined && !inviteMode) {
            final String who = asking.get(0);
            m.pill("Let " + who + " in" + (asking.size() > 1 ? " (+" + (asking.size() - 1) + ")" : ""), () -> letIn(who));
            m.pill("Not now", () -> { asking.remove(who); answer(who, false, "can't let you in right now"); closeMenu(); });
        }
        if (lastFrom != null) {
            final String who = lastFrom;
            m.pill("Reply to " + who, () -> { closeMenu(); Messages.reply(this, apiOrigin, who); });
        }
        if (Party.in()) m.pill("Party · " + Party.members.size(), this::showParty);
        if (Messages.canWrite(apiOrigin)) m.pill("Send a message", () -> { closeMenu(); Messages.compose(this, apiOrigin, null); });
        m.pill("Players & invites", party::showInvites);
        final TextView vol = m.pill(volumeLabel(), () -> { });
        vol.setOnClickListener(v -> {
            int now = audio.volume();
            volumePct = now >= 88 ? 75 : now >= 63 ? 50 : now >= 38 ? 25 : now > 0 ? 0 : 100;
            audio.setVolume(volumePct);
            vol.setText(volumeLabel());
        });
        final TextView pic = m.pill("Picture: " + (store.smoothPacing() ? "Smooth" : "Lowest delay"), () -> { });
        pic.setOnClickListener(v -> {
            store.setSmoothPacing(!store.smoothPacing());
            pic.setText("Picture: " + (store.smoothPacing() ? "Smooth" : "Lowest delay") + " (next game)");
        });
        final String[] levels = { "Off", "Simple", "Detailed" };
        final TextView st = m.pill("Stream stats: " + levels[store.statsLevel()], () -> { });
        st.setOnClickListener(v -> {
            int l = (store.statsLevel() + 1) % 3;
            store.setStatsLevel(l);
            statsView.setLevel(l);
            st.setText("Stream stats: " + levels[l]);
            main.removeCallbacks(statsTick);
            main.post(statsTick);
        });
        final TextView fr = m.pill("Frame rate: " + (store.frameRateAuto() ? "Auto" : "60"), () -> { });
        fr.setOnClickListener(v -> {
            boolean auto = !store.frameRateAuto();
            store.setFrameRateAuto(auto);
            video.autoRate = auto;
            fr.setText("Frame rate: " + (auto ? "Auto" : "60"));
        });
        final String[] friends = { "Off", "Voices", "Cameras", "Voices + cameras" };
        final TextView fm = m.pill("Friends on the TV: " + friends[store.roomMedia()], () -> { });
        fm.setOnClickListener(v -> {
            int now = store.roomMedia(), next = now == 3 ? 1 : now == 1 ? 2 : now == 2 ? 0 : 3;
            store.setRoomMedia(next);
            if (party.roomMedia != null) party.roomMedia.setMode(next);
            fm.setText("Friends on the TV: " + friends[next]);
        });
        // this device's own microphone / camera (phones with Arcade TV; a TV with a USB mic or webcam)
        if (LocalMedia.hasMic(this)) {
            final TextView mic = m.pill(mineLabel(false), () -> { });
            mic.setOnClickListener(v -> toggleMine(false, mic));
        }
        if (LocalMedia.hasCamera(this)) {
            final TextView cam = m.pill(mineLabel(true), () -> { });
            cam.setOnClickListener(v -> toggleMine(true, cam));
        }
        final boolean canInvite = Messages.canWrite(apiOrigin);
        if (!inviteMode && !joined && openToOthers && canInvite) {
            // to their Arcade TV (the hangout), or a RomM notification: a card with Join on their TV
            m.pill("Invite people", () -> {
                Messages.Invite v = new Messages.Invite();
                v.romId = romId;
                v.game = gameName == null || gameName.isEmpty() ? "a game" : gameName;
                v.platform = session.platform;
                v.container = session.container;
                closeMenu();
                Messages.compose(this, apiOrigin, v);
            });
        }
        if (!inviteMode && !joined) {
            // (with Invite people in the row there's no room for this one too: the status line says it)
            if (openToOthers && !canInvite) m.pill("Open to others: On", () -> Overlays.notice(this, root, "People on your server can join from their Arcade TV"));
            else if (!openToOthers && session.liveStates) m.pill("Open to others · restarts the game", this::reopenForOthers);
        }
        // (no Reconnect here: a dropped connection reconnects by itself, then offers Reconnect / Save and quit)
        String p1 = pads.present(0) ? pads.name(0) : party.guestHeld.contains(1) ? "a guest" : input != null && input.isExternal(0) ? "a phone" : "TV remote";
        m.status((session.label == null || session.label.isEmpty() ? "" : session.label + " · ") + "Player 1: " + p1
                + (openToOthers && !joined ? " · open to others" : ""));
        if (joined) m.leaveButton(() -> { closeMenu(); endSession(false, "Left the session"); finish(); });
        else m.quitButtons(this::quitWithoutSaving, this::saveAndQuit);
        m.onClose = () -> { panel = null; pads.setSuspended(false); root.requestFocus(); };
        pads.setSuspended(true);
        panel = m;
        root.addView(m, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        m.focusFirst();
    }

    private String mineLabel(boolean cam) {
        LocalMedia mine = party.mine;
        boolean on = mine != null && (cam ? mine.camOn() : mine.micOn());
        return (cam ? "Your camera: " : "Your mic: ") + (on ? "On" : "Off");
    }

    private TextView askingFor; // the pill waiting for Android's "allow the microphone / camera?"

    private void toggleMine(boolean cam, TextView pill) {
        LocalMedia mine = party.mine;
        if (mine == null) { Overlays.notice(this, root, "Your " + (cam ? "camera" : "mic") + " can go on once the game's room is connected"); return; }
        boolean on = !(cam ? mine.camOn() : mine.micOn());
        String perm = cam ? android.Manifest.permission.CAMERA : android.Manifest.permission.RECORD_AUDIO;
        if (on && !LocalMedia.allowed(this, perm)) {
            askingFor = pill;
            requestPermissions(new String[]{perm}, cam ? 42 : 41);
            return;
        }
        setMine(cam, on, pill);
    }

    private void setMine(boolean cam, boolean on, TextView pill) {
        LocalMedia mine = party.mine;
        if (mine == null) return;
        boolean ok = cam ? mine.setCam(on) : mine.setMic(on);
        if (cam) store.setSendCam(on && ok); else store.setSendMic(on && ok);
        if (on && !ok) Overlays.notice(this, root, mine.problem);
        else if (on) Overlays.notice(this, root, cam ? "Your camera is on: the others see you" : "Your mic is on: the others hear you");
        if (pill != null) pill.setText(mineLabel(cam));
        DebugLog.add(this, DebugLog.EVENT, (cam ? "Your camera " : "Your mic ") + (on && ok ? "on" : "off"));
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != 41 && code != 42) return;
        boolean granted = results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        TextView pill = askingFor;
        askingFor = null;
        if (granted) setMine(code == 42, true, pill);
        else Overlays.notice(this, root, "Without that, the others can't " + (code == 42 ? "see" : "hear") + " you");
    }

    private String volumeLabel() {
        int v = audio.volume();
        return "Volume: " + (v == 0 ? "Muted" : v + "%");
    }

    /**
     * Save / load state. RomM's own page uses the container's autosave slot (the "quick save", kept in your
     * library); the emulator also has numbered slots (capabilities.max_slots), offered after it.
     */
    private void stateAction(boolean save) {
        if (panel != null && session.maxSlots > 0) {
            int n = session.maxSlots;
            String[] labels = new String[n + 1];
            Runnable[] actions = new Runnable[n + 1];
            labels[0] = "Quick save (the one RomM keeps in your library)";
            actions[0] = () -> stateSlot(save, session.autosaveSlot);
            for (int i = 1; i <= n; i++) {
                final int slot = i;
                labels[i] = "Slot " + i;
                actions[i] = () -> stateSlot(save, slot);
            }
            panel.showSub(save ? "Save state · pick a slot" : "Load state · pick a slot", panel.choiceRow(labels, actions));
            return;
        }
        stateSlot(save, session.autosaveSlot);
    }

    private void stateSlot(boolean save, int slot) {
        closeMenu();
        Overlays.notice(this, root, save ? "Saving state…" : "Loading state…");
        work.post(() -> {
            RommApi.Reply r = save ? session.saveState(slot) : session.loadState(slot);
            DebugLog.add(this, DebugLog.EVENT, "Native stream: " + (save ? "save" : "load") + " state slot " + slot + " -> " + r.code);
            main.post(() -> Overlays.notice(this, root, r.ok() ? (save ? "State saved" : "State loaded")
                    : (save ? "The state couldn't be saved" : "The state couldn't be loaded") + " (" + r.code + ")"));
        });
    }

    /** The game's disc files (multi-disc games), from RomM's game details. */
    private org.json.JSONArray discFiles() {
        org.json.JSONArray out = new org.json.JSONArray();
        org.json.JSONArray files = romJson == null ? null : romJson.optJSONArray("files");
        if (files == null) return out;
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.optJSONObject(i);
            if (f == null) continue;
            String n = str(f, "file_name").toLowerCase(java.util.Locale.ROOT);
            if (n.endsWith(".m3u") || n.endsWith(".txt") || n.endsWith(".nfo")) continue;
            out.put(f);
        }
        return out;
    }

    private void showDiscs(org.json.JSONArray discs) {
        if (panel == null) return;
        String[] labels = new String[discs.length()];
        Runnable[] actions = new Runnable[discs.length()];
        for (int i = 0; i < discs.length(); i++) {
            final JSONObject f = discs.optJSONObject(i);
            labels[i] = str(f, "file_name");
            actions[i] = () -> {
                closeMenu();
                Overlays.notice(this, root, "Swapping disc…");
                work.post(() -> {
                    RommApi.Reply r = session.swapDisc(f.optInt("id"));
                    main.post(() -> Overlays.notice(this, root, r.ok() ? "Disc swapped"
                            : "The disc swap failed: the console may still be mid-swap, try again"));
                });
            };
        }
        panel.showSub("Swap disc · the game keeps running, save in-game first", panel.choiceRow(labels, actions));
    }

    // ---- phones, the stream room, invites: StreamParty ---------------------------------------------

    final StreamParty party = new StreamParty(this);

    /** RetroArch's own menu, opened (or closed) by the stream server. */
    private void emulatorMenu() {
        closeMenu();
        final boolean opening = !emuMenuOpen;
        work.post(() -> {
            String r = party.roomCall("POST", station + "/api/session/menu", null);
            DebugLog.add(this, DebugLog.EVENT, "Native stream: emulator menu " + (opening ? "open" : "close")
                    + (r == null ? " refused" : " ok " + shortBody(r)));
            main.post(() -> {
                if (r == null) Overlays.notice(this, root, opening ? "The emulator's menu didn't open" : "The emulator's menu didn't close");
                else {
                    emuMenuOpen = opening;
                    if (opening) Overlays.notice(this, root, "Back closes the emulator's menu");
                }
            });
        });
    }

    private void reconnectNow() {
        if (socket == null || ending) return;
        DebugLog.add(this, DebugLog.EVENT, "Native stream: reconnect picked in the menu");
        pads.setDirect(null);
        socket.close();
        newAudio();
        reconnects = 0;
        launch.setVisibility(View.VISIBLE);
        launch.step(2, "Reconnecting…");
        main.removeCallbacks(connectTask);
        main.postDelayed(connectTask, 300);
    }

    /** Back in the menu: leave a sub-view, else close it. */
    void closePanel() {
        if (panel != null && !panel.back()) panel.close();
    }

    void closeMenu() {
        if (panel != null) panel.close();
    }

    // ---- input ------------------------------------------------------------------------------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        boolean fromPad = PadBridge.isFromController(e.getDevice(), e.getSource());
        if (!playing && panel == null) { // picker, loading steps or a problem: A presses, B / Back goes back
            int k = e.getKeyCode();
            boolean up = e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled();
            if (fromPad && (k == KeyEvent.KEYCODE_BUTTON_A || k == KeyEvent.KEYCODE_BUTTON_B)) {
                if (up) { if (k == KeyEvent.KEYCODE_BUTTON_A) Ui.press(getCurrentFocus()); else leave(); }
                return true;
            }
            if (k == KeyEvent.KEYCODE_BACK) { if (up) leave(); return true; }
            return super.dispatchKeyEvent(e);
        }
        if (panel != null) {
            if (fromPad) { // A presses, B closes; D-pad and sticks move focus natively
                int k = e.getKeyCode();
                if (k == KeyEvent.KEYCODE_BUTTON_A || k == KeyEvent.KEYCODE_BUTTON_B) {
                    if (e.getAction() == KeyEvent.ACTION_UP) {
                        if (k == KeyEvent.KEYCODE_BUTTON_A) Ui.press(getCurrentFocus()); else closePanel();
                    }
                    return true;
                }
                if (pads.onKey(e)) return true; // chords (hold Select) still close the menu
            }
            if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) closePanel();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        if (fromPad) { pads.setSuspended(false); if (pads.onKey(e)) return true; }
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK || e.getKeyCode() == KeyEvent.KEYCODE_MENU) {
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) {
                if (emuMenuOpen && e.getKeyCode() == KeyEvent.KEYCODE_BACK) emulatorMenu(); // close RetroArch's menu first
                else openMenu();
            }
            return true;
        }
        if (!fromPad && input != null && playing && input.onRemoteKey(e, pads)) return true;
        return super.dispatchKeyEvent(e);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (playing && panel == null && PadBridge.isFromController(e.getDevice(), e.getSource()) && pads.onMotion(e)) return true;
        return super.dispatchGenericMotionEvent(e);
    }

    @Override public void onPadState(String json) { } // not used: StreamInput gets the changes directly

    @Override
    public void onChord(PadBridge.Chord chord) {
        if (chord == PadBridge.Chord.SELECT_HOLD || chord == PadBridge.Chord.BOTH_STICKS || chord == PadBridge.Chord.SETTINGS) {
            main.post(this::openMenu);
        }
    }

    @Override
    public void onPlayerJoined(int slot, String name, boolean rejoined) {
        main.post(() -> Overlays.notice(this, root, "Player " + (slot + 1) + (rejoined ? " is back" : " joined") + "  ·  " + name));
    }

    @Override
    public void onPlayerLeft(int slot, String name) {
        main.post(() -> Overlays.notice(this, root, "Player " + (slot + 1) + " disconnected  ·  their spot is kept"));
    }

    // ---- stats ------------------------------------------------------------------------------------

    private final Runnable statsTick = new Runnable() {
        @Override public void run() {
            if (ending) return;
            long now = System.currentTimeMillis();
            long in = video.framesIn, shown = video.framesShown, released = video.framesReleased, bytes = video.bytesIn;
            long dSum = video.decodeUsSum, dCount = video.decodeCount;
            double secs = sAt == 0 ? 1 : (now - sAt) / 1000.0;
            int fpsIn = (int) Math.round((in - sFramesIn) / secs), fpsShown = (int) Math.round((shown - sFramesShown) / secs);
            // Android's "rendered" reports can stop coming on some TVs while the picture plays fine:
            // then count the frames handed to the screen instead
            int fpsReleased = (int) Math.round((released - sFramesReleased) / secs);
            if (fpsShown == 0 && fpsReleased > 0) fpsShown = fpsReleased;
            sFramesReleased = released;
            double mbps = (bytes - sBytes) * 8 / secs / 1e6;
            double dec = dCount > sDecodeCount ? (dSum - sDecodeSum) / 1000.0 / (dCount - sDecodeCount) : 0;
            sFramesIn = in; sFramesShown = shown; sBytes = bytes; sDecodeSum = dSum; sDecodeCount = dCount; sAt = now;
            int sound = audio.tick();
            // back after a reconnect: frames flow again, so the loading screen goes
            if (playing && launch.getVisibility() == View.VISIBLE && !launch.showingProblem() && fpsShown > 0) {
                launch.setVisibility(View.GONE);
            }
            // a connection that plays again is a good one: only drops in a row count toward giving up
            if (playing && fpsShown > 0) reconnects = 0;
            if (sound >= 0 && playing) { soundSum += sound; soundCount++; worstSoundMs = Math.max(worstSoundMs, sound); }
            long fresh = video.framesNew;
            int gameFps = (int) Math.round((fresh - sFramesNew) / secs);
            sFramesNew = fresh;
            if (statsView.level() > 0) showStats(fpsShown, fpsIn, gameFps, mbps, dec, sound);
            main.postDelayed(this, 1000);
        }
    };

    private long sFramesNew;
    private Boolean wired;

    /** The overlay's numbers in words (board "Stream · Stats overlay"). */
    private void showStats(int fpsShown, int fpsIn, int gameFps, double mbps, double dec, int sound) {
        boolean thirty = video.game30();
        boolean evenCadence = video.evenCadence();
        int expected = evenCadence ? 30 : 60;
        double ratio = fpsShown / (double) expected;
        long gaps = audio.lastGaps25;
        int q = ratio >= 0.92 && gaps == 0 && (sound < 0 || sound <= 100) ? 0
                : ratio < 0.75 || sound > 150 || gaps > 3 ? 2 : 1;
        String sd = sound < 0 ? "?" : sound + " ms";
        String shown = evenCadence ? fpsShown + " game frames/s, each shown twice" : fpsShown + " of " + Math.max(fpsIn, 60) + " fps on screen";
        if (wired == null) {
            try {
                android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
                wired = nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET);
            } catch (Exception e) {
                wired = false;
            }
        }
        String[][] rows = {
                { shown, String.format(java.util.Locale.ROOT, "Decode %.1f ms \u00b7 %s \u00b7 %d dropped \u00b7 %d keyframes",
                        dec, store.smoothPacing() ? "smooth pacing" : "lowest delay", video.framesDropped, video.keyframes) },
                { gameFps < 5 ? "Still picture (menu or pause)" : thirty ? "Game runs at 30 fps" : "Game runs at " + Math.min(gameFps, 60) + " fps",
                        "Frame rate " + (video.autoRate ? "Auto" : "60") + (evenCadence ? ": each frame shown twice, evenly"
                                : thirty ? ": stream at 60, each game frame sent twice" : ": stream at 60") },
                { sd + " behind the picture", audio.underruns() + " dropouts \u00b7 queue " + audio.queueMs() + " ms (target "
                        + audio.targetMs() + ") \u00b7 " + audio.output },
                { String.format(java.util.Locale.ROOT, "%.1f Mbps \u00b7 %s", mbps, wired ? "Ethernet" : "Wi-Fi"),
                        (triedDirect ? "Straight to your server (home route)" : "Through your server's web address")
                                + (wired ? "" : " \u00b7 Ethernet is steadier") },
        };
        String simple = (evenCadence ? "30 fps" : fpsShown + " fps") + "  \u00b7  sound " + sd
                + String.format(java.util.Locale.ROOT, "  \u00b7  %.1f Mbps", mbps);
        statsView.show(q, simple, rows);
    }

    /** One line in the app's event log per session: how it went (for checking stability from logs). */
    private void logSummary(String how) {
        if (startedAt == 0 || summary.length() > 0) return;
        long secs = (System.currentTimeMillis() - startedAt) / 1000;
        summary.append("Native stream ended (").append(how).append(") after ").append(secs).append(" s: ")
                .append(video.framesReleased).append("/").append(video.framesIn).append(" frames to the screen (")
                .append(video.framesShown).append(" reported shown), ")
                .append(video.framesDropped).append(" dropped, ")
                .append(video.game30() ? "game 30 fps (" + video.repeatsSkipped + " copies left out), " : "").append(video.framesLost).append(" lost, ").append(video.olderRefs).append(" on older frames, ").append(video.keyframes).append(" keyframes, decode avg ")
                .append(video.decodeCount == 0 ? 0 : video.decodeUsSum / video.decodeCount / 1000).append(" ms; sound ")
                .append(soundCount == 0 ? "?" : (soundSum / soundCount) + " ms avg, " + worstSoundMs + " ms worst")
                .append(", ").append(audio.underruns()).append(" underruns, ").append(audio.gaps25Total)
                .append(" sound gaps >25 ms (max ").append(audio.gapMaxTotal).append(" ms), ").append(audio.quietGates)
                .append(" quiet gates; keyframe reasons ")
                .append(keyReasons).append("; ").append(audio.output)
                .append("; decoder ").append(video.decoderName());
        DebugLog.add(this, DebugLog.EVENT, summary.toString());
    }

    // ---- helpers ----------------------------------------------------------------------------------

    private void updateWifiLock(boolean want) { wifiLock = Ui.wifiLowLatency(this, wifiLock, want); }

    private void hideSystemUi() { Ui.immersive(this); }

    /** A JSON string, "" when missing or null (org.json turns null into "null"). */
    static String str(JSONObject o, String key) { return RommApi.str(o, key); }

    static String shortBody(String b) {
        if (b == null) return "";
        String s = b.replaceAll("\\s+", " ");
        return s.length() > 120 ? s.substring(0, 120) + "…" : s;
    }
}
