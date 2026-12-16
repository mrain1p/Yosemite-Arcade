package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * A game's trailer over the game page (the page's Trailer button). YouTube's own embeddable player (the only allowed
 * way to play YouTube outside its app) through its IFrame API, in a WebView of our own page (assets/trailer.html),
 * with YouTube's bars, end cards and annotations left out by its own embed options; the app's controls sit beside
 * the player, never over it, and nothing of what YouTube draws is covered, cut or hidden.
 * <p>
 * TV: a card TV_CARD of the screen wide, centred over the dimmed page: the video 16:9 with square corners, VIDEO_IN
 * inside the card's rounded edge, the line under it (Line: where it plays), the game's name and the time, then the
 * controls (Play / Pause, back 10 s, ahead 10 s, Full screen, Close). X or ⏯ plays / pauses anywhere,
 * ⏪ ⏩ jump 10 s; in full screen OK plays / pauses, ◀ ▶ jump 10 s and Back comes back to the card; Back on the card
 * closes it.
 * <p>
 * The line (TV): Up from the controls focuses it (in full screen Up brings it up, under the video, which gives it room
 * rather than have it drawn over the picture). A knob marks where it plays; ◀ ▶ move the knob (STEP_S, FAST_STEP_S
 * once held FAST_AFTER_MS: scrubTo) and the time shows the knob's; OK or Down goes there and plays; Back, or Down
 * without a move, leaves it. While the knob isn't moved it follows the playing position.
 * <p>
 * Phone or tablet: straight into full screen, the screen turned sideways while it plays (Device.turn, held by
 * GameActivity.heldSideways); the controls stand in the black room beside the video (fullBox), show on a tap (kept
 * from the player: YouTube's own buttons stay away) or a controller's press and go after BAR_MS. Back closes and gives
 * the screen its own way up again.
 * <p>
 * Keys: while it is up, no key of ours reaches the page behind it (controlKey); the focus stays on the controls.
 * <p>
 * The player's WebView is never clipped: no outline clip, no rounded corners, in any layout. Old WebViews (Fire OS 6,
 * Android 7.1) draw the video black inside a clip that isn't a plain rectangle: sound and the clock, no picture. The
 * video is a square-cornered rectangle wherever it sits; the card keeps its round corners by holding it VIDEO_IN in.
 * <p>
 * A video YouTube won't play here (its owner allows it only on YouTube, it's gone, the player can't load) says so in
 * plain words beside the player (errorWords), and the focus goes to Close (home): OK closes it. Nothing sends the
 * player out of the app to YouTube.
 * <p>
 * First impression: the moment it opens, the video's own YouTube picture (thumbUrl) is fetched and fills the video's
 * place UNDER the WebView, which is see-through until YouTube's player draws there itself; it goes when the video
 * plays. It is fetched on the Trailer press only, never before: nothing is loaded or warmed up while the page is
 * browsed. The event log says once how long the picture and the first played frame took ("Trailer: playing after").
 */
final class TrailerPlayer {

    /** The TV's card: this share of the screen's width. The video is 16:9 across it (VIDEO_IN in), the controls under it. */
    static final float TV_CARD = .70f;

    /**
     * The TV's card: the video sits this many design px in from the card's left, top and right edge, so its square
     * corners stay inside the card's round ones (CARD_R: at least CARD_R x (1 - 1/sqrt 2), about 8.2) and a focus
     * ring at the ends of the line under it has room.
     */
    static final int VIDEO_IN = 24, CARD_R = 28;

    /** In the hand: how long the controls stay after a tap or a press. */
    static final int BAR_MS = 3000;

    /** How long the player may take to be ready before the card says it didn't load. */
    static final int LOAD_MS = 20000;

    /** How often the player's state (playing, time, an error) is read. */
    private static final int TICK_MS = 500;

    /** The page's address: YouTube needs a referrer (error 153 without one); the page itself comes from the app. */
    private static final String BASE = "https://com.yosemite.arcade/";

    private final Activity a;
    private final FrameLayout host;
    private final String video; // a checked video id (videoId), or null when RomM's isn't one
    private final String raw;   // RomM's, as it came (for the event log)
    private final String name;
    private final LibraryUi ui;
    private final boolean hand;

    private FrameLayout layer, frame;
    private WebView web;
    private Runnable onClose;
    private View before; // what had focus on the page: it gets it back when the trailer closes
    private boolean fullScreen;

    // the TV's card
    private LinearLayout card;
    private View slot;            // where the video sits in the card
    private Line line;            // the line under the video in the card
    private Line fsLine;          // the same in full screen: up only after Up, in the room under the video
    private View cameFrom;        // the control Up left for the line: Down, OK or Back go back to it
    private long lastStep;        // when the knob last moved (a held ◀ ▶ moves it every STEP_EVERY_MS)
    private View fullButton;

    // in the hand: the two columns beside the video
    private LinearLayout leftCol, rightCol;
    private final Runnable hideBar = this::hideColumns;

    // both
    private View playButton, closeButton;
    /** Play, back and ahead 10 s, and Full screen: they go when YouTube refuses the video (nothing to play). */
    private final java.util.List<View> videoControls = new java.util.ArrayList<>();
    private ImageView playIcon;
    private TextView time, note;
    private boolean playing, ready;
    private int shownError;
    private long opened;
    private boolean noteForLoad;
    private long openedWall;  // the wall clock at the press: the page's own times (Date.now) are measured from it
    private long posterMs = -1; // how long the video's picture took to show, -1 not (yet)
    private boolean played;   // the first played frame was seen (and logged)
    private ImageView poster; // the video's picture under the player until it plays

