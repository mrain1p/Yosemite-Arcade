package com.yosemite.arcade;

import android.app.Activity;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.StatusBarNotification;

import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Android notifications on a phone or tablet for what reached it while none of its screens was showing: messages,
 * game invites, party invites, a "no" to "can I join?", party chat and "Sam started Mario Kart". They start from one
 * place, the hangout's waiting list (Hangout.deliver puts there what no screen could take), and only while no screen
 * of ours is visible, so nothing pops up over the app itself; a screen that comes up takes the item as its corner card
 * and the notification goes.
 *
 * A tap goes through NotifyOpen, a see-through screen that never stops a running game: with a game alive it only
 * brings the game forward (the item keeps waiting). Every notification carries who it was for (server and person,
 * ChatStore.who); after a profile or server switch, one for someone else is refused and taken away.
 *
 * A TV shows none of this (it has no place for them): every method returns at once there (architecture rule 16).
 * PartyService's own ongoing notification (id 7) is separate and stays as it is.
 */
final class Notify {

    private Notify() { }

    static final String CH_MSG = "msg", CH_INVITE = "invite", CH_NEWS = "party_news", CH_ASK = "ask";
    static final int ID_MSG = 101, ID_INVITE = 102, ID_PARTY = 103, ID_PGAME = 104, ID_ASK = 105;
    static final String EXTRA_WHO = "com.yosemite.arcade.who";
    private static final long WAIT_MS = 1500;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Context app;

    // ---- is any screen of ours up? (main thread) --------------------------------------------------------------

    private static int started;                      // our activities between onStart and onStop
    private static WeakReference<Activity> game;     // the game screen while it lives
    private static WeakReference<PadActivity> pad;   // the controller screen while it lives (a game only with a seat)

    /** Registered by ArcadeApp on hand-held devices only. */
    static final Application.ActivityLifecycleCallbacks WATCH = new Application.ActivityLifecycleCallbacks() {
        @Override public void onActivityCreated(Activity a, Bundle b) {
            app = a.getApplicationContext();
            if (a instanceof StreamActivity) { game = new WeakReference<>(a); MAIN.post(Notify::withoutJoin); }
            if (a instanceof PadActivity) pad = new WeakReference<>((PadActivity) a); // (Join goes when it takes a seat: gameUp)
        }
        @Override public void onActivityStarted(Activity a) { started++; }
        @Override public void onActivityResumed(Activity a) { }
        @Override public void onActivityPaused(Activity a) { }
        @Override public void onActivityStopped(Activity a) {
            if (started > 0) started--;
            if (started == 0) { MAIN.removeCallbacks(FLUSH); MAIN.postDelayed(FLUSH, WAIT_MS); } // what still waits
        }
        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
        @Override public void onActivityDestroyed(Activity a) {
            Activity g = game == null ? null : game.get();
            if (g == a) game = null;
            if (pad != null && pad.get() == a) pad = null;
        }
    };

    /** A screen of ours is visible (a game included). */
    static boolean visible() { return started > 0; }

    /**
     * Our game screen while it runs, else the controller screen while it holds a seat in a TV's game (its own
     * 5-minute wait included): what a notification brings back instead of opening something over it. Null: none.
     */
    static Activity game() {
        Activity g = game == null ? null : game.get();
        if (Ui.alive(g)) return g;
        PadActivity p = pad == null ? null : pad.get();
        return !Ui.alive(p) || !p.inSeat() ? null : p;
    }

    /** The controller screen took a seat: Join buttons go from what is up, as for a game screen. Main thread. */
    static void gameUp() { MAIN.post(Notify::withoutJoin); }

    // ---- what waits -------------------------------------------------------------------------------------------

    private static final Set<String> notified = new LinkedHashSet<>(); // hangout message ids already posted
    private static final Runnable FLUSH = Notify::flush;

    /** Something went on the hangout's waiting list (main thread): a notification follows a moment later, if it
     *  still waits then and no screen of ours is up (a screen change or a dialog doesn't make one). */
    static void waiting(Context c) {
        if (c == null || Device.tv(c)) return;
        app = c.getApplicationContext();
        MAIN.removeCallbacks(FLUSH);
        MAIN.postDelayed(FLUSH, WAIT_MS);
    }

