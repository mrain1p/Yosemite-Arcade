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
 * If the native player can't start, RomM's web player takes over (fallbackToWeb).
 */
public class StreamActivity extends Activity implements PadBridge.Listener, SelkiesSocket.Listener,
        VideoPipe.Listener {

    static final String EXTRA_ROM = "rom", EXTRA_API = "api", EXTRA_STREAM = "streamOrigin",
            EXTRA_DIRECT = "directHost", EXTRA_NAME = "name",
            EXTRA_STATE = "state", // a save state picked on the game page: start from it, no picker
            EXTRA_INVITE = "invite"; // a friend's player link (JoinActivity): join their game as a guest

    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread workThread;
    private Handler work;             // RomM API calls, heartbeats
    private Store store;
    private PadBridge pads;
    private StreamSession session;
    private SelkiesSocket socket;
    private VideoPipe video;
    private AudioEngine audio;
    private StreamInput input;

    private FrameLayout root;
    private SurfaceView surfaceView;
    private StreamScreens.Launch launch;
    private StreamScreens.ResumePicker picker;
    private StreamScreens.StatsOverlay statsView;
    private android.graphics.Bitmap coverArt;
    private String platformName = "", emulator = "";
    private StreamScreens.GameMenu panel;
    private JSONObject romJson;
    private String roomUserToken; // the stream server's token for us (session context), for invites and its menu
    private boolean emuMenuOpen;
    private boolean inviteMode;   // a friend's game from an invite link: no RomM at all
    private String inviteLink;
    private boolean joined;       // playing in someone else's session (RomM Join): no claim, no saving, Leave  // RetroArch's own menu is showing (we opened it): Back closes it

    private int romId;
    private String apiOrigin, streamOrigin, directHost, gameName = "";
    private volatile boolean playing, ending;
    private boolean triedDirect, gotPicture;
    private int reconnects;
    private long openedAt, startedAt;
    private volatile int lastVideoId = -1;
    private volatile long lastVideoAt;
    private long lastKeyRequest;
    private android.net.wifi.WifiManager.WifiLock wifiLock;
    private String token;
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
        pads.setTaken(slot -> { StreamInput in = input; return (in != null && in.isExternal(slot)) || guestHeld.contains(slot + 1); });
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
    }

    @Override
    protected void onPause() {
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
        ((InputManager) getSystemService(Context.INPUT_SERVICE)).unregisterInputDeviceListener(deviceListener);
        workThread.quitSafely();
        super.onDestroy();
    }

    private void teardown() {
        pads.setDirect(null);
        // runs twice (ending the session, then onDestroy): everything here must be safe to repeat
        if (socket != null) socket.close();
        if (room != null) room.stop();
        if (roomMedia != null) roomMedia.stop();
        if (hub != null) { hub.stop(); hub = null; }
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

    private void prepare() {
        JSONObject rom = session.rom();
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

        // where to start: save states RomM offers for streams, in-game saves when the system can boot from one
        java.util.Set<Integer> pickable = new java.util.HashSet<>();
        for (int id : session.resumableStates()) pickable.add(id);
        int forced = getIntent().getIntExtra(EXTRA_STATE, 0);
        if (forced > 0 && pickable.contains(forced)) { claim(forced, null, null); return; }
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
        main.post(() -> {
            if (isFinishing() || ending) return;
            picker = new StreamScreens.ResumePicker(this, gameName, coverArt, cont, inGame, fresh, others, total, warning,
                    joinChoice, store.playWithOthers(), c -> {
                store.setPlayWithOthers(picker.multiplayer);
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

    private void claim(final Integer stateId, final Integer saveId, String cardImport) {
        step(0, null);
        StreamSession.Reply r = session.claim(stateId, saveId, cardImport, store.playWithOthers());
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
            main.post(() -> fail("Signed out of RomM", "Sign in to RomM again (open RomM from the Arcade TV home screen), then try again.", false));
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
                if (t != null && "active".equals(str(s, "status"))) { token = t; break; }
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
        work.post(this::loadRoomContext);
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
        String inv = u.getQueryParameter("invite");
        step(0, null);
        java.net.HttpURLConnection c = null;
        int code = 0;
        String body = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(streamOrigin + "/streaming/api/session/context?invite="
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
        work.post(this::loadRoomContext);
        step(2, null);
        main.post(this::connect);
    }

    /** Someone else's game (RomM Join): RomM gives us the room; we connect as another player. */
    private void joinGame(StreamScreens.Choice c) {
        step(0, null);
        StreamSession.Reply r = session.join(c.joinPlatform, c.joinContainer);
        String host = r.ok() ? str(r.json(), "host") : "";
        String t = StreamSession.token(host);
        if (t == null) {
            main.post(() -> fail("Couldn't join", r.code == 0 ? "Arcade TV couldn't reach your server."
                    : "That game is no longer open to other players (" + r.code + ").", false));
            return;
        }
        joined = true;
        token = t;
        DebugLog.add(this, DebugLog.EVENT, "Native stream: joined " + c.title);
        step(2, null);
        main.post(this::connect);
    }

    /** AUTH_SUCCESS / ROLE_UPDATE {role, slot}: which gamepad slots this connection may drive. */
    private void seats(String json) {
        try {
            JSONObject o = new JSONObject(json);
            int[] allowed;
            if ("controller".equals(o.optString("role"))) allowed = null;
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
        input = new StreamInput(socket);
        input.setGuestP1(guestHeld.contains(1));
        if (hub != null) for (java.util.Map.Entry<Integer, String> e : hub.players().entrySet()) {
            input.externalConnect(e.getKey(), e.getValue()); // phone players keep their places after a reconnect
        }
        openedAt = 0;
        socket.connect(tcpHost, port, tls ? host : null, host + (u.getPort() > 0 ? ":" + u.getPort() : ""),
                "/streaming/stream/api/websockets", new String[]{"selkies", "selkies.token." + b64}, streamOrigin);
        if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: connecting via " + tcpHost);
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
            fallbackToWeb("No picture from the native player");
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
            if (hub != null) {
                String[] f = t.split(",");
                try { hub.rumble(Integer.parseInt(f[1].trim()), Math.round(Float.parseFloat(f[4]))); } catch (Exception ignored) { }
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
                fallbackToWeb("Connection kept dropping");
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
    private long firstFrameAt;
    private final Runnable waitForGame = new Runnable() {
        @Override public void run() {
            if (ending || launch.showingProblem()) return;
            if (audio.packetsIn > 0 || System.currentTimeMillis() - firstFrameAt > 15_000) {
                playing = true;
                startPhoneHub();
                launch.setVisibility(View.GONE);
                root.requestFocus();
                DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: game running after "
                        + (System.currentTimeMillis() - startedAt) / 1000 + " s" + (audio.packetsIn > 0 ? "" : " (no sound yet)"));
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
        new Thread(() -> {
            StreamSession.Reply r = save ? s.saveAndExit(true) : s.release();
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
        if (offerWeb) launch.showProblem(heading, message, new String[]{"Try again", "Use RomM's player", "Back"},
                new Runnable[]{this::retry, () -> fallbackToWeb(message), this::leave});
        else launch.showProblem(heading, message, new String[]{"Try again", "Back"}, new Runnable[]{this::retry, this::leave});
    }

    /** RomM's web player instead: free our claim so its page can claim the container. */
    private void fallbackToWeb(String why) {
        if (isFinishing()) return;
        if (inviteMode) { fail("No picture", "The picture from your friend's game didn't arrive.", false); return; }
        DebugLog.add(this, DebugLog.EVENT, "Native stream: using RomM's player (" + why + ")");
        endSession(false, "Fallback: " + why);
        startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_WEB_STREAM, romId)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    // ---- menu -------------------------------------------------------------------------------------

    /**
     * The in-game menu (board "Stream · In-game menu"). It only offers what this game's emulator supports
     * (RomM's stream config and the stream server's session context). The game keeps running: RomM has no pause.
     */
    private void openMenu() {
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
        if (retroarch && roomUserToken != null && !inviteMode) {
            m.tile(emuMenuOpen ? "Close emulator menu" : "Emulator menu", emuMenuOpen ? "Back to the game" : "RetroArch's own settings",
                    "M4 6h16M4 12h16M4 18h16", this::emulatorMenu);
        }
        m.pill("Players & invites", this::showInvites);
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
            if (roomMedia != null) roomMedia.setMode(next);
            fm.setText("Friends on the TV: " + friends[next]);
        });
        m.pill("Reconnect", () -> { closeMenu(); reconnectNow(); });
        if (!inviteMode) m.pill("Use RomM's player", () -> { closeMenu(); fallbackToWeb("Picked in the menu"); });
        String p1 = pads.present(0) ? pads.name(0) : "TV remote";
        m.status((session.label == null || session.label.isEmpty() ? "" : session.label + " · ") + "Player 1: " + p1);
        if (joined) m.leaveButton(() -> { closeMenu(); endSession(false, "Left the session"); finish(); });
        else m.quitButtons(this::quitWithoutSaving, this::saveAndQuit);
        m.onClose = () -> { panel = null; pads.setSuspended(false); root.requestFocus(); };
        pads.setSuspended(true);
        panel = m;
        root.addView(m, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        m.focusFirst();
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
            StreamSession.Reply r = save ? session.saveState(slot) : session.loadState(slot);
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
                    StreamSession.Reply r = session.swapDisc(f.optInt("id"));
                    main.post(() -> Overlays.notice(this, root, r.ok() ? "Disc swapped"
                            : "The disc swap failed: the console may still be mid-swap, try again"));
                });
            };
        }
        panel.showSub("Swap disc · the game keeps running, save in-game first", panel.choiceRow(labels, actions));
    }

    // ---- phones (PhoneHub) -------------------------------------------------------------------------

    private PhoneHub hub;
    private String hubUrl;
    /** Player slots (1-based) guests in the stream server's room hold now. */
    private volatile java.util.Set<Integer> guestHeld = new java.util.HashSet<>();
    /** Arcade TV's phone page on the stream server's https address (mic and camera work there), or null. */
    private volatile String phonePage;
    private static final String PHONE_PAGE_PATH = "/assets/romm/resources/arcade-tv/phone.html";
    private final java.util.LinkedList<String> chatLines = new java.util.LinkedList<>();

    private void rememberChat(String from, String text) {
        chatLines.addLast(from + ":  " + text);
        while (chatLines.size() > 4) chatLines.removeFirst();
    }

    /** Phones on the TV's Wi-Fi: controllers as players 2-4, chat; started once the game runs. */
    private void startPhoneHub() {
        if (hub != null || (joined && !inviteMode)) return; // phones play on a friend's game too, on our seats
        hub = new PhoneHub(this, new PhoneHub.Host() {
            @Override public String gameName() { return gameName; }
            @Override public String consoleSlug() { return romJson == null ? "" : romJson.optString("platform_slug"); }
            @Override public String consoleName() { return platformName; }
            @Override public String invite(String permission) { return inviteLink(permission); }
            @Override public int claimSlot(String name) {
                final int[] got = {-1};
                final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
                main.post(() -> {
                    // player 1 too when no controller holds it (the TV remote steps aside)
                    for (int s = 0; s < PadBridge.SLOTS && got[0] < 0; s++) {
                        if (!pads.present(s) && input != null && !input.isExternal(s) && !guestHeld.contains(s + 1)) got[0] = s;
                    }
                    if (got[0] >= 0) {
                        input.externalConnect(got[0], name);
                        Overlays.notice(StreamActivity.this, root, name + " joined with a phone as player " + (got[0] + 1));
                        DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Phone player " + (got[0] + 1) + ": " + name);
                    }
                    done.countDown();
                });
                try { done.await(2, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
                return got[0];
            }
            @Override public void releaseSlot(int slot, String name) {
                main.post(() -> {
                    if (input != null) input.externalGone(slot);
                    DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Phone player " + (slot + 1) + " left: " + name);
                    if (!ending) Overlays.notice(StreamActivity.this, root, name + " left (player " + (slot + 1) + ")");
                });
            }
            @Override public void input(int slot, boolean button, int index, float value) {
                StreamInput in = input;
                if (in != null) in.externalInput(slot, button, index, value);
            }
            @Override public void key(String name, boolean down) {
                StreamInput in = input;
                if (in != null) in.key(name, down);
            }
            @Override public void mouse(int dx, int dy) {
                StreamInput in = input;
                if (in != null) in.mouse(dx, dy);
            }
            @Override public void mouseButtons(int mask) {
                StreamInput in = input;
                if (in != null) in.mouseButtons(mask);
            }
            @Override public void chat(String from, String text) {
                main.post(() -> {
                    Overlays.notice(StreamActivity.this, root, from + ":  " + text);
                    rememberChat(from, text);
                    if (room != null) room.chat(from + ": " + text);
                });
            }
        });
        hubUrl = hub.start();
        if (hubUrl == null) hub = null;
        work.post(this::findPhonePage);
    }

    private volatile boolean phoneProbed;

    /**
     * Phones get Arcade TV's page from the stream server's own https address when the server has a copy
     * (RomM's resources folder: arcade-tv/phone.html): there the microphone and camera work, and the phone joins
     * the stream directly, at home or away. The link carries the invites after '#', so they never reach a log.
     */
    private void findPhonePage() {
        if (phoneProbed) return;
        phoneProbed = true;
        if (streamOrigin == null || !streamOrigin.startsWith("https://")) return;
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(streamOrigin + PHONE_PAGE_PATH).openConnection();
            c.setRequestMethod("HEAD");
            c.setConnectTimeout(5000);
            c.setReadTimeout(5000);
            if (c.getResponseCode() != 200) {
                DebugLog.add(this, DebugLog.EVENT, "Phone page: none on the stream server (" + c.getResponseCode() + "), phones use the TV's own page");
                return;
            }
        } catch (Exception e) {
            return;
        } finally {
            if (c != null) c.disconnect();
        }
        String play = inviteParam(inviteLink("participant")), watch = inviteParam(inviteLink("readonly"));
        if (play == null) return;
        String slug = romJson == null ? "" : romJson.optString("platform_slug");
        phonePage = streamOrigin + PHONE_PAGE_PATH + "?v=" + Uri.encode(BuildInfo.VERSION) + "#i=" + Uri.encode(play)
                + (watch != null ? "&w=" + Uri.encode(watch) : "") + "&g=" + Uri.encode(slug)
                + "&n=" + Uri.encode(gameName == null ? "" : gameName) + "&c=" + Uri.encode(platformName == null ? "" : platformName);
        DebugLog.add(this, DebugLog.EVENT, "Phone page: on the stream server (mic and camera work there)");
    }

    private static String inviteParam(String link) {
        if (link == null) return null;
        try { String v = Uri.parse(link).getQueryParameter("invite"); return v == null || v.isEmpty() ? null : v; } catch (Exception e) { return null; }
    }

    /**
     * Players & invites (board "TV · Players & invites"): one QR for phones here (the TV's own page: play as
     * a controller, watch & talk, share links), who's here, recent chat; links for friends elsewhere; remove a
     * phone player.
     */
    private void showInvites() {
        if (panel == null) return;
        if (!phoneProbed) { work.post(() -> { findPhonePage(); main.post(this::showInvites); }); return; }
        final String link = phonePage != null ? phonePage + "&tv=1" : hubUrl;
        if (link == null) { showInviteLinks(); return; }
        float k = StreamScreens.scale(this);
        LinearLayout row = new LinearLayout(this);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView qr = new ImageView(this);
        qr.setImageBitmap(Ui.qr(link, 600));
        qr.setBackgroundColor(Color.WHITE);
        int pad = Math.round(16 * k);
        qr.setPadding(pad, pad, pad, pad);
        left.addView(qr, new LinearLayout.LayoutParams(Math.round(340 * k), Math.round(340 * k)));
        TextView t1 = StreamScreens.text(this, k, "Scan to join on a phone", 26, StreamScreens.TEXT, true);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l1.topMargin = Math.round(18 * k);
        left.addView(t1, l1);
        TextView t2 = StreamScreens.text(this, k, "On this Wi-Fi: play as a controller,\nwatch & talk, or share a link", 18, StreamScreens.MUTED, false);
        t2.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l2.topMargin = Math.round(8 * k);
        left.addView(t2, l2);
        row.addView(left, new LinearLayout.LayoutParams(Math.round(440 * k), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        rl.leftMargin = Math.round(48 * k);
        row.addView(right, rl);
        right.addView(StreamScreens.text(this, k, "WHO'S HERE", 15, StreamScreens.DIM, true));
        java.util.List<String> who = new java.util.ArrayList<>();
        for (int s = 0; s < PadBridge.SLOTS; s++) if (pads.present(s)) who.add("P" + (s + 1) + "  " + pads.name(s) + " · this TV");
        if (!pads.present(0) && (input == null || !input.isExternal(0))) who.add(0, "P1  TV remote · this TV");
        java.util.Map<Integer, String> phones = hub == null ? new java.util.TreeMap<>() : hub.players();
        for (java.util.Map.Entry<Integer, String> e : phones.entrySet()) who.add("P" + (e.getKey() + 1) + "  " + e.getValue() + " · phone");
        if (room != null) for (String p : room.people()) who.add(p);
        for (String w : who) {
            TextView v = StreamScreens.text(this, k, w, 21, StreamScreens.TEXT, false);
            LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vl.topMargin = Math.round(10 * k);
            right.addView(v, vl);
        }
        if (!chatLines.isEmpty()) {
            TextView ch = StreamScreens.text(this, k, "CHAT", 15, StreamScreens.DIM, true);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.topMargin = Math.round(22 * k);
            right.addView(ch, cl);
            for (String c : chatLines) {
                TextView v = StreamScreens.text(this, k, c, 18, StreamScreens.SOFT, false);
                LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                vl.topMargin = Math.round(6 * k);
                right.addView(v, vl);
            }
        }
        LinearLayout buttons = new LinearLayout(this);
        TextView links = StreamScreens.pill(this, k, "Links for friends elsewhere", false, this::showInviteLinks);
        buttons.addView(links, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Math.round(64 * k)));
        if (!phones.isEmpty()) {
            TextView remove = StreamScreens.pill(this, k, "Remove a phone player", false, this::removePhonePlayer);
            LinearLayout.LayoutParams rml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Math.round(64 * k));
            rml.leftMargin = Math.round(14 * k);
            buttons.addView(remove, rml);
        }
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = Math.round(26 * k);
        right.addView(buttons, bl);
        panel.showSub("Players & invites", row);
        links.requestFocus();
    }

    /** Removes a phone player: their controller goes, and the phone page is closed (the QR changes too). */
    private void removePhonePlayer() {
        if (hub == null) return;
        java.util.Map<Integer, String> phones = hub.players();
        if (phones.isEmpty()) return;
        String[] labels = new String[phones.size()];
        Runnable[] actions = new Runnable[phones.size()];
        int i = 0;
        for (java.util.Map.Entry<Integer, String> e : phones.entrySet()) {
            final int slot = e.getKey();
            final String name = e.getValue();
            labels[i] = "Remove " + name + " (player " + (slot + 1) + ")";
            actions[i] = () -> {
                // a new hub with a new secret: the removed phone can't come back without seeing the new QR
                java.util.Map<Integer, String> keep = hub.players();
                hub.stop();
                for (Integer s : keep.keySet()) if (input != null) input.externalGone(s);
                hub = null;
                hubUrl = null;
                startPhoneHub();
                Overlays.notice(this, root, name + " was removed · other phones scan the new code to come back");
                DebugLog.add(this, DebugLog.EVENT, "Phone player removed: " + name);
                if (panel != null) { panel.back(); showInvites(); }
            };
            i++;
        }
        panel.showSub("Remove a phone player", panel.choiceRow(labels, actions));
    }

    /** Invite QR codes from the stream server: a player (takes a free controller slot) and a viewer. */
    private void showInviteLinks() {
        if (panel == null) return;
        Overlays.notice(this, root, "Making invite links…");
        work.post(() -> {
            String player = phonePage != null ? phonePage : inviteLink("participant"), viewer = inviteLink("readonly");
            main.post(() -> {
                if (panel == null) return;
                if (player == null && viewer == null) {
                    Overlays.notice(this, root, "The stream server didn't make an invite link");
                    return;
                }
                java.util.List<android.graphics.Bitmap> codes = new java.util.ArrayList<>();
                java.util.List<String> titles = new java.util.ArrayList<>(), lines = new java.util.ArrayList<>();
                if (player != null) { codes.add(Ui.qr(player, 600)); titles.add("Join as a player"); lines.add("Scan with a phone: it gets a controller on screen, or uses its own"); }
                if (viewer != null) { codes.add(Ui.qr(viewer, 600)); titles.add("Watch"); lines.add("Scan to watch along, without controls"); }
                panel.showSub("Players & invites", panel.qrRow(codes.toArray(new android.graphics.Bitmap[0]),
                        titles.toArray(new String[0]), lines.toArray(new String[0])));
            });
        });
    }

    /** RetroArch's own menu, opened (or closed) by the stream server. */
    private void emulatorMenu() {
        closeMenu();
        final boolean opening = !emuMenuOpen;
        work.post(() -> {
            String r = roomCall("POST", "/streaming/api/session/menu", null);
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

    /** The stream server's session context: our token for its own calls (invites, menu), our role, the emulator. */
    private RoomLink room;
    private RoomMedia roomMedia; // friends' voices + cameras on the TV

    private void loadRoomContext() {
        String r = roomCall("GET", "/streaming/api/session/context", null);
        if (r == null) return;
        try {
            JSONObject o = new JSONObject(r);
            String t = str(o, "userToken");
            roomUserToken = t.isEmpty() ? token : t;
            // join the stream server's room: invited phones only get the picture while the controller is in it
            final String rt = roomUserToken;
            main.post(() -> {
                if (ending || room != null) return;
                roomMedia = new RoomMedia(StreamActivity.this, root, StreamScreens.scale(StreamActivity.this), store.roomMedia());
                final RoomMedia rm = roomMedia;
                room = new RoomLink(streamOrigin, directHost, rt, new RoomLink.Events() {
                    @Override public void onPeople(String text) {
                        Overlays.notice(StreamActivity.this, root, text);
                        DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Stream room: " + text);
                    }
                    @Override public void onChat(String from, String text) {
                        Overlays.notice(StreamActivity.this, root, from + ":  " + text);
                        rememberChat(from, text);
                        if (hub != null) hub.broadcastChat(from, text);
                    }
                    @Override public boolean isHost() { return !joined; }
                    @Override public java.util.Set<Integer> localSlots() {
                        java.util.Set<Integer> out = new java.util.HashSet<>();
                        for (int s = 0; s < PadBridge.SLOTS; s++) {
                            StreamInput in = input;
                            if (pads.present(s) || (in != null && in.isExternal(s))) out.add(s + 1);
                        }
                        // player 1 stays the host's while a controller is there; otherwise a phone may take it
                        // (the TV remote steps aside, as it does for a phone on the TV's own page)
                        return out;
                    }
                    @Override public void mediaPeople(java.util.Map<String, RoomMedia.Person> people) { rm.setPeople(people); }
                    @Override public void mediaFrame(byte[] data, int len) { rm.onFrame(data, len); }
                    @Override public void guestSlots(java.util.Set<Integer> slots) {
                        guestHeld = slots;
                        StreamInput in = input;
                        if (in != null) in.setGuestP1(slots.contains(1));
                    }
                });
                room.start();
            });
            if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: room context role " + str(o, "userRole")
                    + ", emulator " + str(o, "emulator"));
        } catch (Exception ignored) { }
    }

    private String inviteLink(String permission) {
        String r = roomCall("POST", "/streaming/api/session/invite", "{\"permission\":\"" + permission + "\"}");
        if (r == null) return null;
        try {
            String u = str(new JSONObject(r), "url");
            if (u.isEmpty()) return null;
            if (u.startsWith("http")) return u;
            return streamOrigin + (u.startsWith("/") ? u : "/streaming/" + u);
        } catch (Exception e) {
            return null;
        }
    }

    /** A call to the stream server's own session API (on the stream address; our token as auth). Body text or null. */
    private String roomCall(String method, String path, String json) {
        java.net.HttpURLConnection c = null;
        try {
            String t = roomUserToken != null ? roomUserToken : token;
            c = (java.net.HttpURLConnection) new java.net.URL(streamOrigin + path + "?token="
                    + java.net.URLEncoder.encode(t, "UTF-8")).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(8000);
            c.setRequestMethod(method);
            if (json != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (java.io.OutputStream o = c.getOutputStream()) { o.write(json.getBytes(StandardCharsets.UTF_8)); }
            }
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) return null;
            return Romm.read(c.getInputStream());
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Back in the menu: leave a sub-view, else close it. */
    private void closePanel() {
        if (panel != null && !panel.back()) panel.close();
    }

    private void closeMenu() {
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

    @SuppressWarnings("deprecation")
    private void updateWifiLock(boolean want) {
        try {
            if (want && wifiLock == null) {
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm == null) return;
                int mode = Build.VERSION.SDK_INT >= 29 ? android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                        : android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF;
                wifiLock = wm.createWifiLock(mode, "arcade-tv-native-stream");
                wifiLock.setReferenceCounted(false);
                wifiLock.acquire();
            } else if (!want && wifiLock != null) {
                wifiLock.release();
                wifiLock = null;
            }
        } catch (Exception ignored) { }
    }

    @SuppressWarnings("deprecation")
    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    /** A JSON string, "" when missing or null (org.json turns null into "null"). */
    private static String str(JSONObject o, String key) {
        return o == null || o.isNull(key) ? "" : o.optString(key, "");
    }

    private static String shortBody(String b) {
        if (b == null) return "";
        String s = b.replaceAll("\\s+", " ");
        return s.length() > 120 ? s.substring(0, 120) + "…" : s;
    }

    /** "3 hours ago" from an ISO time. */
    private static String ago(String iso) {
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            long t = f.parse(iso.substring(0, 19)).getTime();
            return android.text.format.DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(),
                    android.text.format.DateUtils.MINUTE_IN_MILLIS).toString().toLowerCase(java.util.Locale.ROOT);
        } catch (Exception e) {
            return "";
        }
    }
}
