package com.yosemite.arcade;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Keeps Yosemite Arcade running while this TV is in a party, also after the TV's Home button: Android freezes an app in
 * the background after a few seconds, which would drop this TV from the hangout and, half a minute later, from the
 * party. A foreground service is Android's way of saying "still working": the party stays, chat and the party's
 * state keep arriving, and the host's TV keeps the party going for the others. Stops when the party is over.
 *
 * On a phone or tablet it also holds the game being played (the game keeper, holdGame): a quiet "Playing <game>"
 * notification for the whole game, so that leaving the app for a moment (a call, another app) doesn't freeze it, and
 * the game can wait for the player instead of ending at once (StreamActivity's 5-minute wait). One service, one
 * notification: during a game it speaks of the game, afterwards of the party again. Stops when neither is left.
 */
public class PartyService extends Service {

    /**
     * How long a phone's game, or its controller seat, waits for a player who left the app (a call, another app):
     * long enough for a phone call. The console stays taken that long. The one place the time and its words are set
     * (but for the Play declaration in AndroidManifest.xml, PROPERTY_SPECIAL_USE_FGS_SUBTYPE: change it with this).
     */
    static final long AWAY_MS = 300_000;
    static final String AWAY_SAYS = "5 minutes";

    private static final String CHANNEL = "party", GAME_CHANNEL = "game";
    private static final int ID = 7, SAVED_ID = 8;
    /** The notification's way back to the held game (PendingIntent request code; the party's is 0). */
    private static final int BACK_TO_GAME = 1;
    /** Phone or tablet: the game being played and held, or null. */
    private static volatile String game;
    /** While the player is away from a held game: the wall-clock time it saves and quits (0 = not away). */
    private static volatile long awayUntil;
    /** The held game is someone else's: at the end of the wait it is left, not saved. */
    private static volatile boolean awayLeaves;
    /** The service reached startForeground with the game held: only then can the game wait (holdsGame). */
    private static volatile boolean holding;
    private static String line = "";
    private static volatile boolean starting; // asked to start, onStartCommand not reached yet

    /** Starts or stops the service to match Party.in(). Call while one of our screens is in front (Android allows the
     *  start only then); stopping works from anywhere. */
    static void update(Context c) {
        Context app = c.getApplicationContext();
        Intent i = new Intent(app, PartyService.class);
        if (!needed()) {
            line = "";
            // A start that is still on its way must reach onStartCommand first: Android (8+) closes the app when a
            // service asked for with startForegroundService is stopped before it showed its notification. It stops
            // itself there, since the party is over.
            if (!starting) app.stopService(i);
            cancelNote(app); // (one posted while the service wasn't running has no owner to take it away)
            return;
        }
        try {
            starting = true;
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i); else app.startService(i);
        } catch (Exception e) { // (refused from the background: the party then lasts while Yosemite Arcade is open)
            starting = false;
            DebugLog.add(app, DebugLog.EVENT, (game != null ? "Game keeper" : "Party") + ": couldn't keep Yosemite Arcade running in the background (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** A party, or a game held on a phone or tablet: the service has something to keep. */
    private static boolean needed() { return Party.in() || game != null; }

    // ---- the game keeper (phones and tablets) ------------------------------------------------------------

    /** A phone's game runs: hold it (its notification says "Playing <game>"). Call while the game is in front.
     *  swiped: what the game does when the app is swiped away from Recents while it holds the keeper. */
    static void holdGame(Context c, String name, Runnable swiped) { holdGame(c, name, StreamActivity.class, swiped); }

    /** The screen the notification brings back: the game screen, or the controller screen (PadActivity). */
    private static volatile Class<? extends android.app.Activity> screen = StreamActivity.class;

    /**
     * The same, for a screen of its own (PadActivity: this phone as a controller in a TV's game). The screen that
     * holds last owns the keeper (c): another one in front takes it over, and only the owner's away, back and drop
     * count, so a screen left behind (its own 5-minute wait still running) never lets go of the newer one's game.
     */
    static void holdGame(Context c, String name, Class<? extends android.app.Activity> held, Runnable swiped) {
        game = name == null || name.isEmpty() ? "your game" : name;
        screen = held;
        OWNER.take(c);
        onSwiped = swiped; // (the owner's: it goes with the keeper)
        awayUntil = 0;
        update(c);
    }

    /** The screen that holds the keeper. */
    private static final KeeperOwner OWNER = new KeeperOwner();

    /** Whether who is the screen that holds the keeper now. */
    static boolean holds(Object who) { return game != null && OWNER.is(who); }

    /** A game of this phone's own (the game screen) is held: the controller screen leaves the keeper to it. */
    static boolean holdingGameScreen() { return game != null && screen == StreamActivity.class; }

    /** The player left the held game: the notification counts down to until (wall clock), when it saves and quits.
     *  Only from the screen that holds it. */
    static void away(Context c, long until, boolean leaves) {
        if (!OWNER.mayChange(c)) return;
        awayUntil = until;
        awayLeaves = leaves;
        renotify(c);
    }

    /** Back in the held game (its own screen only). */
    static void back(Context c) {
        if (!OWNER.mayChange(c)) return;
        awayUntil = 0;
        renotify(c);
    }

    /** The held game ended: the notification speaks of the party again, or the service stops. Any screen state.
     *  Only the screen that holds the keeper lets go of it (c): another one's game stays held. */
    static void dropGame(Context c) {
        if (game == null || !OWNER.mayChange(c)) return;
        OWNER.clear();
        onSwiped = null;
        game = null;
        awayUntil = 0;
        holding = false;
        Context app = c.getApplicationContext();
        PendingIntent old = PendingIntent.getActivity(app, BACK_TO_GAME, backToGame(app), pendingFlags() | PendingIntent.FLAG_NO_CREATE);
        if (old != null) old.cancel();
        screen = StreamActivity.class;
        // (still in a party: the service runs on, only its words change; starting it again from the background could be refused)
        if (Party.in()) renotify(app); else update(app);
    }

    /** What gameEnded said, for the next screen of ours to come up (the notification may not have shown). */
    private static volatile String endedNote;

    /** endedNote is the idle close's (gameClosedIdle): nobody may be there to read a toast, so it waits as a dialog. */
    private static volatile boolean endedStays;

    /**
     * "Are you still playing?" got no answer and the game was saved and closed (StreamActivity.stillPlaying): said on
     * the next screen as a dialog that stays until someone presses OK (the room may be empty for hours), and as a
     * notification on a phone.
     */
    static void gameClosedIdle(Context c, String game, String waited) {
        endedStays = true;
        gameEnded(c, game + " was saved and closed: nobody pressed anything for " + waited);
    }

    /** The next screen of ours: says once how a held game ended while the player was away. Main thread. */
    static void sayEnded(android.app.Activity a) {
        String n = endedNote;
        if (n == null) return;
        endedNote = null;
        boolean stays = endedStays;
        endedStays = false;
        if (stays) {
            Ui.dialog(a, "Nobody was playing")
                    .setMessage(n + ", so the console is free for others. Your game continues from where it was saved.")
                    .setPositiveButton("OK", null).show();
        } else Toasts.show(a, n, Toasts.INFO, 6000);
        NotificationManager nm = (NotificationManager) a.getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) try { nm.cancel(SAVED_ID); } catch (Exception ignored) { } // said here: not twice
    }

    /** The screen that holds the keeper (OWNER), told when the app is swiped away from Recents (onTaskRemoved). One
     *  owner by design: set with the keeper (holdGame) and gone with it (dropGame), never by anyone else. */
    private static volatile Runnable onSwiped;

    /** Swiped away from Recents during a held game: the game saves and quits now, as closing it always did. */
    @Override
    public void onTaskRemoved(Intent rootIntent) {
        Runnable r = onSwiped;
        if (r != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(r);
        super.onTaskRemoved(rootIntent);
    }

    /** True when who's game is held by a running foreground service: then, and only then, it may wait for the player. */
    static boolean holdsGame(Object who) { return holding && holds(who); }

    /**
     * A held game ended while the player was away: one notification that says so ("Saved and quit Mario after 2
     * minutes away"). Without notification permission (Android 13+) it doesn't show; the library says it too.
     */
    static void gameEnded(Context c, String text) {
        endedNote = text;
        Context app = c.getApplicationContext();
        NotificationManager nm = (NotificationManager) app.getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        try {
            Intent open = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
            Notification.Builder b = builder(app, GAME_CHANNEL);
            b.setSmallIcon(R.drawable.ic_stat_arcade).setColor(Look.P1).setContentTitle(text).setAutoCancel(true);
            if (open != null) b.setContentIntent(PendingIntent.getActivity(app, 2, open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), pendingFlags() | PendingIntent.FLAG_UPDATE_CURRENT));
            nm.notify(SAVED_ID, b.build());
        } catch (Exception ignored) { }
    }

    /**
     * Back to the held game: the game's own screen brought to the front wherever it is in the task (also from under
     * another screen of ours), never a new copy of the start screen over it. A tap after the game ended finds no
     * game screen; StreamActivity then goes to the start screen (EXTRA_KEEPER).
     */
    private static Intent backToGame(Context c) {
        return new Intent(c, screen).putExtra(StreamActivity.EXTRA_KEEPER, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    }

    private static int pendingFlags() { return Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0; }

    /** The service is running in the foreground: it owns the notification, so changing its words is safe. Posted
     *  while it isn't (its start was refused), an ongoing notification would stay until a reboot (TG-D6). */
    private static volatile boolean running;

    private static void cancelNote(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) try { nm.cancel(ID); } catch (Exception ignored) { }
    }

    private static void renotify(Context c) {
        if (!needed() || !running) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) try { nm.notify(ID, build(c.getApplicationContext())); } catch (Exception ignored) { }
    }

    /** A line for the notification (e.g. "Sam started Mario Kart: open Yosemite Arcade to join"); "" = the default. */
    static void say(Context c, String text) {
        if (c != null && Device.touch(c)) { // a phone: "Sam started ..." is a notification of its own (Notify.partyGame)
            if (text == null || text.isEmpty()) Notify.partyGameGone(c);
            text = "";
        }
        line = text == null ? "" : text;
        if (!Party.in()) return;
        renotify(c);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        starting = false;
        Notification n = build(this);
        try { // always, also when the party ended meanwhile: Android wants the notification shown before a stop
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(ID, n);
            if (!needed()) { stopForeground(true); stopSelf(); return START_NOT_STICKY; }
            holding = game != null;
            running = true;
        } catch (Exception e) {
            holding = false;
            running = false;
            DebugLog.add(this, DebugLog.EVENT, (game != null ? "Game keeper" : "Party") + ": couldn't keep Yosemite Arcade running in the background (" + e.getClass().getSimpleName() + ")");
            stopSelf();
        }
        return START_NOT_STICKY; // (after a crash there is no party to keep)
    }

    @Override
    public void onDestroy() {
        starting = false;
        holding = false;
        running = false;
        cancelNote(this);
        super.onDestroy();
    }

    /**
     * The party screen was left while still in the party (Back to another screen of ours, a game, Home), not for
     * our own mic or camera question. Main thread. The next screen of ours to come up asks for notifications then
     * (afterPartyScreen): another screen of ours, or the party screen itself on coming back from a game or Home
     * (a game's screen and Android's Home never ask).
     */
    static boolean leftPartyScreen;

    /**
     * From every screen of ours when it comes up, the party's included: if the party screen was left before it,
     * now is when the notification starts to matter ("keeps your place while you do something else"), so that is
     * when Android's question comes, not over the party on joining (the flag is down then).
     */
    static void afterPartyScreen(android.app.Activity a) {
        if (!leftPartyScreen) return;
        leftPartyScreen = false;
        askToNotify(a);
    }

    /**
     * Android 13+ shows our notification ("Sam started Mario Kart: open Yosemite Arcade to join") only when the
     * person allowed notifications. Asked once, on phones and tablets, when they are in a party (a TV has no place
     * to show it) and have just left the party screen for something else. The party works without it.
     */
    static void askToNotify(android.app.Activity a) {
        if (!Party.in()) return;
        Notify.ask(a); // (once in total, whatever asks first)
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private static Notification build(Context c) {
        String g = game;
        if (g != null) return buildGame(c, g, awayUntil);
        String title = Party.hosting ? "Your party is open" : "You're in " + (Party.host.isEmpty() ? "a" : Party.host + "'s") + " party";
        String text = !line.isEmpty() ? line : "Yosemite Arcade keeps your place while you do something else";
        Intent open = Party.screen(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open, pendingFlags() | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = builder(c, CHANNEL);
        // a status-bar icon is drawn from its shape alone: the full-colour launcher icon would show as a blank square
        b.setSmallIcon(R.drawable.ic_stat_arcade).setColor(Look.P1).setContentTitle(title).setContentText(text)
                .setContentIntent(pi).setOngoing(true).setOnlyAlertOnce(true);
        return b.build();
    }

    /** "Playing <game>", or while away "<game> is waiting" with a countdown to when it saves and quits. */
    private static Notification buildGame(Context c, String g, long until) {
        PendingIntent pi = PendingIntent.getActivity(c, BACK_TO_GAME, backToGame(c), pendingFlags() | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = builder(c, GAME_CHANNEL);
        b.setSmallIcon(R.drawable.ic_stat_arcade).setColor(Look.P1).setContentIntent(pi).setOngoing(true).setOnlyAlertOnce(true);
        if (until > 0) {
            b.setContentTitle(g + " is waiting").setContentText(awayLeaves ? "Tap to go back. You leave it after " + AWAY_SAYS
                            : "Tap to go back. It saves and quits after " + AWAY_SAYS)
                    .setWhen(until).setShowWhen(true).setUsesChronometer(true);
            if (Build.VERSION.SDK_INT >= 24) b.setChronometerCountDown(true);
        } else {
            b.setContentTitle("Playing " + g).setContentText("Tap to go back to the game");
        }
        return b.build();
    }

    /** A builder on its channel (Android 8+), made the first time with its name: Parties or Games, both quiet. */
    @SuppressWarnings("deprecation")
    private static Notification.Builder builder(Context c, String channel) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(channel) == null) {
                nm.createNotificationChannel(new NotificationChannel(channel, channel.equals(GAME_CHANNEL) ? "Games" : "Parties",
                        NotificationManager.IMPORTANCE_LOW));
            }
            return new Notification.Builder(c, channel);
        }
        return new Notification.Builder(c);
    }
}
