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
 * A game's trailer in a pop-up over the game page (board GamePage, the trailer dialog): a 720 wide card with the
 * video, then Full screen / Open in YouTube / Close. YouTube's own embeddable player in a small WebView (the only
 * allowed way to play YouTube outside its app). X or ⏯ plays / pauses; in full screen OK plays / pauses and
 * ◀ ▶ jump 10 s; Back leaves full screen, then closes. "Open in YouTube" for videos that block embedding.
 * By finger the rows are tapped and the keys line is hidden; in full screen a tap shows a bar (Play / pause,
 * back and ahead 10 s, Leave full screen) for 3 s.
 */
final class TrailerPlayer {

    private final Activity a;
    private final FrameLayout host;
    private final String video, title;
    private FrameLayout layer, frame;
    private LinearLayout card;
    private View slot; // where the video sits in the card
    private WebView web;
    private View full;
    private TextView fullLabel;
    private boolean fullScreen;
    private final LibraryUi ui;
    private View before;      // what had focus on the page: it gets it back when the pop-up closes
    private Runnable onClose;
    private ViewGroup fingerBar; // by finger, in full screen: the player's buttons, shown by a tap
    private final Runnable hideBar = () -> { if (fingerBar != null) fingerBar.setVisibility(View.GONE); };

    TrailerPlayer(Activity a, FrameLayout host, String videoId) { this(a, host, videoId, null); }

    TrailerPlayer(Activity a, FrameLayout host, String videoId, String gameName) {
        this.a = a;
        this.host = host;
        this.video = videoId;
        this.title = gameName == null || gameName.isEmpty() ? "Trailer" : gameName + " · trailer";
        this.ui = new LibraryUi(a);
    }

    boolean showing() { return layer != null; }

    /** Runs after the pop-up has closed (any way: a row, Back, Open in YouTube, the page leaving). */
    void setOnClose(Runnable r) { onClose = r; }

    void show() {
        if (layer != null) return;
        before = a.getCurrentFocus();
        int in = ui.inset();
        layer = new FrameLayout(a);
        layer.setBackgroundColor(0xCC0C0B0F);
        layer.setClickable(true);

        card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        card.setBackground(ui.round(LibraryUi.CARD, 28));
        card.setElevation(ui.px(24));
        card.setPadding(ui.px(36), ui.px(32), ui.px(36), ui.px(26));
        TextView t = ui.text(title, 30, LibraryUi.TEXT, 700);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(t);

        int[] size = sizes();
        int cardW = size[0], slotW = size[1], slotH = size[2];
        slot = new View(a);
        slot.setBackground(ui.round(Color.BLACK, 16));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ui.px(slotW), ui.px(slotH));
        sl.topMargin = ui.px(20);
        sl.bottomMargin = ui.px(14);
        card.addView(slot, sl);

        // plain rows, as the board's dialog has them
        full = row(null, "Full screen", this::toggleFull);
        fullLabel = labelOf(full);
        addRow(full, in);
        addRow(row(null, "Open in YouTube", this::openApp), in);
        addRow(row(null, "Close", this::close), in);

        // footer: the keys
        LinearLayout keys = new LinearLayout(a);
        keys.setGravity(Gravity.CENTER_VERTICAL);
        keys.addView(ui.key("OK", 32, 18));
        keys.addView(ui.text("Choose", 18, LibraryUi.MUTED, 400));
        TextView x = ui.key("X", 32, 18);
        ((LinearLayout.LayoutParams) x.getLayoutParams()).leftMargin = ui.px(26);
        keys.addView(x);
        keys.addView(ui.text("Play / pause", 18, LibraryUi.MUTED, 400));
        TextView b = ui.key("Back", 32, 18);
        ((LinearLayout.LayoutParams) b.getLayoutParams()).leftMargin = ui.px(26);
        keys.addView(b);
        keys.addView(ui.text("Close", 18, LibraryUi.MUTED, 400));
        LinearLayout.LayoutParams kl = LibraryUi.wrap();
        kl.topMargin = ui.px(16);
        card.addView(keys, kl);
        if (Device.touch(a)) keys.setVisibility(View.GONE); // the rows are tapped: no keys to tell

