package com.yosemite.arcade;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Sign in with a code (board "SignIn"): RomM's device pairing. The TV asks RomM for a short code, you approve it
 * on a phone or computer that's signed in to RomM (scan the QR or type the code at /pair/device), and the TV gets
 * its own token. No password is typed on the TV. RomM's web pages (in-browser games, full RomM) still use RomM's
 * own web sign-in the first time one is opened.
 *
 * Started by the first-run screen with EXTRA_SETUP: then it answers RESULT_OK when signed in, RESULT_WEB for
 * "Sign in another way", and the first-run screen goes on from there.
 */
public class SignInActivity extends TvActivity {

    static final String EXTRA_SETUP = "setup";
    /** What Back goes back to, for the hints bar ("Server & sign-in" from Settings); "Not now" when not given. */
    static final String EXTRA_BACK = "back";
    static final int RESULT_WEB = RESULT_FIRST_USER + 1;

    private static final String[] SCOPES = {"me.read", "me.write", "roms.read", "platforms.read", "assets.read", "roms.user.read",
            "roms.user.write", "collections.read", "collections.write", "devices.read"};

    private Store store;
    private ToolsUi t;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView code, status, step2, note;
    private ImageView qr;
    private String deviceCode;
    private long expiresAt;
    private int intervalMs = 5000;
    private boolean done, setup;
    /** New code was pressed: say the new code in a toast once it's here. */
    private boolean announce;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        setup = getIntent().getBooleanExtra(EXTRA_SETUP, false);
        t = new ToolsUi(this);
        build();
        newCode();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private String serverName() {
        Store.Server s = store.active();
        return s == null ? "RomM" : s.displayName();
    }

    private void build() {
        String back = getIntent().getStringExtra(EXTRA_BACK);
        FrameLayout content = t.frame("OK", "Choose", "Back", setup ? "Pick another server" : back != null ? back : "Not now");
        LinearLayout sect = new LinearLayout(this);
        sect.setClipChildren(false);
        sect.setClipToPadding(false);
        sect.setPadding(t.px(96), t.px(96), t.px(96), 0);
        // as tall as the left column: the QR sits centred beside the steps and the code, as on the board
        content.addView(sect, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LibraryUi ui = t.ui;
        int in = ui.inset();

        // left: what to do, the code, how long it's good for, the two buttons
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setClipChildren(false);
        left.setClipToPadding(false);
        sect.addView(left, new LinearLayout.LayoutParams(t.px(760), ViewGroup.LayoutParams.WRAP_CONTENT));
        left.addView(ui.eyebrow("Sign in to " + serverName()));
        TextView h = ui.text("Approve this TV from your phone", 56, Look.TEXT, 700);
        Look.lineHeight(h, 1.05f);
        left.addView(h, ToolsUi.top(t.px(10)));
        LinearLayout steps = new LinearLayout(this);
        steps.setOrientation(LinearLayout.VERTICAL);
        steps.addView(step(1, "Open RomM on your phone or computer"));
        steps.addView(step(2, "Scan this code, or go to /pair/device"), ToolsUi.top(t.px(10)));
        steps.addView(step(3, "Type the code and approve this TV"), ToolsUi.top(t.px(10)));
        left.addView(steps, ToolsUi.top(t.px(28)));
        left.addView(ui.eyebrow("Your code"), ToolsUi.top(t.px(40)));
        code = ui.text("····-····", 96, Look.TEXT, 700);
        code.setLetterSpacing(0.12f);
        code.setSingleLine(true);
        Look.lineHeight(code, 1f);
        left.addView(code, ToolsUi.top(t.px(8)));
        status = ui.text("Getting a code…", 20, Look.MUTED, 400);
        Look.lineHeight(status, 1.4f);
        left.addView(status, ToolsUi.top(t.px(14)));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setClipChildren(false);
        TextView again = ui.button(LibraryUi.SECONDARY, "New code", null, () -> { announce = true; newCode(); });
        buttons.addView(again);
        TextView other = ui.button(LibraryUi.SECONDARY, "Sign in another way", null, this::otherWay);
        LinearLayout.LayoutParams ol = (LinearLayout.LayoutParams) other.getLayoutParams();
        ol.leftMargin = t.px(16) - 2 * in;
        buttons.addView(other, ol);
        LinearLayout.LayoutParams bl = ToolsUi.top(t.px(30) - in);
        bl.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        bl.leftMargin = -in;
        left.addView(buttons, bl);
        again.requestFocus();

        // right: the QR on white, and where it leads
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.CENTER);
        qr = new ImageView(this);
        qr.setBackground(ui.round(Look.WHITE, 27));
        int qp = t.px(27);
        qr.setPadding(qp, qp, qp, qp);
        right.addView(qr, new LinearLayout.LayoutParams(t.px(390), t.px(390)));
        note = ui.text("", 19, Look.DIM, 400);
        note.setGravity(Gravity.CENTER);
        note.setSingleLine(true);
        note.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = t.px(40);
        right.addView(note, nl);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        rl.leftMargin = t.px(56);
        sect.addView(right, rl);
    }