    private static void flush() {
        Context c = app;
        if (c == null || visible()) return;
        long now = System.currentTimeMillis();
        for (Object[] w : Hangout.waitingNow()) {
            if (now - (Long) w[3] > 15 * 60_000L) continue; // (the screens drop these too)
            JSONObject m = (JSONObject) w[2];
            if (!notified.add(m.optString("id"))) continue;
            try { post(c, (String) w[0], (String) w[1], m); } catch (Exception e) { DebugLog.add(c, DebugLog.EVENT, "Notification failed: " + e.getClass().getSimpleName()); }
        }
        while (notified.size() > 200) { Iterator<String> it = notified.iterator(); it.next(); it.remove(); }
    }

    /** A screen took a waiting item (its corner card shows it): its notification goes. */
    static void taken(Context c, String type, String from, JSONObject m) {
        if (c == null || Device.tv(c)) return;
        String tag = tag(type, from, m);
        if (tag != null) cancel(c, tag, idOf(type));
    }

    /** The host ended that game: an invite to it goes. */
    static void gameOver(Context c, String host, int romId) {
        if (c == null || Device.tv(c) || host == null) return;
        cancel(c, "inv:" + low(host) + ":" + romId, ID_INVITE);
    }

    private static void post(Context c, String type, String from, JSONObject m) { post(c, type, from, m, false); }

