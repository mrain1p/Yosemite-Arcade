package com.yosemite.arcade;

import android.content.Intent;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Settings › Streaming & picture (board SettingsStreaming): Play together's state, the picture choices for games you
 * start, Resume, "Are you still playing?", stats, and the Connection card (ServerCheck's numbers, NetState's word).
 */
final class SettingsStreaming extends SettingsPage {

    SettingsStreaming(SettingsActivity a) { super(a); }

    @Override
    String build(SettingsKit.Col col) {
        Store.Server active = store.active();
        if (active != null) a.checkServer(active);

        boolean visible = !store.hidden(), open = store.playWithOthers();
        SpannableStringBuilder v = new SpannableStringBuilder();
        span(v, visible ? "Visible" : "Hidden", visible ? Look.GREEN : Look.MUTED);
        span(v, "  ·  ", Look.FAINT);
        span(v, "Others can join: " + (open ? "Open" : "Closed"), open ? Look.GREEN : Look.MUTED);
        kit.add(col, key("together", kit.link("Play together", "Visibility and who can join your games are set there, on your profile card",
                v, 84, () -> a.startActivity(new Intent(a, TogetherActivity.class)))), true);

        if (Device.tv(a)) { // a TV's own picture mode: a phone or tablet has none to switch (Ui.applyDisplayMode)
            kit.add(col, kit.choice("mode", is4k() ? "Picture on this 4K TV" : "Picture on 4K TVs", "Streams arrive at 1080p or 720p either way. "
                    + "1080p keeps the menus at 60 fps.", new String[]{"1080p, quicker menus", "4K, the TV's own"}, store.hd1080() ? 0 : 1, i -> {
                store.setHd1080(i == 0);
                Ui.applyDisplayMode(a);
            }), false);
            // how far in from the edges the app keeps (Look.SAFE_X / SAFE_Y): a TV that zooms its picture cuts them
            boolean standard = Look.SAFE_X == Look.EDGE_X && Look.SAFE_Y == Look.EDGE_Y;
            kit.add(col, key("edges", kit.link("Screen edges", "Text or buttons cut off at the sides, top or bottom? Fit the app to this TV",
                    standard ? "Standard" : "Fitted to this TV", 84, () -> a.startActivity(new Intent(a, ScreenEdgesActivity.class)))), true);
        }

        kit.add(col, kit.choice("streampic", "Stream picture", "For games you start. 720p helps on weak Wi-Fi and slow connections; "
                + "the picture is a little softer. In someone else's game their choice counts. Used from the next game.",
                new String[]{"1080p, sharpest", "720p, half the data"}, store.streamHeight() == 720 ? 1 : 0,
                i -> store.setStreamHeight(i == 1 ? 720 : 1080)), false);

        kit.add(col, kit.choice("streamq", "Picture quality", "How much data the picture gets, for games you start. Sharper shows more detail "
                + "in fast scenes and needs " + (Device.tv(a) ? "strong Wi-Fi or a network cable" : "strong Wi-Fi")
                + "; Lighter helps when the picture stutters. In someone else's game their choice counts. "
                + (Device.touch(a) ? "Not used on mobile data. " : "") + "Used from the next game.",
                new String[]{"Lighter", "Standard", "Sharper"}, store.streamQuality(), i -> store.setStreamQuality(i)), false);

        if (Device.touch(a)) { // a phone or tablet can be on mobile data; a TV never is
            kit.add(col, kit.choice("mobilepic", "On mobile data", "Used on mobile data and other metered connections, such as a "
                    + "phone's hotspot. A game uses up to 3.6 GB an hour at 720p and up to 7 GB at 1080p, often much less. "
                    + "Used from the next game.", new String[]{"720p, half the data", "1080p, sharpest"},
                    store.mobileHeight() == 1080 ? 1 : 0, i -> store.setMobileHeight(i == 1 ? 1080 : 720)), false);
        }

        kit.add(col, kit.choice("resume", "When you press Resume", "Straight in: the newest save state, and the start screen only "
                + "when there's a choice (a newer in-game save). Always ask: pick a save state, an in-game save or a fresh start each time.",
                new String[]{"Go straight in", "Always ask"}, store.resumeAsks() ? 1 : 0, i -> store.setResumeAsks(i == 1)), false);

        stillPlayingCard(col);

        kit.add(col, kit.choice("stats", "Stats on screen while you play", "A pill top left, or the full panel",
                new String[]{"Off", "Simple", "Detailed"}, Math.max(0, Math.min(2, store.statsLevel())), i -> store.setStatsLevel(i)), false);

        kit.add(col, key("test", connection(active)), true);
        return "together";
    }

