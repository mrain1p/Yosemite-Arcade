package com.yosemite.arcade;

import android.app.Activity;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Sending a message or a game invite to chosen people on the server. Two ways, picked per person:
 *   - their Yosemite Arcade is open: straight to it through the hangout (Hangout), for everyone;
 *   - otherwise, when the signed-in user is an administrator and RomM has notifications (5.5+): a RomM
 *     notification, which they see in RomM, on any notification channel they set up there (phone, e-mail, Discord)
 *     and as a card the next time their Yosemite Arcade opens. RomM lets only administrators notify other people.
 */
final class Messages {

    private Messages() { }

    /** A running game people are invited to. */
    static final class Invite {
        int romId;
        String game, platform, container;
    }

    /** Quick reactions: one press sends one (the message dialog, the party's quick lines). */
    static final String[] REACTIONS = {"👍", "😂", "🎉", "😮", "❤️", "GG"};

    private static final String[] READY = {
            "Want to play?", "I'm on. Join me!", "Be there in 10 minutes", "One more round?", "Good game!", "Write your own…"};

    /** Who can be written to: {name, RomM user id or null, true when their Yosemite Arcade is open}. Blocking. */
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
        Work.NET.execute(() -> {
            final List<Object[]> users = people(base);
            final boolean waits = invite == null && Device.touch(a); // a phone keeps a message for someone away (Outbox)
            // friends on other servers who are on (a phone's message also waits for one who is away), under their
            // handle "name@host": Hangout sends what is for them their own way
            final java.util.Map<String, String> friendLine = new java.util.HashMap<>();
            for (Friends.Row r : Friends.list()) {
                if (!r.online && !waits) continue;
                users.add(new Object[]{r.handle, null, r.online});
                friendLine.put(r.handle, FriendBook.OTHER + "  ·  " + (r.online ? r.line() : "Away  ·  it waits for them"));
            }
            if (waits) {
                for (String n : ChatStore.people(a)) { // people written with before, who aren't on now
                    boolean listed = false;
                    for (Object[] o : users) listed |= ((String) o[0]).equalsIgnoreCase(n);
                    if (Friends.claims(n)) continue; // (a friend on another server is listed above; one who is none any more: no way to them)
                    if (!listed && !n.equalsIgnoreCase(Hangout.me())) users.add(new Object[]{n, null, false});
                }
            }
            a.runOnUiThread(() -> {
                if (!Ui.alive(a)) return;
                if (users.isEmpty()) {
                    Toasts.show(a, "Nobody else has Yosemite Arcade open on your server right now.", Toasts.INFO, 3500);
                    return;
                }
                final String[] names = new String[users.size()];
                final CharSequence[] doing = new CharSequence[users.size()];
                final boolean[] on = new boolean[users.size()];
                for (int i = 0; i < names.length; i++) {
                    Object[] u = users.get(i);
                    names[i] = Friends.shown((String) u[0]);
                    doing[i] = friendLine.containsKey((String) u[0]) ? friendLine.get((String) u[0])
                            : (Boolean) u[2] ? PlayingWatch.doing(names[i])
                            : waits && u[1] == null ? "Away  ·  it waits for them" : "Not on Yosemite Arcade now";
                }
                Ui.dialog(a, invite == null ? "Message who?" : "Invite who to " + invite.game + "?")
                        .setPeople(names, doing, on, (d, w, checked) -> on[w] = checked)
                        .setPickedLabel((n, only) -> invite == null ? "Next" : Dlg.pickedWords("Invite", n, only))
                        .setPositiveButton(invite == null ? "Next" : "Send invite", (d, w) -> {
                            List<Object[]> to = new ArrayList<>();
                            for (int i = 0; i < on.length; i++) if (on[i]) to.add(users.get(i));
                            if (to.isEmpty()) { Toasts.show(a, "Nobody picked. Tick a name first.", Toasts.WARN); return; }
                            if (invite != null) sendInvite(a, base, to, invite);
                            else pickText(a, "Say what?", t -> send(a, base, to, t, null, null, null, null));
                        })
                        .setNegativeButton("Cancel", null)
                        .show(); // (Down from the names goes to Next / Send: the dialog does that)
            });
        });
    }

    /** An answer to someone's message (their Yosemite Arcade is open: the message came from it). */
    static void reply(final Activity a, final String base, final String name) { one(a, base, name, "Reply to "); }

    /** A new message to one person who is on Yosemite Arcade now. */
    static void message(final Activity a, final String base, final String name) { one(a, base, name, "Message to "); }

    private static void one(final Activity a, final String base, final String name, String how) {
        if (!Ui.alive(a) || name == null || name.isEmpty()) return;
        final List<Object[]> to = new ArrayList<>();
        to.add(new Object[]{name, null, true});
        pickText(a, how + Friends.shown(name), t -> send(a, base, to, t, null, null, null, null));
    }

    /** One message to several people at once (the end of a game: "Message the group"); each gets it as their own. */
    static void group(final Activity a, final String base, final List<String> names) {
        if (!Ui.alive(a) || names == null || names.isEmpty()) return;
        final List<Object[]> to = new ArrayList<>();
        for (String n : names) to.add(new Object[]{n, null, true});
        pickText(a, "Message " + PlayedWith.names(names), t -> send(a, base, to, t, null, null, null, null));
    }

    /** Straight to one person, no dialog (a reaction from the game menu). */
    static void sendTo(Activity a, String base, String name, String text) {
        if (!Ui.alive(a) || name == null || name.isEmpty() || text == null || text.isEmpty()) return;
        List<Object[]> to = new ArrayList<>();
        to.add(new Object[]{name, null, true});
        send(a, base, to, text, null, null, null, null);
    }

    interface Text { void picked(String text); }

    /** A message as a card shows it: a reaction as it is, words in quotes. */
    static String shown(String text) {
        for (String r : REACTIONS) if (r.equals(text)) return text;
        return "“" + text + "”";
    }

    /** A ready phrase, or your own words. */
    static void pickText(final Activity a, String title, final Text out) {
        final Dlg[] open = new Dlg[1];
        LinearLayout quick = new LinearLayout(a); // one press sends a reaction
        quick.setClipChildren(false);
        quick.setClipToPadding(false);
        quick.setPadding(0, Look.px(a, 6), 0, Look.px(a, 10));
        for (final String r : REACTIONS) {
            android.widget.TextView b = new android.widget.TextView(a);
            b.setText(r);
            b.setTextColor(Look.TEXT);
            b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Look.px(a, "GG".equals(r) ? 22 : 30));
            b.setGravity(android.view.Gravity.CENTER);
            b.setFocusable(true);
            b.setBackground(Look.control(a, Look.round(a, Look.RAISED, 16), 16));
            b.setContentDescription("Send " + r);
            b.setOnClickListener(v -> { if (open[0] != null) open[0].dismiss(); out.picked(r); });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, Look.px(a, 64), 1);
            if (quick.getChildCount() > 0) l.leftMargin = Look.px(a, 10);
            quick.addView(b, l);
        }
        open[0] = Ui.dialog(a, title)
                .setView(quick)
                .setViewFirst(true)
                .setItems(READY, (d, w) -> {
                    if (w < READY.length - 1) { out.picked(READY[w]); return; }
                    write(a, out);
                })
                .setFooter("Send", "Back")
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
                    if (!t.isEmpty()) out.picked(ChatLog.cut(t));
                })
                .setNegativeButton("Cancel", null).show();
        in.requestFocus();
    }

    private static void sendInvite(Activity a, String base, List<Object[]> to, Invite v) {
        String known = Presence.knownMe();
        if (known == null) { // not asked yet: RomM is asked off the main thread (a game runs), then it goes (CL-D8)
            Work.NET.execute(() -> {
                String m = Presence.me(base);
                a.runOnUiThread(() -> sendInvite(a, base, to, v, m));
            });
            return;
        }
        sendInvite(a, base, to, v, known);
    }

    private static void sendInvite(Activity a, String base, List<Object[]> all, Invite v, String me) {
        // a friend on another server can't be told a game of this server by its number: they get its invite link
        List<Object[]> to = new ArrayList<>();
        for (Object[] u : all) {
            if (Friends.is((String) u[0])) FriendsUi.invite(a, (String) u[0], Friends.shown((String) u[0]));
            else to.add(u);
        }
        if (to.isEmpty()) return;
        try {
            JSONObject inv = new JSONObject();
            inv.put("type", "invite");
            inv.put("rom_id", v.romId);
            inv.put("rom_name", v.game);
            inv.put("platform", v.platform);
            inv.put("container", v.container);
            inv.put("host", me);
            JSONObject data = new JSONObject().put("arcade_tv", inv);
            send(a, base, to, (me.isEmpty() ? "You're invited" : me + " invites you") + " to play " + v.game,
                    "Open Yosemite Arcade or RomM to join the game.", "/rom/" + v.romId, data, inv);
        } catch (Exception ignored) { }
    }

    /** "Sam isn't on Yosemite Arcade now. It goes to them when you're both on." (a phone's message that waits) */
    static String waits(List<String> who) {
        List<String> shown = new ArrayList<>();
        for (String n : who) shown.add(Friends.shown(n));
        return android.text.TextUtils.join(", ", shown) + (who.size() == 1 ? " isn't" : " aren't")
                + " on Yosemite Arcade now. It goes to them when you're both on.";
    }

    /** "Sam needs a newer Yosemite Arcade (0.24.0 or later) to get messages." */
    static String needsUpdate(List<String> who) {
        return android.text.TextUtils.join(", ", who) + (who.size() == 1 ? " needs" : " need")
                + " a newer Yosemite Arcade (" + Hangout.PRIVATE_SINCE + " or later) to get messages.";
    }

    // ---- a TV's message that was lost on the way ----------------------------------------------------------------
    // A TV keeps no queue (no mailbox: Outbox is a phone's). But a person whose network just dropped is still listed for
    // a while, and what went to them was lost without a word. So where their app gives receipts ("got",
    // Hangout.receipts) the TV asks for one, and with none in RECEIPT_MS it says the message didn't arrive.

    private static final long RECEIPT_MS = 10_000;
    private static final java.util.Map<String, String> unconfirmed = new java.util.concurrent.ConcurrentHashMap<>(); // wid -> to
    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final java.util.Random RANDOM = new java.util.Random();

    /** Their app said it has this message (Hangout, main thread). */
    static void got(String wid) {
        if (wid != null) unconfirmed.remove(wid);
    }

    /** A TV's message to people on now, each watched for its receipt where they give them. False: not handed on. */
    private static boolean sendWatched(final Activity a, List<String> to, String text) throws org.json.JSONException {
        List<String> plain = new ArrayList<>();
        boolean ok = true;
        for (final String n : to) {
            if (!Hangout.receipts(n)) { plain.add(n); continue; }
            final String wid = "tv-" + Long.toString(System.currentTimeMillis(), 36) + "-" + Integer.toString(RANDOM.nextInt(1 << 24), 36);
            JSONObject m = new JSONObject().put("text", text).put("wrote", System.currentTimeMillis()).put("wid", wid).put("ack", true);
            unconfirmed.put(wid, n); // (before it goes: its receipt may come back first)
            if (!Hangout.send("msg", m, java.util.Collections.singletonList(n))) { unconfirmed.remove(wid); ok = false; continue; }
            MAIN.postDelayed(() -> {
                if (unconfirmed.remove(wid) == null) return;
                DebugLog.add(a, DebugLog.EVENT, "A message to " + n + " got no receipt: not delivered");
                Activity t = Ui.alive(a) ? a : PlayingWatch.front();
                if (Ui.alive(t)) Toasts.show(t, notDelivered(n), Toasts.WARN, 4500);
            }, RECEIPT_MS);
        }
        if (!plain.isEmpty()) ok &= Hangout.send("msg", new JSONObject().put("text", text), plain);
        return ok;
    }

    /** "Not delivered: Sam's Yosemite Arcade isn't reachable right now." */
    static String notDelivered(String name) {
        return "Not delivered: " + name + "'s Yosemite Arcade isn't reachable right now.";
    }

    /** Hangout first (their TV is open), else a RomM notification (administrators only). hangout null: a message. */
    private static void send(final Activity a, final String base, final List<Object[]> to, final String title,
                             final String body, final String link, final JSONObject data, final JSONObject hangout) {
        Work.NET.execute(() -> {
            List<String> direct = new ArrayList<>(), names = new ArrayList<>(), missed = new ArrayList<>(), old = new ArrayList<>();
            List<Integer> notify = new ArrayList<>();
            List<String> notifyNames = new ArrayList<>();
            for (Object[] u : to) {
                String n = (String) u[0];
                names.add(Friends.shown(n));
                if (Hangout.online(n) && Hangout.tooOld(n)) old.add(n); // their Yosemite Arcade can't receive it
                else if (Hangout.online(n)) direct.add(n);
                else if (u[1] != null) { try { notify.add(Integer.parseInt((String) u[1])); notifyNames.add(n); } catch (Exception ignored) { } }
                else missed.add(n);
            }
            boolean ok = true;
            // a phone: each line through the Outbox, which watches for its receipt and sends it again when it got none
            // (it writes the chat line itself). A TV keeps no history and watches its own way (sendWatched).
            final boolean watched = hangout == null && !Device.tv(a) && !direct.isEmpty();
            if (watched) {
                final List<String> them = new ArrayList<>(direct);
                final String line = title;
                a.runOnUiThread(() -> { for (String n : them) Outbox.sendNow(a, n, line); });
            } else if (!direct.isEmpty()) {
                try {
                    ok = hangout == null && Device.tv(a) ? sendWatched(a, direct, title)
                            : Hangout.send(hangout != null ? "invite" : "msg", hangout != null ? hangout : new JSONObject().put("text", title), direct);
                } catch (Exception e) { ok = false; }
            }
            RommApi.Reply sent = notify.isEmpty() ? new RommApi.Reply(200, "") : Presence.send(base, notify, title, body, link, data);
            int code = sent.code;
            if (hangout == null) { // a phone's chat history keeps what went out (an invite is not a chat line)
                if (ok && !watched) for (String n : direct) ChatStore.said(a, n, title, "");
                if (code >= 200 && code < 300) for (String n : notifyNames) ChatStore.said(a, n, title, "");
            }
            // a phone keeps a message for those who aren't on: it goes to them when both are (Outbox; invites never wait)
            final boolean kept = hangout == null && !missed.isEmpty() && Device.touch(a);
            if (kept) for (String n : missed) Outbox.add(a, n, title);
            names.removeAll(old);
            final String say = !old.isEmpty() ? needsUpdate(old) + (direct.isEmpty() && notify.isEmpty() ? "" : " Sent to the others.")
                    : !ok || code < 200 || code >= 300
                    ? (sent.forbidden() ? "RomM only lets an administrator message people whose Yosemite Arcade is closed."
                            : sent.csrf() ? "That didn't go through. Sign in again (Settings › Server & sign-in), then try again."
                            : "That didn't go through. Try again.")
                    : missed.isEmpty() ? "Sent to " + android.text.TextUtils.join(", ", names)
                    : kept ? waits(missed) + (direct.isEmpty() && notify.isEmpty() ? "" : " Sent to the others.")
                    : android.text.TextUtils.join(", ", missed) + " closed Yosemite Arcade." + (direct.isEmpty() && notify.isEmpty() ? "" : " Sent to the others.");
            a.runOnUiThread(() -> Toasts.show(a, say, say.startsWith("Sent") ? Toasts.OK : Toasts.INFO, 3500));
        });
    }
}