    /** again: the same notification once more (its buttons changed), without a sound. */
    private static void post(Context c, String type, String from, JSONObject m, boolean again) {
        String who = from == null || from.isEmpty() ? "Someone" : Hangout.shown(from);
        String tag = tag(type, from, m);
        if (tag == null) return;
        boolean join = game() == null; // with a game running, a tap only brings it back (see NotifyOpen)
        Notification.Builder b;
        switch (type) {
            case "msg":
                message(c, from, m, null, again);
                return;
            case "invite": {
                int rom = m.optInt("rom_id");
                String game = m.optString("rom_name");
                b = builder(c, CH_INVITE, false, "Game invite");
                b.setContentTitle(m.optBoolean("auto") ? who + " let you in" : who + " invites you")
                        .setContentText(PlayingWatch.gameLine(rom, game.isEmpty() ? "a game" : game, m.optString("platform")))
                        .setCategory(Notification.CATEGORY_SOCIAL);
                if (Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(30 * 60_000L); // a game invite is old news by then
                b.setContentIntent(open(c, "invite", tag, ID_INVITE, from, "", m, null));
                if (join) b.addAction(button(c, "Join", open(c, "invite", tag, ID_INVITE, from, "", m, "join")));
                offers.put(tag, new Object[]{type, from, m});
                break;
            }
            case "party-invite": {
                String host = m.optString("host", from);
                b = builder(c, CH_INVITE, false, "Party invite");
                b.setContentTitle(who + " invites you")
                        .setContentText(host.equalsIgnoreCase(from) ? "to a party \u00b7 talk, pick a game, play together" : "to " + host + "\u2019s party")
                        .setCategory(Notification.CATEGORY_SOCIAL);
                b.setContentIntent(open(c, "party-invite", tag, ID_INVITE, from, m.optString("pid"), m, null));
                if (join) b.addAction(button(c, "Join the party", open(c, "party-invite", tag, ID_INVITE, from, m.optString("pid"), m, "join")));
                offers.put(tag, new Object[]{type, from, m});
                break;
            }
            case "answer": {
                if (m.optBoolean("ok")) return; // a yes: the auto invite that follows is the news
                b = builder(c, CH_INVITE, false, "Game invite");
                b.setContentTitle(who + " " + m.optString("text", "can't let you in right now")).setCategory(Notification.CATEGORY_SOCIAL);
                b.setContentIntent(open(c, "answer", tag, ID_INVITE, from, "", m, null));
                break;
            }
            default:
                return;
        }
        if (again) b.setOnlyAlertOnce(true);
        show(c, tag, idOf(type), b);
    }

    /**
     * A person's conversation as a notification: its last lines from the chat history and a Reply typed right in it.
     * m: the newest message (null after a reply); note: a line under it instead of the conversation ("Not sent ...");
     * quiet: an update of the one that is up (after a reply), no sound.
     */
    static void message(Context c, String from, JSONObject m, String note, boolean quiet) {
        if (c == null || Device.tv(c) || from == null || from.isEmpty()) return;
        String tag = "msg:" + low(from), key = ChatLog.personKey(from);
        String text = m == null ? "" : m.optString("text");
        Notification.Builder b = builder(c, CH_MSG, false, "New message");
        // (a friend on another server is "name@their server" inside the app: people are shown the name, and the mark)
        final String who = Hangout.shown(from), named = who.equals(from) ? who : who + "  ·  " + FriendBook.OTHER;
        b.setContentTitle(named).setCategory(Notification.CATEGORY_MESSAGE);
        if (note != null) b.setContentText(note).setStyle(new Notification.BigTextStyle().bigText(note));
        else b.setStyle(conversation(c, key, null, from, text)).setContentText(Messages.shown(text));
        int n = ChatStore.unread(c, key);
        if (n > 1 && note == null && !quiet) b.setNumber(n);
        b.setContentIntent(open(c, "msg", tag, ID_MSG, from, "", m, null));
        b.addAction(reply(c, "msg", tag, ID_MSG, from, "", "Reply to " + who));
        if (quiet) b.setOnlyAlertOnce(true);
        show(c, tag, ID_MSG, b);
    }

    // ---- the party -------------------------------------------------------------------------------------------

    /** A party line while no screen of ours shows it (Party.shout). Lines someone wrote alert; the party's own news
     *  ("Jo joined the party") updates the same notification quietly. */
    static void partyLine(Context c, String pid, String host, String from, String text) {
        if (c == null || Device.tv(c) || pid == null || visible()) return;
        party(c, pid, host, from, text, null, from == null || from.isEmpty());
    }

    /** The party's conversation as a notification, with a line typed right in it. note: instead of the conversation
     *  ("The party is over"); quiet: no sound (news, or an update after our own line). */
    static void party(Context c, String pid, String host, String from, String text, String note, boolean quiet) {
        if (c == null || Device.tv(c) || pid == null) return;
        boolean news = from == null || from.isEmpty();
        String tag = "party:" + pid, title = (host == null || host.isEmpty() ? "The" : host + "\u2019s") + " party";
        Notification.Builder b = builder(c, CH_NEWS, quiet, "Party chat");
        b.setContentTitle(title).setCategory(Notification.CATEGORY_MESSAGE);
        if (note != null) b.setContentText(note).setStyle(new Notification.BigTextStyle().bigText(note));
        else b.setStyle(conversation(c, ChatLog.partyKey(pid), title, news ? "Party" : from, text))
                .setContentText(news ? text : from + ": " + text);
        if (quiet) b.setOnlyAlertOnce(true);
        b.setContentIntent(open(c, "party", tag, ID_PARTY, from, pid, null, null));
        if (note == null && Party.in() && pid.equals(Party.id)) b.addAction(reply(c, "party", tag, ID_PARTY, host, pid, "Write to the party"));
        show(c, tag, ID_PARTY, b);
    }

    /** "Sam started Mario Kart" while this phone isn't in the party's game and no screen of ours is up. */
    static void partyGame(Context c, String pid, String started) {
        if (c == null || Device.tv(c) || pid == null) return;
        if (visible()) return; // a screen of ours offers it (the corner card, the party screen)
        partyGame(c, pid, started, false);
    }

    private static void partyGame(Context c, String pid, String started, boolean again) {
        String tag = "pgame:" + pid;
        Notification.Builder b = builder(c, CH_INVITE, false, "Party game");
        b.setContentTitle(started).setContentText("Open the party to join").setCategory(Notification.CATEGORY_SOCIAL);
        b.setContentIntent(open(c, "pgame", tag, ID_PGAME, "", pid, null, null));
        if (game() == null) b.addAction(button(c, "Join", open(c, "pgame", tag, ID_PGAME, "", pid, null, "join")));
        if (again) b.setOnlyAlertOnce(true);
        offers.put(tag, new Object[]{"pgame", pid, started});
        show(c, tag, ID_PGAME, b);
    }

    // ---- "can I join?" while the game waits for its player ---------------------------------------------------

    /**
     * Someone asks to join our game while the phone's player stepped away from it (the game's 5-minute wait):
     * Allow (the game comes forward and lets them in, as the menu's "Let them in": a closed game saves and opens to
     * others) or Not now (they hear "can't let you in right now"). Its own channel, made the first time one is needed.
     * False: Android won't show it (the app's notifications are off, or this channel is), so nobody is asked: the
     * caller tells the asker, who would otherwise wait for an answer that never comes.
     */
    static boolean askToJoin(Context c, String name, String game, boolean open, boolean dropsRoom) {
        if (c == null || Device.tv(c) || name == null || name.isEmpty()) return false;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = nm(c);
            if (nm != null && nm.getNotificationChannel(CH_ASK) == null)
                nm.createNotificationChannel(new NotificationChannel(CH_ASK, "Asks to join your game", NotificationManager.IMPORTANCE_HIGH));
        }
        if (!shows(c, CH_ASK)) return false;
        String tag = askTag(name), g = game == null || game.isEmpty() ? "your game" : game;
        Notification.Builder b = builder(c, CH_ASK, false, "Ask to join");
        b.setContentTitle(name + " asks to join " + g)
                .setContentText(open ? "Allow lets them in." : dropsRoom
                        ? "Allow saves the game and opens it to others (phones playing from its code scan it again), then lets them in."
                        : "Allow saves the game and opens it to others, then lets them in.")
                .setCategory(Notification.CATEGORY_SOCIAL);
        b.setContentIntent(open(c, "ask", tag, ID_ASK, name, "", null, null)); // (back to the game: its menu asks)
        b.addAction(button(c, "Allow", open(c, "ask", tag, ID_ASK, name, "", null, "allow")));
        Intent no = new Intent(c, NotifyReceiver.class)
                .setAction("notnow:" + tag)
                .putExtra(NotifyOpen.EXTRA_KIND, "ask")
                .putExtra(NotifyOpen.EXTRA_TAG, tag)
                .putExtra(NotifyOpen.EXTRA_NID, ID_ASK)
                .putExtra(NotifyOpen.EXTRA_FROM, name)
                .putExtra(EXTRA_WHO, whoNow(c));
        int pf = PendingIntent.FLAG_IMMUTABLE;
        b.addAction(button(c, "Not now", PendingIntent.getBroadcast(c, ("notnow|" + tag).hashCode(), no, pf | PendingIntent.FLAG_UPDATE_CURRENT)));
        show(c, tag, ID_ASK, b);
        return true;
    }

