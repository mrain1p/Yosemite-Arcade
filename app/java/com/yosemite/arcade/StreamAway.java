package com.yosemite.arcade;

import android.content.Intent;

/**
 * A phone stepping away from its game, one per StreamActivity: the 5-minute wait (phones and tablets only). The player
 * left a held game (Home, another app, a call, the screen off): it keeps running on its seat, with its controller
 * seats, the heartbeat and the room, for AWAY_MS, then is saved and quit. Also the game keeper (PartyService) that
 * makes the wait possible, and a "can I join?" answered from Android's notification meanwhile (Notify.askToJoin).
 * Main thread unless said.
 */
final class StreamAway {
    /** How long a phone's game waits for its player after they leave the app (a call, another app, the screen off). */
    static final long AWAY_MS = PartyService.AWAY_MS;

    private final StreamActivity a;
    /** When the player left a held game (elapsedRealtime), 0 while here. */
    private volatile long at;
    /** The room came in while the player was away: mic and camera start when they come back (startMine). */
    boolean mineWaits;
    /** While away the picture keeps coming and is acked (others watch the same picture): frames are dropped unseen. */
    private volatile boolean watching;
    /**
     * The game ended while its player was away (a phone): no screen of ours comes up over whatever they went to (a
     * call, another app); the "ended" notification brings them back.
     */
    private boolean endedAway;
    /** Time away in this session, for the summary (its counters don't cover it). */
    private long ms;
    private android.os.PowerManager.WakeLock lock;
    /** Allow tapped on the "can I join?" notification: let them in once the game is in front again. */
    private String allowPending;
    /** Back from away: show the ASK TO JOIN card once in front, unless Allow brought us back. */
    private boolean askCardPending;

    StreamAway(StreamActivity a) { this.a = a; }

    /** The player is away now. Any thread. */
    boolean on() { return at != 0; }
    /** Away, with the picture still coming and acked (others may be watching it). Any thread. */
    boolean watching() { return watching; }
    /** The game ended while its player was away (set as it ends). */
    boolean endedAway() { return endedAway; }
    /** Time away in this session (ms), for the summary. */
    long ms() { return ms; }

    /** NotifyOpen's Allow brought the game forward (onNewIntent). */
    void intent(Intent i) {
        if (i != null && StreamActivity.ACTION_ALLOW.equals(i.getAction()) && Device.touch(a)) {
            String n = i.getStringExtra(StreamActivity.EXTRA_ALLOW);
            if (n != null && !n.isEmpty()) allowPending = n;
        }
    }

    /**
     * In front (onResume). Decided here, not in comeBack (onStart): only by onResume has an Allow tap's intent arrived
     * (onNewIntent).
     */
    void resumed() {
        boolean card = askCardPending;
        askCardPending = false;
        if (allowPending != null) { // Allow on a phone's "can I join?" notification brought the game back: let them in now
            final String n = allowPending;
            allowPending = null;
            a.main.post(() -> a.allowFromNotification(n));
        } else if (card && !a.asking.isEmpty() && !a.ending) {
            String who = a.asking.get(0);
            a.card("ASK TO JOIN", who, who + " asks to join", a.openToOthers ? "Others can join your game" : "Your game is closed to others",
                    "Open the game menu to let them in", 12_000);
        }
    }

    /** On screen again (onStart): back in time. */
    void started() {
        if (at != 0 && !a.ending) comeBack();
    }

    /**
     * The player left the app mid-game (onStop): a phone or tablet whose game the game keeper holds waits for them.
     * True when it waits; false: the game ends as on a TV.
     */
    boolean left() {
        if (!(Device.touch(a) && a.playing && at == 0 && PartyService.holdsGame(a))) return false;
        go();
        return true;
    }

