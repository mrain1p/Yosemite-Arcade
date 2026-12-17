package com.yosemite.arcade;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.io.InputStream;

/**
 * A game's manual (board "Manual"; RomM keeps it as a PDF): fetched once into the app's cache and shown as an
 * open booklet: the cover alone, then two pages side by side, with Android's own PDF renderer at twice the
 * screen's resolution so zoomed text stays sharp. Round arrows left and right show which way you last turned.
 *
 * Remote: Left / Right turn the pages, OK steps 2x / 3x / fit, the D-pad moves around while zoomed, Back zooms
 * out first, then goes back to the game page. Controller: LB / RB turn, A steps the zoom, right stick up/down or
 * the triggers zoom smoothly, left stick moves around.
 *
 * By finger (a phone or tablet): swipe across to turn, pinch to zoom around the fingers, drag while zoomed,
 * double tap steps the zoom, and the arrows turn when tapped. Upright on a phone it shows one page at a time,
 * as wide as the screen; a turn keeps the page you were on and never fetches the manual again.
 */
public class ManualActivity extends TvActivity {
    @Override protected boolean showsLibrary() { return true; } // (a refused sign-in takes it to Home: TvActivity.signInRefused)

    @Override protected boolean ofOneLibrary() { return true; }

    static final String EXTRA_URL = "url", EXTRA_TITLE = "title";
    private static final float MAX_ZOOM = 4f, RENDER = 2f;
    private static final long KEEP_MS = 24L * 60 * 60 * 1000; // a kept manual is asked for again after a day
    private static final int PAPER = 0xFFF6F1E8;
    // the booklet's box on the board (design px): x 328-1592, y 90-950; the arrows' centres at x 266 / 1654, y 520
    private static final float BOX_L = 328, BOX_T = 90, BOX_W = 1264, BOX_H = 860, GAP = 24;
    private static final float SHADOW = 40; // room around the pages for their shadow (design px)

    private LibraryUi ui;
    private ImageView page;
    private TextView status, top;
    private FrameLayout prev, next;
    // the open manual: opened, drawn and closed on `drawer` only (Android's PDF renderer is not for several threads)
    private PdfRenderer pdf;
    private ParcelFileDescriptor fd;
    private final java.util.concurrent.ExecutorService drawer = java.util.concurrent.Executors.newSingleThreadExecutor();
    private int pageCount = -1; // main thread: the open manual's pages, -1 while none is open
    private volatile int drawGen; // counts show() (written on the main thread): a page drawn for an older one is dropped
    private int spread; // 0 = the cover alone, then pages 2-3, 4-5 ... (1-based)
    private boolean lastNext = true;
    private Bitmap shown;
    private int margin; // the shadow room around the pages in `shown` (its pixels)

    // view state: zoom (1 = the spread fits its box) and the point at the box's centre (0..1), eased toward targets
    private float zoom = 1f, cx = .5f, cy = .5f, tZoom = 1f, tCx = .5f, tCy = .5f;
    /** Back / B is down and that press zoomed out: it is used up until it is let go (keys). */
    private boolean zoomedOut;
    private float stickX, stickY, stickZoom; // live controller input
    private boolean ticking;
    /** One page at a time (upright on a phone) instead of the booklet's spreads. */
    private boolean single;
    // upright: the pages' box sits under the line on top and over the arrows (design px)
    private static final float NARROW_TOP = 100, NARROW_FOOT = 160;

    @Override
    public boolean turns() { return true; }

