package com.yosemite.arcade;

import android.app.Activity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Sending a message or a game invite to chosen people on the server, through RomM's notifications (RomM 5.5+).
 * RomM lets only an administrator notify other users, so these screens are offered to administrators only
 * (Presence.canSend). The people who get one see it in RomM, on any notification channel they set up there
 * (phone, e-mail, ...), and as a prompt on their Arcade TV; an invite's prompt has a Join button.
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

    /** Who? then (for a message) what? then it is sent. invite null = a plain message. */
    static void compose(final Activity a, final String base, final Invite invite) {
        if (base == null) return;
        Library.WORK.execute(() -> {
            final List<String[]> users = Presence.users(base);
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (users.isEmpty()) {
                    Toast.makeText(a.getApplicationContext(), "There's nobody else on your server to send to.", Toast.LENGTH_LONG).show();
                    return;
                }
                final String[] names = new String[users.size()];
                final boolean[] on = new boolean[users.size()];
                for (int i = 0; i < names.length; i++) names[i] = users.get(i)[1];
                android.app.AlertDialog dlg = Ui.dialog(a, invite == null ? "Message who?" : "Invite who to " + invite.game + "?")
                        .setMultiChoiceItems(names, on, (d, w, checked) -> on[w] = checked)
                        .setPositiveButton(invite == null ? "Next" : "Send invite", (d, w) -> {
                            List<Integer> to = new ArrayList<>();
                            List<String> who = new ArrayList<>();
                            for (int i = 0; i < on.length; i++) if (on[i]) {
                                try { to.add(Integer.parseInt(users.get(i)[0])); who.add(names[i]); } catch (Exception ignored) { }
                            }
                            if (to.isEmpty()) { Toast.makeText(a.getApplicationContext(), "Nobody picked.", Toast.LENGTH_SHORT).show(); return; }
                            if (invite != null) sendInvite(a, base, to, who, invite);
                            else pickText(a, base, to, who);
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
                // Down from the names goes to Next / Send (it went to Cancel, the nearer button)
                if (dlg.getListView() != null) dlg.getListView().setNextFocusDownId(android.R.id.button1);
            });
        });
    }

    private static void pickText(final Activity a, final String base, final List<Integer> to, final List<String> who) {
        Ui.dialog(a, "Say what?")
                .setItems(READY, (d, w) -> {
                    if (w < READY.length - 1) { send(a, base, to, who, READY[w], null, null, null); return; }
                    final EditText in = Ui.input(a, "Your message", "");
                    LinearLayout box = Ui.dialogBox(a);
                    box.addView(in);
                    Ui.dialog(a, "Your message").setView(box)
                            .setPositiveButton("Send", (d2, w2) -> {
                                String t = in.getText().toString().trim();
                                if (!t.isEmpty()) send(a, base, to, who, t.length() > 200 ? t.substring(0, 200) : t, null, null, null);
                            })
                            .setNegativeButton("Cancel", null).show();
                    in.requestFocus();
                })
                .show();
    }

    private static void sendInvite(Activity a, String base, List<Integer> to, List<String> who, Invite v) {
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
            send(a, base, to, who, (me.isEmpty() ? "You're invited" : me + " invites you") + " to play " + v.game,
                    "Open Arcade TV or RomM to join the game.", "/rom/" + v.romId, data);
        } catch (Exception ignored) { }
    }

    private static void send(final Activity a, final String base, final List<Integer> to, final List<String> who,
                             final String title, final String body, final String link, final JSONObject data) {
        Library.WORK.execute(() -> {
            final int code = Presence.send(base, to, title, body, link, data);
            a.runOnUiThread(() -> Toast.makeText(a.getApplicationContext(),
                    code >= 200 && code < 300 ? "Sent to " + android.text.TextUtils.join(", ", who)
                            : code == 403 ? "RomM only lets an administrator message other people."
                            : "RomM didn't send that (" + code + "). Try again.", Toast.LENGTH_LONG).show());
        });
    }
}