    /** A numbered step (.step): number in a 30 px circle, text 22 SOFT, 48 high. */
    private LinearLayout step(int n, String s) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(t.px(48));
        TextView b = t.ui.text(String.valueOf(n), 16, Look.MUTED, 700);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Look.oval(Look.KEY));
        r.addView(b, new LinearLayout.LayoutParams(t.px(30), t.px(30)));
        TextView x = t.ui.text(s, 22, Look.SOFT, 400);
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        xl.leftMargin = t.px(18);
        r.addView(x, xl);
        if (n == 2) step2 = x;
        return r;
    }

    private void setStatus(String s, int color) {
        status.setText(s);
        status.setTextColor(color);
    }

    private void otherWay() {
        if (setup) { setResult(RESULT_WEB); finish(); return; }
        // RomM's own web sign-in (password or its phone QR) in the website view
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        finish();
    }

    // ---- pairing ----------------------------------------------------------------------------------

    private void newCode() {
        main.removeCallbacksAndMessages(null);
        deviceCode = null;
        code.setText("····-····");
        setStatus("Getting a code…", Look.MUTED);
        final Store.Server s = store.active();
        Library.WORK.execute(() -> {
            String b = s == null ? null : Library.base(s);
            RommApi.Reply r = null;
            if (b != null) {
                try {
                    JSONObject o = new JSONObject();
                    String id = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
                    o.put("client_device_identifier", "arcade-tv-" + (id == null ? "tv" : id));
                    o.put("name", "Arcade TV (" + Build.MODEL + ")");
                    o.put("client", "arcade-tv");
                    o.put("platform", "android-tv");
                    o.put("client_version", BuildInfo.VERSION);
                    JSONArray sc = new JSONArray();
                    for (String x : SCOPES) sc.put(x);
                    o.put("requested_scopes", sc);
                    r = RommApi.call("POST", b + "/api/auth/device/init", o.toString());
                } catch (Exception ignored) { }
            }
            final RommApi.Reply got = r;
            final String base = b;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                boolean say = announce;
                announce = false;
                if (got == null || !got.ok()) {
                    setStatus(base == null ? "Can't reach your server right now. Press New code to try again."
                            : "Your server didn't give a code (" + (got == null ? "no answer" : got.code)
                            + "). It needs RomM 5.4 or newer.", Look.RED);
                    return;
                }
                JSONObject j = got.json();
                deviceCode = j.optString("device_code");
                String uc = j.optString("user_code");
                String shown = uc.length() == 8 ? uc.substring(0, 4) + "-" + uc.substring(4) : uc;
                code.setText(shown);
                if (say) Toasts.show(SignInActivity.this, "New code: " + shown);
                expiresAt = System.currentTimeMillis() + j.optInt("expires_in", 600) * 1000L;
                intervalMs = Math.max(3, j.optInt("interval", 5)) * 1000;
                // the phone is best sent to the https (away) address: it works at home and away
                String phone = s.remote != null ? Romm.origin(s.remote) : base;
                String path = j.optString("verification_path_complete", "/pair/device?user_code=" + uc);
                qr.setImageBitmap(Ui.qr(phone + path, t.px(336)));
                String host = Romm.shortForm(phone);
                step2.setText("Scan this code, or go to " + host + j.optString("verification_path", "/pair/device"));
                note.setText("Opens " + host + path);
                tick();
                main.postDelayed(this::poll, intervalMs);
            });
        });
    }

    private final Runnable ticker = this::tick;

    private void tick() {
        if (done || deviceCode == null) return;
        long left = Math.max(0, expiresAt - System.currentTimeMillis()) / 1000;
        setStatus(String.format(java.util.Locale.US, "Good for %d:%02d more. Arcade TV signs in by itself once you approve.",
                left / 60, left % 60), Look.MUTED);
        main.removeCallbacks(ticker);
        main.postDelayed(ticker, 1000);
    }

    private void poll() {
        if (done || deviceCode == null || isFinishing()) return;
        if (System.currentTimeMillis() > expiresAt) { newCode(); return; }
        final String dc = deviceCode;
        final Store.Server s = store.active();
        Library.WORK.execute(() -> {
            String b = Library.base(s);
            RommApi.Reply r = b == null ? null
                    : RommApi.call("POST", b + "/api/auth/device/token", "{\"device_code\":\"" + dc + "\"}");
            runOnUiThread(() -> {
                if (isFinishing() || done || !dc.equals(deviceCode)) return;
                if (r != null && r.ok() && !r.json().optString("access_token").isEmpty()) {
                    signedIn(s, r.json().optString("access_token"));
                    return;
                }
                String why = r == null ? "" : r.body;
                if (why.contains("expired")) { newCode(); return; }
                if (why.contains("denied")) {
                    main.removeCallbacks(ticker);
                    setStatus("Not approved on the phone. Press New code to try again.", Look.RED);
                    return;
                }
                if (why.contains("slow_down")) intervalMs += 2000;
                main.postDelayed(this::poll, intervalMs);
            });
        });
    }

    private void signedIn(Store.Server s, String token) {
        done = true;
        main.removeCallbacks(ticker);
        store.setToken(s.id, token);
        Auth.load(this);
        DebugLog.add(this, DebugLog.EVENT, "Signed in with a code (device pairing)");
        setStatus("Signed in · opening your library", Look.GREEN);
        Library.WORK.execute(() -> {
            String b = Library.base(s);
            JSONObject me = b == null ? null : Library.json(b + "/api/users/me");
            String who = me == null ? null : me.optString("username", null);
            runOnUiThread(() -> {
                if (who != null) setStatus("Signed in as " + who + " · opening your library", Look.GREEN);
                main.postDelayed(() -> {
                    if (setup) { setResult(RESULT_OK); finish(); return; }
                    startActivity(new Intent(this, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
                    finish();
                }, 1500);
            });
        });
    }
}