    /**
     * Android shows this channel's notifications: the app's are on (Android 13+: the permission was given) and, from
     * Android 8, the channel isn't switched off. When Android can't say, true.
     */
    static boolean shows(Context c, String channel) {
        NotificationManager nm = nm(c);
        if (nm == null) return false;
        try {
            if (!nm.areNotificationsEnabled()) return false;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = nm.getNotificationChannel(channel);
                if (ch != null && ch.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
            }
        } catch (Exception ignored) { }
        return true;
    }

    /** That ask was answered (here, in the game's menu, or the game ended): its notification goes. */
    static void askDone(Context c, String name) {
        if (c == null || Device.tv(c) || name == null) return;
        cancel(c, askTag(name), ID_ASK);
    }

    static String askTag(String name) { return "ask:" + low(name); }

    // ---- buttons ---------------------------------------------------------------------------------------------

    /** Notifications with a Join button, by tag: {type, from, message} or {"pgame", pid, line}. Main thread. */
    private static final java.util.Map<String, Object[]> offers = new java.util.HashMap<>();

    /** A game came up: the Join buttons go from what is up (two games at once can't be), quietly. Main thread. */
    private static void withoutJoin() {
        Context c = app;
        NotificationManager nm = c == null ? null : nm(c);
        if (nm == null) return;
        try {
            for (StatusBarNotification s : nm.getActiveNotifications()) {
                Object[] o = s.getTag() == null ? null : offers.get(s.getTag());
                if (o == null) continue;
                if ("pgame".equals(o[0])) partyGame(c, (String) o[1], (String) o[2], true);
                else post(c, (String) o[0], (String) o[1], (JSONObject) o[2], true);
            }
        } catch (Exception ignored) { }
        offers.keySet().retainAll(activeTags(nm));
    }

    private static Set<String> activeTags(NotificationManager nm) {
        Set<String> out = new java.util.HashSet<>();
        try { for (StatusBarNotification s : nm.getActiveNotifications()) if (s.getTag() != null) out.add(s.getTag()); } catch (Exception ignored) { }
        return out;
    }

