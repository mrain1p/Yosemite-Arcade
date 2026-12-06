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
 */
public class PartyService extends Service {

    private static final String CHANNEL = "party";
    private static final int ID = 7;
    private static String line = "";
    private static volatile boolean starting; // asked to start, onStartCommand not reached yet

    /** Starts or stops the service to match Party.in(). Call while one of our screens is in front (Android allows the
     *  start only then); stopping works from anywhere. */
    static void update(Context c) {
        Context app = c.getApplicationContext();
        Intent i = new Intent(app, PartyService.class);
        if (!Party.in()) {
            line = "";
            // A start that is still on its way must reach onStartCommand first: Android (8+) closes the app when a
            // service asked for with startForegroundService is stopped before it showed its notification. It stops
            // itself there, since the party is over.
            if (!starting) app.stopService(i);
            return;
        }
        try {
            starting = true;
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i); else app.startService(i);
        } catch (Exception e) { // (refused from the background: the party then lasts while Yosemite Arcade is open)
            starting = false;
            DebugLog.add(app, DebugLog.EVENT, "Party: couldn't keep Yosemite Arcade running in the background (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** A line for the notification (e.g. "Sam started Mario Kart: open Yosemite Arcade to join"); "" = the default. */
    static void say(Context c, String text) {
        line = text == null ? "" : text;
        if (!Party.in()) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) try { nm.notify(ID, build(c.getApplicationContext())); } catch (Exception ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        starting = false;
        Notification n = build(this);
        try { // always, also when the party ended meanwhile: Android wants the notification shown before a stop
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(ID, n);
            if (!Party.in()) { stopForeground(true); stopSelf(); return START_NOT_STICKY; }
        } catch (Exception e) {
            DebugLog.add(this, DebugLog.EVENT, "Party: couldn't keep Yosemite Arcade running in the background (" + e.getClass().getSimpleName() + ")");
            stopSelf();
        }
        return START_NOT_STICKY; // (after a crash there is no party to keep)
    }

    @Override
    public void onDestroy() { starting = false; super.onDestroy(); }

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
        if (Build.VERSION.SDK_INT < 33 || !Party.in()) return;
        if (Device.tv(a)) return;
        String perm = "android.permission.POST_NOTIFICATIONS";
        if (a.checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        android.content.SharedPreferences p = a.getSharedPreferences("party", MODE_PRIVATE);
        if (p.getBoolean("askedNotify", false)) return;
        p.edit().putBoolean("askedNotify", true).apply();
        a.requestPermissions(new String[]{perm}, 43);
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @SuppressWarnings("deprecation")
    private static Notification build(Context c) {
        String title = Party.hosting ? "Your party is open" : "You're in " + (Party.host.isEmpty() ? "a" : Party.host + "'s") + " party";
        String text = !line.isEmpty() ? line : "Yosemite Arcade keeps your place while you do something else";
        Intent open = Party.screen(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int pf = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent pi = PendingIntent.getActivity(c, 0, open, pf | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Parties", NotificationManager.IMPORTANCE_LOW));
            }
            b = new Notification.Builder(c, CHANNEL);
        } else b = new Notification.Builder(c);
        // a status-bar icon is drawn from its shape alone: the full-colour launcher icon would show as a blank square
        b.setSmallIcon(R.drawable.ic_stat_arcade).setColor(Look.P1).setContentTitle(title).setContentText(text)
                .setContentIntent(pi).setOngoing(true).setOnlyAlertOnce(true);
        return b.build();
    }
}
