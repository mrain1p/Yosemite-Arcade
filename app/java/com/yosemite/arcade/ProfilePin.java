package com.yosemite.arcade;

import android.app.Activity;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.security.SecureRandom;

/**
 * A profile's own 4-digit PIN (optional, Settings › Server & sign-in): asked before Who's playing switches to that
 * person, so others on a shared TV or phone can't open their messages, saves and parties. Set, changed and turned off
 * by the person themselves (the PIN asked first). Forgot it: the person is removed from the device and signs in again
 * with their RomM password, which is the real key.
 *
 * Kept on the device as a salted, slow hash, never the digits. Five wrong ones in a row and the next waits, 30 seconds
 * and doubling, up to 15 minutes. It keeps people out of each other's profiles in the app; it is not encryption of
 * what the device keeps (SECURITY.md says so).
 */
final class ProfilePin {
    private ProfilePin() { }

    static final int DIGITS = 4;
    static final int FREE_TRIES = 5;
    private static final int ROUNDS = 20_000;
    private static final long FIRST_WAIT = 30_000, MAX_WAIT = 15 * 60_000;

    // ---- the kept PIN --------------------------------------------------------------------------------------------

    /** The digits as kept: "p1:<salt>:<hash>", a new random salt each time. */
    static String make(String digits) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return "p1:" + hex(salt) + ":" + hex(hash(digits, salt));
    }

    /** The digits are the PIN kept (make's answer); false for anything unreadable. */
    static boolean matches(String kept, String digits) {
        if (kept == null || digits == null) return false;
        String[] p = kept.split(":");
        if (p.length != 3 || !"p1".equals(p[0])) return false;
        byte[] want = unhex(p[2]), got = hash(digits, unhex(p[1]));
        return want != null && java.security.MessageDigest.isEqual(want, got);
    }

    /**
     * The same waits by the time since the device started, for as long as the app runs: the kept one is a time of
     * day, and setting the device's date forward ended every wait at once (review 2026-12-24, 4). After a restart of
     * the app only the kept one counts.
     */
    private static final java.util.Map<String, Long> UP_UNTIL = new java.util.concurrent.ConcurrentHashMap<>();

    /** What is left of a wait: the longer of the two clocks' answers, never more than the longest wait there is
     *  (a date set back can't lock a profile for days). upUntil 0: this run of the app set none. */
    static long waitLeft(long keptUntil, long now, long upUntil, long up) {
        return Math.min(MAX_WAIT, Math.max(keptUntil - now, upUntil > 0 ? upUntil - up : 0));
    }

    /** How long the next try waits after fails wrong ones in a row: none for the first five, then 30 s doubling to 15 min. */
    static long waitAfter(int fails) {
        if (fails < FREE_TRIES) return 0;
        int n = Math.min(fails - FREE_TRIES, 10);
        return Math.min(MAX_WAIT, FIRST_WAIT << n);
    }

    private static byte[] hash(String digits, byte[] salt) {
        try {
            javax.crypto.SecretKeyFactory f = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
            return f.generateSecret(new javax.crypto.spec.PBEKeySpec(digits.toCharArray(), salt == null ? new byte[0] : salt, ROUNDS, 256)).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException("no PBKDF2 here", e);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format(java.util.Locale.ROOT, "%02x", x & 0xFF));
        return s.toString();
    }

    private static byte[] unhex(String s) {
        if (s == null || s.length() % 2 != 0) return null;
        byte[] b = new byte[s.length() / 2];
        try { for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16); }
        catch (NumberFormatException e) { return null; }
        return b;
    }

    // ---- asking --------------------------------------------------------------------------------------------------

    /** Before switching to p: no PIN, then runs now; else asks for it, then runs. Main thread. */
    static void ask(final Activity a, final Profiles.Profile p, final Runnable then) {
        if (p.pin == null) { then.run(); return; }
        pad(a, "Enter " + p.name + "'s PIN", null, true, p, (pad, digits) -> {
            Profiles.Profile now = Profiles.byId(a, p.id);
            if (now == null || now.pin == null) { pad.close(); then.run(); return; }
            Long upUntil = UP_UNTIL.get(p.id);
            long wait = waitLeft(now.pinUntil, System.currentTimeMillis(), upUntil == null ? 0 : upUntil, android.os.SystemClock.elapsedRealtime());
            if (wait > 0) { pad.fail(waitWords(wait)); return; }
            if (matches(now.pin, digits)) {
                UP_UNTIL.remove(p.id);
                Profiles.changePin(a, p.id, f -> { f.pinFails = 0; f.pinUntil = 0; });
                pad.close();
                then.run();
                return;
            }
            final int fails = now.pinFails + 1;
            final long next = waitAfter(fails);
            if (next > 0) UP_UNTIL.put(p.id, android.os.SystemClock.elapsedRealtime() + next);
            Profiles.changePin(a, p.id, f -> { f.pinFails = fails; f.pinUntil = next > 0 ? System.currentTimeMillis() + next : 0; });
            DebugLog.add(a, DebugLog.EVENT, "Profile PIN: a wrong one (" + fails + " in a row)");
            int left = FREE_TRIES - fails;
            pad.fail(next > 0 ? "Wrong PIN. " + waitWords(next) : left <= 2 ? "Wrong PIN. " + left + (left == 1 ? " try" : " tries") + " before a wait." : "Wrong PIN. Try again.");
        });
    }

    private static String waitWords(long ms) {
        long s = (ms + 999) / 1000;
        return "Too many tries: wait " + (s < 60 ? s + " seconds." : ((s + 59) / 60) + (s <= 60 ? " minute." : " minutes."));
    }

    // ---- setting -------------------------------------------------------------------------------------------------

    /** Settings' PIN row for the person in use: none, a new one (typed twice); one, it is asked, then Change or Turn off. */
    static void manage(final Activity a, final Runnable changed) {
        final Profiles.Profile me = Profiles.active(a);
        if (me == null) return;
        if (me.pin == null) { choose(a, me, changed); return; }
        ask(a, me, () -> Ui.showForm(Ui.dialog(a, "Your PIN")
                .setMessage("Asked before anyone switches to you on " + Device.here(a) + ".")
                .setPositiveButton("Change PIN", (d, w) -> choose(a, me, changed))
                .setNeutralButton("Turn off", (d, w) -> {
                    Profiles.changePin(a, me.id, f -> { f.pin = null; f.pinFails = 0; f.pinUntil = 0; });
                    DebugLog.add(a, DebugLog.EVENT, "Profile PIN: turned off");
                    Toasts.show(a, "PIN off  ·  anyone can switch to you here", Toasts.OK);
                    changed.run();
                })
                .setNegativeButton("Cancel", null)));
    }

    private static void choose(final Activity a, final Profiles.Profile me, final Runnable changed) {
        pad(a, "Choose a PIN", "4 digits, asked before anyone switches to you on " + Device.here(a) + ".", false, me, (pad, first) -> {
            pad.close();
            pad(a, "Type it again", null, false, me, (again, second) -> {
                if (!second.equals(first)) { again.fail("That's not the same PIN. Try again."); return; }
                again.close();
                final String kept = make(first);
                Profiles.changePin(a, me.id, f -> { f.pin = kept; f.pinFails = 0; f.pinUntil = 0; });
                DebugLog.add(a, DebugLog.EVENT, "Profile PIN: set");
                Toasts.show(a, "PIN set  ·  asked before anyone switches to you", Toasts.OK);
                changed.run();
            });
        });
    }

    // ---- the number pad ------------------------------------------------------------------------------------------

    interface Typed { void on(Pad pad, String digits); }

    /** The open pad: its dots, its line, and the dialog. */
    static final class Pad {
        Dlg dialog;
        final StringBuilder digits = new StringBuilder();
        TextView dots, line;
        String quiet;

        void close() { if (dialog != null) dialog.dismiss(); }

        /** Wrong: the dots go empty again, the line says why in red. */
        void fail(String why) {
            digits.setLength(0);
            show();
            line.setText(why);
            line.setTextColor(Look.RED);
        }

        void show() {
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < DIGITS; i++) s.append(i < digits.length() ? '●' : '○').append(i < DIGITS - 1 ? "  " : "");
            dots.setText(s);
        }
    }

    /**
     * A PIN dialog: four dots, a 3 × 4 pad of digits (the remote's arrows or a finger) and the remote's own number
     * keys. The fourth digit hands the PIN to typed. forgot: a "Forgot PIN?" button (for p).
     */
    private static void pad(final Activity a, String title, String note, boolean forgot, final Profiles.Profile p, final Typed typed) {
        final LibraryUi ui = new LibraryUi(a);
        final Pad pad = new Pad();
        LinearLayout box = Ui.dialogBox(a);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        pad.dots = ui.text("", 34, Look.TEXT, 700);
        pad.dots.setGravity(Gravity.CENTER);
        box.addView(pad.dots, LibraryUi.wrap());
        pad.quiet = note == null ? "" : note;
        pad.line = ui.text(pad.quiet, 17, Look.MUTED, 400);
        pad.line.setGravity(Gravity.CENTER);
        pad.line.setMaxWidth(ui.px(520));
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.topMargin = ui.px(8);
        box.addView(pad.line, ll);
        pad.show();

        GridLayout grid = new GridLayout(a);
        grid.setColumnCount(3);
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫"};
        View first = null;
        for (final String k : keys) {
            View cell;
            if (k.isEmpty()) cell = new View(a);
            else {
                TextView t = ui.text(k, 30, Look.TEXT, 600);
                t.setGravity(Gravity.CENTER);
                t.setBackground(Look.control(a, ui.round(Look.RAISED, 20), 20)); // (the sheet is CARD: the keys stand up from it)
                ui.clickable(t, () -> press(pad, k, typed));
                ui.lift(t);
                cell = t;
                if (first == null) first = t;
            }
            GridLayout.LayoutParams gl = new GridLayout.LayoutParams();
            gl.width = ui.px(104);
            gl.height = ui.px(72);
            gl.setMargins(ui.px(6), ui.px(6), ui.px(6), ui.px(6));
            grid.addView(cell, gl);
        }
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gp.topMargin = ui.px(16);
        gp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(grid, gp);

        Dlg.Builder b = Ui.dialog(a, title).setView(box).setNegativeButton("Cancel", null)
                .setOnKeyListener((d, code, e) -> {
                    if (e.getAction() != KeyEvent.ACTION_UP) return code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9 || code == KeyEvent.KEYCODE_DEL;
                    if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) { press(pad, String.valueOf(code - KeyEvent.KEYCODE_0), typed); return true; }
                    if (code == KeyEvent.KEYCODE_DEL) { press(pad, "⌫", typed); return true; }
                    return false;
                });
        if (forgot) b.setNeutralButton("Forgot PIN?", (d, w) -> forgot(a, p));
        pad.dialog = Ui.showForm(b);
        final View f = first;
        if (f != null) f.post(f::requestFocus);
    }

    private static void press(Pad pad, String k, Typed typed) {
        if ("⌫".equals(k)) { if (pad.digits.length() > 0) pad.digits.setLength(pad.digits.length() - 1); }
        else if (pad.digits.length() < DIGITS) pad.digits.append(k);
        if (pad.line.getCurrentTextColor() == Look.RED && pad.digits.length() > 0) { pad.line.setText(pad.quiet); pad.line.setTextColor(Look.MUTED); }
        pad.show();
        if (pad.digits.length() == DIGITS) {
            final String d = pad.digits.toString();
            pad.dots.postDelayed(() -> typed.on(pad, d), 120); // (the fourth dot is seen filled first)
        }
    }

    /** Forgot the PIN: the person comes off this device and signs in again with their RomM password. */
    private static void forgot(final Activity a, final Profiles.Profile p) {
        Store.Server s = new Store(a).active();
        String server = s == null ? "the server" : s.displayName();
        Dlg.confirm(a, "Forgot " + p.name + "'s PIN?", "Remove " + p.name + " from " + Device.here(a) + ", then add them again with "
                        + "their " + server + " password: Who's playing › Add someone. Their games and saves on " + server + " stay as they are.",
                "Cancel", "Remove " + p.name, true, () -> {
                    Profiles.remove(a, p.id);
                    if (a instanceof ProfilesActivity) ((ProfilesActivity) a).rebuild();
                });
    }
}
