package com.yosemite.arcade;

import android.content.Intent;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Settings › Server & sign-in (board Settings): the server in use with its check (ServerCheck), the other saved
 * servers, who is playing, sign in and out, the account's signed-in devices (SignedInDevices), where the app starts,
 * and Reset.
 */
final class SettingsServer extends SettingsPage {

    SettingsServer(SettingsActivity a) { super(a); }

    @Override
    String build(SettingsKit.Col col) {
        String start = null;
        final Store.Server active = store.active();
        List<Store.Server> all = store.servers();
        if (active != null) a.checkServer(active);
        if (all.isEmpty()) {
            LinearLayout c = kit.opensCard(Icons.I.SERVER, "No server yet", 28,
                    "Add your RomM server: Yosemite Arcade finds it on this network, or you type its address.", 19, 8,
                    () -> a.startActivity(new Intent(a, ServersActivity.class).putExtra(ServersActivity.EXTRA_ADD, true)));
            kit.add(col, key("srv_add_card", c), true);
            start = "srv_add_card";
        }
        View lastCard = null;
        if (active != null) { kit.add(col, lastCard = serverCard(active, true), true); start = "srv_" + active.id; }
        for (Store.Server s : all) if (active == null || !s.id.equals(active.id)) {
            kit.add(col, lastCard = serverCard(s, false), true);
            if (start == null) start = "srv_" + s.id;
        }

        View people = active == null ? null : key("profiles", ui.button(LibraryUi.SECONDARY, "Who's playing", null, LibraryUi.S_64,
                () -> a.startActivity(new Intent(a, ProfilesActivity.class))));
        View signIn = active == null ? null : key("signin", ui.button(LibraryUi.SECONDARY, "Sign in", null, LibraryUi.S_64,
                () -> Party.askFirst(a, "Signing in as someone else", "sign in",
                        () -> a.startActivity(new Intent(a, SignInActivity.class).putExtra(SignInActivity.EXTRA_BACK, "Server & sign-in")))));
        // with no server yet the "No server yet" card above already adds one: no second control for the same thing
        // a new server becomes the one in use: a party on this one can't come along
        View add = all.isEmpty() ? null : key("srv_add", ui.button(LibraryUi.SECONDARY, "Add a server", null, LibraryUi.S_64,
                () -> Party.askFirst(a, "Adding a server switches " + Device.here(a) + " to it, which", "add a server", () -> {
                    if (Party.in()) Party.leave();
                    a.startActivity(new Intent(a, ServersActivity.class).putExtra(ServersActivity.EXTRA_ADD, true));
                })));
        View out = active == null ? null : key("signout", ui.button(LibraryUi.DANGER, "Sign out", null, LibraryUi.S_64, () ->
                Party.askFirst(a, "Signing out", "sign out", () -> Dlg.confirm(a, "Sign out of RomM?", "The server stays; " + Device.say(a, "you sign in again with your phone. ", "you sign in again. ")
                        + Device.hereCap(a) + " also forgets your Visibility, recent searches and inbox here. " // (ST-D3: said, not silent)
                        + (!Profiles.othersHere(a).isEmpty() ? "Who's playing opens next." : "The sign-in screen opens next."), "Cancel", "Sign out", true, () -> {
                    if (Who.stillInGame(a, "sign out")) return;
                    if (Party.in()) Party.leave();
                    Auth.signOut(a); // RomM's web sign-in and this TV's code sign-in
                    Who.person(true); // out of the hangout too: it carries that person's name
                    Profiles.forgetActive(a); // and that person's profile on this TV
                    store.touch(); // the website view reloads on return
                    Toasts.show(a, "Signed out", Toasts.OK);
                    // someone else is saved here: they are a press away, not behind a sign-in
                    a.startActivity(new Intent(a, Profiles.othersHere(a).isEmpty() ? SignInActivity.class : ProfilesActivity.class));
                }))));
        // "Forget this TV's code sign-in" is folded into Sign out (gaps.md §9): it ends both sign-ins
        kit.add(col, kit.buttons(16, people, signIn, add, out), true);
        // Down from the wide card lands on the row's first button, as on the board: Android's own pick is the button
        // nearest the card's middle, which is Sign out
        View firstBtn = people != null ? people : signIn != null ? signIn : add;
        if (lastCard != null && firstBtn != null) {
            if (firstBtn.getId() == View.NO_ID) firstBtn.setId(View.generateViewId());
            lastCard.setNextFocusDownId(firstBtn.getId());
        }
        final Profiles.Profile me = active == null ? null : Profiles.active(a);
        if (me != null) kit.add(col, key("pin", kit.link("PIN for " + me.name, "Optional · asked before anyone switches to you",
                me.pin != null ? "On" : "Off", 76, () -> ProfilePin.manage(a, () -> a.rebuild("pin")))), true);
        if (active != null) kit.add(col, devicesCard(active), false);

        String[] starts = {"Your library", "The RomM website", "Settings"};
        kit.add(col, kit.choice("start", "When Yosemite Arcade starts", Device.tv(a) ? "Where the TV lands when you open the app"
                : "What you see first when you open the app", starts, store.startScreen(), i -> store.setStartScreen(i)), false);

        LinearLayout reset = kit.lined(28, 30, Look.RED_LINE);
        LinearLayout rt = kit.titled("Reset Yosemite Arcade", 24, "Erases " + Device.here(a) + "'s servers, sign-ins, players and settings, as if just installed. "
                + "Your games, saves and RomM account are not touched.", 18, 4);
        ((TextView) rt.getChildAt(1)).setMaxWidth(px(760));
        TextView rbtn = key("reset", ui.button(LibraryUi.DANGER, "Reset…", null, LibraryUi.S_56, () -> {
            if (Who.stillInGame(a, "reset")) return;
            Party.askFirst(a, "Resetting Yosemite Arcade", "reset", () -> {
                Dlg d = Dlg.confirm(a, "Reset Yosemite Arcade?", "Forgets your servers, players and settings on " + Device.here(a) + ". Nothing on your server changes.",
                        "Cancel", "Reset", true, () -> Profiles.reset(a));
                View cancel = d.getButton(android.content.DialogInterface.BUTTON_NEGATIVE);
                if (cancel != null) cancel.requestFocus(); // a stray OK must not wipe the TV
            });
        }));
        kit.lineUp(reset, rt, rbtn, 24, 16);
        kit.add(col, reset, false);
        return start;
    }

