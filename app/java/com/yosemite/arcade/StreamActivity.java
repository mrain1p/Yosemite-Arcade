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
 * Yosemite Arcade's own stream player. RomM still runs the session (claim, heartbeat, save-and-exit) and
 * the server streams with Selkies; everything on the TV is native:
 *   SelkiesSocket (websocket) → VideoPipe (hardware low-latency decoder → SurfaceView)
 *                             → AudioEngine (Opus → AAudio low-latency output)
 *   PadBridge → StreamInput (controller messages sent the moment they change)
 * If the native player can't start, it says why (Try again / Back); RomM's web player is only used when the setting is off.
 */
public class StreamActivity extends Activity implements PadBridge.Listener, SelkiesSocket.Listener,
        VideoPipe.Listener, Device.LongSide, Device.Turning, PhoneNotes.Owner, PlayingWatch.Corner {

    static final String EXTRA_ROM = "rom", EXTRA_API = "api", EXTRA_STREAM = "streamOrigin",
            EXTRA_DIRECT = "directHost",
            EXTRA_STATE = "state", // a save state picked on the game page: start from it, no picker
            EXTRA_SAVE = "save",   // an in-game save picked on the game page: start with it, no picker
            EXTRA_DISC = "disc",   // a disc picked on the game page (RomM file id): start on it, no save state
            EXTRA_INVITE = "invite", // a friend's player link (JoinActivity): join their game as a guest
            // a game someone on this server opened to others (the library's "Playing now" row): join it, no picker
            EXTRA_OPEN = "openToOthers", // this launch can be joined, whatever the setting says
            EXTRA_NEWEST = "newest", // continue from the newest save state without asking (after "Open to others")
            EXTRA_PICK = "pick",   // the game page's "Pick a save to start from": always show the start screen
            EXTRA_FRESH = "fresh", // the game page's "Start fresh": no save state, no in-game save picked
            EXTRA_CLOSED = "closedToOthers", // this launch can't be joined, whatever the setting says ("Others can join: Closed")
            EXTRA_JOIN_PLATFORM = "joinPlatform", EXTRA_JOIN_CONTAINER = "joinContainer", EXTRA_JOIN_HOST = "joinHost",
            EXTRA_PARTY = "party", // the party's game (Party): the others follow the host in and out
            EXTRA_LET_IN = "letIn", // names who asked to join: invited (and let in) once the reopened game runs
            EXTRA_RESEAT = "reseat", // the reopened game dropped people seated through its room: its new code goes on screen
            EXTRA_REATTACH = "reattach", // claimed_at of your own game still running on this console: go back into it
            EXTRA_KEEPER = "keeper"; // the game keeper's notification (PartyService): back to the running game, never a new one

    final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread workThread;
    Handler work;             // RomM API calls, heartbeats
    Store store;
    PadBridge pads;
    StreamSession session;
    volatile SelkiesSocket socket; // (read by the ack thread too)
    VideoPipe video;
    volatile AudioEngine audio; // (the network thread feeds it; a new one per connection, or after it died)
    StreamInput input;

    FrameLayout root;
    private SurfaceView surfaceView;
    /** Phone or tablet: the controller on the screen, once the game runs (null on a TV, and before). */
    StreamTouchPad touchPad;
    private int videoW = 16, videoH = 9; // the stream's picture size (its shape is what counts)
    private int fixedW, fixedH;          // the picture buffer's size, once set (phone or tablet)
    StreamScreens.Launch launch;
    private StreamScreens.ResumePicker picker;
    StreamScreens.StatsOverlay statsView;
    private android.graphics.Bitmap coverArt;
    private volatile byte[] coverJpeg;
    volatile boolean inFront; // resumed: the game (or its menu) is what the TV shows

    /** The game's cover for the phone page, or null while there is none. Any thread. */
    byte[] coverBytes() {
        byte[] b = coverJpeg;
        android.graphics.Bitmap art = coverArt;
        if (b != null || art == null || art.isRecycled()) return b;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try { art.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out); } catch (RuntimeException gone) { return null; }
        return coverJpeg = out.toByteArray();
    }
    String platformName = "", emulator = "";
    PlayMenu panel;           // the game menu (sidebar + panels), or null
    String serverName = "your server";
    private long gameRunsAt, lastSavedAt; // when the game showed; the last state saved from the menu
    private Dlg lostDlg;      // "Connection lost": trying again by itself / Reconnect / Save and quit (a guest: Leave)
    JSONObject romJson;
    String roomUserToken; // the stream server's token for us (session context), for invites and its menu
    private boolean emuMenuOpen;
    boolean inviteMode;   // a friend's game from an invite link: no RomM at all
    private String inviteLink;
    boolean joined;       // playing in someone else's session (RomM Join): no claim, no saving, Leave  // RetroArch's own menu is showing (we opened it): Back closes it

    int romId;
    /** RomM's address for this game's calls: home or away, the one that answered when it started; it moves when only
     *  the other one answers (a phone that left home Wi-Fi), see apiElsewhere. */
    volatile String apiOrigin;
    String streamOrigin, directHost, gameName = "";
    /** The game's stream seat path on streamOrigin ("/streaming", "/streaming2", ...): from RomM's host / the invite. */
    volatile String station = "/streaming";
    volatile boolean playing, ending;
    /** The phase the game was in when its end began (for the event log's summary). */
    private volatile StreamPhase phaseBefore = StreamPhase.STARTING;
    /** A game of yours that was still running (the app closed during it, or another device started it), gone back into. */
    volatile boolean reattached;
    /** A heartbeat said RomM ended this session (the console is free): ending it here calls RomM no more. */
    volatile boolean serverEnded;
    /** Gone back into a game another device started: whether others can join it isn't known here. */
    volatile boolean opennessUnknown;
    private volatile String noteWho; // the RomM account this device's claim note is kept for ("" unknown)
    /** "Start anyway" after RomM refused to make a save's own memory card the one it restores: not asked again. */
    private volatile boolean cardAnyway;
    private boolean triedDirect, gotPicture;
    private int reconnects;
    private boolean dropLogged; // this outage's "connection lost" line is written
    /** The connection the server has answered (AUTH_SUCCESS / ROLE_UPDATE): extra seats wait for it. */
    private volatile SelkiesSocket answered;
    /** When this device lost its network during an outage (uptime ms), 0 while it has one. */
    private long offlineSince;
    /** How long the tries wait for a network that went away (a Wi-Fi dropout) before counting again. */
    private static final long OFFLINE_WAIT_MS = 45_000;
    private long openedAt, startedAt;
    private volatile long lastVideoAt;
    /** The host's frame acks: the newest frame and its arrival, kept together (FrameAck). */
    private final FrameAck frameAck = new FrameAck(System.currentTimeMillis(), System.nanoTime());
    /** Frame acks go from a thread of their own, as the web client's do from its socket worker: a busy screen never holds them. */
    private HandlerThread ackThread;
    private Handler acks;
    private long lastKeyRequest, lastBehindAsk, behindGap;
    private android.net.wifi.WifiManager.WifiLock wifiLock;
    String token;
    // stats bookkeeping
    private long sFramesIn, sFramesShown, sFramesReleased, sBytes, sAt, sDecodeSum, sDecodeCount;
    private final StringBuilder summary = new StringBuilder();
    private final java.util.TreeMap<String, Integer> keyReasons = new java.util.TreeMap<>();
    private int worstSoundMs = -1, soundSum, soundCount, queueSum, queueCount;
    private boolean fastSoundSeen; // this device gave a game its fast sound output before (Store.fastSoundSeen)

    private final InputManager.InputDeviceListener deviceListener = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int id) {
            String n = PadNotice.connected(id);
            if (n != null && root != null) Overlays.notice(StreamActivity.this, root, n + " connected  ·  press a button on it to play");
        }
        @Override public void onInputDeviceChanged(int id) { }
        @Override public void onInputDeviceRemoved(int id) { pads.onDeviceRemoved(id); Phones.seatFreed(); } // a phone waiting without a seat may take it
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
        if (getIntent().getBooleanExtra(EXTRA_KEEPER, false)) {
            // a tap on the game's notification found no game screen to bring back (the game just ended): the start screen
            startActivity(new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
            return;
        }
        Device.enter(this);
        store = new Store(this);
        fastSoundSeen = store.fastSoundSeen();
        Auth.load(this);
        romId = getIntent().getIntExtra(EXTRA_ROM, 0);
        apiOrigin = getIntent().getStringExtra(EXTRA_API);
        streamOrigin = getIntent().getStringExtra(EXTRA_STREAM);
        directHost = getIntent().getStringExtra(EXTRA_DIRECT);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // the chat's keyboard never moves or shrinks the window, so never the picture: the controller's chat rides on it.
        // Only from Android 11: there the keyboard is still measured (Device.keyboardHeight, its insets); below, a window
        // the keyboard doesn't adjust never learns it is up, and it would hide the chat's field
        if (Device.touch(this) && Build.VERSION.SDK_INT >= 30) getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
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
        ackThread = new HandlerThread("arcade-stream-ack", android.os.Process.THREAD_PRIORITY_DISPLAY);
        ackThread.start();
        acks = new Handler(ackThread.getLooper());
        pacedNow = store.smoothPacing();
        video = new VideoPipe(this, pacedNow);
        video.autoRate = store.frameRateAuto();
        volumePct = UiPrefs.streamVolume(this); // the menu's volume, remembered across games (never muted at the start)
        if (volumePct <= 0) volumePct = 100;
        audio = new AudioEngine();
        audio.setVolume(volumePct);
        session = new StreamSession(apiOrigin, romId);
        startedAt = System.currentTimeMillis();
        inviteLink = getIntent().getStringExtra(EXTRA_INVITE);
        if (inviteLink == null) Hangout.hold(this, this, apiOrigin); // "can I join?" and messages reach us in the game
        partyGame = getIntent().getBooleanExtra(EXTRA_PARTY, false) && Party.in();
        if (partyGame && getIntent().getStringExtra(EXTRA_JOIN_PLATFORM) != null) { // a guest in the party's game
            Party.gameScreenIn(this, () -> {
                if (isFinishing()) return;
                Toasts.show(this, "The game ended. Back to the party.", Toasts.INFO, 3500);
                if (awayAt != 0) PartyService.gameEnded(this, "The party game ended"); // the way back while away
                closeMenu();
                endSession(false, "Party game ended");
                finish();
                // wherever we came from: everyone meets in the party again (not over another app while away)
                if (Party.in() && !endedAway) startActivity(Party.screen(this));
            });
        }
        if (inviteLink != null) {
            inviteMode = true;
            inviteConsole = InviteLinks.console(inviteLink);
            // whose game is known only once the stream server answers (prepareInvite names it then)
            launch.setSteps("Opening the invite", "Taking a seat in the game", "Connecting picture and sound", "Starting");
            work.post(this::prepareInvite);
        } else {
            work.post(this::prepare);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        inFront = true;
        keepGame(); // a game that started while this screen was paused but visible (split screen, an overlay)
        Toasts.reattach(this); // a toast from the screen before stays up here
        if (pads != null) pads.reloadOptions();
        hideSystemUi();
        Ui.applyDisplayMode(this);
        updateWifiLock(true);
        main.removeCallbacks(statsTick);
        main.postDelayed(statsTick, 1000);
        Hangout.listen(hang);
        Party.gameLines = partyLines;
        if (touchPad != null) touchPad.resume(); // (a folding phone's hinge is listened to while the game shows)
        // decided here, not in comeBack (onStart): only by onResume has an Allow tap's intent arrived (onNewIntent)
        boolean card = askCardPending;
        askCardPending = false;
        if (allowPending != null) { // Allow on a phone's "can I join?" notification brought the game back: let them in now
            final String n = allowPending;
            allowPending = null;
            main.post(() -> allowFromNotification(n));
        } else if (card && !asking.isEmpty() && !ending) {
            String who = asking.get(0);
            card("ASK TO JOIN", who, who + " asks to join", openToOthers ? "Others can join your game" : "Your game is closed to others",
                    "Open the game menu to let them in", 12_000);
        }
    }

    // ---- a phone's "can I join?" notification while its player stepped away (Notify.askToJoin) ----------------

    /** NotifyOpen's Allow: the game comes forward with this action and the asker's name. */
    static final String ACTION_ALLOW = "com.yosemite.arcade.ALLOW", EXTRA_ALLOW = "allow";
    private String allowPending; // Allow tapped: let them in once the game is in front again
    private boolean askCardPending; // back from away: show the ASK TO JOIN card once in front, unless Allow brought us back

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i); // (getIntent stays this game's own: its extras describe the game)
        if (i != null && ACTION_ALLOW.equals(i.getAction()) && Device.touch(this)) {
            String n = i.getStringExtra(EXTRA_ALLOW);
            if (n != null && !n.isEmpty()) allowPending = n;
        }
    }

    /** Allow, in front again: the same as the menu's "Let them in" (a closed game saves and opens to others). */
    private void allowFromNotification(String name) {
        if (!phase().inGame() || isFinishing()) return;
        String asked = null;
        for (String n : asking) if (n.equalsIgnoreCase(name)) asked = n;
        if (asked == null) return; // answered meanwhile (the menu, Not now) or no longer waiting
        DebugLog.add(this, DebugLog.EVENT, "Allow from a notification: " + asked);
        letIn(asked);
    }

    /** Not now on that notification (NotifyReceiver): they hear so, and the game stops waiting on them. Main thread. */
    void notNow(String name) {
        String asked = null;
        for (String n : asking) if (n.equalsIgnoreCase(name)) asked = n;
        if (asked == null) return;
        asking.remove(asked);
        Notify.askDone(this, asked);
        answer(asked, false, "can't let you in right now");
        DebugLog.add(this, DebugLog.EVENT, "Not now from a notification: " + asked);
    }

    /** Party chat during the game: a notice over the picture (the game menu's Party button answers). */
    private final Party.Lines partyLines = (from, text) -> {
        card("PARTY", from.isEmpty() ? null : from, from.isEmpty() ? "Party" : from, text, "Open the game menu to answer", 8000);
        if (from.isEmpty()) return; // news like "Sam joined the party"
        // the party's game on the host's TV: the game's room reads the party too (not a line that came from it)
        if (!this.bridgingIn && bridgesParty()) toRoom(from + ": " + text); // (this.: declared below)
        main.post(() -> chatIn(from));
    };

    private long chatDrawnAt;      // when chatIn last filled the open Party tab again
    private boolean chatDrawWaits; // a refill is posted for after the 1.5 s gap
    private long chatAt;           // when the last chat line from someone else came in

    /**
     * A chat line from someone else (the party, or everyone in this game): like a message for the tab, but the focus
     * stays put. Menu closed: the next one opens on Party. Open on Game: a dot on Party. Open on Party: the line
     * shows, the focus where it was. Main thread.
     */
    private void chatIn(String from) {
        String me = Hangout.me();
        if (from == null || from.isEmpty() || "You".equals(from) || me != null && from.equalsIgnoreCase(me)) return;
        unread = true; // (unreadFrom stays: the menu starts on "Reply to" only for a private message)
        chatAt = System.currentTimeMillis();
        redrawChat();
    }

    private void redrawChat() {
        PlayMenu m = panel;
        if (m == null || m.top() != null) return;
        if (menuTab != 1) { m.dot(true); return; }
        long now = System.currentTimeMillis();
        if (now - chatDrawnAt < 1500) { // a busy chat: one refill after the gap, not one per line
            if (!chatDrawWaits) { chatDrawWaits = true; main.postDelayed(() -> { chatDrawWaits = false; redrawChat(); }, 1500 - (now - chatDrawnAt)); }
            return;
        }
        chatDrawnAt = now;
        PlayMenu.Spot spot = m.focusSpot();
        fillMenu(m);
        m.ready(spot);
    }

    @Override
    protected void onPause() {
        inFront = false;
        if (Party.gameLines == partyLines) Party.gameLines = null;
        Hangout.unlisten(hang);
        pads.releaseAll();
        StreamInput in = input;
        if (in != null) in.releaseRemote();
        if (touchPad != null) { touchPad.releaseAll(); touchPad.pause(); } // (a phone: nothing stays held on the finger controller either)
        updateWifiLock(false);
        super.onPause();
    }

    @Override
    protected void onStart() {
        super.onStart();
        stopped = false;
        testing = false;
        if (awayAt != 0 && !ending) comeBack();
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopped = true;
        Dlg card = endDlg; // the card at a game's end: leaving the app is Back
        if (card != null && !isFinishing()) card.cancel();
        // Leaving the app mid-game (Home button): save and quit right away, like RomM's own page does.
        // (still loading: nothing to save yet, and a save now could replace the last one; just free the console)
        // A phone or tablet whose game the game keeper holds: the game waits 5 minutes for you instead.
        if (!isFinishing() && !ending) {
            if (testing && !playing) return; // the problem page's Connection test is over it: Back comes back to the page
            if (Device.touch(this) && playing && awayAt == 0 && PartyService.holdsGame(this)) { goAway(); return; }
            endSession(playing, "Left the app");
            finish();
        }
    }

    // ---- a phone stepping away from its game: the 5-minute wait ----------------------------------------

    /** How long a phone's game waits for its player after they leave the app (a call, another app, the screen off). */
    static final long AWAY_MS = PartyService.AWAY_MS;
    /** When the player left a held game (elapsedRealtime), 0 while here. Phones and tablets only. */
    private volatile long awayAt;
    /** The player is away now (awayAt). Any thread. */
    boolean away() { return awayAt != 0; }
    /** The room came in while the player was away: mic and camera start when they come back (startMine). Main thread. */
    private boolean mineWaits;
    /** While away the picture keeps coming and is acked (others watch the same picture): frames are dropped unseen. */
    private volatile boolean awayWatching;
    /**
     * The game ended while its player was away (a phone): no screen of ours comes up over whatever they went to (a
     * call, another app); the "ended" notification brings them back.
     */
    private boolean endedAway;
    /** Time away in this session, for the summary (its counters don't cover it). */
    private long awayMs;
    private android.os.PowerManager.WakeLock awayLock;

    /**
     * The player left a held game (Home, another app, a call, the screen off, another screen of ours over it): it
     * keeps running on its seat, with its controller seats, the heartbeat and the room, for AWAY_MS. Picture and sound
     * stop here; mic and camera go off for now. A host whose game others may be watching keeps receiving and acking
     * the picture, so the seat's shared picture never slows or stops for them. Main thread.
     */
    private void goAway() {
        awayAt = android.os.SystemClock.elapsedRealtime();
        boolean guest = guest();
        awayWatching = StreamPicture.keepWhileAway(guest, openToOthers, partyGame, opennessUnknown, party.roomHasOthers());
        dismissLost();
        dismissIdle();
        if (touchPad != null) touchPad.releaseAll();
        restPace("stepped away"); // nothing is decoded while away, watched or not
        SelkiesSocket s = socket;
        if (s != null) {
            if (!awayWatching) s.sendText("STOP_VIDEO");
            s.setSilence(0); // a quiet game must not count as a dead connection meanwhile
        }
        if (!awayWatching) stopAcks();
        main.removeCallbacks(statsTick);
        audio.stop();
        LocalMedia mine = party.mine;
        if (mine != null) mine.pause();
        if (party.roomMedia != null) party.roomMedia.pause(true);
        Hangout.listen(hang); // only "game-over" acts while away: a guest still leaves when the host ends the game
        PartyService.away(this, System.currentTimeMillis() + AWAY_MS, guest);
        main.removeCallbacks(awayOver);
        main.postDelayed(awayOver, AWAY_MS);
        try { // the screen off: without this the processor may sleep, and the heartbeat and this wait with it
            awayLock = ((android.os.PowerManager) getSystemService(POWER_SERVICE))
                    .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "arcade:away");
            awayLock.setReferenceCounted(false);
            awayLock.acquire(AWAY_MS + 10_000);
        } catch (Exception e) { awayLock = null; }
        DebugLog.add(this, DebugLog.EVENT, "Left the app: the game waits " + PartyService.AWAY_SAYS
                + (awayWatching ? " (the picture keeps coming, others may be watching it)" : ""));
    }

    /**
     * Away, and someone joined the room of a host that was alone when it left (a friend who opened the invite sent
     * from the share sheet): the picture comes again and is acked, on a fresh connection (no START_VIDEO is relied
     * on, as in comeBack), so it never slows or stops for them. Main thread.
     */
    void roomChangedWhileAway() {
        if (awayAt == 0 || awayWatching || ending) return;
        if (!StreamPicture.keepWhileAway(guest(), openToOthers, partyGame, opennessUnknown, party.roomHasOthers())) return;
        awayWatching = true;
        reconnectNow("Native stream: someone joined while away, the picture keeps coming");
    }

    /**
     * The game keeper: a quiet "Playing <game>" so Android doesn't freeze the game if you step away (the 5-minute wait
     * needs it). Taken in front only (Android 12+ refuses it from the background): when the game starts, else as soon
     * as the screen comes to the front. Phones and tablets.
     */
    private void keepGame() {
        if (!inFront || !Device.touch(this) || !playing || ending || awayAt != 0 || PartyService.holdsGame(this)) return;
        PartyService.holdGame(this, gameName);
        PartyService.onSwiped = swiped;
    }

    /** Back in time: picture and sound on a fresh connection (the same seats), mic and camera as they were. */
    private void comeBack() {
        long away = android.os.SystemClock.elapsedRealtime() - awayAt;
        main.removeCallbacks(awayOver);
        awayMs += away;
        awayAt = 0;
        awayWatching = false;
        releaseAwayLock();
        PartyService.back(this);
        // asked to join while away: the notification goes, the game's own card and menu take over (Allow: it lets them in)
        for (String n : asking) Notify.askDone(this, n);
        askCardPending = !asking.isEmpty(); // the game's card, shown in onResume once it is known whether Allow brought us back
        SelkiesSocket s = socket;
        if (s != null) s.setSilence(15_000);
        if (party.roomMedia != null) party.roomMedia.pause(false);
        LocalMedia mine = party.mine;
        if (mine != null && mineWaits) { mineWaits = false; startMine(mine); } // the room came in while away: they start now
        else if (mine != null && mine.resume() && touchPad != null) touchPad.media();
        DebugLog.add(this, DebugLog.EVENT, "Back in the game after " + away / 1000 + " s");
        // a new connection rather than restarting the stopped one: whether the seat has a START_VIDEO isn't known
        reconnectNow("Native stream: back in the game, reconnecting");
    }

    /** Away for the whole wait: save and quit (a guest leaves), as leaving did before the wait existed. */
    private final Runnable awayOver = () -> {
        if (awayAt == 0 || ending) return;
        boolean guest = guest();
        String host = getIntent().getStringExtra(EXTRA_JOIN_HOST);
        endSession(playing, "Away " + PartyService.AWAY_SAYS);
        releaseAwayLock();
        finish();
        PartyService.gameEnded(this, !guest ? "Saved and quit " + gameName + " after " + PartyService.AWAY_SAYS + " away"
                : host == null || host.isEmpty() ? "Left the game after " + PartyService.AWAY_SAYS + " away" : "Left " + host + "'s game after " + PartyService.AWAY_SAYS + " away");
    };

    /** Swiped away from Recents while the game waited: save and quit now (Android may not close this screen itself). */
    private final Runnable swiped = () -> {
        if (ending || isDestroyed()) return;
        endSession(playing, "Swiped away");
        releaseAwayLock();
        finish();
    };

    /** A phone's player was away: the wait is over, however the game ended or went (no awayOver after this). */
    private void stopWaiting() {
        if (awayAt == 0) return;
        awayMs += android.os.SystemClock.elapsedRealtime() - awayAt;
        awayAt = 0;
        main.removeCallbacks(awayOver);
        releaseAwayLock();
    }

    private void releaseAwayLock() {
        android.os.PowerManager.WakeLock l = awayLock;
        awayLock = null;
        if (l != null) try { l.release(); } catch (Exception ignored) { }
    }

    @Override
    protected void onDestroy() {
        if (store == null) { super.onDestroy(); return; } // (closed in onCreate: nothing was started)
        main.removeCallbacksAndMessages(null);
        Pairing.endFor(this); // (a controller pairing started from the game menu stops with it)
        releaseAwayLock();
        dismissLost();
        dismissIdle();
        Dlg card = endDlg;
        endDlg = null;
        if (card != null) try { card.dismiss(); } catch (Exception ignored) { }
        if (!ending) endSession(true, "Closed");
        teardown();
        for (String n : asking) { answer(n, false, "has ended their game"); Notify.askDone(this, n); }
        asking.clear();
        if (partyGame) {
            if (Party.hosting && !joined) { // everyone in the party goes back to it, the host too (also when started from the library)
                Party.ended();
                if (isFinishing() && !restarting && !endedAway && Party.in()) startActivity(Party.screen(this));
            }
            else Party.gameScreenOut(this); // (only while it's this screen's: a Try again's new one holds them now)
        }
        Hangout.unlisten(hang);
        Hangout.release(this);
        if (touchPad != null) touchPad.stop();
        if (notes != null) notes.stop();
        if (Device.touch(this)) { // the game keeper lets go (the party's notification, or none)
            if (PartyService.onSwiped == swiped) PartyService.onSwiped = null;
            PartyService.dropGame(this);
        }
        ((InputManager) getSystemService(Context.INPUT_SERVICE)).unregisterInputDeviceListener(deviceListener);
        workThread.quitSafely();
        acks.removeCallbacksAndMessages(null);
        ackThread.quitSafely();
        if (frames != null) frames.close();
        super.onDestroy();
    }

    // ---- the picture for the in-game save the game files as it ends (FrameGrab, SavePictureUpload) ----------------

    /** The game's last picture, kept for its in-game save; null for a guest (the save is the host's) or before the game. */
    private FrameGrab frames;

    /** Keeps the game's picture while it shows: now, and every FrameGrab.EVERY_MS while no menu is open. */
    private final Runnable grabTick = new Runnable() {
        @Override public void run() {
            if (ending) return;
            if (panel == null) takePicture();
            main.postDelayed(this, FrameGrab.EVERY_MS);
        }
    };

    /**
     * Main thread: the game's own part of what the player sees now, copied off it on FrameGrab's thread. A DS or 3DS:
     * its upper screen alone (as the upright view's main screen), so a save's wide tile shows one screen, not the
     * join between the two.
     */
    private void takePicture() {
        if (frames == null || ending || stopped || !playing || !gotPicture || surfaceView == null) return;
        frames.take(surfaceView, videoW, videoH, gamePart(true));
    }

    /** The game's picture keeping starts, for the host only (the saves the game files are the host's). */
    private void startPictures() {
        if (frames != null || guest()) return;
        frames = new FrameGrab(this);
        main.postDelayed(grabTick, 3000); // (a moment in: past the emulator's first fade)
    }

    /**
     * Ending (main thread, before the picture goes): what goes to the save the game files as it ends. Called with the
     * end's answer on the end's own thread: the upload starts only when this end ended the game on RomM.
     */
    private SaveShot saveShot() {
        if (frames == null || guest() || gameRunsAt == 0) return null;
        SaveShot p = new SaveShot();
        p.jpeg = frames.latest();
        p.unreadable = frames.unreadable();
        p.who = Presence.myId();
        return p;
    }

    private static final class SaveShot { byte[] jpeg; String unreadable; int who; }

    private void afterEnd(SaveShot p, StreamSession s, StreamSession.End e) {
        if (p == null || !e.over || e.overBefore) return; // (an end found over already: whoever ended it had its own)
        if (p.jpeg == null) {
            DebugLog.add(this, DebugLog.EVENT, "Save picture: not added (" + (p.unreadable != null
                    ? "the game's picture stopped being readable during the game: " + p.unreadable : "no picture of the game was kept") + ")");
        }
        // also with no picture: the job tells the game page when RomM has filed what the end saved
        SavePictureUpload.after(this, s.api, romId, s.claimedAt, s.emulator, s.startSave, p.who, p.jpeg);
    }

    private void teardown() {
        pads.setDirect(null);
        // runs twice (ending the session, then onDestroy): everything here must be safe to repeat
        if (input != null) { input.close(); for (ExtraSeat e : input.extraSeats()) e.stop(); }
        if (socket != null) socket.close();
        if (party.room != null) party.room.stop();
        if (party.roomMedia != null) party.roomMedia.stop();
        LocalMedia mine = party.mine;
        if (mine != null) mine.stop();
        // the phones stay on the app's phone page, waiting for the next game with their number
        if (party.hub != null) { Phones.detach(party.phoneHost); party.hub = null; }
        if (touchPad != null) touchPad.hide(); // its seat goes with the game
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
            @Override public void surfaceDestroyed(SurfaceHolder h) {
                video.setSurface(null); // no frame is decoded until the picture is back
                restPace("the picture is hidden");
            }
        });

        if (Device.touch(this)) {
            notes = new PhoneNotes(this, root, noteHost); // messages and notices: never over the controller (a TV: corner cards)
            // a phone or tablet: the picture goes where the controller leaves room, in the game's shape
            root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> main.post(this::placePicture));
            // a tap on the picture, or anywhere on the game screen that nothing else takes (the black room under the
            // picture, the cameras, the bars beside it): closes the upright game menu, else brings the controller back
            surfaceView.setOnClickListener(v -> tapOnGame());
            root.setOnTouchListener(new View.OnTouchListener() {
                private float x, y;
                private long at;
                @Override public boolean onTouch(View v, MotionEvent e) {
                    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { x = e.getX(); y = e.getY(); at = e.getEventTime(); return true; }
                    if (e.getActionMasked() != MotionEvent.ACTION_UP) return true;
                    int slop = android.view.ViewConfiguration.get(StreamActivity.this).getScaledTouchSlop();
                    if (Math.abs(e.getX() - x) <= slop && Math.abs(e.getY() - y) <= slop
                            && e.getEventTime() - at < android.view.ViewConfiguration.getLongPressTimeout()) tapOnGame();
                    return true;
                }
            });
        }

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
        statsView.setAlpha(0f); // not over the loading screen (its own status pill sits there): the tick shows it
        if (Device.touch(this)) { // opened with the phone upright: the loading page is upright from the first frame
            int ww = Device.windowWidth(this);
            launch.arrange(Device.windowHeight(this) > ww, Math.round(ww / StreamScreens.scale(this)));
        }
        root.requestFocus();
        if (Build.VERSION.SDK_INT >= 30) {
            root.requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_JOYSTICK | InputDevice.SOURCE_CLASS_BUTTON);
        }
    }

    /** Loading step i under way, with a note beside it (main thread or not). */
    private void step(final int i, final String note) {
        main.post(() -> { if (launch != null && !launch.showingProblem()) launch.step(i, note); });
    }

    /** A step whose note says why it waits: no "Still waiting for <server>" line beside it (Launch.stepWaits). */
    private void stepWaits(final int i, final String note) {
        main.post(() -> { if (launch != null && !launch.showingProblem()) launch.stepWaits(i, note); });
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
        if (rom == null) {
            final int code = session.romCode;
            if (code == 0) main.post(this::unreachable); // no answer at all: this device is offline, or the server is
            else main.post(() -> fail("RomM didn't open this game", code == 401 || code == 403
                    ? "Your sign-in wasn't accepted (" + code + "). Sign in again (Settings › Server & sign-in), then try again."
                    : code == 404 ? "RomM no longer has this game. It may have been removed or scanned again."
                    : "RomM answered with an error (" + code + "). Try again in a moment."));
            return;
        }
        gameName = str(rom, "name");
        if (gameName.isEmpty()) gameName = str(rom, "fs_name_no_ext");
        if (gameName.isEmpty()) gameName = "Game";
        platformName = str(rom, "platform_custom_name");
        if (platformName.isEmpty()) platformName = str(rom, "platform_display_name");
        session.loadConfig(str(rom, "platform_slug"));
        emulator = session.label == null ? "" : session.label;
        serverName = Store.Server.inSentence(store.active());
        main.post(() -> {
            launch.setGame(gameName, platformName, emulator.isEmpty() ? null : emulator + " · streamed from " + serverName, null);
            // as drawn: "Reserving a GameCube console" (the chips above already say where it streams from)
            launch.rename(0, platformName.isEmpty() ? "Reserving a console on " + serverName
                    : "Reserving " + BrowseUi.aOrAn(platformName) + " " + platformName + " console");
            if (!emulator.isEmpty()) launch.rename(1, "Starting " + emulator);
        });
        coverArt = HomeData.image(this, apiOrigin, str(rom, "path_cover_large"), 400, 600);
        final String slug = str(rom, "platform_slug");
        main.post(() -> launch.setCover(coverArt, slug));

        String joinPlatform = getIntent().getStringExtra(EXTRA_JOIN_PLATFORM);
        if (joinPlatform != null && !StreamSession.slug(joinPlatform)) {
            // asked to join, with a console name that isn't one (from an invite or a party message): never a
            // request to an address of the sender's making, and never a game of our own started instead
            DebugLog.add(this, DebugLog.ERROR, "Join: refused, the console name in the invite isn't a console");
            main.post(() -> fail("Can't join", "That invite doesn't name a game that is running. Ask for a new one."));
            return;
        }
        if (joinPlatform != null) { // picked in the library's "Playing now" row
            String who = getIntent().getStringExtra(EXTRA_JOIN_HOST);
            final String whose = who == null || who.isEmpty() ? "the running game" : who + "'s game";
            main.post(() -> launch.setSub("Joining " + whose));
            joinGame(joinPlatform, getIntent().getStringExtra(EXTRA_JOIN_CONTAINER), "Join " + whose);
            return;
        }
        if (checkRunning()) return; // a game of yours still running on this console: offered back first
        if (rom.optBoolean("missing_from_fs")) {
            // RomM lists the game but its file is gone from the library folder: the seat could only refuse it.
            // Nothing is claimed, so no seat, party or running game is touched.
            DebugLog.add(this, DebugLog.EVENT, "Native stream: " + gameName + " (" + session.platform + ") is missing from the library folder on the server, not started");
            main.post(() -> fail("The game file is missing", missingText()));
            return;
        }
        // where to start: save states RomM offers for streams, in-game saves when the system can boot from one
        java.util.Set<Integer> pickable = new java.util.HashSet<>();
        for (int id : session.resumableStates()) pickable.add(id);
        int forced = getIntent().getIntExtra(EXTRA_STATE, 0);
        if (forced > 0 && pickable.contains(forced)) { claim(forced, null, null); return; }
        int forcedSave = getIntent().getIntExtra(EXTRA_SAVE, 0);
        if (forcedSave > 0) {
            main.post(() -> launch.setSub("Starting with the in-game save you picked"));
            startWithSave(forcedSave);
            return;
        }
        final int onDisc = discNumber(getIntent().getIntExtra(EXTRA_DISC, 0));
        if (onDisc > 0) {
            pickedDisc = getIntent().getIntExtra(EXTRA_DISC, 0);
            main.post(() -> launch.setSub("Starting on disc " + onDisc));
            claim(null, null, null);
            return;
        }
        if (getIntent().getBooleanExtra(EXTRA_FRESH, false)) {
            main.post(() -> launch.setSub("Starting fresh"));
            claim(null, null, null);
            return;
        }
        final boolean askAlways = getIntent().getBooleanExtra(EXTRA_PICK, false) || store.resumeAsks();
        if (getIntent().getBooleanExtra(EXTRA_NEWEST, false) && !pickable.isEmpty()) {
            // the save state written last (a numbered slot saved again keeps its old id: the highest id can be older)
            int newest = 0;
            for (int id : pickable) newest = Math.max(newest, id);
            long best = 0;
            org.json.JSONArray sts = session.statesList();
            for (int i = 0; i < sts.length(); i++) {
                JSONObject st = sts.optJSONObject(i);
                if (st == null || !pickable.contains(st.optInt("id"))) continue;
                long t = StreamScreens.isoTime(str(st, "updated_at").isEmpty() ? str(st, "created_at") : str(st, "updated_at"));
                if (t > best) { best = t; newest = st.optInt("id"); }
            }
            claim(newest, null, null);
            return;
        }
        java.util.List<StreamScreens.Choice> states = new java.util.ArrayList<>();
        java.util.Map<Integer, JSONObject> stateJson = new java.util.HashMap<>();
        org.json.JSONArray all =pickable.isEmpty() ? new org.json.JSONArray() : session.statesList();
        for (int i = 0; i < all.length(); i++) {
            JSONObject st = all.optJSONObject(i);
            if (st == null || !pickable.contains(st.optInt("id"))) continue;
            stateJson.put(st.optInt("id"), st);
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
        StreamScreens.Choice save = null;
        JSONObject saveJson = null;
        org.json.JSONArray saves = session.savesList();
        final StreamScreens.Choice cont = states.isEmpty() ? null : states.get(0);
        JSONObject paired = cont == null ? null : SaveArchives.pairedWith(stateJson.get(cont.stateId), saves);
        if (session.savePicker) {
            // the newest in-game save RomM can boot (N64, PlayStation, a RetroArch game's bare battery save, ...): the
            // game page's first tile, read newest first only until one holds a save (SaveArchives.newest; an archive
            // with only a state's copy, or a core's empty battery save, is nothing to boot from), offered when it's
            // newer than the state
            SaveArchives.Version first = null;
            try { first = SaveArchives.newest(apiOrigin, saves, START_READ); } catch (RuntimeException e) {
                DebugLog.add(this, DebugLog.EVENT, "Native stream: in-game saves not read: " + e);
            }
            if (first != null) {
                saveJson = first.newest;
                save = new StreamScreens.Choice();
                save.saveId = saveJson.optInt("id");
                save.time = first.time;
                save.when = StreamScreens.when(first.time);
                save.line = "The game's own save from " + lower(save.when);
            }
        } else if (cont != null && paired != null) {
            // GameCube, Wii, PS2: a state starts with the memory card from its own quit (cardForState). When the game
            // saved after that (and the player quit without a save state), that newer card is a choice of its own.
            JSONObject last = SaveArchives.latest(saves, str(paired, "emulator"));
            if (last != null && last.optInt("id") != paired.optInt("id") && SaveArchives.created(last) > SaveArchives.created(paired) + 60_000
                    && SaveArchives.differentCard(apiOrigin, last, paired)) {
                saveJson = last;
                save = new StreamScreens.Choice();
                save.saveId = last.optInt("id");
                save.time = SaveArchives.created(last);
                save.when = StreamScreens.when(save.time);
                save.title = "Use your newer in-game save";
                save.line = "From " + lower(save.when) + ". Starts at the title screen with that memory card: load your save in the game.";
            }
        }
        // Resume goes straight in; this screen only shows when there is a real choice: an in-game save newer than
        // the newest save state (save and quit writes both at once, so "newer" means the game saved after the state
        // and you quit without a save state), or an in-game save and no save state at all. A memory card on the
        // console is a question of its own (claim, 428).
        final StreamScreens.Choice inGame = save;
        boolean newerSave = cont != null && inGame != null && inGame.time > cont.time + 120_000;
        if (newerSave && session.savePicker && paired != null && SaveArchives.sameSave(apiOrigin, saveJson, paired)) {
            // RomM files a save archive on every exit, also "Quit without saving": one holding the same game save
            // as the save filed with the state is no real choice (a bare save: the same content back again)
            newerSave = false;
        }
        boolean onlySave = cont == null && inGame != null;
        if (!newerSave && !onlySave && (!askAlways || cont == null && inGame == null)) {
            if (cont != null) {
                final String w = cont.when;
                main.post(() -> launch.setSub("Continuing from your save state of " + lower(w)));
                startStateAt = cont.time;
                claim(cont.stateId, null, null);
            } else claim(null, null, null);
            return;
        }
        statePictures(states); // only now: Resume going straight in waits on no picture
        final StreamScreens.Choice fresh = new StreamScreens.Choice();
        fresh.title = "Start fresh";
        fresh.line = "From the title screen. Your save states stay.";
        if (cont != null) cont.line = (emulator.isEmpty() ? "" : emulator + " · ") + "the newest save state";
        for (StreamScreens.Choice c : states) if (c != cont) c.line = "Save state";
        final java.util.List<StreamScreens.Choice> others = states.size() > 1 ? states.subList(1, states.size()) : null;
        final int total = pickable.size();
        final String warning = !newerSave ? null : session.savePicker
                ? "This save is newer than your save state. Save and quit writes both at once."
                : "You saved in the game after this save state, then quit without one.";
        final String why = newerSave ? "Shown because your in-game save is newer than your save state. Resume skips this screen when there's nothing to choose."
                : onlySave ? "Shown because this game has an in-game save and no save state yet. Resume skips this screen when there's nothing to choose."
                : "Pick where to start. Resume goes straight to your newest save state.";
        final String line = (platformName.isEmpty() ? "" : platformName + " · ") + (emulator.isEmpty() ? "" : emulator + " · ") + "streamed from " + serverName;
        main.post(() -> {
            if (isFinishing() || ending) return;
            picker = new StreamScreens.ResumePicker(this, gameName, line, coverArt, romJson == null ? "" : str(romJson, "platform_slug"), cont, inGame, fresh, others, total, why, warning, c -> {
                root.removeView(picker);
                picker = null;
                launch.setSub(c.stateId != null ? "Continuing from your save state of " + lower(c.when)
                        : c.saveId != null ? "Starting with your in-game save of " + lower(c.when) : "Starting fresh");
                if (c.stateId != null) startStateAt = c.time;
                if (c.saveId != null && !session.savePicker) work.post(() -> startWithSave(c.saveId));
                else work.post(() -> claim(c.stateId, c.saveId, null));
            });
            root.addView(picker, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            picker.focusFirst();
        });
    }

    /**
     * The start screen's state pictures, read on the work thread before it shows: each state's own, and for those with
     * none (or one that can't be loaded) the game's own picture, darkened (GameData.standIn; null: the cover stands in),
     * read once for all of them.
     */
    private void statePictures(java.util.List<StreamScreens.Choice> states) {
        android.graphics.Bitmap standIn = null;
        boolean standInRead = false;
        for (int i = 0; i < states.size(); i++) {
            StreamScreens.Choice c = states.get(i);
            c.picture = HomeData.image(this, apiOrigin, c.picUrl, i == 0 ? 980 : 330, i == 0 ? 380 : 160);
            if (c.picture != null) continue;
            if (!standInRead) {
                standInRead = true;
                String p = GameData.standIn(GameData.shots(romJson));
                if (p != null) standIn = HomeData.image(this, apiOrigin, p, 980, 380);
            }
            c.picture = standIn;
            c.standIn = true;
        }
    }

    // ---- your own game still running on this console (the app closed during it, or another device started it) --

    /** A game of yours RomM still runs on this console, as the busy screen and going back in need it. */
    private static final class Running {
        String claimedAt, container, name = "";
        int romId;            // the running game (0: not known)
        boolean same, here;   // it is this game; this device started it (its note says so)
        boolean open;         // started with Others can join on (known only when this device started it)
        int disc = 1;
        int startSave = SavePicture.START_UNKNOWN; // the in-game save its claim named (0 none), known when this device started it
        int[] tvs;            // this device's numbers for it (RoomLink.numbers) when it started it, else null
        JSONObject marks;     // what the phones in its room had said (RoomLink.marks), when this device started it
        long since;
    }

    /**
     * Before anything is claimed. A save and quit of a game on this console still under way is waited for. Then a
     * game of yours still running here is offered back (this device's note says it claimed one and RomM says it
     * still runs), instead of the console being "in use" by your own game. True when that took over.
     */
    private boolean checkRunning() {
        if (Lockout.waitFor(session.platform, 0)) {
            main.post(() -> launch.setSub("Saving your last game first"));
            if (Lockout.waitFor(session.platform, 40_000)) DebugLog.add(this, DebugLog.ERROR, "Native stream: the last game's save and quit is still going after 40 s");
        }
        noteWho = Presence.me(apiOrigin);
        JSONObject note = noteWho.isEmpty() ? null : store.streamClaim(serverId(), noteWho);
        String back = getIntent().getStringExtra(EXTRA_REATTACH);
        if (back != null) { // "Go back to that game" on another game's screen (or Try again after going back in)
            getIntent().removeExtra(EXTRA_REATTACH);
            if (Lockout.isEnding(back)) { stillSaving(); return true; } // its save and quit outlasted the wait
            StreamSession.Own own = session.ownSession(session.platform, back);
            if (own.state == Lockout.MINE) {
                Running g = running(back, "", note);
                g.same = true; g.romId = romId;
                main.post(() -> launch.setSub("Going back into your game"));
                reattach(g);
                return true;
            }
            if (own.state == Lockout.STARTING) { stillStarting(); return true; }
            if (own.state == Lockout.ENDED) {
                DebugLog.add(this, DebugLog.EVENT, "Native stream: the game to go back into had ended (RomM saves it): a normal start");
                clearNote(back);
            } else DebugLog.add(this, DebugLog.ERROR, "Native stream: no answer about the game to go back into: a normal start (its note kept)");
            return false;
        }
        // a note about another console: nothing in the way here (RomM saves and ends that game by itself)
        if (note == null || !(session.platform.equals(note.optString("platform")) || note.optInt("romId") == romId)) return false;
        String at = note.optString("claimedAt");
        // still being saved and quit after the wait (an end can take a minute when the server is in trouble):
        // RomM still calls it active, but it is not a game to offer back
        if (Lockout.isEnding(at)) { stillSaving(); return true; }
        StreamSession.Own own = session.ownSession(session.platform, at);
        if (own.state == Lockout.ENDED) { clearNote(at); return false; }
        if (own.state == Lockout.STARTING) { stillStarting(); return true; } // the app closed while it started
        if (own.state != Lockout.MINE) { // nothing known: the note stays, and a claim finds out
            DebugLog.add(this, DebugLog.ERROR, "Native stream: no answer about your game claimed at " + at + ": a normal start (its note kept)");
            return false;
        }
        DebugLog.add(this, DebugLog.EVENT, "Native stream: your game claimed at " + at + " still runs on " + session.platform
                + (note.optInt("pid") == android.os.Process.myPid() ? " (left running by this run)" : " (the app closed during it)"));
        showRunningSoon(running(at, "", note));
        return true;
    }

    /** Works out which game runs and where it was started (work thread: may ask RomM's activity). */
    private Running running(String at, String name409, JSONObject note) {
        Running g = new Running();
        g.claimedAt = at;
        g.since = StreamScreens.isoTime(at);
        g.here = note != null && at.equals(note.optString("claimedAt"));
        g.name = name409 == null ? "" : name409;
        if (g.here) {
            g.romId = note.optInt("romId");
            g.container = note.optString("container");
            g.open = note.optBoolean("open");
            g.disc = Math.max(1, note.optInt("disc", 1));
            g.startSave = note.optInt("save");
            if (g.name.isEmpty()) g.name = note.optString("romName");
            org.json.JSONArray tv = note.optJSONArray("tvs");
            if (tv != null) { g.tvs = new int[tv.length()]; for (int i = 0; i < g.tvs.length; i++) g.tvs[i] = tv.optInt(i); }
            g.marks = note.optJSONObject("phones");
        } else { // another device or a browser started it: RomM's activity says which game, and its container
            JSONObject act = session.myStream(noteWho);
            if (act != null) {
                g.romId = act.optInt("rom_id");
                g.container = str(act, "device_id");
                if (g.name.isEmpty()) g.name = str(act, "rom_name");
            }
        }
        g.same = g.romId > 0 ? g.romId == romId : !g.name.isEmpty() && g.name.equalsIgnoreCase(gameName);
        if (g.same) g.romId = romId;
        return g;
    }

    private void showRunningSoon(Running g) { main.post(() -> showRunning(g)); }

    /** A save and quit of your game on this console is still under way: nothing to offer back or claim yet. */
    private void stillSaving() {
        main.post(() -> problem("Your last game is still saving", "It frees the console in a moment. Try again then.", false));
    }

    /** Your game on this console is still starting (its room isn't ready): nothing to go back into yet. */
    private void stillStarting() {
        main.post(() -> problem("The " + (platformName.isEmpty() ? "game" : platformName) + " console is in use",
                "Your game is still starting on it. Try again in a moment.", false));
    }

    /**
     * The busy screen for a game of yours (instead of "in use"): go back in, save and quit it, or Back. Back leaves
     * the running game alone. No game names in the buttons; elsewhere Back comes first (going back in takes the
     * game away from the other device), and a party launch never goes back into a running game.
     */
    private void showRunning(final Running g) {
        if (isFinishing() || ending) return;
        spotWaiting = false; // (found while waiting for a free spot: a game of our own has its own page)
        boolean party = getIntent().getBooleanExtra(EXTRA_PARTY, false);
        int[] cs = Lockout.choices(g.same, g.here, party, g.romId > 0);
        boolean goBack = cs[0] == Lockout.GO_BACK || cs.length > 1 && cs[1] == Lockout.GO_BACK;
        String console = platformName.isEmpty() ? "your console" : "your " + platformName + " console";
        String since = g.since > 0 ? " (since " + lower(StreamScreens.when(g.since)) + ")" : "";
        String name = !g.name.isEmpty() ? g.name : g.same ? gameName : "Another game of yours";
        String heading, msg = name + " is still running on " + console + since
                + (g.here ? "." : ", started on another device or in a browser.");
        if (g.same) {
            heading = g.here ? "Your game is still running" : "Your game is running on another device";
            if (party) msg += " Save and quit it to start it again for the party.";
            else if (g.here) msg += " Go back in where you left off, or save and quit it.";
            else msg += " Going back in moves it to " + Device.here(this) + ", and the other device stops showing it. Save and quit it ends it there too.";
        } else {
            heading = g.here ? "Your other game is still running" : "Your other game is running on another device";
            // (read as "one game per console on the server" before: it is per person, docs/stream-protocol.md)
            msg += " You can have one game running on each console at a time; other people's games don't count.";
            if (goBack && !g.here) msg += " Going back to it moves it to " + Device.here(this) + ".";
        }
        String[] labels = new String[cs.length];
        Runnable[] actions = new Runnable[cs.length];
        for (int i = 0; i < cs.length; i++) {
            labels[i] = Lockout.label(cs[i], g.same);
            actions[i] = cs[i] == Lockout.GO_BACK ? (g.same ? () -> { launch.step(2, null); launch.setSub("Going back into your game"); work.post(() -> reattach(g)); }
                    : () -> backToOther(g))
                    : cs[i] == Lockout.SAVE_QUIT ? () -> saveQuitRunning(g) : (Runnable) this::leave;
        }
        DebugLog.add(this, DebugLog.EVENT, "Native stream: offered your running game (" + (g.same ? "this game" : "game " + g.romId)
                + ", " + (g.here ? "started here" : "started elsewhere") + (party ? ", party launch" : "") + ")");
        launch.setVisibility(View.VISIBLE);
        // no note about this game's start from here: what follows is going back in, or saving the other game
        // (a start again is a new screen, which says it again)
        launch.longWait(null);
        launch.showProblem(heading, msg, labels, actions);
    }

    /**
     * Goes back into your running game (work thread): one heartbeat at once (it may be near RomM's 3 minutes
     * without one), then the room as after a claim. Gone meanwhile (RomM saved and ended it): the start screen.
     */
    private void reattach(Running g) {
        if (ending) return;
        partyGame = false; // never the party's game: a party launch doesn't come here
        reattached = true; // (first: Back from now on saves and quits it)
        session.container = g.container;
        session.claimedAt = g.claimedAt;
        session.startSave = g.startSave; // (its in-game save's picture compares with the save it started with)
        JSONObject beat = session.heartbeat(); // (null: no answer to it, which says nothing: the status decides)
        boolean over = beat != null && !"active".equals(beat.optString("status", "active"));
        StreamSession.Own own = over ? null : session.ownSession(session.platform, g.claimedAt);
        int state = over ? Lockout.ENDED : own.state;
        if (ending) return;
        if (state == Lockout.NO_ANSWER || state == Lockout.STARTING) { // not known to be over: left running, Try again goes back in
            DebugLog.add(this, DebugLog.ERROR, "Native stream: going back into your game: " + (state == Lockout.STARTING ? "its room isn't ready" : "no answer from RomM"));
            main.post(() -> {
                if (isFinishing() || ending) return;
                if (state == Lockout.STARTING) giveUp("Your game is still starting", "Try again in a moment.");
                else giveUp("Couldn't reach your game", "The server didn't answer, so nothing was ended. Try again in a moment.");
            });
            return;
        }
        JSONObject now = own == null ? null : own.status;
        if (state == Lockout.ENDED || now == null) {
            DebugLog.add(this, DebugLog.EVENT, "Native stream: the game to go back into had just ended (RomM saves it): to the start screen");
            reattached = false;
            session.claimedAt = null;
            main.post(() -> {
                if (isFinishing() || ending) return;
                Toasts.show(getApplicationContext(), "Your game ended meanwhile and was saved. Pick where to start.", Toasts.INFO, 5000);
                startAgain(null);
            });
            return;
        }
        token = StreamSession.token(str(now, "host"));
        station = StreamSession.station(str(now, "host"));
        openToOthers = g.open;
        opennessUnknown = !g.here;
        currentDisc = g.disc;
        // the phones that scanned this device's code before the app closed still carry its number, and the room
        // won't tell the new run what they asked for: both come from the note
        RoomLink.keep(g.tvs);
        keptMarks = g.marks;
        writeNote(currentDisc); // it is this device's game now
        DebugLog.add(this, DebugLog.EVENT, "Native stream: went back into " + gameName + " (claimed " + g.claimedAt + ", started "
                + (g.here ? "on this device" : "elsewhere") + ")");
        // another device of mine showing it lets go (privately, to my own name's other connections: rule 11). Also
        // when this device's note says it started here: another device may have gone back into it since.
        try { Hangout.send("game-moved", new JSONObject().put("platform", session.platform).put("claimed_at", g.claimedAt), Hangout.me()); } catch (Exception ignored) { }
        work.postDelayed(heartbeat, 15_000);
        work.post(party::loadRoomContext);
        step(2, null);
        main.post(this::connect);
    }

    /** "Go back to that game": that game's own screen, which goes straight back in (EXTRA_REATTACH). */
    private void backToOther(Running g) {
        Store.Server s = store.active();
        if (s == null || g.romId <= 0) { leave(); return; }
        Intent other = Library.streamIntent(this, s, g.romId, apiOrigin).putExtra(EXTRA_REATTACH, g.claimedAt);
        partyGame = false;
        restarting = true;
        endSession(false, "Back to your other game"); // nothing is claimed on this screen: only the screen goes
        finish();
        startActivity(other);
    }

    /**
     * "Save and quit it": save and end the running game (StreamSession.end decides, rule 8), then the start
     * screen for this game, or for another game this game as Play was pressed. Not on this screen's session:
     * Back meanwhile only leaves, and the save goes on.
     */
    private void saveQuitRunning(Running g) {
        launch.step(0, null);
        launch.setSub("Saving your game first");
        final StreamSession s = new StreamSession(apiOrigin, g.romId > 0 ? g.romId : romId);
        s.platform = session.platform;
        s.container = g.container;
        s.claimedAt = g.claimedAt;
        s.autosaveSlot = session.autosaveSlot;
        if ((g.open || !g.here) && g.romId > 0) { // whoever joined it leaves at once (unknown elsewhere: told anyway)
            try { Hangout.sendEach("game-over", new JSONObject().put("rom_id", g.romId)); } catch (Exception ignored) { }
        }
        final String who = noteWho, server = serverId(), oldName = !g.name.isEmpty() ? g.name : g.same ? gameName : "";
        Lockout.ending(g.claimedAt, s.platform);
        new Thread(() -> {
            StreamSession.End e = null;
            try {
                e = s.end(true);
                if (!e.held && who != null && !who.isEmpty()) store.clearStreamClaim(server, who, g.claimedAt);
                if (e.over) Lockout.over(g.claimedAt, s.platform, oldName, System.currentTimeMillis());
            } finally { Lockout.ended(g.claimedAt); }
            if (e.over) { // another device of mine still showing it lets go at once, with no call to RomM (rule 11: privately, to my own name)
                try { Hangout.send("game-ended", new JSONObject().put("platform", s.platform).put("claimed_at", g.claimedAt), Hangout.me()); } catch (Exception ignored) { }
            }
            final StreamSession.End done = e;
            final int code = e.reply.code;
            DebugLog.add(this, done.saved ? DebugLog.EVENT : DebugLog.ERROR, "Native stream: saved and quit your running game ("
                    + (done.held ? (code == 404 ? "404, yet RomM's status doesn't call it over" : "no answer") + ": still running"
                    : done.saved ? "saved" : "not saved, " + code) + "; container "
                    + (g.container == null || g.container.isEmpty() ? "not known" : g.container) + ", claimed at " + g.claimedAt + ")");
            main.post(() -> {
                if (isFinishing() || ending) return; // Back meanwhile: it stays quit
                if (done.held) {
                    problem("Your game is still running", (code == 404 ? "The server couldn't find it to save it" : "The server didn't answer the save")
                            + ", so nothing was ended. Try again in a moment.", false);
                    return;
                }
                // over before this end reached it (RomM's status calls a 404 over): ended, and saved, already
                if (StreamSession.saveMayBeLost(true, done.saved, done.overBefore)) Toasts.show(getApplicationContext(), (done.reply.ok() ? "The emulator didn't confirm the save."
                        : "RomM couldn't save the game (" + code + ").") + " Your latest progress may not be stored.", Toasts.WARN, 5000);
                if (g.same) startAgain(null);
                else startAgain(new Intent(getIntent()));
            });
        }, "arcade-stream-end").start();
    }

    /** This game's screen again: the start screen (again null), or that intent. Main thread. */
    private void startAgain(Intent again) {
        if (again == null) {
            again = new Intent(getIntent()).putExtra(EXTRA_PICK, true);
            for (String x : new String[]{EXTRA_STATE, EXTRA_SAVE, EXTRA_FRESH, EXTRA_NEWEST, EXTRA_DISC, EXTRA_LET_IN}) again.removeExtra(x);
        }
        again.removeExtra(EXTRA_REATTACH);
        partyGame = false; // (the next screen is the party's game again when the intent says so)
        restarting = true;
        endSession(false, "Start again");
        finish();
        startActivity(again);
    }

    /** Lets go of a game gone back into without ending it (no call to RomM, which saves it after about 3 minutes
     *  if nobody comes back). Later endSession calls do nothing: ending is set. */
    private void detach(String why) {
        if (ending) return;
        ending = true;
        logSummary(why + ", left running");
        teardown();
    }

    /** This device's note of the game it claims (see Store.streamClaim). Any thread but the main one. */
    private void writeNote(int disc) {
        String at = session.claimedAt;
        if (at == null || guest()) return; // a guest claims nothing (and in by a link has no server)
        if (noteWho == null) noteWho = Presence.me(apiOrigin);
        if (noteWho.isEmpty()) return;
        try {
            org.json.JSONArray tvs = new org.json.JSONArray();
            for (int n : RoomLink.numbers()) tvs.put(n);
            JSONObject phones = party == null ? null : party.roomMarks();
            if (phones == null) phones = keptMarks;
            store.setStreamClaim(serverId(), noteWho, new JSONObject().put("romId", romId).put("romName", gameName)
                    .put("platform", session.platform).put("container", session.container == null ? "" : session.container)
                    .put("claimedAt", at).put("save", session.startSave).put("open", openToOthers).put("disc", disc).put("pid", android.os.Process.myPid())
                    .put("tvs", tvs).put("phones", phones == null ? new JSONObject() : phones));
        } catch (Exception ignored) { }
    }

    /** Going back in: what the phones had said in this game's room (from its claim note), for the new room link. */
    volatile JSONObject keptMarks;

    /** A phone in the room said what it wants, or left: the claim note keeps it (any thread). */
    void noteChanged() { work.post(() -> { if (!ending) writeNote(currentDisc); }); }

    private void clearNote(String claimedAt) {
        String who = noteWho;
        if (who != null && !who.isEmpty()) store.clearStreamClaim(serverId(), who, claimedAt);
    }

    private static String lower(String when) {
        return when == null || when.isEmpty() ? "" : Character.toLowerCase(when.charAt(0)) + when.substring(1);
    }

    /** The most save archives the start screen reads for its in-game save card, newest first, stopping at the first save (cards are kept). */
    private static final int START_READ = 12;

    /**
     * The in-game save filed at the same quit as this state (RomM writes the state, then the save archive a few
     * seconds later). Without it RomM restores the NEWEST in-game save, and a state older than that save leaves
     * the game with a stale picture of its memory card: GameCube games (Pikmin 2) then hang on their next save.
     */
    private Integer pairedSave(int stateId) {
        JSONObject sv = SaveArchives.pairedWith(session.state(stateId), session.savesList());
        return sv == null ? null : sv.optInt("id");
    }

    /**
     * GameCube and other consoles without a save picker: RomM boots a state with the NEWEST save archive, and it
     * files one on every quit (also "Quit without saving"). A state then runs with a memory card from later on,
     * and the game freezes on its next card read or write (Pikmin 2, 2026-12-03). So the archive filed with this
     * state is made the one RomM restores (makeRestored). Upstream: romm#5847.
     */
    private boolean cardForState(int stateId) {
        org.json.JSONArray saves = session.savesList();
        JSONObject paired = SaveArchives.pairedWith(session.state(stateId), saves);
        if (paired == null) return false;
        return makeRestored(paired, saves, "state " + stateId, "Getting the memory card that goes with this save state");
    }

    /**
     * Starts with one in-game save picked on the game page or the start screen. With a save picker RomM boots it
     * itself (save_id); elsewhere (GameCube, Wii U) the game starts fresh with that save made the one RomM restores.
     */
    private void startWithSave(int saveId) {
        if (ending) return; // Back already: nothing is rewritten or claimed
        if (session.savePicker) { claim(null, saveId, null); return; }
        org.json.JSONArray saves = session.savesList();
        JSONObject sv = SaveArchives.byId(saves, saveId);
        // (only an archive can be made the one RomM restores; such a console never boots a bare save)
        if (sv != null && SaveArchives.isArchive(sv) && !cardAnyway && makeRestored(sv, saves, "in-game save " + saveId, "Getting your in-game save ready")) {
            cardRefused(() -> claim(null, null, null));
            return;
        }
        claim(null, null, null);
    }

    /**
     * RomM restores the archive written last (updated_at). Writing this one back onto itself (same bytes) makes it
     * that one; skipped when it already is, or when the one RomM would restore holds the same game save files.
     * True when RomM refused it (401 / 403: a sign-in without the right to write saves, e.g. a code sign-in made
     * before 0.26.7 asked for it): the game would start with a newer memory card, so the player is asked first.
     */
    private boolean makeRestored(JSONObject want, org.json.JSONArray saves, String why, String sub) {
        int pid = want.optInt("id");
        JSONObject now = SaveArchives.restored(saves, str(want, "emulator"));
        if (now == null || now.optInt("id") == pid) return false;
        if (SaveArchives.sameCard(apiOrigin, want, now)) return false;
        main.post(() -> { if (launch != null) launch.setSub(sub); });
        long t0 = android.os.SystemClock.elapsedRealtime();
        RommApi.Reply r = session.rewriteSave(pid, str(want, "file_name"), new java.io.File(getCacheDir(), "card-" + pid + ".zip"));
        DebugLog.add(this, r.ok() ? DebugLog.EVENT : DebugLog.ERROR, "Native stream: " + why + ": made in-game save " + pid
                + " the one RomM restores (was " + now.optInt("id") + ") -> " + r.code
                + " in " + (android.os.SystemClock.elapsedRealtime() - t0) + " ms");
        return r.code == 401 || r.code == 403;
    }

    /**
     * RomM refused to make the save's own memory card the one it restores. Asked before anything is claimed, so no
     * console is held while this is up. Start anyway goes on (work thread) as before; Sign in again leaves first.
     */
    private void cardRefused(final Runnable go) {
        main.post(() -> {
            if (isFinishing() || ending) return;
            if (launch != null) launch.asking();
            Ui.dialog(this, "Sign in again to use this save")
                    .setMessage("RomM didn't let your sign-in here set the memory card that goes with this save. The game "
                            + "would start with a newer card and may freeze when it saves.")
                    .setDisc(Dlg.DISC_WARN)
                    .setPositiveButton("Sign in again", (d, w) -> {
                        Dlg q = Party.askFirst(this, "Signing in again", "sign in", () -> {
                            leave(); // nothing claimed yet: nothing to free
                            startActivity(new Intent(this, SignInActivity.class).putExtra(SignInActivity.EXTRA_BACK, "Not now"));
                        });
                        // stayed in the party: this question again (once left, cardRefused does nothing)
                        if (q != null) q.setOnDismissListener(x -> cardRefused(go));
                    })
                    .setNeutralButton("Start anyway", (d, w) -> {
                        if (ending) return;
                        cardAnyway = true;
                        DebugLog.add(this, DebugLog.EVENT, "Native stream: started anyway with the memory card RomM restores");
                        work.post(go);
                    })
                    .setNegativeButton("Back", (d, w) -> leave())
                    .setOnCancelListener(d -> leave())
                    .setPrimaryFirst(true)
                    .show();
        });
    }

    /**
     * Under the start's steps once one has run long (Launch.LONG_WAIT, LAST_WAIT). Only what the app knows: it is still waiting
     * for the server, and the consoles whose starts are known to be long (the seats' Switch, Wii U, PS2 and PS3
     * emulators) say so. Never a cause it can't see.
     */
    private String longWaitText() {
        String slug = session == null || session.platform == null ? "" : session.platform;
        boolean slow = slug.equals("switch") || slug.equals("wiiu") || slug.equals("ps2") || slug.equals("ps3");
        String games = platformName.isEmpty() ? "Games on this console" : platformName + " games";
        return "Still waiting for " + serverName + ". "
                + (slow ? games + " can take a minute or more to start." : "Some games take longer to start.");
    }

    private void claim(final Integer stateId, Integer pickedSave, String cardImport) {
        if (ending) return; // Back in the first seconds: the console is never asked for
        step(0, null);
        openToOthers = getIntent().getBooleanExtra(EXTRA_OPEN, false)
                || (store.playWithOthers() && !getIntent().getBooleanExtra(EXTRA_CLOSED, false));
        // only where RomM lets a game boot from a chosen save: elsewhere (GameCube) it refuses save_id with a 400
        if (stateId != null && pickedSave == null && session.savePicker) {
            pickedSave = pairedSave(stateId);
            if (pickedSave != null) DebugLog.add(this, DebugLog.EVENT, "Native stream: state " + stateId + " starts with the in-game save " + pickedSave + " from the same quit");
        }
        if (stateId != null && pickedSave == null && !session.savePicker && !cardAnyway && cardForState(stateId)) {
            cardRefused(() -> claim(stateId, null, cardImport)); // asked before the claim: no console held meanwhile
            return;
        }
        final Integer saveId = pickedSave;
        if (ending) return; // (Back while the memory card was being made ready)
        settle(); // a game this app just ended on this console: until its seat has let it go
        if (ending) return;
        // a multi-disc game: the disc picked for this start, or the disc this save state was made on
        session.startDisc = stateId == null ? pickedDisc : discOfState(stateId);
        // from here the app waits on the server (not before: a question above waits on the player)
        final String longWait = longWaitText();
        main.post(() -> { if (launch != null) launch.longWait(longWait); });
        RommApi.Reply first;
        do {
            first = session.claim(stateId, saveId, cardImport, openToOthers);
            if (first.code == 400 && session.startDisc > 0 && first.body != null && first.body.contains("disc")) {
                // "File is not a disc of this ROM": the game's files changed since the disc was picked or remembered
                DebugLog.add(this, DebugLog.EVENT, "Native stream: RomM refused disc file " + session.startDisc + ", starting without one");
                session.startDisc = 0;
                first = session.claim(stateId, saveId, cardImport, openToOthers);
            }
            if (first.code == 400 && saveId != null && stateId != null) {
                // "This emulator always restores the newest save": start from the state alone, as before 0.24.4
                DebugLog.add(this, DebugLog.EVENT, "Native stream: RomM refused the in-game save with the state (" + first.code + "), starting from the state alone");
                first = session.claim(stateId, null, cardImport, openToOthers);
            }
        } while (first.code == 409 && waitFreeing(first)); // the console still letting a game go: claimed again
        final RommApi.Reply r = first;
        if (r.code == 409) {
            if (ending) return; // Back while it waited: nothing was claimed
            JSONObject b = r.json();
            JSONObject d = b.optJSONObject("detail") != null ? b.optJSONObject("detail") : b;
            String other = str(d, "rom_name"), heldAt = str(d, "claimed_at"), why = str(d, "message");
            // (said once: while waiting for a free spot the same answer comes every few seconds)
            if (!spotWaiting) DebugLog.add(this, DebugLog.EVENT, "Native stream: console busy (409): " + why + (other.isEmpty() ? "" : " (" + other + ")"));
            if (!d.optBoolean("draining") && !heldAt.isEmpty()) {
                if (Lockout.isEnding(heldAt)) { stillSaving(); return; } // a game of ours being saved and quit right now: not one to offer back
                // only a game RomM's status calls ours is offered back (never another player's, admin or not).
                // (Known limit: your own game of another console holding the only free seat isn't recognised.)
                StreamSession.Own own = session.ownSession(session.platform, heldAt);
                if (own.state == Lockout.MINE) {
                    JSONObject note = noteWho == null || noteWho.isEmpty() ? null : store.streamClaim(serverId(), noteWho);
                    showRunningSoon(running(heldAt, other, note));
                    return;
                }
                if (own.state == Lockout.STARTING) { stillStarting(); return; } // ours, its room not ready yet
            }
            if (!d.optBoolean("draining") && heldAt.isEmpty() && why.startsWith("You already have")) { // two of our claims at once
                stillStarting();
                return;
            }
            // someone else's game holds every console that runs this one: said without who or what (their business)
            final boolean draining = d.optBoolean("draining");
            // (no memory-card answer carried along: the spot that frees up may hold another card, asked about then.
            // Each look is a claim of its own: its own wait for a console that is still letting a game go)
            final Runnable again = () -> { freeingSince = 0; claim(stateId, saveId, null); };
            main.post(() -> noSpot(draining, again));
            return;
        }
        if (r.code == 428) { // RomM found a memory card on the console: keep it or start with a fresh one
            main.post(() -> {
                if (isFinishing() || ending) return;
                launch.asking();
                Ui.dialog(this, "A memory card is already in this console")
                        .setMessage("It belongs to an earlier session of another game. Import it into your library, "
                                + "or erase it and start with yours.")
                        .setDisc(Dlg.DISC_WARN)
                        .setPositiveButton("Import it", (d, w) -> { launch.step(0, null); work.post(() -> claim(stateId, saveId, "adopt")); })
                        .setNeutralButton("Erase it", (d, w) -> { launch.step(0, null); work.post(() -> claim(stateId, saveId, "discard")); })
                        .setDanger(android.content.DialogInterface.BUTTON_NEUTRAL)
                        .setNegativeButton("Back", (d, w) -> leave())
                        .setOnCancelListener(d -> leave())
                        .setPrimaryFirst(true)
                        .show();
            });
            return;
        }
        if (r.csrf()) { // refused at RomM's CSRF check: no token went, and the website sign-in's CSRF cookie here
            // didn't do even after RommApi mended it and asked again once
            main.post(() -> fail("RomM didn't accept the start", "The sign-in on " + Device.here(this)
                    + " is incomplete. Sign in again (Settings › Server & sign-in), then try again."));
            return;
        }
        if (r.forbidden()) { // signed in, but this account (or this sign-in's scopes) may not stream
            final String said = shortBody(RommApi.str(r.json(), "detail", r.body)).replaceAll("[.\\s]+$", "");
            main.post(() -> fail("RomM didn't let you start this game", (said.isEmpty() ? "" : "RomM said \"" + said + "\". ")
                    + "Sign in again (Settings › Server & sign-in), or ask whoever runs your RomM."));
            return;
        }
        if (r.signedOut()) {
            main.post(() -> fail("Signed out of RomM", "Sign in again (Settings › Server & sign-in), then try again."));
            return;
        }
        if (r.code == 0) { main.post(this::unreachable); return; } // no answer at all: this device is offline, or the server is
        if (!r.ok()) {
            main.post(() -> fail("The game didn't start", "RomM couldn't start the game (" + r.code + " " + shortBody(r.body) + ")."));
            return;
        }
        if (ending) { session.release(); return; } // Back while the claim was on its way: free the console
        if (spotStopped) { // the waiting was stopped while this look was on its way: nobody asked for the spot any more
            session.release();
            DebugLog.add(this, DebugLog.EVENT, "Native stream: a spot came free after the waiting was stopped, given back");
            return;
        }
        if (spotWaiting) { // waited for a free spot, and here it is: the loading page again, the start goes on
            spotWaiting = false;
            DebugLog.add(this, DebugLog.EVENT, "Native stream: a spot is free after " + (android.os.SystemClock.elapsedRealtime() - spotWaitFrom) / 1000 + " s of waiting");
            main.post(() -> {
                if (isFinishing() || ending) return;
                launch.step(0, null);
                UiSounds.popup(this, true);
                Overlays.notice(this, root, "A spot is free: starting " + (gameName.isEmpty() ? "your game" : gameName));
            });
        }
        DebugLog.add(this, DebugLog.EVENT, "Native stream: claimed " + session.platform + " (" + session.label + ") for " + gameName
                + " in container " + session.container + " at " + session.claimedAt
                + (session.startDisc > 0 ? " on disc " + discNumber(session.startDisc) : "")
                + (freeingSince > 0 ? ", after " + (System.currentTimeMillis() - freeingSince) / 1000 + " s waiting for the console to free up" : ""));
        // the game is on that disc from now on; any start that names no disc puts it back on its first
        if (session.startDisc > 0) currentDisc = Math.max(1, discNumber(session.startDisc));
        if (session.startDisc == 0) store.setStreamDisc(serverId(), noteWho, romId, 0, 0);
        else if (stateId == null) store.setStreamDisc(serverId(), noteWho, romId, session.startDisc, StreamScreens.isoTime(session.claimedAt));
        RoomLink.keep(null); // a game of this run: its phones scan this run's number
        keptMarks = null;
        writeNote(currentDisc); // until it ends cleanly: a note still here later means the app closed during it
        step(1, "Usually about 20 seconds");
        long until = System.currentTimeMillis() + 120_000;
        // the claim goes stale without heartbeats (status doesn't count): one every 15 s while the room starts too.
        // Its answer is not read here (it may not say "active" yet); the status below decides.
        long nextBeat = System.currentTimeMillis() + 15_000;
        boolean beatFailLogged = false;
        while (!ending && System.currentTimeMillis() < until) {
            if (System.currentTimeMillis() >= nextBeat) {
                nextBeat += 15_000;
                if (session.heartbeat() == null && !beatFailLogged) {
                    beatFailLogged = true;
                    DebugLog.add(this, DebugLog.NETWORK, "Native stream: a heartbeat while " + gameName + " starts failed (no answer or refused)");
                }
                if (ending) break;
            }
            RommApi.Reply sr = session.statusReply();
            if (sr.code == 404) { if (!claimOnceMore("404", stateId, saveId, cardImport)) notStarted("404"); return; } // no game of ours with this claim any more: it's over
            JSONObject s = sr.ok() ? sr.json() : null; // no answer or a server error: keep waiting
            if (s != null) {
                String host = str(s, "host"); // JSON null while the room is still starting
                String t = StreamSession.token(host);
                if (t != null && "active".equals(str(s, "status"))) { token = t; station = StreamSession.station(host); break; }
                if (s.has("termination") && !s.isNull("termination")) {
                    main.post(() -> fail("The game didn't start", endedText(s.optJSONObject("termination"),
                            "The server stopped the game before it started.")));
                    return;
                }
                if ("ended".equals(str(s, "status"))) { if (!claimOnceMore("ended", stateId, saveId, cardImport)) notStarted("ended"); return; }
                String phase = str(s, "extraction_phase").toLowerCase(java.util.Locale.ROOT);
                step(1, phase.isEmpty() ? "Usually about 20 seconds"
                        : phase.contains("pkg") || phase.contains("install") ? "Installing the game files…" : "Unpacking the game…");
            }
            try { Thread.sleep(500); } catch (InterruptedException e) { return; }
        }
        if (ending) return;
        if (token == null) { main.post(() -> fail("The game didn't start", "The game didn't start in time.")); return; }
        work.postDelayed(heartbeat, 15_000);
        work.post(party::loadRoomContext);
        step(2, null);
        main.post(this::connect);
    }

    /** This screen has waited for the console's last game to close (once per screen). Work thread. */
    private boolean settled;

    /**
     * This app ended a game on this console under 30 s ago (save and quit, a release, Try again, Others can join):
     * RomM answered that end before its seat had quite let the game go. So before the claim, RomM's status for that
     * game is asked once a second, up to 20 s, until it calls it over, then 2 s more for the seat. "Closing <game>"
     * beside the first step meanwhile. Nothing is claimed while it waits; Back leaves at once. Work thread.
     */
    private void settle() {
        if (settled) return;
        settled = true;
        Lockout.Over last = Lockout.recent(session.platform, System.currentTimeMillis(), 30_000);
        if (last == null) return;
        stepWaits(0, "Closing " + (last.name.isEmpty() ? "your last game" : last.name));
        long t0 = System.currentTimeMillis();
        boolean over = false;
        while (!ending && System.currentTimeMillis() - t0 < 20_000) {
            if (session.ownSession(last.platform, last.claimedAt).state == Lockout.ENDED) { over = true; break; }
            try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
        }
        if (ending) return;
        DebugLog.add(this, over ? DebugLog.EVENT : DebugLog.ERROR, "Native stream: " + (last.name.isEmpty() ? "the last game" : last.name)
                + " (claimed " + last.claimedAt + ") " + (over ? "was over on the server after " : "still wasn't over on the server after ")
                + (System.currentTimeMillis() - t0) / 1000 + " s; claiming in 2 s");
        try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
        step(0, "");
    }

    /** This screen already claimed once more after RomM gave up on a launch (Lockout.claimOnceMore). Work thread. */
    private boolean claimedOnceMore;

    /**
     * RomM gave up on the launch (how: "ended" or "404") within a minute of this app ending a game on this console:
     * the seat was likely still closing that one. RomM has let the console go already, so this holds nothing: after
     * 5 s the game is claimed once more, the steps staying up. False: answer it as before (notStarted). Work thread.
     */
    private boolean claimOnceMore(String how, Integer stateId, Integer saveId, String cardImport) {
        Lockout.Over last = Lockout.recent(session.platform, System.currentTimeMillis(), Lockout.ABORT_AFTER_END_MS);
        if (ending || !Lockout.claimOnceMore(claimedOnceMore, last, false)) return false;
        JSONObject rom = session.rom(); // RomM may have noticed the file is gone by now: then that is the answer
        if (!Lockout.claimOnceMore(claimedOnceMore, last, rom != null && rom.optBoolean("missing_from_fs"))) return false;
        claimedOnceMore = true;
        DebugLog.add(this, DebugLog.EVENT, "Native stream: RomM gave up on starting " + gameName + " (session " + how + ") "
                + (System.currentTimeMillis() - last.at) / 1000 + " s after " + (last.name.isEmpty() ? "the last game" : last.name)
                + " ended on " + session.platform + ": claiming once more in 5 s");
        clearNote(session.claimedAt); // RomM ended that claim: nothing of it is left to end
        session.claimedAt = null;
        session.container = null;
        step(1, "Trying once more");
        try { Thread.sleep(5000); } catch (InterruptedException e) { return true; }
        freeingSince = 0; // a new claim: its own 45 s to wait out the console letting the aborted launch go
        if (!ending) claim(stateId, saveId, cardImport);
        return true;
    }

    /** When this claim first found the console still letting a game go (0: it didn't; a claim once more starts again). Work thread. */
    private long freeingSince;

    /**
     * A 409 that only says the console is still letting a game go (Lockout.transitional: RomM says its seat is
     * draining, or the game it names is one this run just ended, or one of yours RomM's status already calls over):
     * says so beside the first step, waits 3 s and has the claim made again, for up to 45 s; then the 409 is
     * answered as before. A 409 claims nothing, so the wait holds nothing, and Back leaves at once. True: claim
     * again. Work thread.
     */
    private boolean waitFreeing(RommApi.Reply r) {
        JSONObject b = r.json();
        JSONObject d = b.optJSONObject("detail") != null ? b.optJSONObject("detail") : b;
        String heldAt = str(d, "claimed_at");
        boolean draining = d.optBoolean("draining");
        // (a game of ours still being saved and quit is the claim's own case: "still saving")
        if (ending || !draining && !heldAt.isEmpty() && Lockout.isEnding(heldAt)) return false;
        int own = draining || heldAt.isEmpty() ? Lockout.NO_ANSWER : session.ownSession(session.platform, heldAt).state;
        long now = System.currentTimeMillis();
        boolean freeing = Lockout.transitional(draining, heldAt, own, str(d, "message").startsWith("You already have"),
                Lockout.endedRecently(heldAt, now, Lockout.KEPT_MS));
        if (!freeing) {
            if (freeingSince > 0) DebugLog.add(this, DebugLog.EVENT, "Native stream: after " + (now - freeingSince) / 1000
                    + " s the console is held by a game still running (409: " + str(d, "message") + ")");
            return false;
        }
        if (freeingSince == 0) {
            freeingSince = now;
            DebugLog.add(this, DebugLog.EVENT, "Native stream: the console is still letting "
                    + (draining ? "its last game go (409, draining)" : "your game claimed at " + heldAt + " go (409: " + str(d, "message") + ")")
                    + "; claiming again every 3 s for up to 45 s");
        } else if (now - freeingSince >= 45_000) {
            DebugLog.add(this, DebugLog.ERROR, "Native stream: the console still wasn't free after 45 s");
            return false;
        }
        stepWaits(0, "Waiting for the console to free up");
        try { Thread.sleep(3000); } catch (InterruptedException e) { return false; }
        return !ending;
    }

    /**
     * RomM gave up on the launch and let the console go (status "ended", or a 404: no game of ours with this claim).
     * Its reason only goes out on the socket: e.g. the seat refused a file missing from the library folder, or the
     * stream server still ran an earlier game that never shut down. Work thread.
     */
    private void notStarted(String how) {
        JSONObject again = session.rom(); // RomM may have noticed the file is gone by now
        boolean missing = again != null && again.optBoolean("missing_from_fs");
        DebugLog.add(this, DebugLog.ERROR, "Native stream: RomM couldn't start " + gameName + " on " + session.platform
                + " (session " + how + " before the game ran" + (missing ? "; its file is missing from the library" : "") + ")");
        main.post(() -> {
            if (missing) fail("The game file is missing", missingText());
            else fail("The game didn't start", "The server couldn't start " + gameName + " on the "
                    + (platformName.isEmpty() ? "console" : platformName) + ". Its file may be missing from the library, "
                    + "or the console is still busy. Try again in a moment.");
        });
    }

    private String missingText() {
        return gameName + " is listed on " + serverName + ", but its file isn't in the library folder any more. "
                + "Put the file back, or rescan the library in RomM.";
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
        final StationApi.Seat seat = StationApi.seat(streamOrigin, station, inv == null ? "" : inv);
        final int code = seat.code;
        final String t = seat.userToken;
        if (t.isEmpty()) {
            final String why = code == 0 ? "Yosemite Arcade couldn't reach your friend's server. Check the link and " + Device.here(this) + "'s internet."
                    : code == 409 ? "Your friend's game isn't running any more. Ask them to start it and send a new link."
                    : code == 401 ? "This invite link doesn't work any more. Ask your friend for a new one."
                    : code == 429 ? "Your friend's game is full."
                    : "Your friend's server said no (" + code + ").";
            DebugLog.add(this, DebugLog.ERROR, "Join a friend's game: " + code + " from " + u.getHost());
            main.post(() -> fail("Couldn't join", why));
            return;
        }
        joined = true;
        token = t;
        roomUserToken = t;
        gameName = seat.gameName;
        session.emulator = seat.emulator;
        final String host = seat.controllerName;
        inviteHost = host;
        invitePublicId = seat.userPublicId;
        inviteName = guestName();
        final boolean watching = "readonly".equals(seat.userPermission);
        inviteWatching = watching;
        DebugLog.add(this, DebugLog.EVENT, "Join a friend's game: seated in " + gameName + " (" + host + "'s game"
                + (watching ? ", watching" : "") + "), named " + (inviteName.isEmpty() ? "by the stream server (we have no name)" : inviteName));
        main.post(() -> {
            launch.setGame(gameName.isEmpty() ? "Your friend's game" : gameName, host + "'s game",
                    watching ? "Watching" : "Playing as a guest", null);
            if (!host.isEmpty()) launch.rename(1, "Taking a seat in " + host + "'s game");
            launch.setCover(null, ""); // a friend's server: no box art to ask for, the stand-in with the game's name
        });
        work.post(party::loadRoomContext);
        step(2, null);
        main.post(this::connect);
    }

    /**
     * The name a guest in by an invite link says in the friend's room: the one we are signed in with on our own server
     * (the hangout's, else RomM's, asked now when nothing asked it yet: the app started cold into the link), "" with
     * none. Work thread.
     */
    private String guestName() {
        String n = Hangout.me();
        if (n == null || n.trim().isEmpty()) n = Presence.knownMe();
        if (n == null || n.trim().isEmpty()) {
            Store.Server s = store.active();
            String b = s == null ? null : Library.base(s);
            n = b == null ? "" : Presence.me(b);
        }
        return n == null ? "" : n.trim();
    }

    /** Someone else's game (RomM Join): RomM gives us the room; we connect as another player. */
    private void joinGame(String joinPlatform, String joinContainer, String title) {
        step(0, null);
        RommApi.Reply r = session.join(joinPlatform, joinContainer);
        // the party's game (or a host who just let us in) may still be getting ready to take players: a few tries
        for (int i = 0; i < 4 && !r.ok() && r.code != 0 && !r.csrf() && (partyGame || i < 1) && !ending; i++) {
            try { Thread.sleep(3000); } catch (InterruptedException e) { break; }
            r = session.join(joinPlatform, joinContainer);
        }
        final RommApi.Reply rr = r;
        String host = r.ok() ? str(r.json(), "host") : "";
        String t = StreamSession.token(host);
        if (t == null) {
            main.post(() -> fail("Couldn't join", rr.code == 0 ? "Yosemite Arcade couldn't reach your server."
                    : rr.csrf() ? "The sign-in on " + Device.here(this) + " is incomplete. Sign in again (Settings › Server & sign-in), then try again."
                    : "That game is no longer open to other players (" + rr.code + ")."));
            return;
        }
        joined = true;
        token = t;
        station = StreamSession.station(host);
        DebugLog.add(this, DebugLog.EVENT, "Native stream: joined (" + title + ")");
        // into the stream's room too: that's where the host sees us and hands us a player seat (without it we
        // only watched), and where chat, voices and cameras are
        work.post(party::loadRoomContext);
        step(2, null);
        main.post(this::connect);
    }

    /** AUTH_SUCCESS / ROLE_UPDATE {role, slot}: which gamepad slots this connection may drive. */
    private void seats(String json) {
        // the seat is this connection's: a message from one a reconnect replaced (before or while it is posted) is
        // not given to the next one's input (SP-D7, rule 10)
        final SelkiesSocket from = socket;
        if (from == null || !from.speaking()) return;
        answered = from; // extra seats may connect now (ExtraSeat.Owner.hostAnswered)
        try {
            JSONObject o = new JSONObject(json);
            int[] allowed;
            // The host is unrestricted only when the server gives it no slot; since the Dec 2026 stream server it
            // holds one slot like everyone else and other indexes are refused ("DENIED gamepad input"). There a host
            // with no slot gave its own to a guest (a phone took player 1): it holds none, and players
            // here get seats of their own (extra seats) instead of driving the guest's.
            boolean host = "controller".equals(o.optString("role"));
            if (host && (o.isNull("slot") || !o.has("slot"))) allowed = store.hostHoldsSlot(serverId()) ? new int[0] : null;
            else {
                if (host) store.setHostHoldsSlot(serverId());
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
                if (in == null || socket != from) return;
                in.setAllowed(a);
                in.onPadsChanged(pads);
                if (a != null) {
                    String which = a.length == 0 ? "watching (no player seat yet)" : "player " + (a[0] + 1);
                    DebugLog.add(this, DebugLog.EVENT, "Native stream: our seat: " + which);
                    if (inviteMode) seatNotice(a.length == 0 ? 0 : a[0] + 1);
                }
            });
        } catch (Exception e) {
            main.post(() -> unrestricted("its seat message couldn't be read"));
        }
    }

    static final String WATCHING_NOTE = "You're watching. The host can give you a player seat.";
    /** How long a guest without a seat waits before it is told it watches: the host's app seats it within seconds. */
    static final long SEAT_WAIT_MS = 12_000;
    private String saidSeat;         // the seat an invite guest was last told
    private final Runnable sayWatching = () -> { if (!ending) sayNotice(WATCHING_NOTE); };

    /**
     * An invite guest's seat in words (seat 0: none). Every connect and reconnect starts without one and the host's app
     * seats the guest a few seconds later, so "watching" waits SEAT_WAIT_MS for that seat (at once for a watcher's
     * link, where none comes), and a seat already said isn't said again. Main thread.
     */
    private void seatNotice(int seat) {
        main.removeCallbacks(sayWatching);
        if (seat > 0) sayNotice("You're player " + seat);
        else if (inviteWatching) sayNotice(WATCHING_NOTE);
        else main.postDelayed(sayWatching, SEAT_WAIT_MS);
    }

    private void sayNotice(String seat) {
        if (seat.equals(saidSeat)) return;
        saidSeat = seat;
        // a phone's strip queues it: only the newest seat is said
        if (notes != null) notes.notice(seat, 3000, "seat");
        else Overlays.notice(this, root, seat);
    }

    /**
     * The host's fallback when the stream server names no seat (a bare AUTH_SUCCESS, an unreadable one, or none 3 s
     * after connecting): every index is ours, as before seats existed, so the pads never sit dead. A guest keeps
     * waiting: without a seat it only watches. Main thread.
     */
    private void unrestricted(String why) {
        StreamInput in = input;
        if (in == null || in.seated() || guest() || ending) return;
        DebugLog.add(this, DebugLog.EVENT, "Native stream: the stream server " + why + ", pads go on every index");
        in.setAllowed(null);
        in.onPadsChanged(pads);
    }

    private final Runnable seatFallback = () -> unrestricted("named no seat 3 s after connecting");

    /** "An administrator (admin) ended your streaming session. Reason: …" from RomM's termination. */
    private static String endedText(JSONObject t, String fallback) {
        if (t == null) return fallback;
        String by = str(t, "ended_by"), why = str(t, "reason");
        String m = by.isEmpty() ? fallback : "An administrator (" + by + ") ended your streaming session.";
        return why.isEmpty() ? m : m + " Reason: " + why;
    }

    volatile boolean openToOthers; // this game was started with joining on

    // ---- other Yosemite Arcade devices on the server (the hangout): "can I join?", messages, the party ------------

    boolean partyGame;                                  // the party's game (Party): started for it, or joined from it
 private boolean stopped;                            // off screen (Home, another app)
    private boolean restarting;                         // finishing to start this same game again (Try again, open / close it)
    private final java.util.List<String> asking = new java.util.ArrayList<>(); // asked to join, not answered yet

    private final Hangout.Listener hang = (type, from, m) -> {
        // a phone's player stepped away: it waits for them (an ask to join becomes a notification with Allow / Not now)
        // (a game gone on to another of my devices lets go here too, or the end of the wait would end it there)
        if (awayAt != 0 && !"game-over".equals(type) && !"ask".equals(type) && !"game-moved".equals(type) && !"game-ended".equals(type)) return false;
        String who = from.isEmpty() ? "Someone" : from;
        switch (type) {
            case "ask":
                // not ours to open (or another game: one of my other devices runs the one asked for): they hear "not
                // now", unless that other device is in the hangout to answer itself (Hangout.deliver)
                if (guest() || !phase().inGame() || m.optInt("rom_id") != romId) return false;
                if (opennessUnknown) { // gone back into a game another device started: its joining can't be changed here
                    answer(from, false, "can't open this game to others right now");
                    DebugLog.add(this, DebugLog.EVENT, who + " asks to join (started on another device)");
                    Overlays.notice(this, root, who + " asks to join  ·  started on another device: Others can join can't be changed here");
                    return true;
                }
                if (!openToOthers && !session.liveStates) { // opening a running game = save state, quit, start from it: not on this console
                    answer(from, false, "can't open this game to others while it runs");
                    DebugLog.add(this, DebugLog.EVENT, who + " asks to join (this console can't open a running game)");
                    Overlays.notice(this, root, who + " asks to join  ·  this console can't open a running game. Start it with Others can join on.");
                    return true;
                }
                if (!asking.contains(from)) asking.add(from);
                DebugLog.add(this, DebugLog.EVENT, who + " asks to join");
                if (awayAt != 0) { // (a phone, the game waiting for its player): Android's notification asks them
                    Notify.askToJoin(this, from, gameName, openToOthers, this.party.roomHasOthers()); // (this.: declared below)
                    return true;
                }
                // (an ask can reach an open game: the asker's list of joinable games lags behind its start)
                card("ASK TO JOIN", who, who + " asks to join", openToOthers ? "Others can join your game" : "Your game is closed to others",
                        "Open the game menu to let them in", 12_000);
                return true;
            case "msg":
                lastFrom = from;
                lastText = m.optString("text");
                this.talk.add(new String[]{from, this.lastText});
                unread = true;
                this.unreadFrom = true;
                if (this.notes != null) this.notes.message(who, this.lastText); // (a phone: the strip; the bar's chat answers)
                else PlayingWatch.gameCard(this, "MESSAGE", who, who, Messages.shown(this.lastText), "Open the game menu to reply",
                        10_000 + 50L * Math.max(0, this.lastText.length() - 60)); // (long enough to read it all)
                if (panel != null && panel.top() == null) { // the menu is open: the Party tab shows it, or gets a dot
                    if (this.menuTab == 1) { fillMenu(panel); panel.ready(); } else panel.dot(true);
                }
                return true;
            case "answer":
                Overlays.notice(this, root, who + (m.optBoolean("ok") ? " said yes" : " " + m.optString("text", "can't let you in right now")));
                return true;
            case "invite":
                card("INVITE", who, who + " invites you", m.optString("rom_name", "A game"), "It waits for you after this game", 10_000);
                return false; // the card comes up again on the next of our screens
            case "party-invite":
                card("PARTY", who, who + " invites you to a party", "", "It waits for you after this game", 10_000);
                return false;
            case "game-over": // the host of the game we joined ended it: leave now instead of trying to reconnect
                if (!guest() || ending || m.optInt("rom_id") != romId
                        || !from.equalsIgnoreCase(getIntent().getStringExtra(EXTRA_JOIN_HOST))) return false;
                hostGameOver("its word in the hangout", m.optJSONObject("word"), true); // (its party, as the room's frame says it)
                return true;
            case "game-moved": // I went back into this game on another of my devices: let go of it, without ending it
                if (ending || !Lockout.aboutMyGame(guest(), session.claimedAt, m.optString("claimed_at"), from, Hangout.me())) return false;
                DebugLog.add(this, DebugLog.EVENT, "Native stream: the game moved to another of your devices"
                        + (awayAt != 0 ? " (while it waited here)" : ""));
                stopWaiting(); // (away: no save and quit at the end of the wait, the game keeper lets go)
                if (Device.touch(this)) PartyService.dropGame(this);
                // this device is out of the game (the party's voice call comes back here); Party.game stays while it
                // runs on my other device, and goes when that one ends it (Party.message, "game-over")
                if (partyGame && Party.hosting) Party.leftGame();
                partyGame = false; // never Party.ended(): the party's members stay in the game
                clearNote(session.claimedAt);
                closeMenu();
                dismissLost();
                dismissIdle();
                detach("Moved to another device");
                Toasts.show(getApplicationContext(), "Your game moved to another device", Toasts.INFO, 4000);
                finish();
                return true;
            case "game-ended": // I saved and quit this game from another of my devices: it is over, nothing is left to end here
                if (!Lockout.aboutMyGame(guest(), session.claimedAt, m.optString("claimed_at"), from, Hangout.me())) return false;
                // this screen ending the game itself hears nothing more; one that found it over first (a heartbeat or a
                // drop, ownGameOver, even its "Session ended" already up) says now what really happened
                if (isFinishing() || !this.gameEnd.savedOnAnother(Lockout.heedEnded(ending, serverEnded))) return false; // (this.: declared below)
                Runnable later = this.overLater;
                if (later != null) { main.removeCallbacks(later); this.overLater = null; }
                DebugLog.add(this, DebugLog.EVENT, "Native stream: your game was saved and quit on another of your devices"
                        + (awayAt != 0 ? " (while it waited here)" : ""));
                serverEnded = true; // no heartbeat, save or release goes to RomM for it any more (endSession)
                clearNote(session.claimedAt);
                closeMenu();
                dismissLost();
                dismissIdle();
                if (awayAt != 0) PartyService.gameEnded(this, "Your game was saved and quit on another device");
                PlayedWith.Card card = hostCard(); // (before the end: who was in it)
                // the game really ended: the party hears it (onDestroy's Party.ended), unlike game-moved
                endSession(false, "Saved and quit on another device");
                Toasts.show(getApplicationContext(), "Your game was saved and quit on another device", Toasts.INFO, 5000);
                if (!showEndCard(card)) finish();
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
        Notify.askDone(this, name); // (a phone: its "can I join?" notification goes)
        if (opennessUnknown) {
            answer(name, false, "can't open this game to others right now");
            Overlays.notice(this, root, "Started on another device: Others can join can't be changed here");
            return;
        }
        if (!openToOthers && !session.liveStates) { // (see the "ask" handler: it would start the game from boot)
            answer(name, false, "can't open this game to others while it runs");
            Overlays.notice(this, root, "This console can't reopen a running game. Start it with Others can join on.");
            return;
        }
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
        if (guest()) return;
        if (partyGame && Party.hosting) Party.started(romId, gameName, session.platform, session.container);
        java.util.ArrayList<String> waitingIn = getIntent().getStringArrayListExtra(EXTRA_LET_IN);
        if (waitingIn != null && openToOthers) {
            getIntent().removeExtra(EXTRA_LET_IN); // once
            inviteTo(waitingIn, true);
            Overlays.notice(this, root, "Letting " + android.text.TextUtils.join(", ", waitingIn) + " in…");
        }
        if (getIntent().getBooleanExtra(EXTRA_RESEAT, false)) { // phones that played from the old code scan the new one
            getIntent().removeExtra(EXTRA_RESEAT); // once
            if (inFront && panel == null) { openMenu(); party.showInvites(); }
        }
    }

    /**
     * RomM decides "others can join" when a game starts and can't change it afterwards. So opening a running game
     * to others is: quick save, end, and the same game again from that save with joining on. A few seconds.
     */
    private void reopenForOthers() { restartJoinable(true); }

    /**
     * Others can join, Open or Closed, on a running game: RomM decides it at the claim, so save, quit and start
     * again from that save with joining on (open) or off (closed: the people who joined drop out).
     */
    private void restartJoinable(final boolean open) {
        if (ending || guest() || session.claimedAt == null || !session.liveStates) return;
        closeMenu();
        phaseBefore = phase();
        ending = true;
        logSummary(open ? "Reopening for others, saved" : "Closing to others, saved");
        if (!open && openToOthers) { // the people who joined leave at once (else they retry a while)
            try { Hangout.sendEach("game-over", new JSONObject().put("rom_id", romId)); } catch (Exception ignored) { }
        }
        // everyone seated through the stream room (phones on the server's page, links) loses that seat with this
        // session: they hear why, and the new code is on screen once the game is back (EXTRA_RESEAT)
        boolean dropsRoom = open && party.roomHasOthers();
        if (dropsRoom && party.room != null) {
            party.room.chat("The game restarts to let someone in: scan its code again in a few seconds.");
            // a guest TV in the room hears it is a restart, not the end (no "<host> ended the game" card)
            try { party.room.sayEnding(endingWord().put("restart", true)); } catch (Exception ignored) { }
        }
        teardown();
        Toasts.show(this, open ? "Saving, then opening your game to others…" : "Saving, then closing your game to others…", Toasts.INFO, 3500);
        final StreamSession s = session;
        final String at = s.claimedAt;
        Lockout.ending(at, s.platform);
        new Thread(() -> {
            final StreamSession.End e = endOnServer(s, true);
            final boolean saved = e.saved;
            final String notSaved = StreamSession.notSaved(true, e);
            main.post(() -> {
                // this game only: the setting for future games (Settings > Streaming) stays as it is
                // start from that save: whatever the first launch was told to start from no longer applies
                Intent again = new Intent(getIntent()).putExtra(EXTRA_NEWEST, saved).putExtra(EXTRA_OPEN, open).putExtra(EXTRA_CLOSED, !open);
                again.removeExtra(EXTRA_STATE);
                again.removeExtra(EXTRA_SAVE);
                again.removeExtra(EXTRA_FRESH);
                again.removeExtra(EXTRA_PICK);
                if (saved) again.removeExtra(EXTRA_DISC); // (not saved: it starts over, on the disc that was picked)
                if (!open) again.removeExtra(EXTRA_LET_IN);
                if (dropsRoom) again.putExtra(EXTRA_RESEAT, true); else again.removeExtra(EXTRA_RESEAT);
                if (isFinishing() || stopped) { finish(); return; } // they left meanwhile (Home): saved, and it stays quit
                if (notSaved != null) {
                    // not saved: starting again would quietly begin from an older save. Say so and leave the choice
                    // of where to start to the player, on the game's page.
                    Toasts.show(getApplicationContext(), notSaved + " Your latest progress may not be stored. The game was not started again.", Toasts.WARN, 6000);
                    finish();
                    return;
                }
                restarting = true;
                finish();
                startActivity(again);
            });
        }, "arcade-stream-reopen").start();
    }

    /** Start over: same game, a new claim. */
    private void retry() {
        Intent again = getIntent();
        String back = session.claimedAt;
        if (reattached && back != null) { // a game gone back into keeps running: Try again goes back in again
            detach("Try again");
            again = new Intent(again).putExtra(EXTRA_REATTACH, back);
        } else endSession(false, "Try again");
        restarting = true;
        finish(); // first: a singleTop screen that isn't finishing would just get the intent itself
        startActivity(again);
    }

    /**
     * Back to the game page: frees anything claimed without saving, except a game gone back into whose picture
     * never showed, which is saved and quit, or stays running after giveUp let go of it (see endSession).
     */
    private void leave() {
        endSession(false, "Back before playing");
        finish();
    }

    private final Runnable heartbeat = new Runnable() {
        @Override public void run() {
            if (ending) return;
            RommApi.Reply beat = session.beat();
            // the missed heartbeat, at once (a 404 too: it may be another server at an address left behind)
            if (StreamSession.elsewhereMayAnswer(beat.code) && !ending && apiElsewhere()) beat = session.beat();
            apiSilent = StreamSession.silent(beat.code);
            String dropped = session.containerDropped;
            if (dropped != null && !dropped.equals(droppedLogged)) {
                droppedLogged = dropped;
                DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: RomM found no game of yours in container " + dropped
                        + " but did by its claim alone: this game's calls leave the container out from now on");
            }
            if (beat.code == 404 && !ending) {
                // RomM finds no game of ours by this claim, also without naming a container (StreamSession.control):
                // its status says whether it is over (saved and quit on another device, or ended by RomM). Still ours
                // or no answer: go on.
                int own = session.ownSession(session.platform, session.claimedAt).state;
                if (ending) return;
                if (StreamSession.overAfterBeat(beat.code, own)) {
                    serverEnded = true; // (nothing more goes to RomM for it)
                    main.post(() -> ownGameOver("a heartbeat got 404"));
                    return;
                }
                if (!beat404Logged) {
                    beat404Logged = true;
                    DebugLog.add(StreamActivity.this, DebugLog.NETWORK, "Native stream: a heartbeat got 404, but RomM's status "
                            + (own == Lockout.NO_ANSWER ? "didn't answer" : "says the game is still yours") + ": going on");
                }
            }
            final JSONObject s = beat.ok() ? beat.json() : null;
            if (s != null && !"active".equals(s.optString("status", "active"))) {
                serverEnded = true;
                clearNote(session.claimedAt);
                main.post(() -> fail("Session ended", endedText(s.optJSONObject("termination"), "Your streaming session ended on the server.")));
                return;
            }
            work.postDelayed(this, 15_000);
        }
    };

    /** The last heartbeat got no answer from RomM at either of its addresses. */
    private volatile boolean apiSilent;
    private boolean beat404Logged; // (work thread)
    private String droppedLogged; // (work thread)

    /**
     * RomM didn't answer at this game's address: a phone that left home Wi-Fi for mobile data (or came back) reaches
     * it at its other one now. Asks the one home-or-away ladder (Library.choose) afresh and moves this game's calls
     * (heartbeat, save and quit, release) and the hangout there. True when it moved. Not on the main thread. A TV's
     * address doesn't change during a game: the ladder gives the same one and nothing moves.
     */
    private boolean apiElsewhere() {
        if (inviteMode || inviteLink != null) return false; // a game on a friend's server: our server's addresses don't apply
        Store.Server sv = store.active();
        Library.Pick p = sv == null ? null : Library.choose(sv);
        String o = p == null || p.address == null || p.probe == null || p.probe.base == null ? null : Romm.origin(p.probe.base);
        if (o == null || o.equals(apiOrigin)) return false;
        DebugLog.add(this, DebugLog.NETWORK, "Native stream: RomM answers at the " + (p.home ? "home" : "away") + " address now");
        apiOrigin = o;
        session.api = o;
        main.post(() -> { if (!ending && !isDestroyed()) Hangout.hold(this, this, o); }); // (the hangout moves when the address differs)
        return true;
    }

    // ---- 2. connection ---------------------------------------------------------------------------

    /** The one pending (re)connect: scheduling it again replaces the earlier one, so two sockets never run. */
    private final Runnable connectTask = this::connect;
    private int volumePct = 100;
    private int soundRestarts; // a sound engine that dies by itself is made again, at most this many times a game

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
        @Override public boolean hostAnswered() { SelkiesSocket s = socket; return s != null && s == answered; }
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
        frameAck.reset(); // nor be acked on the new one
        Uri u = Uri.parse(streamOrigin);
        boolean tls = "https".equals(u.getScheme());
        int port = u.getPort() > 0 ? u.getPort() : (tls ? 443 : 80);
        String host = u.getHost();
        // At home: straight to the NAS for the https name (no router detour), once; then the normal way.
        String tcpHost = (tls && directHost != null && !triedDirect) ? directHost : host;
        if (tcpHost.equals(directHost)) triedDirect = true;
        String b64 = Base64.encodeToString(token.getBytes(StandardCharsets.UTF_8), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        video.host = !guest(); // a guest's LOST_FRAME and DECODE_PACE never go out (rule 10)
        socket = new SelkiesSocket(this);
        socket.silenceTimeoutMs = 15_000; // a stream sends picture or sound all the time: 15 s of nothing = reconnect
        StreamInput before = input;
        if (before != null) before.close(); // its trim of unused extra seats would stop ones the new input keeps
        input = new StreamInput(socket);
        input.onSeats = () -> { main.post(Phones::seatsChanged); main.post(this::playersChanged); }; // phones show the player number the game gives them
        // the host's TV: players beyond our one seat get seats of their own (kept across a reconnect)
        if (!joined) input.setSeatMaker(seatMaker, before == null ? null : before.extraSeats());
        if (!joined && before != null) for (ExtraSeat x : before.extraSeats()) x.reconnect(); // (the same drop took theirs)
        input.setGuestP1(party.guestHeld.contains(1));
        if (party.hub != null) for (java.util.Map.Entry<Integer, String> e : party.hub.players().entrySet()) {
            input.externalConnect(e.getKey(), e.getValue()); // phone players keep their places after a reconnect
        }
        if (touchPad != null) touchPad.reconnected(input); // and so does the controller on this phone's screen
        openedAt = 0;
        socket.connect(tcpHost, port, tls ? host : null, host + (u.getPort() > 0 ? ":" + u.getPort() : ""),
                station + "/stream/api/websockets", new String[]{"selkies", "selkies.token." + b64}, streamOrigin);
        if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: connecting via " + tcpHost + " " + station);
    }

    private boolean small; // this game is streamed at 720p
    /** Phone or tablet: this game's picture size, fixed at its first connect (null before it). */
    private Boolean firstSmall;
    /** Phone or tablet: that first connect was on a metered network (mobile data, a hotspot). */
    private volatile boolean metered;

    /** Phone or tablet, on the connect thread: the picture for this connect (StreamPicture). */
    private boolean handHeldSmall() {
        boolean guest = guest(), first = firstSmall == null;
        if (first) metered = onMeteredNetwork();
        boolean s = StreamPicture.small(false, guest, store.streamHeight() == 720, metered, store.mobileHeight(), firstSmall);
        if (first) {
            firstSmall = s;
            if (metered) DebugLog.add(this, DebugLog.EVENT, guest ? "Native stream: mobile data, the host picks the size"
                    : "Native stream: mobile data, " + (s ? "720p" : "1080p"));
        }
        return s;
    }

    /**
     * Debug mode only: the encoder a start command named for this run of the app (--es codec h265enc|av1enc), to
     * measure HEVC and AV1 against H.264 on a device (design/backlog.md, the codec audit). Never for a guest: the
     * seat ignores a guest's SETTINGS.
     */
    static volatile String debugEncoder;

    private String encoder() {
        String e = debugEncoder;
        return e != null && store.debug() && !guest() ? e : "h264enc";
    }

    private boolean onMeteredNetwork() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            return cm != null && cm.isActiveNetworkMetered();
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void onOpen(String protocol) {
        openedAt = System.currentTimeMillis();
        try {
            // Settings > Streaming & picture > Stream picture: 720p is half the data, for slow connections
            if (Device.tv(this)) small = store.streamHeight() == 720;
            else small = handHeldSmall(); // and On mobile data, for a game of our own
            // Settings > Streaming & picture > Picture quality: the host's choice, the seat ignores a guest's
            int quality = store.streamQuality();
            int kbps = StreamPicture.kbps(small, quality, guest(), !Device.tv(this) && onMeteredNetwork());
            if (!guest() && quality != StreamPicture.STANDARD) DebugLog.add(this, DebugLog.EVENT, "Native stream: picture quality "
                    + (quality == StreamPicture.LIGHTER ? "Lighter" : "Sharper") + ", " + kbps + " kbps asked");
            JSONObject s = new JSONObject().put("encoder", encoder()).put("framerate", 60)
                    .put("video_bitrate", kbps).put("audio_bitrate", 128000).put("rate_control_mode", "cbr")
                    .put("useCssScaling", false).put("displayScale", 1)
                    // TV hardware decoders take only 4:2:0 8-bit H.264; a browser that picked full colour / 10-bit
                    // leaves those on, and H.264 10-bit then falls to software x264 4:4:4 the TV can't decode
                    .put("video_fullcolor", false).put("video_10bit", false);
            // the picture's size, as the seat's web client gives it: the capture opens at it (without it, at 1024x768
            // and then a resize that rebuilds the encoder). A guest seat may not size the host's display (rule 10).
            int[] size = askedSize();
            if (!guest()) s.put("manual_resolution", false).put("initialClientWidth", size[0]).put("initialClientHeight", size[1]);
            // the rate the last game reached on this kind of network (a reconnect: this game's own), so the picture
            // is sharp from its first second instead of climbing from the seat's 4000 kbps (StartRate)
            if (!guest()) {
                readNetwork();
                rateKind = StartRate.kind(wired, cellular, Library.atHome());
                int open = StartRate.open(rateHighest, store.startRateKbps(rateKind), store.startRateAt(rateKind),
                        System.currentTimeMillis(), kbps);
                if (open > 0) s.put("ccStartKbps", open);
                if (rateOpened < 0) rateOpened = open;
            }
            socket.sendText("SETTINGS," + s);
        } catch (Exception ignored) { }
        sizeChecked = false;
        // a decoder that was paced says so again on a new connection; resting (away, picture hidden) it says 0
        if (!guest()) video.restatePace();
        final boolean away = awayAt != 0, quiet = away && !awayWatching; // (a phone's player stepped away)
        if (quiet) socket.sendText("STOP_VIDEO");
        if (away) socket.setSilence(0); // reconnected while away: a quiet game must not count as a dead connection either
        if (!away) audio.start();
        step(3, null);
        main.post(() -> {
            pads.setDirect(input);
            input.onPadsChanged(pads);
            if (quiet) stopAcks(); else startAcks();
            main.removeCallbacks(keepAlive);
            main.postDelayed(keepAlive, 500);
            main.removeCallbacks(seatFallback);
            if (!guest()) main.postDelayed(seatFallback, 3000);
            main.removeCallbacks(pictureWatchdog);
            pictureSince = System.currentTimeMillis();
            pictureAsks = 0;
            pictureSoundSaid = false;
            if (!gotPicture) main.postDelayed(pictureWatchdog, PictureWait.FIRST_MS);
        });
    }

    /**
     * Frame acks, every 50 ms (FrameAck: the web client's four fields and rule): the server slows the picture down when
     * they stop (backpressure) and steers the bitrate by them. On their own thread, never behind the screen or an API
     * call. Host only (rule 10).
     */
    private final Runnable ackTick = new Runnable() {
        @Override public void run() {
            SelkiesSocket s = socket;
            if (ending || s == null) return;
            if (!guest()) {
                String ack = frameAck.next(System.nanoTime(), s.binaryIn);
                if (ack != null) s.sendText(ack);
            }
            acks.postDelayed(this, 50);
        }
    };

    /**
     * The ack loop is started and stopped on its own thread: a tick running there posts itself again at its end, so a
     * removal from another thread in that moment would miss it (and a start would leave two loops).
     */
    private void startAcks() {
        acks.post(() -> { acks.removeCallbacks(ackTick); ackTick.run(); });
    }

    private void stopAcks() {
        acks.post(() -> acks.removeCallbacks(ackTick));
    }

    private final Runnable keepAlive = new Runnable() {
        @Override public void run() {
            if (ending || input == null) return;
            input.keepAlive();
            // The stream server releases a pad's held buttons when its last heartbeat is > 2.0 s old
            // (selkies key_stale_window); every 2 s raced that and cut held sticks/buttons mid-game.
            main.postDelayed(this, 500);
        }
    };

    /**
     * No picture {@link PictureWait#FIRST_MS} after connecting: {@link PictureWait} decides. Frames arriving but none
     * shown: ask for a keyframe every 2 s, up to 30 s. Only sound arriving: the server sends no picture; wait up to
     * 20 s, then say it is the server's. Nothing at all: the network's.
     */
    private long pictureSince; // when this connection opened (the watchdog's clock)
    private int pictureAsks;   // keyframes the watchdog asked for on this connection
    private boolean pictureSoundSaid; // (event log: the sound-only wait said once a connection)
    private final Runnable pictureWatchdog = new Runnable() {
        @Override public void run() {
            if (gotPicture || ending) return;
            long waited = System.currentTimeMillis() - pictureSince;
            long sound = audio.packetsIn; // this connection's (each connection gets a fresh AudioEngine)
            int step = PictureWait.decide(waited, video.framesIn, sound);
            if (step == PictureWait.ASK_KEYFRAME) {
                if (pictureAsks == 0) DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: frames arriving ("
                        + video.framesIn + ") but none shown " + waited / 1000 + " s after connecting (decoder "
                        + video.decoderName() + "); asking for a keyframe every 2 s, waiting up to 30 s");
                pictureAsks++;
                needKeyframe("no picture yet");
                main.postDelayed(this, PictureWait.next(step, waited));
                return;
            }
            if (step == PictureWait.WAIT) {
                if (!pictureSoundSaid) DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: sound arriving ("
                        + sound + " packets) but no picture frame " + waited / 1000
                        + " s after connecting; the server may not be sending its picture, waiting up to "
                        + PictureWait.SOUND_MS / 1000 + " s");
                pictureSoundSaid = true;
                main.postDelayed(this, PictureWait.next(step, waited));
                return;
            }
            DebugLog.add(StreamActivity.this, DebugLog.ERROR, "Native stream: no picture " + waited / 1000
                    + " s after connecting (decoder " + video.decoderName() + ", frames in " + video.framesIn
                    + ", handed to the screen " + video.framesReleased + ", rendered " + video.framesShown + ", keyframes in "
                    + video.keyframes + ", keyframes asked " + pictureAsks + ", sound packets " + sound + ")"
                    + (step == PictureWait.SERVER_SENDS_NO_PICTURE ? ": the server sends sound but no picture" : ""));
            giveUp("No picture", PictureWait.words(step, guest(), Device.tv(StreamActivity.this),
                    Device.here(StreamActivity.this)));
        }
    };

    private boolean rumbleSeen; // (Debug log: the first rumble of the session for the controller on a phone's screen)

    @Override
    public void onText(String t) {
        if (t.startsWith("rumble,")) {
            // the stream's gamepad index -> our local seat, for controllers and phones alike (a lone phone kept as
            // player 2 plays the game's player 1; a guest seat may be player 2-4)
            String[] f = t.split(",");
            int local;
            try {
                local = Integer.parseInt(f[1].trim());
                StreamInput in0 = input;
                if (in0 != null) local = in0.localFor(local);
            } catch (Exception e) { return; }
            if (local < 0) return;
            f[1] = String.valueOf(local);
            final String rumbleMsg = android.text.TextUtils.join(",", f);
            if (store.rumble()) main.post(() -> StreamInput.rumble(rumbleMsg, pads));
            StreamTouchPad tp = touchPad; // a phone: the controller on its own screen buzzes too
            if (tp != null && store.rumble() && awayAt == 0 && local == tp.slot()) {
                try {
                    final float strong = Float.parseFloat(f[2]), weak = Float.parseFloat(f[3]);
                    final int ms = Math.round(Float.parseFloat(f[4]));
                    if (!rumbleSeen && store.debug()) DebugLog.add(this, DebugLog.EVENT, "Rumble from the game: pad " + (local + 1));
                    rumbleSeen = true;
                    main.post(() -> tp.rumble(strong, weak, ms));
                } catch (Exception ignored) { }
            }
            if (party.hub != null) {
                try { party.hub.rumble(local, Math.round(Float.parseFloat(f[4]))); } catch (Exception ignored) { }
            }
            return;
        }
        if (t.startsWith("CC_RATE ")) { noteRate(t.substring(8)); return; }
        if (t.startsWith("CONNECTION ")) { notePath(t.substring(11).trim()); return; }
        if (t.contains("\"server_settings\"") && t.startsWith("{")) { noteServerSettings(t); return; }
        if (t.startsWith("AUTH_SUCCESS,") || t.startsWith("ROLE_UPDATE,")) seats(t.substring(t.indexOf(',') + 1));
        else if (t.equals("AUTH_SUCCESS")) main.post(() -> unrestricted("signed in with no seat named"));
        if (t.startsWith("AUTH_SUCCESS") || t.startsWith("MODE ") || t.startsWith("{\"type\": \"stream_resolution\"")
                || t.startsWith("{\"type\":\"stream_resolution\"")) {
            if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: " + (t.length() > 120 ? t.substring(0, 120) : t));
        }
    }

    /** The picture size this connection asks for (SETTINGS' initialClientWidth / Height). */
    private int[] askedSize() { return small ? new int[]{1280, 720} : new int[]{1920, 1080}; }

    /** This connection's first frame was looked at: the size the server captures at is known. */
    private volatile boolean sizeChecked;

    /**
     * The connection's first frame (network thread): the host's picture should come at the size SETTINGS asked for. If it
     * doesn't (a server that skips initialClientWidth, a display already sized by someone else), "r," asks for it, as the
     * web client does on a resize.
     */
    private void checkSize(byte[] d) {
        sizeChecked = true;
        if (guest()) return;
        int w = ((d[6] & 0xFF) << 8) | (d[7] & 0xFF), h = ((d[8] & 0xFF) << 8) | (d[9] & 0xFF);
        int[] want = askedSize();
        if (w == want[0] && h == want[1]) return;
        SelkiesSocket s = socket;
        if (s != null) s.sendText("r," + want[0] + "x" + want[1]);
        DebugLog.add(this, DebugLog.EVENT, "Native stream: the picture came at " + w + "x" + h + ", not the "
                + want[0] + "x" + want[1] + " asked for; asked again with r,");
    }

    @Override
    public void onBinary(byte[] d, int len) {
        if (len < 1) return;
        int type = d[0] & 0xFF;
        boolean frame = type == 0x04 && len > 12;
        if (frame) {
            if (!sizeChecked) checkSize(d);
            long now = System.nanoTime();
            frameAck.arrived(((d[2] & 0xFF) << 8) | (d[3] & 0xFF), now); // the id and its arrival, together
            lastVideoAt = now;
        }
        if (awayAt != 0) return; // a phone's player stepped away: nothing is played; a picture still coming is only acked
        if (frame) {
            video.onFrame(d, len);
        } else if (type == 0x01) {
            audio.offer(d, len);
        }
    }

    @Override
    public void onClosed(String why) {
        main.post(() -> {
            if (ending || gameEnd.over()) return;
            pads.setDirect(null);
            newAudio();
            if (openedAt == 0 && triedDirect && reconnects == 0) { // direct route refused: normal route (not a drop)
                if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: direct route refused (" + why + "), using the normal route");
                reconnects++;
                connect();
                return;
            }
            if (openedAt == 0 && websiteAnswered(why)) { // RomM's own port: the stream isn't there; retrying can't help (#1)
                DebugLog.add(this, DebugLog.NETWORK, "Native stream: " + streamOrigin + " answered with RomM's website, not the stream (" + why + ")");
                Store.Server sv = store.active();
                giveUp("Streaming needs the away address", "Games stream from " + Store.Server.inSentence(sv)
                        + "'s https address, and " + Device.here(this) + " knows only its home address. Add the away address "
                        + "under Settings, Server and sign-in. Or open Yosemite Arcade on a device that has it: this one then learns it by itself.");
                return;
            }
            // one line per outage (ConnectionTestActivity counts it); each failed retry of the same outage only under debug
            if (!dropLogged) { dropLogged = true; DebugLog.add(this, DebugLog.NETWORK, "Native stream: connection lost (" + why + ")"); }
            else if (store.debug() && offlineSince == 0) DebugLog.add(this, DebugLog.EVENT, "Native stream: reconnect " + reconnects + " of 3 failed (" + why + ")");
            // the drop may be the game ending: a guest's host ended it, or your own game was saved and quit on another
            // device. RomM (and a guest's seat) are asked meanwhile (askGameOver): over, and it leaves with no retries;
            // still running, or no answer, and this goes on as for any drop
            boolean asks = playing && askGameOver();
            if (awayAt != 0) { // a phone's player stepped away: no dialog, just try again quietly every 5 s
                main.removeCallbacks(connectTask);
                main.postDelayed(connectTask, 5000);
                return;
            }
            // no network at all (a Wi-Fi dropout): the three tries wait for it instead of being spent in the cut's first
            // seconds (they were: 3 s into a 7 s cut, 2026-12-08); once it is back they start again from the first
            long now = android.os.SystemClock.uptimeMillis();
            if (Reach.offline(this)) {
                if (offlineSince == 0) {
                    offlineSince = now;
                    DebugLog.add(this, DebugLog.NETWORK, "Native stream: " + Device.here(this) + " has no network: waiting for it");
                    if (playing) showLost(-1);
                    else if (phase() != StreamPhase.PROBLEM) { launch.setVisibility(View.VISIBLE); launch.step(2, "No network, waiting for it…"); }
                }
                if (now - offlineSince < OFFLINE_WAIT_MS) {
                    main.removeCallbacks(connectTask);
                    main.postDelayed(connectTask, 1000);
                    return;
                }
            } else if (offlineSince != 0) {
                DebugLog.add(this, DebugLog.NETWORK, "Native stream: the network is back after " + (now - offlineSince) / 1000 + " s");
                offlineSince = 0;
                reconnects = 0;
            }
            if (reconnects >= 3) DebugLog.add(this, DebugLog.NETWORK, "Native stream: gave up after 3 reconnects");
            if (reconnects < 3) {
                reconnects++;
                final int attempt = reconnects;
                // (the dialog waits a moment for that answer, so a game that ended shows no "Connection lost")
                if (playing && asks) main.postDelayed(() -> { if (reconnects == attempt && !gameEnd.over()) showLost(attempt); }, GameEnd.ASK_ANSWER_MS);
                else if (playing) showLost(reconnects); // over the game: "Trying again by itself 2 of 3"
                else if (phase() != StreamPhase.PROBLEM) { // (a problem on screen stays: this step would wipe it)
                    launch.setVisibility(View.VISIBLE);
                    launch.step(2, "Connection lost, reconnecting…");
                }
                main.removeCallbacks(connectTask);
                main.postDelayed(connectTask, 1000L << (attempt - 1)); // 1, 2, 4 s: a network just back needs a moment
            } else if (playing) {
                // mid-game: stay, and let the player decide (Reconnect / Save and quit; a guest: Reconnect / Leave)
                if (asks) main.postDelayed(() -> { if (reconnects >= 3 && !gameEnd.over() && !ending) showLost(0); }, GameEnd.ASK_ANSWER_MS);
                else showLost(0);
            } else {
                giveUp("Connection lost", "The connection to your server kept dropping before the game showed. Check "
                        + (Device.tv(this) ? "the TV" : Device.here(this)) + "'s network and try again.");
            }
        });
    }

    /** The stream's address answered a plain web page (RomM's own port, http): no stream server lives there. */
    private boolean websiteAnswered(String why) {
        return why != null && why.contains("server said:") && why.contains(" 200") && streamOrigin != null
                && !streamOrigin.startsWith("https://");
    }

    /**
     * "Connection lost" over the game. attempt 1-3: it is trying again by itself (amber line and bar); 0: it gave
     * up. Either way Reconnect (first, focused) and Save and quit (a guest, who has nothing to save: Leave).
     */
    private void showLost(int attempt) {
        if (isFinishing() || ending) return;
        dismissLost();
        closeMenu();
        lostAt = System.nanoTime();
        // the dialog takes the keys from here: nothing may stay held in the game (its key-ups go to the dialog)
        if (input != null) input.releaseRemote();
        pads.setSuspended(true);
        long gone = lastVideoAt == 0 ? 0 : Math.max(1, (lostAt - lastVideoAt) / 1_000_000_000L);
        String stopped = gone > 0 ? "The picture stopped " + gone + " s ago. " : "The picture stopped. ";
        // a guest has nothing to save: the game and its saves are the host's, so its way out is Leave
        boolean guest = joined;
        Dlg.Builder b = Ui.dialog(this, "Connection lost")
                .setMessage(attempt < 0 ? stopped + Device.hereCap(this) + " has no network right now. It reconnects by itself when the network is back"
                        + (guest ? "." : ": your game is still running on the server, so nothing is lost yet.")
                        : attempt > 0 ? (guest ? stopped.trim() : stopped + "Your game is still running on the server, so nothing is lost yet.")
                        : stopped + "The connection to your server keeps dropping. Check "
                        + (Device.tv(this) ? "the TV" : Device.here(this)) + "'s network, then reconnect."
                        + (joined || small ? "" : metered // (only ever on a phone or tablet)
                                ? " On mobile data, 720p (On mobile data in Settings › Streaming & picture) needs about half the data."
                                : " On a slow connection, Stream picture 720p (Settings › Streaming & picture) needs about half the data.")
                        + (guest ? "" : " Save and quit stores your game if the server can still be reached."))
                .setDisc(Dlg.DISC_WARN)
                .setPositiveButton("Reconnect", (d, w) -> { lostDlg = null; pads.setSuspended(false); reconnectNow(); })
                .setNegativeButton(guest ? "Leave" : "Save and quit", (d, w) -> {
                    lostDlg = null;
                    pads.setSuspended(false);
                    if (!guest) { saveAndQuit(); return; }
                    closeMenu();
                    endSession(false, "Left the session");
                    finish();
                })
                .setOnCancelListener(d -> { lostDlg = null; pads.setSuspended(false); reconnectNow(); }) // Back = Reconnect
                .setPrimaryFirst(true);
        if (attempt > 0) b.setRetry("Trying again by itself", attempt / 3f, attempt + " of 3");
        else if (attempt < 0) b.setRetry("Waiting for the network", 0f, "");
        lostDlg = b.show();
    }

    private void dismissLost() {
        Dlg d = lostDlg;
        lostDlg = null;
        if (d != null) pads.setSuspended(false);
        if (d != null && d.isShowing()) { try { d.dismiss(); } catch (Exception ignored) { } }
    }

    private volatile long lostAt; // when the connection-lost dialog (or a reconnect) began: frames after it are new ones

    /** The video bitrate the server steers this display to ("CC_RATE <kbps>"), for the end line: the last and the lowest. */
    private volatile int rateLast, rateLowest, rateHighest;
    /**
     * The start rate (StartRate): what this game's first connection named as ccStartKbps (-1: not connected yet,
     * 0: nothing), and the kind of network the rate is kept for (null: a guest keeps none).
     */
    private volatile int rateOpened = -1;
    private volatile String rateKind;
    /** The server found the connection poor ("CONNECTION poor"): how many times it turned so, and whether it is now. */
    private volatile int poorTurns;
    private volatile boolean poorNow;

    /** "CC_RATE <kbps>" (network thread): the seat's congestion control moved the bitrate. Only remembered for the log. */
    private void noteRate(String kbps) {
        int k;
        try { k = Math.round(Float.parseFloat(kbps.trim())); } catch (Exception e) { return; }
        if (k <= 0) return;
        rateLast = k;
        if (rateLowest == 0 || k < rateLowest) rateLowest = k;
        if (k > rateHighest) rateHighest = k;
    }

    /** "CONNECTION ok|poor" (network thread): the web client shows it as a mark over the picture; we log it. */
    private void notePath(String state) {
        boolean poor = "poor".equals(state);
        if (poor == poorNow) return;
        poorNow = poor;
        if (poor) poorTurns++;
        DebugLog.add(this, DebugLog.NETWORK, poor ? "Native stream: the server finds the connection poor"
                : "Native stream: the server finds the connection ok again");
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

    /**
     * Someone else's game: joined on our server or from a friend's invite link. Messages that steer the shared picture
     * (size, frame acks, lost frames, the decode pace) are the host's alone (rule 10).
     */
    /**
     * This screen is in someone else's game (joined from RomM, or in by an invite link): it claims nothing, saves
     * nothing and ends nothing on the server (rule 10). The one way to ask; the host is !guest().
     */
    boolean guest() { return joined || inviteMode; }

    // ---- VideoPipe.Listener ---------------------------------------------------------------------

    @Override
    public void needKeyframe(String why) {
        long now = System.currentTimeMillis();
        String reason = why;
        synchronized (keyReasons) { Integer n = keyReasons.get(reason); keyReasons.put(reason, n == null ? 1 : n + 1); }
        // A keyframe goes to everyone at the game (one shared encoder). A guest can't ask for fewer frames, so a slow
        // guest decoder asks after every frame it lets go: at most every 1.5 s, as the seat's own web client allows a
        // shared viewer; the host every 0.5 s.
        // A device that keeps falling behind (a software decoder) asks again and again, and each keyframe costs everyone
        // some picture: those asks wait twice as long each time (to 8 s), back to the base after 30 s without one.
        long base = guest() ? 1500 : 500;
        boolean behind = "decoder behind".equals(why) || "frames lost for 1 s".equals(why);
        if (behindGap < base || now - lastBehindAsk > 30_000) behindGap = base; // (other asks between leave it as it is)
        if (now - lastKeyRequest < (behind ? behindGap : base) || socket == null) return;
        lastKeyRequest = now;
        if (behind) { lastBehindAsk = now; behindGap = Math.min(8000, behindGap * 2); }
        socket.sendText("REQUEST_KEYFRAME");
        if (store.debug() && playing) DebugLog.add(this, DebugLog.EVENT, "Native stream: asked for a keyframe (" + why + ")");
    }

    @Override
    public void lostFrame(int id) {
        if (socket != null && !guest()) socket.sendText("LOST_FRAME " + id); // host-only, like frame acks
    }

    /**
     * This host stops decoding its picture (stepped away, the picture hidden, the game ending). A pace caps the capture of
     * the whole display, so it comes off for everyone else (host only, rule 10); the learnt one is kept and said again
     * only once the decoder is back and still behind (DecodePace).
     */
    private void restPace(String why) {
        if (!video.restPace(why) || guest()) return; // (it sends DECODE_PACE 0 itself, in one step with the decision)
        DebugLog.add(this, DebugLog.EVENT, "Native stream: " + why + "; the decoder's pace is off until it is behind again");
    }

    /** Under VideoPipe's pace lock: only queues the message (SelkiesSocket's outbox keeps the order). */
    @Override
    public void decodePace(int fps, String why) {
        SelkiesSocket s = socket;
        if (s == null || guest()) return; // host-only: it sets the frame rate the game is captured at, for everyone
        s.sendText("DECODE_PACE " + fps);
        if (why == null && store.debug()) DebugLog.add(this, DebugLog.EVENT, fps > 0
                ? "Native stream: the decoder keeps up with " + fps + " fps; asked the server for that"
                : "Native stream: the decoder keeps up again; asked the server for the full frame rate");
    }

    @Override
    public void onSize(int w, int h) {
        main.post(() -> {
            if (w <= 0 || h <= 0 || (w == videoW && h == videoH)) return;
            DebugLog.add(this, DebugLog.EVENT, "Native stream: the picture is " + w + "x" + h + " now (was " + videoW + "x" + videoH + ")");
            videoW = w; videoH = h;
            placePicture();
        });
    }

    @Override
    public void onFirstFrame(int w, int h) {
        main.post(() -> {
            gotPicture = true;
            reconnects = 0;
            dropLogged = false;
            if (w > 0 && h > 0) { videoW = w; videoH = h; placePicture(); }
            firstFrameAt = System.currentTimeMillis();
            if (startLogFrom == 0) { // (the first picture of this screen only, not a reconnect's)
                startLogFrom = firstFrameAt;
                sl[0] = video.framesIn; sl[1] = video.framesNew; sl[2] = audio.packetsIn; sl[3] = video.bytesIn;
            }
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
                if (gameRunsAt == 0) gameRunsAt = System.currentTimeMillis();
                startPictures();
                party.startPhoneHub();
                gameRuns();
                launch.longWait(null); // (a reconnect later is no start: nothing about starts under its steps)
                launch.setVisibility(View.GONE);
                nobodyNote();
                root.requestFocus();
                if (Device.touch(StreamActivity.this)) {
                    if (touchPad == null) {
                        touchPad = new StreamTouchPad(StreamActivity.this, consoleSlug());
                        root.addView(touchPad.view(), 1, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                        // DS / 3DS: the lower screen's touch zone, right over the controller and under the menu
                        if (touchPad.zone() != null) root.addView(touchPad.zone(), 2, new FrameLayout.LayoutParams(0, 0));
                        if (notes != null) touchPad.unread(notes.unread()); // (lines that came while the game loaded)
                    }
                    touchPad.start();
                    placePicture();
                    keepGame();
                }
                // a phone's first game of its own on mobile data: say once what it streams at (never blocks the game)
                if (metered && !guest() && UiPrefs.once(StreamActivity.this, "mobileData"))
                    onceCard("MOBILE DATA",
                            small ? "Streaming at 720p on mobile data" : "Streaming at 1080p on mobile data",
                            small ? "About 3.6 GB an hour (1080p: about 7 GB)" : "About 7 GB an hour (720p: about 3.6 GB)",
                            "Change it in Settings › Streaming & picture",
                            (small ? "720p on mobile data: about 3.6 GB an hour" : "1080p on mobile data: about 7 GB an hour")
                                    + ". Change it in Settings › Streaming & picture");
                // a host's first closed game while someone else is on: say once that others can only ask
                else if (!guest() && !openToOthers && !partyGame && !Hangout.names().isEmpty()
                        && UiPrefs.once(StreamActivity.this, "closedGame"))
                    onceCard("OTHERS CAN JOIN: CLOSED", "Others can only ask to join",
                            "Closed is how every game starts", "To open it: game menu, Others can join",
                            "Others can only ask to join. To open your game: game menu › Others can join");
                DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: game running after "
                        + (System.currentTimeMillis() - startedAt) / 1000 + " s" + (audio.packetsIn > 0 ? "" : moving ? " (picture moving, no sound yet)" : " (no sound yet)"));
                return;
            }
            main.postDelayed(this, 200);
        }
    };

    // ---- 3. ending -------------------------------------------------------------------------------

    /**
     * Save-and-exit (autosave slot; RomM waits for the emulator to confirm) when saveAsked, and also for a game gone
     * back into whose picture never showed; else release without saving. Neither when a heartbeat said RomM had
     * ended the session already. The call finishes in the background, also after this screen is gone.
     */
    private void endSession(boolean saveAsked, String why) {
        if (ending) return;
        phaseBefore = phase();
        ending = true;
        endedAway = awayAt != 0; // (before stopWaiting clears it)
        stopWaiting();
        if (Device.touch(this)) PartyService.dropGame(this); // the game keeper has nothing left to hold
        final boolean over = serverEnded; // RomM ended it: a save-and-exit or release would find nothing to end
        // a game gone back into holds progress before its picture shows: ending it never throws that away
        final boolean save = !over && (saveAsked || reattached && !playing);
        logSummary(why + (over ? ", already ended by RomM" : save ? ", saved" : ", not saved"));
        // (before teardown: whether the room showed anyone else)
        boolean tell = openToOthers || opennessUnknown && party.roomHasOthers();
        restPace("the game ends"); // (before the socket closes: whether the server forgets a pace with its client isn't known)
        // the host tells the room before it goes (the guests' apps leave at once instead of taking it for a lost
        // connection; the server's own session_ended comes only once the game is saved), and which party is its own
        if (!joined && party.room != null) party.room.sayEnding(endingWord());
        // whoever played the party's game with us may follow us into it, invited or not (Party.mayJoin)
        if (!guest() && Party.in()) Party.allow(party.met());
        final SaveShot shot = saveShot(); // (the game's last picture, for the in-game save this end files)
        teardown();
        final StreamSession s = session;
        if (s.claimedAt == null) return; // never claimed
        if (tell && !guest()) { // the people who joined leave at once (else they retry a while)
            // with the room's word (its party), so a guest who missed the room's frame still knows it
            try { Hangout.sendEach("game-over", new JSONObject().put("rom_id", romId).put("word", endingWord())); } catch (Exception ignored) { }
        }
        if (over) return; // (the heartbeat cleared the note)
        final String at = s.claimedAt;
        Lockout.ending(at, s.platform);
        new Thread(() -> {
            final StreamSession.End e = endOnServer(s, save);
            final String what = StreamSession.notSaved(save, e); // whatever the reason, the player hears it
            if (what != null) main.post(() -> Toasts.show(getApplicationContext(), what + " Your latest progress may not be stored.", Toasts.WARN, 5000));
            afterEnd(shot, s, e);
        }, "arcade-stream-end").start();
    }

    /**
     * Ends the game on the server and keeps the notes about it right: the one place every end of a claimed game
     * goes through (quit, save and quit, a problem, the restart that opens or closes it to others). Worker thread,
     * after Lockout.ending(claim) on the main thread. What follows what is StreamSession.end's (rule 8).
     */
    private StreamSession.End endOnServer(StreamSession s, boolean save) {
        final String at = s.claimedAt;
        final StreamSession.End e;
        try {
            if (apiSilent) apiElsewhere(); // the save and quit has to reach RomM where it answers now
            e = s.end(save); // (asks again when there is no answer)
            if (!e.held) clearNote(at);
            if (e.over) Lockout.over(at, s.platform, gameName, System.currentTimeMillis());
        } finally { Lockout.ended(at); }
        final RommApi.Reply r = e.reply;
        final String what = StreamSession.notSaved(save, e);
        if (what != null) DebugLog.add(this, DebugLog.ERROR, "Native stream: not saved on quit: " + what);
        if (e.held) DebugLog.add(this, DebugLog.ERROR, "Native stream: " + (r.code == 404 ? "RomM found no game by this claim, yet its status doesn't call it over"
                : e.unconfirmed ? "the save was refused only after a try with no answer"
                : "no answer to the release") + "; the console may stay held for a few minutes");
        if (e.overBefore) DebugLog.add(this, DebugLog.EVENT, "Native stream: the game was already over on the server"
                + " (404, and its status calls it over: saved and quit on another device, or ended by RomM)");
        else if (!r.ok()) DebugLog.add(this, DebugLog.ERROR, "Native stream: " + (save ? "save and quit" : "release")
                + " failed (" + r.code + " " + shortBody(r.body) + ")");
        return e;
    }

    private void saveAndQuit() {
        closeMenu();
        PlayedWith.Card card = hostCard();
        endSession(true, "Save and quit");
        Overlays.notice(this, root, "Saving and quitting…");
        if (!showEndCard(card)) finish();
    }

    /**
     * Quit without saving asks first, and says here what the sidebar used to say in a loose sentence: RomM keeps
     * the game's own saves on every quit, only the save state is skipped.
     */
    private void askQuit() {
        boolean room = partyGame && Party.in() && Party.hosting;
        Dlg.confirm(this, "Quit without saving?", (session.liveStates ? "The save state is skipped. What you saved inside the game is kept."
                        : "Your in-game saves are kept.") + (room ? " Everyone goes back to the party room."
                        : roomTalk() ? " The game ends for everyone in it." : ""),
                "Keep playing", "Quit without saving", true, this::quitWithoutSaving);
    }

    /** A guest's one way out: in a party it asks which, the game or the party too. */
    private void leaveAsk(String owner) {
        final Runnable game = () -> { closeMenu(); endSession(false, "Left the session"); finish(); };
        if (!Party.in()) { game.run(); return; }
        Ui.dialog(this, "Leave?").setItems(new String[]{"Stay", "Leave this game", "Leave the party"}, (d, w) -> {
            if (w == 1) game.run(); else if (w == 2) leaveParty(false);
        }).show();
    }

    private void quitWithoutSaving() {
        closeMenu();
        PlayedWith.Card card = hostCard();
        endSession(false, "Quit without saving");
        if (!showEndCard(card)) finish();
    }

    // ---- the end of a game others were in: "<host> ended the game" and who you played with ----------------------

    /** The host's name in a game we joined (RomM's Join, or a friend's invite link), "" when not known. */
    String hostName() {
        String h = getIntent().getStringExtra(EXTRA_JOIN_HOST);
        if (h == null || h.isEmpty()) h = inviteHost;
        return h == null ? "" : h;
    }

    /** The host's word to the room as it ends the game: its party, when it is in one (PlayedWith's "Join the party"). */
    private JSONObject endingWord() {
        JSONObject w = new JSONObject();
        try {
            String pid = Party.id;
            if (pid != null) w.put("pid", pid).put("party_host", Party.host).put("party_game", partyGame);
            // RomM had ended it, not me (on another of my devices: savedElsewhere): the guests are not told I did
            // (PlayedWith.hostEnded)
            if (serverEnded && !gameEnd.savedElsewhere()) w.put("server", true);
        } catch (Exception ignored) { }
        return w;
    }

    /** One of the People: someone on this server with Yosemite Arcade open now, not hidden (Hangout.names). */
    private static boolean isPerson(String name) {
        for (String n : Hangout.names()) if (n.equalsIgnoreCase(name)) return true;
        return false;
    }

    private static java.util.List<String> myParty() {
        return Party.in() ? new java.util.ArrayList<>(Party.members) : new java.util.ArrayList<>();
    }

    /** The host's card after Save and quit or Quit without saving, or null (alone, or the party's game). */
    private PlayedWith.Card hostCard() {
        if (joined || party == null) return null;
        java.util.List<String> people = PlayedWith.people(party.met(), Hangout.me(), StreamActivity::isPerson);
        return PlayedWith.decide(false, null, false, partyGame && Party.in(), people, myParty(), false, false, gameRunsAt != 0);
    }

    /** The host's party as it said with its word ({pid, its host}), or, without one, its open party if listed; else null. */
    private String[] hostParty() {
        JSONObject w = (JSONObject) gameEnd.hostWord();
        String pid = w == null ? "" : w.optString("pid"), by = w == null ? "" : w.optString("party_host");
        if (inviteMode) return null; // (a party on a friend's server is not one to join from here)
        if (!pid.isEmpty() && !by.isEmpty()) return new String[]{pid, by};
        JSONObject open = Party.openParties.get(hostName().toLowerCase(java.util.Locale.ROOT));
        if (open != null && !open.optString("pid").isEmpty()) return new String[]{open.optString("pid"), hostName()};
        return null;
    }

    /** How the game came to be over when this screen didn't end it (the host's, or my other device's word). */
    private final GameEnd gameEnd = new GameEnd();
    private Runnable overLater;   // over, waiting a moment for the word that says how (GameEnd.waitForHostWord, ownOver)

    /**
     * A guest: the host's game is over. Its word in the room (FRAME_END, with its party) or in the hangout
     * ("game-over"), the room's session_ended, or RomM and the seat asked after a drop (askGameOver). No retries, no
     * Reconnect, nothing to save (the game and its saves are the host's): "<host> ended the game" when the host's app
     * said so (fromHost), else "The game has ended" (PlayedWith.ended), then back to where the game was started, with
     * PlayedWith's card first when People were in it. word: the host's word, else null. Main thread.
     */
    void hostGameOver(String how, JSONObject word, boolean fromHost) {
        if (!joined || isFinishing()) return;
        switch (gameEnd.hostOver(word, fromHost, PlayedWith.hostEnded(fromHost, word != null && word.optBoolean("server")), ending)) {
            case NOW: { // already ending, waiting a moment for the host's word: here it is
                Runnable r = overLater;
                if (r != null) { main.removeCallbacks(r); overLater = null; r.run(); }
                return;
            }
            case NOTHING: return; // (left already, or heard)
            default: break;
        }
        final boolean hostSaid = gameEnd.hostSaid();
        String host = hostName();
        DebugLog.add(this, DebugLog.EVENT, "Native stream: " + (host.isEmpty() ? "the host's" : host + "'s") + " game is over ("
                + how + (hostSaid ? ", the host's app said it ended it" : fromHost ? ", the host's app said the server ended it"
                : ", the server said so") + ")");
        main.removeCallbacks(connectTask);
        dismissLost();
        dismissIdle();
        closeMenu();
        if (awayAt != 0) PartyService.gameEnded(this, PlayedWith.ended(host, hostSaid));
        // the host's word comes through the room and says which party is its own; the hangout's word or the room's end
        // can come first: a moment for it, unless nothing would come of it (the party's own members, away, no room)
        boolean waitForWord = gameEnd.waitForHostWord(awayAt == 0 && !(partyGame && Party.in()) && party.room != null && party.room.up());
        Runnable r = this::endedByHost;
        if (!waitForWord) { r.run(); return; }
        overLater = r;
        main.postDelayed(r, GameEnd.HOST_WORD_MS);
    }

    /** A guest, the host ended the game: the card, or (none to show) back where the game was started. Main thread. */
    private void endedByHost() {
        overLater = null;
        gameEnd.waited();
        if (isFinishing() || ending) return;
        final boolean hostSaid = gameEnd.hostSaid();
        String host = hostName();
        JSONObject w = (JSONObject) gameEnd.hostWord();
        String pid = w == null ? "" : w.optString("pid");
        // in the party whose game it was: everyone goes back to the party screen together, no card
        boolean member = partyGame && Party.in() || Party.in() && !pid.isEmpty() && pid.equals(Party.id) && w.optBoolean("party_game");
        // a friend's game from an invite link is on their server: nobody in it is one of my People, whatever their name
        java.util.List<String> names = new java.util.ArrayList<>();
        if (!inviteMode) { names.add(host); names.addAll(party.met()); }
        java.util.List<String> people = PlayedWith.people(names, Hangout.me(), StreamActivity::isPerson);
        PlayedWith.Card card = PlayedWith.decide(true, host, hostSaid, member, people, myParty(),
                w != null && w.optBoolean("party_game"), hostParty() != null, gameRunsAt != 0);
        if (w != null && w.optBoolean("restart")) { // not over: the host restarts it to let someone in (restartJoinable)
            endSession(false, "The host restarts the game");
            String who = host.isEmpty() ? "The host" : host;
            if (!endedAway) Toasts.person(this, who + " restarts the game to let someone in. Ask "
                    + (host.isEmpty() ? "them" : host) + " for the new link to join again.", who, Look.face(who));
            finish();
            return;
        }
        endSession(false, hostSaid ? "The host ended the game" : "The server ended the game");
        if (card == null || endedAway) {
            String words = PlayedWith.ended(host, hostSaid);
            if (!endedAway) {
                if (hostSaid) { String who = host.isEmpty() ? "The host" : host; Toasts.person(this, words, who, Look.face(who)); }
                else Toasts.show(this, words, Toasts.INFO);
            }
            finish();
            if (member && Party.in() && !endedAway) startActivity(Party.screen(this));
            return;
        }
        if (!showEndCard(card)) finish();
    }

    /**
     * Your own game is over on the server and this screen didn't end it: a heartbeat's 404, or the picture dropped,
     * and RomM's status calls it over. Another of my devices that saved and quit it sends its word ("game-ended") only
     * once RomM has answered it, a moment after RomM already calls it over here: so this waits OWN_WORD_MS for that word
     * ("Your game was saved and quit on another device") before it says "Session ended". No reconnects meanwhile, and
     * nothing more goes to RomM for it. Main thread.
     */
    private void ownGameOver(String how) {
        if (guest() || isFinishing() || !gameEnd.ownOver(ending)) return;
        serverEnded = true;
        DebugLog.add(this, DebugLog.EVENT, "Native stream: RomM's status says your game is over (" + how + ")");
        main.removeCallbacks(connectTask);
        final String at = session.claimedAt;
        work.post(() -> clearNote(at));
        closeMenu();
        dismissLost();
        dismissIdle();
        Runnable r = () -> {
            overLater = null;
            gameEnd.waited();
            if (isFinishing() || ending) return;
            if (awayAt != 0) PartyService.gameEnded(this, "Your game ended on the server");
            fail("Session ended", "Your streaming session ended on the server.");
        };
        overLater = r;
        main.postDelayed(r, GameEnd.OWN_WORD_MS);
    }


    /**
     * The picture dropped: is the game still running? A guest: is the host's? RomM's list of games open to others (a
     * joined player's game is one; a friend's invite link has no RomM here) and the seat, asked about our own place in
     * it (HostCheck decides); over: hostGameOver. Your own game: RomM's status for its claim (another of your devices
     * may have saved and quit it, its word in the hangout still on its way); over: ownGameOver. Running, or no answer:
     * nothing here, the reconnect path goes on. At most one ask at a time and one every 5 s. True while an ask is
     * under way. Main thread.
     */
    private boolean askGameOver() {
        // (an invite's guest is joined too: prepareInvite)
        GameEnd.Act ask = gameEnd.ask(android.os.SystemClock.elapsedRealtime(), ending);
        if (ask != GameEnd.Act.START) return ask == GameEnd.Act.NOW;
        if (!joined) {
            final String platform = session.platform, at = session.claimedAt;
            new Thread(() -> {
                int state = session.ownSession(platform, at).state;
                // (a phone that changed Wi-Fi can find another server's 404 at the old address: asked where RomM answers now)
                if (state == Lockout.ENDED && apiElsewhere()) state = session.ownSession(platform, at).state;
                final int own = state;
                main.post(() -> {
                    gameEnd.answered();
                    if (own == Lockout.ENDED) ownGameOver("asked after the picture dropped");
                    else if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: the picture dropped; RomM's status for your game: "
                            + (own == Lockout.NO_ANSWER ? "no answer" : "still yours"));
                });
            }, "arcade-own-check").start();
            return true;
        }
        final String host = hostName(), platform = getIntent().getStringExtra(EXTRA_JOIN_PLATFORM),
                container = getIntent().getStringExtra(EXTRA_JOIN_CONTAINER), origin = streamOrigin, path = station + "/api/session/context",
                seatToken = roomUserToken != null ? roomUserToken : token;
        final boolean viaRomm = !inviteMode && platform != null;
        new Thread(() -> {
            int romm = HostCheck.UNKNOWN;
            if (viaRomm) {
                RommApi.Reply r = session.joinableReply();
                boolean listed = false;
                org.json.JSONArray a = r.ok() ? r.json().optJSONArray("sessions") : null;
                for (int i = 0; a != null && i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o != null && HostCheck.sameGame(host, platform, container, romId, RommApi.str(o, "host_username"),
                            RommApi.str(o, "platform"), RommApi.str(o, "container"), o.optInt("rom_id"))) listed = true;
                }
                romm = HostCheck.romm(r.ok() && a == null ? 0 : r.code, listed);
            }
            int seatCode = origin == null || seatToken == null ? 0 : StationApi.status(origin, seatToken, "GET", path);
            final int seat = HostCheck.seat(seatCode);
            final boolean over = HostCheck.over(romm, seat);
            final String said = "RomM " + (romm == HostCheck.RUNS ? "lists it" : romm == HostCheck.ENDED ? "doesn't list it" : viaRomm ? "didn't answer" : "not asked")
                    + ", the seat " + (seat == HostCheck.RUNS ? "still has us" : seat == HostCheck.ENDED ? "answered " + seatCode : "didn't answer");
            main.post(() -> {
                gameEnd.answered();
                if (over) hostGameOver("asked after the picture dropped: " + said, null, false);
                else if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: the picture dropped; the host's game: " + said);
            });
        }, "arcade-host-check").start();
        return true;
    }

    private Dlg endDlg;           // the card at the end of a game others were in
    private static final long END_CARD_MS = 10_000;
    private final Runnable endIdle = () -> { Dlg d = endDlg; if (d != null) d.cancel(); };

    /**
     * The card at the end of a game others were in (PlayedWith.Card): a corner card on a TV, a sheet upright on a phone,
     * over the game's art. Back (first and focused), or 10 s with no key pressed, goes back to where the game was
     * started; its other buttons go on to a party or a message. False when there is none to show (then finish).
     */
    private boolean showEndCard(final PlayedWith.Card c) {
        if (c == null || isFinishing() || endedAway) return false;
        if (endDlg != null) return true; // (one up already: a Save and quit here as the word came that another device did)
        if (launch != null) launch.backdrop();
        final boolean[] chose = {false};
        Dlg.Builder b = Ui.dialog(this, c.title).setSubtitle(c.line).setCorner(true);
        final String partyWord = c.partyLabel();
        if (c.backAlone()) b.setPositiveButton("Back", null);
        else {
            b.setNegativeButton("Back", null);
            android.content.DialogInterface.OnClickListener toParty = (d, w) -> { chose[0] = true; partyAfterGame(c); };
            android.content.DialogInterface.OnClickListener toMessage = (d, w) -> { chose[0] = true; messageAfterGame(c); };
            if (partyWord != null) {
                b.setPositiveButton(partyWord, toParty);
                if (c.message != null) b.setNeutralButton(c.message, toMessage);
            } else b.setPositiveButton(c.message, toMessage);
        }
        b.setOnKeyListener((d, k, e) -> { main.removeCallbacks(endIdle); main.postDelayed(endIdle, END_CARD_MS); return false; });
        b.setOnDismissListener(d -> {
            main.removeCallbacks(endIdle);
            endDlg = null;
            if (!chose[0]) finish(); // Back, the 10 s, or the screen going
        });
        DebugLog.add(this, DebugLog.EVENT, "Game end card: " + c.title + (c.line == null ? "" : " · " + c.line)
                + (partyWord == null ? "" : " · " + partyWord) + (c.message == null ? "" : " · " + c.message));
        endDlg = b.show();
        main.postDelayed(endIdle, END_CARD_MS);
        return true;
    }

    /** "Stay together" or "Join the party", then the party screen. */
    private void partyAfterGame(PlayedWith.Card c) {
        final String[] theirs = joined ? hostParty() : null;
        if (c.party == PlayedWith.JOIN && theirs != null) {
            final Runnable join = () -> {
                if (Party.in()) Party.leave();
                Party.join(this, theirs[0], theirs[1]);
                Toasts.show(getApplicationContext(), "Joining " + theirs[1] + "'s party", Toasts.INFO, 3000);
                startActivity(Party.screen(this));
                finish();
            };
            // in another party: leaving it is asked first (a host's leaving ends it for everyone)
            if (Party.askFirst(this, "Joining " + theirs[1] + "'s party", "join", join) != null) afterDialogs();
            return;
        }
        java.util.List<String> to = new java.util.ArrayList<>(), old = new java.util.ArrayList<>();
        for (String n : c.people) {
            if (Party.has(n)) continue;
            if (Hangout.tooOld(n)) old.add(n); else to.add(n);
        }
        String said;
        int how = PlayedWith.stayHow(Party.in(), theirs != null);
        if (how == PlayedWith.JOIN_HOSTS) {
            Party.join(this, theirs[0], theirs[1]);
            said = "Joining " + theirs[1] + "'s party";
        } else {
            if (how == PlayedWith.NEW_PARTY) {
                // one of them pressed it first: their party invite waits here, and is the party to join (never two)
                java.util.List<Object[]> waits = Hangout.waitingNow();
                java.util.List<String> types = new java.util.ArrayList<>(), froms = new java.util.ArrayList<>();
                for (Object[] w : waits) { types.add((String) w[0]); froms.add((String) w[1]); }
                int i = PlayedWith.inviteToTake(types, froms, c.people, joined ? hostName() : null);
                JSONObject inv = i < 0 ? null : (JSONObject) waits.get(i)[2];
                if (inv != null && !inv.optString("pid").isEmpty()) {
                    String by = (String) waits.get(i)[1];
                    Hangout.takeFrom("party-invite", by);
                    Party.join(this, inv.optString("pid"), inv.optString("host", by));
                    Toasts.show(getApplicationContext(), "Joining " + by + "'s party", Toasts.INFO, 3000);
                    startActivity(Party.screen(this));
                    finish();
                    return;
                }
                if (!Hangout.on()) { // nobody to have a party with until this device is in the hangout (the card is gone)
                    Toasts.show(getApplicationContext(), "Still connecting to the other Yosemite Arcade devices on your server. "
                            + "Start a party from Play together in a moment.", Toasts.WARN, 4000);
                    finish();
                    return;
                }
                Party.create(this);
            }
            if (!to.isEmpty()) Party.invite(to); // everyone who played and isn't in it yet
            said = to.isEmpty() ? "" : "Invited " + PlayedWith.names(to) + " to your party";
        }
        if (!old.isEmpty()) said = (said.isEmpty() ? "" : said + ". ") + Messages.needsUpdate(old);
        if (!said.isEmpty()) Toasts.show(getApplicationContext(), said, Toasts.INFO, old.isEmpty() ? 3000 : 3500);
        startActivity(Party.screen(this));
        finish();
    }

    /** "Message Sam" (a phone: their conversation) or "Message the group"; back where the game started once sent. */
    private void messageAfterGame(PlayedWith.Card c) {
        if (c.people.size() == 1 && Device.touch(this)) {
            ChatActivity.open(this, c.people.get(0));
            finish();
            return;
        }
        if (c.people.size() == 1) Messages.message(this, apiOrigin, c.people.get(0));
        else Messages.group(this, apiOrigin, c.people);
        afterDialogs();
    }

    /** Back where the game was started once no dialog of this screen is up any more (a message sent or let go). */
    private void afterDialogs() {
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (isFinishing()) return;
                if (Dlg.topFor(StreamActivity.this) != null) { main.postDelayed(this, 400); return; }
                finish();
            }
        }, 400);
    }

    /** A problem on the launch screen (also mid-game: the stream stops and the screen comes back). */
    private void fail(String heading, String message) { fail(heading, message, false); }

    /**
     * RomM wasn't reached at all (the game's page, the start itself): which side is down (Reach), and with a network
     * here the connection test, which shows where it stops.
     */
    private void unreachable() {
        boolean off = Reach.offline(this);
        fail(Reach.heading(off, Device.hereCap(this)), Reach.message(off, Device.here(this), Device.hereCap(this)), !off);
    }

    // ---- no free spot: every console that runs this game is being played ---------------------------

    /** Waiting for a free spot looks again this often, for at most this long. */
    private static final long SPOT_EVERY_MS = 10_000, SPOT_WAIT_MS = 30 * 60_000L;
    /** "Wait for a free spot" is on: the start is asked again by itself until a spot is free (read on the work thread too). */
    private volatile boolean spotWaiting;
    private volatile long spotWaitFrom; // when the waiting began (elapsedRealtime ms)
    private Runnable spotAgain;         // the start to ask again (main thread; it runs on the work thread)
    private Runnable spotPosted;        // the look that waits on the work thread now, or null (main thread)
    /**
     * The waiting was stopped (Stop waiting, the app went behind, half an hour passed) and nothing was started since:
     * a look still on its way that gets a spot gives it back (claim).
     */
    private volatile boolean spotStopped;

    /**
     * RomM answered the start with "busy" and the game on it isn't ours: no free spot. Nothing is wrong and nobody is
     * named (who plays what is their business): the page says a spot frees up when someone quits, and offers to wait
     * for one. again: the same start, for the work thread. While waiting it is asked every SPOT_EVERY_MS; each "still
     * busy" comes back here. Nothing is claimed meanwhile, so Back leaves nothing behind; a look that gets a spot
     * after Stop waiting gives it back at once (claim); a game of our own found on the way still gets its own page.
     * Main thread.
     */
    private void noSpot(boolean draining, Runnable again) {
        if (isFinishing() || ending) return;
        spotAgain = again;
        if (spotWaiting) {
            boolean over = android.os.SystemClock.elapsedRealtime() - spotWaitFrom >= SPOT_WAIT_MS;
            if (inFront && !over) { // still none: look again soon
                if (!launch.showingProblem()) showWaiting(); // (a question on the way took the page: it is back)
                lookLater();
                return;
            }
            spotWaiting = false; // the app went behind, or half an hour passed: the page with the choices again
            spotStopped = true;
            DebugLog.add(this, DebugLog.EVENT, "Native stream: stopped waiting for a free spot (" + (over ? "30 minutes" : "the app is behind") + ")");
        }
        String what = platformName.isEmpty() ? "this game" : platformName + " games";
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Runnable> actions = new java.util.ArrayList<>();
        labels.add("Wait for a free spot");
        actions.add(this::waitForSpot);
        labels.add("Pick another game");
        actions.add(this::pickAnother);
        if (romJson != null && Library.worksOnThisTv(str(romJson, "platform_slug"))) {
            labels.add("Play on " + Device.here(this) + " instead");
            actions.add(this::playOnTvInstead);
        }
        labels.add("Back");
        actions.add(this::leave);
        launch.setVisibility(View.VISIBLE);
        statsShown();
        launch.showProblem("No free spot right now", draining
                        ? "A game that just ended is still shutting down on your server. A spot frees up in a moment."
                        : "Everything on your server that runs " + what + " is being played. Nothing is wrong: a spot frees up when someone quits.",
                labels.toArray(new String[0]), actions.toArray(new Runnable[0]));
    }

    /** "Wait for a free spot": the page says it is waiting, and the start is asked again until it goes through. */
    private void waitForSpot() {
        if (spotAgain == null || ending || isFinishing()) return;
        spotWaiting = true;
        spotStopped = false;
        spotWaitFrom = android.os.SystemClock.elapsedRealtime();
        DebugLog.add(this, DebugLog.EVENT, "Native stream: waiting for a free spot");
        showWaiting();
        lookLater();
    }

    private void showWaiting() {
        launch.setVisibility(View.VISIBLE);
        launch.showProblem("Waiting for a free spot", (gameName.isEmpty() ? "Your game" : gameName) + " starts by itself as soon as one frees up. "
                        + "Looking again every few seconds, for up to 30 minutes, while this page is open.",
                new String[]{"Stop waiting", "Pick another game"},
                new Runnable[]{() -> {
                    spotWaiting = false;
                    spotStopped = true;
                    if (spotPosted != null) work.removeCallbacks(spotPosted);
                    spotPosted = null;
                    DebugLog.add(this, DebugLog.EVENT, "Native stream: stopped waiting for a free spot (Stop waiting)");
                    if (spotAgain != null) noSpot(false, spotAgain);
                }, this::pickAnother});
    }

    /** The next look for a free spot, SPOT_EVERY_MS from now, on the work thread. Main thread. */
    private void lookLater() {
        final Runnable again = spotAgain;
        if (spotPosted != null) work.removeCallbacks(spotPosted);
        spotPosted = () -> {
            if (spotWaiting && !ending) again.run(); // (not when it was stopped meanwhile)
        };
        work.postDelayed(spotPosted, SPOT_EVERY_MS);
    }

    private void fail(String heading, String message, boolean test) {
        if (isFinishing() || phase() == StreamPhase.ENDING) return; // (on the way out: nothing to try again from here)
        problemPage(heading, message, test);
    }

    /**
     * The problem page, also after this screen ended the game itself for that problem (giveUp): a guest whose
     * connection never came used to stay on the loading page with no word at all (review 2026-12-08, #2).
     */
    private void problemPage(String heading, String message, boolean test) {
        if (isFinishing()) return;
        DebugLog.add(this, DebugLog.ERROR, "Native stream: " + heading + ": " + message);
        // a game still running here is saved first, unless RomM ended it (rule 8: a problem never throws progress
        // away; endSession knows a game RomM ended has nothing to save)
        if (playing) { endSession(true, "Error: " + message); playing = false; }
        if (picker != null) { root.removeView(picker); picker = null; }
        closeMenu();
        dismissLost();
        dismissIdle();
        spotWaiting = false;
        // your own game on your server: also another game, or this one on the TV when it plays here
        problem(heading, message, !guest() && romJson != null, test);
    }

    /**
     * The problem screen (board Problem): Try again · Pick another game (Consoles, playable ones) · Play on this TV
     * instead (when the game also runs here) · Back.
     */
    private void problem(String heading, String message, boolean more) { problem(heading, message, more, false); }

    /** The problem page's Connection test is open over this screen (nothing is claimed or playing under it). */
    private boolean testing;

    /** test: also Connection test (the server wasn't reached, and this device has a network). */
    private void problem(String heading, String message, boolean more, boolean test) {
        if (isFinishing()) return;
        spotWaiting = false; // (a page of another kind took the waiting page's place)
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<Runnable> actions = new java.util.ArrayList<>();
        labels.add("Try again");
        actions.add(this::retry);
        if (test) {
            labels.add("Connection test");
            actions.add(() -> { testing = true; startActivity(new Intent(this, ConnectionTestActivity.class)); });
        }
        if (more) {
            labels.add("Pick another game");
            actions.add(this::pickAnother);
            if (romJson != null && Library.worksOnThisTv(str(romJson, "platform_slug"))) {
                labels.add("Play on " + Device.here(this) + " instead");
                actions.add(this::playOnTvInstead);
            }
        }
        labels.add("Back");
        actions.add(this::leave);
        launch.setVisibility(View.VISIBLE);
        statsShown(); // the stats pill goes with the game (its tick has stopped: it would stay as it last read)
        launch.showProblem(heading, message, labels.toArray(new String[0]), actions.toArray(new Runnable[0]));
    }

    /** The library's Consoles, with the filter the player chose there (nothing claimed stays behind). */
    private void pickAnother() {
        endSession(false, "Pick another game");
        LibraryActivity.wantTab = 1;
        startActivity(new Intent(this, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    /** RomM's in-browser player on this TV, for a game that plays both ways. */
    private void playOnTvInstead() {
        endSession(false, "Play on this TV instead");
        Library.playOnTv(this, romId);
        finish();
    }

    /**
     * The stream can't be shown: free the console without saving (no game was running) and say so. A game gone
     * back into is left running instead (detach: no call to RomM): Try again goes back in, Back leaves it running.
     */
    private void giveUp(String heading, String message) {
        if (isFinishing()) return;
        if (reattached) detach(heading); // a game gone back into: left running, Try again goes back in
        else endSession(false, heading);
        problemPage(heading, message, false); // (fail() would say nothing: the game is ending now)
    }

    // ---- menu -------------------------------------------------------------------------------------

    /**
     * The game menu (boards GameMenu, GameMenuGuest): a sidebar over the game with only what this game's emulator
     * supports (RomM's stream config and the stream server's session context), and panels beside it (MenuSound,
     * MenuPlayers, MenuLinks). The game keeps running: RomM has no pause.
     */
    void openMenu() {
        if (panel != null) { closeMenu(); return; }
        if (ending) return; // saving to reopen the game, or quitting: nothing in the menu applies any more
        showMenu();
    }

    /**
     * Home on a touch controller (this device's own, a phone on this TV's page, a phone that scanned this TV's code):
     * the game menu opens, or closes when it is open. Home never reaches the game. Main thread.
     */
    void homePressed() {
        if (!playing || ending || !inFront) return; // loading, quitting, or another of our screens is over the game
        DebugLog.add(this, DebugLog.EVENT, "Game menu: Home on a touch controller");
        openMenu();
    }

    private void showMenu() {
        if (panel != null || ending) return;
        takePicture(); // what the player saw before the menu: the picture for a Save and quit or Quit without saving
        StreamInput held = input;
        if (held != null) held.releaseRemote(); // the menu takes the remote's key-ups from here
        final PlayMenu m = newMenu();
        panel = m;
        statsShown();
        final boolean host = !guest();
        // a message or someone asking to join is why the menu was opened: start on the Party tab, on the answer
        // (a chat line only when it is recent: an old one leaves the dot, not the opening tab)
        boolean fresh = unreadFrom || System.currentTimeMillis() - chatAt < 120_000;
        menuTab = unread && fresh || host && !asking.isEmpty() ? 1 : 0;
        pads.setSuspended(true);
        fillMenu(m);
        m.show(root);
        placePicture();
    }

    /** A game menu for the way the screen is held now (upright on a phone or tablet: the sheet), its closing wired. */
    private PlayMenu newMenu() {
        final PlayMenu m = new PlayMenu(this);
        m.compact();
        // a phone or tablet held upright: the menu is a sheet in the controller's place, the picture above it
        if (Device.touch(this) && root.getHeight() > root.getWidth()) m.sheet(menuHeight());
        m.onClose = () -> { if (panel == m) panel = null; statsShown(); soundRow = null; micRow = null; camRow = null; pads.setSuspended(false); root.requestFocus(); placePicture(); };
        return m;
    }

    /**
     * The phone turned with the game menu open: the menu is made again for the new way up (the sheet, or the sidebar),
     * on the same tab, in place of the old one. The old one goes without its closing (onClose): the controllers stay
     * held back, no seat or press is let go, and the picture is placed once for the new menu. The game runs on.
     */
    private void reopenMenuIfTurned() {
        PlayMenu old = panel;
        if (old == null || root == null || !old.isOpen() || old.sheet() == root.getHeight() > root.getWidth()) return; // done already
        reopenMenu();
    }

    private void reopenMenu() {
        menuResized = false;
        PlayMenu old = panel;
        if (old == null || ending || isFinishing()) return;
        old.onClose = null;
        old.close();
        PlayMenu m = newMenu();
        panel = m;
        fillMenu(m);
        m.show(root);
        DebugLog.add(this, DebugLog.EVENT, "Game menu: made again for the phone turned " + (m.sheet() ? "upright" : "sideways"));
        placePicture();
    }

    /**
     * Upright: the game menu sheet's height in px (StreamTouchPad.menuSheet): the controller's room, shown or hidden; on
     * a tablet up to half the screen, out of the empty room under the picture as it stands (placePicture: with the
     * controller hidden, nothing under it). The picture at the top never moves. With the controller up its bar stays,
     * on top of the sheet (StreamTouchPad.barOnly): the sheet leaves it its room, so on a phone the bar is where it was.
     */
    private int menuHeight() {
        int w = root.getWidth(), h = root.getHeight(), room = touchPad == null ? 0 : touchPad.room(w, h);
        boolean on = touchPad != null && touchPad.shown();
        float[] at = StreamTouchPad.place(w, h, topInset(), on ? room : 0, shown(on)[4]);
        return StreamTouchPad.menuSheet(room, h, at[1] + at[3], Device.tablet(this)) - (touchPad == null ? 0 : touchPad.barForMenu());
    }

    private int menuTab;       // the game menu's open tab: 0 Game, 1 Party
    private boolean unread;    // a message came in that the Party tab hasn't shown yet
    private String lastText;   // what lastFrom wrote
    private PlayMenu.Row micRow; // the Party tab's microphone switch (Y flips it)
    private PlayMenu.Row camRow; // the Party tab's camera switch

    /** LB / RB, or OK on a tab. */
    private void menuTab(int tab, boolean onTab) {
        PlayMenu m = panel;
        if (m == null || m.top() != null || tab == menuTab || tab < 0 || tab > 1) return;
        menuTab = tab;
        fillMenu(m);
        if (onTab) m.focusTab(); else m.ready();
    }

    /** The sidebar for the open tab. Game: this game and its picture. Party: who is here, talking, the party. */
    private void fillMenu(final PlayMenu m) {
        final boolean host = !guest();
        String other = getIntent().getStringExtra(EXTRA_JOIN_HOST);
        if (other == null || other.isEmpty()) other = inviteHost;
        // (no name: neutral, as the host may be anyone on this server; "friend" is for other servers)
        final String whose = other == null || other.isEmpty() ? "the host" : other;
        final String owner = whose.equals("the host") ? "the host's" : whose + "'s";
        m.clear();
        soundRow = null;
        micRow = null;
        camRow = null;
        if (menuTab == 1) { unread = false; if (notes != null) notes.read(); } // (the tab shows the lines)
        m.tabs(new String[]{"Game", "Party"}, menuTab, unread, i -> menuTab(i, true));
        m.setCover(coverArt);
        if (menuTab == 1) { partyTab(m, host, whose, owner); return; }

        // a short header: the game and two short lines (the cover and a row of faces took a fifth of the panel)
        long now = System.currentTimeMillis();
        String time = gameRunsAt <= 0 ? "Starting" : !host ? "you joined " + StreamScreens.duration(now - gameRunsAt) + " ago"
                : StreamScreens.duration(now - gameRunsAt) + StreamScreens.partOfDay(now);
        // the console and whose game on the first line, the time on the second (a long console name was cut off)
        m.header("", gameName.isEmpty() ? "Game menu" : gameName,
                StreamScreens.joinWords(BrowseUi.plainConsoleName(platformName), !host ? "in " + owner + " game" : null),
                time + (host && lastSavedAt > 0 ? " · saved " + StreamScreens.clock(lastSavedAt) : ""));

        m.resume(this::closeMenu);
        boolean states = playing && session.liveStates && host;
        final org.json.JSONArray discs = discFiles();
        boolean emu = "retroarch".equalsIgnoreCase(session.emulator) && roomUserToken != null && host;
        // RomM's swap-disc only where it says so; a multi-disc RetroArch game without it (Amstrad, PlayStation) still
        // changes discs in RetroArch's own menu, so the row is there and opens it
        boolean disc = host && discs.length() > 1 && (session.discSwap || session.manualDiscSwap || emu);
        if (states || disc || emu) m.head("Game");
        if (states) {
            m.row(Icons.I.SAVE, "Save state", "RomM keeps it", session.maxSlots > 0, LibraryUi.ROW_PLAIN, () -> stateAction(true));
            m.row(Icons.I.LOAD, "Load state", lastSavedAt > 0 ? StreamScreens.clock(lastSavedAt)
                            : startStateAt > 0 ? lower(StreamScreens.when(startStateAt)) : "your quick save",
                    session.maxSlots > 0, LibraryUi.ROW_PLAIN, () -> stateAction(false));
        }
        if (disc) {
            if (session.discSwap) m.row(Icons.I.DISC, "Swap disc", "Disc " + Math.min(currentDisc, discs.length()) + " of " + discs.length(),
                    true, LibraryUi.ROW_PLAIN, () -> showDiscs(discs));
            else if (emu) m.row(Icons.I.DISC, "Swap disc", "in the emulator menu", true, LibraryUi.ROW_PLAIN,
                    () -> { if (emuMenuOpen) { closeMenu(); Overlays.notice(this, root, DISC_CONTROL); } else emulatorMenu(DISC_CONTROL); });
            else m.row(Icons.I.DISC, "Swap disc", "in the emulator", false, LibraryUi.ROW_PLAIN,
                    () -> Overlays.notice(this, root, "This emulator changes discs from its own menu"));
        }
        if (emu) {
            m.row(Icons.I.MENU, emuMenuOpen ? "Close emulator menu" : "Emulator menu", emuMenuOpen ? "open now" : "RetroArch",
                    false, LibraryUi.ROW_PLAIN, this::emulatorMenu);
        }

        guestMenu = !host; // (no head of its own: one row under a head with its own name read as two things)
        soundRow = m.row(Icons.I.SLIDERS, "Picture & sound", soundSummary(), true, LibraryUi.ROW_PLAIN, this::showSound);
        // a phone or tablet: the controller on the screen (hide or show it: its bar has no Hide upright; its comfort)
        if (touchPad != null) m.row(Icons.I.PAD, "Controller", touchPad.shown() ? "on this screen" : "hidden", true, LibraryUi.ROW_PLAIN, this::showController);

        if (!host) {
            m.head("You are a guest");
            java.util.Set<Integer> seats = input == null ? new java.util.HashSet<>() : input.heldSlots();
            int seat = 0;
            for (int s : seats) if (seat == 0 || s < seat) seat = s;
            m.note("Saving, discs and opening to others are " + owner + ". "
                    + (seat > 0 ? "Your pad is player " + seat + "." : input != null && input.seats() == 0
                    ? "You're watching until " + whose + " gives you a seat."
                    : "You have a player seat." + (Device.tv(this) ? " " + nobodyWords() + "." : "")));
            m.whiteButton(Party.in() ? "Leave…" : "Leave " + owner + " game", () -> leaveAsk(owner));
            m.hints("OK", "Choose", "LB RB", "Game / Party", "Back", "Resume");
        } else {
            // in a party the host's quit takes everyone back to the party room: the button says so
            boolean room = partyGame && Party.in() && Party.hosting;
            if (room) m.bottomNote("Party room: saves, and everyone comes back with you");
            else if (roomTalk()) m.bottomNote("Quitting ends the game for everyone in it");
            m.whiteButton(room ? "Party room" : "Save and quit", this::saveAndQuit);
            m.quietDanger(room ? "Quit" : "Quit without saving", this::askQuit);
            m.hints("OK", "Choose", "LB RB", "Game / Party", "Back", "Resume");
        }
    }

    /**
     * The Party tab: the people side of a game in one place. Who holds which seat (the seats the stream really
     * gave), the last thing said with its answer, the party's next game, your microphone, and who may join.
     */
    private void partyTab(final PlayMenu m, final boolean host, String whose, String owner) {
        java.util.List<StreamParty.Person> here = party.whoIsHere();
        java.util.List<String> others = partyOthers(here);
        partyShown = StreamParty.shownAs(here, others);
        if (Party.in()) {
            int n = Party.members.size();
            m.header("", n <= 1 ? "Your party" : "Party of " + n, (Party.hosting ? "You host" : Party.host + " hosts") + " · " + (Party.open ? "open" : "invited people only"), null);
        } else {
            m.header("", others.isEmpty() ? "Just you" : others.size() == 1 ? "You and " + others.get(0) : "You and " + others.size() + " others",
                    !host ? "In " + owner + " game" : openToOthers ? "Others can join your game" : "Your game is closed to others", null);
        }

        PlayMenu.Row start = null;
        if (!asking.isEmpty() && host) {
            final String who = asking.get(0);
            start = m.row(Icons.I.PEOPLE, "Let " + who + " in", asking.size() > 1 ? "+" + (asking.size() - 1) + " more asking" : "asks to join",
                    false, PlayMenu.ROW_GREEN, () -> letIn(who));
            m.row(Icons.I.CLOCK, "Not now", "tells " + who, false, LibraryUi.ROW_PLAIN,
                    () -> { asking.remove(who); Notify.askDone(this, who); answer(who, false, "can't let you in right now"); closeMenu(); });
        }

        // always four lines, seat first: who holds it and with what, or a free seat (OK adds a player there)
        m.head("Seats");
        final boolean canWrite = Messages.canWrite(apiOrigin);
        for (StreamParty.Person x : here) if (x.seat <= 0) seatLine(m, 0, x, canWrite); // watching or talking: no seat number
        java.util.List<Integer> free = party.freeSeats(here);
        for (int n = 1; n <= 4; n++) {
            StreamParty.Person at = null;
            for (StreamParty.Person x : here) if (x.seat == n && at == null) at = x;
            final int seat = n;
            if (at != null) seatLine(m, n, at, canWrite);
            else if (free.contains(n)) m.seat(n, 0, null, n == free.get(0) ? "controller, phone or someone" : null, true, () -> party.addPlayer(seat));
        }
        // the conversation as it went: the party's chat, else this game's (the room, and what was written to you)
        final boolean room = roomTalk();
        m.head(partyTalk() ? "Chat · the party" : room ? "Chat · everyone in this game" : "Chat");
        final String me = Hangout.me();
        java.util.List<String[]> lines = partyTalk() ? Party.chat : talk;
        for (int i = Math.max(0, lines.size() - 4); i < lines.size(); i++) {
            String from = lines.get(i)[0];
            boolean mine = from == null || "You".equals(from) || me != null && from.equalsIgnoreCase(me);
            m.bubble(from, said(from, lines.get(i)[1]), mine);
        }
        if (lines.isEmpty()) m.note(partyTalk() || roomChat() ? "Nothing said yet." : "Messages from people on your server show here.");
        if (lastFrom != null && canWrite) {
            final String who = lastFrom;
            PlayMenu.Row reply = m.row(Icons.I.CHAT, "Reply to " + who, null, false, LibraryUi.ROW_PLAIN,
                    () -> { closeMenu(); Messages.reply(this, apiOrigin, who); });
            if (start == null && unreadFrom) start = reply;
        }
        unreadFrom = false;
        final boolean group = partyTalk() || roomChat(); // the party, or everyone in this game (on a phone alone too)
        final String groupName = partyTalk() ? "the party" : "everyone in this game";
        // where it lands, said plainly: a phone alone in its game is told nobody else is here yet (GameChat.roomName)
        final String groupTo = partyTalk() ? groupName : GameChat.roomName(party != null && party.roomHasOthers());
        if (group || canWrite) {
            m.row(Icons.I.CHAT, "Message", group ? (canWrite ? groupName + " or one person" : groupTo) : "someone on your server", true,
                    LibraryUi.ROW_PLAIN, () -> {
                        final Runnable toGroup = () -> { closeMenu(); Messages.pickText(this, "Say what to " + groupName + "?", this::chatSay); };
                        final Runnable toOne = () -> { closeMenu(); Messages.compose(this, apiOrigin, null); };
                        if (!group) toOne.run();
                        else if (!canWrite) toGroup.run();
                        else Ui.dialog(this, "Message who?").setItems(new String[]{partyTalk() ? "The party" : "Everyone in this game", "One person…"},
                                    (d, w) -> (w == 0 ? toGroup : toOne).run()).show();
                    });
        }
        final String to = group ? null : lastFrom; // one press: to the party or this game, else to who wrote last
        if (group || to != null && canWrite) {
            m.quick(Messages.REACTIONS, i -> {
                String r = Messages.REACTIONS[i];
                if (to == null) chatSay(r);
                else { Messages.sendTo(this, apiOrigin, to, r); talk.add(new String[]{"You", r}); }
                Overlays.notice(this, root, "Sent " + r + " to " + (to == null ? groupTo : to));
                redrawChat(); // the chat list above shows it now, the focus kept on the reaction
            });
            m.note("One press sends it to " + (to == null ? groupTo : to) + ".");
        }

        // talking out loud and being seen: one place (it was the Party tab, Players & invites and Picture & sound)
        m.head("Voice & camera");
        final boolean mic = LocalMedia.hasMic(this), cam = LocalMedia.hasCamera(this);
        if (mic) {
            final PlayMenu.Row[] r = new PlayMenu.Row[1];
            r[0] = m.switchRow(Icons.I.MIC, "Your microphone", "On", "Off", mineOn(false), () -> toggleMine(false, r[0]));
            micRow = r[0];
        }
        if (cam) {
            final PlayMenu.Row[] r = new PlayMenu.Row[1];
            r[0] = m.switchRow(Icons.I.CAMERA, "Your camera", "On", "Off", mineOn(true), () -> toggleMine(true, r[0]));
            camRow = r[0];
        }
        final String[] friends = { "Off", "Voices", "Cameras", "Voices + cameras" };
        final PlayMenu.Row fm = m.row(Icons.I.PEOPLE, Device.tv(this) ? "People on the TV" : "People on " + Device.here(this), friends[store.roomMedia()], false, LibraryUi.ROW_PLAIN, null);
        fm.view.setOnClickListener(v -> {
            int was = store.roomMedia(), next = was == 3 ? 1 : was == 1 ? 2 : was == 2 ? 0 : 3;
            store.setRoomMedia(next);
            if (party.roomMedia != null) party.roomMedia.setMode(next);
            fm.value.setText(friends[next]);
        });
        // where their cameras go and how see-through over the game (CameraPlace), on this device
        camsRow = m.row(Icons.I.CAMERA, "Others' cameras", camsSummary(), true, LibraryUi.ROW_PLAIN, this::showCameras);
        // only the phone page on the stream server's https address has Talk, mic and camera; this TV's own page plays
        final boolean talkPage = party.phonePage != null;
        if (!mic && !cam) m.note(Device.tv(this) ? "This TV has no microphone or camera." + (talkPage ? " Scan the code below to talk from your phone." : "")
                : Device.hereCap(this) + " has no microphone or camera." + (talkPage ? " Scan the code below to talk from another phone." : ""));

        // the phone code, always here: a phone that lost its page scans again
        final String link = party.phoneLink();
        if (link != null) m.add(m.qrBlock(Ui.qr(link, 360), "Phones", talkPage ? "Scan to play or talk" : "Scan to play", "Lost the page? Scan again.",
                () -> PlayMenu.bigQr(this, talkPage ? "Scan to play or talk from a phone" : "Scan to play from a phone", link)));
        // (drawn again when the check finds a code, or the page that can talk)
        if (!party.phoneProbed) Library.WORK.execute(() -> { party.findPhonePage(); main.post(() -> {
            if (panel == m && m.top() == null && menuTab == 1 && (link == null ? party.phoneLink() != null : party.phonePage != null)) { fillMenu(m); m.ready(); } }); });

        m.head("More");
        m.row(Icons.I.PEOPLE, "Players & invites", null, true, LibraryUi.ROW_PLAIN, party::showInvites);
        if (host) { // who may take a seat: with the seats
            final PlayMenu.Row open = m.switchRow(Icons.I.LOCK, "Others can join", "Open", "Closed", openToOthers, null);
            open.view.setOnClickListener(v -> othersCanJoin());
        }
        if (Party.in()) {
            m.row(Icons.I.PLAY, Party.hosting ? "Pick the next game" : "Suggest the next game",
                    Party.hosting ? "up next once this one ends" : "the host picks", false, LibraryUi.ROW_PLAIN,
                    () -> { closeMenu(); nextGame(); });
            m.row(Icons.I.PLUS, "Invite to the party", null, true, LibraryUi.ROW_PLAIN,
                    () -> { closeMenu(); PartyActivity.pickInvite(this); });
        }
        if (start != null) m.startOn(start);

        if (!host) m.whiteButton(Party.in() ? "Leave…" : "Leave " + owner + " game", () -> leaveAsk(owner));
        else if (Party.in()) m.quietDanger(Party.hosting ? "End the party" : "Leave the party", () -> leaveParty(host));
        if (mic) m.hints("OK", "Choose", "Y", "Microphone", "LB RB", "Game / Party", "Back", "Resume");
        else m.hints("OK", "Choose", "LB RB", "Game / Party", "Back", "Resume");
    }

    /** What was written to you in this game (and the reactions you sent back): the Chat when you are not in a party. */
    private final java.util.List<String[]> talk = new java.util.ArrayList<>();
    private boolean unreadFrom; // the menu was opened for a message: it starts on Reply

    /** One seat line: "P2  Sam  on their own screen" (a TV or a phone of theirs). OK on someone else writes to them. */
    private void seatLine(PlayMenu m, int n, final StreamParty.Person x, boolean canWrite) {
        String v = x.value == null ? (x.you ? null : "on their own screen") : x.value;
        if (n > 0 && v != null && v.startsWith("player ")) { int dot = v.indexOf(" · "); v = dot < 0 ? null : v.substring(dot + 3); }
        // (a phone on this TV's Wi-Fi carries a name typed on it, not an account: nobody to write to)
        boolean phone = x.value != null && (x.value.equals("phone") || x.value.endsWith(" · phone"));
        Runnable write = x.you || !canWrite || x.local || phone ? null
                : () -> { closeMenu(); Messages.message(this, apiOrigin, x.name); };
        if (n > 0) m.seat(n, x.color, x.name, v, false, write);
        else { PlayMenu.Row r = m.seat(0, x.color, x.name, v, false, write); ((android.widget.TextView) r.view.getChildAt(0)).setText("–"); }
    }

    /** From the Party tab. The host ends it for everyone; a member in the party's game leaves that game with it. */
    private void leaveParty(final boolean host) {
        if (!Party.in()) return;
        final boolean hosting = Party.hosting, out = partyGame && !host;
        Dlg.confirm(this, hosting ? "End the party for everyone?" : "Leave the party?",
                hosting ? "Everyone in it goes back to their own screens" + (partyGame ? ", out of this game too" : "") + ". Your game keeps running."
                        : out ? "You leave " + Party.host + "'s game too. The party goes on without you."
                        : "It goes on without you. Your game keeps running.",
                "Stay in the party", hosting ? "End the party" : "Leave the party", true, () -> {
                    closeMenu();
                    Party.leave();
                    Party.gameScreenOut(this); // (a guest's hooks)
                    Party.leftGame();          // (and the host's game: out of it too)
                    partyGame = false; // nothing of the party's to tidy when this game ends
                    DebugLog.add(this, DebugLog.EVENT, "Native stream: " + (hosting ? "party ended" : "party left") + " from the game menu");
                    if (out) { endSession(false, "Left the party"); finish(); }
                });
    }

    private PlayMenu.Row soundRow; // the sidebar's Picture & sound row: its summary follows the panel's changes
    private boolean guestMenu;     // the open menu is a guest's (summary without the picture setting, as drawn)
    String inviteHost;             // a friend's game from an invite link: their name
    volatile String invitePublicId = ""; // ...and our own line in its room, from the seat the link gave us
    volatile String inviteName = "";     // ...and the name we say there (guestName), "" when we have none
    volatile boolean inviteWatching;     // ...a watcher's link: no player seat ever comes
    private String inviteConsole = "";   // ...its console's slug when the link named it (the phone page's form), else ""

    /** The game's console (RomM's slug; a friend's game from a link: the one it named, else ""): its face and shape. */
    String consoleSlug() { return romJson != null ? romJson.optString("platform_slug") : inviteConsole; }
    private long startStateAt;     // the save state this game started from (Load state's value until you save)
    private volatile int currentDisc = 1;   // the disc in the console (the one it started on, then the last one swapped to)
    private int pickedDisc;        // "Start on another disc": the disc file this start names (RomM file id), 0 none

    private String displayEmulator() {
        String e = session.label != null && !session.label.isEmpty() ? session.label : emulator;
        return "retroarch".equalsIgnoreCase(e) ? "RetroArch" : e;
    }

    /** "100% · Lowest delay · stats Simple". */
    private String soundSummary() {
        String[] levels = { "Off", "Simple", "Detailed" };
        return (volumePct == 0 ? "Muted" : volumePct + "%") + (guestMenu ? "" : " · " + (store.smoothPacing() ? "Smooth" : "Lowest delay"))
                + " · stats " + levels[store.statsLevel()];
    }

    /** Others can join: a running game opens only by saving and starting again (RomM decides it at the start). */
    private void othersCanJoin() {
        if (opennessUnknown) {
            Overlays.notice(this, root, "Started on another device: Others can join can't be changed here");
            return;
        }
        if (openToOthers && partyGame) {
            Overlays.notice(this, root, "A party game stays open to the party");
            return;
        }
        if (!session.liveStates) {
            Overlays.notice(this, root, openToOthers ? "This console can't restart a running game. Quit, then start it with Others can join off."
                    : "This console can't reopen a running game. Start it with Others can join on.");
            return;
        }
        if (openToOthers) {
            Dlg.confirm(this, "Close your game to others?",
                    "Yosemite Arcade saves, then starts the game again with joining off. It takes about 10 seconds, and the people who joined drop out.",
                    "Not now", "Save and restart", false, () -> restartJoinable(false));
            return;
        }
        Dlg.confirm(this, "Open your game to others?",
                "Yosemite Arcade saves, then starts the game again with joining on. It takes about 10 seconds"
                        + (party.roomHasOthers() ? ", and phones playing from its code scan the new one." : "."),
                "Not now", "Save and restart", false, this::reopenForOthers);
    }

    /** Picture & sound (board MenuSound): volume (remembered), picture pacing, frame rate, stats, people on the TV. */
    private void showSound() {
        final PlayMenu m = panel;
        if (m == null) return;
        PlayMenu.Panel p = m.panel("Picture & sound", "For this game and the next ones.");
        p.hints("OK", "Change", "Left Right", "Volume", "Back", "Game menu");
        final PlayMenu.Row[] vol = new PlayMenu.Row[1];
        vol[0] = p.slider(Icons.I.SOUND, "Volume", volumePct, by -> setVolume(volumePct + by * 10, vol[0]),
                () -> setVolume(volumePct > 0 ? 0 : (unmutedPct > 0 ? unmutedPct : 100), vol[0]));
        p.head("Picture");
        final PlayMenu.Row pic = p.row(Icons.I.PICTURE, "Picture", store.smoothPacing() ? "Smooth" : "Lowest delay", false, LibraryUi.ROW_PLAIN, null);
        pic.view.setOnClickListener(v -> {
            store.setSmoothPacing(!store.smoothPacing());
            // the picture's pacing is set when the stream starts: a change shows from the next game on
            pic.value.setText((store.smoothPacing() ? "Smooth" : "Lowest delay") + (store.smoothPacing() != pacedNow ? " · next game" : ""));
            summary();
        });
        // measured (QueueWait, a Wi-Fi TV): Smooth's frames wait about 20 ms, one or two in line; Lowest delay hands each
        // to the screen at once, which shows it at the next refresh: about 10 ms sooner on average
        p.note("Smooth holds one or two frames (about 20 ms) and shows one per screen refresh, so motion stays even when "
                + "Wi-Fi delivers frames in bunches.");
        p.note("Lowest delay holds none: each frame is shown the moment it is ready, about 10 ms sooner. Motion can look "
                + "uneven when frames come in bunches.");
        final PlayMenu.Row fr = p.row(Icons.I.GAUGE, "Frame rate", frameLabel(), false, LibraryUi.ROW_PLAIN, null);
        fr.view.setOnClickListener(v -> {
            boolean auto = !store.frameRateAuto();
            store.setFrameRateAuto(auto);
            video.autoRate = auto;
            fr.value.setText(frameLabel());
        });
        final String[] levels = { "Off", "Simple", "Detailed" };
        final PlayMenu.Row st = p.row(Icons.I.INFO, "Stats on screen", levels[store.statsLevel()], false, LibraryUi.ROW_PLAIN, null);
        st.view.setOnClickListener(v -> {
            int l = (store.statsLevel() + 1) % 3;
            store.setStatsLevel(l);
            statsView.setLevel(l);
            st.value.setText(levels[l]);
            main.removeCallbacks(statsTick);
            main.post(statsTick);
            summary();
        });
        m.push(p);
    }

    private PlayMenu.Row camsRow; // the Party tab's Others' cameras

    /** "Auto · 75%": Others' cameras and their opacity over the game, as set on this device. */
    private String camsSummary() {
        return CameraPlace.LAYOUT_NAMES[store.camLayout()] + " · " + store.camOpacity() + "%" + (store.camFade() ? "" : " · no fading");
    }

    /**
     * The Party tab's Others' cameras: where they go where there is no free space beside or under the game, how
     * see-through over it, and whether a quiet one fades. Each a choice of a few (one pill cut in sections); a change
     * places them again at once. For this device, kept for the next games.
     */
    private void showCameras() {
        final PlayMenu m = panel;
        if (m == null) return;
        PlayMenu.Panel p = m.panel("Others' cameras", "Room beside or under the game comes first. Where there is none:");
        p.hints("OK", "Choose", "Back", "Game menu");
        View where = choices(m, CameraPlace.LAYOUT_NAMES, store.camLayout(), i -> { store.setCamLayout(i); camsChanged(); });
        p.add(where);
        p.note("Auto: over the game while one person plays on " + Device.here(this) + ", in a strip once two or more do,"
                + " so nobody's part of a split screen is covered. In a strip the picture gets a little smaller.");
        p.head("Camera opacity over the game");
        String[] pct = new String[CameraPlace.OPACITY.length];
        int at = 0;
        for (int i = 0; i < pct.length; i++) {
            pct[i] = CameraPlace.OPACITY[i] + "%";
            if (CameraPlace.OPACITY[i] == store.camOpacity()) at = i;
        }
        p.add(choices(m, pct, at, i -> { store.setCamOpacity(CameraPlace.OPACITY[i]); camsChanged(); }));
        p.head("Fade quiet cameras");
        p.add(choices(m, new String[]{"On", "Off"}, store.camFade() ? 0 : 1, i -> { store.setCamFade(i == 0); camsChanged(); }));
        p.note("A camera over the game drops to half while that person says nothing; talking brings it back."
                + " Cameras beside or under the game are always solid.");
        if (where instanceof ViewGroup) p.first = ((ViewGroup) ((ViewGroup) where).getChildAt(0)).getChildAt(store.camLayout());
        m.push(p);
    }

    /** A choice of a few in a game menu panel: one pill cut into sections (LibraryUi.seg), lined up with the rows. */
    private View choices(PlayMenu m, String[] names, int on, Ui.ChoiceListener l) {
        LinearLayout seg = m.ui.seg(names, on, l);
        LinearLayout box = new LinearLayout(this);
        int in = Look.inset(this);
        box.setPadding(m.px(25) - in, 0, m.px(25) - in, m.px(6));
        box.setClipChildren(false);
        box.setClipToPadding(false);
        box.addView(seg, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }

    /** A camera setting changed: the Party tab's line says so and the tiles are placed again now. */
    private void camsChanged() {
        if (camsRow != null && camsRow.value != null) camsRow.value.setText(camsSummary());
        RoomMedia rm = party == null ? null : party.roomMedia;
        if (rm != null) rm.settingsChanged();
        DebugLog.add(this, DebugLog.EVENT, "Cameras: " + camsSummary());
    }

    /**
     * The game menu's Controller panel (a phone or tablet): the controller on this screen hidden or back, and its
     * comfort, kept for this device (Store.padLift, padSpread, padBuzz, padSee): how high the upright face sits, how far
     * in from the edges its buttons sit, how strongly a press buzzes, how see-through the sideways face is. A row's tap goes to its next choice.
     */
    private void showController() {
        final PlayMenu m = panel;
        final StreamTouchPad tp = touchPad;
        if (m == null || tp == null) return;
        PlayMenu.Panel p = m.panel("Controller", "The controller on this screen. Kept for " + Device.here(this) + ".");
        p.hints("OK", "Change", "Back", "Game menu");
        final boolean shown = tp.shown();
        p.row(Icons.I.PAD, shown ? "Hide controller" : "Show controller", shown ? "a tap on the picture brings it back" : "",
                false, LibraryUi.ROW_PLAIN, () -> { closeMenu(); if (shown) tp.hide(); else tp.show(); });
        p.head("Comfort");
        final PlayMenu.Row lift = p.row(Icons.I.PHONE, "Height", TouchFace.LIFT_NAMES[store.padLift()], false, LibraryUi.ROW_PLAIN, null);
        lift.view.setOnClickListener(v -> {
            store.setPadLift((store.padLift() + 1) % TouchFace.LIFT_NAMES.length);
            lift.value.setText(TouchFace.LIFT_NAMES[store.padLift()]);
        });
        p.note("Held upright: higher puts the buttons further from the bottom edge, easier on a tall phone.");
        final PlayMenu.Row spread = p.row(Icons.I.PAD, "Spread", TouchFace.SPREAD_NAMES[store.padSpread()], false, LibraryUi.ROW_PLAIN, null);
        spread.view.setOnClickListener(v -> {
            store.setPadSpread((store.padSpread() + 1) % TouchFace.SPREAD_NAMES.length);
            spread.value.setText(TouchFace.SPREAD_NAMES[store.padSpread()]);
        });
        p.note("Where the buttons sit across the screen: wide at the edges, auto a thumb's reach in, close nearer the middle.");
        final PlayMenu.Row buzz = p.row(Icons.I.GAUGE, "Press buzz", TouchFace.BUZZ_NAMES[store.padBuzz()], false, LibraryUi.ROW_PLAIN, null);
        buzz.view.setOnClickListener(v -> {
            store.setPadBuzz((store.padBuzz() + 1) % TouchFace.BUZZ_NAMES.length);
            buzz.value.setText(TouchFace.BUZZ_NAMES[store.padBuzz()]);
            tp.comfort(); // (and how it feels now)
        });
        final PlayMenu.Row see = p.row(Icons.I.PICTURE, "Over the game", TouchFace.SEE_NAMES[store.padSee()], false, LibraryUi.ROW_PLAIN, null);
        see.view.setOnClickListener(v -> {
            store.setPadSee((store.padSee() + 1) % TouchFace.SEE_NAMES.length);
            see.value.setText(TouchFace.SEE_NAMES[store.padSee()]);
        });
        p.note("Held sideways the buttons lie over the picture: fainter shows more of the game, solid is easier to find.");
        m.push(p);
    }

    private int unmutedPct; // the volume before OK muted it
    private boolean pacedNow; // the picture pacing this stream started with (VideoPipe keeps it until the next game)

    private void setVolume(int pct, PlayMenu.Row row) {
        pct = Math.max(0, Math.min(100, pct));
        if (pct == 0 && volumePct > 0) unmutedPct = volumePct;
        volumePct = pct;
        audio.setVolume(pct);
        if (pct > 0) UiPrefs.setStreamVolume(this, pct); // mute is for this game only: the next one doesn't start silent
        if (row != null) PlayMenu.setLevel(row, pct);
        summary();
    }

    private void summary() { if (soundRow != null) soundRow.value.setText(soundSummary()); }

    private String frameLabel() {
        return store.frameRateAuto() ? "Auto · game " + (video.game30() ? 30 : 60) : "60";
    }

    /** From the game: the party's next game. The host picks (suggestions first), anyone else suggests. */
    private void nextGame() {
        final java.util.List<Library.Game> games = new java.util.ArrayList<>();
        final java.util.List<String> names = new java.util.ArrayList<>();
        if (Party.hosting) for (org.json.JSONObject o : Party.suggested) {
            games.add(Party.gameOf(o));
            names.add(o.optString("rom_name") + "  ·  suggested by " + Party.byLine(o));
        }
        LibraryActivity.Data d = LibraryActivity.lastData();
        if (d != null) {
            java.util.List<Library.Game> all = new java.util.ArrayList<>(d.played);
            all.addAll(d.favorites);
            for (Library.Game g : all) {
                if (games.size() >= 16) break;
                if (!Library.isStreamed(g.platform) || g.id == romId) continue;
                boolean dup = false;
                for (Library.Game x : games) dup |= x.id == g.id;
                if (dup) continue;
                games.add(g);
                names.add(g.name + (Party.isSuggested(g.id) ? "  ·  suggested by " + Party.byLine(Party.suggestion(g.id)) : ""));
            }
        }
        if (games.isEmpty()) { Overlays.notice(this, root, "No streamed games to pick from yet: use the party screen after this game"); return; }
        Ui.dialog(this, Party.hosting ? "Next game for the party" : "Suggest the next game")
                .setItems(names.toArray(new String[0]), (dl, w) -> {
                    Library.Game g = games.get(w);
                    if (Party.hosting) { Party.pick(g); Overlays.notice(this, root, g.name + " is up next for the party"); }
                    else { Party.suggest(g); Overlays.notice(this, root, "Suggested " + g.name + " to " + Party.host); }
                }).show();
    }

    /** People on your server: an invite to this game (opens it to others first when it isn't). */
    void invitePeople() {
        if (!openToOthers) { othersCanJoin(); return; }
        Messages.Invite v = new Messages.Invite();
        v.romId = romId;
        v.game = gameName == null || gameName.isEmpty() ? "a game" : gameName;
        v.platform = session.platform;
        v.container = session.container;
        closeMenu();
        Messages.compose(this, apiOrigin, v);
    }

    private PlayMenu.Row askingFor; // the switch waiting for Android's "allow the microphone / camera?"

    boolean mineOn(boolean cam) {
        LocalMedia mine = party.mine;
        return mine != null && (cam ? mine.camOn() : mine.micOn());
    }

    void toggleMine(boolean cam, PlayMenu.Row row) {
        LocalMedia mine = party.mine;
        if (mine == null) { Overlays.notice(this, root, "Your " + (cam ? "camera" : "mic") + " can go on once the game's room is connected"); return; }
        boolean on = !(cam ? mine.camOn() : mine.micOn());
        String perm = cam ? android.Manifest.permission.CAMERA : android.Manifest.permission.RECORD_AUDIO;
        if (on && !LocalMedia.allowed(this, perm)) {
            askingFor = row;
            requestPermissions(new String[]{perm}, cam ? 42 : 41);
            return;
        }
        setMine(cam, on, row);
    }

    /**
     * The game's room is in: your mic and camera start as you left them (Store: a phone on until you turned one off, a
     * TV off until turned on; a party and its games share one state). A phone asks Android the first time, and
     * nothing starts until it is answered: no mic live while the question covers the bar that would show it. Then
     * it says once that they are on. Main thread.
     */
    void startMine(LocalMedia mine) {
        // the player stepped away before the room was in: nothing starts in the background (Android refuses the
        // camera there, and a mic would send whatever they went to); they start when the player is back (comeBack)
        if (awayAt != 0) { mineWaits = true; return; }
        String[] ask = LocalMedia.startAsk(this, false);
        if (ask.length > 0) { requestPermissions(ask, LocalMedia.START_ASK); return; } // (both start once answered)
        mineStart(mine);
    }

    /** Android answered startMine's question: what it allowed starts, a refusal stays off quietly (and is remembered). */
    private void startAnswered(String[] permissions, int[] results) {
        LocalMedia.startAsked(this, permissions, results);
        LocalMedia mine = party == null ? null : party.mine;
        if (mine == null || ending) return;
        mineStart(mine);
    }

    /** Your mic and camera as you left them (what is already on stays), then the bar and the notice say so. */
    private void mineStart(LocalMedia mine) {
        if (!mine.micOn()) { // the event log says why it starts off
            String micWhy = LocalMedia.micOff(this);
            DebugLog.add(this, DebugLog.EVENT, "Your mic: " + (micWhy == null ? "on at the start" : "off (" + micWhy + ")"));
            if (micWhy == null) mine.setMic(true);
        }
        if (!mine.camOn() && store.sendCam() && LocalMedia.allowed(this, android.Manifest.permission.CAMERA)) mine.setCam(true);
        mineStarted();
    }

    /** A phone: once a game (a party's games: once for the whole party) the notice that your mic or camera is on. */
    private void mineStarted() {
        if (touchPad != null) touchPad.media();
        if (!Device.touch(this) || ending) return;
        // the bar's words when the controller is or will be on screen (it comes up as the game runs, MediaStart.where)
        boolean controller = false;
        for (int s = 0; s < PadBridge.SLOTS && pads != null; s++) controller |= pads.present(s);
        int where = MediaStart.where(touchPad != null && touchPad.started(), touchPad != null && touchPad.shown(), controller);
        String t = MediaStart.notice(mineOn(false), mineOn(true), where);
        if (t == null || !MediaStart.first(Party.in() ? "party:" + Party.id : "game:" + startedAt)) return;
        if (notes != null) notes.notice(t, 5000, false, null, true); // (once: kept until seen)
        else Overlays.notice(this, root, t);
    }

    private void setMine(boolean cam, boolean on, PlayMenu.Row row) {
        LocalMedia mine = party.mine;
        if (mine == null) return;
        boolean ok = cam ? mine.setCam(on) : mine.setMic(on);
        store.chose(cam, on, ok);
        if (on && !ok) Overlays.notice(this, root, mine.problem);
        else if (on) Overlays.notice(this, root, cam ? "Your camera is on: the others see you" : "Your mic is on: the others hear you");
        if (row != null && row.sw != null) row.sw.show(mineOn(cam), true);
        if (touchPad != null) touchPad.media(); // the controller's bar shows Mic and Camera on or off
        DebugLog.add(this, DebugLog.EVENT, (cam ? "Your camera " : "Your mic ") + (on && ok ? "on" : "off"));
    }

    /** The mic or camera went off by itself (LocalMedia.Sink.stopped): the menu's switches and the controller's bar say so. */
    void mineChanged() {
        if (micRow != null && micRow.sw != null) micRow.sw.show(mineOn(false), true);
        if (camRow != null && camRow.sw != null) camRow.sw.show(mineOn(true), true);
        if (touchPad != null) touchPad.media();
    }

    // ---- news over the game: a TV's corner cards, a phone's message strip (PhoneNotes) ----

    /** A phone or tablet: messages and notices in the one strip, never over the controller. Null on a TV. */
    private PhoneNotes notes;

    @Override public PhoneNotes notes() { return notes; }

    /**
     * News over the running game. A TV: the corner card (PlayingWatch.gameCard). A phone or tablet: the message strip,
     * never over the controller: a person's line is a message; anything else is a notice of one line (an ask to join
     * opens the game menu's Party tab on a tap, where it is answered). Main thread.
     */
    private void card(String eyebrow, String who, String title, String sub, String hint, long ms) {
        if (notes == null) { PlayingWatch.gameCard(this, eyebrow, who, title, sub, hint, ms); return; }
        boolean said = sub != null && !sub.isEmpty();
        if (who != null && who.equals(title) && said) { // a message, a party line
            notes.message(who, sub, "PARTY".equals(eyebrow) ? NoteQueue.PARTY : NoteQueue.GAME);
            return;
        }
        if ("ASK TO JOIN".equals(eyebrow)) { notes.notice(title + "  ·  tap to answer", ms, false, this::toPartyTab); return; }
        // the party's own news ("Sam joined the party") is its words; else the title and what it is about
        notes.notice(who == null && "PARTY".equals(eyebrow) && said ? sub : said ? title + "  ·  " + sub : title, ms, false, null);
    }

    /**
     * A notice said only once (UiPrefs.once): a TV's corner card; a phone's strip, in its own words with what to do
     * (the card's hint), kept until it was seen (NoteQueue: never grows old, comes back after a line). Main thread.
     */
    private void onceCard(String eyebrow, String title, String sub, String hint, String strip) {
        if (notes == null) PlayingWatch.gameCard(this, eyebrow, null, title, sub, hint, 12_000);
        else notes.notice(strip, NoteQueue.KEPT_MAX_MS, false, null, true);
    }

    /** A chat line from someone else (the game's room, a phone on this TV's Wi-Fi), as it comes in. Main thread. */
    void lineIn(String from, String text) {
        if (notes != null) notes.message(from, text);
        else Overlays.notice(this, root, from + ":  " + text);
    }

    /** The game menu on its Party tab (an ask to join is answered there). */
    private void toPartyTab() {
        if (!phase().inGame()) return;
        if (panel == null) openMenu(); // (it opens on Party for an ask, or a fresh message)
        else menuTab(1, false);
    }

    /** The bar's right edge moved (the page laid it out after a turn): the strip goes beside it, never over it. Main thread. */
    void barMoved() {
        if (notes != null) notes.place();
    }

    /** The bar's chat opened or closed (TouchFace): open, its lines are read and the strip steps aside. Main thread. */
    void chatShown(boolean on) {
        if (notes != null) notes.chat(on);
    }

    private final PhoneNotes.Host noteHost = new PhoneNotes.Host() {
        @Override public int[] slot() { return noteSlot(); }
        @Override public boolean chatOpen() { return touchPad != null && touchPad.chatOpen(); }
        @Override public void openChat() {
            // the bar's chat (the menu closes first); with the controller hidden, the game menu's Party tab
            if (!phase().inGame()) return;
            if (touchPad == null || !touchPad.shown()) { toPartyTab(); return; }
            if (panel != null) closeMenu();
            main.post(() -> { if (touchPad != null && !ending) touchPad.openChat(); });
        }
        @Override public void unread(int n) { if (touchPad != null) touchPad.unread(n); }
        // the bar's chat (and the menu's Party tab) list the party's chat, or the game's own (chatLines)
        @Override public int chatConv() { return partyTalk() ? NoteQueue.PARTY : NoteQueue.GAME; }
        // a line the chat doesn't list (a private message in a party's game, a party line in a game with a guest)
        @Override public void openElsewhere() { toPartyTab(); }
    };

    /**
     * Where the message strip goes now (PhoneNotes.Host.slot). Stacked (upright, an open Fold): just above what lies
     * at the bottom (the controller's bar, the game menu's sheet; with neither, near the screen's foot), under the
     * picture, and above a DS's lower screen while it is touched by finger. Sideways: at the top in the middle, beside
     * the bar and clear of others' cameras (no face has a button that high). None while a dialog is up, or while the
     * menu's sidebar lies over the game sideways (its Party tab has the lines). Main thread.
     */
    private int[] noteSlot() {
        if (root == null || isFinishing() || Dlg.topFor(this) != null) return null;
        int w = root.getWidth(), h = root.getHeight();
        if (w <= 0 || h <= 0) return null;
        int gap = Ui.dp(this, 8), edge = Ui.dp(this, 16), want = Ui.dp(this, 560);
        boolean stack = touchPad != null ? touchPad.stacked(w, h) : h > w || Device.nearSquare(w, h);
        if (stack) {
            int taken = panel != null && panel.sheet() ? panel.sheetHeight() + (touchPad == null ? 0 : touchPad.barOver())
                    : touchPad == null ? 0 : touchPad.taken(w, h);
            int foot = h - (taken > 0 ? taken + gap : Ui.dp(this, 48));
            int zone = touchPad == null ? -1 : touchPad.zoneTop();
            if (zone >= 0) foot = Math.min(foot, zone - gap); // (a finger on the lower screen is the game's)
            int[] x = NoteQueue.across(w, edge, w - edge, want);
            return new int[]{x[0], x[1], foot, PhoneNotes.BOTTOM};
        }
        if (panel != null) return null;
        int top = topInset() + gap, from = edge, to = w - edge;
        int bar = touchPad == null ? 0 : touchPad.barRight();
        if (bar < 0) return null; // the bar is there, but not yet where (TouchFace.Sink.barMoved places it again)
        if (bar > 0) from = Math.max(from, bar + gap);
        RoomMedia rm = party == null ? null : party.roomMedia;
        if (rm != null) to = Math.min(to, Math.round(rm.leftOfTiles(top, top + Ui.dp(this, 36))) - gap);
        int[] x = NoteQueue.across(w, from, to, want);
        return x[1] < Ui.dp(this, 120) ? null : new int[]{x[0], x[1], top, PhoneNotes.TOP};
    }

    // ---- the chat on a phone's controller bar (StreamTouchPad) ----

    /** The conversation as the menu's Party tab shows it, last lines: [[from, text, mine]...]. Main thread. */
    String chatLines() {
        org.json.JSONArray out = new org.json.JSONArray();
        String me = Hangout.me();
        // (asked from the page's thread while the main thread adds lines: a copy; one that fails is asked again)
        java.util.List<String[]> lines = new java.util.ArrayList<>(partyTalk() ? Party.chat : talk);
        for (int i = Math.max(0, lines.size() - 8); i < lines.size(); i++) {
            String from = lines.get(i)[0];
            boolean mine = from == null || "You".equals(from) || me != null && from.equalsIgnoreCase(me);
            out.put(new org.json.JSONArray().put(from == null ? "You" : from).put(said(from, lines.get(i)[1])).put(mine));
        }
        return out.toString();
    }

    /** A chat line as shown: words in quotes, a reaction as it is, and the party's own news ("Sam joined") plain. */
    private static String said(String from, String text) {
        return from != null && from.isEmpty() ? text : Messages.shown(text);
    }

    /** Someone is there to hear or see you: a party, or others in this game. Main thread. */
    boolean peopleHere() { return Party.in() || party != null && party.roomHasOthers(); }

    /**
     * There is someone to talk to (a phone's controller bar shows Chat then): people here, or someone who wrote and
     * can be written back. Alone, the bar stays quiet; the menu's Party tab has the chat all the same.
     */
    boolean chatSomeone() { return peopleHere() || lastFrom != null && Messages.canWrite(apiOrigin); }

    /** Who a line goes to, here and in the menu: the party, else everyone in this game (the stream room), else whoever
     *  wrote last; null = nobody yet. */
    String chatTo() {
        if (partyTalk()) return "the party";
        if (roomChat()) return GameChat.roomName(party.roomHasOthers()); // (alone: says nobody else is here yet)
        return lastFrom != null && Messages.canWrite(apiOrigin) ? lastFrom : null;
    }

    /** The game's room takes the chat (GameChat): someone else shares this game, or a phone has nobody else to write to. */
    private boolean roomChat() {
        return GameChat.to(partyTalk(), party != null && party.room != null, party != null && party.roomHasOthers(),
                Device.touch(this), lastFrom != null && Messages.canWrite(apiOrigin)) == GameChat.ROOM;
    }

    /**
     * The conversation in this game is the party's: in a party, and this is the party's game, or nobody else shares
     * this one (a game of my own with a guest who came by link talks in its room).
     */
    private boolean partyTalk() { return Party.in() && (partyGame || party == null || !party.roomHasOthers()); }

    /** Someone else shares this game and it isn't the party's: the game's own chat is the conversation. */
    private boolean roomTalk() { return !partyTalk() && party != null && party.roomHasOthers(); }

    /**
     * This TV runs the party's game: it is the one link between the party's chat and the game's own (its stream
     * room: phones on the server's page, people who came by link; its own phones hear the party anyway). Only the
     * host's TV, so no line goes round between TVs.
     */
    boolean bridgesParty() { return partyGame && !guest() && Party.in(); }

    /** While a line from the room goes into the party's chat (it comes back as a party line: not sent to the room again). */
    private boolean bridgingIn;

    /** A party line to the game's room (the host's TV in the party's game). Main thread. */
    private void toRoom(String text) {
        RoomLink r = party == null ? null : party.room;
        if (r != null && party.roomHasOthers()) r.chat(text);
    }

    /** Sends a line typed on the phone or picked in the menu, to whoever chatTo() names. Main thread. */
    void chatSay(String text) {
        text = text == null ? "" : text.trim();
        if (text.isEmpty()) return;
        if (partyTalk()) { Party.say(text); if (bridgesParty()) toRoom(text); }
        else if (roomChat()) { party.sayToRoom(text); talk.add(new String[]{"You", text}); }
        else if (chatTo() != null) { Messages.sendTo(this, apiOrigin, lastFrom, text); talk.add(new String[]{"You", text}); }
    }

    /** A line said in this game's room (another player, a phone): the conversation shows it. Main thread. */
    void heard(String from, String text) { heard(from, text, false); }

    /**
     * The same; phoneHere: written on a phone on this TV's Wi-Fi. In the party's game on the host's TV the party
     * reads it too (a party member's own lines reach the party themselves).
     */
    void heard(String from, String text, boolean phoneHere) {
        talk.add(new String[]{from, text});
        if (bridgesParty() && !Party.has(from)) {
            bridgingIn = true;
            try { if (phoneHere) Party.sayFromPhone(from, text); else Party.sayFromRoom(from, text); }
            finally { bridgingIn = false; }
            return; // (its party card is the notice)
        }
        chatIn(from);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        Pairing.onPermission(this, code, results);
        if (code == LocalMedia.START_ASK) { startAnswered(permissions, results); return; }
        if (code != 41 && code != 42) return;
        boolean granted = results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        PlayMenu.Row row = askingFor;
        askingFor = null;
        if (granted) setMine(code == 42, true, row);
        else Overlays.notice(this, root, "Without that, the others can't " + (code == 42 ? "see" : "hear") + " you");
    }

    /**
     * Save / load state. RomM's own page uses the container's autosave slot (the "quick save", kept in your
     * library); the emulator also has numbered slots (capabilities.max_slots), offered in a panel after it.
     */
    private void stateAction(boolean save) {
        final PlayMenu m = panel;
        if (m != null && session.maxSlots > 0) {
            PlayMenu.Panel p = m.panel(save ? "Save state" : "Load state", "The game keeps running.");
            p.hints("OK", save ? "Save" : "Load", "Back", "Game menu");
            p.row(save ? Icons.I.SAVE : Icons.I.LOAD, "Quick save", "RomM keeps it", false, LibraryUi.ROW_PLAIN,
                    () -> stateSlot(save, session.autosaveSlot));
            for (int i = 1; i <= session.maxSlots; i++) {
                final int slot = i;
                p.row(save ? Icons.I.SAVE : Icons.I.LOAD, "Slot " + i, null, false, LibraryUi.ROW_PLAIN, () -> stateSlot(save, slot));
            }
            m.push(p);
            return;
        }
        stateSlot(save, session.autosaveSlot);
    }

    private void stateSlot(boolean save, int slot) {
        if (save) { stateSlotNow(true, slot); return; }
        // loading throws away what was played since: one press on the row under "Save state" did it without a word
        Dlg.confirm(this, "Load this state?", "The game jumps back to where the state was saved. What you played since then is lost.",
                "Cancel", "Load state", true, () -> stateSlotNow(false, slot));
    }

    private void stateSlotNow(boolean save, int slot) {
        closeMenu();
        Overlays.notice(this, root, save ? "Saving state…" : "Loading state…");
        work.post(() -> {
            RommApi.Reply r = save ? session.saveState(slot) : session.loadState(slot);
            DebugLog.add(this, DebugLog.EVENT, "Native stream: " + (save ? "save" : "load") + " state slot " + slot + " -> " + r.code);
            main.post(() -> {
                if (save && r.ok()) lastSavedAt = System.currentTimeMillis();
                Overlays.notice(this, root, r.ok() ? (save ? "State saved" : "State loaded")
                        : (save ? "The state couldn't be saved" : "The state couldn't be loaded") + " (" + r.code + ")");
            });
        });
    }

    /** The game's disc files (multi-disc games) in disc order, from RomM's game details. */
    private org.json.JSONArray discFiles() {
        org.json.JSONArray out = new org.json.JSONArray();
        for (JSONObject f : GameData.discs(romJson)) out.put(f);
        return out;
    }

    /** Which disc of the game a file is (1 = first), 0 when it is not one of its discs or the game has one disc. */
    private int discNumber(int fileId) {
        org.json.JSONArray discs = discFiles();
        for (int i = 0; fileId > 0 && discs.length() > 1 && i < discs.length(); i++) {
            if (discs.optJSONObject(i).optInt("id") == fileId) return i + 1;
        }
        return 0;
    }

    private String serverId() { Store.Server s = store.active(); return s == null ? "" : s.id; }

    /**
     * The disc to name when a game starts from this save state: the one the game was put on with "Start on
     * another disc", when the state was made after that (Store.streamDisc says why the app has to remember); 0
     * for any other state.
     */
    private int discOfState(int stateId) {
        long[] on = store.streamDisc(serverId(), noteWho, romId);
        if (on[0] <= 0 || discNumber((int) on[0]) == 0) return 0;
        JSONObject st = session.state(stateId);
        long made = st == null ? 0 : StreamScreens.isoTime(str(st, "updated_at").isEmpty() ? str(st, "created_at") : str(st, "updated_at"));
        return made > 0 && made >= on[1] ? (int) on[0] : 0;
    }

    private void showDiscs(org.json.JSONArray discs) {
        final PlayMenu m = panel;
        if (m == null) return;
        PlayMenu.Panel p = m.panel("Swap disc", "Save in the game first: the game keeps running.");
        p.hints("OK", "Swap", "Back", "Game menu");
        for (int i = 0; i < discs.length(); i++) {
            final JSONObject f = discs.optJSONObject(i);
            final int disc = i + 1;
            p.row(Icons.I.DISC, str(f, "file_name"), "Disc " + disc + (disc == currentDisc ? " · in now" : ""), false, LibraryUi.ROW_PLAIN, () -> {
                closeMenu();
                Overlays.notice(this, root, "Swapping disc…");
                work.post(() -> {
                    RommApi.Reply r = session.swapDisc(f.optInt("id"));
                    // set here, on the work thread, before the note: a phone's note queued behind names the new disc (SS-D4)
                    if (r.ok()) { currentDisc = disc; writeNote(disc); } // going back in later names the right disc
                    main.post(() -> {
                        Overlays.notice(this, root, r.ok() ? "Disc swapped"
                                : "The disc swap failed: the console may still be mid-swap, try again");
                    });
                });
            });
        }
        m.push(p);
    }

    // ---- phones, the stream room, invites: StreamParty ---------------------------------------------

    final StreamParty party = new StreamParty(this);

    /** Where RetroArch's menu changes discs (its Disc Control). */
    private static final String DISC_CONTROL = "Disc Control: Eject Disc, pick the disc in Current Disc Index, Insert Disc. Back closes the menu.";

    /** RetroArch's own menu, opened (or closed) by the stream server. */
    private void emulatorMenu() { emulatorMenu("Back closes the emulator's menu"); }

    /** opened: what to say once it is open (where to go in it). */
    private void emulatorMenu(final String opened) {
        closeMenu();
        final boolean opening = !emuMenuOpen;
        if (!opening && input != null) input.releaseRemoteMenuKeys();
        work.post(() -> {
            String r = party.roomCall("POST", station + "/api/session/menu", null);
            DebugLog.add(this, DebugLog.EVENT, "Native stream: emulator menu " + (opening ? "open" : "close")
                    + (r == null ? " refused" : " ok " + shortBody(r)));
            main.post(() -> {
                if (r == null) Overlays.notice(this, root, opening ? "The emulator's menu didn't open" : "The emulator's menu didn't close");
                else {
                    emuMenuOpen = opening;
                    if (opening) Overlays.notice(this, root, opened);
                }
            });
        });
    }

    private void reconnectNow() { reconnectNow("Native stream: reconnect picked in the menu"); }

    private void reconnectNow(String why) {
        if (socket == null || ending) return;
        DebugLog.add(this, DebugLog.EVENT, why);
        pads.setDirect(null);
        lostAt = System.nanoTime();
        socket.close();
        newAudio();
        reconnects = 0;
        offlineSince = 0; // (still no network: it says so again)
        dropLogged = false; // a manual reconnect that fails is logged again
        launch.setVisibility(View.VISIBLE);
        launch.step(2, "Reconnecting…");
        main.removeCallbacks(connectTask);
        main.postDelayed(connectTask, 300);
    }

    /**
     * Phone or tablet: a tap on the game screen that no control took. The upright game menu closes; else the bar's
     * open chat; else a hidden controller comes back.
     */
    private void tapOnGame() {
        if (panel != null) closeMenu();
        else if (touchPad != null && touchPad.chatOpen()) touchPad.closeChat();
        else if (touchPad != null && phase().inGame()) touchPad.show();
    }

    /** Back in the menu: leave a sub-view, else close it. */
    void closePanel() {
        if (panel != null && !panel.back()) panel.close();
    }

    /**
     * Back that did not come as a key (a phone's pad working the menu): what the Back key does here. Without this,
     * Android's own Back closed the whole game.
     */
    @Override
    public void onBackPressed() {
        if (panel != null) closePanel();
        else if (!playing) leave();
        else if (touchPad != null && touchPad.chatOpen()) touchPad.closeChat(); // an open chat closes first
        else if (emuMenuOpen) emulatorMenu();
        else openMenu();
    }

    /**
     * A folding phone opened or closed, or the phone turned, mid-game: the game keeps running; what opens next is
     * sized for the new window, and the picture and the controller follow (placePicture, from the new layout).
     */
    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        // a Fold opened or closed with the game menu open: the menu was sized for the old window (its height), so it
        // is made again once the new layout is in (placePicture). Never on a TV (resized is false there)
        if (Device.resized(this) && panel != null && panel.isOpen()) menuResized = true;
        // placed again once the new configuration is in, not only when the layout changed (the two come apart)
        if (Device.touch(this)) main.post(this::placePicture);
    }

    /** The window changed size with the game menu open: placePicture makes it again (reopenMenu) for the new size. */
    private boolean menuResized;

    void closeMenu() {
        if (panel != null) panel.close();
    }

    /**
     * Phone or tablet (a TV keeps the whole screen, as always): the picture cut to the game's own shape
     * (StreamTouchPad.shape: the black bars beside a 4:3 game are not shown upright); stacked, at the top below the
     * camera cut-out, as wide as the screen where the controller's room allows (StreamTouchPad.place), the cameras
     * under it; sideways on a phone in the middle, the face over it. The screen is free to turn while the game runs.
     * Runs after every layout of the screen and every new configuration; changes only what is different.
     */
    void placePicture() {
        if (!Device.touch(this) || root == null || surfaceView == null) return;
        int w = root.getWidth(), h = root.getHeight();
        if (w <= 0 || h <= 0) return;
        if (touchPad != null) touchPad.refresh();
        Device.turn(this); // free to turn (turns()); asks only when something else changed it
        boolean tall = h > w;
        formPages(w, tall);
        // the phone turned with the game menu open: the menu is made again for the new way up (it places the picture)
        if (panel != null && panel.isOpen() && panel.sheet() != tall && !ending) { main.post(this::reopenMenuIfTurned); return; }
        // a Fold opened or closed with the menu open, the same way up: made again for the new window's size
        if (menuResized && panel != null && panel.isOpen() && !ending) { main.post(this::reopenMenu); return; }
        menuResized = false;
        // stacked (upright, an open Fold): the picture at the top, the controller at the bottom, the cameras between
        boolean stack = touchPad != null ? touchPad.stacked(w, h) : tall || Device.nearSquare(w, h);
        // what lies at the bottom now: the upright game menu where the controller was, the controller's bar on top of
        // it (the face hides while the menu is open), or the controller (0: hidden, or nothing stacked)
        boolean sheet = panel != null && panel.sheet();
        int padH = sheet ? panel.sheetHeight() + (touchPad == null ? 0 : touchPad.barOver()) : touchPad == null ? 0 : touchPad.height(w, h);
        // the room the picture leaves below it: the controller's when shown, also while the menu is open over where it
        // was; none when hidden, menu or not (StreamTouchPad.under). The picture never moves for the menu
        int under = !stack ? 0 : touchPad == null ? padH : StreamTouchPad.under(panel != null, touchPad.shown(), touchPad.room(w, h), padH);
        float[] s = shown(under > 0);
        float x0 = s[0], y0 = s[1], x1 = s[2], y1 = s[3], shape = s[4], c = s[5];
        float[] at = stack ? StreamTouchPad.place(w, h, topInset(), under, shape) : StreamTouchPad.middle(w, h, shape);
        // others' cameras (CameraPlace): free space first (stacked, the room between the picture and what is under it;
        // sideways, the bar beside the picture), else over the picture's corner or in a strip the picture makes room
        // for (it moves only then: Others' cameras, Auto by who plays here)
        // (with the chat open, its sheet takes the room up to the picture's foot for now: the tiles wait in the corner)
        RoomMedia rm = party.roomMedia;
        int now = sheet || touchPad == null ? padH : touchPad.taken(w, h);
        // and never over the controller (its face lies over the whole screen sideways): CameraPlace.clearOf
        float[][] keep = touchPad == null ? null : touchPad.keep();
        if (rm != null) at = (stack ? rm.stacked(w, h, topInset(), under, now, shape, playersHere(), keep)
                : rm.side(w, h, at, playersHere(), keep)).picture;
        float pl = at[0], pt = at[1], pw = at[2], ph = at[3];
        if (touchPad != null) touchPad.foot(stack ? Math.round(pt + ph) : 0); // (the chat's sheet stops there)
        float fw = pw / (x1 - x0), fh = ph / (y1 - y0);                    // the whole stream picture, bars and all
        int lw = Math.round(fw), lh = Math.round(fh), ll = Math.round(pl - x0 * fw), lt = Math.round(pt - y0 * fh);
        // the DS / 3DS lower screen's touch zone follows Touch, the menu and Hide even when the picture stays put
        if (touchPad != null) touchPad.placeZone(pl - x0 * fw, pt - y0 * fh, fw, fh, c);
        if (notes != null) notes.place(); // the message strip beside what moved
        // the decoder draws at the stream's own size and the display scales that to the view: a picture that moves
        // or changes size (the phone turned) never waits for the decoder to catch up with a new buffer size
        if (gotPicture && (fixedW != videoW || fixedH != videoH)) {
            fixedW = videoW;
            fixedH = videoH;
            surfaceView.getHolder().setFixedSize(videoW, videoH);
        }
        ViewGroup.LayoutParams old = surfaceView.getLayoutParams();
        if (old instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams o = (FrameLayout.LayoutParams) old;
            if (o.width == lw && o.height == lh && o.leftMargin == ll && o.topMargin == lt) return;
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(lw, lh, Gravity.TOP | Gravity.START);
        lp.leftMargin = ll;
        lp.topMargin = lt;
        surfaceView.setLayoutParams(lp);
    }

    /**
     * Who plays on this device now, at least 1: its controllers, its phones and the finger controller (StreamInput), and
     * phones by it on seats of their own in the room (a controller-only phone, the https phone page:
     * StreamParty.seatedHere). Auto's choice for the cameras.
     */
    private int playersHere() {
        StreamInput in = input;
        return Math.max(1, (in == null ? 0 : in.playersHere()) + (party == null ? 0 : party.seatedHere));
    }

    /**
     * Who plays here changed (a controller or phone came or went, a seat moved, a phone by this TV took a seat in the
     * room): the "nobody plays" note, and the cameras (Auto: a strip from two players here). Main thread.
     */
    void playersChanged() {
        nobodyNote();
        cameras();
        peopleChanged();
    }

    /** Who the Party tab showed when it was last drawn (StreamParty.shownAs; null: not drawn since the menu opened). */
    private String partyShown;

    /** The Party tab header's others: the party's people in a party, else the people in this game who aren't here. */
    private java.util.List<String> partyOthers(java.util.List<StreamParty.Person> here) {
        java.util.List<String> others = new java.util.ArrayList<>();
        if (Party.in()) others.addAll(Party.others());
        else for (StreamParty.Person p : here) if (!p.you && !p.local && !others.contains(p.name)) others.add(p.name);
        return others;
    }

    /**
     * Who is here may have changed (the room's people, a seat, a controller or phone): the game menu's Party tab, open
     * now with nothing over it, is drawn again when what it shows changed (it said "Just you" with a phone in the game
     * until it was opened again), the focus kept where it was. Main thread.
     */
    void peopleChanged() {
        PlayMenu m = panel;
        if (m == null || party == null || !m.isOpen() || m.top() != null || menuTab != 1 || ending) return;
        java.util.List<StreamParty.Person> here = party.whoIsHere();
        if (StreamParty.shownAs(here, partyOthers(here)).equals(partyShown)) return;
        PlayMenu.Spot spot = m.focusSpot();
        fillMenu(m);
        m.ready(spot);
    }

    /**
     * Others' camera tiles changed (one came or went, "You", a setting, who plays here): placed again, and the picture
     * with them where a strip moves it. A phone or tablet places both in placePicture; a TV in placeTv. Main thread.
     */
    void cameras() {
        if (Device.touch(this)) placePicture(); else placeTv();
    }

    /**
     * A TV: the picture fills the screen, as it always has, and the cameras go where CameraPlace says: the bar beside
     * a 4:3 game, else over the top-right corner, else (In a strip; Auto with two or more players here) a column at
     * the right, the picture shrunk and moved left just enough. Main thread.
     */
    private void placeTv() {
        if (Device.touch(this) || root == null || surfaceView == null || party == null) return;
        RoomMedia rm = party.roomMedia;
        int w = root.getWidth(), h = root.getHeight();
        if (rm == null || w <= 0 || h <= 0) return;
        float[] g = StreamTouchPad.gameIn(StreamTouchPad.shape(consoleSlug(), false)[0], w / (float) h);
        float[] game = {g[0] * w, g[1] * h, (g[2] - g[0]) * w, (g[3] - g[1]) * h};
        float[] p = rm.side(w, h, game, playersHere(), null).picture; // (no controller on a TV's screen)
        // the stream's whole picture that puts the game where the plan says: scaled with it, the game's offset kept
        float q = p[2] / game[2];
        int lw = Math.round(w * q), lh = Math.round(h * q), ll = Math.round(p[0] - game[0] * q), lt = Math.round(p[1] - game[1] * q);
        boolean whole = lw == w && lh == h && ll == 0 && lt == 0;
        FrameLayout.LayoutParams o = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
        if (whole ? o.width == ViewGroup.LayoutParams.MATCH_PARENT : o.width == lw && o.height == lh && o.leftMargin == ll && o.topMargin == lt) return;
        FrameLayout.LayoutParams lp = whole ? new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                : new FrameLayout.LayoutParams(lw, lh, Gravity.TOP | Gravity.START);
        if (!whole) { lp.leftMargin = ll; lp.topMargin = lt; }
        surfaceView.setLayoutParams(lp);
        DebugLog.add(this, DebugLog.EVENT, "Cameras: " + (whole ? "the picture fills the screen again" : "the picture makes room for a strip of cameras"));
    }

    /**
     * What of the stream's picture is shown, with something under the picture (under: the controller or the menu) or
     * not: {x0, y0, x1, y1} of the stream picture (0..1), its width over its height, the game's own shape. A DS's lower
     * screen is cut off only while the controller sits there (upright, or under the picture either way up on an open
     * Fold); hidden, or with Touch on (the lower screen by finger), both screens show.
     */
    private float[] shown(boolean under) { return gamePart(under && !(touchPad != null && touchPad.touchOn())); }

    /** The game's own part of the stream's picture, as shown(): mainOnly, a DS or 3DS's upper screen alone. */
    private float[] gamePart(boolean mainOnly) {
        float[] sh = StreamTouchPad.shape(consoleSlug(), mainOnly);
        float f = videoW / (float) videoH, c = sh[0];
        float cw = c < f ? c / f : 1f, ch = c > f ? f / c : 1f;      // the game inside the stream's picture
        float x0 = (1 - cw) / 2, x1 = x0 + cw, y0 = (1 - ch) / 2 + sh[1] * ch, y1 = (1 - ch) / 2 + sh[2] * ch;
        return new float[]{x0, y0, x1, y1, (x1 - x0) * f / (y1 - y0), c};
    }

    /** The picture's shape (its width over its height) with the controller under it: what the controller is sized for. */
    float padShape() { return shown(true)[4]; }

    /**
     * Phone or tablet: how far down the camera cut-out reaches at the top of the screen, in px (0 without one, before
     * Android 9, or before the window is up). The window takes the whole display (Device.edges), so a picture at the
     * top starts below it. The status bar is hidden while a game runs, so it takes nothing.
     */
    int topInset() {
        if (Build.VERSION.SDK_INT >= 28 && root != null) {
            android.view.WindowInsets in = root.getRootWindowInsets();
            android.view.DisplayCutout cut = in == null ? null : in.getDisplayCutout();
            if (cut != null) return Math.max(0, cut.getSafeInsetTop());
        }
        return 0;
    }

    /**
     * The seat's display in its own pixels (where an absolute mouse point lands): the stream's picture size, or before
     * the first frame the size asked for in SETTINGS.
     */
    int[] deskSize() {
        if (videoW >= 160 && videoH >= 90) return new int[]{videoW, videoH};
        return askedSize();
    }

    /**
     * Phone or tablet: the whole game screen turns with the phone (upright: picture on top, controller below), from
     * loading to the end, respecting the phone's own rotation lock (declared fullUser, so it opens the way the phone
     * is held; Device.turn keeps it so). The game menu is made again for the new way up (reopenMenu); the loading
     * steps, a problem and the start screen are laid out again (formPages). Nothing runs again for a turn.
     */
    @Override public boolean turns() { return true; }

    /**
     * Phone or tablet, after a layout: the loading steps and a problem (Launch.arrange) and the start screen (made again
     * from the same choices: ResumePicker.again) for the way the phone is held. Only views change: no step, claim, save
     * or pick runs again, so a turn while saving or loading saves or loads once.
     */
    private void formPages(int w, boolean tall) {
        if (launch != null) launch.arrange(tall, Math.round(w / StreamScreens.scale(this)));
        StreamScreens.ResumePicker old = picker;
        if (old == null || old.upright() == tall || old.getParent() != root) return;
        StreamScreens.ResumePicker p = old.again(tall);
        int at = root.indexOfChild(old);
        root.removeView(old);
        root.addView(p, at, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        picker = p;
        p.focusFirst();
        DebugLog.add(this, DebugLog.EVENT, "Native stream: start screen laid out " + (tall ? "upright" : "sideways"));
    }

    // ---- input ------------------------------------------------------------------------------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        usedAt = android.os.SystemClock.elapsedRealtime(); // someone is here ("Are you still playing?")
        boolean fromPad = PadBridge.isFromController(e.getDevice(), e.getSource());
        if (!playing && panel == null) { // picker, loading steps or a problem: A presses, B / Back goes back
            UiSounds.key(this, getWindow(), e);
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
            UiSounds.key(this, getWindow(), e); // the game menu (not the game itself)
            int key = e.getKeyCode();
            boolean first = e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0;
            if (key == KeyEvent.KEYCODE_BUTTON_L1 || key == KeyEvent.KEYCODE_BUTTON_R1) { // the tabs, as on Home
                if (first) menuTab(key == KeyEvent.KEYCODE_BUTTON_R1 ? 1 : 0, false);
                return true;
            }
            if (key == KeyEvent.KEYCODE_BUTTON_Y && micRow != null && panel.top() == null) { // the Party tab's microphone
                if (first) toggleMine(false, micRow);
                return true;
            }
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
        if (fromPad) {
            if (touchPad != null && e.getAction() == KeyEvent.ACTION_DOWN) touchPad.controllerUsed();
            pads.setSuspended(false);
            if (pads.onKey(e)) return true;
        }
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && touchPad != null && touchPad.chatOpen()) {
            // the controller's chat is open: Back closes it (it used to open the game menu over it, and the chat
            // waited underneath, so the next tap on Chat closed it instead of opening it)
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) touchPad.closeChat();
            return true;
        }
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK || e.getKeyCode() == KeyEvent.KEYCODE_MENU) {
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) {
                if (emuMenuOpen && e.getKeyCode() == KeyEvent.KEYCODE_BACK) emulatorMenu(); // close RetroArch's menu first
                else openMenu();
            }
            return true;
        }
        if (!fromPad && input != null && playing && emuMenuOpen) { // RetroArch's own menu: the remote works it as a keyboard
            String name = remoteMenuKey(e.getKeyCode());
            if (name != null) {
                if (e.getRepeatCount() == 0) input.remoteMenuKey(name, e.getAction() == KeyEvent.ACTION_DOWN);
                return true;
            }
        }
        if (!fromPad && input != null && playing && input.onRemoteKey(e, pads)) return true;
        return super.dispatchKeyEvent(e);
    }

    /** The remote's key in the emulator's menu as a keyboard key (StreamInput.keysym), or null. */
    private static String remoteMenuKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: return "up";
            case KeyEvent.KEYCODE_DPAD_DOWN: return "down";
            case KeyEvent.KEYCODE_DPAD_LEFT: return "left";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "right";
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: return "return";
            default: return null;
        }
    }

    /** A finger anywhere on the game screen: someone is here ("Are you still playing?"). */
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        usedAt = android.os.SystemClock.elapsedRealtime();
        return super.dispatchTouchEvent(e);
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
        main.post(() -> {
            playersChanged();
            Overlays.notice(this, root, "Player " + seatOf(slot) + (rejoined ? " is back" : " joined") + "  ·  " + name);
            // waiting in "Add player" for a controller: it's in, back to the game
            PlayMenu m = panel;
            PlayMenu.Panel top = m == null ? null : m.top();
            if (top != null && top.title != null && (top.title.startsWith("Add ") || "Players & invites".equals(top.title))) closeMenu();
        });
    }

    @Override
    public void onPlayerLeft(int slot, String name) {
        main.post(() -> { playersChanged(); Overlays.notice(this, root, "Player " + seatOf(slot) + " disconnected  ·  their spot is kept"); });
    }

    /** The player number the game gives local slot `slot` (players are packed onto our seats in order), 1-based. */
    int seatOf(int slot) {
        StreamInput in = input;
        int g = in == null ? 0 : in.gameSeat(slot);
        return g > 0 ? g : slot + 1;
    }

    // ---- "Are you still playing?" -----------------------------------------------------------------

    private IdleWatch idle;     // made when the game first runs (stillPlaying)
    private Dlg idleDlg;        // the question over the game
    private TextView idleLine;  // its countdown
    /**
     * When someone last pressed a key or touched this screen (elapsedRealtime ms). What goes to the game itself
     * (controllers, phones, the finger controller) is StreamInput.usedAt.
     */
    private volatile long usedAt;

    /**
     * Every second while the game runs (statsTick): a game of your own that nobody has touched for the time chosen in
     * Settings (Store.stillPlayingMinutes, 10 by default) asks "Are you still playing?", and saves and closes two
     * minutes later when nobody answers: a console left running is free for others again, and the save is kept
     * (saveAndQuit, as the menu's own button). Any press answers it. Never asked in someone else's game, while someone
     * else is in yours, while the app is behind (a phone's five minutes away are their own rule), on the loading or
     * the connection-lost page. Main thread.
     */
    private void stillPlaying() {
        if (!playing) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (idle == null) idle = new IdleWatch(store.stillPlayingMinutes() * 60_000L, now);
        StreamInput in = input;
        idle.used(Math.max(usedAt, in == null ? 0 : in.usedAt));
        boolean counts = inFront && awayAt == 0 && !guest() && !party.roomHasOthers() && lostDlg == null
                && launch.getVisibility() != View.VISIBLE;
        switch (idle.tick(now, counts)) {
            case IdleWatch.ASK: askStillPlaying(); break;
            case IdleWatch.WITHDRAW:
                DebugLog.add(this, DebugLog.EVENT, "Still playing: someone is, the question is gone");
                dismissIdle();
                break;
            case IdleWatch.CLOSE: {
                dismissIdle();
                String g = gameName == null || gameName.isEmpty() ? "your game" : gameName;
                String waited = IdleWatch.words(store.stillPlayingMinutes());
                DebugLog.add(this, DebugLog.EVENT, "Still playing: no answer, saving and closing (nothing pressed for " + waited + ")");
                // said on the next screen (and as a notification on a phone): the game is saved, not lost
                PartyService.gameClosedIdle(this, g, waited);
                saveAndQuit();
                return;
            }
            default: break;
        }
        TextView line = idleLine;
        if (line != null && idle.asking()) line.setText("Saves and closes in " + IdleWatch.clock(idle.left(now)));
    }

    /** The question over the game: Keep playing first and focused (OK, A, Back and a tap beside it all keep playing). */
    private void askStillPlaying() {
        if (isFinishing() || ending) return;
        dismissIdle();
        closeMenu();
        // the dialog takes the keys from here: nothing may stay held in the game (its key-ups go to the dialog)
        if (input != null) input.releaseRemote();
        if (touchPad != null) touchPad.releaseAll();
        pads.setSuspended(true);
        TextView line = new TextView(this);
        line.setTextColor(Look.AMBER);
        line.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Look.px(this, Look.text(this, 17)));
        line.setTypeface(Look.font(400));
        line.setIncludeFontPadding(false);
        line.setPadding(0, Look.px(this, 14), 0, 0);
        line.setText("Saves and closes in " + IdleWatch.clock(IdleWatch.ANSWER_MS));
        idleLine = line;
        idleDlg = Ui.dialog(this, "Are you still playing?")
                .setMessage("Nobody has pressed anything for " + IdleWatch.words(store.stillPlayingMinutes())
                        + ". With no answer the game is saved and closed, so the console is free for others.")
                .setView(line)
                .setPositiveButton("Keep playing", (d, w) -> keepPlaying())
                .setNegativeButton("Save and quit", (d, w) -> { idleGone(); saveAndQuit(); })
                .setOnCancelListener(d -> keepPlaying())
                .setPrimaryFirst(true)
                .show();
        UiSounds.popup(this, true);
        DebugLog.add(this, DebugLog.EVENT, "Still playing: asked (nothing pressed for " + IdleWatch.words(store.stillPlayingMinutes()) + ")");
    }

    private void keepPlaying() {
        idleGone();
        if (idle != null) idle.keep(android.os.SystemClock.elapsedRealtime());
        DebugLog.add(this, DebugLog.EVENT, "Still playing: Keep playing");
    }

    /** The question closed by one of its own buttons: the controllers are the game's again. */
    private void idleGone() {
        if (idleDlg == null) return;
        idleDlg = null;
        idleLine = null;
        if (lostDlg == null && panel == null) pads.setSuspended(false);
    }

    private void dismissIdle() {
        Dlg d = idleDlg;
        if (d != null && idle != null) idle.keep(android.os.SystemClock.elapsedRealtime()); // (no countdown without its question)
        idleGone();
        if (d != null && d.isShowing()) { try { d.dismiss(); } catch (Exception ignored) { } }
    }

    // ---- stats ------------------------------------------------------------------------------------

    private final Runnable statsTick = new Runnable() {
        @Override public void run() {
            if (ending) { statsView.setAlpha(0f); return; } // the game is over: no numbers left standing as they last read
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
            if (audio.died && playing && awayAt == 0 && soundRestarts < 5) { // (SP-D3: was silence until a reconnect)
                soundRestarts++;
                DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: the game's sound stopped (" + audio.output + "); started again");
                newAudio();
                audio.start();
            }
            String note = audio.targetNote;
            if (note != null) { audio.targetNote = null; if (store.debug()) DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Stream sound: " + note); }
            // frames shown this second may still be ones from before a drop: only frames that arrived after it count
            boolean flowing = fpsShown > 0 && lastVideoAt > lostAt;
            // back after a reconnect: frames flow again, so the loading screen goes
            if (playing && launch.getVisibility() == View.VISIBLE && !launch.showingProblem() && flowing) {
                launch.setVisibility(View.GONE);
            }
            // a connection that plays again is a good one: only drops in a row count toward giving up
            if (playing && flowing) {
                reconnects = 0;
                dropLogged = false;
                if (offlineSince != 0) { // (back without another drop in between: the next cut waits again)
                    DebugLog.add(StreamActivity.this, DebugLog.NETWORK, "Native stream: back after "
                            + (android.os.SystemClock.uptimeMillis() - offlineSince) / 1000 + " s without a network");
                    offlineSince = 0;
                }
                if (lostDlg != null) dismissLost();
            }
            if (sound >= 0 && playing) {
                soundSum += sound; soundCount++; worstSoundMs = Math.max(worstSoundMs, sound);
                int q = audio.queueMs(); // our own queue's part of that delay (the rest is the device's output)
                if (q >= 0 && audio.flowing) { queueSum += q; queueCount++; } // (a silent game's queue is empty)
                if (audio.fast() && !fastSoundSeen) { fastSoundSeen = true; store.setFastSoundSeen(); }
            }
            long fresh = video.framesNew;
            int gameFps = (int) Math.round((fresh - sFramesNew) / secs);
            sFramesNew = fresh;
            if (statsView.level() > 0) showStats(fpsShown, fpsIn, gameFps, mbps, dec, sound);
            statsShown();
            startLog(now);
            stillPlaying();
            main.postDelayed(this, 1000);
        }
    };

    // ---- Debug mode: what arrives in a start's first two minutes ------------------------------------
    // Measured before anything acts on it: a game stuck on the emulator's own loading screen (Eden's "Launching...")
    // against a slow start, a quiet still title screen and a long black one. Logged, never shown or acted on.

    /** The first picture's time (0: none yet). Main thread. */
    private long startLogFrom;
    /** Counters at the last tick: frames arriving, new frames, sound packets, bytes. */
    private final long[] sl = new long[4];
    /** Per tick since the last line: frames arriving (copies included), new frames, sound packets, kB. */
    private final StringBuilder[] slLine = { new StringBuilder(), new StringBuilder(), new StringBuilder(), new StringBuilder() };
    private int slTicks;
    private long slLineFrom;
    private boolean slDone;

    /** Each stats tick (about a second) up to 120 s after the first picture; one line every 5 ticks. Main thread. */
    private void startLog(long now) {
        if (startLogFrom == 0 || slDone || !store.debug()) return;
        long s = (now - startLogFrom) / 1000;
        if (s > 120) { slDone = true; startLogLine(s); return; }
        long[] c = { video.framesIn, video.framesNew, audio.packetsIn, video.bytesIn };
        if (slTicks == 0) slLineFrom = s;
        for (int i = 0; i < 4; i++) {
            long d = c[i] - sl[i];
            slLine[i].append(' ').append(i == 3 ? d / 1000 : d);
            sl[i] = c[i];
        }
        if (++slTicks >= 5) startLogLine(s);
    }

    private void startLogLine(long s) {
        if (slTicks == 0) return;
        DebugLog.add(this, DebugLog.EVENT, "Native stream: start " + slLineFrom + "-" + s + " s after the first picture, each second:"
                + " frames in" + slLine[0] + " · new" + slLine[1] + " · sound packets" + slLine[2] + " · kB" + slLine[3]);
        for (StringBuilder b : slLine) b.setLength(0);
        slTicks = 0;
    }

    /** The stats pill only sits over the game itself (as drawn): not over the loading screen, which has its own
     *  status pill, and not behind the game menu, where it showed through faintly next to the game's header. */
    private void statsShown() {
        statsView.setAlpha(launch.getVisibility() == View.VISIBLE || panel != null ? 0f : 1f);
        nobodyNote(); // (every second with the stats tick, and when the menu opens or closes)
    }

    /**
     * A guest's menu on a TV (its Game tab) with a seat and nobody playing here: the remote is no player. The game screen
     * itself shows the code card (nobodyNote), in the same words; the Party tab's code is named only when it shows one.
     */
    private String nobodyWords() {
        return party.phoneLink() != null ? "To play, scan the Party tab's code with a phone, or connect a controller"
                : "To play, connect a controller";
    }

    private LinearLayout nobodyNote;
    private boolean nobodyProbing;

    /**
     * A TV with nobody playing here (no controller, no phone, no extra seat; the remote is no player) shows the phone
     * code in the bottom right (Overlays.nobodyCard), so a phone scans it without the menu: quiet, never focused, gone
     * behind a menu or a corner card (a message, an invite: the same corner) and as soon as anyone plays here. Not
     * while a guest on the https page holds a seat (a watch party), and not when this TV has no seat to play on. The code is the menu's own (party.phoneLink); until its
     * check has run once, the words alone. Main thread.
     */
    void nobodyNote() {
        StreamInput in = input;
        boolean show = Device.tv(this) && phase().inGame() && panel == null && !emuMenuOpen
                && launch.getVisibility() != View.VISIBLE && in != null && in.seated() && in.seats() > 0
                && !in.anyPlayers() && party.guestHeld.isEmpty() && !PlayingWatch.cardsOn(this);
        if (!show) { if (nobodyNote != null) nobodyNote.setVisibility(View.GONE); return; }
        if (!party.phoneProbed && !nobodyProbing) { // the menu's code needs the phone-page check: once, off the main thread
            nobodyProbing = true;
            Library.WORK.execute(() -> { party.findPhonePage(); main.post(() -> { nobodyProbing = false; nobodyNote(); }); });
        }
        // under the loading screen and the menu: they cover it by themselves
        nobodyNote = Overlays.nobodyCard(this, root, root.indexOfChild(launch), nobodyNote, party.phoneLink());
        nobodyNote.setVisibility(View.VISIBLE);
    }

    @Override public void cornerChanged() { if (!isFinishing()) nobodyNote(); }

    private long sFramesNew;
    private volatile Boolean wired;
    private volatile boolean cellular; // a phone or tablet on mobile data (the stats say so; a TV never is)

    /** Cable, Wi-Fi or mobile data: asked once a game (the stats name it, and the start rate is kept per kind). */
    private void readNetwork() {
        if (wired != null) return;
        boolean w = false;
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            w = nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET);
            cellular = Device.touch(this) && nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR);
        } catch (Exception ignored) { }
        wired = w;
    }

    /** The overlay's numbers in words (board "Stream · Stats overlay"). */
    private void showStats(int fpsShown, int fpsIn, int gameFps, double mbps, double dec, int sound) {
        boolean thirty = video.game30();
        boolean evenCadence = video.evenCadence();
        int expected = evenCadence ? 30 : 60;
        double ratio = fpsShown / (double) expected;
        long gaps = audio.lastGaps25;
        int netQ = StatsVerdict.netQuality(ratio, gaps), soundQ = StatsVerdict.soundQuality(sound);
        String sd = sound < 0 ? "?" : sound + " ms";
        // sound behind = our queue + the device's own output; when the device's part is most of it, say so
        int queue = audio.queueMs(), device = sound >= 0 && queue >= 0 ? sound - queue : -1;
        String soundSub = audio.underruns() + " dropouts · queue " + queue + " ms (target "
                + audio.targetMs() + ") · " + audio.output;
        if (soundQ > 0 && device > sound / 2) {
            soundSub = (fastSoundLost(device) ? SetupTips.fastSoundLost(this, device)
                    : Device.tv(this) ? "The TV adds " + device + " ms: try its Game mode or stereo sound"
                    : Device.hereCap(this) + " adds " + device + " ms of its own (Bluetooth sound adds most)")
                    + " · queue " + queue + " ms";
        }
        String shown = evenCadence ? fpsShown + " game frames/s, each shown twice" : fpsShown + " of " + Math.max(fpsIn, 60) + " fps on screen";
        readNetwork();
        String[][] rows = {
                { shown, String.format(java.util.Locale.ROOT, "Decode %.1f ms \u00b7 %s \u00b7 %d dropped \u00b7 %d keyframes",
                        dec, store.smoothPacing() ? "smooth pacing" : "lowest delay", video.framesDropped, video.keyframes) },
                { gameFps < 5 ? "Still picture (menu or pause)" : thirty ? "Game runs at 30 fps" : "Game runs at " + Math.min(gameFps, 60) + " fps",
                        "Frame rate " + (video.autoRate ? "Auto" : "60") + (evenCadence ? ": each frame shown twice, evenly"
                                : thirty ? ": stream at 60, each game frame sent twice" : ": stream at 60") },
                { sd + " behind the picture", soundSub },
                { String.format(java.util.Locale.ROOT, "%.1f Mbps · %s", mbps, wired ? "Ethernet" : cellular ? "Mobile data" : "Wi-Fi"),
                        (triedDirect ? "Straight to your server (home route)" : "Through your server's web address")
                                + (wired || cellular ? "" : " \u00b7 Ethernet is steadier") },
        };
        String simple = (evenCadence ? "30 fps" : fpsShown + " fps") + "  \u00b7  sound " + sd
                + String.format(java.util.Locale.ROOT, "  \u00b7  %.1f Mbps", mbps);
        statsView.show(netQ, soundQ, simple, rows);
    }

    /**
     * This device has a fast sound output and this game didn't get it: sound runs far behind the picture until the
     * device is restarted (AudioEngine). deviceMs: what the output adds by itself.
     */
    private boolean fastSoundLost(int deviceMs) {
        return fastSoundSeen && audio.slow() && AudioEngine.late(deviceMs);
    }

    /** One line in the app's event log per session: how it went (for checking stability from logs). */
    /** Where this game is, as one word: the one reading of the flags (StreamPhase.of). Ask this, not a combination of them. */
    StreamPhase phase() {
        return StreamPhase.of(ending, serverEnded, launch != null && launch.showingProblem(), awayAt != 0, spotWaiting, playing);
    }

    private void logSummary(String how) {
        if (startedAt == 0 || summary.length() > 0) return;
        long secs = (System.currentTimeMillis() - startedAt) / 1000;
        summary.append("Native stream ended (").append(how).append(", was ").append(phaseBefore.word()).append(") after ").append(secs).append(" s: ")
                .append(video.framesReleased).append("/").append(video.framesIn).append(" frames to the screen (")
                .append(video.framesShown).append(" reported shown), ")
                .append(video.framesDropped).append(" dropped, ")
                .append(video.game30() ? "game 30 fps (" + video.repeatsSkipped + " copies left out), " : "").append(video.framesLost).append(" lost (").append(video.gateDrops).append(" let go behind), ").append(video.olderRefs).append(" on older frames, ").append(video.keyframes).append(" keyframes, ")
                .append(video.flushes).append(" caught up at a keyframe, ").append(video.inputWaits).append(" waited for the decoder (it holds ")
                .append(video.decoderHolds()).append("), ")
                .append(video.pacedSeconds == 0 ? "never paced" : "paced " + video.pacedSeconds + " s (lowest " + video.lowestPace + " fps)")
                .append(rateLast == 0 ? ", no bitrate from the server" : ", server bitrate last " + rateLast + " kbps (lowest " + rateLowest
                        + (rateOpened > 0 ? ", opened at " + rateOpened : "") + ")")
                .append(", picture ").append(secs > 0 ? video.bytesIn * 8 / 1000 / secs : 0).append(" kbps avg")
                .append(poorTurns == 0 ? "" : ", connection poor " + poorTurns + "x").append(", decode avg ")
                .append(video.decodeCount == 0 ? 0 : video.decodeUsSum / video.decodeCount / 1000).append(" ms; sound ")
                .append(soundCount == 0 ? "?" : (soundSum / soundCount) + " ms avg, " + worstSoundMs + " ms worst")
                .append(", ").append(audio.underruns()).append(" underruns")
                .append(audio.trackDropped() > 0 ? " (" + audio.trackDropped() / 48 + " ms left out to keep the delay), " : ", ")
                .append(audio.gaps25Total)
                .append(" sound gaps >25 ms (max ").append(audio.gapMaxTotal).append(" ms), ").append(audio.quietGates)
                .append(" quiet gates, sound queue ").append(queueCount == 0 ? "?" : (queueSum / queueCount) + " ms avg")
                .append(" over ").append(queueCount).append(" s of sound (target ").append(audio.targetMs()).append(" ms); keyframe reasons ")
                .append(keyReasons).append("; ").append(audio.output)
                .append("; decoder ").append(video.decoderName());
        String queue = video.queueSummary();
        if (!queue.isEmpty()) summary.append("; ").append(queue);
        if (touchPad != null) {
            String d = touchPad.delaySummary();
            if (!d.isEmpty()) summary.append("; ").append(d);
        }
        long away = awayMs;
        if (away > 0) summary.append("; away ").append(away / 1000).append(" s (not in the counts)");
        DebugLog.add(this, DebugLog.EVENT, summary.toString());
        // the next game on this kind of network opens where this one got to
        int keep = StartRate.keep(rateHighest, secs);
        String kind = rateKind;
        if (keep > 0 && kind != null) store.setStartRate(kind, keep, System.currentTimeMillis());
        // (time away stops and restarts the sound: its gaps say nothing about the Wi-Fi or the sound settings)
        if (away == 0) SetupTips.afterStream(this, secs, audio.outputMs, audio.underruns(), video.framesIn, video.framesDropped,
                fastSoundLost(audio.deviceMs()) ? audio.deviceMs() : 0);
    }

    // ---- helpers ----------------------------------------------------------------------------------

    private void updateWifiLock(boolean want) { wifiLock = Ui.wifiLowLatency(this, wifiLock, want); }

    private void hideSystemUi() { Ui.immersive(this); }

    /** The system bars came back with a dialog, Android's camera or mic question or the keyboard: away again. */
    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) hideSystemUi();
    }

    /** A JSON string, "" when missing or null (org.json turns null into "null"). */
    static String str(JSONObject o, String key) { return RommApi.str(o, key); }

    static String shortBody(String b) {
        if (b == null) return "";
        String s = b.replaceAll("\\s+", " ");
        return s.length() > 120 ? s.substring(0, 120) + "…" : s;
    }
}