        layer.addView(card, new FrameLayout.LayoutParams(ui.px(cardW), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        frame = new FrameLayout(a);
        frame.setBackground(ui.round(Color.BLACK, 16));
        frame.setClipToOutline(true);
        frame.setElevation(ui.px(25)); // over the card
        web = new WebView(a);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setDomStorageEnabled(true);
        web.setBackgroundColor(Color.BLACK);
        web.setFocusable(false); // the remote talks to the pop-up's rows; the player is driven from here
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
        layer.addView(frame, new FrameLayout.LayoutParams(ui.px(slotW), ui.px(slotH)));
        slot.addOnLayoutChangeListener((v, l, tp, r, bt, ol, ot, or, ob) -> place());
        if (Device.touch(a)) fingers();

        host.addView(layer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        full.requestFocus();
    }

    /**
     * The card's width, the video's width and height in design px: 720 / 648 x 365; upright on a phone as wide as
     * the page between its edges, the video 16:9 of what is inside it.
     */
    private int[] sizes() {
        int cardW = Look.narrow(a) ? Math.round(Look.dw(a)) - 2 * Look.edge(a) : 720;
        int slotW = cardW - 72, slotH = Look.narrow(a) ? Math.round(slotW * 9 / 16f) : 365;
        return new int[]{cardW, slotW, slotH};
    }

    /** The phone turned under the pop-up: the card and the video's place take the new width; the video plays on. */
    void resized() {
        if (layer == null) return;
        int[] size = sizes();
        ViewGroup.LayoutParams cl = card.getLayoutParams();
        cl.width = ui.px(size[0]);
        card.setLayoutParams(cl);
        ViewGroup.LayoutParams sl = slot.getLayoutParams();
        sl.width = ui.px(size[1]);
        sl.height = ui.px(size[2]);
        slot.setLayoutParams(sl); // place() follows the slot's new layout
    }

    /**
     * By finger in full screen: a tap on the video shows a bar of the player's buttons at the top for 3 s (the
     * video's own controls still get the tap). The buttons do what the keys do.
     */
    private void fingers() {
        LibraryUi.FlowRow bar = new LibraryUi.FlowRow(a, ui.px(12), ui.px(12));
        bar.setPadding(ui.px(24), ui.px(24), ui.px(24), ui.px(24));
        bar.addView(fingerButton("Play / pause", () -> js("if(v.paused)v.play();else v.pause();")));
        bar.addView(fingerButton("Back 10 s", () -> js("v.currentTime=Math.max(0,v.currentTime-10);")));
        bar.addView(fingerButton("Ahead 10 s", () -> js("v.currentTime=v.currentTime+10;")));
        bar.addView(fingerButton("Leave full screen", this::toggleFull));
        bar.setElevation(ui.px(26)); // over the video
        bar.setVisibility(View.GONE);
        fingerBar = bar;
        layer.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        final android.view.GestureDetector taps = new android.view.GestureDetector(a, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapUp(android.view.MotionEvent e) {
                if (fullScreen) showBar();
                return false;
            }
        });
        web.setOnTouchListener((v, e) -> { taps.onTouchEvent(e); return false; }); // the player gets every touch too
    }

    private View fingerButton(String label, final Runnable run) {
        TextView b = ui.button(LibraryUi.SECONDARY, label, null, LibraryUi.S_76, () -> { run.run(); if (fullScreen) showBar(); });
        b.setLayoutParams(new ViewGroup.MarginLayoutParams(b.getLayoutParams()));
        return b;
    }

    private void showBar() {
        if (fingerBar == null) return;
        fingerBar.setVisibility(View.VISIBLE);
        fingerBar.removeCallbacks(hideBar);
        fingerBar.postDelayed(hideBar, 3000);
    }

    private View row(Icons.Icon icon, String label, Runnable click) {
        return ui.menuRow(icon, label, null, false, LibraryUi.ROW_PLAIN, click);
    }

    private static TextView labelOf(View row) {
        ViewGroup g = (ViewGroup) row;
        for (int i = 0; i < g.getChildCount(); i++) if (g.getChildAt(i) instanceof TextView) return (TextView) g.getChildAt(i);
        return null;
    }

    private void addRow(View r, int in) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.leftMargin = -in;
        l.rightMargin = -in;
        l.topMargin = ui.px(2) - in;
        card.addView(r, l);
    }