    // ---- signed-in devices ---------------------------------------------------------------------------------------

    /**
     * Where this account is signed in with an app, read from RomM after the page is up: this device first (its own Sign
     * out is the button above), then each other one with Sign out. Only this account's own devices: RomM lists no one
     * else's.
     */
    private View devicesCard(final Store.Server s) {
        final LinearLayout list = kit.vcol();
        LinearLayout card = kit.stackCard("Signed-in devices", "Where your account is signed in with an app. Lost one, or gave it away? "
                + "Sign it out here. Sign-ins on RomM's website aren't listed.", list);
        // the rows as wide as the card (stackCard sizes its control to its content)
        LinearLayout.LayoutParams ll = (LinearLayout.LayoutParams) list.getLayoutParams();
        ll.width = ViewGroup.LayoutParams.MATCH_PARENT;
        ll.rightMargin = -kit.in;
        say(list, "Looking…");
        loadDevices(s, list, null);
        return key("devices", card);
    }

    private void loadDevices(final Store.Server s, final LinearLayout list, final String focus) {
        Work.NET.execute(() -> {
            String base = Library.base(s);
            final List<SignedInDevices.Entry> got = SignedInDevices.read(a, base);
            a.runOnUiThread(() -> {
                if (!Ui.alive(a) || a.section != SettingsActivity.SERVER || list.getParent() == null) return;
                showDevices(s, list, got, focus);
            });
        });
    }

    private void showDevices(final Store.Server s, final LinearLayout list, List<SignedInDevices.Entry> got, String focus) {
        list.removeAllViews();
        if (got == null) { say(list, s.displayName() + " didn't list them right now. Open this page again to retry."); return; }
        if (got.isEmpty()) { say(list, "No app is signed in with your account."); return; }
        shown = got;
        // focus: the keys to put the focus on, the first one still listed ("a|b|c"): after a sign-out its row is gone,
        // and the focus goes to its neighbour, never off the page to the menu
        java.util.List<String> want = focus == null ? new java.util.ArrayList<String>() : java.util.Arrays.asList(focus.split("\\|"));
        View toFocus = null;
        int best = Integer.MAX_VALUE;
        for (final SignedInDevices.Entry e : got) {
            View row;
            if (e.here) {
                row = kit.fixedRow(Device.tv(a) ? Icons.I.TV : Icons.I.PHONE, e.name, Device.hereCap(a), 76);
            } else {
                // (plain here, red only in the question: a list of red words shouts)
                row = key("dev_" + e.key, kit.link(e.name, SignedInDevices.line(e), "Sign out", 76, () -> askSignOut(s, list, e)));
                int at = want.indexOf("dev_" + e.key);
                if (at >= 0 && at < best) { best = at; toFocus = row; }
            }
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (list.getChildCount() > 0) l.topMargin = px(10);
            list.addView(row, l);
        }
        if (toFocus != null) toFocus.requestFocus();
    }

