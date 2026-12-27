package com.yosemite.arcade;

import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Settings › Your profile, opened by the face at the top right: who is using this device, switching person (Who's
 * playing), an optional PIN (ProfilePin), where the account is signed in with an app (SignedInDevices) and Sign out.
 * The server itself (addresses, Sign in, Add a server) is Server & sign-in (SettingsServer).
 */
final class SettingsProfile extends SettingsPage {

    SettingsProfile(SettingsActivity a) { super(a); }

    @Override
    String build(SettingsKit.Col col) {
        final Store.Server active = store.active();
        final Profiles.Profile me = active == null ? null : Profiles.active(a);
        if (active == null || me == null) {
            LinearLayout c = kit.card(28, 30, null);
            c.addView(kit.titled("Nobody is signed in", 24, active == null ? "Add your RomM server first: Server & sign-in."
                    : "Sign in with your RomM account to see your profile here.", 18, 4));
            kit.add(col, c, false);
            View in = active == null ? null : key("signin", ui.button(LibraryUi.PRIMARY, "Sign in", null, LibraryUi.S_64,
                    () -> a.startActivity(new Intent(a, SignInActivity.class).putExtra(SignInActivity.EXTRA_BACK, "Your profile"))));
            if (in != null) kit.add(col, kit.buttons(16, in), true);
            return in != null ? "signin" : null;
        }
        if (active != null) a.checkServer(active);
        kit.add(col, header(active, me), false);

        kit.add(col, key("picture", kit.link("Profile picture", "Shown to everyone on " + active.displayName() + (Look.narrow(a) ? "" : ", in this app and on its website"),
                "Change", 76, () -> a.startActivity(new Intent(a, FaceActivity.class)))), true);

        int others = Profiles.othersHere(a).size();
        kit.add(col, key("profiles", kit.link("Who's playing", others == 0 ? "Only you on " + Device.here(a) + " · add someone"
                : (others + 1) + " people on " + Device.here(a) + " · switch or add someone", "Switch", 76,
                () -> a.startActivity(new Intent(a, ProfilesActivity.class)))), true);
        kit.add(col, key("pin", kit.link("PIN for " + me.name, "Optional · asked before anyone switches to you",
                me.pin != null ? "On" : "Off", 76, () -> ProfilePin.manage(a, () -> a.rebuild("pin")))), true);
        kit.add(col, devicesCard(active), false);

        View out = key("signout", ui.button(LibraryUi.DANGER, "Sign out", null, LibraryUi.S_64, () ->
                Party.askFirst(a, "Signing out", "sign out", () -> Dlg.confirm(a, "Sign out of " + Device.here(a) + "?", "The server stays; " + Device.say(a, "you sign in again with your phone. ", "you sign in again. ")
                        + Device.hereCap(a) + " also forgets your Visibility, recent searches, inbox and friends on other servers here. " // (ST-D3: said, not silent)
                        + (!Profiles.othersHere(a).isEmpty() ? "Who's playing opens next." : "The sign-in screen opens next."), "Cancel", "Sign out", true, () -> {
                    if (Who.stillInGame(a, "sign out")) return;
                    if (Party.in()) Party.leave();
                    Profiles.friendsOfActiveGo(a); // (while the room that tells them is still this person's)
                    Auth.signOut(a); // RomM's web sign-in and this TV's code sign-in
                    Who.person(true); // out of the hangout too: it carries that person's name
                    Profiles.forgetActive(a); // and that person's profile on this TV
                    store.touch(); // the website view reloads on return
                    Toasts.show(a, "Signed out", Toasts.OK);
                    // someone else is saved here: they are a press away, not behind a sign-in
                    a.startActivity(new Intent(a, Profiles.othersHere(a).isEmpty() ? SignInActivity.class : ProfilesActivity.class));
                }))));
        kit.add(col, kit.buttons(16, out), true);
        return "picture";
    }

    /** The person: face, name, and what they are on the server (not focusable: nothing to do on it). */
    private View header(Store.Server s, Profiles.Profile me) {
        LinearLayout c = kit.card(24, 30, null);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(android.view.Gravity.CENTER_VERTICAL);
        c.addView(ui.avatar(me.name, Profiles.colour(a, me), 72, 34, 0), new LinearLayout.LayoutParams(px(72), px(72)));
        LinearLayout info = kit.vcol();
        TextView name = ui.text(me.name, 28, Look.TEXT, 700);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(name);
        ServerCheck.Status st = ServerCheck.status(s);
        String role = st != null && st.role != null && !st.role.isEmpty() ? st.role + " on " : "On ";
        String how = Auth.webSignedIn(s) ? "fully signed in" : "signed in with a code";
        info.addView(ui.text(role + s.displayName() + " · " + how, 18, Look.MUTED, 400));
        LinearLayout.LayoutParams il = SettingsKit.weight();
        il.leftMargin = px(24);
        c.addView(info, il);
        return c;
    }

    // ---- signed-in devices ---------------------------------------------------------------------------------------

    /**
     * Where this account is signed in with an app, read from RomM after the page is up: this device first (its own Sign
     * out is the button below), then each other one with Sign out. Only this account's own devices: RomM lists no one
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
                if (!Ui.alive(a) || a.section != SettingsActivity.PROFILE || list.getParent() == null) return;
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
}