    /** The video over its place in the card, or over the whole screen. */
    private void place() {
        if (layer == null || frame == null) return;
        FrameLayout.LayoutParams lp;
        if (fullScreen) {
            lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        } else {
            int[] p = new int[2], l = new int[2];
            slot.getLocationInWindow(p);
            layer.getLocationInWindow(l);
            lp = new FrameLayout.LayoutParams(slot.getWidth(), slot.getHeight());
            float s = Device.scale(a); // the screen shown scaled (a Fold opened): window px into the layout's
            lp.leftMargin = Math.round((p[0] - l[0]) / s);
            lp.topMargin = Math.round((p[1] - l[1]) / s);
        }
        frame.setLayoutParams(lp);
    }

    /** Full screen: the player fills the screen and the card hides; OK / Back / ◀ ▶ still work. */
    private void toggleFull() {
        fullScreen = !fullScreen;
        frame.setBackground(fullScreen ? null : ui.round(Color.BLACK, 16));
        card.setAlpha(fullScreen ? 0f : 1f);
        layer.setBackgroundColor(fullScreen ? Color.BLACK : 0xCC0C0B0F);
        if (fullLabel != null) fullLabel.setText(fullScreen ? "Leave full screen" : "Full screen");
        if (fingerBar != null && !fullScreen) { fingerBar.removeCallbacks(hideBar); fingerBar.setVisibility(View.GONE); }
        place();
        full.requestFocus();
    }

    private void openApp() {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + video)));
            close();
        } catch (Exception e) {
            Toasts.show(a, "No YouTube app on " + Device.here(a), Toasts.WARN);
        }
    }

    void close() {
        if (layer == null) return;
        try { web.loadUrl("about:blank"); web.destroy(); } catch (Exception ignored) { }
        if (fingerBar != null) { fingerBar.removeCallbacks(hideBar); fingerBar = null; }
        host.removeView(layer);
        layer = null;
        if (before != null && before.isAttachedToWindow() && before.isShown()) before.requestFocus();
        before = null;
        Runnable r = onClose;
        onClose = null;
        if (r != null) r.run();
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
        if ((k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) && fullScreen) return true; // the rows are hidden
        if (k == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) { if (down) js("v.currentTime=v.currentTime+10;"); return true; }
        if (k == KeyEvent.KEYCODE_MEDIA_REWIND) { if (down) js("v.currentTime=Math.max(0,v.currentTime-10);"); return true; }
        // the rows: keep focus inside the card (nothing on the page behind it)
        if ((k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_LEFT
                || k == KeyEvent.KEYCODE_DPAD_RIGHT) && down) {
            View f = a.getCurrentFocus();
            View next = f == null ? null : f.focusSearch(k == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP : k == KeyEvent.KEYCODE_DPAD_DOWN
                    ? View.FOCUS_DOWN : k == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : View.FOCUS_RIGHT);
            if (next != null && isIn(next, card)) next.requestFocus();
            return true;
        }
        return false;
    }

    private static boolean isIn(View v, View group) {
        for (android.view.ViewParent p = v.getParent(); p != null; p = p.getParent()) if (p == group) return true;
        return false;
    }
}