    private void askSignOut(final Store.Server s, final LinearLayout list, final SignedInDevices.Entry e) {
        String what = e.accessKey ? "Whatever uses this access key stops reaching " + s.displayName() + " with your account."
                : "It stops working with your account until someone signs in on it again. Nothing else changes.";
        Dlg.confirm(a, "Sign out " + e.name + "?", what, "Cancel", "Sign out", true, () -> Work.NET.execute(() -> {
            boolean ok = SignedInDevices.signOut(Library.base(s), e);
            final String focus = ok ? neighbours(list, "dev_" + e.key) : "dev_" + e.key;
            DebugLog.add(a, DebugLog.EVENT, "Signed-in devices: " + (ok ? "signed out" : "couldn't sign out") + " one of "
                    + e.tokens.size() + (e.accessKey ? " access key" : " device sign-ins"));
            a.runOnUiThread(() -> {
                if (!Ui.alive(a)) return;
                if (ok) Toasts.show(a, "Signed out  ·  " + e.name, Toasts.OK);
                else Toasts.show(a, "Couldn't sign it out  ·  " + s.displayName() + " didn't answer. Try again.", Toasts.WARN);
                loadDevices(s, list, focus);
            });
        }));
    }

    /** The devices last shown, in order (neighbours). */
    private List<SignedInDevices.Entry> shown = new java.util.ArrayList<>();

