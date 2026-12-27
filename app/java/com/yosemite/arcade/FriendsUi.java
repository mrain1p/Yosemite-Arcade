package com.yosemite.arcade;

import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The pop-ups of friends on other servers (Friends does the work): the friends list, a friend's menu, Add friend
 * (a link to share on a phone, a code to scan on a TV, with how long it still works), Got a link (paste it; on a TV
 * through the page a phone scans), "Add Sam as a friend?" and what friends see of you.
 * Each has a sample in Popups (friends, friend-menu, friend-add, friend-add-signin, friend-got-link, friend-ask,
 * friend-adding, friend-expired, friend-see).
 */
final class FriendsUi {

    private FriendsUi() { }

    /** What adding does, in one breath: said where a link is made and where one is opened. */
    static final String WHAT = "They can see when you're online, message you and invite you to games. "
            + "They can't see or open your games library.";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // ---- the list -----------------------------------------------------------------------------------------------

    /** Friends: the people on your server who are on now, and your friends on other servers, on or not. */
    static void list(final Activity a) {
        if (!Ui.alive(a)) return;
        final List<String> who = new ArrayList<>();   // a name on this server, or a friend's handle
        final List<String> names = new ArrayList<>();
        final List<CharSequence> lines = new ArrayList<>();
        final List<Boolean> on = new ArrayList<>();
        for (Friends.Row r : Friends.list()) {
            if (!r.online) continue;
            who.add(r.handle); names.add(r.name); lines.add(FriendBook.OTHER + "  ·  " + r.line()); on.add(true);
        }
        for (String n : Hangout.names()) {
            if (Friends.is(n) || n.equalsIgnoreCase(Hangout.me())) continue;
            who.add(n); names.add(n); lines.add(PlayingWatch.doing(n)); on.add(true);
        }
        for (Friends.Row r : Friends.list()) {
            if (r.online) continue;
            who.add(r.handle); names.add(r.name); lines.add(FriendBook.OTHER + "  ·  " + r.line()); on.add(false);
        }
        listCard(a, who, names.toArray(new String[0]), lines.toArray(new CharSequence[0]), on);
    }

    /** The list as a card (also Popups' sample). */
    static void listCard(final Activity a, final List<String> who, String[] names, CharSequence[] lines, List<Boolean> on) {
        boolean[] here = new boolean[names.length];
        for (int i = 0; i < here.length; i++) here[i] = on.get(i);
        Dlg.Builder b = Ui.dialog(a, "Friends");
        if (names.length == 0) b.setMessage("Nobody else on your server is on right now, and you have no friends on other servers yet. "
                + "Add friend makes a link to send to someone.");
        else b.setSubtitle("People on your server who are on now, and your friends on other servers.")
                .setPeopleMenu(names, lines, here, (d, w) -> { d.dismiss(); person(a, who.get(w)); });
        b.setPositiveButton("Add friend", (d, w) -> add(a, false))
                .setNeutralButton("What friends see", (d, w) -> see(a))
                .setNegativeButton("Close", null)
                .show();
    }

    /** One person from the list: someone on this server gets a message; a friend on another server has a menu. */
    private static void person(final Activity a, final String who) {
        if (!Friends.is(who)) { message(a, who); return; }
        Friends.Row row = null;
        for (Friends.Row r : Friends.list()) if (r.handle.equalsIgnoreCase(who)) row = r;
        if (row == null) return;
        friendMenu(a, row.handle, row.name, row.host, row.line());
    }

