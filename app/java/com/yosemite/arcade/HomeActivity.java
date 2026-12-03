package com.yosemite.arcade;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Where Arcade TV starts (the TV's home screen launches this). With a server it shows nothing itself and goes
 * straight to the screen picked in Settings (the library, unless changed). Without one it is the first-run screen
 * (board "Setup"): "Where is your RomM server?" with the servers found on this network (and any saved ones), Type an
 * address, Next, and three step cards; Next goes on to the code sign-in (SignInActivity), then the library.
 */
public class HomeActivity extends TvActivity {

    private static final int REQ_SIGNIN = 2;

    private Store store;
    private Discovery discovery;
    private ToolsUi t;
    private LibraryUi ui;
    private LinearLayout list;
    private TextView line, next;
    private View typedRow, searching;
    private TextView searchingSub;
    private final List<Choice> choices = new ArrayList<>();
    private Choice picked;
    private int found;
    private boolean scanDone;
    private String scanNote;

    /** One server you can pick: a saved one, one found on the network, or one you typed. */
    private static final class Choice {
        Store.Server saved;
        Romm.Probe probe;
        String title, sub;
        /** For found / typed servers: the parts of the line under the name. */
        String addr, version, of;
        int consoles;
        View row;
        TextView titleView, subView, mark;

        String line() {
            StringBuilder b = new StringBuilder(addr);
            if (version != null && !version.isEmpty()) b.append(" · RomM ").append(version);
            if (consoles > 0) b.append(" · ").append(consoles).append(consoles == 1 ? " console" : " consoles");
            if (of != null) b.append(" · another address of ").append(of);
            return b.toString();
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        if (store.active() == null) setup();
        else go();
    }

    @Override
    protected void onDestroy() {
        if (discovery != null) discovery.cancel();
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_SIGNIN) return;
        if (result == RESULT_OK) { go(); return; }
        if (result == SignInActivity.RESULT_WEB) {
            // RomM's own web sign-in (password or its phone QR) in the website view
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            finish();
            return;
        }
        // Back from the code screen: pick another server here (the one picked stays saved)
        if (next == null) { setup(); return; }
        if (!scanDone) scan(); // the search stopped when the code screen opened
        next.requestFocus();
    }

    @Override
    public void onBackPressed() {
        if (discovery != null) discovery.cancel();
        super.onBackPressed();
    }

    private void go() {
        if (discovery != null) discovery.cancel();
        int start = store.startScreen();
        if (start == 1) {
            // RomM's website on top of the library, so Back from it lands in the library
            startActivity(new Intent(this, LibraryActivity.class));
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } else {
            startActivity(new Intent(this, LibraryActivity.class));
            if (start == 2) startActivity(new Intent(this, SettingsActivity.class));
        }
        // For testing over adb, in debug mode only: `am start -n com.yosemite.arcade/.HomeActivity --ei rom 123`
        // opens that game's page (the other screens can't be started from outside the app).
        // test hook (debug mode only): --es playing "Name|Game|romId|platform|container" shows that entry in the
        // library's "Playing now on your server" row, as if another user had opened a game to others
        // test hook (debug mode only): --es token <RomM device token> signs this TV in as that token's user
        // (web sign-in cookies are dropped first), to try a second player without typing a password
        String token = getIntent().getStringExtra("token");
        if (token != null && !token.isEmpty() && store.debug() && store.active() != null) {
            Auth.signOut(this);
            store.setToken(store.active().id, token);
            Auth.load(this);
        }
        String playing = getIntent().getStringExtra("playing");
        if (playing != null && store.debug()) LibraryActivity.debugPlaying = playing;
        int rom = getIntent().getIntExtra("rom", 0);
        if (rom > 0 && store.debug()) Library.openPage(this, rom);
        finish();
    }

    // ---- the first-run screen ------------------------------------------------------------------------------

    private void setup() {
        t = new ToolsUi(this);
        ui = t.ui;
        int in = ui.inset();
        FrameLayout content = t.frame("OK", "Choose", "Back", "Leave Arcade TV");
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(ScrollView.OVER_SCROLL_NEVER);
        sv.setClipChildren(false);
        sv.setFillViewport(true);
        content.addView(sv, ToolsUi.fill());
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(t.px(96), t.px(140), t.px(96), t.px(40));
        sv.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // logo, eyebrow, the question, what to do
        FrameLayout logo = new FrameLayout(this);
        logo.setBackground(ui.round(Look.ACCENT, 24));
        logo.addView(ui.iconView(Icons.I.PAD, Look.WHITE, 48), new FrameLayout.LayoutParams(t.px(48), t.px(48), Gravity.CENTER));
        col.addView(logo, new LinearLayout.LayoutParams(t.px(96), t.px(96)));
        col.addView(ui.eyebrow("Welcome"), centered(18));
        TextView h = ui.text("Where is your RomM server?", 64, Look.TEXT, 700);
        h.setGravity(Gravity.CENTER);
        Look.lineHeight(h, 1f);
        col.addView(h, centered(18));
        line = t.body("");
        line.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(t.px(800), ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.topMargin = t.px(18);
        col.addView(line, ll);

        // the servers to pick from, then Type an address
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        list.setClipToPadding(false);
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(t.px(800) + 2 * in, ViewGroup.LayoutParams.WRAP_CONTENT);
        xl.topMargin = t.px(18 + 24) - in;
        col.addView(list, xl);
        for (Store.Server s : store.servers()) {
            Choice c = new Choice();
            c.saved = s;
            c.title = s.name == null || s.name.trim().isEmpty() ? "RomM" : s.name.trim();
            c.sub = s.summary() + " · saved on this TV";
            addChoice(c);
        }
        searching = searchingRow();
        list.addView(searching, rowLp());
        typedRow = row("Type an address", "http://… or https://…", true, this::typeAddress, null);
        list.addView(typedRow, rowLp());

        next = ui.button(LibraryUi.PRIMARY, "Next", null, this::next);
        LinearLayout.LayoutParams nl = (LinearLayout.LayoutParams) next.getLayoutParams();
        nl.topMargin = t.px(18 + 20) - 2 * in;
        nl.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(next, nl);

        // the three steps of the set-up
        LinearLayout steps = new LinearLayout(this);
        String[][] st = {{"Pick your server", "Found on this network, or type its address"},
                {"Approve this TV", "Scan a code with your phone; no password on the TV"},
                {"Your library", "Your games, ready to play"}};
        for (int i = 0; i < st.length; i++) {
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (i > 0) sl.leftMargin = t.px(24);
            steps.addView(step(i + 1, st[i][0], st[i][1]), sl);
        }
        LinearLayout.LayoutParams stl = new LinearLayout.LayoutParams(t.px(1100), ViewGroup.LayoutParams.WRAP_CONTENT);
        stl.topMargin = t.px(18 + 40) - in;
        col.addView(steps, stl);

        if (!choices.isEmpty()) pick(choices.get(0), false);
        showLine();
        (choices.isEmpty() ? typedRow : choices.get(0).row).requestFocus();
        scan();
    }

    private LinearLayout.LayoutParams centered(float top) {
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        l.topMargin = t.px(top);
        l.gravity = Gravity.CENTER_HORIZONTAL;
        return l;
    }

    /** Rows are 14 apart on the board; their focus insets (7 + 7) already make that gap. */
    private LinearLayout.LayoutParams rowLp() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /** A server row (.srow, 104 high): name (26) over its address (18 MUTED), a "Picked" mark, the chevron. */
    private View row(String title, String sub, boolean placeholder, Runnable click, Choice c) {
        int in = ui.inset();
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(t.px(28) + in, t.px(10) + in, t.px(28) + in, t.px(10) + in);
        r.setMinimumHeight(t.px(104) + 2 * in);
        r.setBackground(Look.control(this, ui.round(Look.CARD, 18), 18));
        Look.noShadow(r);
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView tt = ui.text(title, 26, placeholder ? Look.DIM : Look.TEXT, 500);
        tt.setSingleLine(true);
        tt.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(tt);
        TextView ss = ui.text(sub, 18, Look.MUTED, 400);
        ss.setSingleLine(true);
        ss.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(ss, ToolsUi.top(t.px(4)));
        r.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView mark = ui.text("", 18, Look.GREEN, 700);
        mark.setVisibility(View.GONE);
        LinearLayout.LayoutParams ml = LibraryUi.wrap();
        ml.leftMargin = t.px(14);
        ml.gravity = Gravity.CENTER_VERTICAL;
        r.addView(mark, ml);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(t.px(26), t.px(26));
        cl.leftMargin = t.px(14);
        r.addView(ui.iconView(Icons.I.CHEV, Look.MUTED, 26), cl);
        ui.clickable(r, click);
        ui.lift(r);
        if (c != null) { c.titleView = tt; c.subView = ss; c.mark = mark; }
        return r;
    }

    /** While the network is searched: a quiet row that can't be picked. */
    private View searchingRow() {
        int in = ui.inset();
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(t.px(28) + in, t.px(10) + in, t.px(28) + in, t.px(10) + in);
        r.setMinimumHeight(t.px(104) + 2 * in);
        android.graphics.drawable.LayerDrawable bg = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{Look.outline(this, Look.KEY, 18, 1)});
        bg.setLayerInset(0, in, in, in, in);
        r.setBackground(bg);
        r.setFocusable(false);
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(ui.text("Searching this network…", 26, Look.DIM, 500));
        searchingSub = ui.text("RomM servers show up here as they answer", 18, Look.DIM, 400);
        labels.addView(searchingSub, ToolsUi.top(t.px(4)));
        r.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return r;
    }

    /** A step card: number in a 40 px circle (filled for the step you're on), title 21/700, line 17 MUTED. */
    private View step(int n, String title, String sub) {
        LinearLayout c = new LinearLayout(this);
        c.setBackground(ui.round(Look.CARD, 24));
        c.setPadding(t.px(24), t.px(22), t.px(24), t.px(22));
        TextView num = ui.text(String.valueOf(n), 18, n == 1 ? Look.PAGE_DARK_TEXT : Look.MUTED, 700);
        num.setGravity(Gravity.CENTER);
        if (n == 1) num.setBackground(Look.oval(Look.TEXT));
        else {
            android.graphics.drawable.GradientDrawable ring = Look.oval(0);
            ring.setStroke(t.px(2), Look.FAINT);
            num.setBackground(ring);
        }
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(t.px(40), t.px(40));
        nl.gravity = Gravity.TOP;
        c.addView(num, nl);
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.addView(ui.text(title, 21, Look.TEXT, 700));
        TextView s = ui.text(sub, 17, Look.MUTED, 400);
        Look.lineHeight(s, 1.4f);
        text.addView(s, ToolsUi.top(t.px(4)));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tl.leftMargin = t.px(16);
        c.addView(text, tl);
        return c;
    }

    private void addChoice(final Choice c) {
        c.row = row(c.title, c.sub, false, () -> {
            pick(c, true);
            next.requestFocus();
        }, c);
        int at = list.indexOfChild(searching);
        if (at < 0) at = list.indexOfChild(typedRow);
        if (at < 0) at = list.getChildCount();
        list.addView(c.row, at, rowLp());
        choices.add(c);
    }

    private void pick(Choice c, boolean say) {
        picked = c;
        for (Choice x : choices) {
            if (x.mark == null) continue;
            x.mark.setText(x == c ? "● Picked" : "");
            x.mark.setVisibility(x == c ? View.VISIBLE : View.GONE);
        }
        if (say) Toasts.show(this, c.title + " picked", Toasts.OK);
    }

    private void showLine() {
        if (line == null) return;
        String then = " You sign in on the next screen with a code from your phone.";
        int saved = store.servers().size();
        String s;
        if (found == 1) s = "Arcade TV found one on this network. Pick it, or type an address." + then;
        else if (found > 1) s = "Arcade TV found " + found + " on this network. Pick yours, or type an address." + then;
        else if (!scanDone) s = (saved > 0 ? "Pick a saved server, or wait while Arcade TV looks for RomM on this network. "
                : "Arcade TV is looking for RomM on this network. Pick it when it shows up, or type an address.") + then;
        else if (scanNote != null) s = scanNote + " Type your server's address instead, like 192.168.1.20:8080." + then;
        else s = (saved > 0 ? "No other RomM server answered on this network. Pick a saved one, or type an address."
                : "No RomM server answered on the usual ports. Type its address instead, like 192.168.1.20:8080.") + then;
        line.setText(s);
    }

    // ---- finding servers ---------------------------------------------------------------------------------------

    private void scan() {
        discovery = new Discovery(this);
        discovery.start(new Discovery.Listener() {
            @Override public void onFound(Romm.Probe p) { foundServer(p); }
            @Override public void onProgress(int pct) {
                if (searchingSub != null) searchingSub.setText("Looked at " + pct + "% of this network");
            }
            @Override public void onDone(int n, String note) {
                scanDone = true;
                scanNote = note;
                if (searching != null && searching.getParent() != null) list.removeView(searching);
                showLine();
            }
        });
    }

    private void foundServer(Romm.Probe p) {
        // already listed (saved, or typed in the meantime)?
        for (Choice c : choices) {
            if (c.saved != null && (p.base.equalsIgnoreCase(c.saved.local) || p.base.equalsIgnoreCase(c.saved.remote))) return;
            if (c.probe != null && c.probe.base.equalsIgnoreCase(p.base)) return;
        }
        found++;
        Choice c = fromProbe(p);
        boolean first = picked == null;
        boolean focusWasTyped = typedRow.isFocused();
        addChoice(c);
        if (first) {
            pick(c, false);
            if (!focusWasTyped || choices.size() == 1) c.row.requestFocus();
        }
        showLine();
        describe(c);
    }

    private Choice fromProbe(Romm.Probe p) {
        Choice c = new Choice();
        c.probe = p;
        Store.Server same = store.byFingerprint(p.fingerprint);
        c.title = same != null ? same.name : "RomM";
        c.addr = Romm.shortForm(p.base);
        c.version = shortVersion(p.version);
        c.of = same != null ? same.name : null;
        c.sub = c.line();
        return c;
    }

    private static String shortVersion(String v) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+\\.\\d+)").matcher(v == null ? "" : v);
        return m.find() ? m.group(1) : v == null || v.isEmpty() ? "" : v;
    }

    /** In the background: the server's name on the network ("RomM on Yosemite") and how many consoles it has. */
    private void describe(final Choice c) {
        final Romm.Probe p = c.probe;
        Library.WORK.execute(() -> {
            String host = hostName(p.base);
            int consoles = consoleCount(p.base);
            runOnUiThread(() -> {
                if (isFinishing() || c.titleView == null) return;
                if (host != null && c.title.equals("RomM")) {
                    c.title = "RomM on " + host;
                    c.titleView.setText(c.title);
                }
                if (consoles > 0) {
                    c.consoles = consoles;
                    c.sub = c.line();
                    c.subView.setText(c.sub);
                }
            });
        });
    }

    /** The name the network gives the server's address (Yosemite), or null when it has none. */
    private static String hostName(String base) {
        try {
            String h = Romm.host(base);
            if (h == null || h.isEmpty()) return null;
            if (!h.matches("[0-9.]+")) return nice(h);
            String name = InetAddress.getByName(h).getCanonicalHostName();
            if (name == null || name.equals(h) || name.matches("[0-9.]+")) return null;
            return nice(name);
        } catch (Exception e) {
            return null;
        }
    }

    private static String nice(String host) {
        String first = host.split("\\.")[0];
        if (first.isEmpty() || first.equalsIgnoreCase("localhost") || first.equalsIgnoreCase("www")) return null;
        return first.substring(0, 1).toUpperCase(Locale.US) + first.substring(1);
    }

    /** Consoles in the library, from RomM's public heartbeat (0 when unknown). */
    private static int consoleCount(String base) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + "/api/heartbeat").openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(3000);
            if (c.getResponseCode() != 200) return 0;
            JSONObject hb = new JSONObject(Romm.read(c.getInputStream()));
            JSONObject fs = hb.optJSONObject("FILESYSTEM");
            JSONArray plats = fs == null ? null : fs.optJSONArray("FS_PLATFORMS");
            return plats == null ? 0 : plats.length();
        } catch (Exception e) {
            return 0;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ---- type an address ------------------------------------------------------------------------------------

    private void typeAddress() {
        final EditText in = Ui.input(this, "192.168.1.20:8080 or romm.example.com", "");
        in.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        in.setImeOptions(EditorInfo.IME_ACTION_DONE);
        LinearLayout box = Ui.dialogBox(this);
        box.addView(Ui.text(this, "Your server's address at home (http) or on the internet (https). Arcade TV tries both "
                + "when you leave out http:// or https://.", 15, Ui.MUTED));
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        il.topMargin = Look.px(this, 14);
        box.addView(in, il);
        final Dlg d = Ui.showForm(Ui.dialog(this, "Type an address")
                .setView(box)
                .setPositiveButton("Check", (dlg, w) -> check(in.getText().toString()))
                .setNegativeButton("Cancel", null));
        in.setOnEditorActionListener((v, action, e) -> {
            boolean done = action == EditorInfo.IME_ACTION_DONE
                    || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER && e.getAction() == KeyEvent.ACTION_UP);
            if (!done) return false;
            d.dismiss();
            check(in.getText().toString());
            return true;
        });
        // the keyboard comes up at once: typing is the only thing to do here
        in.post(() -> Ui.press(in));
    }

    /** Resolve what was typed in the background; a RomM server joins the list, picked. */
    private void check(final String input) {
        if (input == null || input.trim().isEmpty()) return;
        final Dlg wait = Ui.dialog(this, "Checking…").setMessage(Romm.clean(input)).setCancelable(false).show();
        new Thread(() -> {
            final Romm.Probe p = Romm.resolve(input);
            runOnUiThread(() -> {
                wait.dismiss();
                if (isFinishing()) return;
                if (!p.isRomm) {
                    Ui.dialog(this, "Couldn't use that address")
                            .setMessage(p.error == null ? "Nothing answered." : p.error)
                            .setPositiveButton("OK", null).show();
                    return;
                }
                Choice have = null;
                for (Choice c : choices) {
                    if (c.probe != null && c.probe.base.equalsIgnoreCase(p.base)) have = c;
                    if (c.saved != null && (p.base.equalsIgnoreCase(c.saved.local) || p.base.equalsIgnoreCase(c.saved.remote))) have = c;
                }
                if (have == null) {
                    have = fromProbe(p);
                    addChoice(have);
                    describe(have);
                }
                pick(have, true);
                next.requestFocus();
            });
        }, "arcade-check").start();
    }

    // ---- next: save the server, then the code sign-in --------------------------------------------------------

    private void next() {
        if (picked == null) {
            Toasts.show(this, "Pick your server first, or type its address", Toasts.WARN);
            typedRow.requestFocus();
            return;
        }
        if (picked.saved != null) {
            // a server this TV already knows: use it (the library asks for a sign-in when it needs one)
            store.setActive(picked.saved.id);
            go();
            return;
        }
        final Romm.Probe p = picked.probe;
        final boolean local = Romm.isLocalUrl(p.base);
        Store.Server known = store.byAddress(p.base);
        if (known != null) { use(known); return; }
        final Store.Server same = store.byFingerprint(p.fingerprint);
        if (same != null && (local ? same.local == null : same.remote == null)) {
            Ui.dialog(this, "Same server?")
                    .setMessage("This looks like " + same.name + ". Save " + Romm.shortForm(p.base) + " as its "
                            + (local ? "home-network" : "away (internet)") + " address? At home Arcade TV then uses "
                            + "the faster home address by itself.")
                    .setPositiveButton("Yes, link them", (d, w) -> {
                        if (local) same.local = p.base; else same.remote = p.base;
                        store.save(same);
                        use(same);
                    })
                    .setNegativeButton("No, it's a different server", (d, w) -> saveNew(p, local))
                    .show();
            return;
        }
        saveNew(p, local);
    }

    private void saveNew(Romm.Probe p, boolean local) {
        String name = picked.title.startsWith("RomM on ") ? picked.title.substring("RomM on ".length()) : "RomM";
        Store.Server s = store.newServer(name);
        if (local) s.local = p.base; else s.remote = p.base;
        s.fingerprint = p.fingerprint;
        store.save(s);
        use(s);
    }

    private void use(Store.Server s) {
        if (discovery != null) discovery.cancel();
        store.setActive(s.id);
        startActivityForResult(new Intent(this, SignInActivity.class).putExtra(SignInActivity.EXTRA_SETUP, true), REQ_SIGNIN);
    }
}
