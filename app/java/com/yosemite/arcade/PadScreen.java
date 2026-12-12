package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * A DS or 3DS's lower screen on a phone that is the controller of a game on a TV (PadActivity, the bar's Touch on): the
 * console's touch screen cut out of the game's picture, with the finger on it as the touch. The picture is this seat's
 * own ({@link PadConn#picture}: its stream connection lets it come), decoded by a {@link VideoPipe} as a guest's is
 * (rule 10: it asks for a keyframe and nothing else); the game's sound is the TV's. A finger goes to the TV whose code
 * was scanned as a place on the touch screen ({@link PadConn#touchAt}), and that TV touches there with its own mouse:
 * the seat hears no other mouse.
 *
 * Two views, both the owner's to add: {@link #view} (the picture, under the controller's face) and {@link #zone} (what
 * takes the finger, over the face: sideways the face lies over the whole screen). A finger that comes down on one of
 * the face's own controls is the face's ({@link Owner#onFace}).
 *
 * The picture is drawn into a TextureView, moved and scaled so that only the touch screen is inside it ({@link #cut}).
 * Not a SurfaceView larger than a box around it: a SurfaceView is not cut off by the views it stands in, and the upper
 * screen showed over the header (seen on the phone emulator, 2026-12-11). The one frame a TextureView costs is the
 * second screen's alone; the game's own picture is the TV's.
 */
final class PadScreen implements VideoPipe.Listener, PadSeat.Picture {

    interface Owner {
        /** The picture came, or came at another size: its place may be worked out again. Main thread. */
        void pictureChanged();
        /** x, y (px on the screen) is on one of the face's own controls now: the finger is the face's. Main thread. */
        boolean onFace(float x, float y);
        /** A short buzz for a finger that came down on the touch screen. Main thread. */
        void buzz(int ms);
    }

    /** A tap is held at least this long, or a game reading the pointer once a frame can miss it (StreamTouchPad's). */
    private static final long TAP_MS = 80;
    /** A moving finger is said at most this often (each word goes through the room to the TV, then to the seat). */
    private static final long MOVE_MS = 12;

    private final Activity a;
    private final Store store;
    private final Owner owner;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final FrameLayout box;
    private final TextureView surface;
    private Surface out; // the TextureView's, while it has one (main thread)
    private final View zone;

    private volatile VideoPipe video;
    private volatile PadConn seat;
    private String slug = "";
    private int videoW = 16, videoH = 9;
    private boolean got;
    // keyframe asks (any thread): at most one every 1.5 s, as the seat's own page allows a viewer; a decoder that keeps
    // falling behind waits twice as long each time (to 8 s)
    private long lastKeyAsk, lastBehindAsk, behindGap = 1500;
    // the finger on the touch screen (main thread)
    private int finger = -1;
    private long fingerAt, saidAt;
    private float fu = -1, fv = -1;
    private Runnable upLater;

    PadScreen(Activity a, Store store, Owner owner) {
        this.a = a;
        this.store = store;
        this.owner = owner;
        box = new FrameLayout(a);
        box.setBackgroundColor(Color.BLACK);
        box.setVisibility(View.GONE);
        surface = new TextureView(a);
        box.addView(surface, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        surface.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
                out = new Surface(st);
                if (Build.VERSION.SDK_INT >= 30) {
                    try { out.setFrameRate(60f, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE); } catch (Exception ignored) { }
                }
                VideoPipe v = video;
                if (v != null) v.setSurface(out);
            }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                VideoPipe v = video;
                if (v != null) v.setSurface(null); // no frame is decoded until the picture is back
                Surface s = out;
                out = null;
                if (s != null) s.release();
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) { }
        });
        zone = new View(a);
        zone.setVisibility(View.GONE);
        zone.setOnTouchListener(this::onZone);
    }

    /** The picture: under the controller's face. */
    View view() { return box; }

    /** What takes the finger on the picture: over the controller's face. */
    View zone() { return zone; }

    /** The touch screen shows here now. Main thread. */
    boolean on() { return video != null; }

    /** The picture has come (its real size is known). Main thread. */
    boolean got() { return got; }

    /** The picture of console slug's game comes from seat and shows. Main thread. */
    void start(PadConn seat, String slug) {
        if (video != null) return;
        this.seat = seat;
        this.slug = slug == null ? "" : slug;
        got = false;
        lastFrame = -1;
        notNext = 0;
        android.view.Display shown = a.getWindowManager().getDefaultDisplay();
        VideoPipe v = new VideoPipe(this, store.smoothPacing(), shown.getAppVsyncOffsetNanos(), shown.getPresentationDeadlineNanos());
        v.host = false; // this seat is a guest of the TV's game: no LOST_FRAME, no pace (rule 10)
        v.autoRate = store.frameRateAuto();
        video = v;
        box.setVisibility(View.VISIBLE); // (its surface comes, if it is not there yet: the listener hands it to the pipe)
        if (out != null) v.setSurface(out);
        seat.picture(this);
        DebugLog.add(a, DebugLog.EVENT, "Controller only: the touch screen shows here (" + this.slug + ")");
    }

    /** The picture stops coming and goes; a finger on it is let go. Main thread. */
    void stop() {
        VideoPipe v = video;
        if (v == null) return;
        letGo();
        Runnable up = upLater;
        if (up != null) { main.removeCallbacks(up); up.run(); } // (the tap's release now, while there is still a seat)
        PadConn s = seat;
        if (s != null) s.picture(null);
        video = null;
        seat = null;
        v.stop();
        box.setVisibility(View.GONE);
        zone.setVisibility(View.GONE);
        DebugLog.add(a, DebugLog.EVENT, "Controller only: the touch screen is off here"
                + (got ? " (" + v.framesShown + " of " + v.framesIn + " frames shown, " + v.keyframes + " keyframes, " + v.framesLost + " let go, "
                + v.olderRefs + " on older frames, " + notNext + " not the next one, decoder " + v.decoderName() + ")" : " (no picture came)"));
    }

    // ---- where it goes --------------------------------------------------------------------------------------

    /** The console has a touch screen that is only a part of its picture (a DS or 3DS's lower screen). */
    static boolean has(String slug) {
        float[] s = StreamTouchPad.touchScreen(slug);
        return s != null && (s[2] - s[0] < 1f || s[3] - s[1] < 1f);
    }

    /** The touch screen's shape, its width over its height (a DS: 256 x 192; a 3DS: 320 x 240), 4:3 when it has none. */
    static float shape(String slug) {
        float[] s = StreamTouchPad.touchScreen(slug);
        if (s == null) return 4 / 3f;
        return StreamTouchPad.shape(slug, false)[0] * (s[2] - s[0]) / (s[3] - s[1]);
    }

    /**
     * The touch screen inside the stream's whole picture {left, top, right, bottom} (0..1), for a picture of shape
     * picture (its width over its height): the game in its middle (GameLayout.gameIn), the touch screen inside the game
     * (StreamTouchPad.touchScreen).
     */
    static float[] part(String slug, float picture) {
        float[] s = StreamTouchPad.touchScreen(slug), g = GameLayout.gameIn(StreamTouchPad.shape(slug, false)[0], picture);
        if (s == null) return g;
        float gw = g[2] - g[0], gh = g[3] - g[1];
        return new float[]{g[0] + s[0] * gw, g[1] + s[1] * gh, g[0] + s[2] * gw, g[1] + s[3] * gh};
    }

    /**
     * The stream's whole picture {left, top, width, height} px over a box w x h px that shows only part of it
     * (part: {left, top, right, bottom}, 0..1): larger than the box, with the rest outside it.
     */
    static int[] cut(int w, int h, float[] part) {
        float fw = w / (part[2] - part[0]), fh = h / (part[3] - part[1]);
        return new int[]{Math.round(-part[0] * fw), Math.round(-part[1] * fh), Math.round(fw), Math.round(fh)};
    }

    /** Sideways the touch screen is never drawn smaller than this much of what the screen allows to clear the face. */
    static final float SIDE_LEAST = 0.6f;

    /**
     * Sideways: the touch screen {left, top, width, height} px on a w x h px screen: in its middle, always (Michael,
     * 2026-12-11: "the display should be centered"), as large as fits with margin px of the console's body left above
     * and below it, and no wider than the nearer of the face's two hands, gap px off it, lets it be: a button on a touch screen is a
     * place that can't be touched, and hands moved further apart (the controller's Spread) leave a larger screen.
     * keep: what is drawn of the face's controls (TouchFace.drawnFace; the bar folds away and is not among them). What
     * lies wholly within band px of the top (the shoulder buttons) or across the middle is passed over: it lies over
     * the picture's edge as it does over a game's. Never under SIDE_LEAST of the full size: a face too wide for that
     * keeps its controls on the picture.
     */
    static float[] between(int w, int h, float shape, float[][] keep, float band, float margin, float gap) {
        float[] f = GameLayout.middle(w, Math.max(1, Math.round(h - 2 * margin)), shape);
        f[1] += margin;
        if (keep == null) return f;
        float mid = w / 2f, half = f[2] / 2;
        for (float[] k : keep) {
            if (k[3] <= band || k[2] <= f[0] || k[0] >= f[0] + f[2] || k[3] <= f[1] || k[1] >= f[1] + f[3]) continue; // not on it
            if (k[0] < mid && k[2] > mid) continue;
            half = Math.min(half, (k[2] <= mid ? mid - k[2] : k[0] - mid) - gap);
        }
        float pw = Math.max(2 * half, SIDE_LEAST * f[2]);
        if (pw >= f[2]) return f;
        float ph = pw / shape;
        return new float[]{mid - pw / 2, (h - ph) / 2, pw, ph};
    }

    /**
     * The touch screen at {left, top, width, height} px on the screen; touch: a finger on it is taken (not under an
     * open chat or with the TV's menu open). Main thread.
     */
    void place(int l, int t, int w, int h, boolean touch) {
        if (video == null || w <= 0 || h <= 0) return;
        at(box, l, t, w, h);
        at(zone, l, t, w, h);
        if (!touch) letGo();
        int zv = touch ? View.VISIBLE : View.GONE;
        if (zone.getVisibility() != zv) zone.setVisibility(zv);
        // the whole picture fills the view as it comes: moved and scaled so that the touch screen alone is inside it
        int[] c = cut(w, h, part(slug, videoW / (float) videoH));
        if (c[0] == cutAt[0] && c[1] == cutAt[1] && c[2] == cutAt[2] && c[3] == cutAt[3] && w == cutAt[4] && h == cutAt[5]) return;
        cutAt = new int[]{c[0], c[1], c[2], c[3], w, h};
        Matrix m = new Matrix();
        m.setScale(c[2] / (float) w, c[3] / (float) h);
        m.postTranslate(c[0], c[1]);
        surface.setTransform(m);
    }

    private int[] cutAt = new int[6];

    private static void at(View v, int l, int t, int w, int h) {
        ViewGroup.LayoutParams old = v.getLayoutParams();
        if (old instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams o = (FrameLayout.LayoutParams) old;
            if (o.width == w && o.height == h && o.leftMargin == l && o.topMargin == t && o.gravity == (Gravity.TOP | Gravity.START)) return;
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h, Gravity.TOP | Gravity.START);
        lp.leftMargin = l;
        lp.topMargin = t;
        v.setLayoutParams(lp);
    }

    // ---- the picture (PadSeat.Picture, VideoPipe.Listener) ----------------------------------------------------

    /** The stream's reading thread: a frame of the picture, to the decoder. */
    @Override public void frame(byte[] d, int len) {
        VideoPipe v = video;
        if (v == null) return;
        int id = ((d[2] & 0xFF) << 8) | (d[3] & 0xFF);
        if (lastFrame >= 0 && id != ((lastFrame + 1) & 0xFFFF)) notNext++;
        lastFrame = id;
        v.onFrame(d, len);
    }

    /** The stream's reading thread: the last frame's id (-1: none yet), and how many did not follow the one before. */
    private int lastFrame = -1;
    private volatile int notNext;

    @Override public void needKeyframe(String why) {
        PadConn s = seat;
        if (s == null) return;
        long now = SystemClock.uptimeMillis();
        boolean behind = "decoder behind".equals(why) || "frames lost for 1 s".equals(why) || VideoPipe.OLDER_ASK.equals(why);
        synchronized (this) {
            if (now - lastBehindAsk > 30_000) behindGap = 1500;
            if (now - lastKeyAsk < (behind ? behindGap : 1500)) return;
            lastKeyAsk = now;
            if (behind) { lastBehindAsk = now; behindGap = Math.min(8000, behindGap * 2); }
        }
        s.wantKeyframe();
    }

    @Override public void lostFrame(int id) { } // (host only)

    @Override public void decodePace(int fps, String why) { } // (host only)

    @Override public void onFirstFrame(int w, int h) { sized(w, h, true); }

    @Override public void onSize(int w, int h) { sized(w, h, false); }

    private void sized(final int w, final int h, final boolean first) {
        final VideoPipe from = video;
        main.post(() -> {
            if (video != from || from == null || w <= 0 || h <= 0) return;
            if (first) DebugLog.add(a, DebugLog.EVENT, "Controller only: the touch screen's picture " + w + "x" + h + " · decoder " + from.decoderName());
            if (got && w == videoW && h == videoH) return;
            got = true;
            videoW = w;
            videoH = h;
            owner.pictureChanged();
        });
    }

    // ---- the finger ---------------------------------------------------------------------------------------------

    /** The parent's own dispatch of a touch (its super.dispatchTouchEvent). */
    interface Dispatch { boolean to(MotionEvent e); }

    /**
     * The parent of the zone and the face (PadActivity's root) hands every touch here first. A finger that comes down
     * on the face's own controls is the face's also while another finger is on the touch screen: split touches give a
     * new finger to the view that already holds one where it lands, so the zone would take a shoulder button pressed
     * over the picture (sideways, the top band and the middle lie over it: between) and drop it. For that one finger
     * the zone is passed over (not shown for the moment of the dispatch); it keeps the finger it has. Main thread.
     */
    boolean dispatch(MotionEvent e, Dispatch parent) {
        if (e.getActionMasked() != MotionEvent.ACTION_POINTER_DOWN || finger < 0 || zone.getVisibility() != View.VISIBLE)
            return parent.to(e);
        int i = e.getActionIndex();
        if (!owner.onFace(e.getX(i), e.getY(i))) return parent.to(e);
        zone.setVisibility(View.INVISIBLE);
        try { return parent.to(e); } finally { zone.setVisibility(View.VISIBLE); }
    }

    /** The first finger only, kept inside the touch screen; one that comes down on the face's own controls is the face's. */
    private boolean onZone(View v, MotionEvent e) {
        int act = e.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN && owner.onFace(v.getLeft() + e.getX(), v.getTop() + e.getY())) return false;
        if (act == MotionEvent.ACTION_DOWN) {
            if (finger >= 0) letGo(); // (a lift we never heard of)
            Runnable up = upLater;
            if (up != null) { main.removeCallbacks(up); up.run(); } // the last tap's release first
            finger = e.getPointerId(0);
            fingerAt = SystemClock.uptimeMillis();
            owner.buzz(8);
            say(v, e.getX(), e.getY(), true);
            return true;
        }
        if (finger < 0) return true;
        if (act == MotionEvent.ACTION_MOVE) {
            int i = e.findPointerIndex(finger);
            if (i >= 0) say(v, e.getX(i), e.getY(i), false);
        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL
                || act == MotionEvent.ACTION_POINTER_UP && e.getPointerId(e.getActionIndex()) == finger) {
            int i = e.findPointerIndex(finger);
            if (i >= 0 && v.getWidth() > 0 && v.getHeight() > 0) { fu = clamp(e.getX(i) / v.getWidth()); fv = clamp(e.getY(i) / v.getHeight()); }
            letGo();
        }
        return true;
    }

    private void say(View v, float x, float y, boolean first) {
        PadConn s = seat;
        if (s == null || v.getWidth() <= 0 || v.getHeight() <= 0) return;
        float u = clamp(x / v.getWidth()), w = clamp(y / v.getHeight());
        long now = SystemClock.uptimeMillis();
        if (!first && (now - saidAt < MOVE_MS || u == fu && w == fv)) { fu = u; fv = w; return; } // (the lift says where it ended)
        fu = u;
        fv = w;
        saidAt = now;
        s.touchAt(u, w, true);
        if (first && store.debug()) DebugLog.add(a, DebugLog.EVENT, "Controller only: touch at " + Math.round(u * 100) + "%, " + Math.round(w * 100) + "%");
    }

    /** The finger is lifted (or the zone went): let go where it was, a quick tap only after TAP_MS. */
    private void letGo() {
        if (finger < 0) return;
        finger = -1;
        final PadConn s = seat;
        final float u = fu, w = fv;
        fu = fv = -1;
        if (s == null || u < 0) return;
        long wait = TAP_MS - (SystemClock.uptimeMillis() - fingerAt);
        if (wait <= 0) { s.touchAt(u, w, false); return; }
        Runnable up = new Runnable() {
            @Override public void run() {
                if (upLater == this) upLater = null;
                s.touchAt(u, w, false);
            }
        };
        upLater = up;
        main.postDelayed(up, wait);
    }

    private static float clamp(float f) { return Math.max(0f, Math.min(1f, f)); }
}