    /** A friend's menu (also Popups' sample). */
    static void friendMenu(final Activity a, final String handle, final String name, String host, String line) {
        final boolean game = Hangout.gameHere() != null;
        final List<CharSequence> items = new ArrayList<>();
        final List<Icons.Icon> icons = new ArrayList<>();
        items.add("Message " + name); icons.add(Icons.I.CHAT);
        if (game) { items.add("Invite to my game"); icons.add(Icons.I.PAD); }
        items.add("Remove friend"); icons.add(Icons.I.LEAVE);
        items.add("Block"); icons.add(Icons.I.CLOSE);
        Ui.dialog(a, name).setSubtitle(FriendBook.OTHER + " (" + host + ")  ·  " + line)
                .setItems(items.toArray(new CharSequence[0]), icons.toArray(new Icons.Icon[0]), (d, w) -> {
                    d.dismiss();
                    String it = String.valueOf(items.get(w));
                    if (it.startsWith("Message")) message(a, handle);
                    else if (it.startsWith("Invite")) invite(a, handle, name);
                    else if (it.startsWith("Remove")) Dlg.confirm(a, "Remove " + name + "?",
                            "You come off each other's friends list, and can't message or invite each other any more. "
                                    + "To be friends again, one of you sends a new link.", "Cancel", "Remove friend", true,
                            () -> { Friends.remove(handle, false); Toasts.show(a, name + " is no longer your friend", Toasts.INFO, 3000); });
                    else Dlg.confirm(a, "Block " + name + "?",
                            "You come off each other's friends list, and a friend link from " + name + " does nothing here from now on. "
                                    + "They aren't told.", "Cancel", "Block", true,
                            () -> { Friends.remove(handle, true); Toasts.show(a, name + " is blocked", Toasts.INFO, 3000); });
                })
                .setDangerItem(items.size() - 2).setDangerItem(items.size() - 1)
                .show();
    }

    private static void message(Activity a, String who) {
        String shown = Friends.shown(who);
        if (Device.touch(a)) { ChatActivity.open(a, who); return; } // a phone: the chat (a message waits there for someone away)
        if (!Hangout.online(who)) {
            Toasts.show(a, shown + " isn't on right now. From " + Device.here(a) + " a message goes only while you're both on.", Toasts.WARN, 4000);
            return;
        }
        Store.Server s = new Store(a).active();
        Messages.message(a, s == null ? null : Library.known(s), who);
    }

    /** An invite to the game this device runs, as its invite link (the friend's app joins with it as Join with a link does). */
    static void invite(final Activity a, final String handle, final String name) {
        final StreamActivity g = Hangout.gameHere();
        if (g == null) { Toasts.show(a, "Start a game first, then invite " + name + " from its menu.", Toasts.INFO, 3500); return; }
        if (!Hangout.online(handle)) { Toasts.show(a, name + " isn't on right now.", Toasts.WARN, 3000); return; }
        Work.NET.execute(() -> {
            final String link = g.party.inviteLink("participant");
            boolean ok = false;
            if (link != null) {
                try {
                    ok = Hangout.send(FriendKinds.FRIEND_INVITE, new org.json.JSONObject().put("link", link)
                            .put("game", g.gameName == null ? "" : g.gameName).put("console", g.session == null ? "" : g.session.platform), handle);
                } catch (Exception ignored) { }
            }
            final boolean sent = ok;
            MAIN.post(() -> {
                if (Ui.alive(a)) Toasts.show(a, sent ? "Invited " + name : "The invite couldn't be made. Try again.", sent ? Toasts.OK : Toasts.WARN, 3000);
            });
        });
    }

    // ---- what friends see ---------------------------------------------------------------------------------------

    static void see(final Activity a) {
        Ui.dialog(a, "What friends see").setSubtitle("Friends on other servers. People on your own server see you as before.")
                .setSingleChoiceItems(FriendBook.SEE_LABELS, Friends.see(), (d, w) -> {
                    Friends.setSee(w);
                    d.dismiss();
                    Toasts.show(a, "Friends see: " + FriendBook.SEE_LABELS[w], Toasts.OK, 2500);
                })
                .setNeutralButton(Friends.blocked().isEmpty() ? null : "Blocked", Friends.blocked().isEmpty() ? null : (d, w) -> blocked(a))
                .setFooter("Pick", "Keep as it is").show();
    }

