package com.yosemite.arcade;

import android.app.Activity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Sending a message or a game invite to chosen people on the server. Two ways, picked per person:
 *   - their Arcade TV is open: straight to it through the hangout (Hangout), for everyone;
 *   - otherwise, when the signed-in user is an administrator and RomM has notifications (5.5+): a RomM
 *     notification, which they see in RomM, on any notification channel they set up there (phone, e-mail, Discord)
 *     and as a card the next time their Arcade TV opens. RomM lets only administrators notify other people.
 */
final class Messages {

    private Messages() { }

    /** A running game people are invited to. */
    static final class Invite {
        int romId;
        String game, platform, container;
    }

    private static final String[] READY = {
            "Want to play?", "I'm on. Join me!", "Be there in 10 minutes", "One more round?", "Good game!", "Write your own…"};

    /** Who can be written to: {name, RomM user id or null, true when their Arcade TV is open}. Blocking. */
    private static List<Object[]> people(String base) {
        List<Object[]> out = new ArrayList<>();
        for (String n : Hangout.names()) out.add(new Object[]{n, null, true});
        if (Presence.canSend(base)) {
            for (String[] u : Presence.users(base)) {
                Object[] same = null;
                for (Object[] o : out) if (((String) o[0]).equalsIgnoreCase(u[1])) same = o;
                if (same != null) same[1] = u[0];
                else out.add(new Object[]{u[1], u[0], false});
            }
        }
        return out;
    }

    /** True when there is anyone to write to right now (not blocking: the hangout, or an administrator's RomM). */
    static boolean canWrite(String base) {
        return !Hangout.names().isEmpty() || Presence.canSend(base);
    }

    /** Who? then (for a message) what? then it is sent. invite null = a plain message. */
    static void compose(final Activity a, final String base, final Invite invite) {
        if (base == null) return;
        Library.WORK.execute(() -> {
            final List<Object[]> users = people(base);
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (users.isEmpty()) {
                    Toast.makeText(a.getApplicationContext(), "Nobody else has Arcade TV open on your server right now.", Toast.LENGTH_LONG).show();
                    return;
                }
                final String[] names = new String[users.size()];
                final boolean[] on = new boolean[users.size()];
                for (int i = 0; i < names.length; i++) {
                    Object[] u = users.get(i);
                    names[i] = u[0] + ((Boolean) u[2] ? "   ·  on Arcade TV now" : "");
                }
                android.app.AlertDialog dlg = Ui.dialog(a, invite == null ? "Message who?" : "Invite who to " + invite.game + "?")
                        .setMultiChoiceItems(names, on, (d, w, checked) -> on[w] = checked)
                        .setPositiveButton(invite == null ? "Next" : "Send invite", (d, w) -> {
                            List<Object[]> to = new ArrayList<>();
                            for (int i = 0; i < on.length; i++) if (on[i]) to.add(users.get(i));
                            if (to.isEmpty()) { Toast.makeText(a.getApplicationContext(), "Nobody picked.", Toast.LENGTH_SHORT).show(); return; }
                            if (invite != null) sendInvite(a, base, to, invite);
                            else pickText(a, "Say what?", t -> send(a, base, to, t, null, null, null, null));
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
                // Down from the names goes to Next / Send (it went to Cancel, the nearer button)
                if (dlg.getListView() != null) dlg.getListView().setNextFocusDownId(android.R.id.button1);
            });
        });
    }

    /** An answer to someone's message (their Arcade TV is open: the message came from it). */
    static void reply(final Activity a, final String base, final String name) { one(a, base, name, "Reply to "); }

    /** A new message to one person who is on Arcade TV now. */
    static void message(final Activity a, final String base, final String name) { one(a, base, name, "Message to "); }

    private static void one(final Activity a, final String base, final String name, String how) {
        if (a.isFinishing() || name == null || name.isEmpty()) return;
        final List<Object[]> to = new ArrayList<>();
        to.add(new Object[]{name, null, true});
        pickText(a, how + name, t -> send(a, base, to, t, null, null, null, null));
    }