    private static Notification.Action button(Context c, String label, PendingIntent pi) {
        return new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(c, R.drawable.ic_stat_arcade), label, pi).build();
    }

    /** A Reply typed in the notification itself: it goes to NotifyReceiver (a broadcast: nothing opens). */
    private static Notification.Action reply(Context c, String kind, String tag, int nid, String name, String pid, String label) {
        Intent i = new Intent(c, NotifyReceiver.class)
                .setAction("reply:" + tag)
                .putExtra(NotifyOpen.EXTRA_KIND, kind)
                .putExtra(NotifyOpen.EXTRA_TAG, tag)
                .putExtra(NotifyOpen.EXTRA_NID, nid)
                .putExtra(NotifyOpen.EXTRA_FROM, name == null ? "" : name)
                .putExtra(NotifyOpen.EXTRA_PID, pid == null ? "" : pid)
                .putExtra(EXTRA_WHO, whoNow(c));
        // the typed words are added to this intent by Android: it must be changeable (Android 12+ asks to say so)
        int pf = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        PendingIntent pi = PendingIntent.getBroadcast(c, ("reply|" + tag).hashCode(), i, pf | PendingIntent.FLAG_UPDATE_CURRENT);
        android.app.RemoteInput in = new android.app.RemoteInput.Builder(NotifyReceiver.KEY).setLabel(label).build();
        return new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(c, R.drawable.ic_stat_arcade), label, pi)
                .addRemoteInput(in).setAllowGeneratedReplies(true).build();
    }

    /** The party's game can't be joined from a notification any more (joined, ended, offered on a screen). */
    static void partyGameGone(Context c) {
        if (c == null || Device.tv(c)) return;
        cancelIds(c, ID_PGAME);
    }

    /** That party is over for this phone: its notifications go. */
    static void partyOver(Context c, String pid) {
        if (c == null || Device.tv(c) || pid == null) return;
        cancel(c, "party:" + pid, ID_PARTY);
        cancel(c, "pgame:" + pid, ID_PGAME);
    }

    /** An invite to a party that ended before we came in, on by's word (a phone: its notification goes). Its tag
     *  names the party's host, so only the host's word ends it (rule 11), as for the inbox (TogetherData.endsWith). */
    static void inviteOver(Context c, String pid, String by) {
        if (c == null || Device.tv(c) || pid == null || by == null || by.isEmpty()) return;
        cancel(c, partyTag(by, pid), ID_INVITE);
    }

    /** A party invite's notification: one per party, under its host's name ("pinv:sam:<pid>"). */
    static String partyTag(String host, String pid) { return "pinv:" + low(host) + ":" + pid; }

    /** The party ended by itself (the host ended it, its connection was lost, or it took us out) while no screen of ours
     *  is up: one quiet line says so. False: not posted (a TV, or a screen is up), the caller's toast says it. */
    static boolean partyEnded(Context c, String pid, String host, String why) {
        if (c == null || Device.tv(c) || pid == null || visible()) return false;
        String tag = "pend:" + pid;
        Notification.Builder b = builder(c, CH_NEWS, true, "Party news");
        b.setContentTitle(why).setContentText((host == null || host.isEmpty() ? "The" : host + "’s") + " party")
                .setCategory(Notification.CATEGORY_SOCIAL);
        b.setContentIntent(open(c, "pend", tag, ID_PARTY, "", pid, null, null));
        show(c, tag, ID_PARTY, b);
        return true;
    }

    // ---- who it was for --------------------------------------------------------------------------------------

    /** The person or server changed: everything of ours goes (PartyService's own one stays). */
    static void clearAll(Context c) {
        if (c == null || Device.tv(c)) return;
        cancelIds(c, ID_MSG, ID_INVITE, ID_PARTY, ID_PGAME, ID_ASK);
    }

    /** At the process's start (a profile switch restarts it): what was posted for someone else goes. */
    static void clearOthers(Context c) {
        if (c == null || Device.tv(c)) return;
        String now = whoNow(c);
        NotificationManager nm = nm(c);
        if (nm == null) return;
        try {
            for (StatusBarNotification s : nm.getActiveNotifications()) {
                if (!ours(s.getId())) continue;
                Bundle x = s.getNotification().extras;
                String w = x == null ? null : x.getString(EXTRA_WHO);
                if (!now.equals(w == null ? "" : w)) nm.cancel(s.getTag(), s.getId());
            }
        } catch (Exception ignored) { }
    }

    /** That notification's intent was made for the person signed in now. */
    static boolean isFor(Context c, Intent i) {
        String w = i == null ? null : i.getStringExtra(EXTRA_WHO);
        return whoNow(c).equals(w == null ? "" : w);
    }

    private static String whoNow(Context c) {
        String w = ChatStore.who(c);
        return w == null ? "" : w;
    }

    // ---- Android 13+: may we show them? ----------------------------------------------------------------------

    /** The request code of that question (the app's others: MineControl's 41 and 42, QrScanner 44, Pairing 45, LocalMedia 46). */
    static final int ASK = 43;

    /** Asked once in total, on hand-held devices (entering a party; later the chat screen's first opening). */
    static void ask(Activity a) {
        if (Build.VERSION.SDK_INT < 33 || Device.tv(a)) return;
        String perm = "android.permission.POST_NOTIFICATIONS";
        if (a.checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        android.content.SharedPreferences p = a.getSharedPreferences(Prefs.PARTY, Context.MODE_PRIVATE); // (the name it always had)
        if (p.getBoolean("askedNotify", false)) return;
        p.edit().putBoolean("askedNotify", true).apply();
        a.requestPermissions(new String[]{perm}, ASK);
    }

    // ---- building ------------------------------------------------------------------------------------------

    /** "msg:sam", "inv:sam:123", "pinv:sam:<pid>", "ans:sam"; null for kinds that never make a notification. */
    static String tag(String type, String from, JSONObject m) {
        if (type == null) return null;
        switch (type) {
            case "msg": return "msg:" + low(from);
            case "invite": return "inv:" + low(from) + ":" + (m == null ? 0 : m.optInt("rom_id")); // (its host is its sender)
            case "party-invite": { // (its host: the one the invite names, else its sender, as the inbox reads it)
                String host = m == null ? "" : m.optString("host");
                return partyTag(host.isEmpty() ? from : host, m == null ? "" : m.optString("pid"));
            }
            case "answer": return "ans:" + low(from);
            default: return null;
        }
    }

    private static int idOf(String type) { return "msg".equals(type) ? ID_MSG : ID_INVITE; }

    private static boolean ours(int id) { return id == ID_MSG || id == ID_INVITE || id == ID_PARTY || id == ID_PGAME || id == ID_ASK; }

    private static String low(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT); }

    private static NotificationManager nm(Context c) {
        return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    private static void channels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = nm(c);
        if (nm == null) return;
        if (nm.getNotificationChannel(CH_MSG) == null) nm.createNotificationChannel(new NotificationChannel(CH_MSG, "Messages", NotificationManager.IMPORTANCE_HIGH));
        if (nm.getNotificationChannel(CH_INVITE) == null) nm.createNotificationChannel(new NotificationChannel(CH_INVITE, "Game invites", NotificationManager.IMPORTANCE_HIGH));
        if (nm.getNotificationChannel(CH_NEWS) == null) nm.createNotificationChannel(new NotificationChannel(CH_NEWS, "Party news and chat", NotificationManager.IMPORTANCE_DEFAULT));
    }

    /** The common parts. quiet: no sound or pop-up (a party's news). hidden: what a locked screen shows instead. */
    @SuppressWarnings("deprecation")
    static Notification.Builder builder(Context c, String channel, boolean quiet, String hidden) {
        channels(c);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, channel) : new Notification.Builder(c);
        Notification.Builder pub = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, channel) : new Notification.Builder(c);
        pub.setSmallIcon(R.drawable.ic_stat_arcade).setColor(Look.P1).setContentTitle(hidden).setContentText("Yosemite Arcade");
        b.setSmallIcon(R.drawable.ic_stat_arcade).setColor(Look.P1).setAutoCancel(true).setShowWhen(true)
                .setWhen(System.currentTimeMillis()).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(pub.build());
        if (Build.VERSION.SDK_INT < 26) { // no channels: the old way to a pop-up with sound
            if (quiet) b.setPriority(Notification.PRIORITY_LOW).setDefaults(0);
            else b.setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
        } else if (quiet) {
            b.setGroup("quiet").setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY); // (a group's member makes no sound)
        }
        Bundle x = new Bundle();
        x.putString(EXTRA_WHO, whoNow(c));
        b.addExtras(x);
        return b;
    }

    /** The conversation's last lines from the chat history (newest last); the one line when the history has none. */
    @SuppressWarnings("deprecation")
    static Notification.MessagingStyle conversation(Context c, String key, String title, String from, String text) {
        Notification.MessagingStyle st = new Notification.MessagingStyle("You");
        if (title != null) {
            st.setConversationTitle(title);
            if (Build.VERSION.SDK_INT >= 28) st.setGroupConversation(true);
        }
        List<ChatLog.Line> ls = ChatStore.lines(c, key, 6);
        if (ls.isEmpty()) st.addMessage(text, System.currentTimeMillis(), Hangout.shown(from));
        for (ChatLog.Line l : ls) st.addMessage(l.text, l.at, l.mine ? null : l.from.isEmpty() ? "Party" : Hangout.shown(l.from));
        return st;
    }

    /** A tap (or a button: act) opens NotifyOpen with what it needs, and who it was for. */
    static PendingIntent open(Context c, String kind, String tag, int nid, String from, String pid, JSONObject m, String act) {
        Intent i = new Intent(c, NotifyOpen.class)
                .setAction("open:" + tag + (act == null ? "" : ":" + act)) // one per tag and button: extras aren't merged
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(NotifyOpen.EXTRA_KIND, kind)
                .putExtra(NotifyOpen.EXTRA_TAG, tag)
                .putExtra(NotifyOpen.EXTRA_NID, nid)
                .putExtra(NotifyOpen.EXTRA_FROM, from == null ? "" : from)
                .putExtra(NotifyOpen.EXTRA_PID, pid == null ? "" : pid)
                .putExtra(NotifyOpen.EXTRA_ACT, act == null ? "" : act)
                .putExtra(EXTRA_WHO, whoNow(c));
        if (m != null) i.putExtra(NotifyOpen.EXTRA_M, m.toString());
        int pf = PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(c, (tag + "|" + act).hashCode(), i, pf | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void show(Context c, String tag, int id, Notification.Builder b) {
        NotificationManager nm = nm(c);
        if (nm == null) return;
        try { nm.notify(tag, id, b.build()); } catch (Exception e) { DebugLog.add(c, DebugLog.EVENT, "Notification failed: " + e.getClass().getSimpleName()); }
    }

    static void cancel(Context c, String tag, int id) {
        NotificationManager nm = nm(c);
        if (nm != null && tag != null) try { nm.cancel(tag, id); } catch (Exception ignored) { }
    }

    private static void cancelIds(Context c, int... ids) {
        NotificationManager nm = nm(c);
        if (nm == null) return;
        try {
            for (StatusBarNotification s : nm.getActiveNotifications()) {
                for (int id : ids) if (s.getId() == id) nm.cancel(s.getTag(), s.getId());
            }
        } catch (Exception ignored) { }
    }

    /** An inbox entry for Play together, as the corner card records it (PlayingWatch.hangout). */
    static TogetherData.Entry entry(String type, String from, JSONObject m) {
        TogetherData.Entry e = new TogetherData.Entry();
        String who = from == null || from.isEmpty() ? "Someone" : Hangout.shown(from);
        e.from = who;
        switch (type) {
            case "msg":
                e.kind = "msg";
                e.text = m.optString("text");
                return e;
            case "invite":
                e.kind = "invite";
                e.game = m.optString("rom_name");
                e.romId = m.optInt("rom_id");
                e.platform = m.optString("platform");
                e.container = m.optString("container");
                e.host = from; // (a game invite's host is its sender, Kinds)
                return e;
            case "party-invite":
                e.kind = "party";
                e.pid = m.optString("pid");
                e.host = m.optString("host", from);
                return e;
            case "friend-invite": // from a friend on another server: the game's invite link (FriendKinds)
                e.kind = "friend-invite";
                e.game = m.optString("rom_name");
                e.platform = m.optString("platform");
                e.link = m.optString("link");
                e.host = from;
                return e;
            default:
                return null;
        }
    }
}