    /** The keys of the rows after and before the row key as last shown, nearest first, as "after…|before…". */
    private String neighbours(LinearLayout list, String key) {
        java.util.List<String> keys = new java.util.ArrayList<>();
        for (SignedInDevices.Entry e : shown) if (!e.here) keys.add("dev_" + e.key);
        int at = keys.indexOf(key);
        if (at < 0) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = at + 1; i < keys.size(); i++) sb.append(keys.get(i)).append('|');
        for (int i = at - 1; i >= 0; i--) sb.append(keys.get(i)).append('|');
        return sb.length() == 0 ? null : sb.toString();
    }

    private void say(LinearLayout list, String words) {
        list.removeAllViews();
        TextView t = ui.text(words, 18, Look.MUTED, 400);
        t.setPadding(kit.in, 0, kit.in, 0); // (in line with the card's words: the list sits out in the rows' ring room)
        list.addView(t);
    }

    private View serverCard(final Store.Server s, final boolean isActive) {
        // OK on the server in use edits it; OK on another switches to it (gaps.md §9), then OK again edits it
        LinearLayout c = kit.card(28, 30, () -> {
            if (isActive) { a.startActivity(new Intent(a, ServersActivity.class).putExtra(ServersActivity.EXTRA_EDIT, s.id)); return; }
            Who.serverAsked(a, store, s, () -> useServer(s), null); // (never under a game; a party asked first)
        });
        c.setOrientation(LinearLayout.HORIZONTAL);
        return serverCardBody(c, s, isActive);
    }

    /** This TV was switched to another of its servers (Who.serverAsked: a party on the last one can't come along). */
    private void useServer(Store.Server s) {
        a.signInShown();
        Toasts.show(a, "Using " + s.displayName() + " · " + Device.say(a, "OK again to edit it", "Tap again to edit it"), Toasts.OK);
        a.renderBody("srv_" + s.id, false);
    }

    private View serverCardBody(LinearLayout c, final Store.Server s, final boolean isActive) {
        c.setGravity(Gravity.TOP);
        boolean n = Look.narrow(a); // upright: no icon tile, and the state under the name (no room beside it)
        if (!n) c.addView(kit.iconTile(Icons.I.SERVER, 96, 48));

        ServerCheck.Status st = isActive ? ServerCheck.status(s) : null;
        boolean checked = st != null && st.checkedAt > 0;
        LinearLayout info = kit.vcol();
        LinearLayout head = kit.hrow();
        int dotColor, stateColor;
        String state;
        if (!isActive) { dotColor = Look.FAINT; stateColor = Look.DIM; state = "· saved, not in use"; }
        else if (!checked) { dotColor = Look.DIM; stateColor = Look.DIM; state = "· checking…"; }
        else if (st.homeMs >= 0) { dotColor = Look.GREEN; stateColor = Look.GREEN; state = "· connected at home"; }
        else if (st.awayMs >= 0) { dotColor = Look.GREEN; stateColor = Look.GREEN; state = "· connected away from home"; }
        else { dotColor = Look.RED; stateColor = Look.RED; state = "· can't be reached right now"; }
        head.addView(kit.dot(dotColor, 14));
        TextView name = ui.text(s.displayName(), 28, Look.TEXT, 700);
        name.setSingleLine(true);
        if (n) name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nl = n ? SettingsKit.weight() : LibraryUi.wrap();
        nl.leftMargin = px(12);
        head.addView(name, nl);
        TextView stt = ui.text(n ? state.replaceFirst("^· ", "") : state, 19, stateColor, 400);
        LinearLayout.LayoutParams stl = LibraryUi.wrap();
        if (n) stl.leftMargin = px(26); // under the name, past the dot
        else stl.leftMargin = px(12);
        if (!n) head.addView(stt, stl);
        info.addView(head);
        if (n) info.addView(stt, stl);

        LinearLayout det = kit.vcol();
        String when = checked ? " · checked " + SettingsKit.time(a, st.checkedAt) : "";
        det.addView(addressDetail("Home", s.local, st == null ? -2 : st.homeMs, when, true));
        det.addView(gapped(addressDetail("Away", s.remote, st == null ? -2 : st.awayMs, when, false), 10));
        if (isActive) {
            boolean code = store.token(s.id) != null;
            String who, meta;
            int wc = Look.TEXT;
            if (st == null || !checked) { who = "…"; meta = ""; }
            else if (st.user != null) {
                who = st.user + (st.role != null && !st.role.isEmpty() ? " · " + st.role : "");
                boolean web = Auth.webSignedIn(s);
                meta = web ? "fully signed in" + (code ? " · " + Device.here(a) + " is approved too" : "")
                        : Device.say(a, "with a code · sign in again with your phone for messages and parties",
                                "with a code · sign in again with your username and password for messages and parties");
            } else if (st.meKnown) { who = "Not signed in"; meta = "Sign in below"; wc = Look.AMBER; }
            else { who = "Unknown"; meta = "the server didn't answer"; wc = Look.DIM; }
            det.addView(gapped(kit.detail("Signed in", who, meta, wc), 10));
            String ver = st != null && !st.version.isEmpty() ? "RomM " + st.version : "RomM";
            String counts = st != null && st.consoles >= 0 ? st.consoles + " consoles" + (st.games >= 0 ? " · " + SettingsKit.count(st.games) + " games" : "") : "";
            det.addView(gapped(kit.detail("Server", ver, counts, Look.TEXT), 10));
        }
        LinearLayout.LayoutParams dl = LibraryUi.wrap();
        dl.topMargin = px(16);
        info.addView(det, dl);
        LinearLayout.LayoutParams il = SettingsKit.weight();
        il.leftMargin = n ? 0 : px(28);
        c.addView(info, il);
        ImageView chev = ui.iconView(Icons.I.CHEV, Look.MUTED, 32);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(px(32), px(32));
        cl.gravity = Gravity.CENTER_VERTICAL;
        cl.leftMargin = px(16);
        c.addView(chev, cl);
        return key("srv_" + s.id, c);
    }

    /** ms: -2 not checked, -1 didn't answer. */
    private View addressDetail(String label, String address, int ms, String when, boolean home) {
        if (address == null) return kit.detail(label, "Not set", Device.say(a, "OK on the card to add one", "Tap the card to add one"), Look.DIM);
        String meta = ms == -2 ? "" : ms >= 0 ? ms + " ms" + when : (home ? "didn't answer (normal away from home)" : "didn't answer") + when;
        return kit.detail(label, address, meta, Look.TEXT);
    }

    private View gapped(View v, float top) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = px(top);
        v.setLayoutParams(l);
        return v;
    }
}
