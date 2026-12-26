package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.hardware.input.InputManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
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
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * Yosemite Arcade's own stream player. RomM still runs the session (claim, heartbeat, save-and-exit) and
 * the server streams with Selkies; everything on the TV is native:
 *   SelkiesSocket (websocket) → VideoPipe (hardware low-latency decoder → SurfaceView)
 *                             → AudioEngine (Opus → AAudio low-latency output)
 *   PadBridge → StreamInput (controller messages sent the moment they change)
 * If the native player can't start, it says why (Try again / Back) and frees the console; there is no hand-over to
 * RomM's web player.
 */
public class StreamActivity extends Activity implements PadBridge.Listener, WsSlot.Listener,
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
            EXTRA_KEEPER = "keeper", // the game keeper's notification (PartyService): back to the running game, never a new one
            EXTRA_SAME_GAME = "sameGame"; // this screen is the last one's game again (reopened, tried again, gone back into): mic and camera as they were
    /** Joined with "Watch": this device starts without a player seat (WatchChoice). */
    static final String EXTRA_WATCH = "watch";

    final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread workThread;
    Handler work;             // RomM API calls, heartbeats
    Store store;
    PadBridge pads;
    StreamSession session;
    /** The stream connection, one at a time: only the current one's events reach this screen (K16). */
    final WsSlot link = new WsSlot();
    VideoPipe video;
    volatile AudioEngine audio; // (the network thread feeds it; a new one per connection, or after it died)
    StreamInput input;

    FrameLayout root;
    SurfaceView surfaceView;
    /** The pointer a phone's trackpad moves on a touch screen (3DS, Switch), over the picture: SeatPointer. */
    private SeatPointer seatPointer;
    /** Phone or tablet: the controller on the screen, once the game runs (null on a TV, and before). */
    StreamTouchPad touchPad;
    int videoW = 16, videoH = 9; // the stream's picture size (its shape is what counts)
    private View lowerCover;             // a TV showing a DS's upper screen alone, smaller than its height: black over what hangs under it
    private int fixedW, fixedH;          // the picture buffer's size, once set (phone or tablet; a TV once it showed a DS's upper screen alone)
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
    long gameRunsAt;          // when the game showed
    private long lastSavedAt; // the last state saved from the menu
    private Dlg lostDlg;      // "Connection lost": trying again by itself / Reconnect / Save and quit (a guest: Leave)
    /** "Connection lost" is up. */
    boolean lostShowing() { return lostDlg != null; }
    JSONObject romJson;
    String roomUserToken; // the stream server's token for us (session context), for invites and its menu
    private boolean emuMenuOpen;  // RetroArch's own menu is showing (we opened it): Back closes it
    private String inviteLink;
    /** Whose game this is (StreamRole): HOST until a Join or an invite link says otherwise. Written only by role(r). */
    private volatile StreamRole role = StreamRole.HOST;

    int romId;
    /** RomM's address for this game's calls: home or away, the one that answered when it started; it moves when only
     *  the other one answers (a phone that left home Wi-Fi), see apiElsewhere. */
    volatile String apiOrigin;
    String streamOrigin, directHost, gameName = "";
    /** The game's stream seat path on streamOrigin ("/streaming", "/streaming2", ...): from RomM's host / the invite. */
    volatile String station = "/streaming";
    /** Where the game is: its phase moves only through GamePhase's moves (read the whole of it with phase()). */
    final GamePhase game = new GamePhase();
    /** A game of yours that was still running (the app closed during it, or another device started it), gone back into. */
    volatile boolean reattached;
    /** Gone back into a game another device started: whether others can join it isn't known here. */
    volatile boolean opennessUnknown;
    volatile boolean openToOthers; // this game was started with joining on
    boolean partyGame;                                  // the party's game (Party): started for it, or joined from it
    boolean stopped;                                    // off screen (Home, another app)
    private boolean countedUp;                  // this screen counts as a game screen up (MediaStart.game)
    boolean restarting;                         // finishing to start this same game again (Try again, open / close it)
    final java.util.List<String> asking = new java.util.ArrayList<>(); // asked to join, not answered yet
    volatile String noteWho; // the RomM account this device's claim note is kept for ("" unknown)
    /** "Start anyway" after RomM refused to make a save's own memory card the one it restores: not asked again. */
    volatile boolean cardAnyway;
    boolean gotPicture;
    /** Where the stream socket goes (its direct route at home, tried once); made again when the address changes. */
    private WsRoute route;
    private int reconnects;
    private final StreamOutage outage = new StreamOutage(); // one "connection lost" line per outage; when it began
    /** When this device lost its network during an outage (uptime ms), 0 while it has one. */
    private long offlineSince;
    /** How long the tries wait for a network that went away (a Wi-Fi dropout) before counting again. */
    private static final long OFFLINE_WAIT_MS = 45_000;
    /** A phone or tablet: Android's default network during the game (null on a TV, which doesn't watch: rule 16). */
    private StreamNet net;
    /** The network the latest connect went out on (null: a TV, or no default then). Main thread. */
    private android.net.Network linkNetwork;
    /** The network a move waits to settle on (settleMove), null: none. Main thread. */
    private android.net.Network settleTo;
    /** When the stream moves to a new default network (NetSwitch). Main thread. */
    private final NetSwitch netSwitch = new NetSwitch();
    private boolean stallWatching;
    /** The kind of network the stall watch stays on (a network that went says "no network" by then). Main thread. */
    private String stallFromKind;
    private long openedAt;
    long startedAt;
    private volatile long lastVideoAt;
    /** The host's frame acks: the newest frame and its arrival, kept together (FrameAck). */
    private final FrameAck frameAck = new FrameAck(System.currentTimeMillis(), System.nanoTime());
    /** Frame acks go from a thread of their own, as the web client's do from its socket worker: a busy screen never holds them. */
    private HandlerThread ackThread;
    private Handler acks;
    private final KeyAsk keyAsk = new KeyAsk();
    private android.net.wifi.WifiManager.WifiLock wifiLock;
    String token;

    // ---- the screen's parts: each holds its own state, this class wires them together ----
    /** Phones, the stream room, invites. */
    final StreamParty party = new StreamParty(this);
    /** A phone's player leaving or coming back while the game waits for them (the 5-minute wait). */
    final StreamAway stepAway = new StreamAway(this);
    /** The game menu's settings panels: Picture & sound, Others' cameras, Controller. */
    final StreamMenuPanels panels = new StreamMenuPanels(this);
    /** "Are you still playing?" */
    final StreamIdle idle = new StreamIdle(this);
    /** No free spot: the page, and waiting for one. */
    final StreamSpotWait spots = new StreamSpotWait(this);
    /** The start of your own game, from the picked start to a claimed console that is ready (StreamStart). */
    final StreamStart start = new StreamStart(this);
    /** A game of yours RomM still runs on this console: the busy page, going back in, save and quit it (StreamRunning). */
    final StreamRunning ownGame = new StreamRunning(this);
    /** The card at the end of a game others were in: who you played with, a party, a message. */
    final StreamEndCard endCard = new StreamEndCard(this);
    /** A game that ended without this screen ending it: the host's, RomM, my other device; the ask after a drop. */
    final StreamGameOver gameOver = new StreamGameOver(this);
    /** Whether the game's emulator stopped on the seat: no picture and no sound with the connection up (EmulatorStop). */
    private final EmulatorStop emulatorStop = new EmulatorStop();
    /** The picture for the in-game save the game files as it ends (the host's). */
    final StreamSavePicture savePicture = new StreamSavePicture(this);
    /** The numbers: the stats overlay, Debug mode's start log and the summary line at the end (made in onCreate). */
    StreamStats stats;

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
        Who.streamUp(this);
        if (getIntent().getBooleanExtra(EXTRA_KEEPER, false)) {
            // a tap on the game's notification found no game screen to bring back (the game just ended): the start screen
            startActivity(new Intent(this, StartActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finish();
            return;
        }
        Device.enter(this);
        store = new Store(this);
        stats = new StreamStats(this, store.fastSoundSeen());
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
        if (Device.touch(this)) { net = new StreamNet(this); net.start(); } // the stream follows the default network
        pacedNow = store.smoothPacing();
        android.view.Display shown = getWindowManager().getDefaultDisplay();
        video = new VideoPipe(this, pacedNow, shown.getAppVsyncOffsetNanos(), shown.getPresentationDeadlineNanos());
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
        watch = new WatchChoice(getIntent().getBooleanExtra(EXTRA_WATCH, false), watchParty());
        // a new game starts with the mic and camera off; a party's state, and the same game's, carry (MediaStart)
        if (MediaStart.newGame(Party.in(), getIntent().getBooleanExtra(EXTRA_SAME_GAME, false))) store.mediaOff();
        MediaStart.game(true);
        countedUp = true;
        if (partyGame && getIntent().getStringExtra(EXTRA_JOIN_PLATFORM) != null) { // a guest in the party's game
            Party.gameScreenIn(this, () -> {
                if (!Ui.alive(this)) return;
                Toasts.show(this, "The game ended. Back to the party.", Toasts.INFO, 3500);
                if (away()) PartyService.gameEnded(this, "The party game ended"); // the way back while away
                closeMenu();
                endSession(false, "Party game ended");
                finish();
                // wherever we came from: everyone meets in the party again (not over another app while away)
                if (backToParty()) startActivity(Party.screen(this));
            });
        }
        if (inviteLink != null) {
            role(StreamRole.INVITE);
            inviteConsole = InviteLinks.console(inviteLink);
            // whose game is known only once the stream server answers (prepareInvite names it then)
            launch.setSteps("Opening the invite", "Taking a seat in the game", "Connecting picture and sound", "Starting");
            work.post(this::prepareInvite);
        } else {
            work.post(this::readDecoders); // (first: a game of our own asks for H.265 only with them known, CodecChoice)
            work.post(this::prepare);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        inFront = true;
        main.removeCallbacks(batteryWatch);
        main.postDelayed(batteryWatch, 20_000);
        stepAway.keepGame(); // a game that started while this screen was paused but visible (split screen, an overlay)
        Toasts.reattach(this); // a toast from the screen before stays up here
        if (pads != null) pads.reloadOptions();
        hideSystemUi();
        Ui.applyDisplayMode(this);
        updateWifiLock(true);
        main.removeCallbacks(statsTick);
        main.postDelayed(statsTick, 1000);
        Hangout.listen(hang);
        Party.gameLines.add(partyLines);
        if (touchPad != null) touchPad.resume(); // (a folding phone's hinge is listened to while the game shows)
        stepAway.resumed(); // an Allow on the "can I join?" notification, or the ask card for one that came while away
    }

    // ---- a phone's "can I join?" notification while its player stepped away (Notify.askToJoin) ----------------

    /** NotifyOpen's Allow: the game comes forward with this action and the asker's name. */
    static final String ACTION_ALLOW = "com.yosemite.arcade.ALLOW", EXTRA_ALLOW = "allow";

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i); // (getIntent stays this game's own: its extras describe the game)
        stepAway.intent(i);
    }

    /** Allow, in front again: the same as the menu's "Let them in" (a closed game saves and opens to others). */
    void allowFromNotification(String name) {
        if (!phase().inGame() || !Ui.alive(this)) return;
        String asked = asked(name);
        if (asked == null) return; // answered meanwhile (the menu, Not now) or no longer waiting
        DebugLog.add(this, DebugLog.EVENT, "Allow from a notification: " + asked);
        letIn(asked);
    }

    /** The name a "can I join?" waits under, as it was asked (the last one that matches, any case); null when none. */
    private String asked(String name) {
        String asked = null;
        for (String n : asking) if (n.equalsIgnoreCase(name)) asked = n;
        return asked;
    }

    /** Not now on that notification (NotifyReceiver): they hear so, and the game stops waiting on them. Main thread. */
    void notNow(String name) {
        String asked = asked(name);
        if (asked == null) return;
        asking.remove(asked);
        Notify.askDone(this, asked);
        answer(asked, false, "can't let you in right now");
        DebugLog.add(this, DebugLog.EVENT, "Not now from a notification: " + asked);
    }

    /** Party chat during the game: a notice over the picture (the game menu's Party button answers). */
    private final Party.Lines partyLines = (from, text) -> {
        card("PARTY", from.isEmpty() ? null : from, from.isEmpty() ? "Party" : from, text, partyHint(this.panel != null, this.menuTab == 1), 8000);
        if (from.isEmpty()) return; // news like "Sam joined the party"
        // the party's game on the host's TV: the game's room reads the party too (not a line that came from it)
        if (!this.bridgingIn && bridgesParty()) toRoom(from + ": " + text); // (this.: declared below)
        main.post(() -> chatIn(from));
    };

    /** Where a party line is answered, said on its card: by where the player is now (null: right there, on the open Party tab). */
    static String partyHint(boolean menuOpen, boolean onPartyTab) {
        return !menuOpen ? "Open the game menu to answer" : onPartyTab ? null : "Answer under Party";
    }

    private long chatDrawnAt;      // when chatIn last filled the open Party tab again
    private boolean chatDrawWaits; // a refill is posted for after the 1.5 s gap
    private long chatAt;           // when the last chat line from someone else came in

    /**
     * A chat line from someone else (the party, or everyone in this game): like a message for the tab, but the focus
     * stays put. Menu closed: the next one opens on Party. Open on Game: a dot on Party. Open on Party: the line
     * shows, the focus where it was. A phone with its chat open shows the line there: seen, so nothing to open on.
     * Main thread.
     */
    private void chatIn(String from) {
        String me = Hangout.me();
        if (from == null || from.isEmpty() || "You".equals(from) || me != null && from.equalsIgnoreCase(me)) return;
        if (touchPad != null && touchPad.chatOpen()) { if (menuTab == 1) redrawChat(); return; } // (read where it came in)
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
        main.removeCallbacks(batteryWatch);
        Party.gameLines.remove(partyLines);
        Hangout.unlisten(hang);
        stopProbe("the app went to the background"); // (before the remote lets go: the probe lets go of its own press)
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
        stepAway.started();
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopped = true;
        endCard.leaving(); // the card at a game's end: leaving the app is Back
        // Leaving the app mid-game (Home button): save and quit right away, like RomM's own page does.
        // (still loading: nothing to save yet, and a save now could replace the last one; just free the console)
        // A phone or tablet whose game the game keeper holds: the game waits 5 minutes for you instead.
        // (Work that comes back late asks Ui.alive, as every screen does. Only the end itself asks isFinishing /
        // isDestroyed on purpose: here and in onDestroy (finishing, or only stopping?), StreamEndCard.leaving,
        // StreamAway.swiped and apiElsewhere's hangout move. A screen already finishing must still save and quit, and
        // still move the app's hangout; Ui.alive would call it gone, and during onDestroy it is destroyed already.)
        if (!isFinishing() && !game.ending()) {
            if (testing && !game.ran()) return; // the problem page's Connection test is over it: Back comes back to the page
            if (stepAway.left()) return; // a phone or tablet whose game the game keeper holds: it waits for you
            endSession(game.ran(), "Left the app");
            finish();
        }
    }

    // ---- a phone stepping away from its game: the 5-minute wait (StreamAway) ------------------------------

    /** The player is away now (StreamAway). Any thread. */
    boolean away() { return stepAway.on(); }

    /** Away, and someone joined the room of a host that was alone when it left (StreamAway.roomChanged). Main thread. */
    void roomChangedWhileAway() { stepAway.roomChanged(); }

    /**
     * The player stepped away (StreamAway): picture and sound stop here; mic and camera go off for now. watching: the
     * picture keeps coming and is acked, so the seat's shared picture never slows or stops for others. Main thread.
     */
    void awayStarts(boolean watching) {
        dismissLost();
        idle.dismiss();
        if (touchPad != null) touchPad.releaseAll();
        restPace("stepped away"); // nothing is decoded while away, watched or not
        SelkiesSocket s = link.socket();
        if (s != null) {
            if (!watching) s.sendText("STOP_VIDEO");
            s.setSilence(0); // a quiet game must not count as a dead connection meanwhile
        }
        if (!watching) stopAcks();
        main.removeCallbacks(statsTick);
        audio.stop();
        MineControl mine = party.mine;
        if (mine != null) mine.away();
        if (party.roomMedia != null) party.roomMedia.pause(true);
        Hangout.listen(hang); // only "game-over" acts while away: a guest still leaves when the host ends the game
    }

    /**
     * Back in time (StreamAway): the friends' voices and cameras again; mic and camera as they were, or started now
     * when the room came in while away (MineControl.back). Main thread.
     */
    void awayEnds() {
        SelkiesSocket s = link.socket();
        if (s != null) s.setSilence(15_000);
        if (party.roomMedia != null) party.roomMedia.pause(false);
        MineControl mine = party.mine;
        if (mine != null) mine.back();
    }

    /**
     * A game over (or left): the party screen comes next when this device is still in a party, unless the game ended
     * while its player was away (no screen of ours comes up over what they went to; the notification brings them back).
     * The one test for it; each way out adds only its own reason.
     */
    boolean backToParty() { return Party.in() && !stepAway.endedAway(); }

    @Override
    protected void onDestroy() {
        if (store == null) { super.onDestroy(); return; } // (closed in onCreate: nothing was started)
        if (countedUp) { countedUp = false; MediaStart.game(false); }
        if (net != null) net.stop(); // (not in onStop: a phone stepped away keeps its game)
        main.removeCallbacksAndMessages(null);
        Pairing.endFor(this); // (a controller pairing started from the game menu stops with it)
        stepAway.releaseLock();
        dismissLost();
        idle.dismiss();
        endCard.gone();
        if (!game.ending()) endSession(true, "Closed");
        teardown();
        for (String n : asking) { answer(n, false, "has ended their game"); Notify.askDone(this, n); }
        asking.clear();
        if (partyGame) {
            if (Party.hosting && !guest()) { // everyone in the party goes back to it, the host too (also when started from the library)
                Party.ended();
                if (isFinishing() && !restarting && backToParty()) startActivity(Party.screen(this));
            }
            else Party.gameScreenOut(this); // (only while it's this screen's: a Try again's new one holds them now)
        }
        Hangout.unlisten(hang);
        Hangout.release(this);
        if (touchPad != null) touchPad.stop();
        if (notes != null) notes.stop();
        if (Device.touch(this)) { // the game keeper lets go (the party's notification, or none)
            PartyService.dropGame(this); // (the swiped hook goes with the keeper)
        }
        ((InputManager) getSystemService(Context.INPUT_SERVICE)).unregisterInputDeviceListener(deviceListener);
        workThread.quitSafely();
        acks.removeCallbacksAndMessages(null);
        ackThread.quitSafely();
        savePicture.close();
        super.onDestroy();
    }

    private void teardown() { teardown(true); }

    /**
     * The decoders' release waits on locks held across a decoder's opening: about 0.1-0.5 s, seconds on a slow box
     * (review S9). A game that is over lets them go on RELEASE, one after another, so ending never freezes the screen;
     * a game that starts again in this screen (the restart to open or close it, mainly: later) waits for them here.
     */
    /**
     * A TV in a game: the standing mark while its mic or camera is on (icons alone, top right). In the hand the
     * controller's bar and the game menu show it.
     */
    private void liveMark() {
        if (!Device.tv(this)) return;
        boolean over = game.ending();
        LiveMark.show(this, !over && mineOn(false), !over && mineOn(true), Look.safeY(this, 32), Look.safeX(this, 40), false);
    }

    private void teardown(boolean behind) {
        LiveMark.hide(this);
        pads.setDirect(null);
        pads.stopRumble(); // the game is gone: no controller buzzes on into the library
        // runs twice (ending the session, then onDestroy): everything here must be safe to repeat
        stopProbe("the game ended");
        if (input != null) input.close(); // (the slots our connection holds end with the game)
        // the seat keeps the host's encoder as its own (seed_session): a game that ends on H.265 gives H.264 back,
        // so the next one there (a browser on RomM's page) starts on H.264 as before
        if (!guest()) sendH264();
        link.close();
        if (party.room != null) party.room.stop();
        if (party.roomMedia != null) party.roomMedia.stop();
        MineControl mine = party.mine;
        if (mine != null) mine.stop();
        // the phones stay on the app's phone page, waiting for the next game with their number
        if (party.phoneHost != null) { Phones.onNewCode.remove(party.newCode); Phones.detach(party.phoneHost); party.hub = null; } // (also with no page: on mobile data the game still took the phones)
        if (touchPad != null) touchPad.hide(); // its seat goes with the game
        final VideoPipe v = video;
        final AudioEngine au = audio;
        if (behind) RELEASE.execute(() -> { v.stop(); au.stop(); });
        else { v.stop(); au.stop(); }
        updateWifiLock(false);
    }

    /** One thread for letting a finished game's decoders go, in order (teardown runs twice: ending, then onDestroy). */
    private static final java.util.concurrent.ExecutorService RELEASE = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "arcade-release");
        t.setDaemon(true);
        return t;
    });

    // ---- screen ----------------------------------------------------------------------------------

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setFocusable(true);
        setContentView(root);
        surfaceView = new SurfaceView(this);
        root.addView(surfaceView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        seatPointer = new SeatPointer(this);
        root.addView(seatPointer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        surfaceView.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder h) {
                if (Build.VERSION.SDK_INT >= 30) {
                    // 60, or a fast phone screen's own speed under Lowest delay (ScreenRate: about 15 ms sooner at 120 Hz)
                    float[] offered = null;
                    try { offered = getWindowManager().getDefaultDisplay().getSupportedRefreshRates(); } catch (Exception ignored) { }
                    screenHz = ScreenRate.ask(!pacedNow, Device.tv(StreamActivity.this), offered);
                    try { h.getSurface().setFrameRate(screenHz, android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE); } catch (Exception ignored) { }
                }
                video.setSurface(h.getSurface());
            }
            @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { }
            @Override public void surfaceDestroyed(SurfaceHolder h) {
                video.setSurface(null); // no frame is decoded until the picture is back
                restPace("the picture is hidden");
                stopProbe("the picture went away");
            }
        });

        if (Device.touch(this)) {
            setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC); // the volume keys turn the game up, even before it makes a sound (Android 7/8 would pick the ringer)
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
        lp.setMargins(Math.round(Look.safeX(this, 32) * k), Math.round(Look.safeY(this, 28) * k), 0, 0); // (a TV: its safe area)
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
    void step(final int i, final String note) {
        main.post(() -> { if (launch != null && !launch.showingProblem()) launch.step(i, note); });
    }

    /** A step whose note says why it waits: no "Still waiting for <server>" line beside it (Launch.stepWaits). */
    void stepWaits(final int i, final String note) {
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

    /** The most save archives the start screen reads for its in-game save card, newest first, stopping at the first save (cards are kept). */
    private static final int START_READ = 12;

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
        final String about = str(rom, "summary");
        main.post(() -> {
            launch.setGame(gameName, platformName, emulator.isEmpty() ? null : emulator + " · streamed from " + serverName, null);
            launch.setAbout(about);
            // as drawn: "Reserving a GameCube console" (the chips above already say where it streams from)
            launch.rename(0, platformName.isEmpty() ? "Reserving a console on " + serverName
                    : "Reserving " + BrowseUi.aOrAn(platformName) + " " + platformName + " console");
            if (!emulator.isEmpty()) launch.rename(1, "Starting " + emulator);
        });
        coverArt = RommPictures.image(this, apiOrigin, str(rom, "path_cover_large"), 400, 600);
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
        if (ownGame.checkRunning()) return; // a game of yours still running on this console: offered back first
        if (rom.optBoolean("missing_from_fs")) {
            // RomM lists the game but its file is gone from the library folder: the seat could only refuse it.
            // Nothing is claimed, so no seat, party or running game is touched.
            DebugLog.add(this, DebugLog.EVENT, "Native stream: " + gameName + " (" + session.platform + ") is missing from the library folder on the server, not started");
            main.post(() -> fail("The game file is missing", start.missingText()));
            return;
        }
        // where to start: save states RomM offers for streams, in-game saves when the system can boot from one
        java.util.Set<Integer> pickable = new java.util.HashSet<>();
        int[] offered = session.resumableStates();
        if (offered == null && !start.statesAnyway && !getIntent().getBooleanExtra(EXTRA_FRESH, false)) {
            // not read is not "none": Resume would start from the title screen without a word (rule 8). Nothing is claimed yet.
            DebugLog.add(this, DebugLog.ERROR, "Native stream: the save states couldn't be read, asked before starting");
            start.savesAsk("Couldn't read your save states", "Your server didn't answer when the app asked for this game's save states. "
                    + "Starting anyway begins without one: from your newest in-game save, or from the title screen.",
                    this::prepare, () -> { start.statesAnyway = true; prepare(); });
            return;
        }
        if (offered != null) for (int id : offered) pickable.add(id);
        int forced = getIntent().getIntExtra(EXTRA_STATE, 0);
        if (forced > 0 && pickable.contains(forced)) { start.claim(forced, null, null); return; }
        int forcedSave = getIntent().getIntExtra(EXTRA_SAVE, 0);
        if (forcedSave > 0) {
            main.post(() -> launch.setSub("Starting with the in-game save you picked"));
            start.startWithSave(forcedSave);
            return;
        }
        final int onDisc = discNumber(getIntent().getIntExtra(EXTRA_DISC, 0));
        if (onDisc > 0) {
            pickedDisc = getIntent().getIntExtra(EXTRA_DISC, 0);
            main.post(() -> launch.setSub("Starting on disc " + onDisc));
            start.claim(null, null, null);
            return;
        }
        if (getIntent().getBooleanExtra(EXTRA_FRESH, false)) {
            main.post(() -> launch.setSub("Starting fresh"));
            start.claim(null, null, null);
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
            start.claim(newest, null, null);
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
        final StreamScreens.Choice cont = states.isEmpty() ? null : states.get(0);
        // GameCube, Wii, PS2 with a save state to continue from: the in-game saves not read is not "none". The newer
        // memory card would not be offered and Resume would go to the older state, so the player is asked as for a
        // card that couldn't be set (StreamStart.cardFailed; review 2026-12-24, 30). Nothing is claimed yet.
        final boolean cardMatters = !session.savePicker && cont != null && !cardAnyway;
        // a console with a save picker (N64, PlayStation, ...): not read is not "none" there either. A newer save of
        // the game's own would not be offered, and a state would start without the save from its own quit, so the
        // player is asked in that question's own words (StreamStart.savesUnread). "Start anyway" reads them as none.
        org.json.JSONArray saves = cardMatters || (session.savePicker && !start.savesAnyway) ? session.savesRead() : session.savesList();
        if (saves == null) {
            DebugLog.add(this, DebugLog.ERROR, "Native stream: the in-game saves couldn't be read, asked before starting");
            if (session.savePicker) start.savesUnread(this::prepare, this::prepare);
            else start.cardFailed(this::prepare, this::prepare);
            return;
        }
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
                start.claim(cont.stateId, null, null);
            } else start.claim(null, null, null);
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
            if (!Ui.alive(this) || game.ending()) return;
            picker = new StreamScreens.ResumePicker(this, gameName, line, coverArt, romJson == null ? "" : str(romJson, "platform_slug"), cont, inGame, fresh, others, total, why, warning, c -> {
                root.removeView(picker);
                picker = null;
                launch.setSub(c.stateId != null ? "Continuing from your save state of " + lower(c.when)
                        : c.saveId != null ? "Starting with your in-game save of " + lower(c.when) : "Starting fresh");
                if (c.stateId != null) startStateAt = c.time;
                if (c.saveId != null && !session.savePicker) work.post(() -> start.startWithSave(c.saveId));
                else work.post(() -> start.claim(c.stateId, c.saveId, null));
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
            c.picture = RommPictures.image(this, apiOrigin, c.picUrl, i == 0 ? 980 : 330, i == 0 ? 380 : 160);
            if (c.picture != null) continue;
            if (!standInRead) {
                standInRead = true;
                String p = GameData.standIn(GameData.shots(romJson));
                if (p != null) standIn = RommPictures.image(this, apiOrigin, p, 980, 380);
            }
            c.picture = standIn;
            c.standIn = true;
        }
    }

    // ---- your own game still running on this console (the app closed during it, or another device started it) --

    /**
     * The late warning after a save and quit on a console with no save states (StreamSession.checkFiled): run on the
     * save job's thread when no save from the game reached RomM within the minute. Shown wherever the player is now.
     */
    Runnable notFiled(String game) {
        final android.content.Context app = getApplicationContext();
        return () -> {
            DebugLog.add(app, DebugLog.ERROR, "Native stream: no save from " + (game == null || game.isEmpty() ? "the game" : game)
                    + " reached RomM within a minute of its save and quit (a console with no save states)");
            Toasts.show(app, StreamSession.notFiledWords(game), Toasts.WARN, 6000);
        };
    }

    /** Lets go of a game gone back into without ending it (no call to RomM, which saves it after about 3 minutes
     *  if nobody comes back). Later endSession calls do nothing: ending is set. */
    void detach(String why) {
        if (!game.end(null)) return;
        stats.summary(why + ", left running");
        teardown();
    }

    /** This device's note of the game it claims (see Store.streamClaim). Any thread but the main one. */
    void writeNote(int disc) {
        String at = session.claimedAt;
        if (at == null || guest()) return; // a guest claims nothing (and in by a link has no server)
        if (noteWho == null) noteWho = Presence.me(apiOrigin);
        if (noteWho.isEmpty()) return;
        try {
            org.json.JSONArray tvs = new org.json.JSONArray();
            for (int n : RoomLink.numbers()) tvs.put(n);
            JSONObject phones = party.roomMarks();
            if (phones == null) phones = keptMarks;
            store.setStreamClaim(serverId(), noteWho, new JSONObject().put("romId", romId).put("romName", gameName)
                    .put("platform", session.platform).put("container", session.container == null ? "" : session.container)
                    .put("claimedAt", at).put("save", session.startSave).put("open", openToOthers).put("disc", disc).put("pid", android.os.Process.myPid())
                    .put("tvs", tvs).put("phones", phones == null ? new JSONObject() : phones));
        } catch (Exception e) { DebugLog.add(this, DebugLog.ERROR, "Native stream: this device's note of its game not written: " + e); }
    }

    /** Going back in: what the phones had said in this game's room (from its claim note), for the new room link. */
    volatile JSONObject keptMarks;

    /** A phone in the room said what it wants, or left: the claim note keeps it (any thread). */
    void noteChanged() { work.post(() -> { if (!game.ending()) writeNote(currentDisc); }); }

    void clearNote(String claimedAt) {
        String who = noteWho;
        if (who != null && !who.isEmpty()) store.clearStreamClaim(serverId(), who, claimedAt);
    }

    /**
     * A time from StreamScreens.when inside a sentence: only its day word goes small ("since today, 8:40 PM", "of
     * yesterday, ...", "last night, ..."); a date keeps its month's capital ("since Dec 12, 1:19 PM").
     */
    static String lower(String when) {
        if (when == null || when.isEmpty()) return "";
        for (String day : new String[]{"Today", "Yesterday", "Last night"})
            if (when.startsWith(day)) return Character.toLowerCase(when.charAt(0)) + when.substring(1);
        return when;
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
        token = t;
        roomUserToken = t;
        gameName = seat.gameName;
        session.emulator = seat.emulator;
        final String host = seat.controllerName;
        inviteHost = host;
        party.invitePublicId = seat.userPublicId;
        party.inviteName = guestName();
        final boolean watching = "readonly".equals(seat.userPermission);
        role(watching ? StreamRole.INVITE_WATCHING : StreamRole.INVITE); // (a guest from the start: this only says whether it watches)
        DebugLog.add(this, DebugLog.EVENT, "Join a friend's game: seated in " + gameName + " (" + host + "'s game"
                + (watching ? ", watching" : "") + "), named " + (party.inviteName.isEmpty() ? "by the stream server (we have no name)" : party.inviteName));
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
        for (int i = 0; i < 4 && !r.ok() && r.code != 0 && !r.csrf() && (partyGame || i < 1) && !game.ending(); i++) {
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
        role(StreamRole.JOINED);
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
    private void seats(SelkiesSocket from, String json) {
        // the seat is this connection's: a message from one a reconnect replaced (before or while it is posted) is
        // not given to the next one's input (SP-D7, rule 10): WsSlot gives it only while `from` is the connection
        // now, and the posted part asks again
        try {
            JSONObject o = new JSONObject(json);
            int[] allowed;
            // The host is unrestricted only when the server gives it no slot; since the Dec 2026 stream server it
            // holds one slot or more like everyone else and other indexes are refused ("DENIED gamepad input"). There
            // a host with no slot gave its own to a guest (a phone took player 1): it holds none, and players here
            // take more slots for this connection (StreamInput.OwnRoom) instead of driving the guest's.
            boolean host = "controller".equals(o.optString("role"));
            if (host && (o.isNull("slot") || !o.has("slot"))) allowed = store.hostHoldsSlot(serverId()) ? new int[0] : null;
            else {
                if (host) store.setHostHoldsSlot(serverId());
                allowed = StationApi.slots(o);
            }
            final int[] a = allowed;
            main.post(() -> {
                StreamInput in = input;
                if (in == null || !link.current(from)) return;
                in.setAllowed(a);
                in.onPadsChanged(pads);
                if (a != null) {
                    StringBuilder players = new StringBuilder();
                    for (int i : a) players.append(players.length() == 0 ? "" : ", ").append(i + 1);
                    String which = a.length == 0 ? "watching (no player seat yet)" : (a.length > 1 ? "players " : "player ") + players;
                    DebugLog.add(this, DebugLog.EVENT, "Native stream: our seat: " + which);
                    if (guest()) seatNotice(a.length == 0 ? 0 : a[0] + 1);
                }
                // a phone's controller that waited for a seat (a guest the host hadn't seated yet) comes up on it
                if (touchPad != null) touchPad.seatsChanged();
                joinedLate();
            });
        } catch (Exception e) {
            main.post(() -> unrestricted("its seat message couldn't be read"));
        }
    }

    static final String WATCHING_NOTE = "You're watching. The host can give you a player seat.";
    /** How long a guest without a seat waits before it is told it watches: the host's app seats it within seconds. */
    static final long SEAT_WAIT_MS = 12_000;
    private String saidSeat;         // the seat a guest was last told
    private final Runnable sayWatching = () -> { if (!game.ending()) sayNotice(WATCHING_NOTE); };

    /**
     * A guest's seat in words (seat 0: none). Every connect and reconnect starts without one and the host's app
     * seats the guest a few seconds later, so "watching" waits SEAT_WAIT_MS for that seat (at once for a watcher's
     * link, where none comes), and a seat already said isn't said again. Main thread.
     */
    private void seatNotice(int seat) {
        main.removeCallbacks(sayWatching);
        if (seat > 0) seatAsked = false;
        if (watch.watching()) return; // (its own choice, said when it was made; a seat on its way back is no news)
        if (seat > 0) sayNotice("You're player " + seat);
        else if (role.watchesOnly()) sayNotice(WATCHING_NOTE);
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
        if (in == null || in.seated() || guest() || game.ending()) return;
        DebugLog.add(this, DebugLog.EVENT, "Native stream: the stream server " + why + ", pads go on every index");
        in.setAllowed(null);
        in.onPadsChanged(pads);
    }

    private final Runnable seatFallback = () -> unrestricted("named no seat 3 s after connecting");

    /** "An administrator (admin) ended your game. Reason: …" from RomM's termination. */
    static String endedText(JSONObject t, String fallback) {
        if (t == null) return fallback;
        String by = str(t, "ended_by"), why = str(t, "reason");
        String m = by.isEmpty() ? fallback : "An administrator (" + by + ") ended your game.";
        return why.isEmpty() ? m : m + " Reason: " + why;
    }

    // ---- other Yosemite Arcade devices on the server (the hangout): "can I join?", messages, the party ------------

    /** What an asker hears when the phone's player is away and Android can't ask them (notifications off). */
    static final String AWAY_ANSWER = "is away from their game. They'll see your ask when they're back.";

    final Hangout.Listener hang = (type, from, m) -> {
        // a phone's player stepped away: it waits for them (an ask to join becomes a notification with Allow / Not now)
        // (a game gone on to another of my devices lets go here too, or the end of the wait would end it there)
        if (away() && !"game-over".equals(type) && !"ask".equals(type) && !"game-moved".equals(type) && !"game-ended".equals(type)) return false;
        String who = from.isEmpty() ? "Someone" : from;
        switch (type) {
            case "ask":
                // not ours to open (or another game: one of my other devices runs the one asked for): they hear "not
                // now", unless that other device is in the hangout to answer itself (Hangout.deliver)
                if (guest() || !phase().inGame() || m.optInt("rom_id") != romId) return false;
                if (opennessUnknown) { // gone back into a game another device started: its joining can't be changed here
                    answer(from, false, "can't open this game to others right now");
                    DebugLog.add(this, DebugLog.EVENT, who + " asks to join (started on another device)");
                    Overlays.person(this, root, who, who + " asks to join  ·  this game was started on another device, so it can't be opened to others from here");
                    return true;
                }
                if (!openToOthers && !session.liveStates) { // opening a running game = save state, quit, start from it: not on this console
                    answer(from, false, "can't open this game to others while it runs");
                    DebugLog.add(this, DebugLog.EVENT, who + " asks to join (this console can't open a running game)");
                    Overlays.person(this, root, who, who + " asks to join  ·  this console can't open a game that is already running. To let people in, start it with Others can join on.");
                    return true;
                }
                if (!asking.contains(from)) asking.add(from);
                DebugLog.add(this, DebugLog.EVENT, who + " asks to join");
                if (away()) { // (a phone, the game waiting for its player): Android's notification asks them
                    if (Notify.askToJoin(this, from, gameName, openToOthers, party.roomHasOthers())) return true;
                    // notifications are off for the app: nobody can be asked now. They hear so at once (never left
                    // waiting), and the ask stays: the game's card and menu offer it when the player is back, and a
                    // yes then lets them in by themselves (later: their ask still stands)
                    try {
                        Hangout.send("answer", new JSONObject().put("rom_id", romId).put("ok", false).put("later", true)
                                .put("text", AWAY_ANSWER), from);
                    } catch (Exception ignored) { }
                    DebugLog.add(this, DebugLog.EVENT, who + " asks to join: notifications are off, told they're seen on return");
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
                Overlays.person(this, root, who, who + (m.optBoolean("ok") ? " said yes" : " " + m.optString("text", "can't let you in right now")));
                return true;
            case "invite":
                card("INVITE", who, who + " invites you to play", m.optString("rom_name", "A game"), "It waits for you after this game", 10_000);
                return false; // the card comes up again on the next of our screens
            case "party-invite":
                card("PARTY", who, who + " invites you to a party", "", "It waits for you after this game", 10_000);
                return false;
            case "game-over": return gameOver.hostSaysOver(from, m); // the host of the game we joined ended it
            case "game-moved": return gameOver.moved(from, m); // I went back into this game on another of my devices
            case "game-ended": return gameOver.savedOnAnother(from, m); // I saved and quit it on another of my devices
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
        if (game.ending() || guest() || session.claimedAt == null || !session.liveStates) return;
        closeMenu();
        game.end(phase());
        stats.summary(open ? "Reopening for others, saved" : "Closing to others, saved");
        if (!open && openToOthers) { // the people who joined leave at once (else they retry a while)
            try { Hangout.sendEach("game-over", new JSONObject().put("rom_id", romId)); } catch (Exception ignored) { }
        }
        // everyone seated through the stream room (phones on the server's page, links) loses that seat with this
        // session: they hear why, and the new code is on screen once the game is back (EXTRA_RESEAT)
        boolean dropsRoom = open && party.roomHasOthers();
        if (dropsRoom && party.room != null) {
            party.room.chat("The game restarts to let someone in: scan its code again in a few seconds.");
            // a guest TV in the room hears it is a restart, not the end (no "<host> ended the game" card)
            try { party.room.sayEnding(gameOver.word().put("restart", true)); } catch (Exception ignored) { }
        }
        teardown(false); // (the game starts again in this screen: its decoders are let go first)
        // said on the screen until the game is back (the save can take a while: a toast went and left a dead screen)
        Overlays.notice(this, root, open ? "Saving, then opening your game to others. It starts again by itself…"
                : "Saving, then closing your game to others. It starts again by itself…", 180_000);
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
                Intent again = new Intent(getIntent()).putExtra(EXTRA_NEWEST, saved).putExtra(EXTRA_OPEN, open).putExtra(EXTRA_CLOSED, !open).putExtra(EXTRA_SAME_GAME, true);
                again.removeExtra(EXTRA_STATE);
                again.removeExtra(EXTRA_SAVE);
                again.removeExtra(EXTRA_FRESH);
                again.removeExtra(EXTRA_PICK);
                if (saved) again.removeExtra(EXTRA_DISC); // (not saved: it starts over, on the disc that was picked)
                if (!open) again.removeExtra(EXTRA_LET_IN);
                if (dropsRoom) again.putExtra(EXTRA_RESEAT, true); else again.removeExtra(EXTRA_RESEAT);
                if (!Ui.alive(this) || stopped) { finish(); return; } // they left meanwhile (Home): saved, and it stays quit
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
        Intent again = new Intent(getIntent()).putExtra(EXTRA_SAME_GAME, true);
        String back = session.claimedAt;
        if (reattached && back != null) { // a game gone back into keeps running: Try again goes back in again
            detach("Try again");
            again.putExtra(EXTRA_REATTACH, back);
        } else endSession(false, "Try again");
        restarting = true;
        finish(); // first: a singleTop screen that isn't finishing would just get the intent itself
        startActivity(again);
    }

    /**
     * Back to the game page: frees anything claimed without saving, except a game gone back into whose picture
     * never showed, which is saved and quit, or stays running after giveUp let go of it (see endSession).
     */
    void leave() {
        endSession(false, "Back before playing");
        finish();
    }

    final Runnable heartbeat = new Runnable() {
        @Override public void run() {
            // (ended by RomM: nothing more goes to RomM for it; a beat after the "Session ended" page would find
            // it ended once more and put the page up a second time)
            if (game.ending() || game.endedByRomm()) return;
            RommApi.Reply beat = session.beat();
            // the missed heartbeat, at once (a 404 too: it may be another server at an address left behind)
            if (StreamSession.elsewhereMayAnswer(beat.code) && !game.ending() && apiElsewhere()) beat = session.beat();
            apiSilent = StreamSession.silent(beat.code);
            // RomM stopped accepting the sign-in (review S4): said now, while the game still runs on the server, rather
            // than "Connection lost" when RomM drops it later. Nothing is released (refused: the note stays, Resume finds it)
            if (StreamSession.refused(beat.code) && !game.ending() && signInRefused()) {
                main.post(() -> fail("Your sign-in stopped working", "RomM no longer accepts " + Device.here(StreamActivity.this)
                        + "'s sign-in, so the game can't be saved from here. It is still running on the server: sign in again, then Resume it from its page."));
                return;
            }
            String dropped = session.containerDropped;
            if (dropped != null && !dropped.equals(droppedLogged)) {
                droppedLogged = dropped;
                DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: RomM found no game of yours in container " + dropped
                        + " but did by its claim alone: this game's calls leave the container out from now on");
            }
            if (beat.code == 404 && !game.ending()) {
                // RomM finds no game of ours by this claim, also without naming a container (StreamSession.control):
                // its status says whether it is over (saved and quit on another device, or ended by RomM). Still ours
                // or no answer: go on.
                int own = session.ownSession(session.platform, session.claimedAt).state;
                if (game.ending()) return;
                if (StreamSession.overAfterBeat(beat.code, own)) {
                    game.rommEnded(); // (nothing more goes to RomM for it)
                    main.post(() -> gameOver.own("a heartbeat got 404"));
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
                game.rommEnded();
                clearNote(session.claimedAt);
                main.post(() -> {
                    if (gameOver.over()) return; // (found over another way meanwhile, e.g. asked after a drop: its page is up or on its way)
                    if (away()) PartyService.gameEnded(StreamActivity.this, "Your game ended on the server"); // away: the notification says why it is gone
                    fail("Your game ended", endedText(s.optJSONObject("termination"), "Your game ended on the server."));
                });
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
     * (heartbeat, save and quit, release) and the hangout there, and the stream and its room when they went to that
     * address. True when it moved. Not on the main thread. A TV's
     * address doesn't change during a game: the ladder gives the same one and nothing moves.
     */
    boolean apiElsewhere() {
        if (role.byInvite()) return false; // a game on a friend's server: our server's addresses don't apply
        Store.Server sv = store.active();
        Library.Pick p = sv == null ? null : Library.choose(sv);
        String o = p == null || p.address == null || p.probe == null || p.probe.base == null ? null : Romm.origin(p.probe.base);
        if (o == null || o.equals(apiOrigin)) return false;
        DebugLog.add(this, DebugLog.NETWORK, "Native stream: RomM answers at the " + (p.home ? "home" : "away") + " address now");
        final String was = apiOrigin;
        apiOrigin = o;
        Library.answered(sv, p); // the app's address and home/away follow (the hangout, covers, the start rate's kind)
        session.api = o;
        main.post(() -> {
            if (game.ending() || isDestroyed()) return;
            // a stream that went to "the address in use" (the away address isn't https) follows it, by the same rule
            // that picked it at the start; else every reconnect went to the address that no longer answers
            // (review 2026-12-24, 32). An https away address was the stream's from the start and stays.
            if (was != null && was.equals(streamOrigin)) {
                String so = Library.streamOrigin(sv, o);
                if (!so.equals(streamOrigin)) {
                    DebugLog.add(this, DebugLog.NETWORK, "Native stream: the stream's address follows (the next connect goes to the " + (p.home ? "home" : "away") + " address)");
                    streamOrigin = so;
                    directHost = null;
                    RoomLink r = party.room; // the game's room is on the stream's address: its next join follows
                    if (r != null) r.moveTo(so);
                }
            }
            Hangout.hold(this, this, o); // (the hangout moves when the address differs)
        });
        return true;
    }

    // ---- 2. connection ---------------------------------------------------------------------------

    /** The one pending (re)connect: scheduling it again replaces the earlier one, so two sockets never run. */
    private final Runnable connectTask = this::connect;

    /** No (re)connect waits any more: the game is over. */
    void stopReconnecting() { main.removeCallbacks(connectTask); }
    int volumePct = 100; // the menu's volume (StreamMenuPanels), kept for each new sound engine
    private int soundRestarts; // a sound engine that dies by itself is made again, at most this many times a game

    /** A fresh sound engine (each connection gets one), keeping the volume picked in the menu. */
    private void newAudio() {
        audio.stop();
        audio = new AudioEngine();
        audio.setVolume(volumePct);
    }

    /**
     * The host's TV: a second controller or phone here plays on this same connection. Our room gives the connection one
     * more gamepad slot (assign_slot with our own publicId) and takes back one nobody here uses (release_slot); the stream
     * socket's ROLE_UPDATE then names the new list (seats). Room calls on the main thread (StreamInput holds its lock).
     */
    private boolean fullSaid; // "No free player spot" shown for this full spell

    private final StreamInput.OwnRoom ownRoom = new StreamInput.OwnRoom() {
        @Override public void claim(String forWhom) {
            main.post(() -> {
                if (game.ending()) return;
                RoomLink r = party.room;
                int got = r == null ? -1 : r.claimOwn();
                StreamInput in = input;
                if (in != null) in.claimAnswer(got);
                if (got > 0) { fullSaid = false; DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: asked for player " + got + " on our own connection, for " + forWhom); }
                else if (got == 0) {
                    DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: no free player seat for " + forWhom + " (all four are held)");
                    // said once while the game stays full (the ask repeats every minute by itself)
                    if (!fullSaid) Overlays.notice(StreamActivity.this, root, "No free player seat for " + forWhom + " (the game is full)");
                    fullSaid = true;
                }
            });
        }
        @Override public void release(int slot) {
            main.post(() -> {
                if (game.ending()) return;
                RoomLink r = party.room;
                if (r != null && r.releaseOwn(slot)) DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: gave player " + slot + " back (" + (watch.watching() ? "this device watches" : "nobody here played it for " + OwnSlots.LET_GO_MS / 1000 + " s") + ")");
            });
        }
    };

    /**
     * A guest's device: a second controller or phone here plays on this same connection too, on one more slot the host
     * gives it. Only the host may give or take a slot, so we ask it over the room (RoomLink.askSeat, FRAME_SEAT) once we
     * hold a seat; it answers with assign_slot for our publicId (ROLE_UPDATE names the longer list) or "none". A slot
     * nobody here has used for 30 s goes back the same way (RoomLink.giveBack). Main thread for the room calls.
     */
    private final StreamInput.OwnRoom guestRoom = new StreamInput.OwnRoom() {
        @Override public boolean asksHost() { return true; }
        @Override public void claim(String forWhom) {
            main.post(() -> {
                if (game.ending()) return;
                RoomLink r = party.room;
                int got = r == null ? -1 : r.askSeat();
                StreamInput in = input;
                boolean noAnswer = in != null && in.claimAnswer(got);
                String host = hostName().isEmpty() ? "the host" : hostName();
                if (got > 0 && !noAnswer) DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: asked " + host + " for one more player seat, for " + forWhom);
                else if (noAnswer) {
                    // an older app, or RomM's web player, hosts: it skips the ask; the player waits as one without a seat
                    DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: " + host + "'s app didn't answer " + OwnSlots.TRIES
                            + " asks for one more player seat (an older version, or RomM's web player, gives guests one seat only); "
                            + forWhom + " waits, asking again in " + OwnSlots.NONE_WAIT_MS / 1000 + " s");
                }
            });
        }
        @Override public void release(int slot) {
            main.post(() -> {
                if (game.ending()) return;
                RoomLink r = party.room;
                if (r != null && r.giveBack(slot)) DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: gave player " + slot + " back to the host (" + (watch.watching() ? "this device watches" : "nobody here played it for " + OwnSlots.LET_GO_MS / 1000 + " s") + ")");
            });
        }
    };

    // ---- watch or play ----------------------------------------------------------------------------------------------

    /** This device's own choice to watch this game or to play in it (the join choice, the game menu's Party tab). */
    WatchChoice watch = new WatchChoice(false, null);
    /** A guest that watched asked the host for a seat again and has neither a seat nor a "none" yet. */
    private boolean seatAsked;

    /** Someone plays on this device, or it holds a seat: only then is there a seat to give up ("Just watch"). */
    private static boolean playsHere(java.util.List<StreamParty.Person> here) {
        for (StreamParty.Person x : here) if (x.local && x.seat > 0) return true;
        return false;
    }

    /** A guest's ask to play again is on its way to the host (the finger controller says so while it waits). */
    boolean seatAsking() { return seatAsked; }

    /** The party the choice is kept for: this game's, when it is the party's game. */
    private String watchParty() { return partyGame && Party.in() ? Party.id : null; }

    /**
     * May this device switch to watching? Not on a watcher's link (it only watches), and not while phones play
     * through this device: watching is for the whole device, and their seats would go with it.
     */
    boolean canWatch() {
        return !role.watchesOnly() && (party.hub == null || party.hub.players().isEmpty());
    }

    /**
     * "Just watch": the controllers here and the finger controller leave the game with nothing held, and this device's
     * seats go back at once (StreamInput.sitOut), so someone else can have them. A guest says so to the host
     * (RoomLink.WATCHES), which takes its seats and gives it none until it asks. Main thread.
     */
    void justWatch() {
        if (game.ending() || !canWatch() || !watch.set(true, watchParty())) return;
        seatAsked = false;
        main.removeCallbacks(sayWatching);
        if (touchPad != null) touchPad.hide();
        StreamInput in = input;
        if (in != null) in.sitOut(true);
        sayKind();
        DebugLog.add(this, DebugLog.EVENT, "Native stream: this device watches now (its player seats go back)");
        Overlays.notice(this, root, WATCH_NOW);
        playersChanged();
    }

    static final String WATCH_NOW = "You're watching. Take a seat from the menu any time.";
    static final String NO_SEAT = "No seat is free, so you're still watching";

    /**
     * "Take a seat": the controllers here are in the game again, without anyone pressing. A guest asks the host first
     * (RoomLink.PLAYS: it is seated at once, or told there is no seat, guestSeatRefused). quiet: a phone scanned in to
     * play here, which says its own line. Main thread.
     */
    void takeSeat(boolean quiet) {
        if (game.ending() || !watch.set(false, watchParty())) return;
        seatAsked = guest();
        sayKind();
        StreamInput in = input;
        if (in != null) in.sitOut(false);
        DebugLog.add(this, DebugLog.EVENT, "Native stream: this device plays again" + (guest() ? " (asked the host for a seat)" : ""));
        if (touchPad != null && phase().inGame()) touchPad.show(); // (it says itself when it has to wait for its seat)
        else if (!quiet) Overlays.notice(this, root, guest() ? "Asking the host for a seat" : "You're back in the game");
        playersChanged();
    }

    /**
     * A guest that chose says which to the host's room, now and on every room connect (the host forgets what someone
     * said once they are gone from its list). One that never chose says nothing and is seated as ever. The host's own
     * choice needs no word: it gives its own seats back. Any thread.
     */
    void sayKind() {
        RoomLink r = party.room;
        WatchChoice w = watch;
        if (r != null && guest() && w.chosen()) SeatLink.sayKind(r, w.kind(), 1);
    }

    /** A guest: the host has no seat for one more player here (every slot is held, or the game takes no more). Main thread. */
    void guestSeatRefused() {
        StreamInput in = input;
        if (in == null || game.ending()) return;
        if (seatAsked && in.heldSlots().isEmpty()) { // asked to play after watching, and no seat is free: watching again
            seatAsked = false;
            watch.set(true, watchParty());
            if (touchPad != null) touchPad.hide();
            in.sitOut(true);
            sayKind();
            DebugLog.add(this, DebugLog.EVENT, "Native stream: the host has no free player seat: this device goes on watching");
            Overlays.notice(this, root, NO_SEAT);
            playersChanged();
            return;
        }
        in.claimAnswer(0);
        DebugLog.add(this, DebugLog.EVENT, "Native stream: the host has no free player seat for one more player here");
        Overlays.notice(this, root, "No free player seat for one more player (the game is full)");
    }

    void connect() {
        if (game.ending() || game.endedByRomm()) return;
        frameAck.reset(); // nor be acked on the new one
        // At home: straight to the NAS for the https name (no router detour), once; then the normal way.
        if (route == null || !route.origin.equals(streamOrigin)) route = WsRoute.of(streamOrigin, directHost);
        video.host = !guest(); // a guest's LOST_FRAME and DECODE_PACE never go out (rule 10)
        video.shared = guest() || party.othersSeePicture(); // (a keyframe asked here reaches them too; statsTick keeps it up)
        askCodec(); // (the format this connect asks for: onOpen, on the reading thread, only reads it)
        linkUp = false;
        stopProbe("the stream connected again");
        stopStallWatch(); // (a watch is of the connection it began on: this one is new)
        SelkiesSocket socket = link.open(this); // (the older connection closed first: it must not keep feeding the decoder)
        stats.netDelay.newConnection(); // (the overlay's delay starts again, and this connection's own count towards giving up)
        // a phone or tablet: the connection stays on the network it is made on, and the stats read that one
        android.net.Network on = net == null ? null : net.now();
        socket.network = on;
        linkNetwork = on;
        stats.network(on);
        socket.silenceTimeoutMs = 15_000; // a stream sends picture or sound all the time: 15 s of nothing = reconnect
        StreamInput before = input;
        if (before != null) before.close(); // its check for unused slots would give back ones the new input uses
        input = new StreamInput(socket);
        input.takeOver(before); // everyone here keeps the seat they played on (the new connection's seats follow)
        input.onSeats = () -> { main.post(Phones::seatsChanged); main.post(this::playersChanged); }; // phones show the player number the game gives them
        // players beyond the slots we hold take more for this connection: the host's from its room (the server keeps them
        // for our token across a reconnect, and AUTH_SUCCESS names them again), a guest's from the host
        input.setOwnRoom(guest() ? guestRoom : ownRoom);
        input.setGuestP1(party.guestHeld.contains(1));
        input.onPointer = (x, y, held) -> main.post(() -> showPointer(x, y, held));
        input.setTouchZone(touchZone());
        if (before == null && watch.watching()) input.sitOut(true); // (a later connection takes it over from the one before)
        if (party.hub != null) for (java.util.Map.Entry<Integer, String> e : party.hub.players().entrySet()) {
            input.externalConnect(e.getKey(), e.getValue(), party.heldHook(e.getKey())); // phone players keep their places after a reconnect, and what they hold
        }
        if (touchPad != null) touchPad.reconnected(input); // and so does the controller on this phone's screen
        openedAt = 0;
        String tcpHost = socket.connect(route, SelkiesSocket.streamPath(station), SelkiesSocket.streamProtocols(token));
        if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: connecting via " + tcpHost + " " + station
                + (on == null ? "" : " on " + net.kind(on)));
    }

    /** The stream's current connection went straight to the NAS (home route). */
    boolean wentDirect() { WsRoute r = route; return r != null && r.lastWasDirect(); }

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

    /** The encoder this connection asks for: Debug mode's codec hook, else CodecChoice's (H.265 only for a game played alone). */
    private String encoder() {
        if (guest()) return CodecChoice.H264; // (the seat ignores a guest's SETTINGS: said as ever)
        String e = forcedEncoder();
        return e != null ? e : codec.asked();
    }

    private String forcedEncoder() {
        String e = debugEncoder;
        return e != null && store.debug() && !CODEC_AUTO.equals(e) ? e : null;
    }

    /** Debug mode's `--es codec auto`: this device's games choose their format (CodecChoice), which is off for players. */
    static final String CODEC_AUTO = "auto";

    private boolean mayChooseCodec() {
        return CodecChoice.FOR_PLAYERS || (store.debug() && CODEC_AUTO.equals(debugEncoder));
    }

    /** H.264 or H.265 for this game, and what the device learns from it (CodecChoice). */
    final CodecChoice codec = new CodecChoice();
    /** The device's hardware H.265 decoder (null: none) and its H.264 decoder, read once a game before its start (work thread). */
    private volatile String hevcDecoder, avcDecoder;
    /** A game of our own started fresh here (StreamStart): nobody can be in it before the room lists them. */
    volatile boolean freshStart;
    private boolean codecSaid, seatSaid; // (the event log: once a game)
    /** The SETTINGS the current connection sent (a move back to H.264 sends them again, only the encoder changed). */
    private volatile String sentSettings;

    private void readDecoders() {
        try {
            hevcDecoder = Decoders.hardware("video/hevc");
            avcDecoder = Decoders.pick("video/avc");
        } catch (Exception e) { DebugLog.add(this, DebugLog.ERROR, "Native stream: the decoders not read: " + e); }
    }

    private CodecChoice.Device codecFacts() { return store.codecFacts(hevcDecoder, avcDecoder); }

    /**
     * Nobody else sees this game's picture, as far as is known: not a guest, nobody in the room who takes the picture,
     * not the party's game, and the room has listed who is in it (a game gone back into, or a reconnect, may have guests
     * already; a fresh start has nobody until the room says so). Joining allowed alone does not count, nor phones that
     * are only controllers. Main thread (othersSeePicture).
     */
    private boolean aloneNow() {
        return !guest() && !party.othersSeePicture() && !partyGame && (freshStart || party.roomListed());
    }

    /** Each connect, main thread: the format it asks for (CodecChoice.connect; encoder() reads it on the reading thread). */
    private void askCodec() {
        if (guest()) return;
        String was = codec.asked();
        if (!mayChooseCodec() && forcedEncoder() == null) { codec.stayOff(); return; }
        String now = codec.connect(System.currentTimeMillis(), aloneNow(), store.seatHevc(), codecFacts(), forcedEncoder() != null);
        if (!codecSaid) {
            codecSaid = true;
            if (store.debug() && forcedEncoder() == null) DebugLog.add(this, DebugLog.EVENT, CodecChoice.H265.equals(now)
                    ? "Native stream: H.265 for this game (" + (codec.trial() ? "this device's trial" : "played alone") + ", decoder " + hevcDecoder + ")"
                    : "Native stream: H.264 for this game (" + codec.firstWhy() + ")");
        } else if (CodecChoice.H265.equals(was) && CodecChoice.H264.equals(now)) {
            DebugLog.add(this, DebugLog.EVENT, "Native stream: H.265 -> H.264 at this connect (someone else sees the picture)");
        }
    }

    /** Each stats tick, a game of our own: the trial, and a move back to H.264 when one is due (CodecChoice.tick). */
    private void codecTick() {
        if (guest()) return;
        String hevc = hevcDecoder;
        boolean outOfTries = hevc == null || video.codecNow() != CodecChoice.HEVC || Decoders.firstAttempt(hevc) >= Decoders.ATTEMPTS - 1;
        String why = codec.tick(System.currentTimeMillis(), aloneNow(), video.codecNow(), video.framesIn, video.decodeUsSum, video.decodeCount, outOfTries);
        String v = codec.takeVerdict();
        if (v != null) {
            CodecChoice.Device d = codecFacts();
            double avc = d.baseline();
            d.verdict = v;
            d.verdictFor = d.hevcDecoder;
            d.hevcMs = codec.verdictMs();
            store.setCodecFacts(d);
            String figure = d.hevcMs > 0 ? String.format(java.util.Locale.ROOT, "%.1f ms a frame, H.264 %.1f", d.hevcMs, avc) : "no frame decoded";
            DebugLog.add(this, DebugLog.EVENT, "Native stream: H.265 on " + d.hevcDecoder + ": " + figure
                    + (CodecChoice.BAD.equals(v) ? "; H.264 on this device from now on" : "; good, H.265 for games played alone"));
        }
        if (why != null) toH264(why);
    }

    /**
     * Back to H.264 in the middle of a game (CodecChoice said why): the same SETTINGS again with only the encoder
     * changed. The seat restarts its capture and sends a keyframe in H.264; the decoder opens again on it
     * (VideoDecoder). With no connection up, the next connect asks H.264 itself. Main thread.
     */
    private void toH264(String why) {
        DebugLog.add(this, DebugLog.EVENT, "Native stream: H.265 -> H.264 (" + why + ")");
        sendH264();
    }

    /**
     * The latest SETTINGS again with the encoder H.264, when they asked another (main thread). A connection opening
     * meanwhile (onOpen, reading thread) looks at encoder() again after its own SETTINGS, so the seat's last word is
     * the encoder asked now whichever goes first.
     */
    private void sendH264() {
        SelkiesSocket s = link.socket();
        String last = sentSettings;
        if (guest() || s == null || !s.isOpen() || last == null) return;
        try {
            JSONObject o = new JSONObject(last);
            if (CodecChoice.H264.equals(o.optString("encoder"))) return;
            o.put("encoder", CodecChoice.H264);
            sentSettings = o.toString();
            s.sendText("SETTINGS," + o);
        } catch (Exception e) { DebugLog.add(this, DebugLog.ERROR, "Native stream: SETTINGS for H.264 not sent: " + e); }
    }

    /** The game's end (StreamStats.summary, once): what this device learnt, and the end line's words for the format. */
    String codecEnd() {
        String words = codec.endWords(video.codecNow(), startedAt);
        CodecChoice.Device d = codecFacts();
        String learnt = codec.end(d);
        if (learnt != null) {
            store.setCodecFacts(d);
            DebugLog.add(this, DebugLog.EVENT, "Native stream: " + learnt);
        }
        return words;
    }

    /**
     * Debug mode only: extra SETTINGS keys a start command named for this run of the app (--es settings '{json}'), for
     * trials of the seat's Turbo (video_streaming_mode), crf and paint-over against the press-to-picture probe
     * (DelayProbe). Merged over the app's own keys on every connect, host only: the seat ignores a guest's SETTINGS.
     * '' clears it.
     */
    static volatile String debugSettings;
    /** The extra keys the latest connect sent (the probe's line names them), null: none. */
    private volatile String trialSent;
    /** The latest connect's SETTINGS turned the seat's Turbo on (a trial): EmulatorStop is not asked meanwhile. */
    private volatile boolean turboTrial;
    private boolean turboSaid; // (the event log: said once a game)

    private boolean onMeteredNetwork() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            return cm != null && cm.isActiveNetworkMetered();
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void onOpen(SelkiesSocket socket, String protocol) {
        openedAt = System.currentTimeMillis();
        WsRoute opened = route;
        if (opened != null) opened.opened(); // (a reconnect of this game goes the same way: review 2026-12-24, 31)
        stats.readNetwork(); // the network this connection is on (host and guest: the overlay names it)
        try {
            JSONObject s = settings();
            sentSettings = s.toString();
            socket.sendText("SETTINGS," + s);
            // a move back to H.264 (main thread) after settings() read the encoder found the last connection's
            // SETTINGS, or none, and this one went after it: said again, so the seat keeps the encoder asked now
            String asked = encoder();
            if (!asked.equals(s.optString("encoder"))) {
                s.put("encoder", asked);
                sentSettings = s.toString();
                socket.sendText("SETTINGS," + s);
            }
        } catch (Exception e) { DebugLog.add(this, DebugLog.ERROR, "Native stream: SETTINGS not sent: " + e); }
        sizeChecked = false;
        // a decoder that was paced says so again on a new connection; resting (away, picture hidden) it says 0
        if (!guest()) video.restatePace();
        final boolean away = away(), quiet = away && !stepAway.watching(); // (a phone's player stepped away)
        if (quiet) socket.sendText("STOP_VIDEO");
        if (away) socket.setSilence(0); // reconnected while away: a quiet game must not count as a dead connection either
        if (!away) audio.start();
        step(3, null);
        main.post(() -> {
            if (link.current(socket)) linkUp = true;
            pads.setDirect(input);
            input.onPadsChanged(pads);
            if (quiet) stopAcks(); else startAcks();
            main.removeCallbacks(keepAlive);
            main.postDelayed(keepAlive, 500);
            main.removeCallbacks(seatFallback);
            if (!guest()) main.postDelayed(seatFallback, 3000);
            main.removeCallbacks(pictureWatchdog);
            pictureSince = System.currentTimeMillis();
            emulatorStop.connected(android.os.SystemClock.elapsedRealtime()); // (its own clock: a step of the wall clock is no quiet game)
            pictureAsks = 0;
            pictureSoundSaid = false;
            if (!gotPicture) main.postDelayed(pictureWatchdog, PictureWait.FIRST_MS);
        });
    }

    /**
     * The SETTINGS a connection opens with (onOpen, the socket's reading thread): picture size and rate, the format
     * (encoder(): CodecChoice's, decided on the main thread at connect), and a Debug mode trial's keys last.
     */
    private JSONObject settings() throws org.json.JSONException {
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
            int open = stats.openRate(kbps);
            if (open > 0) s.put("ccStartKbps", open);
        }
        // Turbo always said (off), and a Debug mode trial's keys last, over all of the above (StreamPicture.trialKeys).
        // Only the volatile is read here: this is the socket's reading thread
        String trial = debugSettings;
        if (trial != null && (!store.debug() || guest())) trial = null;
        try {
            StreamPicture.trialKeys(s, trial);
        } catch (org.json.JSONException bad) {
            DebugLog.add(this, DebugLog.ERROR, "Native stream: extra settings left out, not a JSON object: " + trial);
            trial = null;
        }
        trialSent = trial;
        turboTrial = StreamPicture.turbo(s);
        if (trial != null) DebugLog.add(this, DebugLog.EVENT, "Native stream: extra settings " + trial);
        return s;
    }

    /**
     * Frame acks, every 50 ms (FrameAck: the web client's four fields and rule): the server slows the picture down when
     * they stop (backpressure) and steers the bitrate by them. On their own thread, never behind the screen or an API
     * call. Host only (rule 10).
     */
    private final Runnable ackTick = new Runnable() {
        @Override public void run() {
            SelkiesSocket s = link.socket();
            if (game.ending() || s == null) return;
            if (!guest()) {
                String ack = frameAck.next(System.nanoTime(), s.binaryIn);
                if (ack != null) s.sendText(ack);
            }
            // the network delay (NetDelay), host and guest alike: a ping only on an open connection (between two, the
            // new one's handshake must not count as pings unanswered)
            if (s.isOpen() && stats.netDelay.due(System.nanoTime())) s.pingTimed();
            else if (stats.netDelay.gaveUpNow()) DebugLog.add(StreamActivity.this, DebugLog.EVENT,
                    "Native stream: the stream server answers no pings, network delay not measured");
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

    void stopAcks() {
        acks.post(() -> acks.removeCallbacks(ackTick));
    }

    private final Runnable keepAlive = new Runnable() {
        @Override public void run() {
            if (game.ending() || input == null) return;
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
            if (gotPicture || game.ending() || game.endedByRomm()) return; // (ended by RomM: its page is up and stays)
            long waited = System.currentTimeMillis() - pictureSince;
            long sound = audio.packetsIn; // this connection's (each connection gets a fresh AudioEngine)
            int step = PictureWait.decide(waited, video.framesIn, sound);
            if (PictureWait.givesUp(step)) {
                DebugLog.add(StreamActivity.this, DebugLog.ERROR, "Native stream: no picture " + waited / 1000
                        + " s after connecting (decoder " + video.decoderName() + ", frames in " + video.framesIn
                        + ", handed to the screen " + video.framesReleased + ", rendered " + video.framesShown + ", keyframes in "
                        + video.keyframes + ", keyframes asked " + pictureAsks + ", sound packets " + sound + ")"
                        + (step == PictureWait.SERVER_SENDS_NO_PICTURE ? ": the server sends sound but no picture" : ""));
                giveUp("No picture", PictureWait.words(step, guest(), Device.tv(StreamActivity.this),
                        Device.here(StreamActivity.this)));
                return;
            }
            if (step == PictureWait.ASK_KEYFRAME) {
                if (pictureAsks == 0) DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: frames arriving ("
                        + video.framesIn + ") but none shown " + waited / 1000 + " s after connecting (decoder "
                        + video.decoderName() + "); asking for a keyframe every 2 s, waiting up to 30 s");
                pictureAsks++;
                needKeyframe("no picture yet");
                main.postDelayed(this, PictureWait.next(step, waited));
                return;
            }
            // WAIT: sound but no frame yet
            if (!pictureSoundSaid) DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: sound arriving ("
                    + sound + " packets) but no picture frame " + waited / 1000
                    + " s after connecting; the server may not be sending its picture, waiting up to "
                    + PictureWait.SOUND_MS / 1000 + " s");
            pictureSoundSaid = true;
            main.postDelayed(this, PictureWait.next(step, waited));
        }
    };

    private boolean rumbleSeen; // (Debug log: the first rumble of the session for the controller on a phone's screen)

    @Override
    public void onText(SelkiesSocket from, String t) {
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
            if (tp != null && store.rumble() && !away() && local == tp.slot()) {
                try {
                    final float strong = Float.parseFloat(f[2]), weak = Float.parseFloat(f[3]);
                    final int ms = Math.round(Float.parseFloat(f[4]));
                    if (!rumbleSeen && store.debug()) DebugLog.add(this, DebugLog.EVENT, "Rumble from the game: pad " + (local + 1));
                    rumbleSeen = true;
                    main.post(() -> tp.rumble(strong, weak, ms));
                } catch (Exception ignored) { }
            }
            if (party.hub != null && store.rumble()) { // (Rumble: "On all controllers", phones on this TV's Wi-Fi page too)
                try { party.hub.rumble(local, Math.round(Float.parseFloat(f[4]))); } catch (Exception ignored) { }
            }
            return;
        }
        if (t.startsWith("CC_RATE ")) { stats.rate(t.substring(8)); return; }
        if (t.startsWith("CONNECTION ")) { stats.path(t.substring(11).trim()); return; }
        if (t.contains("\"server_settings\"") && t.startsWith("{")) { noteServerSettings(t); return; }
        if (t.contains("\"stream_info\"") && t.startsWith("{")) { noteStreamInfo(t); return; }
        if (t.contains("\"stream_stats\"") && t.startsWith("{")) { DelayProbe p = probe; if (p != null) p.seatStats(t); return; }
        if (t.startsWith("AUTH_SUCCESS,") || t.startsWith("ROLE_UPDATE,")) seats(from, t.substring(t.indexOf(',') + 1));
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
        SelkiesSocket s = link.socket();
        if (s != null) s.sendText("r," + want[0] + "x" + want[1]);
        DebugLog.add(this, DebugLog.EVENT, "Native stream: the picture came at " + w + "x" + h + ", not the "
                + want[0] + "x" + want[1] + " asked for; asked again with r,");
    }

    @Override
    public void onBinary(SelkiesSocket from, byte[] d, int len) {
        if (len < 1) return;
        int type = d[0] & 0xFF;
        boolean frame = type == 0x04 && len > 12;
        if (frame) {
            if (!sizeChecked) checkSize(d);
            long now = System.nanoTime();
            frameAck.arrived(((d[2] & 0xFF) << 8) | (d[3] & 0xFF), now); // the id and its arrival, together
            lastVideoAt = now;
        }
        if (away()) return; // a phone's player stepped away: nothing is played; a picture still coming is only acked
        if (frame) {
            video.onFrame(d, len);
        } else if (type == 0x01) {
            audio.offer(d, len);
        }
    }

    /** A pong to the delay's ping (reading thread): Debug mode logs each connection's delay once, at its 5th answer. */
    @Override
    public void onPong(SelkiesSocket from, long ns) {
        if (stats.netDelay.answered(ns) && store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: network delay "
                + stats.netDelay.recentMedian() + " ms on this connection (" + (wentDirect() ? "home route" : "web address") + ")");
    }

    @Override
    public void onClosed(SelkiesSocket from, String why) {
        main.post(() -> {
            boolean wasWatching = link.current(from) && stallWatching;
            if (link.current(from)) { linkUp = false; stopStallWatch(); stopProbe("the connection dropped"); } // (its network's watch ends: the ladder below takes over)
            if (game.ending() || game.endedByRomm() || gameOver.over() || !link.current(from)) return; // (replaced meanwhile: the new one is under way; ended by RomM: its page stays, nothing reconnects)
            // the network the stall watch stayed on went (Android let it go, or out of its range): its socket went with
            // it and the default didn't change, so this is the move onto the default, at once, not a drop
            if (wasWatching && net != null) {
                android.net.Network d = net.now();
                if (d != null && !d.equals(linkNetwork) && !net.present(linkNetwork)) {
                    moveNetwork(stallFromKind, net.kind(d), ": " + stallFromKind + " went away");
                    return;
                }
            }
            outage.mark(System.nanoTime()); // (frames shown in this second are from before the drop: not "playing again")
            pads.setDirect(null);
            emulatorStop.dropped();
            newAudio();
            WsRoute r = route;
            if (openedAt == 0 && r != null && r.lastWasDirect()) { // direct route refused: normal route (not a drop)
                if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: direct route refused (" + why + "), using the normal route");
                reconnects++;
                connect();
                return;
            }
            // RomM's own port: the stream isn't there; retrying can't help (#1). Only before the game ran: a running
            // game whose stream server restarts gets the same answer for a moment, and giving up there freed the
            // console without saving. It goes on as any drop does (asked about, tried again, saved when it ends).
            if (openedAt == 0 && !game.ran() && websiteAnswered(why)) {
                DebugLog.add(this, DebugLog.NETWORK, "Native stream: " + streamOrigin + " answered with RomM's website, not the stream (" + why + ")");
                Store.Server sv = store.active();
                giveUp("The stream isn't at this address", "Games stream through " + Store.Server.inSentence(sv)
                        + "'s proxy, and the address " + Device.here(this) + " used goes straight to RomM. In Settings › Server & sign-in, "
                        + "add the away address, or a home address that goes through the proxy. Or open Yosemite Arcade on a device "
                        + "that has the away address: this one then learns it by itself.");
                return;
            }
            // one line per outage (ConnectionTestActivity counts it); each failed retry of the same outage only under debug
            if (outage.dropped(System.nanoTime())) DebugLog.add(this, DebugLog.NETWORK, "Native stream: connection lost (" + why + ")");
            else if (store.debug() && offlineSince == 0) DebugLog.add(this, DebugLog.EVENT, "Native stream: reconnect " + reconnects + " of 3 failed (" + why + ")");
            // the drop may be the game ending: a guest's host ended it, or your own game was saved and quit on another
            // device. RomM (and a guest's seat) are asked meanwhile (StreamGameOver.ask): over, and it leaves with no retries;
            // still running, or no answer, and this goes on as for any drop (which drops are asked about:
            // GameEnd.worthAsking; your own game from its first picture on, seen missing on the Fire TV 2026-12-11)
            boolean asks = GameEnd.worthAsking(game.ran(), guest(), firstFrameAt != 0) && gameOver.ask();
            if (away()) { // a phone's player stepped away: no dialog, just try again quietly every 5 s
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
                    if (game.ran()) showLost(-1);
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
                if (game.ran() && asks) main.postDelayed(() -> { if (reconnects == attempt && !gameOver.over()) showLost(attempt); }, GameEnd.ASK_ANSWER_MS);
                else if (game.ran()) showLost(reconnects); // over the game: "Trying again by itself 2 of 3"
                else if (phase() != StreamPhase.PROBLEM) { // (a problem on screen stays: this step would wipe it)
                    launch.setVisibility(View.VISIBLE);
                    launch.step(2, "Connection lost, reconnecting…");
                }
                main.removeCallbacks(connectTask);
                main.postDelayed(connectTask, 1000L << (attempt - 1)); // 1, 2, 4 s: a network just back needs a moment
            } else if (game.ran()) {
                // mid-game: stay, and let the player decide (Reconnect / Save and quit; a guest: Reconnect / Leave)
                if (asks) main.postDelayed(() -> { if (reconnects >= 3 && !gameOver.over() && !game.ending()) showLost(0); }, GameEnd.ASK_ANSWER_MS);
                else showLost(0);
            } else if (StreamSession.answeredNotStream(why)) {
                // the address answered each time, with a web page or an error instead of the stream: the server's
                // set-up, not this device's network, and no retry helps (review 2026-12-24, 33)
                DebugLog.add(this, DebugLog.NETWORK, "Native stream: " + streamOrigin + " answered, but not with the stream (" + why + ")");
                giveUp("The stream isn't at this address", "The server answered, but not with the game's stream: its "
                        + "set-up doesn't pass streams at this address. Nothing is wrong with " + Device.here(this)
                        + "'s network. Tell whoever runs the server.");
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
        if (!Ui.alive(this) || game.ending()) return;
        dismissLost();
        closeMenu();
        long lostAt = System.nanoTime();
        outage.mark(lostAt);
        // the dialog takes the keys from here: nothing may stay held in the game (its key-ups go to the dialog)
        if (input != null) input.releaseRemote();
        pads.setSuspended(true);
        long gone = lastVideoAt == 0 ? 0 : Math.max(1, (lostAt - lastVideoAt) / 1_000_000_000L);
        String stopped = gone > 0 ? "The picture stopped " + gone + " s ago. " : "The picture stopped. ";
        // a guest has nothing to save: the game and its saves are the host's, so its way out is Leave
        boolean guest = guest();
        // only said as known: the last heartbeat reached RomM (review L3: "still running, nothing is lost" was said
        // whether or not RomM had answered lately)
        String held = apiSilent ? "RomM keeps your game for a few minutes while it can't be reached."
                : "Your game is still running on the server, so nothing is lost yet.";
        Dlg.Builder b = Ui.dialog(this, "Connection lost")
                .setMessage(attempt < 0 ? stopped + Device.hereCap(this) + " has no network right now. It reconnects by itself when the network is back"
                        + (guest ? "." : ". " + held)
                        : attempt > 0 ? (guest ? stopped.trim() : stopped + held)
                        : stopped + (apiSilent ? "Your server isn't answering. Check " : "The game's connection keeps dropping. Check ")
                        + (Device.tv(this) ? "the TV" : Device.here(this)) + "'s network, then reconnect."
                        + (guest() || small ? "" : metered // (only ever on a phone or tablet)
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

    void dismissLost() {
        Dlg d = lostDlg;
        lostDlg = null;
        if (d != null) pads.setSuspended(false);
        if (d != null && d.isShowing()) { try { d.dismiss(); } catch (Exception ignored) { } }
    }

    /**
     * The stream server lists its settings on connect. When that list changes (a container update), say so
     * in the event log, so new server features get noticed (see design/stream-parity.md).
     */
    private void noteServerSettings(String json) {
        try {
            JSONObject s = new JSONObject(json).optJSONObject("settings");
            if (s == null) return;
            if (!guest()) noteSeatHevc(s); // (a guest's seat may be another server's)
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
        } catch (Exception e) { DebugLog.add(this, DebugLog.EVENT, "Native stream: the server's settings not read: " + e); }
    }

    /**
     * Whether this server's seat encodes H.265 on its graphics card (CodecChoice.seat), kept for the next connect. A
     * payload without encoder_backends (the seat hasn't looked at its graphics card yet) changes nothing kept; until a
     * seat has said, H.264. A seat seen streaming H.265 in software stays so a while (CodecChoice.keep). This
     * connection's seat saying it has none moves a game on H.265 back at once (a kept "hw" was another seat's, or
     * from before). The reading thread.
     */
    private void noteSeatHevc(JSONObject settings) {
        String seat = CodecChoice.seat(settings), was = store.seatHevc();
        String kept = CodecChoice.keep(was, seat, System.currentTimeMillis());
        if (!kept.equals(was)) store.setSeatHevc(kept);
        if (CodecChoice.NO.equals(seat)) {
            final String why = codec.noHardware(System.currentTimeMillis());
            if (why != null) main.post(() -> toH264(why));
        }
        if (seatSaid || !store.debug() || !mayChooseCodec()) return;
        seatSaid = true;
        String engine = CodecChoice.seatEngine(settings);
        DebugLog.add(this, DebugLog.EVENT, "Native stream: the seat's H.265: " + (seat.isEmpty() ? "not said (no encoder_backends yet)"
                : CodecChoice.HW.equals(seat) ? "on its graphics card (" + engine + ")" : "no hardware encoder" + (engine.isEmpty() ? "" : " offered (" + engine + ")"))
                + (kept.startsWith(CodecChoice.SW) ? "; streamed in software lately, so H.264 for now" : ""));
    }

    /**
     * stream_info, to the host when the seat's capture changes: what it streams, and on what. H.265 in software (no
     * graphics card took it) goes back to H.264 at once, and this server's seat counts as without one. The reading thread.
     */
    private void noteStreamInfo(String json) {
        try {
            JSONObject info = new JSONObject(json).optJSONObject("info");
            if (info == null || guest()) return;
            if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: the seat streams " + info.optString("codec")
                    + " with " + info.optString("encoder") + (info.optBoolean("hardware") ? " (hardware)" : " (software)"));
            if (!CodecChoice.hevcInSoftware(info)) return;
            store.setSeatHevc(CodecChoice.softwareSeen(System.currentTimeMillis()));
            final String why = codec.software(System.currentTimeMillis());
            if (why != null) main.post(() -> toH264(why));
        } catch (Exception e) { DebugLog.add(this, DebugLog.EVENT, "Native stream: the seat's stream_info not read: " + e); }
    }

    /**
     * This screen is in someone else's game (joined from RomM, or in by an invite link): it claims nothing, saves
     * nothing and ends nothing on the server (rule 10). The one way to ask; the host is !guest().
     */
    boolean guest() { return role.guest(); }

    /** Whose game this is. */
    StreamRole role() { return role; }

    /** The role, once it is known (the start: a Join, an invite link). */
    private void role(StreamRole r) { role = r; }

    // ---- VideoPipe.Listener ---------------------------------------------------------------------

    @Override
    public void needKeyframe(String why) {
        long now = android.os.SystemClock.uptimeMillis(); // (KeyAsk needs a clock that never steps back)
        stats.keyframeAsked(why);
        // A keyframe goes to everyone at the game (one shared encoder): a guest at most every 1.5 s, as the seat's own
        // web client allows a shared viewer, the host every 0.5 s; asks to mend a picture wait longer each time (KeyAsk),
        // and while someone else takes the picture, every one of them does.
        boolean shared = video.shared;
        SelkiesSocket s = link.socket();
        if (s == null) return;
        int heldBefore = keyAsk.ask(why, guest() ? KeyAsk.GUEST_MS : KeyAsk.HOST_MS, shared, now);
        if (heldBefore < 0) { stats.keyframeHeld(); return; }
        stats.keyframeSent();
        s.sendText("REQUEST_KEYFRAME");
        if (store.debug() && game.ran()) DebugLog.add(this, DebugLog.EVENT, "Native stream: asked for a keyframe (" + why + ")"
                + (heldBefore > 0 ? ", " + heldBefore + " held back before it" : "")
                + (shared && KeyAsk.repair(why) ? "; others take the picture too, so the next waits " + keyAsk.gapMs() / 1000 + " s" : ""));
    }

    @Override
    public void lostFrame(int id) {
        SelkiesSocket s = link.socket();
        if (s != null && !guest()) s.sendText("LOST_FRAME " + id); // host-only, like frame acks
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
        SelkiesSocket s = link.socket();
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
            stopProbe("the picture's size changed");
            videoW = w; videoH = h;
            cameras(); // (a phone: placePicture; a TV: placeTv)
            if (input != null) input.setTouchZone(touchZone());
        });
    }

    @Override
    public void onFirstFrame(int w, int h) {
        main.post(() -> {
            gotPicture = true;
            reconnects = 0;
            outage.fresh();
            if (w > 0 && h > 0) { videoW = w; videoH = h; cameras(); } // (a phone: placePicture; a TV: placeTv)
            if (input != null) input.setTouchZone(touchZone());
            firstFrameAt = System.currentTimeMillis();
            stats.firstPicture(firstFrameAt); // (the first picture of this screen only, not a reconnect's)
            DebugLog.add(this, DebugLog.EVENT, "Native stream: picture " + w + "x" + h + " after "
                    + (firstFrameAt - startedAt) / 1000 + " s · decoder " + video.decoderName() + " · sound " + audio.output);
            launch.step(3, "Usually a few seconds");
            main.post(waitForGame);
        });
    }

    /**
     * The first frames are the server's desktop while the emulator opens its window. The game is running
     * once it makes a sound (the desktop is silent); a game that stays quiet shows after 15 s of connected time
     * anyway, never while the connection is down or once RomM ended it (GameShows).
     */
    private long firstFrameAt, busyBytes, busyAt;
    private int busyWindows;
    private final GameShows shows = new GameShows();
    /** The stream's current connection is open (onOpen) and hasn't dropped since. Main thread. */
    private boolean linkUp;
    private final Runnable waitForGame = new Runnable() {
        @Override public void run() {
            if (game.ending() || launch.showingProblem()) return;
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
            if (shows.look(now, audio.packetsIn > 0, moving, linkUp, game.endedByRomm())) {
                game.runs();
                if (gameRunsAt == 0) gameRunsAt = System.currentTimeMillis();
                savePicture.start();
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
                        // DS / 3DS / Switch: the touch screen's zone, right over the controller and under the menu
                        if (touchPad.zone() != null) root.addView(touchPad.zone(), 2, new FrameLayout.LayoutParams(0, 0));
                        if (notes != null) touchPad.unread(notes.unread()); // (lines that came while the game loaded)
                    }
                    touchPad.start();
                    placePicture();
                    stepAway.keepGame();
                }
                soundOffNote(); // first in the strip: a phone or tablet whose sound is off hears nothing of the game
                // a phone's first game of its own on mobile data: say once what it streams at (never blocks the game)
                if (metered && !guest() && UiPrefs.once(StreamActivity.this, "mobileData"))
                    onceCard("MOBILE DATA",
                            small ? "Streaming at 720p on mobile data" : "Streaming at 1080p on mobile data",
                            small ? "Up to 3.6 GB an hour (1080p: up to 7 GB)" : "Up to 7 GB an hour (720p: up to 3.6 GB)",
                            "Change it in Settings › Streaming & picture",
                            (small ? "720p on mobile data: up to 3.6 GB an hour" : "1080p on mobile data: up to 7 GB an hour")
                                    + ". Change it in Settings › Streaming & picture");
                // a host's first closed game while someone else is on: say once that others can only ask
                else if (!guest() && !openToOthers && !partyGame && !Hangout.names().isEmpty()
                        && UiPrefs.once(StreamActivity.this, "closedGame"))
                    onceCard("OTHERS CAN JOIN: CLOSED", "Others can only ask to join",
                            "Closed is how every game starts", "To open it: game menu › Others can join",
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
    void endSession(boolean saveAsked, String why) {
        if (!game.end(phase())) return;
        stepAway.gameEnds(); // (whether its player was away is kept: stepAway.endedAway())
        // On a phone the game keeper (the foreground service) is let go only once the end reached RomM, and a wake lock
        // holds the phone awake meanwhile (review S8: both went before the save was even asked, and Android could freeze
        // the app in that gap)
        final boolean hand = Device.touch(this);
        final Runnable after = afterEnd;
        afterEnd = null;
        final boolean over = game.endedByRomm(); // RomM ended it: a save-and-exit or release would find nothing to end
        // a game gone back into holds progress before its picture shows: ending it never throws that away
        final boolean save = !over && (saveAsked || reattached && !game.ran());
        stats.summary(why + (over ? ", already ended by RomM" : guest() ? ", a guest: nothing of theirs to save" :save ? ", saved" : ", not saved"));
        // (before teardown: whether the room showed anyone else)
        boolean tell = openToOthers || opennessUnknown && party.roomHasOthers();
        restPace("the game ends"); // (before the socket closes: whether the server forgets a pace with its client isn't known)
        // the host tells the room before it goes (the guests' apps leave at once instead of taking it for a lost
        // connection; the server's own session_ended comes only once the game is saved), and which party is its own
        if (!guest() && party.room != null) party.room.sayEnding(gameOver.word());
        // whoever played the party's game with us may follow us into it, invited or not (Party.mayJoin)
        if (!guest() && Party.in()) Party.allow(party.met());
        final StreamSavePicture.Shot shot = savePicture.shot(); // (the game's last picture, for the in-game save this end files)
        teardown();
        final StreamSession s = session;
        if (s.claimedAt == null) { endedHere(hand, after); return; } // never claimed
        if (tell && !guest()) { // the people who joined leave at once (else they retry a while)
            // with the room's word (its party), so a guest who missed the room's frame still knows it
            try { Hangout.sendEach("game-over", new JSONObject().put("rom_id", romId).put("word", gameOver.word())); } catch (Exception ignored) { }
        }
        if (over) { endedHere(hand, after); return; } // (the heartbeat cleared the note)
        final String at = s.claimedAt;
        Lockout.ending(at, s.platform);
        final android.os.PowerManager.WakeLock awake = hand ? endLock() : null;
        new Thread(() -> {
            try {
                final StreamSession.End e = endOnServer(s, save);
                final String what = StreamSession.notSaved(save, e); // whatever the reason, the player hears it
                if (what != null) main.post(() -> Toasts.show(getApplicationContext(), what + " Your latest progress may not be stored.", Toasts.WARN, 5000));
                savePicture.afterEnd(shot, s, e, StreamSession.checkFiled(save, e) ? notFiled(gameName) : null);
            } finally {
                main.post(() -> endedHere(hand, after));
                if (awake != null && awake.isHeld()) awake.release();
            }
        }, "arcade-stream-end").start();
    }

    /** Said once the end reached RomM (StreamAway: the notification that the game was saved and quit). Main thread. */
    Runnable afterEnd;

    /** The end is done: a phone's game keeper lets go, and what waited for the end is said. Main thread. */
    private void endedHere(boolean hand, Runnable after) {
        if (hand) PartyService.dropGame(this); // the game keeper has nothing left to hold
        if (after != null) after.run();
    }

    /** Keeps a phone awake while its game's end reaches RomM (at most the end's own longest wait, about 4 minutes). */
    private android.os.PowerManager.WakeLock endLock() {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            android.os.PowerManager.WakeLock w = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "arcade:ending");
            w.setReferenceCounted(false);
            w.acquire(4 * 60_000L);
            return w;
        } catch (Exception e) { return null; }
    }

    /**
     * A console RomM granted after this screen began to end (Back while the claim was on its way: endSession found
     * nothing claimed). Ended as every claimed game is (Lockout.ending, endOnServer: asked again until answered, a 404
     * settled by RomM's status), unsaved: nothing played. On the calling thread, the start's work thread.
     */
    void endLateClaim() {
        final StreamSession s = session;
        final String at = s.claimedAt;
        if (at == null) return;
        // (review L13: after Back during the claim, the end Back started may already have asked RomM to release it: this
        // second ask is harmless, and the line says so rather than claiming it is the only release)
        DebugLog.add(this, DebugLog.EVENT, "Native stream: the console came when it was no longer wanted (Back, or the waiting stopped): given back unsaved"
                + (game.ending() ? " (the end Back started may have released it already)" : ""));
        Lockout.ending(at, s.platform);
        endOnServer(s, false);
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
        if (what != null) DebugLog.add(this, DebugLog.ERROR, "Native stream: " + (e.unconfirmed ? "maybe not saved on quit (a try got no answer in time): " : "not saved on quit: ") + what);
        if (e.held) DebugLog.add(this, DebugLog.ERROR, "Native stream: " + (r.code == 404 ? "RomM found no game by this claim, yet its status doesn't call it over"
                : e.kept ? "RomM answered the save with neither saved nor freed, so it was not released"
                : e.unconfirmed ? "the save was refused only after a try with no answer"
                : "no answer to the release") + "; the console may stay held for a few minutes");
        if (e.overBefore) DebugLog.add(this, DebugLog.EVENT, "Native stream: the game was already over on the server"
                + (e.late ? " (404 after a try with no answer in time: that first try most likely saved it)"
                : " (404, and its status calls it over: saved and quit on another device, or ended by RomM)"));
        else if (!r.ok()) DebugLog.add(this, DebugLog.ERROR, "Native stream: " + (save ? "save and quit" : "release")
                + " failed (" + r.code + " " + shortBody(r.body) + ")");
        return e;
    }

    /** RomM's "who am I" refuses this device's sign-in too (a heartbeat's 401 / 403 alone could be the game's). Work thread. */
    private boolean signInRefused() {
        String base = session.api;
        return base != null && StreamSession.refused(RommApi.call("GET", base + "/api/users/me", null).code);
    }

    void saveAndQuit() {
        closeMenu();
        PlayedWith.Card card = endCard.hostCard();
        endSession(true, "Save and quit");
        Overlays.notice(this, root, "Saving and quitting…");
        if (!endCard.show(card)) finish();
    }

    /**
     * Quit without saving asks first, and says here what the sidebar used to say in a loose sentence: RomM keeps
     * the game's own saves on every quit, only the save state is skipped.
     */
    private void askQuit() {
        boolean room = partyGame && Party.in() && Party.hosting;
        Dlg.confirm(this, "Quit without saving?", (session.liveStates ? "The save state is skipped. What you saved inside the game is kept."
                        : "Your in-game saves are kept.") + (room ? " Everyone goes back to the party."
                        : roomTalk() ? " The game ends for everyone in it." : ""),
                "Keep playing", "Quit without saving", true, this::quitWithoutSaving);
    }

    /** A guest's one way out: in a party it asks which, the game or the party too. */
    private void leaveAsk() {
        final Runnable game = () -> { closeMenu(); endSession(false, "Left the session"); finish(); };
        if (!Party.in()) { game.run(); return; }
        Ui.dialog(this, "Leave?").setSubtitle("You're playing with " + (Party.host == null || Party.host.isEmpty() ? "a party" : Party.host + "’s party") + ".")
                .setItems(new String[]{"Stay", "Leave this game  ·  stay in the party", "Leave the party too"},
                        new Icons.Icon[]{Icons.I.PLAY, Icons.I.LEAVE, Icons.I.PEOPLE}, (d, w) -> {
                    if (w == 1) game.run(); else if (w == 2) leaveParty(false);
                }).setDangerItem(2).setFooter("Choose", "Stay").show();
    }

    private void quitWithoutSaving() {
        closeMenu();
        PlayedWith.Card card = endCard.hostCard();
        endSession(false, "Quit without saving");
        if (!endCard.show(card)) finish();
    }

    // ---- the end of a game others were in (StreamGameOver, StreamEndCard) --------------------------------------------

    /** The host's name in a game we joined (RomM's Join, or a friend's invite link), "" when not known. */
    String hostName() {
        String h = getIntent().getStringExtra(EXTRA_JOIN_HOST);
        if (h == null || h.isEmpty()) h = inviteHost;
        return h == null ? "" : h;
    }

    /** A problem on the launch screen (also mid-game: the stream stops and the screen comes back). */
    void fail(String heading, String message) { fail(heading, message, false); }

    /**
     * RomM wasn't reached at all (the game's page, the start itself): which side is down (Reach), and with a network
     * here the connection test, which shows where it stops.
     */
    void unreachable() {
        boolean off = Reach.offline(this);
        fail(Reach.heading(off, Device.hereCap(this)), Reach.message(off, Device.here(this), Device.hereCap(this)), !off);
    }

    private void fail(String heading, String message, boolean test) {
        if (!Ui.alive(this) || phase() == StreamPhase.ENDING) return; // (on the way out: nothing to try again from here)
        problemPage(heading, message, test);
    }

    /**
     * The problem page, also after this screen ended the game itself for that problem (giveUp): a guest whose
     * connection never came used to stay on the loading page with no word at all (review 2026-12-08, #2).
     */
    private void problemPage(String heading, String message, boolean test) {
        if (!Ui.alive(this)) return;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); // (S13: no game plays on a problem page)
        DebugLog.add(this, DebugLog.ERROR, "Native stream: " + heading + ": " + message);
        // a game still running here is saved first, unless RomM ended it (rule 8: a problem never throws progress
        // away; endSession knows a game RomM ended has nothing to save)
        if (game.ran()) { endSession(true, "Error: " + message); game.pictureGone(); }
        // RomM ended it before it ran: nothing is left to connect to. Without this the room asked to be let back in
        // every 15 s behind this page (403 each time) and the stream kept its decoder and Wi-Fi lock, until Back.
        else if (game.endedByRomm()) teardown();
        if (picker != null) { root.removeView(picker); picker = null; }
        closeMenu();
        dismissLost();
        idle.dismiss();
        game.stopWaiting();
        // your own game on your server: also another game, or this one on the TV when it plays here
        problem(heading, message, !guest() && romJson != null, test);
    }

    /**
     * The problem screen (board Problem): Try again · Pick another game (Consoles, playable ones) · Play on this TV
     * instead (when the game also runs here) · Back.
     */
    void problem(String heading, String message, boolean more) { problem(heading, message, more, false); }

    /** The problem page's Connection test is open over this screen (nothing is claimed or playing under it). */
    private boolean testing;

    /** test: also Connection test (the server wasn't reached, and this device has a network). */
    private void problem(String heading, String message, boolean more, boolean test) {
        if (!Ui.alive(this)) return;
        game.stopWaiting(); // (a page of another kind took the waiting page's place)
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
    void pickAnother() {
        endSession(false, "Pick another game");
        LibraryActivity.wantTab = 1;
        startActivity(new Intent(this, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    /** RomM's in-browser player on this TV, for a game that plays both ways. */
    void playOnTvInstead() {
        endSession(false, "Play on this TV instead");
        Library.playOnTv(this, romId);
        finish();
    }

    /**
     * The stream can't be shown: free the console without saving (no game was running) and say so. A game gone
     * back into is left running instead (detach: no call to RomM): Try again goes back in, Back leaves it running.
     */
    void giveUp(String heading, String message) {
        if (!Ui.alive(this)) return;
        if (reattached) detach(heading); // a game gone back into: left running, Try again goes back in
        else endSession(false, heading);
        problemPage(heading, message, false); // (fail() would say nothing: the game is ending now)
    }

    /**
     * The game's emulator stopped on the seat (StreamGameOver.stopped): the console is freed without a save state
     * (there is no emulator left to make one; a game gone back into is not left running either, nothing runs), and
     * the problem page says so.
     */
    void stoppedOnServer(String heading, String message) {
        if (!Ui.alive(this)) return;
        endSession(false, "The game stopped on the server");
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
        if (game.ending()) return; // saving to reopen the game, or quitting: nothing in the menu applies any more
        showMenu();
    }

    /**
     * Home on a touch controller (this device's own, a phone on this TV's page, a phone that scanned this TV's code):
     * the game menu opens, or closes when it is open. Home never reaches the game. Main thread.
     */
    void homePressed() {
        if (!game.ran() || game.ending() || !inFront) return; // loading, quitting, or another of our screens is over the game
        DebugLog.add(this, DebugLog.EVENT, "Game menu: Home on a touch controller");
        openMenu();
    }

    private void showMenu() {
        if (panel != null || game.ending()) return;
        stopProbe("a menu opened");
        savePicture.take(); // what the player saw before the menu: the picture for a Save and quit or Quit without saving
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
        m.onClose = () -> { if (panel == m) panel = null; statsShown(); panels.rowsGone(); micRow = null; camRow = null; pads.setSuspended(false); root.requestFocus(); placePicture(); };
        m.onSide = this::peopleChanged; // (back from Add player: a phone took the seat meanwhile)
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
        if (old == null || game.ending() || !Ui.alive(this)) return;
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
     * Upright: the game menu sheet's height in px (GameLayout.menuHeight): the controller's room, shown or hidden; on
     * a tablet up to half the screen, out of the empty room under the picture as it stands. The picture at the top
     * never moves. With the controller up its bar stays, on top of the sheet: the sheet leaves it its room.
     */
    private int menuHeight() {
        return GameLayout.menuHeight(layoutIn(root.getWidth(), root.getHeight()));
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
        panels.rowsGone();
        micRow = null;
        camRow = null;
        if (menuTab == 1) { unread = false; if (notes != null) notes.read(); } // (the tab shows the lines)
        m.tabs(new String[]{"Game", "Party"}, menuTab, unread, i -> menuTab(i, true));
        m.setCover(coverArt);
        if (menuTab == 1) { partyTab(m, host, owner); return; }

        // a short header: the game and two short lines (the cover and a row of faces took a fifth of the panel)
        long now = System.currentTimeMillis();
        String time = gameRunsAt <= 0 ? "Starting" : !host ? "you joined " + StreamScreens.duration(now - gameRunsAt) + " ago"
                : StreamScreens.duration(now - gameRunsAt) + StreamScreens.partOfDay(now);
        // the console and whose game on the first line, the time on the second (a long console name was cut off)
        m.header("", gameName.isEmpty() ? "Game menu" : gameName,
                StreamScreens.joinWords(BrowseUi.plainConsoleName(platformName), !host ? "in " + owner + " game" : null),
                time + (host && lastSavedAt > 0 ? " · saved " + StreamScreens.clock(lastSavedAt) : ""));

        m.resume(this::closeMenu);
        boolean states = game.ran() && session.liveStates && host;
        final org.json.JSONArray discs = discFiles();
        boolean emu = "retroarch".equalsIgnoreCase(session.emulator) && roomUserToken != null && host;
        // RomM's swap-disc only where it says so; a multi-disc RetroArch game without it (Amstrad, PlayStation) still
        // changes discs in RetroArch's own menu, so the row is there and opens it
        boolean disc = host && discs.length() > 1 && (session.discSwap || session.manualDiscSwap || emu);
        if (states || disc || emu) m.head("Game");
        if (states) {
            m.row(Icons.I.SAVE, "Save state", "RomM keeps it", session.maxSlots > 0, LibraryUi.ROW_PLAIN, () -> stateAction(true));
            m.row(Icons.I.LOAD, "Load save state", lastSavedAt > 0 ? StreamScreens.clock(lastSavedAt)
                            : startStateAt > 0 ? lower(StreamScreens.when(startStateAt)) : null,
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

        panels.soundRow(m, !host);
        // a phone or tablet: the controller on the screen (hide or show it: its bar has no Hide upright; its comfort)
        if (touchPad != null) panels.controllerRow(m, touchPad);

        if (!host) {
            m.head("You are a guest");
            java.util.Set<Integer> seats = input == null ? new java.util.HashSet<>() : input.heldSlots();
            int seat = 0;
            for (int s : seats) if (seat == 0 || s < seat) seat = s;
            m.note("Saving, discs and opening to others are " + owner + ". "
                    + (seats.size() > 1 ? "Your controllers are " + RoomLink.playerWords(new java.util.ArrayList<>(new java.util.TreeSet<>(seats))) + "."
                    : seat > 0 ? "Your controller is player " + seat + "." : watch.watching() ? "You're watching. Take a seat on the Party tab."
                    : input != null && input.seats() == 0
                    ? "You're watching until " + whose + " gives you a seat."
                    : "You have a player seat." + (Device.tv(this) ? " " + nobodyWords() + "." : "")));
            m.whiteButton(Party.in() ? "Leave…" : "Leave " + owner + " game", this::leaveAsk);
            m.hints("OK", "Choose", "LB RB", "Game / Party", "Back", "Resume");
        } else {
            // in a party the host's quit takes everyone back to the party room: the button says so
            boolean room = partyGame && Party.in() && Party.hosting;
            if (room) m.bottomNote("Back to the party: saves, and everyone comes with you");
            else if (roomTalk()) m.bottomNote("Quitting ends the game for everyone in it");
            m.whiteButton(room ? "Back to the party" : "Save and quit", this::saveAndQuit);
            m.quietDanger(room ? "Quit" : "Quit without saving", this::askQuit);
            m.hints("OK", "Choose", "LB RB", "Game / Party", "Back", "Resume");
        }
    }

    /**
     * The Party tab: the people side of a game in one place. Who holds which seat (the seats the stream really
     * gave), the last thing said with its answer, the party's next game, your mic, and who may join.
     */
    private void partyTab(final PlayMenu m, final boolean host, String owner) {
        java.util.List<StreamParty.Person> here = party.whoIsHere();
        java.util.List<String> others = partyOthers(here);
        partyShown = StreamParty.shownAs(here, others);
        if (Party.in()) {
            int n = Party.members.size();
            m.header("", n <= 1 ? "Your party" : "Party of " + n, (Party.hosting ? "You host" : Party.host + " hosts") + " · " + (Party.open ? "open" : "invite only"), null);
        } else {
            m.header("", others.isEmpty() ? "Just you" : others.size() == 1 ? "You and " + others.get(0) : "You and " + others.size() + " others",
                    !host ? "In " + owner + " game" : openToOthers ? "Others can join your game" : "Your game is closed to others", null);
        }

        if (host) { // who may join: right under the line that says it (the list below scrolls)
            final PlayMenu.Row open = m.switchRow(Icons.I.PEOPLE, "Others can join", "Open", "Closed", openToOthers, null);
            open.view.setOnClickListener(v -> othersCanJoin());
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
        // this device's own choice, any time: its seat for someone else, or back into the game
        if (watch.watching()) m.row(Icons.I.PAD, "Take a seat", host ? "play again" : "asks " + owner.replaceAll("'s?$", "") + " for one", false, PlayMenu.ROW_GREEN,
                () -> { closeMenu(); takeSeat(false); });
        java.util.List<Integer> free = party.freeSeats(here);
        for (int n = 1; n <= 4; n++) {
            StreamParty.Person at = null;
            for (StreamParty.Person x : here) if (x.seat == n && at == null) at = x;
            final int seat = n;
            if (at != null) seatLine(m, n, at, canWrite);
            else if (free.contains(n)) m.seat(n, 0, null, n == free.get(0) ? "controller, phone or someone" : null, true, () -> party.addPlayer(seat));
        }
        // under the seats: this device's own seat for someone else (only when it holds one, and not while phones play here)
        if (!watch.watching() && canWatch() && playsHere(here) && (!host || !others.isEmpty() || openToOthers)) m.row(Icons.I.TV, "Just watch",
                "gives your seat to someone else", false, LibraryUi.ROW_PLAIN, () -> { closeMenu(); justWatch(); });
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
        final String groupTo = partyTalk() ? groupName : GameChat.roomName(party.roomHasOthers());
        if (group || canWrite) {
            m.row(Icons.I.CHAT, "Message", group ? (canWrite ? groupName + " or one person" : groupTo) : "someone on your server", true,
                    LibraryUi.ROW_PLAIN, () -> {
                        final Runnable toGroup = () -> { closeMenu(); Messages.pickText(this, "Say what to " + groupName + "?", this::chatSay); };
                        final Runnable toOne = () -> { closeMenu(); Messages.compose(this, apiOrigin, null); };
                        if (!group) toOne.run();
                        else if (!canWrite) toGroup.run();
                        else Ui.dialog(this, "Message who?").setItems(new String[]{partyTalk() ? "The party" : "Everyone in this game", "One person…"},
                                    new Icons.Icon[]{Icons.I.PEOPLE, Icons.I.USER}, (d, w) -> (w == 0 ? toGroup : toOne).run()).show();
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
            r[0] = m.switchRow(Icons.I.MIC, "Your mic", "On", "Off", mineOn(false), () -> toggleMine(false));
            micRow = r[0];
        }
        if (cam) {
            final PlayMenu.Row[] r = new PlayMenu.Row[1];
            r[0] = m.switchRow(Icons.I.CAMERA, "Your camera", "On", "Off", mineOn(true), () -> toggleMine(true));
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
        panels.camerasRow(m);
        // only the phone page on the stream server's https address has Talk, mic and camera; this TV's own page plays
        final boolean talkPage = party.phonePage != null;
        if (!mic && !cam) m.note(Device.tv(this) ? "This TV has no microphone or camera." + (talkPage ? " Scan the code below to talk from your phone." : "")
                : Device.hereCap(this) + " has no microphone or camera." + (talkPage ? " Scan the code below to talk from another phone." : ""));

        // the phone code, always here: a phone that lost its page scans again
        final String link = party.phoneLink();
        if (link != null) m.add(m.qrBlock(Ui.qr(link, 360), "Phones", talkPage ? "Scan to play or talk" : "Scan to play", "Lost the page? Scan again.",
                () -> PlayMenu.bigQr(this, talkPage ? "Scan to play or talk from a phone" : "Scan to play from a phone", link)));
        // (drawn again when the check finds a code, or the page that can talk)
        if (!party.phoneProbed) Work.NET.execute(() -> { party.findPhonePage(); main.post(() -> {
            if (panel == m && m.top() == null && menuTab == 1 && (link == null ? party.phoneLink() != null : party.phonePage != null)) { fillMenu(m); m.ready(); } }); });

        m.head("More");
        m.row(Icons.I.PEOPLE, "Players & invites", null, true, LibraryUi.ROW_PLAIN, party::showInvites);
        if (Party.in()) {
            m.row(Icons.I.PLAY, Party.hosting ? "Pick the next game" : "Suggest the next game",
                    Party.hosting ? "up next once this one ends" : "the host picks", false, LibraryUi.ROW_PLAIN,
                    () -> { closeMenu(); nextGame(); });
            m.row(Icons.I.PLUS, "Invite to the party", null, true, LibraryUi.ROW_PLAIN,
                    () -> { closeMenu(); PartyActivity.pickInvite(this); });
        }
        if (start != null) m.startOn(start);

        if (!host) m.whiteButton(Party.in() ? "Leave…" : "Leave " + owner + " game", this::leaveAsk);
        else if (Party.in()) m.quietDanger(Party.hosting ? "End the party" : "Leave the party", () -> leaveParty(host));
        if (mic) m.hints("OK", "Choose", "Y", "Mic", "LB RB", "Game / Party", "Back", "Resume");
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

    String inviteHost;             // a friend's game from an invite link: their name (our line in its room: StreamParty)
    private String inviteConsole = "";   // ...its console's slug when the link named it (the phone page's form), else ""

    /** The game's console (RomM's slug; a friend's game from a link: the one it named, else ""): its face and shape. */
    String consoleSlug() { return romJson != null ? romJson.optString("platform_slug") : inviteConsole; }
    private long startStateAt;     // the save state this game started from (Load state's value until you save)
    volatile int currentDisc = 1;   // the disc in the console (the one it started on, then the last one swapped to)
    int pickedDisc;        // "Start on another disc": the disc file this start names (RomM file id), 0 none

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

    float screenHz = ScreenRate.STREAM; // what the picture asked of the screen (ScreenRate)
    boolean pacedNow; // the picture pacing this stream started with (VideoPipe keeps it until the next game)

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

    /** The game screen as MineControl sees it: notices on the overlay, the switches and the bar, away, over. */
    final MineControl.Screen mineScreen = new MineControl.Screen() {
        @Override public void notice(String text) { Overlays.notice(StreamActivity.this, root, text); }
        @Override public void changed() { mineChanged(); }
        @Override public void started() { mineStarted(); }
        @Override public boolean away() { return StreamActivity.this.away(); }
        @Override public boolean over() { return game.ending(); }
    };

    boolean mineOn(boolean cam) {
        MineControl mine = party.mine;
        return mine != null && mine.on(cam);
    }

    /** The mic or camera switch (the Party tab's rows, Y): MineControl asks Android first when it must. */
    void toggleMine(boolean cam) {
        MineControl mine = party.mine;
        if (mine == null) { Overlays.notice(this, root, "Your " + (cam ? "camera" : "mic") + " can go on once the game's room is connected"); return; }
        mine.toggle(cam);
    }

    /** A phone: once a game (a party's games: once for the whole party) the notice that your mic or camera is on. */
    private void mineStarted() {
        if (touchPad != null) touchPad.media();
        if (!Device.touch(this) || game.ending()) return;
        // the bar's words when the controller is or will be on screen (it comes up as the game runs, MediaStart.where)
        boolean controller = false;
        for (int s = 0; s < PadBridge.SLOTS && pads != null; s++) controller |= pads.present(s);
        int where = MediaStart.where(touchPad != null && touchPad.started(), touchPad != null && touchPad.shown(), controller);
        String t = MediaStart.notice(mineOn(false), mineOn(true), where);
        if (t == null || !MediaStart.first(Party.in() ? "party:" + Party.id : "game:" + startedAt)) return;
        if (notes != null) notes.notice(t, 5000, false, null, true); // (once: kept until seen)
        else Overlays.notice(this, root, t);
    }

    /** A phone or tablet whose media volume is 0 or muted as the game runs: game sound and voices play to nobody. Said once a game. */
    private void soundOffNote() {
        if (notes == null) return; // (a TV: its own volume; notes is touch only)
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null || am.isVolumeFixed()) return;
        int s = android.media.AudioManager.STREAM_MUSIC, v = am.getStreamVolume(s);
        boolean muted = am.isStreamMute(s); // (API 23)
        if ((v > 0 && !muted) || !MediaStart.first("sound:game:" + startedAt)) return;
        notes.notice(Device.hereCap(this) + "'s sound is off  ·  turn up the volume to hear the game"
                + (Party.in() ? " and the party" : ""), 5000, false, null, true); // (once: kept until seen)
        DebugLog.add(this, DebugLog.EVENT, "Native stream: media volume " + v + "/" + am.getStreamMaxVolume(s)
                + (muted ? " (muted)" : "") + " · sound-off note shown");
    }

    /** What runs changed (a switch, one that went off by itself, back from away): the menu's switches and the controller's bar. */
    void mineChanged() {
        liveMark();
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
    void card(String eyebrow, String who, String title, String sub, String hint, long ms) {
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
        else Overlays.person(this, root, from, from + ":  " + text);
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

    /** The bar's chat opened or closed (TouchFace): open, its lines are read and the strip and the stats step aside. Main thread. */
    void chatShown(boolean on) {
        if (notes != null) notes.chat(on);
        statsShown();
    }

    private final PhoneNotes.Host noteHost = new PhoneNotes.Host() {
        @Override public int[] slot() { return noteSlot(); }
        @Override public boolean chatOpen() { return touchPad != null && touchPad.chatOpen(); }
        @Override public void openChat() {
            // the bar's chat (the menu closes first); with the controller hidden, the game menu's Party tab
            if (!phase().inGame()) return;
            if (touchPad == null || !touchPad.shown()) { toPartyTab(); return; }
            if (panel != null) closeMenu();
            main.post(() -> { if (touchPad != null && !game.ending()) touchPad.openChat(); });
        }
        @Override public void unread(int n) { if (touchPad != null) touchPad.unread(n); }
        // the bar's chat (and the menu's Party tab) list the party's chat, or the game's own (chatLines)
        @Override public int chatConv() { return partyTalk() ? NoteQueue.PARTY : NoteQueue.GAME; }
        // a line the chat doesn't list (a private message in a party's game, a party line in a game with a guest)
        @Override public void openElsewhere() { toPartyTab(); }
    };

    /**
     * Where the message strip goes now (PhoneNotes.Host.slot): where the game screen's plan puts it (GameLayout: above
     * what lies at the bottom upright, at the top beside the bar sideways). None while a dialog is up. Main thread.
     */
    private int[] noteSlot() {
        if (root == null || !Ui.alive(this) || Dlg.topFor(this) != null) return null;
        GameLayout.Plan p = layout();
        return p == null ? null : p.note;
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
    boolean peopleHere() { return Party.in() || party.roomHasOthers(); }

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
        return GameChat.to(partyTalk(), party.room != null, party.roomHasOthers(),
                Device.touch(this), lastFrom != null && Messages.canWrite(apiOrigin)) == GameChat.ROOM;
    }

    /**
     * The conversation in this game is the party's: in a party, and this is the party's game, or nobody else shares
     * this one (a game of my own with a guest who came by link talks in its room).
     */
    private boolean partyTalk() { return Party.in() && (partyGame || !party.roomHasOthers()); }

    /** Someone else shares this game and it isn't the party's: the game's own chat is the conversation. */
    private boolean roomTalk() { return !partyTalk() && party.roomHasOthers(); }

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
        RoomLink r = party.room;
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
        MineControl.answered(party.mine, this, code, permissions, results);
    }

    /**
     * Save / load state. RomM's own page uses the container's autosave slot (the "quick save", kept in your
     * library); the emulator also has numbered slots (capabilities.max_slots), offered in a panel after it.
     */
    private void stateAction(boolean save) {
        final PlayMenu m = panel;
        if (m != null && session.maxSlots > 0) {
            PlayMenu.Panel p = m.panel(save ? "Save state" : "Load save state", "The game keeps running.");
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
                // no answer is not a refusal (Reach): the seat may well have done it, so it isn't called a failure
                Overlays.notice(this, root, r.ok() ? (save ? "State saved" : "State loaded")
                        : r.code == 0 ? "Your server didn't answer. The state may still have been " + (save ? "saved." : "loaded.")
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
    int discNumber(int fileId) {
        org.json.JSONArray discs = discFiles();
        for (int i = 0; fileId > 0 && discs.length() > 1 && i < discs.length(); i++) {
            if (discs.optJSONObject(i).optInt("id") == fileId) return i + 1;
        }
        return 0;
    }

    String serverId() { Store.Server s = store.active(); return s == null ? "" : s.id; }

    /**
     * The disc to name when a game starts from this save state: the one the game was put on with "Start on
     * another disc", when the state was made after that (Store.streamDisc says why the app has to remember); 0
     * for any other state.
     */
    int discOfState(int stateId) {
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

    void reconnectNow(String why) {
        SelkiesSocket s = link.socket();
        if (s == null || game.ending()) return;
        DebugLog.add(this, DebugLog.EVENT, why);
        pads.setDirect(null);
        outage.mark(System.nanoTime());
        s.close(); // (it stays in the slot, closed, until connect replaces it)
        newAudio();
        reconnects = 0;
        offlineSince = 0; // (still no network: it says so again)
        outage.fresh(); // a manual reconnect that fails is logged again
        launch.setVisibility(View.VISIBLE);
        launch.step(2, "Reconnecting…");
        main.removeCallbacks(connectTask);
        main.postDelayed(connectTask, 300);
    }

    // ---- a phone or tablet's network changes: the stream follows Android's default (StreamNet, NetSwitch) ----------

    /**
     * Android has a new default network (StreamNet: a phone or tablet only). Main thread. When it isn't the one the
     * stream's connection was made on, the stream moves onto it, and the game's room with it: onto Wi-Fi or a cable
     * once it settled; onto mobile data while the old network is still there only once that stops delivering
     * (stallWatch) or goes (onClosed), and never while stepped away without the picture. A move that settles comes no
     * sooner than NetSwitch.GAP_MS after the last one; a move off a stalled or gone connection goes at once (waiting
     * would freeze the game). A stream between tries tries again on it at once. A Wi-Fi that Android keeps as the
     * default while it carries nothing is still only noticed after the connection's 15 s of silence.
     */
    void networkChanged(android.net.Network n) {
        if (link.socket() == null) return; // no connect yet (the claim, the launch): the first one goes out on the default by itself
        if (game.ending() || game.endedByRomm() || gameOver.over() || phase() == StreamPhase.PROBLEM) return;
        main.removeCallbacks(settleMove);
        stopStallWatch();
        settleTo = null;
        android.net.Network on = linkNetwork;
        if (n.equals(on)) {
            if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: back on " + net.kind(n) + ", the network the stream uses");
            return;
        }
        String from = on == null ? "no network" : net.kind(on), to = net.kind(n);
        work.post(() -> { if (!game.ending()) apiElsewhere(); }); // the heartbeat, save and quit and the hangout go where RomM answers from here
        if (!linkUp) { retryOn(to); return; } // between tries, waiting for a network, or a try under way on the old one
        boolean ontoMobile = "mobile data".equals(to);
        if (ontoMobile && net.present(on)) { // the old network is still up: move only once it stops delivering
            if (away() && !stepAway.watching()) { // (coming back reconnects anyway, on the default then)
                if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: mobile data took over from " + from + " while away: staying until back");
                return;
            }
            DebugLog.add(this, DebugLog.EVENT, "Native stream: mobile data took over from " + from + "; the stream stays on " + from + " while it still delivers");
            SelkiesSocket s = link.socket();
            netSwitch.watchFrom(s == null ? -1 : s.bytesIn, android.os.SystemClock.uptimeMillis());
            stallFromKind = from;
            stallWatching = true;
            main.postDelayed(stallWatch, 250);
            return;
        }
        long now = android.os.SystemClock.uptimeMillis(), gap = netSwitch.waitBeforeMove(now), settle = NetSwitch.settle(ontoMobile);
        if (gap > settle && store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: a network change "
                + (NetSwitch.GAP_MS - gap) / 1000 + " s after the last one: waiting " + (gap + 999) / 1000 + " s more");
        settleTo = n;
        main.postDelayed(settleMove, Math.max(settle, gap));
    }

    /**
     * The default network went with none in its place (StreamNet). Its sockets went with it, so onClosed's ladder runs
     * (waiting for a network: Reach.offline). Main thread.
     */
    void networkLost(android.net.Network n) {
        if (n.equals(settleTo)) { main.removeCallbacks(settleMove); settleTo = null; }
    }

    /** The new default network has settled: the stream moves onto it, unless it changed back meanwhile. */
    private final Runnable settleMove = () -> {
        android.net.Network n = settleTo, d = net.now();
        settleTo = null;
        if (n == null) return;
        String stay = game.ending() ? "the game is ending" : n.equals(linkNetwork) ? "the stream is on " + net.kind(n) + " already"
                : !n.equals(d) ? "the default network changed again (now " + net.kind(d) + ")" : null;
        if (stay != null) {
            if (store.debug()) DebugLog.add(this, DebugLog.EVENT, "Native stream: no network move: " + stay);
            return;
        }
        if (!linkUp) { retryOn(net.kind(n)); return; } // (the old network's connection dropped meanwhile)
        moveNetwork(net.kind(linkNetwork), net.kind(n), "");
    };

    /**
     * Every 250 ms while mobile data is the default and the stream still on the old network: the stream moves once
     * that stops delivering (NetSwitch.stalled). Stops when the old one is the default again, its connection drops, or
     * the stream connects again (connect: linkNetwork stays the watch's own network meanwhile).
     */
    private final Runnable stallWatch = new Runnable() {
        @Override public void run() {
            if (!stallWatching) return;
            android.net.Network d = net.now();
            if (game.ending() || !linkUp || d == null || d.equals(linkNetwork) || (away() && !stepAway.watching())) {
                stopStallWatch();
                if (d != null && d.equals(linkNetwork) && store.debug())
                    DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: back on " + net.kind(d) + ", staying");
                return;
            }
            SelkiesSocket s = link.socket();
            long seen = lastVideoAt, sincePic = seen == 0 ? 0 : (System.nanoTime() - seen) / 1_000_000;
            // a picture is expected only from an emulator that draws every frame (ScummVM sends none on a still scene)
            boolean pic = (!away() || stepAway.watching()) && EmulatorStop.drawsEveryFrame(session.emulator);
            if (s != null && netSwitch.stalled(s.bytesIn, android.os.SystemClock.uptimeMillis(), sincePic, pic)) {
                stopStallWatch();
                String from = net.kind(linkNetwork);
                moveNetwork(from, "mobile data", pic && sincePic >= NetSwitch.NO_PICTURE_MS ? ": no picture came on " + from + " for 3 s"
                        : ": nothing came on " + from + " for 1 s");
            } else main.postDelayed(this, 250);
        }
    };

    private void stopStallWatch() {
        stallWatching = false;
        main.removeCallbacks(stallWatch);
    }

    /** A new default network while the stream is between tries: the next try goes now, on it; and the room's. Main thread. */
    private void retryOn(String to) {
        DebugLog.add(this, DebugLog.EVENT, "Native stream: " + to + " came up while reconnecting: trying on it now");
        reconnects = 0;
        main.removeCallbacks(connectTask);
        { WsRoute w = route; if (w != null) w.networkChanged("mobile data".equals(to)); } // (home Wi-Fi again: the home route again)
        connect();
        RoomLink r = party.room;
        if (r != null) r.networkMoved(to, false);
    }

    /**
     * The stream moves onto the default network now: reconnectNow's teardown without its full-screen "Reconnecting…"
     * (the picture is back in a moment; one that doesn't come goes through onClosed's ladder), and the game's room
     * follows. A phone says so while playing, only when the kind of network changed. Main thread.
     */
    private void moveNetwork(String from, String to, String why) {
        SelkiesSocket s = link.socket();
        if (s == null || game.ending()) return;
        netSwitch.moved(android.os.SystemClock.uptimeMillis());
        DebugLog.add(this, DebugLog.EVENT, "Native stream: the network changed (" + from + " to " + to + ")" + why + ": reconnecting on " + to + " now");
        { WsRoute w = route; if (w != null) w.networkChanged("mobile data".equals(to)); }
        pads.setDirect(null);
        outage.mark(System.nanoTime());
        s.close(); // (it stays in the slot, closed, until connect replaces it)
        newAudio();
        reconnects = 0;
        offlineSince = 0;
        outage.fresh();
        main.removeCallbacks(connectTask);
        connect(); // at once: the new network is already the validated default
        RoomLink r = party.room;
        if (r != null) r.networkMoved(to, true);
        if (game.ran() && !away() && !from.equals(to) && notes != null) {
            String w = "mobile data".equals(to) ? "Switched to mobile data" : "Wi-Fi".equals(to) ? "Switched to Wi-Fi" : null;
            if (w != null) notes.notice(w, 3000, "network");
        }
    }

    /**
     * Phone or tablet: a tap on the game screen that no control took. The upright game menu closes; else the bar's
     * open chat; else a hidden controller comes back.
     */
    private void tapOnGame() {
        if (panel != null) closeMenu();
        else if (touchPad != null && touchPad.chatOpen()) touchPad.closeChat();
        else if (watch.watching()) { if (phase().inGame()) Overlays.notice(this, root, WATCH_NOW); } // (a stray tap takes no seat)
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
        else if (!game.ran()) leave();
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
     * Phone or tablet (a TV keeps the whole screen, as always): everything on the game screen where its one plan puts it
     * (GameLayout.plan, from layoutIn): the picture cut to the game's own shape (StreamTouchPad.shape: the black bars
     * beside a 4:3 game are not shown upright); stacked, at the top below the camera cut-out, as wide as the screen
     * where the controller's room allows, the cameras under it; sideways on a phone in the middle, the face over it.
     * The controller's view, others' cameras, a DS's touch zone and the message strip follow the same plan. The screen
     * is free to turn while the game runs. Runs after every layout of the screen and every new configuration; changes
     * only what is different.
     */
    void placePicture() {
        if (!Device.touch(this) || root == null || surfaceView == null) return;
        int w = root.getWidth(), h = root.getHeight();
        if (w <= 0 || h <= 0) return;
        GameLayout.Plan plan = GameLayout.plan(layoutIn(w, h));
        if (touchPad != null) touchPad.apply(plan);
        Device.turn(this); // free to turn (turns()); asks only when something else changed it
        boolean tall = h > w;
        formPages(w, tall);
        // the phone turned with the game menu open: the menu is made again for the new way up (it places the picture)
        if (panel != null && panel.isOpen() && panel.sheet() != tall && !game.ending()) { main.post(this::reopenMenuIfTurned); return; }
        // a Fold opened or closed with the menu open, the same way up: made again for the new window's size
        if (menuResized && panel != null && panel.isOpen() && !game.ending()) { main.post(this::reopenMenu); return; }
        menuResized = false;
        RoomMedia rm = party.roomMedia;
        if (rm != null && plan.tiles != null) rm.apply(plan.tiles);
        // the DS / 3DS lower screen's touch zone follows Touch, the menu and Hide even when the picture stays put
        if (touchPad != null) touchPad.placeZone(plan.zone, plan.zoneGame);
        if (notes != null) notes.place(); // the message strip beside what moved
        // the decoder draws at the stream's own size and the display scales that to the view: a picture that moves
        // or changes size (the phone turned) never waits for the decoder to catch up with a new buffer size
        if (gotPicture && (fixedW != videoW || fixedH != videoH)) {
            fixedW = videoW;
            fixedH = videoH;
            surfaceView.getHolder().setFixedSize(videoW, videoH);
        }
        int ll = plan.surface[0], lt = plan.surface[1], lw = plan.surface[2], lh = plan.surface[3];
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
     * The game screen's plan as it is now (GameLayout), for what places itself between placings (the controller's view,
     * the message strip); null before the screen has a size. Main thread.
     */
    GameLayout.Plan layout() {
        if (root == null) return null;
        int w = root.getWidth(), h = root.getHeight();
        return w > 0 && h > 0 ? GameLayout.plan(layoutIn(w, h)) : null;
    }

    /** What the game screen is now, for its one plan (GameLayout.In), on a w x h px window. Main thread. */
    private GameLayout.In layoutIn(int w, int h) {
        GameLayout.In in = new GameLayout.In();
        in.w = w;
        in.h = h;
        in.top = topInset();
        in.d = getResources().getDisplayMetrics().density;
        in.tablet = Device.tablet(this);
        in.picAt = store.picPlace();
        in.live = game.ran() && !game.ending() && (launch == null || launch.getVisibility() != View.VISIBLE);
        StreamTouchPad tp = touchPad;
        in.touchOn = tp != null && tp.touchOn();
        in.partUnder = shown(true);
        in.partAlone = shown(false);
        PlayMenu m = panel;
        in.menu = m != null;
        in.menuSheet = m != null && m.sheet();
        in.sheetH = in.menuSheet ? m.sheetHeight() : 0;
        if (tp != null) tp.layoutIn(in, w, h);
        RoomMedia rm = party.roomMedia;
        if (rm != null) {
            in.cameras = true;
            in.k = rm.k();
            in.friends = rm.friends();
            in.self = rm.selfShown();
            in.overGame = rm.overGame(playersHere());
        }
        return in;
    }

    /**
     * Who plays on this device now, at least 1: its controllers, its phones and the finger controller (StreamInput), and
     * phones by it on seats of their own in the room (a controller-only phone, the https phone page:
     * StreamParty.seatedHere). Auto's choice for the cameras.
     */
    private int playersHere() {
        StreamInput in = input;
        return Math.max(1, (in == null ? 0 : in.playersHere()) + party.seatedHere);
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
        if (m == null || !m.isOpen() || m.top() != null || menuTab != 1 || game.ending()) return;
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
     * the right, the picture shrunk and moved left just enough. While a phone by this TV shows a DS or 3DS's lower
     * screen (StreamParty.touchScreenElsewhere) the upper screen alone shows here, as large as it fits: the stream's
     * whole picture is drawn larger than the screen, which cuts off the rest (tvSurface). Main thread.
     */
    private void placeTv() {
        if (Device.touch(this) || root == null || surfaceView == null) return;
        RoomMedia rm = party.roomMedia;
        int w = root.getWidth(), h = root.getHeight();
        if (rm == null || w <= 0 || h <= 0) return;
        boolean upper = gotPicture && party.touchScreenElsewhere() && PadScreen.has(consoleSlug());
        float[] g = GameLayout.gameIn(StreamTouchPad.shape(consoleSlug(), false)[0], w / (float) h);
        // the game's part of the stream's picture, and where it shows before the cameras move it
        float[] part = upper ? gamePart(true) : g;
        float[] game = upper ? GameLayout.middle(w, h, part[4]) : new float[]{g[0] * w, g[1] * h, (g[2] - g[0]) * w, (g[3] - g[1]) * h};
        float[] p = rm.onTv(w, h, game, playersHere()).picture; // (no controller on a TV's screen; the tiles inside its safe area)
        int[] at = tvSurface(part, game, p);
        int lw = at[2], lh = at[3], ll = at[0], lt = at[1];
        // the lower screen hangs under the upper one in the stream's picture: off the screen's bottom when the upper
        // screen fills its height, covered when a strip of cameras made it smaller
        int under = upper ? Math.round(p[1] + p[3]) : h;
        if (under < h && lowerCover == null) {
            lowerCover = new View(this);
            lowerCover.setBackgroundColor(android.graphics.Color.BLACK);
            root.addView(lowerCover, root.indexOfChild(surfaceView) + 1); // over the picture, under everything else
        }
        if (lowerCover != null) {
            lowerCover.setVisibility(under < h ? View.VISIBLE : View.GONE);
            if (under < h) {
                FrameLayout.LayoutParams c = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h - under, Gravity.TOP | Gravity.START);
                c.topMargin = under;
                lowerCover.setLayoutParams(c);
            }
        }
        boolean whole = lw == w && lh == h && ll == 0 && lt == 0;
        // larger than the screen: the decoder keeps drawing at the stream's own size and the display scales that (as on
        // a phone), rather than a picture buffer twice the screen's size. Kept from then on: the screen's size is the
        // stream's on a TV, so nothing changes when the picture fills the screen again
        if (upper && (fixedW != videoW || fixedH != videoH)) {
            fixedW = videoW;
            fixedH = videoH;
            surfaceView.getHolder().setFixedSize(videoW, videoH);
        }
        FrameLayout.LayoutParams o = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
        if (whole ? o.width == ViewGroup.LayoutParams.MATCH_PARENT : o.width == lw && o.height == lh && o.leftMargin == ll && o.topMargin == lt) return;
        FrameLayout.LayoutParams lp = whole ? new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                : new FrameLayout.LayoutParams(lw, lh, Gravity.TOP | Gravity.START);
        if (!whole) { lp.leftMargin = ll; lp.topMargin = lt; }
        surfaceView.setLayoutParams(lp);
        DebugLog.add(this, DebugLog.EVENT, upper ? "Picture: the upper screen alone, " + lw + "x" + lh + " at " + ll + "," + lt
                : "Cameras: " + (whole ? "the picture fills the screen again" : "the picture makes room for a strip of cameras"));
    }

    /**
     * A TV: the stream's whole picture {left, top, width, height} px that puts the game's part of it (part: {left, top,
     * right, bottom}, 0..1) where the cameras' plan says (to: {left, top, width, height}; game: the same before the
     * cameras moved it): scaled with the plan, the part's offset kept.
     */
    static int[] tvSurface(float[] part, float[] game, float[] to) {
        float fw = game[2] / (part[2] - part[0]), fh = game[3] / (part[3] - part[1]), q = to[2] / game[2];
        return new int[]{Math.round(to[0] - part[0] * fw * q), Math.round(to[1] - part[1] * fh * q), Math.round(fw * q), Math.round(fh * q)};
    }

    /**
     * What of the stream's picture is shown, with something under the picture (under: the controller or the menu) or
     * not: {x0, y0, x1, y1} of the stream picture (0..1), its width over its height, the game's own shape. A DS's lower
     * screen is cut off only while the controller sits there (upright, or under the picture either way up on an open
     * Fold); hidden, or with Touch on (the lower screen by finger), both screens show.
     */
    private float[] shown(boolean under) { return gamePart(under && !(touchPad != null && touchPad.touchOn())); }

    /** The game's own part of the stream's picture, as shown(): mainOnly, a DS or 3DS's upper screen alone. */
    float[] gamePart(boolean mainOnly) {
        float[] sh = StreamTouchPad.shape(consoleSlug(), mainOnly);
        float f = videoW / (float) videoH, c = sh[0];
        float cw = c < f ? c / f : 1f, ch = c > f ? f / c : 1f;      // the game inside the stream's picture
        float x0 = (1 - cw) / 2, x1 = x0 + cw, y0 = (1 - ch) / 2 + sh[1] * ch, y1 = (1 - ch) / 2 + sh[2] * ch;
        return new float[]{x0, y0, x1, y1, (x1 - x0) * f / (y1 - y0), c};
    }

    /**
     * The picture's shape (its width over its height) with the controller under it: what the controller is sized for.
     * A DS / 3DS's upper screen whether Touch is on or not, so the hand button never resizes the controller (where
     * both screens fit, both show either way: GameLayout.bothFit).
     */
    float padShape() { return gamePart(true)[4]; }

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
     * The console's touch screen in the seat's display {left, top, right, bottom} px (StreamTouchPad.touchScreen in the
     * game's part of the picture), null for a console without one, and for a guest (the seat hears only its host's
     * mouse: no ring for a pointer that moves nothing): where a phone's trackpad points (StreamInput).
     */
    private int[] touchZone() {
        String slug = consoleSlug();
        float[] scr = StreamTouchPad.touchScreen(slug);
        if (scr == null || guest()) return null;
        int[] d = deskSize();
        float[] g = GameLayout.gameIn(StreamTouchPad.shape(slug, false)[0], d[0] / (float) d[1]);
        int[] a = StreamTouchPad.desk(0, 0, g, scr, d[0], d[1]), b = StreamTouchPad.desk(1, 1, g, scr, d[0], d[1]);
        return new int[]{a[0], a[1], b[0], b[1]};
    }

    /** The trackpad's pointer is at x, y (seat px): its ring drawn there over the picture, held or not. Main thread. */
    private void showPointer(float x, float y, boolean held) {
        SurfaceView v = surfaceView;
        if (seatPointer == null || v == null || v.getWidth() <= 0) return;
        int[] d = deskSize();
        seatPointer.at(v.getLeft() + x / d[0] * v.getWidth(), v.getTop() + y / d[1] * v.getHeight(), held);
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
        idle.used(); // someone is here ("Are you still playing?")
        boolean fromPad = PadBridge.isFromController(e.getDevice(), e.getSource());
        if (!game.ran() && panel == null) { // picker, loading steps or a problem: A presses, B / Back goes back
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
                if (first) toggleMine(false);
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
        if (e.getKeyCode() == KeyEvent.KEYCODE_F12 && !fromPad && store.debug() && game.ran()) {
            // Debug mode: F12 (adb shell input keyevent KEYCODE_F12) starts the press-to-picture probe, again stops it;
            // both its down and its up are ours, so neither reaches the game
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) toggleProbe();
            return true;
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
        if (!fromPad && input != null && game.ran() && emuMenuOpen) { // RetroArch's own menu: the remote works it as a keyboard
            String name = remoteMenuKey(e.getKeyCode());
            if (name != null) {
                if (e.getRepeatCount() == 0) input.remoteMenuKey(name, e.getAction() == KeyEvent.ACTION_DOWN);
                return true;
            }
        }
        if (!fromPad && input != null && game.ran() && input.onRemoteKey(e, pads)) return true;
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

    // ---- Debug mode's press-to-picture probe (DelayProbe) --------------------------------------------------------------

    /**
     * Debug mode only: what the probe does, from a start command for this run of the app (--es probe
     * "n=20,keys=down/up,region=x0:y0:x1:y1", PressToPicture.Plan); null or '': its defaults.
     */
    static volatile String debugProbe;
    /** The probe while one runs (F12), else null. The reading thread reads it (the seat's stream_stats). */
    volatile DelayProbe probe;

    /** F12: a probe starts, or the one running stops. Main thread. */
    private void toggleProbe() {
        DelayProbe p = probe;
        if (p != null) { p.stop("F12 again"); return; }
        if (!probeMayGoOn() || !gotPicture || surfaceView == null) {
            DebugLog.add(this, DebugLog.EVENT, "Native stream: press to picture not started: the game isn't in front without a menu");
            return;
        }
        p = new DelayProbe(this, PressToPicture.Plan.parse(debugProbe), surfaceView, videoW, videoH, gamePart(false));
        probe = p;
        p.start();
    }

    /** The probe stops (what it measured is logged, marked stopped early). Main thread. */
    void stopProbe(String why) {
        DelayProbe p = probe;
        if (p != null) p.stop(why);
    }

    /** The probe ended (DelayProbe.finish). Main thread. */
    void probeDone(DelayProbe p) { if (probe == p) probe = null; }

    /** The probe may press on: the game in front and running, no menu over it (ours or the emulator's), connected. */
    boolean probeMayGoOn() {
        return inFront && game.ran() && !game.ending() && panel == null && !emuMenuOpen && !away() && linkUp && input != null;
    }

    /** One of the probe's presses (StreamInput.probeButton): false when nothing went. Main thread. */
    boolean probePress(int button, boolean down, SelkiesSocket.Sent sent) {
        StreamInput in = input;
        return in != null && in.probeButton(button, down, sent);
    }

    /** The seat's own figures (stream_stats) on or off for this connection; only a host's is answered (the controller). */
    void probeSeatStats(boolean on) {
        SelkiesSocket s = link.socket();
        if (s != null && !guest()) s.sendText(on ? "_stats,1" : "_stats,0");
    }

    /** The end of the probe's line: what this run was measured under. */
    String probeContext() {
        int net = stats.netDelay.recentMedian();
        String trial = trialSent;
        return "picture setting " + (pacedNow ? "Smooth" : "Lowest delay") + " (setting, not proof), screen asked for " + Math.round(screenHz) + " Hz, decoder " + video.decoderName()
                + " (" + PressToPicture.codec(video.probeCodec) + "), network delay " + (net < 0 ? "not measured yet" : net + " ms")
                + ", route " + (wentDirect() ? "home" : "web address") + ", extra settings " + (trial == null ? "none" : trial)
                + (guest() ? ", a guest" : "");
    }

    /**
     * A finger anywhere on the game screen: someone is here ("Are you still playing?"). While the screen closes (the end
     * card's Back, a choice, Leave) a touch reaches nothing on it.
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (isFinishing()) return true; // closing: a tap here reaches nothing
        idle.used();
        return super.dispatchTouchEvent(e);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (game.ran() && panel == null && PadBridge.isFromController(e.getDevice(), e.getSource()) && pads.onMotion(e)) return true;
        return super.dispatchGenericMotionEvent(e);
    }

    @Override public void onPadState(String json) { } // not used: StreamInput gets the changes directly

    @Override
    public void onChord(PadBridge.Chord chord) {
        if (chord == PadBridge.Chord.SELECT_HOLD || chord == PadBridge.Chord.BOTH_STICKS || chord == PadBridge.Chord.SETTINGS) {
            main.post(this::openMenu);
        }
    }

    /** Controllers that joined before a player spot was theirs (a slot asked for): "Player N joined" waits for it. */
    private final boolean[] joinWaits = new boolean[PadBridge.SLOTS];

    @Override
    public void onPlayerJoined(int slot, String name, boolean rejoined) {
        main.post(() -> {
            // the new pad is placed on its seat now: the frame's own pass (PadBridge.publishNow) comes after this
            // notice, and until then its number was guessed as local slot + 1 (a guest's second pad, player 3 here,
            // read "Player 2 joined")
            StreamInput in = input;
            if (in != null) in.onPadsChanged(pads);
            int seat = in == null ? slot + 1 : in.seatNow(slot);
            playersChanged();
            // a slot is being asked for (the room, or the host for a guest): said once it comes (joinedLate); a menu
            // waiting for someone stays until then
            joinWaits[slot] = seat == 0;
            if (seat == 0) return;
            // waiting in Add player or Players & invites for someone: they're in, back to the game
            party.kit().joined(seat, name, rejoined, PlayMenu.Kind.ADD_PLAYER, PlayMenu.Kind.PLAYERS);
        });
    }

    /** The seats changed: a controller that joined while its player spot was being asked for has it now. Main thread. */
    private void joinedLate() {
        StreamInput in = input;
        if (in == null) return;
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (!joinWaits[s]) continue;
            String name = pads.name(s);
            if (name == null) { joinWaits[s] = false; continue; } // it went meanwhile
            int seat = in.seatNow(s);
            if (seat == 0) continue;
            joinWaits[s] = false;
            party.kit().joined(seat, name, false, PlayMenu.Kind.ADD_PLAYER, PlayMenu.Kind.PLAYERS);
        }
    }

    private final LowBattery lowTold = new LowBattery(); // controllers told to be low, once a game each

    /** Every minute while the game is in front: a controller at 15% or less is said once, by player and name. */
    private final Runnable batteryWatch = new Runnable() {
        @Override public void run() {
            for (int i = 0; i < PadBridge.SLOTS; i++) {
                int pct = pads.battery(i);
                String name = pads.name(i);
                if (!lowTold.tell(pads.descriptor(i), i, name, pct)) continue;
                Toasts.show(StreamActivity.this, root, "Player " + seatOf(i) + "\u2019s controller is at " + pct + "%  \u00b7  " + name + ", charge it soon", 5000, Toasts.PAD);
                break; // (one note at a time: the next one a minute later)
            }
            main.postDelayed(this, 60_000);
        }
    };

    @Override
    public void onPlayerLeft(int slot, String name) {
        main.post(() -> { playersChanged(); party.kit().left(seatOf(slot)); });
    }

    /** The player number the game gives local slot `slot` (players are packed onto our seats in order), 1-based. */
    int seatOf(int slot) {
        StreamInput in = input;
        int g = in == null ? 0 : in.gameSeat(slot);
        return g > 0 ? g : slot + 1;
    }

    // ---- stats ------------------------------------------------------------------------------------

    final Runnable statsTick = new Runnable() {
        @Override public void run() {
            if (game.ending()) { statsView.setAlpha(0f); return; } // the game is over: no numbers left standing as they last read
            // someone else takes the picture: read here on the main thread (RoomLink's lock), the decoder threads read only
            // the field; a guest is always with its host, even before its room link is up (phones that only talk or are
            // controllers take none)
            video.shared = guest() || party.othersSeePicture();
            codecTick(); // (H.265 only while nobody else sees the picture; the trial)
            long now = System.currentTimeMillis();
            int fpsShown = stats.frames(now);
            int sound = audio.tick();
            if (audio.died && game.ran() && !away() && soundRestarts < 5) { // (SP-D3: was silence until a reconnect)
                soundRestarts++;
                DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Native stream: the game's sound stopped (" + audio.output + "); started again");
                newAudio();
                audio.start();
            }
            String note = audio.targetNote;
            if (note != null) { audio.targetNote = null; if (store.debug()) DebugLog.add(StreamActivity.this, DebugLog.EVENT, "Stream sound: " + note); }
            // frames shown this second may still be ones from before a drop: only frames that arrived after it count
            boolean flowing = outage.playsAgain(fpsShown, lastVideoAt);
            // back after a reconnect: frames flow again, so the loading screen goes
            if (game.ran() && launch.getVisibility() == View.VISIBLE && !launch.showingProblem() && flowing) {
                launch.setVisibility(View.GONE);
            }
            // a connection that plays again is a good one: only drops in a row count toward giving up
            if (game.ran() && flowing) {
                reconnects = 0;
                outage.fresh();
                if (offlineSince != 0) { // (back without another drop in between: the next cut waits again)
                    DebugLog.add(StreamActivity.this, DebugLog.NETWORK, "Native stream: back after "
                            + (android.os.SystemClock.uptimeMillis() - offlineSince) / 1000 + " s without a network");
                    offlineSince = 0;
                }
                if (lostDlg != null) dismissLost();
            }
            stats.sound(sound, game.ran());
            stats.overlay(sound);
            statsShown();
            stats.startLog(now);
            idle.tick();
            // the game's emulator stopped on the seat: nothing comes any more, the connection still up (EmulatorStop)
            // Not under a Debug mode Turbo trial: Turbo sends every frame, a dead emulator's still desktop too, so the
            // quiet it waits for never comes (the game would hang on that desktop instead of ending)
            long ran = android.os.SystemClock.elapsedRealtime();
            if (turboTrial) {
                if (!turboSaid) DebugLog.add(StreamActivity.this, DebugLog.EVENT,
                        "Native stream: Turbo is on (extra settings): the emulator-stopped check is off for this game");
                turboSaid = true;
            } else if (emulatorStop.tick(ran, video.framesIn, video.framesNew(), audio.packetsIn,
                    !guest() && gotPicture && !away() && !game.ending() && !launch.showingProblem(), session.emulator))
                gameOver.stopped(emulatorStop.quietMs(ran), emulatorStop.moved());
            main.postDelayed(this, 1000);
        }
    };

    /** The stats pill only sits over the game itself (as drawn): not over the loading screen, which has its own
     *  status pill, not behind the game menu, where it showed through faintly next to the game's header, nor over a
     *  phone's open chat (sideways its panel lies in the stats' corner), and not once the game ends. */
    void statsShown() {
        boolean covered = launch.getVisibility() == View.VISIBLE || panel != null || game.ending()
                || touchPad != null && touchPad.chatOpen();
        statsView.setAlpha(covered ? 0f : 1f);
        nobodyNote(); // (every second with the stats tick, and when the menu or a phone's chat opens or closes)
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
     * A TV with nobody playing here (no controller, no phone; the remote is no player) shows the phone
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
            Work.NET.execute(() -> { party.findPhonePage(); main.post(() -> { nobodyProbing = false; nobodyNote(); }); });
        }
        // under the loading screen and the menu: they cover it by themselves
        nobodyNote = Overlays.nobodyCard(this, root, root.indexOfChild(launch), nobodyNote, party.phoneLink());
        nobodyNote.setVisibility(View.VISIBLE);
    }

    @Override public void cornerChanged() { if (Ui.alive(this)) nobodyNote(); }

    /** Where this game is, as one word (GamePhase.now, with the problem page and stepping away as they are). Ask this, not a combination. */
    StreamPhase phase() {
        return game.now(launch != null && launch.showingProblem(), away());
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
