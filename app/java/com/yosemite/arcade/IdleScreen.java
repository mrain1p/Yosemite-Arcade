package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Settings > Home & library > Idle screen: after 5 or 15 minutes without a press on one of Yosemite Arcade's own
 * screens, the library's art fades in and slowly changes (a game every 10 s, the picture drifting), with the
 * clock. Any press only takes it away. Off by default. Not over games (streams and in-browser games are not
 * TvActivity screens), not while a dialog has the window, not over a game's trailer (TrailerPlayer.isUp).
 */
final class IdleScreen {
    private IdleScreen() { }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long SLIDE_MS = 10_000, CHECK_MS = 15_000, LIST_MS = 30 * 60_000L;

    private static long lastPress = SystemClock.uptimeMillis();
    private static Activity host;
    private static FrameLayout shown;

    /**
     * The slideshow's games of the server in use, all in one object (rule 12): forget() replaces it, so a field added
     * here is forgotten with the rest. load() takes the reference before it asks RomM: a list that comes after a
     * switch lands in the object it started with, which nobody reads any more.
     */
    private static final class Kept {
        final List<Library.Game> games = new ArrayList<>();
        long gamesAt;
        String gamesBase;
        int next;
    }

    private static volatile Kept kept = new Kept(); // (used on the main thread)

    /** Another server or person (Who): the slideshow was the last one's recently played (CL-D4). Main thread. */
    static void forget() { kept = new Kept(); }
    private static boolean loading;

    private static final Runnable CHECK = new Runnable() {
        @Override public void run() {
            Activity a = host;
            if (a == null) return;
            MAIN.postDelayed(this, CHECK_MS);
            int min = UiPrefs.idleMinutes(a);
            if (min <= 0 || shown != null || !a.hasWindowFocus() || !Ui.alive(a) || TrailerPlayer.isUp(a) || PartyCall.active()) return; // (never over a party's cameras and voices)
            if (SystemClock.uptimeMillis() - lastPress >= min * 60_000L) show(a);
        }
    };

    /** A screen came to the front: start watching for no presses. */
    static void resume(Activity a) {
        host = a;
        lastPress = SystemClock.uptimeMillis();
        MAIN.removeCallbacks(CHECK);
        MAIN.postDelayed(CHECK, CHECK_MS);
    }

    /** The screen left the front. */
    static void pause(Activity a) {
        if (host != a) return;
        MAIN.removeCallbacks(CHECK);
        hide(false);
        host = null;
    }

    /** Every key on our screens: true when it only took the idle screen away (the press is used up). */
    static boolean key(KeyEvent e) {
        lastPress = SystemClock.uptimeMillis();
        if (shown == null) return false;
        if (e.getAction() == KeyEvent.ACTION_UP) hide(true);
        return true;
    }