    interface Text { void picked(String text); }

    /** A ready phrase, or your own words. */
    static void pickText(final Activity a, String title, final Text out) {
        Ui.dialog(a, title)
                .setItems(READY, (d, w) -> {
                    if (w < READY.length - 1) { out.picked(READY[w]); return; }
                    write(a, out);
                })
                .show();
    }

    /** Your own words. */
    static void write(final Activity a, final Text out) {
        final EditText in = Ui.input(a, "Your message", "");
        LinearLayout box = Ui.dialogBox(a);
        box.addView(in);
        Ui.dialog(a, "Your message").setView(box)
                .setPositiveButton("Send", (d2, w2) -> {
                    String t = in.getText().toString().trim();
                    if (!t.isEmpty()) out.picked(t.length() > 200 ? t.substring(0, 200) : t);
                })
                .setNegativeButton("Cancel", null).show();
        in.requestFocus();
    }

    private static void sendInvite(Activity a, String base, List<Object[]> to, Invite v) {
        try {
            String me = Presence.me(base); // cached by now
            JSONObject inv = new JSONObject();
            inv.put("type", "invite");
            inv.put("rom_id", v.romId);
            inv.put("rom_name", v.game);
            inv.put("platform", v.platform);
            inv.put("container", v.container);
            inv.put("host", me);
            JSONObject data = new JSONObject().put("arcade_tv", inv);
            send(a, base, to, (me.isEmpty() ? "You're invited" : me + " invites you") + " to play " + v.game,
                    "Open Arcade TV or RomM to join the game.", "/rom/" + v.romId, data, inv);
        } catch (Exception ignored) { }
    }

    /** "Sam needs a newer Arcade TV (0.24.0 or later) to get messages." */
    static String needsUpdate(List<String> who) {
        return android.text.TextUtils.join(", ", who) + (who.size() == 1 ? " needs" : " need")
                + " a newer Arcade TV (" + Hangout.PRIVATE_SINCE + " or later) to get messages.";
    }

    /** Hangout first (their TV is open), else a RomM notification (administrators only). hangout null: a message. */
    private static void send(final Activity a, final String base, final List<Object[]> to, final String title,
                             final String body, final String link, final JSONObject data, final JSONObject hangout) {
        Library.WORK.execute(() -> {
            List<String> direct = new ArrayList<>(), names = new ArrayList<>(), missed = new ArrayList<>(), old = new ArrayList<>();
            List<Integer> notify = new ArrayList<>();
            for (Object[] u : to) {
                String n = (String) u[0];
                names.add(n);
                if (Hangout.online(n) && Hangout.tooOld(n)) old.add(n); // their Arcade TV can't receive it
                else if (Hangout.online(n)) direct.add(n);
                else if (u[1] != null) { try { notify.add(Integer.parseInt((String) u[1])); } catch (Exception ignored) { } }
                else missed.add(n);
            }
            boolean ok = true;
            if (!direct.isEmpty()) {
                try {
                    ok = Hangout.send(hangout != null ? "invite" : "msg", hangout != null ? hangout : new JSONObject().put("text", title), direct);
                } catch (Exception e) { ok = false; }
            }
            int code = notify.isEmpty() ? 200 : Presence.send(base, notify, title, body, link, data);
            names.removeAll(old);
            final String say = !old.isEmpty() ? needsUpdate(old) + (direct.isEmpty() && notify.isEmpty() ? "" : " Sent to the others.")
                    : !ok || code < 200 || code >= 300
                    ? (code == 403 ? "RomM only lets an administrator message people whose Arcade TV is closed." : "That didn't go through. Try again.")
                    : missed.isEmpty() ? "Sent to " + android.text.TextUtils.join(", ", names)
                    : android.text.TextUtils.join(", ", missed) + " closed Arcade TV. Sent to the others.";
            a.runOnUiThread(() -> Toast.makeText(a.getApplicationContext(), say, Toast.LENGTH_LONG).show());
        });
    }
}
