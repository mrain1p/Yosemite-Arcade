package com.yosemite.arcade;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Phones as controllers for an in-browser game: the same phone page and touch pads as for streams (PhoneHub,
 * on the TV's Wi-Fi). Here the game runs on this TV, so a phone becomes one of its controllers
 * (PadBridge.addPhone) and the game sees one more gamepad. Friends elsewhere can't join this way: there is no
 * stream to join.
 */
final class PagePhones {

    /** What the RomM web screen tells us. All called on the main thread. */
    interface Host {
        /** The player page's address right now ("" when no game is on screen). */
        String gameUrl();
        void notice(String text);
        /** A phone took a seat or left it (also every phone let go by restart()): an open menu shows who's here now. */
        void playersChanged();
    }

    private final Activity activity;
    private final PadBridge pads;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** This game's side of the app-wide phone page (Phones), while attached. */
    private PhoneHub.Host hubHost;
    private volatile String game = "", slug = "", console = "";

    PagePhones(Activity activity, PadBridge pads, Host host) {
        this.activity = activity;
        this.pads = pads;
        this.host = host;
    }

    /**
     * Seats the app's phones in the game on screen (once; phones already waiting get their seats now) and returns
     * the phone page's address for its QR, or null without a network.
     */
    String start() {
        if (hubHost != null) return Phones.url();
        final String page = host.gameUrl();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("/rom/(\\d+)").matcher(page);
        final int rom = m.find() ? Integer.parseInt(m.group(1)) : 0;
        final String origin = Romm.origin(page);
        game = "Game"; slug = ""; console = "";
        final PhoneHub.Host h = hubHost = new PhoneHub.Host() {
            @Override public String gameName() { return game; }
            @Override public String consoleSlug() { return slug; }
            @Override public String consoleName() { return console; }
            @Override public String invite(String permission) { return null; } // the game runs on this TV: nothing to join from afar
            @Override public int claimSlot(String name) { return claimSlot(name, -1); }
            @Override public int claimSlot(String name, int prefer) {
                final int[] got = {-1};
                // a wait that gave up seats nobody later; a seating already under way is waited for (StreamParty's too)
                final java.util.concurrent.atomic.AtomicBoolean open = new java.util.concurrent.atomic.AtomicBoolean(true);
                final CountDownLatch done = new CountDownLatch(1);
                main.post(() -> {
                    if (!open.compareAndSet(true, false)) return;
                    try {
                        if (!host.gameUrl().isEmpty()) got[0] = pads.addPhone(name, prefer);
                        if (got[0] >= 0) {
                            host.notice(name + " joined with a phone as player " + (got[0] + 1));
                            DebugLog.add(activity, DebugLog.EVENT, "Phone player " + (got[0] + 1) + ": " + name + " (in-browser game)");
                            host.playersChanged();
                        }
                    } finally { done.countDown(); }
                });
                try {
                    if (!done.await(2, TimeUnit.SECONDS) && !open.compareAndSet(true, false)) done.await();
                } catch (InterruptedException ignored) { }
                return got[0];
            }
            @Override public void releaseSlot(int slot, String name) {
                main.post(() -> { pads.removePhone(slot); host.notice(name + "'s phone left"); host.playersChanged(); });
            }
            @Override public void input(int slot, boolean button, int index, float value) {
                main.post(() -> pads.phoneInput(slot, button, index, value));
            }
            @Override public void chat(String from, String text) { main.post(() -> host.notice(from + ":  " + text)); }
            @Override public void key(String name, boolean down) { }   // keypad / keyboard keys: streams only for now
            @Override public void mouse(int dx, int dy) { }
            @Override public void mouseButtons(int mask) { }
            // (no home(): Home does nothing here. A phone can't work this screen's game menu, and Home never reaches
            // the game either: Phones keeps button 16 for home())
        };
        String url = Phones.start(activity); // the QR is ready now; seating waits for the game's name
        new Thread(() -> { // what's playing, for the phone page's title and the console-shaped pad
            JSONObject o = rom > 0 && origin != null ? RommApi.json(origin + "/api/roms/" + rom) : null;
            if (o != null) {
                if (!RommApi.str(o, "name").isEmpty()) game = RommApi.str(o, "name");
                slug = RommApi.str(o, "platform_slug");
                console = RommApi.str(o, "platform_display_name");
            }
            // only now do the phones hear "game": what they ask then is the real name and console face (a failed
            // answer still seats them, as "Game" with the default face)
            main.post(() -> { if (hubHost == h) Phones.attach(activity, h); });
        }, "arcade-phone-info").start();
        return url;
    }

    /** "Game Boy pad": the touch pad the phones get (WHO'S HERE), or null before the game is known. */
    String padName() {
        String c = console;
        return c == null || c.isEmpty() ? null : c + " pad";
    }

    /** Player number (0-based) -> phone name, for the players line. */
    Map<Integer, String> players() {
        return hubHost == null ? Collections.<Integer, String>emptyMap() : Phones.players();
    }

    /**
     * Removes the phone players: every phone is let go and the page gets a new secret, so a phone can only come back
     * by scanning the new code. The new address, or null without a network.
     */
    String restart() {
        stop();
        Phones.stop();
        String url = start();
        host.playersChanged();
        return url;
    }

    /** The game ended (or the screen closed): the phones' players are freed; the phones wait for the next game. */
    void stop() {
        if (hubHost == null) return;
        Phones.detach(hubHost);
        hubHost = null;
        for (int s = 0; s < PadBridge.SLOTS; s++) pads.removePhone(s);
    }
}