    private static void blocked(final Activity a) {
        final List<String> b = Friends.blocked();
        final String[] names = new String[b.size()];
        for (int i = 0; i < names.length; i++) names[i] = FriendLinks.nameOf(b.get(i)) + "  ·  " + FriendLinks.hostOf(b.get(i));
        final Icons.Icon[] icons = new Icons.Icon[names.length];
        java.util.Arrays.fill(icons, Icons.I.PEOPLE);
        Ui.dialog(a, "Blocked").setSubtitle("Pick someone to unblock. To be friends again, one of you sends a new link.")
                .setItems(names, icons, (d, w) -> {
                    d.dismiss();
                    Friends.unblock(b.get(w));
                    Toasts.show(a, FriendLinks.nameOf(b.get(w)) + " is no longer blocked", Toasts.INFO, 3000);
                }).show();
    }

    // ---- Add friend ---------------------------------------------------------------------------------------------

    /** Add friend: makes the link (or shows the one made a moment ago), then the card with it. fresh: a new link. */
    static void add(final Activity a, boolean fresh) {
        if (!Ui.alive(a)) return;
        final Dlg wait = Ui.dialog(a, "Making a link…").setBusy(true).setNegativeButton("Cancel", null).show();
        Friends.offer(fresh, (link, expires, why) -> {
            if (!wait.isShowing() || !Ui.alive(a)) return; // (cancelled)
            wait.dismiss();
            addCard(a, link, expires, why, Friends.count());
        });
    }