    TrailerPlayer(Activity a, FrameLayout host, String videoId, String gameName) {
        this.a = a;
        this.host = host;
        this.raw = videoId == null ? "" : videoId;
        this.video = videoId(videoId);
        this.name = gameName == null || gameName.isEmpty() ? "Trailer" : gameName;
        this.ui = new LibraryUi(a);
        this.hand = Device.touch(a);
    }

    /**
     * The screen a trailer is up on, or null. While it is, nothing else of ours that stays on screen is drawn over
     * the player: the corner cards hide and new ones wait (PlayingWatch.trailer), the party call's camera strip hides
     * (PartyCall.trailer), the idle screen waits (IdleScreen). Only a toast (a few seconds) may pass over it.
     */
    private static Activity upOn;

    static boolean isUp(Activity a) { return a != null && a == upOn; }

    /** A trailer is up on any screen (its page shares the app's one page process: MainActivity.mayEndPageProcess). */
    static boolean anyUp() { return upOn != null; }

    boolean showing() { return layer != null; }

    /** In the hand, while it is up: the screen is held sideways (GameActivity.heldSideways, Device.turn). */
    boolean holdsSideways() { return hand && layer != null; }

    /** Runs after the trailer has closed (any way: Close, Back, the page leaving). */
    void setOnClose(Runnable r) { onClose = r; }

