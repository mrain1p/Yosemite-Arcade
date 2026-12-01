package com.yosemite.arcade;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * A game's manual (RomM keeps it as a PDF): fetched once into the app's cache and shown a page at a time with
 * Android's own PDF renderer, at twice the screen's resolution so zoomed text stays sharp.
 *
 * Controller: right stick up/down zooms smoothly, left stick moves around the page, A steps fit / 2x / 3x,
 * LB / RB turn pages. Remote: OK zooms in a step, the D-pad moves around while zoomed (turns pages at fit size),
 * Back zooms out first, then closes.
 */
public class ManualActivity extends TvActivity {

    static final String EXTRA_URL = "url", EXTRA_TITLE = "title";
    private static final float MAX_ZOOM = 4f, RENDER = 2f;

    private LibraryUi ui;
    private ImageView page;
    private TextView status;
    private PdfRenderer pdf;
    private ParcelFileDescriptor fd;
    private int at;
    private Bitmap shown;

    // view state: zoom (1 = whole page fits) and the page point at the centre of the screen (0..1), eased toward targets
    private float zoom = 1f, cx = .5f, cy = .5f, tZoom = 1f, tCx = .5f, tCy = .5f;
    private float stickX, stickY, stickZoom; // live controller input
    private boolean ticking;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new LibraryUi(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        page = new ImageView(this);
        page.setScaleType(ImageView.ScaleType.MATRIX);
        page.addOnLayoutChangeListener((v, l, t, r, bb, ol, ot, or, ob) -> apply());
        root.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        status = ui.text("Loading the manual…", 20, Color.WHITE, false);
        status.setBackground(ui.round(0xCC0B0612, 22));
        status.setPadding(ui.px(22), ui.px(10), ui.px(22), ui.px(10));
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        sl.bottomMargin = ui.px(28);
        root.addView(status, sl);
        setContentView(root);
        final String url = getIntent().getStringExtra(EXTRA_URL);
        Library.WORK.execute(() -> {
            File f = fetch(url);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (f == null) { status.setText("Couldn't get the manual from your server"); return; }
                try {
                    fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                    pdf = new PdfRenderer(fd);
                    show(0);
                } catch (Exception e) {
                    status.setText("This manual can't be shown on the TV");
                }
            });
        });
    }

    private File fetch(String url) {
        File out = new File(getCacheDir(), "manual-" + Integer.toHexString(url.hashCode()) + ".pdf");
        if (out.isFile() && out.length() > 0) return out;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(30000);
            String ck = android.webkit.CookieManager.getInstance().getCookie(url);
            if (ck != null && !ck.isEmpty()) c.setRequestProperty("Cookie", ck);
            if (c.getResponseCode() != 200) return null;
            File tmp = new File(getCacheDir(), out.getName() + ".part");
            try (InputStream in = c.getInputStream(); FileOutputStream o = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            }
            return tmp.renameTo(out) ? out : null;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void show(int i) {
        if (pdf == null) return;
        at = Math.max(0, Math.min(i, pdf.getPageCount() - 1));
        try (PdfRenderer.Page p = pdf.openPage(at)) {
            int h = Math.round(getResources().getDisplayMetrics().heightPixels * RENDER);
            int w = Math.round(h * p.getWidth() / (float) p.getHeight());
            // a wide fold-out page (or a 4K screen) would need a huge bitmap: stay under ~24 MB
            double over = Math.sqrt((double) w * h * 4 / (24 << 20));
            if (over > 1) { w = (int) (w / over); h = (int) (h / over); }
            Bitmap bm = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
            bm.eraseColor(Color.WHITE);
            p.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            page.setImageBitmap(bm);
            if (shown != null) shown.recycle();
            shown = bm;
        }
        zoom = tZoom = 1f;
        cx = tCx = .5f;
        cy = tCy = .5f;
        apply();
        hint();
    }

    private void hint() {
        if (pdf == null) return;
        String z = tZoom > 1.01f ? "  ·  " + Math.round(tZoom * 100) + "%" : "";
        status.setText(getIntent().getStringExtra(EXTRA_TITLE) + " manual  ·  page " + (at + 1) + " of " + pdf.getPageCount() + z
                + (tZoom > 1.01f ? "  ·  move with ◀ ▶ ▲ ▼ or the left stick" : "  ·  ◀ ▶ to turn  ·  OK or right stick to zoom"));
    }

    /** Puts the page on screen for the current zoom and centre point. */
    private void apply() {
        if (shown == null || page.getWidth() == 0) return;
        float vw = page.getWidth(), vh = page.getHeight(), bw = shown.getWidth(), bh = shown.getHeight();
        float fit = Math.min(vw / bw, vh / bh), s = fit * zoom;
        // keep the page covering the screen where it can; centred where it's smaller than the screen
        float halfW = vw / 2f / (bw * s), halfH = vh / 2f / (bh * s);
        cx = halfW >= .5f ? .5f : Math.max(halfW, Math.min(1 - halfW, cx));
        cy = halfH >= .5f ? .5f : Math.max(halfH, Math.min(1 - halfH, cy));
        Matrix m = new Matrix();
        m.setScale(s, s);
        m.postTranslate(vw / 2f - cx * bw * s, vh / 2f - cy * bh * s);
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
            else { zoom = tZoom; ticking = false; apply(); hint(); }
        }
    };

    private void kick() {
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
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (pdf == null) return super.dispatchKeyEvent(e);
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean zoomed = tZoom > 1.01f;
        switch (k) {
            case KeyEvent.KEYCODE_BUTTON_R1: if (down) show(at + 1); return true;
            case KeyEvent.KEYCODE_BUTTON_L1: if (down) show(at - 1); return true;
            case KeyEvent.KEYCODE_BUTTON_A: case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                if (down && e.getRepeatCount() == 0) zoomStep(true);
                return true;
            case KeyEvent.KEYCODE_BACK: case KeyEvent.KEYCODE_BUTTON_B:
                if (zoomed) { if (down) zoomStep(false); return true; }
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: if (down) { if (zoomed) pan(1, 0); else show(at + 1); } return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: if (down) { if (zoomed) pan(-1, 0); else show(at - 1); } return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: if (down) { if (zoomed) pan(0, 1); else show(at + 1); } return true;
            case KeyEvent.KEYCODE_DPAD_UP: if (down) { if (zoomed) pan(0, -1); else show(at - 1); } return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    protected void onDestroy() {
        Choreographer.getInstance().removeFrameCallback(frame);
        try { if (pdf != null) pdf.close(); } catch (Exception ignored) { }
        try { if (fd != null) fd.close(); } catch (Exception ignored) { }
        super.onDestroy();
    }
}