    @Override
    boolean backFloats() { return true; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new LibraryUi(this);
        single = Look.narrow(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        FrameLayout content = new FrameLayout(this);
        content.setClipChildren(false);
        page = new ImageView(this);
        page.setScaleType(ImageView.ScaleType.MATRIX);
        page.addOnLayoutChangeListener((v, l, t, r, bb, ol, ot, or, ob) -> apply());
        content.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        top = ui.text("", 19, LibraryUi.MUTED, 400);
        top.setSingleLine(true);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tl.topMargin = ui.px(40);
        content.addView(top, tl);

        prev = arrow(true);
        next = arrow(false);
        content.addView(prev, arrowAt(266));
        content.addView(next, arrowAt(1654));

        status = ui.text("Loading the manual…", 22, LibraryUi.MUTED, 400);
        content.addView(status, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        ui.mountHints(root, content, "Left Right", "Pages", "OK", "Zoom 2x · 3x · fit", "Stick", "Pan", "Back", "Game page");
        setContentView(root);
        if (Device.touch(this)) {
            top.setEllipsize(android.text.TextUtils.TruncateAt.END);
            prev.setOnClickListener(v -> turn(-1));
            next.setOnClickListener(v -> turn(1));
            fingers();
            arrange();
        }
        arrows();

        final String url = getIntent().getStringExtra(EXTRA_URL);
        Work.NET.execute(() -> {
            File f = url == null ? null : fetch(url);
            if (f == null) { runOnUiThread(() -> { if (alive()) status.setText("Couldn't get the manual from your server"); }); return; }
            try {
                drawer.execute(() -> {
                    int n;
                    try {
                        fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                        pdf = new PdfRenderer(fd);
                        n = pdf.getPageCount();
                    } catch (Exception e) {
                        closePdf();
                        f.delete(); // not kept: the next try asks the server again
                        n = -1;
                    }
                    final int pages = n;
                    runOnUiThread(() -> {
                        if (!alive()) return;
                        if (pages < 0) {
                            status.setText(Device.tv(ManualActivity.this) ? "This manual can't be shown on the TV" : "This manual can't be shown here");
                            return;
                        }
                        pageCount = pages;
                        status.setVisibility(View.GONE);
                        show(0, false);
                    });
                });
            } catch (java.util.concurrent.RejectedExecutionException closed) { } // (the screen went meanwhile)
        });
    }

    /** A round 76 button with a chevron (not focusable: it shows the way you last turned). */
    private FrameLayout arrow(boolean left) {
        FrameLayout f = new FrameLayout(this);
        int in = ui.inset();
        f.setBackground(Look.control(this, ui.round(Look.RAISED, LibraryUi.PILL), LibraryUi.PILL));
        Look.noShadow(f);
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(Icons.draw(Icons.I.CHEV, LibraryUi.TEXT, ui.px(30)));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int ip = (ui.px(76) + 2 * in - ui.px(30)) / 2; // icons have no size of their own: the padding sets it
        iv.setPadding(ip, ip, ip, ip);
        if (left) iv.setRotation(180);
        f.addView(iv, new FrameLayout.LayoutParams(ui.px(76) + 2 * in, ui.px(76) + 2 * in));
        f.setFocusable(false);
        f.setContentDescription(left ? "Previous page" : "Next page");
        return f;
    }

    /**
     * In the hand, for the form the screen is in: sideways the arrows where the board has them; upright at the
     * screen's sides along the bottom, under the page, and the line on top no wider than the page.
     */
    private void arrange() {
        if (!Look.narrow(this)) {
            prev.setLayoutParams(arrowAt(266));
            next.setLayoutParams(arrowAt(1654));
            top.setMaxWidth(Integer.MAX_VALUE);
            return;
        }
        int in = ui.inset(), s = ui.px(76) + 2 * in, e = ui.px(Look.edge(this)) - in, low = ui.px(40) - in;
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(s, s, Gravity.BOTTOM | Gravity.START);
        l.leftMargin = e;
        l.bottomMargin = low;
        prev.setLayoutParams(l);
        FrameLayout.LayoutParams r = new FrameLayout.LayoutParams(s, s, Gravity.BOTTOM | Gravity.END);
        r.rightMargin = e;
        r.bottomMargin = low;
        next.setLayoutParams(r);
        top.setMaxWidth(ui.px(Look.dw(this) - 2 * Look.edge(this)));
    }

    /** The phone turned (or a Fold opened or closed): the same page, laid out for the new shape, from the open PDF. */
    @Override
    protected void onResize(int form, boolean newForm) {
        arrange();
        boolean was = single;
        single = Look.narrow(this);
        if (pageCount < 0 || !(newForm || single)) return; // wide stays the board, shown scaled
        show(spreadOf(firstOf(spread, was), single), false);
    }

    private FrameLayout.LayoutParams arrowAt(float centreX) {
        int in = ui.inset(), s = ui.px(76) + 2 * in;
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(s, s, Gravity.TOP | Gravity.START);
        l.leftMargin = ui.px(centreX) - s / 2;
        l.topMargin = ui.px(520) - s / 2;
        return l;
    }

    private static boolean isPdf(File f) {
        try (InputStream in = new java.io.FileInputStream(f)) {
            byte[] b = new byte[1024];
            int n = in.read(b);
            return n > 4 && new String(b, 0, n, "ISO-8859-1").contains("%PDF-");
        } catch (Exception e) { return false; }
    }

    private File fetch(String url) {
        File out = new File(getCacheDir(), "manual-" + Integer.toHexString(url.hashCode()) + ".pdf");
        boolean kept = out.isFile() && out.length() > 0;
        // a day old: asked again (the server's manual may have been replaced); the kept copy stands if that fails
        if (kept && System.currentTimeMillis() - out.lastModified() < KEEP_MS) return out;
        File tmp = new File(getCacheDir(), out.getName() + ".part");
        if (!RommApi.download(url, tmp, 30000) || !isPdf(tmp)) { tmp.delete(); return kept ? out : null; } // (not a PDF: an error or sign-in page)
        if (kept) out.delete();
        if (!tmp.renameTo(out)) return null;
        trimKept(getCacheDir(), out, KEPT_MAX);
        return out;
    }

    /** The most manuals kept on the device (review L19: they were never cleaned up). */
    static final int KEPT_MAX = 8;

    /** Keeps the newest max manuals (the one just read always), and no leftover part-downloads. Plain file logic. */
    static void trimKept(File dir, File keep, int max) {
        File[] all = dir.listFiles((d, n) -> n.startsWith("manual-") && (n.endsWith(".pdf") || n.endsWith(".part")));
        if (all == null) return;
        java.util.List<File> pdfs = new java.util.ArrayList<>();
        for (File f : all) {
            if (f.getName().endsWith(".part")) { if (!f.equals(keep)) f.delete(); }
            else if (!f.equals(keep)) pdfs.add(f);
        }
        java.util.Collections.sort(pdfs, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
        for (int i = Math.max(0, max - 1); i < pdfs.size(); i++) pdfs.get(i).delete();
    }

    // ---- spreads -----------------------------------------------------------------------------------------

    private int pages() { return Math.max(0, pageCount); }

    private int spreads() { return spreadCount(pages(), single); }

    /** The spread's pages, 0-based: {first, last} (the same when it's one page). */
    private int[] pagesOf(int s) {
        if (s <= 0) return new int[]{0, 0};
        int first = firstOf(s, single);
        return new int[]{first, single ? first : Math.min(first + 1, pages() - 1)};
    }

    /** How many spreads a manual of this many pages has: the cover alone, then two by two; or one page each. */
    static int spreadCount(int pages, boolean single) { return single ? Math.max(1, pages) : pages <= 1 ? 1 : 1 + pages / 2; }

    /** The first page (0-based) of spread s. */
    static int firstOf(int s, boolean single) { return s <= 0 ? 0 : single ? s : 2 * s - 1; }

    /** The spread that shows page p (0-based): how a turn keeps the page you were on. */
    static int spreadOf(int p, boolean single) { return p <= 0 ? 0 : single ? p : (p + 1) / 2; }

    private String pagesLabel(int s, boolean capital) {
        int[] p = pagesOf(s);
        if (p[0] == p[1]) return (capital ? "Page " : "page ") + (p[0] + 1);
        return (capital ? "Pages " : "pages ") + (p[0] + 1) + " and " + (p[1] + 1);
    }

    private void turn(int step) {
        if (pageCount < 0) return;
        int to = Math.max(0, Math.min(spread + step, spreads() - 1));
        lastNext = step > 0;
        if (to == spread) { arrows(); return; }
        show(to, true);
    }

    private void show(int s, boolean say) {
        if (pageCount < 0) return;
        spread = Math.max(0, Math.min(s, spreads() - 1));
        final int[] p = pagesOf(spread);
        // the old spread goes first: two full spreads at once could run a 32-bit TV out of memory
        page.setImageDrawable(null);
        if (shown != null) shown.recycle();
        shown = null;
        // drawn on the drawer thread (a page can take a while on a slow TV); only the newest turn's lands
        final int gen = ++drawGen, at = spread;
        final float[] bx = box();
        final boolean one = single;
        final float gap = ui.px(GAP), room = ui.px(SHADOW), corner = ui.px(6);
        try {
            drawer.execute(() -> {
                if (pdf == null || !current(gen)) return;
                Bitmap got = null;
                int[] m = {0};
                try { got = render(pdf, p[0], p[1], bx, one, gap, room, corner, m); } catch (Throwable e) { } // OutOfMemoryError too
                final Bitmap drawn = got;
                runOnUiThread(() -> {
                    if (gen != drawGen || isDestroyed()) { if (drawn != null) drawn.recycle(); return; }
                    if (drawn == null) { Toasts.show(this, "Couldn't draw " + pagesLabel(at, false), Toasts.WARN); return; }
                    shown = drawn;
                    margin = m[0];
                    page.setImageBitmap(shown);
                    apply();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException closed) { return; }
        zoom = tZoom = 1f;
        cx = tCx = .5f;
        cy = tCy = .5f;
        apply();
        hint();
        arrows();
        if (say) Toasts.show(this, pagesLabel(spread, true), Toasts.INFO, 1200);
    }

    /**
     * One bitmap of the page (or both pages side by side, GAP apart), at RENDER x the box's height, under ~24 MB.
     * Each page is its own sheet as on the board: 6 px corners and a soft shadow (room for it: `margin` around).
     * Pages are drawn straight into it (no bitmap per page).
     */
    private static Bitmap render(PdfRenderer pdf, int a, int b, float[] bx, boolean single, float gapPx, float shadowPx, float cornerPx, int[] marginOut) {
        float[] ratio = new float[2];
        int n = a == b ? 1 : 2;
        for (int i = 0; i < n; i++) {
            try (PdfRenderer.Page pg = pdf.openPage(i == 0 ? a : b)) { ratio[i] = pg.getWidth() / (float) Math.max(1, pg.getHeight()); }
        }
        float boxH = single ? Math.min(bx[3], bx[2] / Math.max(.01f, ratio[0])) : bx[3]; // upright: no taller than the width allows
        float h = boxH * RENDER, gap = n == 2 ? gapPx * RENDER : 0, m = shadowPx * RENDER;
        float w = h * ratio[0] + (n == 2 ? gap + h * ratio[1] : 0);
        double over = Math.sqrt((double) (w + 2 * m) * (h + 2 * m) * 4 / (24 << 20)); // a wide fold-out (or a 4K screen) stays under ~24 MB
        float k = over > 1 ? (float) (1 / over) : 1f;
        int H = Math.max(1, Math.round(h * k)), G = Math.round(gap * k), M = Math.round(m * k);
        int w0 = Math.max(1, Math.round(H * ratio[0])), w1 = n == 2 ? Math.max(1, Math.round(H * ratio[1])) : 0;
        Bitmap out = Bitmap.createBitmap(2 * M + w0 + (n == 2 ? G + w1 : 0), 2 * M + H, Bitmap.Config.ARGB_8888);
        out.eraseColor(0);
        marginOut[0] = M;
        Canvas c = new Canvas(out);
        float r = cornerPx * RENDER * k;
        Paint sheet = new Paint(Paint.ANTI_ALIAS_FLAG);
        sheet.setColor(PAPER);
        sheet.setShadowLayer(M * .7f, 0, M * .3f, 0x99000000); // ~ 0 30px 80px rgba(0,0,0,.6)
        for (int i = 0; i < n; i++) {
            int pw = i == 0 ? w0 : w1, x = M + (i == 0 ? 0 : w0 + G);
            RectF rr = new RectF(x, M, x + pw, M + H);
            c.drawRoundRect(rr, r, r, sheet); // the sheet and its shadow
            try (PdfRenderer.Page pg = pdf.openPage(i == 0 ? a : b)) {
                Matrix mx = new Matrix();
                mx.setScale(pw / (float) Math.max(1, pg.getWidth()), H / (float) Math.max(1, pg.getHeight()));
                mx.postTranslate(x, M);
                pg.render(out, new Rect(x, M, x + pw, M + H), mx, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            }
            // round the corners: whatever the page drew there goes, the shadow comes back
            Path corners = new Path();
            corners.addRect(rr, Path.Direction.CW);
            Path round = new Path();
            round.addRoundRect(rr, r, r, Path.Direction.CW);
            corners.op(round, Path.Op.DIFFERENCE);
            c.save();
            c.clipPath(corners);
            c.drawColor(0, PorterDuff.Mode.CLEAR);
            c.drawRoundRect(rr, r, r, sheet);
            c.restore();
        }
        return out;
    }

    private void hint() {
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        if (pageCount < 0) { top.setText(title == null ? "" : title); return; }
        int[] p = pagesOf(spread);
        String where = p[0] == p[1] ? "page " + (p[0] + 1) : "pages " + (p[0] + 1) + "–" + (p[1] + 1);
        String z = tZoom > 1.01f ? "  ·  " + Math.round(tZoom * 100) + "%" : "";
        top.setText((title == null || title.isEmpty() ? "Manual" : title) + "  ·  " + where + " of " + pages() + z);
        // over a zoomed page the line sits on the picture: a dark pill keeps it readable
        top.setBackground(z.isEmpty() ? null : ui.round(Look.BADGE_BG, LibraryUi.PILL));
        top.setPadding(z.isEmpty() ? 0 : ui.px(16), z.isEmpty() ? 0 : ui.px(6), z.isEmpty() ? 0 : ui.px(16), z.isEmpty() ? 0 : ui.px(6));
        top.setTextColor(z.isEmpty() ? LibraryUi.MUTED : LibraryUi.TEXT);
    }

    /** The arrows: the way you last turned shows the ring, dimmed at the ends, hidden while zoomed. */
    private void arrows() {
        boolean zoomed = tZoom > 1.01f;
        prev.setVisibility(zoomed ? View.INVISIBLE : View.VISIBLE);
        next.setVisibility(zoomed ? View.INVISIBLE : View.VISIBLE);
        boolean first = spread <= 0, last = pageCount < 0 || spread >= spreads() - 1;
        prev.setAlpha(first ? .35f : 1f);
        next.setAlpha(last ? .35f : 1f);
        prev.setPressed(!lastNext);
        next.setPressed(lastNext);
    }

    /**
     * The box the pages fit at 1x, in px: {centre x, centre y, width, height}. The board's; upright on a phone the
     * screen between its edges, under the line on top and over the arrows.
     */
    private float[] box() {
        if (!single) return new float[]{ui.px(BOX_L + BOX_W / 2f), ui.px(BOX_T + BOX_H / 2f), ui.px(BOX_W), ui.px(BOX_H)};
        float w = Device.width(this), h = Device.height(this), e = ui.px(Look.edge(this)), t = ui.px(NARROW_TOP), f = ui.px(NARROW_FOOT);
        return new float[]{w / 2f, (t + h - f) / 2f, Math.max(1f, w - 2 * e), Math.max(1f, h - t - f)};
    }

    /** Screen px per px of the pages' bitmap at 1x (the pages fit the box; their shadow room around them). */
    private float fit() {
        float[] b = box();
        return Math.min(b[2] / Math.max(1f, shown.getWidth() - 2 * margin), b[3] / Math.max(1f, shown.getHeight() - 2 * margin));
    }

    /** Puts the spread on screen for the current zoom and centre point (centred on the board's box). */
    private void apply() {
        if (shown == null || page.getWidth() == 0) return;
        float vw = page.getWidth(), vh = page.getHeight(), bw = shown.getWidth(), bh = shown.getHeight();
        float[] b = box();
        float ax = b[0], ay = b[1];
        // the pages (not their shadow room) fit the box; the room is the same on every side, so the centre holds
        float fit = fit(), s = fit * zoom;
        // keep the spread covering the screen where it can; centred where it's smaller than the screen
        float halfW = vw / 2f / (bw * s), halfH = vh / 2f / (bh * s);
        cx = halfW >= .5f ? .5f : Math.max(halfW, Math.min(1 - halfW, cx));
        cy = halfH >= .5f ? .5f : Math.max(halfH, Math.min(1 - halfH, cy));
        float px = zoom > 1.001f ? vw / 2f : ax, py = zoom > 1.001f ? vh / 2f : ay;
        Matrix m = new Matrix();
        m.setScale(s, s);
        m.postTranslate(px - cx * bw * s, py - cy * bh * s);
        page.setImageMatrix(m);
    }

    /** Eases toward the targets and applies live stick input, once per frame while anything moves. */
    private final Choreographer.FrameCallback frame = new Choreographer.FrameCallback() {
        @Override public void doFrame(long t) {
            if (stickZoom != 0) tZoom = clampZoom(tZoom * (float) Math.pow(1.035, -stickZoom * 1.6));
            if (stickX != 0 || stickY != 0) {
                float step = .018f / zoom;
                tCx = clamp01(tCx + stickX * step);
                tCy = clamp01(tCy + stickY * step);
            }
            zoom += (tZoom - zoom) * .22f;
            cx += (tCx - cx) * .25f;
            cy += (tCy - cy) * .25f;
            apply();
            tCx = cx == .5f && zoom <= 1.001f ? .5f : tCx;
            boolean moving = Math.abs(tZoom - zoom) > .002f || Math.abs(tCx - cx) > .0005f || Math.abs(tCy - cy) > .0005f
                    || stickX != 0 || stickY != 0 || stickZoom != 0;
            if (moving) Choreographer.getInstance().postFrameCallback(this);
            else { zoom = tZoom; ticking = false; apply(); hint(); arrows(); }
        }
    };

    private void kick() {
        arrows();
        if (ticking) return;
        ticking = true;
        Choreographer.getInstance().postFrameCallback(frame);
    }

    private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }
    private static float clampZoom(float z) { return Math.max(1f, Math.min(MAX_ZOOM, z)); }

    private void zoomStep(boolean in) {
        tZoom = in ? (tZoom < 1.9f ? 2f : tZoom < 2.9f ? 3f : 1f) : (tZoom > 3.1f ? 3f : tZoom > 2.1f ? 2f : 1f);
        if (tZoom == 1f) { tCx = .5f; tCy = .5f; }
        hint();
        kick();
    }

    private void pan(float dx, float dy) {
        float step = .22f / zoom;
        tCx = clamp01(cx + dx * step);
        tCy = clamp01(cy + dy * step);
        kick();
    }

    // ---- by finger -------------------------------------------------------------------------------------

    private float downX, downY;
    private boolean pinched; // this touch zoomed: lifting it never turns the page

    /** Swipe, pinch, drag and double tap on the pages (a phone or tablet only). */
    private void fingers() {
        final android.view.ScaleGestureDetector pinch = new android.view.ScaleGestureDetector(this,
                new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(android.view.ScaleGestureDetector d) {
                        pinched = true;
                        zoomAround(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                        return true;
                    }
                });
        final android.view.GestureDetector g = new android.view.GestureDetector(this, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }

            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (pinch.isInProgress() || tZoom <= 1.01f || shown == null) return false;
                float s = fit() * zoom;
                cx = tCx = clamp01(cx + dx / (shown.getWidth() * s));
                cy = tCy = clamp01(cy + dy / (shown.getHeight() * s));
                apply();
                tCx = cx;
                tCy = cy;
                return true;
            }

            @Override public boolean onDoubleTap(MotionEvent e) {
                if (shown == null) return true;
                boolean from1 = tZoom <= 1.01f;
                float[] at = pagesPoint(e.getX(), e.getY());
                zoomStep(true);
                if (from1) { tCx = clamp01(at[0]); tCy = clamp01(at[1]); } // in on the place tapped
                return true;
            }
        });
        final float min = 48 * getResources().getDisplayMetrics().density;
        page.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { downX = e.getX(); downY = e.getY(); pinched = false; }
            pinch.onTouchEvent(e);
            g.onTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_UP && !pinched && tZoom <= 1.01f) {
                int step = Device.swipeStep(e.getX() - downX, e.getY() - downY, min);
                if (step != 0) turn(step);
            }
            return true;
        });
    }

    /** The point of the pages (0..1 across and down the bitmap) under x, y on screen. */
    private float[] pagesPoint(float x, float y) {
        float[] b = box();
        float s = fit() * zoom, px = zoom > 1.001f ? page.getWidth() / 2f : b[0], py = zoom > 1.001f ? page.getHeight() / 2f : b[1];
        return new float[]{cx + (x - px) / (shown.getWidth() * s), cy + (y - py) / (shown.getHeight() * s)};
    }

    /** A pinch: the zoom times f, the point under the fingers staying under them. */
    private void zoomAround(float f, float fx, float fy) {
        if (shown == null) return;
        float[] at = pagesPoint(fx, fy), b = box();
        zoom = tZoom = clampZoom(zoom * f);
        float s = fit() * zoom, px = zoom > 1.001f ? page.getWidth() / 2f : b[0], py = zoom > 1.001f ? page.getHeight() / 2f : b[1];
        cx = clamp01(at[0] - (fx - px) / (shown.getWidth() * s));
        cy = clamp01(at[1] - (fy - py) / (shown.getHeight() * s));
        if (zoom <= 1.001f) { cx = cy = .5f; }
        apply();
        tCx = cx;
        tCy = cy;
        hint();
        arrows();
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK && e.getAction() == MotionEvent.ACTION_MOVE) {
            stickX = dead(e.getAxisValue(MotionEvent.AXIS_X));
            stickY = dead(e.getAxisValue(MotionEvent.AXIS_Y));
            stickZoom = dead(e.getAxisValue(MotionEvent.AXIS_RZ));
            if (stickZoom == 0) { // triggers zoom too: RT in, LT out
                float rt = Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS));
                float lt = Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE));
                stickZoom = dead(lt - rt);
            }
            if (stickX != 0 || stickY != 0 || stickZoom != 0) kick();
            return true;
        }
        return super.onGenericMotionEvent(e);
    }

    private static float dead(float v) { return Math.abs(v) < .15f ? 0f : (v - Math.signum(v) * .15f) / .85f; }

    @Override
    protected boolean keys(KeyEvent e) {
        if (pageCount < 0) return super.keys(e);
        if (zoomedOut && e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0
                && e.getKeyCode() != KeyEvent.KEYCODE_BACK && e.getKeyCode() != KeyEvent.KEYCODE_BUTTON_B) zoomedOut = false;
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean zoomed = tZoom > 1.01f;
        switch (k) {
            case KeyEvent.KEYCODE_BUTTON_R1: if (down) turn(1); return true;
            case KeyEvent.KEYCODE_BUTTON_L1: if (down) turn(-1); return true;
            case KeyEvent.KEYCODE_BUTTON_A: case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                if (down && e.getRepeatCount() == 0) zoomStep(true);
                return true;
            case KeyEvent.KEYCODE_BACK: case KeyEvent.KEYCODE_BUTTON_B:
                if (zoomed) { if (down) { zoomStep(false); zoomedOut = true; } return true; }
                // the press that zoomed out to the whole page is used up: its release doesn't leave the manual too
                if (zoomedOut) { if (!down) zoomedOut = false; return true; }
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: if (down) { if (zoomed) pan(1, 0); else turn(1); } return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: if (down) { if (zoomed) pan(-1, 0); else turn(-1); } return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: if (down) { if (zoomed) pan(0, 1); else turn(1); } return true;
            case KeyEvent.KEYCODE_DPAD_UP: if (down) { if (zoomed) pan(0, -1); else turn(-1); } return true;
        }
        return super.keys(e);
    }

    @Override
    protected void onDestroy() {
        Choreographer.getInstance().removeFrameCallback(frame);
        drawGen++; // (a page on its way is dropped)
        try { drawer.execute(this::closePdf); } catch (java.util.concurrent.RejectedExecutionException ignored) { }
        drawer.shutdown();
        page.setImageDrawable(null);
        if (shown != null) { shown.recycle(); shown = null; }
        super.onDestroy();
    }

    /** The drawer thread: the manual is closed (after a page being drawn). */
    private void closePdf() {
        try { if (pdf != null) pdf.close(); } catch (Exception ignored) { }
        try { if (fd != null) fd.close(); } catch (Exception ignored) { }
        pdf = null;
        fd = null;
    }

    /** The drawer thread: whether a page asked for is still the newest one (a quick run of turns draws only the last). */
    private boolean current(int gen) { return gen == drawGen; }
}