    /** Every touch on our screens: true when it only took the idle screen away (the whole tap is used up). */
    static boolean touch(android.view.MotionEvent e) {
        lastPress = SystemClock.uptimeMillis();
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) tapAway = shown != null;
        if (!tapAway) return false;
        int act = e.getActionMasked();
        if (act == android.view.MotionEvent.ACTION_UP || act == android.view.MotionEvent.ACTION_CANCEL) {
            tapAway = false;
            hide(true);
        }
        return true;
    }

    private static boolean tapAway; // this touch began on the idle screen

    // ---- showing ---------------------------------------------------------------------------------

    private static int px(Activity a, float v) { return Look.px(a, v); }

    private static void show(Activity a) {
        ViewGroup root = (ViewGroup) a.getWindow().getDecorView();
        FrameLayout f = new FrameLayout(a);
        f.setBackgroundColor(Look.PAGE);
        f.setClickable(true);
        f.setFocusable(false);

        ImageView back = new ImageView(a);
        back.setScaleType(ImageView.ScaleType.CENTER_CROP);
        back.setAlpha(0f);
        if (Build.VERSION.SDK_INT >= 31) {
            back.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(px(a, 56), px(a, 56), android.graphics.Shader.TileMode.CLAMP));
        }
        f.addView(back, new FrameLayout.LayoutParams(-1, -1));
        View scrim = new View(a);
        scrim.setBackgroundColor(Look.alpha(Look.VEIL, 0x99));
        f.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        // the game: cover on the left, its name and console beside it, drifting a little each time (burn-in)
        LinearLayout game = new LinearLayout(a);
        game.setGravity(Gravity.CENTER_VERTICAL);
        game.setAlpha(0f);
        ImageView cover = new ImageView(a);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(Look.round(a, Look.CARD, 16));
        cover.setClipToOutline(true);
        game.addView(cover, new LinearLayout.LayoutParams(px(a, 360), px(a, 480)));
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView console = text(a, "", 22, Look.LAVENDER, 700);
        Look.caps(console, .12f);
        TextView title = text(a, "", 56, Look.TEXT, 700);
        title.setMaxLines(3);
        title.setPadding(0, px(a, 12), 0, 0);
        words.addView(console);
        words.addView(title, new LinearLayout.LayoutParams(px(a, 900), -2));
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, -2);
        wl.leftMargin = px(a, 64);
        game.addView(words, wl);
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL);
        gl.leftMargin = px(a, 200);
        f.addView(game, gl);

        TextClock clock = new TextClock(a);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        clock.setTextColor(Look.SOFT);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(a, 64));
        clock.setTypeface(Look.font(500));
        clock.setIncludeFontPadding(false);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        cl.topMargin = px(a, 72);
        cl.rightMargin = px(a, 96);
        f.addView(clock, cl);

        TextView hint = text(a, Device.touch(a) ? "Yosemite Arcade  ·  tap to go on" : "Yosemite Arcade  ·  press any button", 20, Look.DIM, 500);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        hl.bottomMargin = px(a, 64);
        hl.rightMargin = px(a, 96);
        f.addView(hint, hl);

        f.setAlpha(0f);
        root.addView(f, new FrameLayout.LayoutParams(-1, -1));
        f.animate().alpha(1f).setDuration(1200).setInterpolator(Look.EASE).start();
        shown = f;
        Slides s = new Slides(a, f, back, game, cover, console, title);
        f.setTag(s);
        load(a, s);
    }

    private static TextView text(Activity a, String s, float size, int color, int weight) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(a, size));
        t.setTypeface(Look.font(weight));
        t.setIncludeFontPadding(false);
        return t;
    }

    private static void hide(boolean fade) {
        final FrameLayout f = shown;
        shown = null;
        if (f == null) return;
        Object s = f.getTag();
        if (s instanceof Slides) ((Slides) s).stop();
        final ViewGroup p = (ViewGroup) f.getParent();
        if (p == null) return;
        if (!fade) { p.removeView(f); return; }
        f.animate().alpha(0f).setDuration(250).withEndAction(() -> p.removeView(f)).start();
    }

    /** Recently played and recently added games with covers, kept 30 min. */
    private static void load(Activity a, Slides s) {
        Store.Server srv = new Store(a).active();
        final String base = Library.known(srv);
        if (base == null) return; // not connected yet: clock only
        final Kept k = kept; // (the list goes into what is kept now: after a switch it lands in the last one's)
        if (base.equals(k.gamesBase) && SystemClock.uptimeMillis() - k.gamesAt < LIST_MS && !k.games.isEmpty()) { s.start(); return; }
        if (loading) return;
        loading = true;
        Work.NET.execute(() -> {
            List<Library.Game> got = new ArrayList<>();
            String r = base + "/api/roms?";
            try {
                got.addAll(Library.games(r + "order_by=last_played&order_dir=desc&limit=40&" + Library.GROUPED));
                got.addAll(Library.games(r + "order_by=created_at&order_dir=desc&limit=40&" + Library.GROUPED));
            } catch (Exception ignored) { }
            List<Library.Game> keep = new ArrayList<>();
            java.util.Set<Integer> ids = new java.util.HashSet<>();
            for (Library.Game g : got) if (!g.cover.isEmpty() && ids.add(g.id)) keep.add(g);
            Collections.shuffle(keep);
            MAIN.post(() -> {
                loading = false;
                if (keep.isEmpty()) return;
                k.games.clear();
                k.games.addAll(keep);
                k.gamesAt = SystemClock.uptimeMillis();
                k.gamesBase = base;
                k.next = 0;
                if (shown != null && shown.getTag() == s) s.start();
            });
        });
    }

    /** One game after another, the backdrop drifting. */
    private static final class Slides implements Runnable {
        final Activity a;
        final FrameLayout f;
        final ImageView back, cover;
        final LinearLayout game;
        final TextView console, title;
        boolean stopped, started;
        int step, misses; // misses: covers in a row that couldn't be loaded

        Slides(Activity a, FrameLayout f, ImageView back, LinearLayout game, ImageView cover, TextView console, TextView title) {
            this.a = a; this.f = f; this.back = back; this.game = game; this.cover = cover; this.console = console; this.title = title;
        }

        void start() {
            if (started || stopped) return;
            started = true;
            run();
        }

        void stop() {
            stopped = true;
            MAIN.removeCallbacks(this);
        }

        @Override public void run() {
            final Kept k = kept;
            if (stopped || k.games.isEmpty()) return;
            final Library.Game g = k.games.get(k.next++ % k.games.size());
            final String base = k.gamesBase;
            final int w = px(a, 360), h = px(a, 480);
            final android.content.Context app = a.getApplicationContext();
            Work.NET.execute(() -> {
                Bitmap bm = RommPictures.image(app, base, g.cover, w, h);
                MAIN.post(() -> {
                    if (stopped) return;
                    if (bm == null) {
                        // try the next game; after a whole round with no cover (the server gone, nothing kept), one try
                        // a slide's time until one comes: the TV sits idle for hours, and asked twice a second (WL-D9)
                        MAIN.postDelayed(this, ++misses >= kept.games.size() ? SLIDE_MS : 500); // (the list there is now)
                        return;
                    }
                    misses = 0;
                    show(g, bm);
                    MAIN.postDelayed(this, SLIDE_MS);
                });
            });
        }

        private void show(Library.Game g, Bitmap bm) {
            step++;
            Runnable swap = () -> {
                cover.setImageBitmap(Library.whole(bm, px(a, 360), px(a, 480)));
                back.setImageBitmap(bm);
                console.setText(g.platformName);
                title.setText(g.name);
                // move the block a little each time so nothing sits in one place for long
                FrameLayout.LayoutParams gl = (FrameLayout.LayoutParams) game.getLayoutParams();
                gl.leftMargin = px(a, 160 + (step % 4) * 30);
                gl.topMargin = px(a, ((step % 3) - 1) * 40);
                game.setLayoutParams(gl);
                game.animate().alpha(1f).setDuration(900).setInterpolator(Look.EASE).start();
                back.setScaleX(1.08f); back.setScaleY(1.08f);
                back.setTranslationX(step % 2 == 0 ? -px(a, 40) : px(a, 40));
                back.animate().alpha(.55f).setDuration(1200).start();
                back.animate().translationX(step % 2 == 0 ? px(a, 40) : -px(a, 40)).scaleX(1.16f).scaleY(1.16f)
                        .alpha(.55f).setDuration(SLIDE_MS + 1500).setInterpolator(new android.view.animation.LinearInterpolator()).start();
            };
            if (game.getAlpha() == 0f) { swap.run(); return; }
            game.animate().alpha(0f).setDuration(600).withEndAction(swap).start();
            back.animate().alpha(0f).setDuration(600).start();
        }
    }
}
