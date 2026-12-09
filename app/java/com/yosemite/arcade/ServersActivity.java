package com.yosemite.arcade;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Adding or editing a server (board ServerEdit), full screen: name, home address and away address, each address with
 * its own http / https switch; Save, Remove this server; a card that says what Save checks, filled in live as the
 * addresses are typed. When adding, Yosemite Arcade also looks for RomM on this network and lists what it finds.
 * Opened from Settings › Server & sign-in (EXTRA_EDIT = a server id, EXTRA_ADD), and for first-time setup (no server
 * yet). Opened with neither while servers exist (the website view's "Servers"), it hands over to Settings, which
 * lists them.
 */
public class ServersActivity extends TvActivity {

    static final String EXTRA_EDIT = "edit"; // a saved server's id
    static final String EXTRA_ADD = "add";

    private static final String[] SCHEMES = {"http://", "https://"};

    private Store store;
    private LibraryUi ui;
    private SettingsKit kit;
    private Discovery discovery;
    private Store.Server target;   // null: adding
    private boolean firstRun;

    private Field name, home, away;
    private TextView save;
    private LinearLayout checkCard, checkLines;
    private SettingsKit.Col found;
    private TextView foundStatus;
    private int foundCount;
    private boolean touched;       // a key was pressed: found servers no longer take focus by themselves
    private boolean saving;

    private final Handler main = new Handler(Looper.getMainLooper());
    private int gen;               // the newest check; older answers are dropped
    private Result[] last;         // the newest check's answers (home, away), null while it runs
    private String lastFor = "";   // the addresses that check was for
    private final Runnable recheck = () -> runCheck(null);

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        String id = getIntent().getStringExtra(EXTRA_EDIT);
        target = id == null ? null : store.server(id);
        boolean add = getIntent().getBooleanExtra(EXTRA_ADD, false) || store.servers().isEmpty();
        if (target == null && !add) {
            // the server list lives in Settings › Server & sign-in now
            startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SECTION, "server"));
            finish();
            return;
        }
        firstRun = store.servers().isEmpty();
        ui = new LibraryUi(this);
        kit = new SettingsKit(this);
        discovery = new Discovery(this);
        // the keyboard opens when you press OK on a field, never by itself (it would cover the form)
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        build();
        if (target != null) runCheck(null);
        else scan();
    }

    @Override
    protected void onDestroy() {
        if (discovery != null) discovery.cancel();
        main.removeCallbacksAndMessages(null);
        gen++;
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // Back leaves without saving (the hints bar says so)
        if (discovery != null) discovery.cancel();
        setResult(store.active() == null ? RESULT_CANCELED : RESULT_OK);
        super.onBackPressed();
    }

    @Override
    protected boolean keys(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) touched = true;
        // Right on an address field goes to its http / https switch (the field would only move its text cursor)
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT && home != null) {
            View f = getCurrentFocus();
            for (Field fl : new Field[]{home, away}) {
                if (f == fl.edit && fl.seg != null) {
                    fl.seg.getChildAt(Math.max(0, Math.min(fl.seg.getChildCount() - 1, fl.scheme))).requestFocus();
                    return true;
                }
            }
        }
        // Up / Down on a field move between fields at once (the field would first move its cursor to the start / end:
        // one press seemed lost)
        if (e.getAction() == KeyEvent.ACTION_DOWN && home != null
                && (e.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN || e.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP)) {
            View f = getCurrentFocus();
            if (f == name.edit || f == home.edit || f == away.edit) {
                View next = f.focusSearch(e.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN : View.FOCUS_UP);
                if (next != null) next.requestFocus();
                return true;
            }
        }
        return super.keys(e);
    }

    // ---- the screen ------------------------------------------------------------------------------------------

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        root.setClipChildren(false);
        LinearLayout content = kit.hrow();
        content.setGravity(Gravity.TOP);
        content.setPadding(kit.px(96), 0, 0, 0);

        // left: what this is
        LinearLayout left = kit.vcol();
        left.setPadding(0, kit.px(96), 0, 0);
        this.content = content;
        this.left = left;
        left.addView(ui.eyebrow(firstRun ? "Welcome" : "Server & sign-in"));
        String title = target != null ? target.displayName() : firstRun ? "Connect to RomM" : "Add a server";
        TextView h1 = ui.text(title, 56, Look.TEXT, 700);
        Look.lineHeight(h1, 1.05f);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.topMargin = kit.px(10);
        left.addView(h1, hl);
        String body = target != null
                ? "Name is optional. Pick http or https for each address; Save checks both answer and belong to the same server."
                : (firstRun ? "Yosemite Arcade plays your RomM library on " + Device.here(this) + ". " : "")
                + "Pick a server found on this network, or type its address. Fill in one address or both: at home Yosemite Arcade "
                + "uses the home address whenever it answers, the away address everywhere else.";
        TextView bt = ui.text(body, 22, Look.MUTED, 400);
        Look.lineHeight(bt, 1.45f);
        LinearLayout.LayoutParams bl = LibraryUi.wrap();
        bl.topMargin = kit.px(18);
        left.addView(bt, bl);
        if (firstRun) {
            TextView next = ui.text(Device.say(this, "You sign in afterwards, with your phone.", "You sign in afterwards."), 19, Look.DIM, 400);
            Look.lineHeight(next, 1.4f);
            LinearLayout.LayoutParams nl = LibraryUi.wrap();
            nl.topMargin = kit.px(18);
            left.addView(next, nl);
        }
        content.addView(left, new LinearLayout.LayoutParams(kit.px(560), ViewGroup.LayoutParams.WRAP_CONTENT));

        // right: the form
        SettingsKit.Scroll scroll = new SettingsKit.Scroll(this);
        this.scroll = scroll;
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        sl.leftMargin = kit.px(56);
        content.addView(scroll, sl);
        SettingsKit.follow(this, scroll);
        SettingsKit.Col col = kit.column(12);
        col.v.setPadding(0, kit.px(96), kit.px(96), kit.px(60));
        this.col = col.v;

        if (target == null) {
            found = kit.column(12);
            TextView head = ui.text("On this network", 18, Look.LAVENDER, 700);
            Look.caps(head, .14f);
            kit.add(found, head, false);
            foundStatus = ui.text("Looking for RomM…", 19, Look.MUTED, 400);
            kit.add(found, foundStatus, false, 6);
            kit.add(col, found.v, false);
            TextView typed = ui.text("Or type it", 18, Look.LAVENDER, 700);
            Look.caps(typed, .14f);
            kit.add(col, typed, false, 28);
        }

        String h = target != null ? target.local : null, a = target != null ? target.remote : null;
        name = field("Name", "Optional, like Living room", target == null ? "" : target.name, -1, EditorInfo.IME_ACTION_NEXT);
        home = field("Home address", "192.168.1.20:8080", h, 0, EditorInfo.IME_ACTION_NEXT);
        away = field("Away address", "romm.example.com", a, 1, EditorInfo.IME_ACTION_DONE);
        kit.add(col, name.row, true);
        kit.add(col, home.row, true);
        kit.add(col, away.row, true);

        save = ui.button(LibraryUi.PRIMARY, "Save", null, this::save);
        TextView remove = target == null ? null : ui.button(LibraryUi.DANGER, "Remove this server", null, this::remove);
        kit.add(col, kit.buttons(16, save, remove), true, 28);

        checkCard = kit.vcol();
        checkCard.setPadding(kit.px(36), kit.px(26), kit.px(30), kit.px(26));
        TextView ct = ui.text("When you press Save", 22, Look.TEXT, 700);
        checkCard.addView(ct);
        checkLines = kit.vcol();
        LinearLayout.LayoutParams cl = LibraryUi.wrap();
        cl.topMargin = kit.px(14);
        checkCard.addView(checkLines, cl);
        TextView foot = ui.text("If one doesn’t answer, it’s saved anyway and tried again later; two different servers are refused.",
                19, Look.MUTED, 400);
        Look.lineHeight(foot, 1.4f);
        LinearLayout.LayoutParams fl = LibraryUi.wrap();
        fl.topMargin = kit.px(10);
        checkCard.addView(foot, fl);
        kit.add(col, checkCard, false, 36);
        showChecks();

        scroll.addView(col.v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        this.root = root;
        this.remove = remove;
        ui.mountHints(root, content, hintPairs(null));
        hints = root.getChildAt(root.getChildCount() - 1);
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((old, now) -> showHints(now));
        // the http / https switch sits inside its field's row: Up / Down from it go to the fields, as from the field
        linkSwitch(home, name.edit, away.edit);
        linkSwitch(away, home.edit, save);
        // Down from the last field goes on to Save (a text field's own search found nothing below it and stayed)
        name.edit.setNextFocusDownId(idOf(home.edit));
        home.edit.setNextFocusDownId(idOf(away.edit));
        away.edit.setNextFocusDownId(idOf(save));
        save.setNextFocusUpId(idOf(away.edit));
        if (remove != null) remove.setNextFocusUpId(idOf(away.edit));
        arrange();
        setContentView(root);
        (target != null ? name : home).edit.requestFocus(); // adding: a server found on the network takes focus when it shows up
    }

    private FrameLayout root;
    private View hints, remove;
    private LinearLayout content, left, col;
    private SettingsKit.Scroll scroll;

    @Override
    public boolean turns() { return true; }

    /** The phone turned: the same fields (and what is typed in them) move to the form's arrangement; nothing is built again. */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (newForm) arrange();
    }

    /**
     * Sideways and on a TV: what this is at the left, the form at the right. Upright on a phone: one column that
     * scrolls, what this is above the form, both across the page.
     */
    private void arrange() {
        if (content == null) return;
        boolean n = Look.narrow(this);
        int edge = kit.px(Look.edge(this));
        boolean inCol = left.getParent() == col;
        if (n && !inCol) {
            content.removeView(left);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ll.bottomMargin = kit.px(32);
            col.addView(left, 0, ll);
        } else if (!n && inCol) {
            col.removeView(left);
            content.addView(left, 0, new LinearLayout.LayoutParams(kit.px(560), ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        content.setPadding(n ? 0 : kit.px(96), 0, 0, 0);
        left.setPadding(0, n ? 0 : kit.px(96), 0, 0);
        if (n) col.setPadding(edge, kit.px(48), edge, kit.px(60));
        else col.setPadding(0, kit.px(96), kit.px(96), kit.px(60));
        LinearLayout.LayoutParams sl = (LinearLayout.LayoutParams) scroll.getLayoutParams();
        sl.leftMargin = n ? 0 : kit.px(56);
        scroll.setLayoutParams(sl);
    }
    private String hintsFor = "";

    private static int idOf(View v) {
        if (v.getId() == View.NO_ID) v.setId(View.generateViewId());
        return v.getId();
    }

    private static void linkSwitch(Field f, View up, View down) {
        if (f.seg == null) return;
        for (int i = 0; i < f.seg.getChildCount(); i++) {
            f.seg.getChildAt(i).setNextFocusUpId(idOf(up));
            f.seg.getChildAt(i).setNextFocusDownId(idOf(down));
        }
    }

    /** The hints bar says what OK does on the focused item. */
    private String[] hintPairs(View f) {
        String back = firstRun ? "Leave setup" : "Server & sign-in, nothing saved";
        String ok = "Edit a field";
        if (f != null) {
            if (f == save) ok = "Save";
            else if (remove != null && f == remove) ok = "Remove this server";
            else if (isSwitch(f)) ok = "Switch http / https";
            else if (found != null && SettingsKit.inside(f, found.v)) ok = "Use this server";
            else if (f == home.edit || f == away.edit) return new String[]{"OK", ok, "Right", "http / https", "Back", back};
        }
        return new String[]{"OK", ok, "Back", back};
    }

    private boolean isSwitch(View f) {
        for (Field fl : new Field[]{home, away}) if (fl != null && fl.seg != null && SettingsKit.inside(f, fl.seg)) return true;
        return false;
    }

    private void showHints(View f) {
        if (root == null) return;
        String[] pairs = hintPairs(f);
        String key = android.text.TextUtils.join("|", pairs);
        if (key.equals(hintsFor)) return;
        hintsFor = key;
        int at = root.indexOfChild(hints);
        if (at >= 0) root.removeViewAt(at);
        hints = ui.hints(pairs);
        root.addView(hints, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.px(85), Gravity.BOTTOM));
    }

    // ---- fields ----------------------------------------------------------------------------------------------

    /** A row that shows the focus ring while its text field has focus (the http / https options ring themselves). */
    static final class FieldRow extends LinearLayout {
        private boolean lit;

        FieldRow(Context c) { super(c); }

        void light(boolean on) {
            lit = on;
            refreshDrawableState();
        }

        @Override protected int[] onCreateDrawableState(int extra) {
            int[] s = super.onCreateDrawableState(extra + 1);
            if (lit) mergeDrawableStates(s, new int[]{android.R.attr.state_focused});
            return s;
        }
    }

    /** One field: a label over the text; addresses also get an http / https switch at the right. */
    final class Field {
        final FieldRow row;
        final EditText edit;
        LinearLayout seg;
        int scheme = -1; // -1: not an address; 0 http, 1 https

        Field(String label, String hint, String value, int defaultScheme, int action) {
            row = new FieldRow(ServersActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setClipChildren(false);
            row.setClipToPadding(false);
            row.setBackground(Look.control(ServersActivity.this, ui.round(Look.CARD, 18), 18));
            Look.noShadow(row);
            int in = kit.in;
            row.setPadding(kit.px(28) + in, in, kit.px(28) + in, in);
            row.setMinimumHeight(kit.px(104) + 2 * in);

            LinearLayout labels = kit.vcol();
            labels.addView(ui.text(label, 18, Look.MUTED, 400));
            edit = new EditText(ServersActivity.this);
            edit.setSingleLine(true);
            edit.setBackground(null);
            edit.setPadding(0, kit.px(3), 0, 0);
            edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, kit.px(26));
            edit.setTypeface(Look.font(500));
            edit.setTextColor(Look.TEXT);
            edit.setHintTextColor(Look.FAINT);
            edit.setHint(hint);
            edit.setHighlightColor(Look.tint(Look.ACCENT) | 0x44000000);
            edit.setInputType(defaultScheme < 0 ? InputType.TYPE_CLASS_TEXT : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            edit.setImeOptions(action | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            String rest = value == null ? "" : value;
            if (defaultScheme >= 0) {
                scheme = value != null && value.startsWith("https://") ? 1 : value != null ? 0 : defaultScheme;
                rest = rest.replaceFirst("^https?://", "");
            }
            edit.setText(rest);
            labels.addView(edit, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            row.addView(labels, SettingsKit.weight());
            if (scheme >= 0) {
                seg = ui.seg(new String[]{"http", "https"}, scheme, LibraryUi.SEG_BOX, i -> {
                    scheme = i;
                    scheduleCheck(300);
                });
                LinearLayout.LayoutParams gl = LibraryUi.wrap();
                gl.leftMargin = kit.px(24);
                gl.rightMargin = kit.px(6); // the board's switch sits 34 px in from the row's edge
                row.addView(seg, gl);
            }

            edit.setOnFocusChangeListener((v, has) -> {
                row.light(has);
                row.animate().scaleX(has ? Look.FOCUS_SCALE : 1f).scaleY(has ? Look.FOCUS_SCALE : 1f).setDuration(Look.FOCUS_MS).setInterpolator(Look.EASE).start();
                row.setTranslationZ(has ? kit.px(3) : 0);
                if (!has && scheme >= 0) { takeTypedScheme(); scheduleCheck(200); }
            });
            edit.setOnEditorActionListener((v, actionId, ev) -> {
                hideKeyboard(edit);
                if (scheme >= 0) { takeTypedScheme(); scheduleCheck(0); }
                if (this == name) home.edit.requestFocus();
                else if (this == home) away.edit.requestFocus();
                else save.requestFocus();
                return true;
            });
            if (scheme >= 0) edit.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
                @Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
                @Override public void afterTextChanged(Editable s) { scheduleCheck(1500); }
            });
        }

        String text() { return edit.getText().toString().trim(); }

        /** The address as it would be saved, or null when empty. */
        String value() {
            String r = text();
            if (r.isEmpty()) return null;
            if (Romm.hasScheme(r)) return Romm.clean(r); // typed a full address: taken as is
            return Romm.clean(SCHEMES[Math.max(0, scheme)] + r);
        }

        /** "https://x" typed into the field: the switch shows it, the field keeps the rest. */
        void takeTypedScheme() {
            String r = text();
            String l = r.toLowerCase(java.util.Locale.US);
            int want = l.startsWith("https://") ? 1 : l.startsWith("http://") ? 0 : -1;
            if (want < 0 || seg == null) return;
            edit.setText(r.substring(want == 1 ? 8 : 7));
            if (want != scheme && want < seg.getChildCount()) seg.getChildAt(want).performClick();
        }

        void set(String address) {
            if (address == null) { edit.setText(""); return; }
            int want = address.startsWith("https://") ? 1 : 0;
            edit.setText(address.replaceFirst("^https?://", ""));
            if (seg != null && want != scheme) seg.getChildAt(want).performClick();
            scheme = want;
        }
    }

    private Field field(String label, String hint, String value, int defaultScheme, int action) {
        return new Field(label, hint, value, defaultScheme, action);
    }

    private void hideKeyboard(View v) {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    // ---- what Save checks ------------------------------------------------------------------------------------

    /** One address's answer. */
    static final class Result {
        String typed;          // the address as typed (with its scheme)
        String base;           // where RomM really answered (after redirects), or null
        String version = "", fingerprint = "", error;
        int ms = -1, consoles = -1;

        boolean ok() { return base != null; }
    }

    private interface Checked { void done(Result h, Result a); }

    private void scheduleCheck(long delayMs) {
        main.removeCallbacks(recheck);
        if (saving) return; // Save's own check is running: a newer one would drop its answer and leave Save on "Checking…"
        if (!addresses().equals(lastFor) || last == null) main.postDelayed(recheck, delayMs);
    }

    private String addresses() {
        return home.value() + "|" + away.value();
    }

    /** Asks both addresses (in the background); then shows the answers, and hands them to then (main thread). */
    private void runCheck(final Checked then) {
        main.removeCallbacks(recheck);
        if (saving && then == null) return; // (see scheduleCheck)
        final int my = ++gen;
        final String h = home.value(), a = away.value();
        lastFor = h + "|" + a;
        last = null;
        showChecks();
        SettingsKit.BG.execute(() -> {
            final Result hr = h == null ? null : ask(h);
            final Result ar = a == null ? null : ask(a);
            runOnUiThread(() -> {
                if (my != gen || isFinishing()) return;
                last = new Result[]{hr, ar};
                showChecks();
                if (then != null) then.done(hr, ar);
            });
        });
    }

    /** Is it RomM, how quickly does it answer, how many consoles has it. */
    private static Result ask(String address) {
        Result r = new Result();
        r.typed = address;
        Romm.Probe p = Romm.probe(address, 5000); // also opens the connection, so the timed call below is fair
        if (!p.isRomm) {
            r.error = p.error == null ? "nothing answered" : p.error;
            return r;
        }
        r.base = p.base;
        r.version = p.version;
        r.fingerprint = p.fingerprint;
        HttpURLConnection c = null;
        try {
            long t = android.os.SystemClock.elapsedRealtime();
            c = (HttpURLConnection) new URL(p.base + "/api/heartbeat").openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(4000);
            c.setRequestProperty("Accept", "application/json");
            if (c.getResponseCode() == 200) {
                JSONObject hb = new JSONObject(Romm.read(c.getInputStream()));
                r.ms = (int) Math.max(1, android.os.SystemClock.elapsedRealtime() - t);
                JSONObject fs = hb.optJSONObject("FILESYSTEM");
                JSONArray plats = fs == null ? null : fs.optJSONArray("FS_PLATFORMS");
                if (plats != null) r.consoles = plats.length();
            }
        } catch (Exception ignored) {
            // it answered the probe: the numbers are just left out
        } finally {
            if (c != null) c.disconnect();
        }
        return r;
    }

    private static final int MARK_OK = 0, MARK_WARN = 1, MARK_BAD = 2, MARK_WAIT = 3, MARK_NONE = 4;

    /** Fills the "When you press Save" card from the newest check. */
    private void showChecks() {
        if (checkLines == null) return;
        checkLines.removeAllViews();
        boolean running = last == null;
        Result h = running ? null : last[0], a = running ? null : last[1];
        boolean hasH = home.value() != null, hasA = away.value() != null;
        int stripe = Look.KEY;
        if (!hasH && !hasA) {
            line(MARK_NONE, "Type at least one address: home, away or both.");
        } else {
            addressLine("Home", hasH, running, h);
            addressLine("Away", hasA, running, a);
            if (!Romm.isHttps(home.value()) && !Romm.isHttps(away.value())) line(MARK_WARN, Romm.NO_HTTPS);
            if (!running) {
                boolean bothOk = h != null && h.ok() && a != null && a.ok();
                boolean clash = bothOk && !h.fingerprint.isEmpty() && !a.fingerprint.isEmpty() && !h.fingerprint.equals(a.fingerprint);
                Result any = h != null && h.ok() ? h : a != null && a.ok() ? a : null;
                if (clash) {
                    line(MARK_BAD, "These are two different RomM servers: save them as separate servers.");
                    stripe = Look.RED;
                } else if (any != null) {
                    String what = "RomM " + Romm.shortVersion(any.version) + (any.consoles >= 0 ? ", " + any.consoles + " consoles" : "");
                    line(MARK_OK, bothOk ? "Both are the same RomM (" + (any.consoles >= 0 ? any.consoles + " consoles, " : "")
                            + "RomM " + Romm.shortVersion(any.version) + ")" : "It’s " + what);
                    boolean miss = hasH && (h == null || !h.ok()) || hasA && (a == null || !a.ok());
                    stripe = miss ? Look.AMBER : Look.GREEN;
                } else {
                    stripe = Look.AMBER;
                }
            }
        }
        checkCard.setBackground(kit.striped(stripe, 6, 24));
    }

    private void addressLine(String which, boolean set, boolean running, Result r) {
        if (!set) { line(MARK_NONE, "No " + which.toLowerCase(java.util.Locale.ROOT) + " address"); return; }
        if (running || r == null) { line(MARK_WAIT, "Asking the " + which.toLowerCase(java.util.Locale.ROOT) + " address…"); return; }
        if (r.ok()) line(MARK_OK, which + " address answers" + (r.ms > 0 ? " · " + r.ms + " ms" : ""));
        else line(MARK_WARN, which + " address doesn’t answer: " + lower(r.error));
    }

    private void line(int mark, String text) {
        SpannableStringBuilder b = new SpannableStringBuilder();
        String glyph = mark == MARK_OK ? "✓ " : mark == MARK_WARN ? "! " : mark == MARK_BAD ? "✗ " : mark == MARK_WAIT ? "… " : "– ";
        int color = mark == MARK_OK ? Look.GREEN : mark == MARK_WARN ? Look.AMBER : mark == MARK_BAD ? Look.RED : Look.DIM;
        b.append(glyph);
        b.setSpan(new ForegroundColorSpan(color), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.append(text);
        TextView t = ui.text("", 19, mark == MARK_NONE || mark == MARK_WAIT ? Look.MUTED : Look.SOFT, 400);
        t.setText(b);
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        if (checkLines.getChildCount() > 0) l.topMargin = kit.px(10);
        checkLines.addView(t, l);
    }

    private static String lower(String s) {
        if (s == null || s.isEmpty()) return "nothing answered";
        String t = s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
        return Character.toLowerCase(t.charAt(0)) + t.substring(1);
    }

    /** 5.5.0-beta.2 -> 5.5. */
    // ---- Save, Remove --------------------------------------------------------------------------------------------

    private void save() {
        if (saving) return;
        if (home.value() == null && away.value() == null) {
            Toasts.show(this, "Type at least one address", Toasts.WARN);
            home.edit.requestFocus();
            return;
        }
        home.takeTypedScheme();
        away.takeTypedScheme();
        saving = true;
        save.setText("Checking…");
        runCheck((h, a) -> {
            saving = false;
            save.setText("Save");
            decide(h, a);
        });
    }

    private void decide(final Result h, final Result a) {
        boolean hOk = h != null && h.ok(), aOk = a != null && a.ok();
        if (hOk && aOk && !h.fingerprint.isEmpty() && !a.fingerprint.isEmpty() && !h.fingerprint.equals(a.fingerprint)) {
            Ui.dialog(this, "Not saved").setMessage("The home and away addresses answer as two different RomM servers. "
                    + "Save them as separate servers.").setPositiveButton("OK", null).show();
            return;
        }
        if (!hOk && !aOk) {
            if (target == null) {
                Ui.dialog(this, "Not saved").setMessage("Neither address answers, so Yosemite Arcade can’t tell it’s RomM. "
                        + "Check the address and that the server is on.").setPositiveButton("OK", null).show();
            } else {
                Dlg.confirm(this, "Neither address answers", "Save the changes anyway? Yosemite Arcade keeps trying them.",
                        "Cancel", "Save anyway", false, () -> write(h, a));
            }
            return;
        }
        if (target == null) {
            // already on this TV under this address, or the same server at another address
            Result ok = hOk ? h : a;
            Store.Server known = store.byAddress(ok.base);
            if (known == null && hOk && aOk) known = store.byAddress(a.base);
            if (known != null) {
                Who.server(this, store, known.id);
                Toasts.show(this, known.displayName() + " is already on " + Device.here(this) + ": using it", Toasts.OK);
                done();
                return;
            }
            final Store.Server same = store.byFingerprint(ok.fingerprint);
            if (same != null) {
                Ui.dialog(this, "Same server?").setMessage("This looks like " + same.displayName() + ", already on " + Device.here(this) + ". "
                        + "Add these addresses to it? At home Yosemite Arcade then uses the faster home address by itself.")
                        .setPositiveButton("Add to " + same.displayName(), (d, w) -> {
                            if (hOk && same.local == null) same.local = h.base;
                            if (aOk && same.remote == null) same.remote = a.base;
                            store.save(same);
                            Who.server(this, store, same.id);
                            Toasts.show(this, "Saved " + same.displayName(), Toasts.OK);
                            done();
                        })
                        .setNegativeButton("Save as another server", (d, w) -> write(h, a))
                        .show();
                return;
            }
        }
        write(h, a);
    }

    /** Saves what's in the form: addresses that answered as RomM reported them, the others as typed. */
    private void write(Result h, Result a) { write(h, a, false); }

    private void write(Result h, Result a, boolean asked) {
        String n = name.text().isEmpty() ? "RomM" : name.text();
        String local = h == null ? null : h.ok() ? h.base : h.typed;
        String remote = a == null ? null : a.ok() ? a.base : a.typed;
        Result any = h != null && h.ok() ? h : a != null && a.ok() ? a : null;
        if (target != null && !asked && any != null && otherRomm(target, any.fingerprint, local, remote)) {
            // an edit that points the server at another RomM: the sign-in kept for it must never go there (SI-D12).
            // (The mark also moves when RomM is updated or gains a console, so it asks rather than decides.)
            Dlg.confirm(this, "A different RomM?", "The new address answers as another RomM than before. Saving signs "
                            + Device.here(this) + " out of " + target.displayName() + " and forgets the people kept for it.",
                    "Cancel", "Save and sign out", true, () -> { forgetSignIns(target); write(h, a, true); });
            return;
        }
        Store.Server s = target != null ? target : store.newServer(n);
        s.name = n;
        s.local = local;
        s.remote = remote;
        if (any != null) s.fingerprint = any.fingerprint;
        store.save(s);
        ServerCheck.forget();
        if (target != null) Auth.load(this); // (an edit of the server in use: its addresses are what the token goes to)
        boolean miss = h != null && !h.ok() || a != null && !a.ok();
        if (target == null || store.active() == null) Who.server(this, store, s.id);
        if (miss) {
            String which = h != null && !h.ok() ? "home" : "away";
            Toasts.show(this, "Saved " + s.displayName() + ". The " + which + " address didn’t answer: Yosemite Arcade tries it again later", Toasts.WARN);
        } else {
            Toasts.show(this, "Saved " + s.displayName(), Toasts.OK);
        }
        done();
    }

    /** Another address that answers with another RomM's mark (version and consoles) than the one kept. */
    private static boolean otherRomm(Store.Server s, String fp, String local, String remote) {
        boolean moved = !java.util.Objects.equals(s.local, local) || !java.util.Objects.equals(s.remote, remote);
        return moved && fp != null && !fp.isEmpty() && s.fingerprint != null && !s.fingerprint.isEmpty() && !fp.equals(s.fingerprint);
    }

    /** Everything this device kept for signing in to that server (at its old addresses), as removing it does. */
    private void forgetSignIns(Store.Server s) {
        boolean inUse = store.active() != null && s.id.equals(store.active().id);
        if (inUse && Party.in()) Party.leave();
        Auth.whoChanges(() -> { store.setToken(s.id, null); Auth.dropWeb(s); }); // (s still has the old addresses here)
        Profiles.forgetServer(this, s.id);
        Prefs.forgetServer(this, s.id);
        DebugLog.add(this, DebugLog.EVENT, "Servers: an edit pointed one at another RomM; its sign-ins were dropped");
        if (inUse) Who.person(true);
    }

    private void done() {
        if (discovery != null) discovery.cancel();
        setResult(RESULT_OK);
        finish();
    }

    private void remove() { remove(false); }

    private void remove(boolean partyAsked) {
        final Store.Server s = target;
        if (s == null) return;
        final boolean inUse = store.active() != null && s.id.equals(store.active().id);
        if (inUse && Party.in() && !partyAsked) { // the party is on this server: asked first, like a server switch
            Party.askFirst(this, "Removing the server you're on", "remove it", () -> remove(true));
            return;
        }
        Dlg.confirm(this, "Remove this server?", "Yosemite Arcade forgets its addresses and your sign-in there.",
                "Cancel", "Remove", true, () -> {
                    if (inUse && Party.in()) Party.leave();
                    // "your sign-in there": this TV's code sign-in for it and RomM's website sign-in on its addresses,
                    Auth.whoChanges(() -> { store.setToken(s.id, null); Auth.dropWeb(s); });
                    Profiles.forgetServer(this, s.id); // and the sign-ins kept for each person who used it here
                    Prefs.forgetServer(this, s.id);    // and every note kept under its id
                    store.remove(s.id);
                    ServerCheck.forget();
                    // the hangout and what was kept were that server's; none in use now: Who picks the next (rule 12)
                    if (inUse || store.active() == null) Who.server(this, store, null);
                    Toasts.show(this, s.displayName() + " removed from " + Device.here(this), Toasts.OK);
                    setResult(store.active() == null ? RESULT_CANCELED : RESULT_OK);
                    finish();
                });
    }

    // ---- looking for RomM on this network (adding) ------------------------------------------------------------------

    private void scan() {
        foundCount = 0;
        discovery.start(new Discovery.Listener() {
            @Override public void onFound(Romm.Probe p) { addFound(p); }

            @Override public void onProgress(int pct) {
                foundStatus.setText(foundCount == 0 ? "Looking for RomM…  " + pct + "%" : "Still looking…  " + pct + "%");
            }

            @Override public void onDone(int n, String note) {
                if (note != null) foundStatus.setText(note);
                else if (n == 0) foundStatus.setText("No RomM server answered on the usual ports. Type its address below, for example 192.168.1.20:8080.");
                else foundStatus.setText(n == 1 ? Device.say(ServersActivity.this, "Found one. OK on it fills in the form.", "Found one. Tap it to fill in the form.")
                        : "Found " + n + ". " + Device.say(ServersActivity.this, "OK on one fills in the form.", "Tap one to fill in the form."));
                TextView again = ui.button(LibraryUi.TERTIARY, "Look again", null, () -> {
                    removeFoundRows();
                    foundStatus.setText("Looking for RomM…");
                    scan();
                });
                kit.add(found, again, true, 4);
            }
        });
    }

    private void removeFoundRows() {
        // keeps the heading and the status line
        while (found.v.getChildCount() > 2) found.v.removeViewAt(found.v.getChildCount() - 1);
        found.lastRing = false;
    }

    private void addFound(final Romm.Probe p) {
        foundCount++;
        Store.Server known = store.byAddress(p.base);
        Store.Server same = known == null ? store.byFingerprint(p.fingerprint) : null;
        String sub = Romm.shortForm(p.base) + " · RomM " + Romm.shortVersion(p.version)
                + (known != null ? " · already on " + Device.here(this) + " as " + known.displayName() : same != null ? " · another address of " + same.displayName() + "?" : "");
        View row = ui.srow(Icons.I.SERVER, known != null ? known.displayName() : "RomM", sub, null, () -> pick(p));
        kit.add(found, row, true, foundCount == 1 ? 14 : 12);
        if (!touched && foundCount == 1) row.requestFocus();
    }

    /** A found server: one already on this TV is used; else it fills in the form. */
    private void pick(Romm.Probe p) {
        Store.Server known = store.byAddress(p.base);
        if (known != null) {
            discovery.cancel();
            Who.server(this, store, known.id);
            Toasts.show(this, "Using " + known.displayName(), Toasts.OK);
            done();
            return;
        }
        boolean local = Romm.isLocalUrl(p.base);
        (local ? home : away).set(p.base);
        Toasts.show(this, "Filled in: " + Romm.shortForm(p.base) + " as the " + (local ? "home" : "away") + " address");
        runCheck(null);
        save.requestFocus();
    }
}