    /**
     * The Add friend card (also Popups' samples). With a link: a phone shares it, a TV shows it as a code to scan;
     * under it how long it still works, counted down. Without: why (needs the website sign-in, or try again).
     * had: how many friends there were when it opened, so it closes by itself when the link was used.
     */
    static Dlg addCard(final Activity a, final String link, final long expires, String why, final int had) {
        final LibraryUi ui = new LibraryUi(a);
        final boolean tv = Device.tv(a);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        if (link == null) {
            String say = "signin".equals(why)
                    ? "Adding a friend needs one sign-in with your password on this device  ·  see “Turn on messages and parties” on Play together."
                    : "address".equals(why) ? "Your server is at a plain http address, which can't be given to a friend. Friend links need an "
                    + "https address (a home address works for a friend on your own network)."
                    : "nogame".equals(why) ? "Your server has no games yet. RomM needs one to open the room where friends meet."
                    : "Still connecting to your server. Try again in a moment.";
            return Ui.dialog(a, "Add friend").setMessage(say)
                    .setPositiveButton("Got a link", (d, w) -> gotLink(a))
                    .setNegativeButton("Close", null).show();
        }
        TextView what = ui.text(WHAT, 20, Look.MUTED, 400);
        Look.lineHeight(what, 1.45f);
        col.addView(what);
        if (tv) { // the link as a code: their phone opens it, or yours takes it to send on
            ImageView q = new ImageView(a);
            q.setImageBitmap(Ui.qr(link, 700));
            q.setContentDescription("A code to scan with a phone");
            q.setBackground(Look.round(a, Look.WHITE, 18));
            int p = Look.px(a, 14);
            q.setPadding(p, p, p, p);
            LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(Look.px(a, 300), Look.px(a, 300));
            ql.gravity = Gravity.CENTER_HORIZONTAL;
            ql.topMargin = Look.px(a, 18);
            col.addView(q, ql);
            TextView how = ui.text("Your friend scans this with their phone. Or scan it with yours and send them the link.", 20, Look.TEXT, 500);
            Look.lineHeight(how, 1.4f);
            how.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams hl = LibraryUi.wrap();
            hl.topMargin = Look.px(a, 14);
            col.addView(how, hl);
        }
        final TextView left = ui.text(FriendOffers.left(expires, System.currentTimeMillis()), 19, Look.GREEN, 700);
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.topMargin = Look.px(a, 16);
        if (tv) ll.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(left, ll);

        Dlg.Builder b = Ui.dialog(a, "Add friend").setView(col);
        if (tv) b.setPositiveButton("Send a new link", (d, w) -> add(a, true));
        else b.setPositiveButton("Share link", (d, w) -> {
            if (System.currentTimeMillis() >= expires) { add(a, true); return; }
            if (!Ui.share(a, Friends.shareText(Hangout.me(), link), "Send the link to a friend"))
                Toasts.show(a, "Nothing on " + Device.here(a) + " can send a link.", Toasts.WARN, 3500);
        });
        final Dlg d = b.setNeutralButton("Got a link", (x, w) -> gotLink(a))
                .setNegativeButton("Close", null).show();
        // counted down while it is up; closes by itself once someone added themselves with it
        final Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            if (!d.isShowing() || !Ui.alive(a)) return;
            long now = System.currentTimeMillis();
            if (had >= 0 && Friends.count() > had) { d.dismiss(); return; }
            if (now >= expires) {
                d.dismiss();
                expired(a, null, true);
                return;
            }
            left.setText(FriendOffers.left(expires, now));
            left.setTextColor(expires - now < 60_000L ? Look.AMBER : Look.GREEN);
            MAIN.postDelayed(tick[0], 1000);
        };
        MAIN.postDelayed(tick[0], 1000);
        return d;
    }

    /** A link that no longer works. mine: my own on the Add friend card (a new one is one press away); else one I opened. */
    static void expired(final Activity a, String name, boolean mine) {
        if (mine) Ui.dialog(a, "This link has expired").setMessage("A friend link works once, for ten minutes. Send a new one.")
                .setPositiveButton("Send a new link", (d, w) -> add(a, true)).setNegativeButton("Close", null).show();
        else Ui.dialog(a, "This link has expired").setMessage(FriendOffers.refusedWords("expired", name))
                .setPositiveButton("Got a link", (d, w) -> gotLink(a)).setNegativeButton("Close", null).show();
    }

    // ---- Got a link ---------------------------------------------------------------------------------------------

    /** Got a link: a phone pastes what was copied; a TV shows a code to a page of its own where a phone pastes it. */
    static void gotLink(final Activity a) { gotLink(a, null); }

    /** why: what was wrong with the last try (a phone's Paste found no friend link), said on the card. */
    private static void gotLink(final Activity a, String why) {
        if (!Ui.alive(a)) return;
        if (Device.touch(a)) {
            Ui.dialog(a, "Got a link").setMessage((why == null ? "" : why + "\n\n") + "Copy the whole message your friend sent, then press Paste. "
                            + "Sharing the message to Yosemite Arcade from the chat app works too.")
                    .setPositiveButton("Paste", (d, w) -> {
                        String text = copied(a);
                        if (FriendLinks.find(text) == null) {
                            gotLink(a, text == null || text.isEmpty() ? "Nothing is copied yet." : "What you copied has no friend link in it.");
                            return;
                        }
                        open(a, text, null);
                    })
                    .setNegativeButton("Close", null).show();
            return;
        }
        final PhoneLogin[] page = new PhoneLogin[1];
        final Dlg[] card = new Dlg[1];
        page[0] = new PhoneLogin(a, new PhoneLogin.Handler() {
            @Override public String signIn(String user, String pass) { return "error:not here"; }
            @Override public void onSignedIn() { }
            @Override public void onExpired(boolean timedOut) { MAIN.post(() -> { if (card[0] != null && card[0].isShowing()) card[0].dismiss(); }); }
            @Override public String invite(final String text) {
                if (FriendLinks.find(text) == null) return "That isn't a friend link. Paste the whole message your friend sent.";
                MAIN.post(() -> {
                    if (card[0] != null && card[0].isShowing()) card[0].dismiss(); // (its dismiss leaves the page up: see below)
                    open(a, text, page[0]);
                });
                return null;
            }
        });
        page[0].setPasteWords("Got a link?", "Paste the friend link, or the whole message it came in.",
                "https://romm.example.com" + FriendLinks.PATH + "#...", "Look at the " + Device.kind(a) + " and answer there.");
        page[0].stage(PhoneLogin.PASTE, null);
        String url = page[0].start();
        card[0] = gotLinkCard(a, url, () -> { if (page[0].stage() == PhoneLogin.PASTE) page[0].stop(); });
        if (card[0] == null) page[0].stop();
    }

    /** A TV's Got a link card: the code to its paste page (also Popups' sample). url null: no home network to show it on. */
    static Dlg gotLinkCard(final Activity a, String url, final Runnable closed) {
        if (url == null) {
            if (closed != null) closed.run();
            Toasts.show(a, Device.hereCap(a) + " isn't on a home network, so it can't take a link from a phone", Toasts.WARN, 4500);
            return null;
        }
        LibraryUi ui = new LibraryUi(a);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView q = new ImageView(a);
        q.setImageBitmap(Ui.qr(url, 600));
        q.setContentDescription("A code to scan with a phone");
        q.setBackground(Look.round(a, Look.WHITE, 18));
        int p = Look.px(a, 14);
        q.setPadding(p, p, p, p);
        col.addView(q, new LinearLayout.LayoutParams(Look.px(a, 300), Look.px(a, 300)));
        TextView how = ui.text("Scan with the phone the link is on, then paste the link on the page that opens.", 20, Look.TEXT, 500);
        Look.lineHeight(how, 1.4f);
        how.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.topMargin = Look.px(a, 14);
        col.addView(how, hl);
        TextView note = ui.text("The phone has to be on the same Wi-Fi as " + Device.here(a) + ".", 18, Look.MUTED, 400);
        note.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        nl.topMargin = Look.px(a, 8);
        col.addView(note, nl);
        return Ui.dialog(a, "Got a link").setView(col).setNegativeButton("Close", null)
                .setOnDismissListener(d -> { if (closed != null) closed.run(); }).show();
    }

    private static String copied(Activity a) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) a.getSystemService(Activity.CLIPBOARD_SERVICE);
            android.content.ClipData clip = cm == null ? null : cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence t = clip.getItemAt(0).coerceToText(a);
                if (t != null) return t.toString().trim();
            }
        } catch (Exception ignored) { }
        return null;
    }

    // ---- a link was opened ----------------------------------------------------------------------------------------

    /**
     * Text with a friend link in it (tapped, shared, pasted): "Add Sam as a friend?", then the adding with what it
     * is doing. page: the TV's paste page the text came through, told how it ended; null elsewhere.
     */
    static void open(final Activity a, String text, final PhoneLogin page) {
        final FriendLinks.Link link = FriendLinks.find(text);
        if (!Ui.alive(a)) return;
        if (link == null) {
            Toasts.show(a, "That isn't a friend link.", Toasts.WARN, 3000);
            return;
        }
        if (link.expires > 0 && System.currentTimeMillis() > link.expires + 60_000L) {
            if (page != null) page.stage(PhoneLogin.DONE, FriendOffers.refusedWords("expired", link.name));
            stopLater(page);
            expired(a, link.name, false);
            return;
        }
        if (Friends.blocked().contains(FriendLinks.handle(link.name, link.base).toLowerCase(java.util.Locale.ROOT))) {
            if (page != null) page.stage(PhoneLogin.DONE, FriendOffers.refusedWords("failed", link.name));
            stopLater(page);
            final String blockedOne = FriendLinks.handle(link.name, link.base);
            Ui.dialog(a, "You blocked " + link.name).setMessage("Their friend link does nothing here while they are blocked.")
                    .setPositiveButton("Unblock", (d, w) -> { Friends.unblock(blockedOne); Toasts.show(a, link.name + " is no longer blocked", Toasts.INFO, 3000); })
                    .setNegativeButton("Close", null).show();
            return;
        }
        if (Auth.ours(link.base)) { // one of my own server's people: said now, not after "Add friend" under an "Other server" mark
            Ui.dialog(a, "Nothing to add").setMessage(FriendAdd.sameWords(link.name)).setPositiveButton("OK", null).show();
            if (page != null) page.stage(PhoneLogin.DONE, "Nothing to add: " + link.name + " is on your own server.");
            stopLater(page);
            return;
        }
        ask(a, link, () -> adding(a, link, page), () -> {
            if (page != null) page.stage(PhoneLogin.DONE, "Not added.");
            stopLater(page);
        });
    }

    /** "Add Sam as a friend?" (also Popups' sample). */
    static Dlg ask(Activity a, FriendLinks.Link link, final Runnable yes, final Runnable no) {
        final boolean[] said = {false};
        return Ui.dialog(a, "Add " + link.name + " as a friend?")
                .setSubtitle(FriendBook.OTHER + "  ·  " + link.host())
                .setMessage(WHAT + " The same goes for you with them.")
                .setPositiveButton("Add friend", (d, w) -> { said[0] = true; if (yes != null) yes.run(); })
                .setNegativeButton("Not now", null)
                .setOnDismissListener(d -> { if (!said[0] && no != null) no.run(); })
                .show();
    }

    static Dlg askSample(Activity a) {
        return ask(a, FriendLinks.find("https://arcade.example.org" + FriendLinks.PATH + "#n=sam&r=arcadefr-example&p=examplepassword&k=examplesecretexample&x=4102444800"), null, null);
    }

    private static void adding(final Activity a, final FriendLinks.Link link, final PhoneLogin page) {
        final TextView[] line = new TextView[1];
        final boolean[] over = {false}, cancelled = {false};
        final Dlg d = addingCard(a, link.name, "Finding " + link.name + "…", line, () -> {
            if (over[0]) return;
            cancelled[0] = true; // (their own Cancel: the end that follows is no news to them)
            Friends.cancelAccept();
        });
        Friends.accept(link, add -> {
            FriendAdd.Step s = add.step();
            if (s == FriendAdd.Step.DONE || s == FriendAdd.Step.FAILED) {
                over[0] = true;
                if (page != null) page.stage(PhoneLogin.DONE, add.says());
                stopLater(page);
                if (d.isShowing()) d.dismiss();
                if (!Ui.alive(a) || cancelled[0] && s == FriendAdd.Step.FAILED) return;
                if (s == FriendAdd.Step.DONE) Toasts.person(a, add.says(), add.name(), Look.face(add.name()));
                else Ui.dialog(a, "Not added").setMessage(add.says())
                        .setPositiveButton("Got a link", (x, w) -> gotLink(a)).setNegativeButton("Close", null).show();
                return;
            }
            if (line[0] != null) line[0].setText(add.says());
        });
    }

    /** The card while adding goes on (also Popups' sample): one line that says where it is; Cancel stops it. */
    static Dlg addingCard(Activity a, String name, String says, TextView[] line, final Runnable closed) {
        LibraryUi ui = new LibraryUi(a);
        TextView t = ui.text(says, 21, Look.MUTED, 400);
        Look.lineHeight(t, 1.45f);
        if (line != null) line[0] = t;
        return Ui.dialog(a, "Adding " + name).setView(t).setBusy(true).setNegativeButton("Cancel", null)
                .setOnDismissListener(d -> { if (closed != null) closed.run(); }).show();
    }

    /** The paste page said its last word: it stays a moment for the phone to read it, then goes. */
    private static void stopLater(final PhoneLogin page) {
        if (page != null) MAIN.postDelayed(page::stop, 15_000);
    }

    /** From a tapped or shared link (LinkActivity): Play together comes up and asks there. */
    static Intent intent(Activity from, String text) {
        return new Intent(from, TogetherActivity.class).putExtra(EXTRA_LINK, text).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    static final String EXTRA_LINK = "friendLink";
}