    void show() {
        if (layer != null) return;
        before = a.getCurrentFocus();
        opened = SystemClock.uptimeMillis();
        openedWall = System.currentTimeMillis();
        posterMs = -1;
        played = false;
        layer = new FrameLayout(a);
        layer.setClickable(true);
        layer.setBackgroundColor(hand ? Color.BLACK : Look.SCRIM);

        frame = new FrameLayout(a);
        frame.setBackgroundColor(Color.BLACK);
        frame.setOutlineProvider(null); // never a clip around the player (see above), and no shadow on the card
        if (video != null) {
            poster = new ImageView(a);
            poster.setScaleType(ImageView.ScaleType.CENTER_CROP); // hqdefault is 4:3 with bars: the 16:9 middle fills it
            poster.setScaleX(1.03f); // (and a little more: the bars' soft edge left a dark line at the top)
            poster.setScaleY(1.03f);
            frame.addView(poster, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            fetchPoster(layer);
        }
        web = player();
        frame.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        videoControls.clear();
        if (hand) buildHand();
        else buildCard();

        layer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) v.post(this::place);
        });
        host.addView(layer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        upOn = a;
        PartyCall.trailer();
        PlayingWatch.trailer(a, true);
        if (hand) {
            Device.turn(a); // sideways while it plays (GameActivity.heldSideways)
            layer.requestFocus(); // (with a controller: off the page's Trailer button; a finger has no focus)
            showColumns(true);
        } else {
            playButton.requestFocus();
        }
        if (video == null) showNote(2);
        layer.postDelayed(tick, TICK_MS);
    }

    // ---- the player --------------------------------------------------------------------------------------

    private WebView player() {
        WebView w = new WebView(a);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setDomStorageEnabled(true);
        w.setBackgroundColor(Color.TRANSPARENT); // the video's picture under it shows until YouTube's player draws
        w.setFocusable(false); // the remote talks to our controls; the player is driven from here
        w.setWebChromeClient(new WebChromeClient());
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return r.isForMainFrame(); // stay on the player: no YouTube pages inside, and nothing opens YouTube outside
            }
            // the player's process ended under it (memory on a small TV): without an answer Android closes the whole
            // app (every web view shares that process). The trailer closes and says so.
            @Override public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail d) {
                a.runOnUiThread(() -> playerGone(v));
                return true;
            }
        });
        if (video != null) {
            try {
                String page = Romm.read(a.getAssets().open("trailer.html")).replace("%VIDEO%", video);
                w.loadDataWithBaseURL(BASE, page, "text/html", "utf-8", null);
            } catch (Exception e) {
                DebugLog.add(a, DebugLog.ERROR, "Trailer: no player page (" + e + ")");
            }
        }
        return w;
    }

    /** The player's page went with its process: the dead view is let go, and a trailer still up closes with a word. */
    private void playerGone(WebView dead) {
        boolean ours = dead == web;
        if (ours) web = null; // (close() must not load a page into it)
        if (dead.getParent() instanceof ViewGroup) ((ViewGroup) dead.getParent()).removeView(dead);
        try { dead.destroy(); } catch (Exception ignored) { }
        if (!ours || layer == null) return;
        DebugLog.add(a, DebugLog.CRASH, "Trailer: its page stopped; closed");
        close();
        Toasts.show(a, "The trailer stopped working. Open it again to watch it.", Toasts.WARN, 5000);
    }

    /** YouTube's own picture of a video (a checked id): hqdefault (480 x 360, 4:3 with bars), else mqdefault (320 x 180). */
    static String thumbUrl(String id, boolean high) {
        return "https://i.ytimg.com/vi/" + id + "/" + (high ? "hqdefault" : "mqdefault") + ".jpg";
    }

    /** The video's picture, in the background; shown under the player unless it already plays or the trailer closed. */
    private void fetchPoster(final FrameLayout mine) {
        final String id = video;
        Work.SLOW.execute(() -> {
            android.graphics.Bitmap b = thumb(thumbUrl(id, true));
            if (b == null) b = thumb(thumbUrl(id, false));
            final android.graphics.Bitmap got = b;
            if (got != null) mine.post(() -> {
                if (layer != mine || poster == null) return;
                poster.setImageBitmap(got);
                posterMs = SystemClock.uptimeMillis() - opened;
            });
        });
    }

    /** One picture from YouTube's picture host (not RomM: nothing of the sign-in goes with it), or null. */
    private static android.graphics.Bitmap thumb(String url) {
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(5000);
            if (c.getResponseCode() != 200) return null; // a video without one: YouTube answers 404 with a grey stand-in
            try (java.io.InputStream in = c.getInputStream()) { return android.graphics.BitmapFactory.decodeStream(in); }
        } catch (Exception | OutOfMemoryError e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** The first played frame: the picture under the player goes, and the event log says how long it all took. */
    private void firstPlay(JSONObject o) {
        played = true;
        if (poster != null) { frame.removeView(poster); poster = null; }
        long at = o.optLong("p") - openedWall, ready = o.optLong("rt") - openedWall;
        DebugLog.add(a, DebugLog.EVENT, "Trailer: playing after " + at + " ms (its picture "
                + (posterMs < 0 ? "not shown" : "after " + posterMs + " ms") + ", the player ready after " + ready + " ms)");
    }

    private void js(String code) { if (web != null && ready) web.evaluateJavascript(code, null); }

    private void toggle() { js("cmd('toggle')"); }

    private void seek(int s) { js("cmd('seek'," + s + ")"); }

    /** Reads the player twice a second: playing or not, the time, an error, still not ready. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (layer == null || web == null) return;
            web.evaluateJavascript("typeof st==='function'?st():null", TrailerPlayer.this::state);
            layer.postDelayed(this, TICK_MS);
        }
    };

    private void state(String json) {
        if (layer == null) return;
        JSONObject o;
        try { o = json == null || "null".equals(json) ? null : new JSONObject(json); } catch (Exception e) { o = null; }
        if (o != null) {
            ready = o.optInt("r") == 1;
            int s = o.optInt("s", -1), err = o.optInt("e");
            setPlaying(s == 1 || s == 3);
            if (!played && o.optLong("p") > 0) firstPlay(o);
            double t = o.optDouble("t", 0), d = o.optDouble("d", 0);
            if (line != null) line.set(t, d);
            if (fsLine != null) fsLine.set(t, d);
            showTime(t, d);
            if (err != 0 && err != shownError) {
                DebugLog.add(a, DebugLog.EVENT, "Trailer: YouTube said " + err + " for " + raw);
                showNote(err);
                return;
            }
            if (ready && noteForLoad) hideNote();
        }
        if (!ready && shownError == 0 && !noteForLoad && video != null && SystemClock.uptimeMillis() - opened > LOAD_MS) {
            DebugLog.add(a, DebugLog.EVENT, "Trailer: the player wasn't ready after " + LOAD_MS / 1000 + " s");
            noteForLoad = true;
            showNoteText("The trailer hasn't loaded yet. Check the connection.");
        }
    }

    /** The time beside the name: where it plays, or while the knob is moved, the knob's time (brighter). */
    private void showTime(double t, double d) {
        if (time == null) return;
        boolean marked = line != null && line.moved();
        time.setText(d > 0 ? clock(marked ? line.mark : t) + " / " + clock(d) : "");
        time.setTextColor(marked ? LibraryUi.TEXT : LibraryUi.MUTED);
    }

    private void setPlaying(boolean on) {
        if (playIcon == null || (on == playing && playIcon.getDrawable() != null)) return;
        playing = on;
        playIcon.setImageDrawable(Icons.draw(on ? Icons.I.PAUSE : Icons.I.PLAY, LibraryUi.TEXT));
        playButton.setContentDescription(on ? "Pause" : "Play");
    }

    // ---- the TV's card -----------------------------------------------------------------------------------

    /** The card's width in design px: TV_CARD of the 1920 wide screen. */
    static int cardWidth() { return Math.round(1920 * TV_CARD); }

    /** The video's width in the card in design px: VIDEO_IN in from both sides. */
    static int videoWidth() { return cardWidth() - 2 * VIDEO_IN; }

    /** The video's height in the card: 16:9 of its width. */
    static int videoHeight(int width) { return Math.round(width * 9 / 16f); }

    private void buildCard() {
        int in = ui.inset();
        int cardW = ui.px(cardWidth()), vidW = ui.px(videoWidth()), vin = ui.px(VIDEO_IN);
        card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ui.round(LibraryUi.CARD, CARD_R));
        card.setElevation(ui.px(24));
        card.setClipChildren(false);
        card.setClipToPadding(false);

        slot = new View(a);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(vidW, videoHeight(vidW));
        sl.setMargins(vin, vin, vin, 0);
        card.addView(slot, sl);

        line = new Line(false);
        int lp = line.pad();
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(vidW + 2 * lp, line.tall());
        kl.setMargins(vin - lp, ui.px(6), vin - lp, 0); // its track runs exactly under the video, its ring has room at both ends
        card.addView(line, kl);

        LinearLayout band = new LinearLayout(a);
        band.setOrientation(LinearLayout.VERTICAL);
        band.setClipChildren(false);
        band.setClipToPadding(false);
        band.setPadding(ui.px(32), ui.px(6), ui.px(32), ui.px(24) - in);

        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = ui.line("", 26, LibraryUi.TEXT, false);
        title.setTypeface(Look.font(700));
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(name);
        int st = sb.length();
        sb.append("  ·  Trailer");
        sb.setSpan(new android.text.style.ForegroundColorSpan(LibraryUi.MUTED), st, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new Look.FontSpan(Look.font(500), ui.px(21)), st, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setText(sb);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        time = ui.text("", 19, LibraryUi.MUTED, 500);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.leftMargin = ui.px(16);
        time.setMinWidth(ui.px(120));
        time.setGravity(Gravity.END);
        head.addView(time, tl);
        band.addView(head);

        note = noteView();
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = ui.px(14);
        band.addView(note, nl);

        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        playButton = round(Icons.I.PLAY, null, "Play", 64, this::toggle);
        row.addView(playButton);
        row.addView(videoControl(spaced(round(Icons.I.BACK, "10", "Back 10 seconds", 64, () -> seek(-10)), 6, 0)));
        row.addView(videoControl(spaced(round(Icons.I.AHEAD, "10", "Ahead 10 seconds", 64, () -> seek(10)), 6, 0)));
        row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        fullButton = ui.button(LibraryUi.SECONDARY, "Full screen", Icons.I.FULL, LibraryUi.S_64, this::toggleFull);
        row.addView(videoControl(fullButton));
        videoControl(playButton);
        closeButton = ui.button(LibraryUi.SECONDARY, "Close", Icons.I.CLOSE, LibraryUi.S_64, this::close);
        row.addView(spaced(closeButton, 6, 0));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = ui.px(16) - in;
        rl.leftMargin = -in;
        rl.rightMargin = -in;
        band.addView(row, rl);
        card.addView(band);

        layer.addView(card, new FrameLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        frame.setElevation(ui.px(24)); // as high as the card and added after it: drawn over its top
        layer.addView(frame, new FrameLayout.LayoutParams(vidW, videoHeight(vidW)));
        fsLine = new Line(true);
        fsLine.setVisibility(View.GONE);
        layer.addView(fsLine, new FrameLayout.LayoutParams(1, 1));
        // the video follows its slot whenever the card is laid out again: a note coming or going changes the card's
        // height, and the centred card moves while the slot stays where it is inside it
        card.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> place());
    }

    /** A control that works the video (videoControls). */
    private View videoControl(View v) { videoControls.add(v); return v; }

    /** A control with room before it (left, top in design px), keeping its own size. */
    private View spaced(View v, float left, float top) {
        LinearLayout.LayoutParams l = (LinearLayout.LayoutParams) v.getLayoutParams();
        l.leftMargin = ui.px(left);
        l.topMargin = ui.px(top);
        l.gravity = Gravity.CENTER;
        return v;
    }

    /**
     * A round control: an icon (with a small number in it: the 10 of back / ahead 10 s), size design px across, the
     * focus ring around it as on every control.
     */
    private View round(Icons.Icon icon, String mark, String says, float size, Runnable click) {
        FrameLayout b = new FrameLayout(a);
        int in = ui.inset();
        b.setBackground(Look.control(a, ui.round(Look.RAISED, LibraryUi.PILL), LibraryUi.PILL));
        Look.noShadow(b);
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(Icons.draw(icon, LibraryUi.TEXT));
        float ic = size * (mark == null ? .44f : .62f);
        b.addView(iv, new FrameLayout.LayoutParams(ui.px(ic), ui.px(ic), Gravity.CENTER));
        if (mark != null) {
            TextView m = ui.text(mark, Math.max(17, size * .22f), LibraryUi.TEXT, 700);
            m.setIncludeFontPadding(false);
            b.addView(m, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        } else if (icon == Icons.I.PLAY) {
            playIcon = iv;
        }
        b.setContentDescription(says);
        b.setLayoutParams(new LinearLayout.LayoutParams(ui.px(size) + 2 * in, ui.px(size) + 2 * in));
        ui.clickable(b, () -> { click.run(); if (hand) showColumns(true); });
        ui.lift(b);
        return b;
    }

    /** Something to know (the video won't play here): an amber stripe at its left, plain words; hidden until needed. */
    private TextView noteView() {
        TextView n = ui.text("", 19, LibraryUi.SOFT, 400);
        LayerDrawable l = new LayerDrawable(new android.graphics.drawable.Drawable[]{ui.round(Look.AMBER, 14), ui.round(Look.RAISED, 14)});
        l.setLayerInset(1, ui.px(6), 0, 0, 0);
        n.setBackground(l);
        n.setPadding(ui.px(24), ui.px(12), ui.px(20), ui.px(12));
        Look.lineHeight(n, 1.35f);
        n.setVisibility(View.GONE);
        return n;
    }

    // ---- in the hand ---------------------------------------------------------------------------------------

    /** A column's width in design px: a 96 round control and its ring, with a little room. */
    private static final int COL = 140;

    private void buildHand() {
        layer.addView(frame, new FrameLayout.LayoutParams(1, 1));
        leftCol = column();
        closeButton = round(Icons.I.CLOSE, null, "Close", 96, this::close);
        leftCol.addView(closeButton);
        leftCol.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1));
        time = ui.text("", 19, LibraryUi.MUTED, 500);
        time.setGravity(Gravity.CENTER);
        leftCol.addView(time, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        leftCol.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1));
        leftCol.addView(new View(a), new LinearLayout.LayoutParams(1, ui.px(96) + 2 * ui.inset())); // Close's height: the time stays in the middle

        rightCol = column();
        rightCol.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1));
        rightCol.addView(videoControl(round(Icons.I.BACK, "10", "Back 10 seconds", 96, () -> seek(-10))));
        playButton = round(Icons.I.PLAY, null, "Play", 96, this::toggle);
        rightCol.addView(videoControl(spaced(playButton, 0, 16)));
        rightCol.addView(videoControl(spaced(round(Icons.I.AHEAD, "10", "Ahead 10 seconds", 96, () -> seek(10)), 0, 16)));
        rightCol.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1));

        layer.addView(leftCol, new FrameLayout.LayoutParams(ui.px(COL), ViewGroup.LayoutParams.MATCH_PARENT));
        layer.addView(rightCol, new FrameLayout.LayoutParams(ui.px(COL), ViewGroup.LayoutParams.MATCH_PARENT));

        note = noteView();
        note.setGravity(Gravity.CENTER);
        layer.addView(note, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // a tap anywhere shows our controls: on the black room (the layer) or on the video. A tap on the video is kept
        // from the player: it would call up YouTube's own bars and buttons over the video (the player is driven
        // through cmd() / st() and needs no touch)
        layer.setOnClickListener(v -> showColumns(true));
        final android.view.GestureDetector taps = new android.view.GestureDetector(a, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapUp(android.view.MotionEvent e) {
                showColumns(true);
                return true;
            }
        });
        web.setOnTouchListener((v, e) -> { taps.onTouchEvent(e); return true; });
        // a controller in the hand: while the columns are away the focus waits on the layer, never on the page behind
        layer.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) layer.setDefaultFocusHighlightEnabled(false); // (no tint over the video)
    }

    private LinearLayout column() {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setClipChildren(false);
        c.setClipToPadding(false);
        c.setPadding(0, ui.px(24), 0, ui.px(24));
        return c;
    }

    /** In the hand: the controls show (for BAR_MS, or for good while a note says the video won't play) or go. */
    private void showColumns(boolean on) {
        if (leftCol == null || layer == null) return;
        layer.removeCallbacks(hideBar);
        int v = on ? View.VISIBLE : View.INVISIBLE;
        leftCol.setVisibility(v);
        rightCol.setVisibility(v);
        if (on && note.getVisibility() != View.VISIBLE) layer.postDelayed(hideBar, BAR_MS);
    }

    /** BAR_MS after the last tap or press: the controls go; a controller's focus waits on the layer, not the page. */
    private void hideColumns() {
        View f = a.getCurrentFocus();
        if (f != null && inControls(f)) layer.requestFocus(); // (a hidden control would hand the focus to the page)
        showColumns(false);
    }

    // ---- placing -------------------------------------------------------------------------------------------

    /**
     * In the hand, and on a TV in full screen: where the 16:9 video goes in a w x h screen, with col px kept free
     * for the controls at each side (0: none) and bottom px under it (a note), and the edges' cut-out insets cutL /
     * cutR, which nothing is put in. Returns {x, y, width, height, left column x, right column x}: the video as large as
     * that leaves, centred; each column centred in the room beside it, outside the cut-out.
     */
    static int[] fullBox(int w, int h, int col, int bottom, int cutL, int cutR) {
        int side = col > 0 ? col + Math.max(cutL, cutR) : 0;
        int roomW = Math.max(1, w - 2 * side), roomH = Math.max(1, h - bottom);
        int vw = Math.min(roomW, Math.round(roomH * 16 / 9f));
        int vh = Math.round(vw * 9 / 16f);
        int x = (w - vw) / 2, y = (roomH - vh) / 2;
        int leftX = cutL + Math.max(0, (x - cutL - col) / 2);
        int rightX = x + vw + Math.max(0, (w - cutR - (x + vw) - col) / 2);
        return new int[]{x, y, vw, vh, leftX, rightX};
    }

    /** The video over its place in the card, or (in the hand, or full screen) as fullBox says. */
    private void place() {
        if (layer == null || frame == null) return;
        int w = layer.getWidth(), h = layer.getHeight();
        if (hand || fullScreen) {
            if (w <= 0 || h <= 0) return;
            int col = hand ? ui.px(COL) : 0;
            int noteH = 0;
            if (hand && note.getVisibility() == View.VISIBLE) {
                note.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1, w - 2 * col), View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED);
                noteH = note.getMeasuredHeight() + ui.px(32);
            }
            boolean lineUp = fullScreen && fsLine != null && fsLine.shown;
            if (lineUp) noteH = ui.px(FS_ROOM); // the line goes under the video, never over it: the video makes room
            int[] cut = hand ? cutouts() : new int[]{0, 0};
            int[] box = fullBox(w, h, col, noteH, cut[0], cut[1]);
            set(frame, box[0], box[1], box[2], box[3]);
            if (lineUp) {
                int lp = fsLine.pad(), lh = fsLine.tall();
                set(fsLine, box[0] - lp, box[1] + box[3] + (noteH - lh) / 2, box[2] + 2 * lp, lh);
            }
            if (hand) {
                set(leftCol, box[4], 0, col, h);
                set(rightCol, box[5], 0, col, h);
                FrameLayout.LayoutParams nl = (FrameLayout.LayoutParams) note.getLayoutParams();
                nl.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                nl.topMargin = box[1] + box[3] + ui.px(16);
                nl.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                note.setMaxWidth(Math.max(1, w - 2 * col));
                note.setLayoutParams(nl);
            }
        } else {
            int[] p = new int[2], l = new int[2];
            slot.getLocationInWindow(p);
            layer.getLocationInWindow(l);
            float s = Device.scale(a); // the screen shown scaled (a Fold opened): window px into the layout's
            set(frame, Math.round((p[0] - l[0]) / s), Math.round((p[1] - l[1]) / s), slot.getWidth(), slot.getHeight());
        }
    }

    private static void set(View v, int x, int y, int w, int h) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
        if (lp.leftMargin == x && lp.topMargin == y && lp.width == w && lp.height == h && lp.gravity == Gravity.NO_GRAVITY) return;
        lp.gravity = Gravity.NO_GRAVITY;
        lp.leftMargin = x;
        lp.topMargin = y;
        lp.width = w;
        lp.height = h;
        v.setLayoutParams(lp);
    }

    /** The display cut-out's depth at the left and right edges, in the layer's px (Android 9+; else none). */
    private int[] cutouts() {
        if (Build.VERSION.SDK_INT < 28 || layer.getRootWindowInsets() == null) return new int[]{0, 0};
        android.view.DisplayCutout c = layer.getRootWindowInsets().getDisplayCutout();
        if (c == null) return new int[]{0, 0};
        float s = Device.scale(a);
        return new int[]{Math.round(c.getSafeInsetLeft() / s), Math.round(c.getSafeInsetRight() / s)};
    }

    /** The phone turned, or a Fold opened: the video and the controls take the new size (the video plays on). */
    void resized() { if (layer != null) layer.post(this::place); }

    /** TV: full screen and back. The player fills the screen and the card hides; OK, ◀ ▶ and Back still work. */
    private void toggleFull() {
        if (hand) return;
        fullScreen = !fullScreen;
        if (fsLine != null) { fsLine.shown = false; fsLine.mark = -1; fsLine.setVisibility(View.GONE); }
        card.setAlpha(fullScreen ? 0f : 1f); // not hidden: Full screen keeps the focus, so nothing on the page gets it
        layer.setBackgroundColor(fullScreen ? Color.BLACK : Look.SCRIM);
        place();
        fullButton.requestFocus();
    }

    // ---- a note: the video won't play here ---------------------------------------------------------------

    /**
     * What a YouTube player error means for the player, in plain words. 101 and 150: the owner allows it only on
     * YouTube, or (150 too) the video was taken down, which the code alone doesn't tell apart; 100: gone or private; 2: not a video id; 5: the player can't play it on this device; 153: YouTube
     * didn't accept where the player is. Says what happened only: the player closes it (Close, Back), nothing sends
     * them out to YouTube.
     */
    static String errorWords(int code, String here) {
        switch (code) {
            case 101: case 150: return "YouTube won't play this video here. It may be gone, or only allowed on YouTube.";
            case 100: return "This video isn't on YouTube any more, or it's private.";
            case 2: return "This trailer's link doesn't lead to a video.";
            case 5: return "This video can't play on " + here + ".";
            default: return "YouTube didn't let this video play here."; // 153 and any other
        }
    }

    private void showNote(int code) {
        shownError = code;
        noteForLoad = false;
        showNoteText(errorWords(code, Device.here(a)));
        for (View v : videoControls) v.setVisibility(View.GONE); // only Close is left (the focus is on it)
    }

    private void showNoteText(String s) {
        if (note == null) return;
        note.setText(s);
        note.setVisibility(View.VISIBLE);
        if (hand) {
            showColumns(true);
            place();
            View f = a.getCurrentFocus(); // a controller in the hand: its focus goes to Close too (a finger has none)
            if (f != null && (f == layer || inControls(f))) closeButton.requestFocus();
        } else {
            if (fullScreen) toggleFull(); // the note is in the card: back to it, or the player sees only black
            closeButton.requestFocus(); // nothing to play: OK closes it
        }
    }

    /** Where the focus goes first on the controls: Play, or Close while a note says the video won't play (or load). */
    private View home() { return note != null && note.getVisibility() == View.VISIBLE ? closeButton : playButton; }

    /** The load note goes (the video came after all): the focus the note put on Close goes back to Play, so OK pauses. */
    private void hideNote() {
        noteForLoad = false;
        note.setVisibility(View.GONE);
        if (hand) { showColumns(true); place(); }
        if (closeButton.isFocused()) playButton.requestFocus();
    }

    // ---- leaving -------------------------------------------------------------------------------------------

    void close() {
        if (layer == null) return;
        FrameLayout gone = layer;
        gone.removeCallbacks(tick);
        gone.removeCallbacks(hideBar);
        host.removeView(gone); // off the window first: a WebView is destroyed once it is detached
        if (web != null) {
            try {
                web.loadUrl("about:blank");
                if (web.getParent() instanceof ViewGroup) ((ViewGroup) web.getParent()).removeView(web);
                web.destroy();
            } catch (Exception ignored) { }
        }
        web = null;
        poster = null;
        layer = null;
        if (upOn == a) upOn = null;
        PartyCall.trailer();
        PlayingWatch.trailer(a, false);
        if (hand) Device.turn(a); // the screen's own way up again
        if (before != null && before.isAttachedToWindow() && before.isShown()) before.requestFocus();
        before = null;
        Runnable r = onClose;
        onClose = null;
        if (r != null) r.run();
    }

    // ---- keys ----------------------------------------------------------------------------------------------

    /** Keys while the trailer is up. Returns true when used. */
    boolean onKey(KeyEvent e) {
        if (layer == null) return false;
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, first = down && e.getRepeatCount() == 0;
        Line l = fullScreen ? (fsLine != null && fsLine.shown ? fsLine : null) : (line != null && line.isFocused() ? line : null);
        if (l != null && lineKey(e, l)) return true;
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B) {
            if (!down) { if (fullScreen) toggleFull(); else close(); }
            return true;
        }
        if (k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || k == KeyEvent.KEYCODE_BUTTON_X || k == KeyEvent.KEYCODE_MEDIA_PLAY
                || k == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            if (first) {
                if (k == KeyEvent.KEYCODE_MEDIA_PAUSE) js("cmd('pause')");
                else if (k == KeyEvent.KEYCODE_MEDIA_PLAY && playing) { /* already playing */ }
                else toggle();
            }
            return true;
        }
        if (k == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) { if (down) seek(10); return true; }
        if (k == KeyEvent.KEYCODE_MEDIA_REWIND) { if (down) seek(-10); return true; }
        if (fullScreen) {
            if (isPress(k)) {
                if (first) toggle();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) { if (down) seek(-10); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) { if (down) seek(10); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_UP && fsLine != null) { if (first) showFsLine(true); return true; }
            return ownKey(k);
        }
        // the controls (the TV's card, the columns in the hand): the focus stays on them, nothing on the page behind
        View f = a.getCurrentFocus();
        boolean shown = !hand || leftCol.getVisibility() == View.VISIBLE;
        switch (controlKey(k, shown, f != null && inControls(f))) {
            case WAKE:
                if (down) { showColumns(true); home().requestFocus(); }
                return true;
            case MOVE: {
                if (!down) return true;
                int dir = k == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP : k == KeyEvent.KEYCODE_DPAD_DOWN
                        ? View.FOCUS_DOWN : k == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
                // the TV's card: searched inside it only (the page behind has controls nearer than the line above)
                View next = hand ? f.focusSearch(dir) : android.view.FocusFinder.getInstance().findNextFocus(card, f, dir);
                if (next != null && inControls(next)) {
                    if (next == line) { cameFrom = f; line.mark = -1; }
                    next.requestFocus();
                }
                showColumns(true);
                return true;
            }
            case PRESS: return false; // the focused control takes it (TvActivity.keys: A is OK)
            case KEEP: return true;
            default: return false;
        }
    }

    // ---- the line under the video (TV) ------------------------------------------------------------------

    /** The knob's steps: STEP_S a press, FAST_STEP_S once a key is held FAST_AFTER_MS; a held key steps every STEP_EVERY_MS. */
    static final int STEP_S = 5, FAST_STEP_S = 30, FAST_AFTER_MS = 1000, STEP_EVERY_MS = 150;

    /** Full screen: the room under the video while the line is up (design px). */
    private static final int FS_ROOM = 96;

    /** Where the knob goes from at (s) for one step of ◀ (dir -1) or ▶ (+1), the key held for held ms: inside 0 .. d. */
    static double scrubTo(double at, int dir, long held, double d) {
        double step = held >= FAST_AFTER_MS ? FAST_STEP_S : STEP_S;
        return Math.max(0, Math.min(d, at + dir * step));
    }

    /** A held key moves the knob again only after STEP_EVERY_MS (a remote repeats about every 50 ms). */
    static boolean stepsNow(int repeat, long sinceLast) { return repeat == 0 || sinceLast >= STEP_EVERY_MS; }

    /**
     * A key while the line is focused (in full screen: up). ◀ ▶ move the knob; OK or Down goes to it and plays; Back,
     * or Down without a move, leaves the line. Up stays. Other keys (⏯ ⏪ ⏩, X) do as anywhere: false.
     */
    private boolean lineKey(KeyEvent e, Line l) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, first = down && e.getRepeatCount() == 0;
        if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (!down || l.d <= 0 || !stepsNow(e.getRepeatCount(), e.getEventTime() - lastStep)) return true;
            lastStep = e.getEventTime();
            l.mark = scrubTo(l.at(), k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1, e.getEventTime() - e.getDownTime(), l.d);
            l.invalidate();
            showTime(l.t, l.d);
            return true;
        }
        if (isPress(k) || k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (!first) return true;
            if (l.moved()) {
                js("cmd('to'," + l.mark + ")");
                l.t = l.mark; // the line shows it there at once; the player's own time follows
            } else if (isPress(k)) {
                js("cmd('play')");
            }
            leaveLine(l);
            return true;
        }
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B) {
            if (!down) leaveLine(l);
            return true;
        }
        return k == KeyEvent.KEYCODE_DPAD_UP;
    }

    /** Off the line: in the card back to the control Up came from, in full screen the line goes and the video grows. */
    private void leaveLine(Line l) {
        l.mark = -1;
        l.invalidate();
        if (l == fsLine) showFsLine(false);
        else (cameFrom != null && cameFrom.isShown() ? cameFrom : playButton).requestFocus();
        cameFrom = null;
        showTime(l.t, l.d);
    }

    /** Full screen: the line comes up under the video (which makes room for it) or goes. */
    private void showFsLine(boolean on) {
        fsLine.shown = on;
        fsLine.mark = -1;
        fsLine.setVisibility(on ? View.VISIBLE : View.GONE);
        place();
    }

    /**
     * The line under the video: the track (Look.TRACK_18), the played part (ACCENT) and, focused (or up in full
     * screen), a white knob where it plays or where it was moved to, inside the white focus ring. In full screen it
     * says the time itself at its right end (there is no card).
     */
    private final class Line extends View {
        double t, d;          // where it plays and how long it is (s)
        double mark = -1;     // where the knob was moved to (s); -1: it follows where it plays
        boolean shown;        // full screen: up (drawn as focused; the focus itself stays on Full screen)
        private final boolean says;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.text.TextPaint words = new android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF r = new android.graphics.RectF();

        Line(boolean says) {
            super(a);
            this.says = says;
            words.setTypeface(Look.font(500));
            words.setTextSize(ui.px(22));
            if (!says) {
                setFocusable(true);
                setContentDescription("Time in the trailer");
                if (Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false); // its own ring
                setOnFocusChangeListener((v, has) -> {
                    if (!has && mark >= 0) { mark = -1; showTime(t, d); } // left some other way: the move is let go
                    invalidate();
                });
            }
        }

        boolean moved() { return mark >= 0; }

        double at() { return mark >= 0 ? mark : t; }

        void set(double t, double d) {
            this.t = t;
            this.d = d;
            invalidate();
        }

        private int ringW() { return ui.px(4); }

        private int gapW() { return ui.px(3); }

        private float knobR() { return ui.px(26) / 2f; }

        /** Room at each end, beyond the track: the knob at an end and the ring around it. */
        int pad() { return Math.round(ringW() + gapW() + knobR()); }

        /** Its height: the ring around the knob. */
        int tall() { return Math.round(2 * (knobR() + gapW() + ringW())); }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), cy = getHeight() / 2f, p = pad();
            float x0 = p, x1 = w - p;
            boolean on = isFocused() || shown;
            if (says) {
                String s = d > 0 ? clock(at()) + " / " + clock(d) : "";
                float widest = words.measureText(clock(d).replaceAll("[0-9]", "0") + " / " + clock(d));
                words.setColor(moved() ? LibraryUi.TEXT : LibraryUi.MUTED);
                android.graphics.Paint.FontMetrics fm = words.getFontMetrics();
                c.drawText(s, w - widest, cy - (fm.ascent + fm.descent) / 2f, words);
                x1 = w - widest - ui.px(24) - p;
            }
            float th = ui.px(on ? 8 : 4);
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(Look.TRACK_18);
            r.set(x0, cy - th / 2, x1, cy + th / 2);
            c.drawRoundRect(r, th / 2, th / 2, paint);
            float f = d > 0 ? (float) Math.max(0, Math.min(1, t / d)) : 0f;
            if (f > 0) {
                paint.setColor(Look.ACCENT);
                r.set(x0, cy - th / 2, x0 + (x1 - x0) * f, cy + th / 2);
                c.drawRoundRect(r, th / 2, th / 2, paint);
            }
            if (!on) return;
            float kf = d > 0 ? (float) Math.max(0, Math.min(1, at() / d)) : f;
            paint.setColor(Look.WHITE);
            c.drawCircle(x0 + (x1 - x0) * kf, cy, knobR(), paint);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(ringW());
            float half = knobR() + gapW() + ringW() / 2f;
            r.set(ringW() / 2f, cy - half, x1 + p - ringW() / 2f, cy + half);
            c.drawRoundRect(r, half, half, paint);
        }
    }

    /** What a key does to the trailer's controls (controlKey). */
    static final int PASS = 0, WAKE = 1, MOVE = 2, PRESS = 3, KEEP = 4;

    /**
     * A key while the trailer's controls are up (not the TV's full screen): shown, whether they are on screen (in the
     * hand they hide after BAR_MS); inside, whether one of them has the focus. A move or a press while they are away,
     * or the focus isn't on them, brings them back with the focus on Play, or Close while a note is up (WAKE, home);
     * with the focus on them it moves among them (MOVE) or presses the focused one (PRESS). Every other key of ours is
     * kept (KEEP): none reaches the page behind. The system's own (volume) go on (PASS).
     */
    static int controlKey(int k, boolean shown, boolean inside) {
        if (!ownKey(k)) return PASS;
        boolean move = k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_LEFT
                || k == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (!move && !isPress(k)) return KEEP;
        if (!shown || !inside) return WAKE;
        return move ? MOVE : PRESS;
    }

    /** OK: the remote's, Enter, a controller's A. */
    static boolean isPress(int k) {
        return k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER
                || k == KeyEvent.KEYCODE_BUTTON_A;
    }

    /** The keys the trailer keeps from the page while it is up: the D-pad, OK, the menu key and a controller's buttons. */
    static boolean ownKey(int k) {
        return k >= KeyEvent.KEYCODE_DPAD_UP && k <= KeyEvent.KEYCODE_DPAD_CENTER || isPress(k) || k == KeyEvent.KEYCODE_MENU
                || k >= KeyEvent.KEYCODE_BUTTON_A && k <= KeyEvent.KEYCODE_BUTTON_MODE
                || k >= KeyEvent.KEYCODE_BUTTON_1 && k <= KeyEvent.KEYCODE_BUTTON_16;
    }

    /** Is this view one of the controls (the TV's card, the columns in the hand)? */
    private boolean inControls(View v) {
        return hand ? isIn(v, leftCol) || isIn(v, rightCol) : isIn(v, card);
    }

    private static boolean isIn(View v, View group) {
        for (android.view.ViewParent p = v.getParent(); p != null; p = p.getParent()) if (p == group) return true;
        return false;
    }

    // ---- plain helpers -------------------------------------------------------------------------------------

    /** RomM's YouTube video id when it is one (letters, digits, - and _), else null: nothing else goes into the page. */
    static String videoId(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty() || t.length() > 32) return null;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-' || c == '_')) return null;
        }
        return t;
    }

    /** A time in seconds as a player shows it: 0:07, 2:31, 1:02:05. */
    static String clock(double seconds) {
        long s = Double.isNaN(seconds) || seconds < 0 ? 0 : (long) Math.floor(seconds);
        long h = s / 3600, m = s % 3600 / 60, r = s % 60;
        return h > 0 ? String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, r) : String.format(java.util.Locale.US, "%d:%02d", m, r);
    }
}