    /**
     * "Are you still playing?": how long a game may go untouched before it asks (IdleWatch). On by default; Never
     * needs a second yes, and falls back to the choice before when that is not given. Debug mode adds 1 minute.
     */
    private void stillPlayingCard(SettingsKit.Col col) {
        final boolean debug = store.debug();
        final int[] minutes = new int[IdleWatch.MINUTES.length + (debug ? 1 : 0)];
        final String[] names = new String[minutes.length];
        if (debug) { minutes[0] = 1; names[0] = "1 min (test)"; }
        System.arraycopy(IdleWatch.MINUTES, 0, minutes, debug ? 1 : 0, IdleWatch.MINUTES.length);
        System.arraycopy(IdleWatch.NAMES, 0, names, debug ? 1 : 0, IdleWatch.NAMES.length);
        int at = Store.indexOf(minutes, store.stillPlayingMinutes(), debug ? 1 : 0);
        final int[] was = {at};
        kit.add(col, kit.choice("stillplaying", "Are you still playing?", "A game nobody has touched for this long asks, then saves and "
                + "quits two minutes later. Not asked while someone else is in your game.", names, at, i -> {
            if (i == was[0]) return;
            if (minutes[i] != 0) { was[0] = i; store.setStillPlayingMinutes(minutes[i]); return; }
            final int back = was[0];
            // the section may have been built again under the dialog (a server check ending, the phone turned): the
            // answer draws it again from the store, never presses a pill that is gone (ST-D4)
            final Runnable undo = () -> a.renderBody("stillplaying_" + back, false);
            Ui.dialog(a, "Never ask?")
                    .setMessage("A game left running keeps its console busy until someone closes it: nobody else on your "
                            + "server can play there meanwhile, also after " + (Device.tv(a) ? "the TV" : Device.here(a)) + " is switched off.")
                    .setPositiveButton("Keep asking", (d, w) -> undo.run())
                    .setNegativeButton("Never ask", (d, w) -> { was[0] = i; store.setStillPlayingMinutes(0); a.renderBody("stillplaying_" + i, false); })
                    .setOnCancelListener(d -> undo.run())
                    .setPrimaryFirst(true)
                    .show();
        }), false);
    }

    /** The Connection card: the server check's answer times and the network's word; OK opens the connection test. */
    private View connection(Store.Server active) {
        ServerCheck.Status st = ServerCheck.status(active);
        LinearLayout conn = kit.card(28, 30, () -> a.startActivity(new Intent(a, ConnectionTestActivity.class)));
        boolean n = Look.narrow(a); // upright: the numbers under the title, "Details" under them
        conn.setOrientation(n ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        conn.setGravity(n ? Gravity.START : Gravity.CENTER_VERTICAL);
        conn.addView(kit.titled("Connection", 24, st != null && st.checkedAt > 0 ? "Checked " + SettingsKit.time(a, st.checkedAt) : "Not checked yet", 18, 4));
        LinearLayout nums = kit.hrow();
        if (active != null && active.local != null) nums.addView(metric("Home", st, true));
        if (active != null && active.remote != null) nums.addView(metric("Away", st, false));
        NetState now = NetState.now(a);
        String net = now.word();
        nums.addView(metricView(now.wired || net.equals("mobile data") ? "Network" : "Wi-Fi", net,
                net.equals("weak") || net.equals("offline") ? Look.AMBER : Look.TEXT));
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        if (n) nl.topMargin = px(14);
        else nl.leftMargin = px(40);
        conn.addView(nums, nl);
        LinearLayout more = n ? kit.hrow() : conn;
        if (!n) conn.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        more.addView(ui.text("Details", 18, Look.MUTED, 400));
        LinearLayout.LayoutParams chl = new LinearLayout.LayoutParams(px(22), px(22));
        chl.leftMargin = px(8);
        more.addView(ui.iconView(Icons.I.CHEV, Look.MUTED, 22), chl);
        if (n) {
            LinearLayout.LayoutParams ml = LibraryUi.wrap();
            ml.topMargin = px(12);
            conn.addView(more, ml);
        }
        return conn;
    }

    private View metric(String label, ServerCheck.Status st, boolean home) {
        int ms = st == null || st.checkedAt == 0 ? -2 : home ? st.homeMs : st.awayMs;
        String v = ms == -2 ? "…" : ms < 0 ? "no answer" : ms + " ms";
        int c = ms == -2 ? Look.DIM : ms < 0 ? Look.MUTED : ms > 100 ? Look.AMBER : Look.GREEN;
        return metricView(label, v, c);
    }

    private View metricView(String label, String value, int color) {
        LinearLayout m = kit.vcol();
        TextView l = ui.text(label, 14, Look.LAVENDER, 700);
        Look.caps(l, .14f);
        m.addView(l);
        TextView v = ui.text(value, 28, color, 700);
        LinearLayout.LayoutParams vl = LibraryUi.wrap();
        vl.topMargin = px(6);
        m.addView(v, vl);
        LinearLayout.LayoutParams p = LibraryUi.wrap();
        p.rightMargin = px(40);
        m.setLayoutParams(p);
        return m;
    }

    private static void span(SpannableStringBuilder b, String s, int color) {
        int st = b.length();
        b.append(s);
        b.setSpan(new ForegroundColorSpan(color), st, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new StyleSpan(Typeface.BOLD), st, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private boolean is4k() {
        try {
            for (android.view.Display.Mode m : a.getWindowManager().getDefaultDisplay().getSupportedModes())
                if (m.getPhysicalWidth() > 1920) return true;
        } catch (Exception ignored) { }
        return false;
    }
}