    /**
     * The player left a held game (Home, another app, a call, the screen off, another screen of ours over it): it
     * keeps running on its seat, with its controller seats, the heartbeat and the room, for AWAY_MS. Picture and sound
     * stop here; mic and camera go off for now. A host whose game others may be watching keeps receiving and acking
     * the picture, so the seat's shared picture never slows or stops for them.
     */
    private void go() {
        at = android.os.SystemClock.elapsedRealtime();
        boolean guest = a.guest();
        watching = StreamPicture.keepWhileAway(guest, a.openToOthers, a.partyGame, a.opennessUnknown, a.party.roomHasOthers());
        a.awayStarts(watching);
        PartyService.away(a, System.currentTimeMillis() + AWAY_MS, guest);
        a.main.removeCallbacks(over);
        a.main.postDelayed(over, AWAY_MS);
        try { // the screen off: without this the processor may sleep, and the heartbeat and this wait with it
            lock = ((android.os.PowerManager) a.getSystemService(android.content.Context.POWER_SERVICE))
                    .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "arcade:away");
            lock.setReferenceCounted(false);
            lock.acquire(AWAY_MS + 10_000);
        } catch (Exception e) { lock = null; }
        DebugLog.add(a, DebugLog.EVENT, "Left the app: the game waits " + PartyService.AWAY_SAYS
                + (watching ? " (the picture keeps coming, others may be watching it)" : ""));
    }

    /**
     * Away, and someone joined the room of a host that was alone when it left (a friend who opened the invite sent
     * from the share sheet): the picture comes again and is acked, on a fresh connection (no START_VIDEO is relied
     * on, as in comeBack), so it never slows or stops for them.
     */
    void roomChanged() {
        if (at == 0 || watching || a.ending) return;
        if (!StreamPicture.keepWhileAway(a.guest(), a.openToOthers, a.partyGame, a.opennessUnknown, a.party.roomHasOthers())) return;
        watching = true;
        a.reconnectNow("Native stream: someone joined while away, the picture keeps coming");
    }

    /**
     * The game keeper: a quiet "Playing <game>" so Android doesn't freeze the game if you step away (the 5-minute wait
     * needs it). Taken in front only (Android 12+ refuses it from the background): when the game starts, else as soon
     * as the screen comes to the front. Phones and tablets.
     */
    void keepGame() {
        if (!a.inFront || !Device.touch(a) || !a.playing || a.ending || at != 0 || PartyService.holdsGame(a)) return;
        PartyService.holdGame(a, a.gameName);
        PartyService.onSwiped = swiped;
    }

    /** Back in time: picture and sound on a fresh connection (the same seats), mic and camera as they were. */
    private void comeBack() {
        long away = android.os.SystemClock.elapsedRealtime() - at;
        a.main.removeCallbacks(over);
        ms += away;
        at = 0;
        watching = false;
        releaseLock();
        PartyService.back(a);
        // asked to join while away: the notification goes, the game's own card and menu take over (Allow: it lets them in)
        for (String n : a.asking) Notify.askDone(a, n);
        askCardPending = !a.asking.isEmpty(); // the game's card, shown in onResume once it is known whether Allow brought us back
        boolean startMine = mineWaits && a.party.mine != null; // (no mic or camera yet: they still wait for it)
        if (startMine) mineWaits = false;
        a.awayEnds(startMine);
        DebugLog.add(a, DebugLog.EVENT, "Back in the game after " + away / 1000 + " s");
        // a new connection rather than restarting the stopped one: whether the seat has a START_VIDEO isn't known
        a.reconnectNow("Native stream: back in the game, reconnecting");
    }

    /** Away for the whole wait: save and quit (a guest leaves), as leaving did before the wait existed. */
    private final Runnable over = new Runnable() {
        @Override public void run() {
            if (at == 0 || a.ending) return;
            boolean guest = a.guest();
            String host = a.getIntent().getStringExtra(StreamActivity.EXTRA_JOIN_HOST);
            a.endSession(a.playing, "Away " + PartyService.AWAY_SAYS);
            releaseLock();
            a.finish();
            PartyService.gameEnded(a, !guest ? "Saved and quit " + a.gameName + " after " + PartyService.AWAY_SAYS + " away"
                    : host == null || host.isEmpty() ? "Left the game after " + PartyService.AWAY_SAYS + " away" : "Left " + host + "'s game after " + PartyService.AWAY_SAYS + " away");
        }
    };

    /** Swiped away from Recents while the game waited: save and quit now (Android may not close this screen itself). */
    final Runnable swiped = new Runnable() {
        @Override public void run() {
            if (a.ending || a.isDestroyed()) return;
            a.endSession(a.playing, "Swiped away");
            releaseLock();
            a.finish();
        }
    };

    /** The game ends (endSession): whether its player was away is kept, and the wait is over. */
    void gameEnds() {
        endedAway = at != 0; // (before stop clears it)
        stop();
    }

    /** A phone's player was away: the wait is over, however the game ended or went (no save and quit after this). */
    void stop() {
        if (at == 0) return;
        ms += android.os.SystemClock.elapsedRealtime() - at;
        at = 0;
        a.main.removeCallbacks(over);
        releaseLock();
    }

    void releaseLock() {
        android.os.PowerManager.WakeLock l = lock;
        lock = null;
        if (l != null) try { l.release(); } catch (Exception ignored) { }
    }
}
