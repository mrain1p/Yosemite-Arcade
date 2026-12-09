package com.yosemite.arcade;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.ImageFormat;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.provider.Settings;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;

/**
 * Scans a game's controller code (on a TV, phone or tablet) with this phone's back camera (Camera2 and zxing, both already in the app), or takes a
 * pasted link. Only a code {@link PadLink} reads is handed on; any other code says so and scanning goes on. A phone or
 * tablet screen (never on a TV); its owner passes on the screen's life ({@link #resume}, {@link #pause}) and the
 * camera permission's answer ({@link #permission}). The camera is open only while the scanner shows, and it is closed
 * before {@link Listener#onCode} runs, so the owner may open the front camera (LocalMedia) right after.
 * Sizes are dp (as Ui's): this screen only exists in the hand, until a hand-held size rule replaces them.
 * The code itself never reaches a log (the invite in it is a key to the game).
 */
final class QrScanner extends FrameLayout {

    interface Listener {
        /** A controller code (PadLink reads it), scanned or pasted. Main thread; the camera is already closed. */
        void onCode(String text);
        /** The scanner's Back button. */
        void onBack();
    }

    /**
     * The camera permission's request code. The others, each named where it is asked: 41 / 42 mic and camera
     * (MineControl.ASK_MIC / ASK_CAM), 43 notifications (Notify.ASK), 45 Bluetooth (Pairing.REQUEST), 46 mic and
     * camera together (LocalMedia.START_ASK).
     */
    static final int REQUEST = 44;
    /** The size asked of the camera for reading: big enough for a TV's code across a room, small enough to read fast. */
    static final int WANT_W = 1280, WANT_H = 720;

    private final Activity a;
    private final Listener l;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SurfaceView preview;
    private final Finder finder;
    private final LinearLayout panel;
    private final TextView status, retry;

    private boolean resumed, surfaceReady, asked, done;
    private int gen; // which camera opening a late callback belongs to
    private HandlerThread thread;
    private Handler work;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader reader;
    private int camW, camH, sensorDeg; // the picture's size, in the camera's own orientation, and its turn
    private boolean front;
    private String refused = "";
    private long refusedAt;

