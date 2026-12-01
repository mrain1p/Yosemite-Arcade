package com.yosemite.arcade;

import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Sign in with a code (board "Sign in with a code"): RomM's device pairing. The TV asks RomM for a short
 * code, you approve it on a phone that's signed in to RomM (scan the QR or type the code at /pair/device),
 * and the TV gets its own token. No password is typed on the TV. RomM's web pages (in-browser games, full
 * RomM) still use RomM's own web sign-in the first time one is opened.
 */
public class SignInActivity extends TvActivity {

    private static final String[] SCOPES = {"me.read", "roms.read", "platforms.read", "assets.read", "roms.user.read",
            "roms.user.write", "collections.read", "collections.write", "devices.read"};

    private Store store;
    private LibraryUi ui;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView code, status, url;
    private ImageView qr;
    private View statusDot;
    private String deviceCode;
    private long expiresAt;
    private int intervalMs = 5000;
    private boolean done;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        ui = new LibraryUi(this);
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
        return s == null || s.name == null || s.name.trim().isEmpty() || s.name.matches("[0-9.:]+") ? "RomM" : s.name.trim();
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        setContentView(root);
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(ui.round(LibraryUi.CARD, 40));
        card.setPadding(ui.px(96), 0, ui.px(96), 0);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        cl.setMargins(ui.px(160), ui.px(120), ui.px(160), ui.px(120));
        root.addView(card, cl);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        card.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView eye = ui.text("SIGN IN TO " + serverName().toUpperCase(java.util.Locale.US), 18, LibraryUi.EYEBROW, true);
        eye.setLetterSpacing(0.16f);
        left.addView(eye);
        TextView h = ui.text("Approve this TV\nfrom your phone", 64, LibraryUi.TEXT, true);
        h.setLineSpacing(0, 1.05f);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.topMargin = ui.px(24);
        left.addView(h, hl);
        left.addView(step("1. Scan the code with your phone (signed in to RomM)"), stepLp(30));
        url = ui.text("2. Or open your RomM address /pair/device and enter", 24, LibraryUi.SOFT, false);
        left.addView(url, stepLp(16));
        code = ui.text("····-····", 96, 0xFFFFFFFF, true);
        code.setLetterSpacing(0.08f);
        left.addView(code, stepLp(10));
        left.addView(step("3. Tap Approve. This TV signs in by itself."), stepLp(10));
        LinearLayout st = new LinearLayout(this);
        st.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = new View(this);
        statusDot.setBackground(ui.round(0xFFFFB86B, 7));
        st.addView(statusDot, new LinearLayout.LayoutParams(ui.px(14), ui.px(14)));
        status = ui.text("Getting a code…", 19, LibraryUi.MUTED, false);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.leftMargin = ui.px(14);
        st.addView(status, sl);
        left.addView(st, stepLp(26));
        LinearLayout buttons = new LinearLayout(this);
        TextView again = button("New code", this::newCode);
        buttons.addView(again, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(68)));
        TextView other = button("Sign in another way", () -> {
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            finish();
        });
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(68));
        ol.leftMargin = ui.px(16);
        buttons.addView(other, ol);
        LinearLayout.LayoutParams bl = LibraryUi.wrap();
        bl.topMargin = ui.px(28);
        left.addView(buttons, bl);
        again.requestFocus();

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.CENTER_HORIZONTAL);
        qr = new ImageView(this);
        qr.setBackground(ui.round(0xFFFFFFFF, 28));
        qr.setPadding(ui.px(22), ui.px(22), ui.px(22), ui.px(22));
        right.addView(qr, new LinearLayout.LayoutParams(ui.px(440), ui.px(440)));
        TextView note = ui.text("Opens RomM's approve page with the code filled in", 18, LibraryUi.DIM, false);
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        nl.topMargin = ui.px(18);
        right.addView(note, nl);
        LinearLayout.LayoutParams rl = LibraryUi.wrap();
        rl.leftMargin = ui.px(96);
        card.addView(right, rl);
    }

    private TextView step(String s) { return ui.text(s, 24, LibraryUi.SOFT, false); }

    private LinearLayout.LayoutParams stepLp(float top) {
        LinearLayout.LayoutParams l = LibraryUi.wrap();
        l.topMargin = ui.px(top);
        return l;
    }

    private TextView button(String label, Runnable r) {
        TextView t = ui.text(label, 21, LibraryUi.TEXT, true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(ui.px(30), 0, ui.px(30), 0);
        t.setBackground(ui.pill(LibraryUi.KEY, LibraryUi.KEY, 34));
        ui.clickable(t, r);
        return t;
    }

    private void setStatus(String s, int color) {
        status.setText(s);
        statusDot.setBackground(ui.round(color, 7));
    }

    // ---- pairing ----------------------------------------------------------------------------------

    private void newCode() {
        main.removeCallbacksAndMessages(null);
        deviceCode = null;
        code.setText("····-····");
        setStatus("Getting a code…", 0xFFFFB86B);
        final Store.Server s = store.active();
        Library.WORK.execute(() -> {
            String b = s == null ? null : Library.base(s);
            StreamSession.Reply r = null;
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
                    r = new StreamSession(b, 0).call("POST", "/api/auth/device/init", o.toString());
                } catch (Exception ignored) { }
            }
            final StreamSession.Reply got = r;
            final String base = b;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (got == null || !got.ok()) {
                    setStatus(base == null ? "Can't reach your server right now" : "Your server didn't give a code ("
                            + (got == null ? "no answer" : got.code) + "). RomM 5.4 or newer is needed.", 0xFFFF6B81);
                    return;
                }
                JSONObject j = got.json();
                deviceCode = j.optString("device_code");
                String uc = j.optString("user_code");
                code.setText(uc.length() == 8 ? uc.substring(0, 4) + "-" + uc.substring(4) : uc);
                expiresAt = System.currentTimeMillis() + j.optInt("expires_in", 600) * 1000L;
                intervalMs = Math.max(3, j.optInt("interval", 5)) * 1000;
                // the phone is best sent to the https (away) address: it works at home and away
                String phone = s.remote != null ? Romm.origin(s.remote) : base;
                String path = j.optString("verification_path_complete", "/pair/device?user_code=" + uc);
                qr.setImageBitmap(Ui.qr(phone + path, ui.px(396)));
                url.setText("2. Or open " + Romm.shortForm(phone) + j.optString("verification_path", "/pair/device") + " and enter");
                tick();
                main.postDelayed(this::poll, intervalMs);
            });
        });
    }

    private final Runnable ticker = this::tick;

    private void tick() {
        if (done || deviceCode == null) return;
        long left = Math.max(0, expiresAt - System.currentTimeMillis()) / 1000;
        setStatus(String.format(java.util.Locale.US, "Waiting for your phone · code good for %d:%02d", left / 60, left % 60), 0xFFFFB86B);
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
            StreamSession.Reply r = b == null ? null
                    : new StreamSession(b, 0).call("POST", "/api/auth/device/token", "{\"device_code\":\"" + dc + "\"}");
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
                    setStatus("Not approved on the phone. Press New code to try again.", 0xFFFF6B81);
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
        setStatus("Signed in · opening your library", LibraryUi.GREEN);
        Library.WORK.execute(() -> {
            String b = Library.base(s);
            JSONObject me = b == null ? null : Library.json(b + "/api/users/me");
            String who = me == null ? null : me.optString("username", null);
            runOnUiThread(() -> {
                if (who != null) setStatus("Signed in as " + who + " · opening your library", LibraryUi.GREEN);
                main.postDelayed(() -> {
                    startActivity(new Intent(this, LibraryActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
                    finish();
                }, 1500);
            });
        });
    }
}
