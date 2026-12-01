package com.yosemite.arcade;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/**
 * A game's trailer in a pop-up over the game page (no app switch): YouTube's own embeddable player in a small
 * WebView, the only allowed way to play YouTube outside its app. OK plays / pauses, ◀ ▶ jump 10 s, the
 * Full screen button fills the screen (and back), Back closes. "Open in YouTube" for videos that block embedding.
 */
final class TrailerPlayer {

    private final Activity a;
    private final FrameLayout host;
    private final String video;
    private FrameLayout layer, frame;
    private WebView web;
    private TextView full;
    private boolean fullScreen;
    private final LibraryUi ui;

    TrailerPlayer(Activity a, FrameLayout host, String videoId) {
        this.a = a;
        this.host = host;
        this.video = videoId;
        this.ui = new LibraryUi(a);
    }

    boolean showing() { return layer != null; }

    void show() {
        if (layer != null) return;
        layer = new FrameLayout(a);
        layer.setBackgroundColor(0xCC05020A);
        layer.setClickable(true);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);

        frame = new FrameLayout(a);
        frame.setBackground(ui.round(Color.BLACK, 18));
        frame.setClipToOutline(true);
        web = new WebView(a);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setDomStorageEnabled(true);
        web.setBackgroundColor(Color.BLACK);
        web.setFocusable(false); // the remote talks to the pop-up's buttons; the player is driven from here
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest r) {
                return !r.getUrl().toString().contains("/embed/"); // stay on the player: no YouTube pages inside
            }
        });
        Map<String, String> h = new HashMap<>();
        h.put("Referer", "https://com.yosemite.arcade/"); // YouTube refuses embeds that carry no referrer (error 153)
        web.loadUrl("https://www.youtube-nocookie.com/embed/" + Uri.encode(video)
                + "?autoplay=1&playsinline=1&rel=0&modestbranding=1&fs=0&controls=1", h);
        frame.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        box.addView(frame, frameParams());

        LinearLayout buttons = new LinearLayout(a);
        buttons.setGravity(Gravity.CENTER);
        full = button("Full screen", this::toggleFull);
        buttons.addView(full, wrapButton(0));
        buttons.addView(button("Open in YouTube", this::openApp), wrapButton(16));
        buttons.addView(button("Close", this::close), wrapButton(16));
        TextView keys = ui.text("X or ⏯ plays / pauses  ·  full screen: OK plays / pauses, ◀ ▶ jump 10 s  ·  Back closes", 16, LibraryUi.MUTED, false);
        LinearLayout.LayoutParams bl = LibraryUi.wrap();
        bl.topMargin = ui.px(22);
        box.addView(buttons, bl);
        LinearLayout.LayoutParams kl = LibraryUi.wrap();
        kl.topMargin = ui.px(12);
        box.addView(keys, kl);

        layer.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        host.addView(layer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        full.requestFocus();
    }

    private LinearLayout.LayoutParams frameParams() {
        int w = fullScreen ? host.getWidth() : ui.px(1280), hh = fullScreen ? host.getHeight() : ui.px(720);
        return new LinearLayout.LayoutParams(w, hh);
    }

    private LinearLayout.LayoutParams wrapButton(int left) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(64));
        l.leftMargin = ui.px(left);
        return l;
    }

    private TextView button(String label, Runnable r) {
        TextView t = ui.text(label, 20, LibraryUi.TEXT, true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(ui.px(26), 0, ui.px(26), 0);
        t.setBackground(ui.pill(LibraryUi.KEY, LibraryUi.KEY, 32));
        ui.clickable(t, r);
        return t;
    }

    /** Full screen: the player fills the screen and the buttons hide; OK / Back / Full screen still work. */
    private void toggleFull() {
        fullScreen = !fullScreen;
        View box = (View) frame.getParent();
        View buttons = ((ViewGroup) box).getChildAt(1), keys = ((ViewGroup) box).getChildAt(2);
        frame.setLayoutParams(frameParams());
        frame.setBackground(fullScreen ? null : ui.round(Color.BLACK, 18));
        buttons.setAlpha(fullScreen ? 0f : 1f);
        keys.setVisibility(fullScreen ? View.GONE : View.VISIBLE);
        layer.setBackgroundColor(fullScreen ? Color.BLACK : 0xCC05020A);
        full.setText(fullScreen ? "Leave full screen" : "Full screen");
        full.requestFocus();
    }

    private void openApp() {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + video)));
            close();
        } catch (Exception e) {
            android.widget.Toast.makeText(a, "No YouTube app on this TV", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    void close() {
        if (layer == null) return;
        try { web.loadUrl("about:blank"); web.destroy(); } catch (Exception ignored) { }
        host.removeView(layer);
        layer = null;
    }

    private void js(String code) { if (web != null) web.evaluateJavascript("(function(){var v=document.querySelector('video');if(!v)return;" + code + "})()", null); }

    /** Keys while the pop-up is up. Returns true when used. */
    boolean onKey(KeyEvent e) {
        if (layer == null) return false;
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B) {
            if (!down) { if (fullScreen) toggleFull(); else close(); }
            return true;
        }
        if (k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || k == KeyEvent.KEYCODE_BUTTON_X
                || ((k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_BUTTON_A) && fullScreen)) {
            if (down && e.getRepeatCount() == 0) js("if(v.paused)v.play();else v.pause();");
            return true;
        }
        if (k == KeyEvent.KEYCODE_DPAD_LEFT && fullScreen) { if (down) js("v.currentTime=Math.max(0,v.currentTime-10);"); return true; }
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT && fullScreen) { if (down) js("v.currentTime=v.currentTime+10;"); return true; }
        if (k == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) { if (down) js("v.currentTime=v.currentTime+10;"); return true; }
        if (k == KeyEvent.KEYCODE_MEDIA_REWIND) { if (down) js("v.currentTime=Math.max(0,v.currentTime-10);"); return true; }
        return false;
    }
}