    QrScanner(Activity a, Listener l) {
        super(a);
        this.a = a;
        this.l = l;
        setBackgroundColor(0xFF000000);

        preview = new SurfaceView(a);
        preview.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder h) { surfaceReady = true; open(); }
            @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { }
            @Override public void surfaceDestroyed(SurfaceHolder h) { surfaceReady = false; close(); }
        });
        addView(preview, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        finder = new Finder(a);
        addView(finder, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Look.PANEL_97);
        panel.setPadding(dp(24), dp(22), dp(24), dp(22));
        panel.setClickable(true); // a tap on the words doesn't fall through to the picture
        TextView eyebrow = text("CONTROLLER", 12, Look.LAVENDER);
        eyebrow.setTypeface(Typeface.DEFAULT_BOLD);
        eyebrow.setLetterSpacing(0.16f);
        panel.addView(eyebrow);
        TextView title = text("Scan the game's code", 22, Look.TEXT); // (on a TV, a phone or a tablet that hosts it)
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, dp(4), 0, 0);
        panel.addView(title);
        TextView note = text("In a game: game menu › Players & invites. Before a game: Settings › Players & controllers › Use a phone.", 15, Look.MUTED);
        note.setLineSpacing(0, 1.2f);
        note.setPadding(0, dp(8), 0, 0);
        panel.addView(note);
        status = text("", 15, Look.AMBER);
        status.setLineSpacing(0, 1.2f);
        status.setPadding(0, dp(10), 0, 0);
        status.setVisibility(GONE);
        panel.addView(status);
        LinearLayout buttons = new LinearLayout(a);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setPadding(0, dp(16), 0, 0);
        buttons.addView(button("Paste a link", true, v -> paste()));
        retry = button("Allow the camera", true, v -> retry());
        retry.setVisibility(GONE);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48));
        rl.leftMargin = dp(10);
        buttons.addView(retry, rl);
        View gap = new View(a);
        buttons.addView(gap, new LinearLayout.LayoutParams(0, 1, 1f));
        buttons.addView(button("Back", false, v -> this.l.onBack()));
        panel.addView(buttons);
        addView(panel, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
    }

    // ---- the owner's calls (main thread) ----------------------------------------------------------------------

    /** The screen is in front (onResume), or the scanner was shown. Opens the camera, asking for it unless it was refused before. */
    void resume() {
        resumed = true;
        open();
    }

    /** The screen went to the back (onPause), or the scanner is being hidden: the camera is let go. */
    void pause() {
        resumed = false;
        close();
    }

    /** Scan once more ("Scan again"): a code was handed on before. */
    void again() {
        done = false;
        say("");
        if (resumed) open();
    }

    /** The answer to the camera question; true when it was the scanner's. */
    boolean permission(int requestCode, int[] results) {
        if (requestCode != REQUEST) return false;
        asked = true;
        if (resumed) open(); // (Android usually answers before onResume, which opens it then)
        return true;
    }

    // ---- the camera --------------------------------------------------------------------------------------------

    private void open() {
        if (!resumed || done || camera != null || thread != null) return;
        if (!LocalMedia.hasCamera(a)) {
            finder.on = false;
            say(Device.hereCap(a) + " has no camera. Paste a controller link instead.");
            return;
        }
        if (!LocalMedia.allowed(a, Manifest.permission.CAMERA)) {
            finder.on = false;
            // Asked by itself only when never refused: Android remembers a refusal across scanners (Scan again, a
            // bad paste, the screen opened again), and then the button below asks, or opens the app's settings.
            if (!asked && !a.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                asked = true;
                a.requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST);
                return;
            }
            say("Yosemite Arcade may not use the camera. Allow it to scan the code, or paste a link.");
            retry.setText("Allow the camera");
            retry.setVisibility(VISIBLE);
            return;
        }
        if (!surfaceReady) return; // surfaceCreated opens it
        retry.setVisibility(GONE);
        say("");
        finder.on = true;
        finder.invalidate();
        try {
            openCamera();
        } catch (Exception e) {
            failed(e);
        }
    }

    @SuppressLint("MissingPermission")
    private void openCamera() throws Exception {
        CameraManager cm = (CameraManager) a.getSystemService(Context.CAMERA_SERVICE);
        String id = null, any = null;
        for (String c : cm.getCameraIdList()) {
            Integer facing = cm.getCameraCharacteristics(c).get(CameraCharacteristics.LENS_FACING);
            if (any == null) any = c;
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK && id == null) id = c;
        }
        if (id == null) id = any; // a tablet with a front camera only still reads a code held up to it
        if (id == null) throw new IllegalStateException("no camera");
        CameraCharacteristics ch = cm.getCameraCharacteristics(id);
        Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
        Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
        front = facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT;
        sensorDeg = so == null ? 90 : so;
        StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map == null) throw new IllegalStateException("no camera sizes");
        Size size = pick(map.getOutputSizes(ImageFormat.YUV_420_888));
        if (size == null) throw new IllegalStateException("no reading size");
        Size show = size; // the picture in the same shape as what is read
        Size[] shown = map.getOutputSizes(SurfaceHolder.class);
        if (shown != null && shown.length > 0 && !Arrays.asList(shown).contains(size)) {
            Size same = null;
            for (Size s : shown) {
                if ((long) s.getWidth() * size.getHeight() == (long) s.getHeight() * size.getWidth() && s.getWidth() <= 1920
                        && s.getHeight() <= 1080 && (same == null || s.getWidth() > same.getWidth())) same = s;
            }
            show = same != null ? same : pick(shown);
        }
        preview.getHolder().setFixedSize(show.getWidth(), show.getHeight());
        camW = show.getWidth();
        camH = show.getHeight();
        place();

        // the camera's own answers come on the main thread (it never quits, so none is lost and no camera is left open);
        // only the reading has a thread of its own
        final int my = ++gen;
        thread = new HandlerThread("arcade-scan");
        thread.start();
        work = new Handler(thread.getLooper());
        final ImageReader r = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.YUV_420_888, 2);
        reader = r;
        final byte[][] luma = new byte[1][]; // this opening's frame copy, reused (one reading thread each)
        r.setOnImageAvailableListener(rr -> frame(rr, luma), work);
        DebugLog.add(a, DebugLog.EVENT, "Scanner: camera " + (front ? "front" : "back") + ", reads " + size.getWidth() + "x" + size.getHeight());
        final Surface shownTo = preview.getHolder().getSurface();
        final int[] focus = ch.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        cm.openCamera(id, new CameraDevice.StateCallback() {
            @Override public void onOpened(CameraDevice c) {
                if (my != gen) { c.close(); return; } // let go while it opened
                camera = c;
                try {
                    c.createCaptureSession(Arrays.asList(shownTo, r.getSurface()), new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) {
                            if (my != gen) { s.close(); return; }
                            session = s;
                            try {
                                CaptureRequest.Builder b = c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                b.addTarget(shownTo);
                                b.addTarget(r.getSurface());
                                b.set(CaptureRequest.CONTROL_AF_MODE, focusMode(focus));
                                s.setRepeatingRequest(b.build(), null, main);
                            } catch (Exception e) { failed(e); }
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession s) { if (my == gen) failed(null); }
                    }, main);
                } catch (Exception e) { failed(e); }
            }
            @Override public void onDisconnected(CameraDevice c) { c.close(); if (my == gen) { camera = null; failed(null); } }
            @Override public void onError(CameraDevice c, int error) { c.close(); if (my == gen) { camera = null; failed(null); } }
        }, main);
    }

    /** Continuous focus for pictures where the camera has it (a still code), else for video, else as it is. */
    private static int focusMode(int[] modes) {
        int best = CaptureRequest.CONTROL_AF_MODE_OFF;
        if (modes != null) for (int m : modes) {
            if (m == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) return m;
            if (m == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO) best = m;
            else if (m == CaptureRequest.CONTROL_AF_MODE_AUTO && best == CaptureRequest.CONTROL_AF_MODE_OFF) best = m;
        }
        return best;
    }

    /** Lets the camera go. The closing runs on the reading thread, after a reading under way. */
    private void close() {
        gen++;
        final CameraCaptureSession s = session;
        final CameraDevice c = camera;
        final ImageReader r = reader;
        final HandlerThread t = thread;
        session = null;
        camera = null;
        reader = null;
        thread = null;
        work = null;
        if (t == null) return;
        new Handler(t.getLooper()).post(() -> {
            try { if (s != null) s.close(); } catch (Exception ignored) { }
            try { if (c != null) c.close(); } catch (Exception ignored) { }
            try { if (r != null) r.close(); } catch (Exception ignored) { }
            t.quitSafely();
        });
    }

    private void failed(Exception e) {
        DebugLog.add(a, DebugLog.ERROR, "Scanner: the camera didn't start" + (e == null ? "" : " (" + e.getClass().getSimpleName() + ")"));
        close();
        finder.on = false;
        finder.invalidate();
        say("The camera didn't start. Try again, or paste a link.");
        retry.setText("Try again");
        retry.setVisibility(VISIBLE);
    }

    private void retry() {
        if (LocalMedia.allowed(a, Manifest.permission.CAMERA)) { say(""); open(); return; }
        if (a.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            a.requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST);
            return;
        }
        // asked before and "don't ask again": only Android's own page for the app can allow it now
        try {
            a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.getPackageName(), null)));
        } catch (Exception ignored) {
            say("Allow the camera in Android's Settings › Apps › Yosemite Arcade › Permissions.");
        }
    }

    // ---- reading (the scan thread) -------------------------------------------------------------------------------

    private void frame(ImageReader r, byte[][] luma) {
        Image img;
        try { img = r.acquireLatestImage(); } catch (Exception e) { return; } // (closed meanwhile)
        if (img == null) return;
        int w, h;
        try {
            Image.Plane y = img.getPlanes()[0];
            w = img.getWidth();
            h = img.getHeight();
            if (luma[0] == null || luma[0].length != w * h) luma[0] = new byte[w * h];
            copyLuma(y.getBuffer(), y.getRowStride(), y.getPixelStride(), w, h, luma[0]);
        } catch (Exception e) {
            return;
        } finally {
            img.close();
        }
        final String text = read(luma[0], w, h);
        if (text != null) main.post(() -> found(text));
    }

    private void found(String text) {
        if (done || camera == null) return;
        if (PadLink.parse(text) == null) {
            long now = android.os.SystemClock.uptimeMillis();
            if (!text.equals(refused) || now - refusedAt > 4000) {
                refused = text;
                refusedAt = now;
                DebugLog.add(a, DebugLog.EVENT, "Scanner: a code that isn't a controller code");
                say("That's not a controller code. Look for the one under Players & invites.");
            }
            return;
        }
        handOn(text, "Scanner: read a controller code");
    }

    private void paste() {
        if (done) return;
        String text = null;
        try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = cm == null ? null : cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence t = clip.getItemAt(0).coerceToText(a);
                if (t != null) text = t.toString().trim();
            }
        } catch (Exception ignored) { }
        if (text == null || text.isEmpty()) { say("Nothing is copied yet. Copy the link, then paste it here."); return; }
        if (PadLink.parse(text) == null) { say("The copied text isn't a controller code or a player link."); return; }
        handOn(text, "Scanner: a pasted controller link");
    }

    private void handOn(String text, String log) {
        done = true;
        DebugLog.add(a, DebugLog.EVENT, log);
        TouchFace.vibrate(a, 30);
        close();
        finder.on = false;
        finder.invalidate();
        say("");
        l.onCode(text);
    }

    // ---- plain logic (the unit tests read it) -----------------------------------------------------------------

    /**
     * The camera's brightness plane into a plain w x h array: a row in the camera's buffer can be longer than the
     * picture (row stride), and a pixel can take more than one byte (pixel stride).
     */
    static void copyLuma(ByteBuffer plane, int rowStride, int pixelStride, int w, int h, byte[] out) {
        ByteBuffer b = plane.duplicate();
        int base = b.position();
        if (pixelStride == 1 && rowStride == w) {
            b.get(out, 0, w * h);
            return;
        }
        for (int row = 0; row < h; row++) {
            int at = base + row * rowStride;
            if (pixelStride == 1) {
                b.position(at);
                b.get(out, row * w, w);
            } else {
                for (int col = 0; col < w; col++) out[row * w + col] = b.get(at + col * pixelStride);
            }
        }
    }

    private static final Map<DecodeHintType, Object> HINTS = new EnumMap<>(DecodeHintType.class);
    static { HINTS.put(DecodeHintType.POSSIBLE_FORMATS, java.util.Collections.singletonList(BarcodeFormat.QR_CODE)); }

    /** The text of a QR code in a brightness picture (any turn of the code), or null when there is none. */
    static String read(byte[] luma, int w, int h) {
        try {
            PlanarYUVLuminanceSource src = new PlanarYUVLuminanceSource(luma, w, h, 0, 0, w, h, false);
            return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(src)), HINTS).getText();
        } catch (ReaderException | RuntimeException e) {
            return null;
        }
    }

    /** The reading size: close to 1280 x 720, wide (16:9) first, never past 1920 x 1080. Null when there are none. */
    static Size pick(Size[] sizes) {
        if (sizes == null || sizes.length == 0) return null;
        int[] w = new int[sizes.length], h = new int[sizes.length];
        for (int i = 0; i < sizes.length; i++) { w[i] = sizes[i].getWidth(); h[i] = sizes[i].getHeight(); }
        return sizes[pick(w, h)];
    }

    /** The index of the reading size among widths / heights (see {@link #pick(Size[])}). */
    static int pick(int[] w, int[] h) {
        int best = -1;
        long bestScore = Long.MAX_VALUE;
        for (int i = 0; i < w.length; i++) {
            boolean fits = w[i] <= 1920 && h[i] <= 1080 && w[i] >= 640;
            long score = Math.abs((long) w[i] * h[i] - (long) WANT_W * WANT_H);
            if (w[i] * 9 != h[i] * 16) score += 1_500_000; // another shape (crops more of a tall screen): only when no wide size is near
            if (!fits) score += 100_000_000L;
            if (score < bestScore) { bestScore = score; best = i; }
        }
        return best;
    }

    /** True when the camera's picture shows turned a quarter (an upright phone with a sideways sensor). */
    static boolean turned(int sensorDeg, int displayDeg, boolean front) {
        int rel = front ? (sensorDeg + displayDeg) % 360 : (sensorDeg - displayDeg + 360) % 360;
        return rel % 180 == 90;
    }

    /** The picture's size so it fills a w x h view without bars (centre crop): {width, height}. */
    static int[] cover(int picW, int picH, int w, int h) {
        if (picW <= 0 || picH <= 0 || w <= 0 || h <= 0) return new int[]{w, h};
        float s = Math.max(w / (float) picW, h / (float) picH);
        return new int[]{Math.round(picW * s), Math.round(picH * s)};
    }

    // ---- layout ------------------------------------------------------------------------------------------------

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        post(this::place);
    }

    /** The picture fills the screen; upright the words sit at the bottom, sideways on the right. */
    private void place() {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        boolean tall = h >= w;
        LayoutParams pl = (LayoutParams) panel.getLayoutParams();
        int want = tall ? ViewGroup.LayoutParams.MATCH_PARENT : Math.min(w / 2, dp(420));
        int grav = tall ? Gravity.BOTTOM : Gravity.END | Gravity.CENTER_VERTICAL;
        if (pl.width != want || pl.gravity != grav) {
            pl.width = want;
            pl.gravity = grav;
            panel.setLayoutParams(pl);
        }
        if (camW > 0) {
            int deg = 0;
            try {
                switch (a.getWindowManager().getDefaultDisplay().getRotation()) {
                    case Surface.ROTATION_90: deg = 90; break;
                    case Surface.ROTATION_180: deg = 180; break;
                    case Surface.ROTATION_270: deg = 270; break;
                    default: break;
                }
            } catch (Exception ignored) { }
            boolean t = turned(sensorDeg, deg, front);
            int[] s = cover(t ? camH : camW, t ? camW : camH, w, h);
            LayoutParams vl = (LayoutParams) preview.getLayoutParams();
            if (vl.width != s[0] || vl.height != s[1]) {
                vl.width = s[0];
                vl.height = s[1];
                vl.gravity = Gravity.CENTER;
                preview.setLayoutParams(vl);
            }
        }
        finder.invalidate();
    }

    @Override protected void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        post(this::place); // a half turn keeps the size: the picture's turn may still change
    }

    /** Dims everything but a square where the code goes, with its corners drawn. */
    private final class Finder extends View {
        boolean on;
        private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG), corner = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF hole = new RectF();

        Finder(Context c) {
            super(c);
            dim.setColor(0x990C0A10);
            corner.setColor(Look.WHITE);
            corner.setStyle(Paint.Style.STROKE);
            corner.setStrokeWidth(dp(4));
            corner.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override protected void onDraw(Canvas cv) {
            int w = getWidth(), h = getHeight();
            boolean tall = h >= w;
            float right = tall ? w : panel.getLeft() > 0 ? panel.getLeft() : w;
            float bottom = tall ? (panel.getTop() > 0 ? panel.getTop() : h) : h;
            if (!on) { cv.drawRect(0, 0, w, h, dim); return; }
            float side = Math.min(right, bottom) * 0.68f;
            float cx = right / 2f, cy = bottom / 2f;
            hole.set(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2);
            float r = dp(18);
            path.reset();
            path.setFillType(Path.FillType.EVEN_ODD);
            path.addRect(0, 0, w, h, Path.Direction.CW);
            path.addRoundRect(hole, r, r, Path.Direction.CW);
            cv.drawPath(path, dim);
            float arm = side * 0.16f;
            float x0 = hole.left, y0 = hole.top, x1 = hole.right, y1 = hole.bottom;
            cv.drawLine(x0, y0 + r, x0, y0 + r + arm, corner);
            cv.drawLine(x0 + r, y0, x0 + r + arm, y0, corner);
            cv.drawLine(x1, y0 + r, x1, y0 + r + arm, corner);
            cv.drawLine(x1 - r, y0, x1 - r - arm, y0, corner);
            cv.drawLine(x0, y1 - r, x0, y1 - r - arm, corner);
            cv.drawLine(x0 + r, y1, x0 + r + arm, y1, corner);
            cv.drawLine(x1, y1 - r, x1, y1 - r - arm, corner);
            cv.drawLine(x1 - r, y1, x1 - r - arm, y1, corner);
            cv.drawArc(x0, y0, x0 + 2 * r, y0 + 2 * r, 180, 90, false, corner);
            cv.drawArc(x1 - 2 * r, y0, x1, y0 + 2 * r, 270, 90, false, corner);
            cv.drawArc(x0, y1 - 2 * r, x0 + 2 * r, y1, 90, 90, false, corner);
            cv.drawArc(x1 - 2 * r, y1 - 2 * r, x1, y1, 0, 90, false, corner);
        }
    }

    // ---- pieces ------------------------------------------------------------------------------------------------

    private void say(String s) {
        status.setText(s);
        status.setVisibility(s.isEmpty() ? GONE : VISIBLE);
    }

    private TextView text(String s, float sp, int color) {
        return Ui.text(a, s, sp, color);
    }

    /** A raised button (filled) or a quiet one (words only); a white ring when a controller focuses it. */
    private TextView button(String label, boolean raised, View.OnClickListener click) {
        TextView b = text(label, 16, Look.TEXT);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(18), 0, dp(18), 0);
        b.setMinHeight(dp(48));
        b.setFocusable(true);
        b.setClickable(true);
        GradientDrawable off = new GradientDrawable();
        off.setColor(raised ? Look.RAISED : 0);
        off.setCornerRadius(dp(24));
        GradientDrawable on = new GradientDrawable();
        on.setColor(raised ? Look.RAISED : 0);
        on.setCornerRadius(dp(24));
        on.setStroke(dp(3), Look.WHITE);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_focused}, on);
        sl.addState(new int[]{}, off);
        b.setBackground(sl);
        b.setOnClickListener(click);
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)));
        return b;
    }

    private int dp(float v) { return Ui.dp(a, v); }
}
