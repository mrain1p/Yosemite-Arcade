package com.yosemite.arcade;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * People's profile pictures. RomM keeps one per account (GET /api/users/{id}/avatar, readable by anyone signed in);
 * a person sets theirs in the app (FaceActivity) or on RomM's website. Every face the app draws (LibraryUi.avatar)
 * comes through dress(): it stays the coloured initial until the person's picture is known and loaded, then shows it,
 * also on a face that is already on the screen.
 *
 * Who has which picture is only told here, never asked (this is a shared piece: it uses nothing above it). learn() is
 * called by whoever reads it from RomM or hears it: Presence (you, the people an administrator may list, whoever is
 * playing) and Hangout (each person's own devices say it in "here": an ordinary account cannot list the others).
 * The book itself is FaceBook (plain Java).
 *
 * A picture comes through the picture cache, which asks RomM again after an hour. A stamp (FaceBook: the time a
 * device of theirs saved a new one) fetches it at once instead.
 */
final class Faces {
    private Faces() { }

    /** Everything kept about the server in use's people (rule 12: forget() replaces it). */
    private static final class Kept {
        final FaceBook book = new FaceBook();
        final Map<String, Bitmap> pics = new ConcurrentHashMap<>();     // FaceBook.Entry.key() -> the picture
        final Map<Integer, Bitmap> last = new ConcurrentHashMap<>();    // account -> its picture before a new stamp's is in
        final Map<String, Boolean> asked = new ConcurrentHashMap<>();   // keys being fetched, or fetched with nothing there
        final Map<TextView, Spot> shown = new java.util.WeakHashMap<>(); // the faces on screens (main thread only)
    }

    /** A face on a screen: whose it is and the ring it was given. */
    private static final class Spot {
        final String name;
        final int border, borderColor;
        Spot(String name, int border, int borderColor) { this.name = name; this.border = border; this.borderColor = borderColor; }
    }

    private static volatile Kept kept = new Kept();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** Another person or server: nobody's picture is known any more. */
    static void forget() { kept = new Kept(); }

    /**
     * What a source says about one account's picture. base: RomM's address; has: whether there is one; stamp: when a
     * device of theirs saved it (ms), 0 when the source doesn't say (FaceBook). Any thread.
     */
    static void learn(String base, String name, int uid, boolean has, long stamp) {
        final Kept k = kept;
        if (!k.book.learn(base, name, uid, has, stamp)) return;
        MAIN.post(() -> { if (k == kept) again(k, name); });
    }

    /** What is known about a name's picture; null: nothing. */
    static FaceBook.Entry of(String name) { return kept.book.of(name); }

    /**
     * A face the app just made: shows the person's picture when there is one. border / borderColor: the ring the face
     * has (px, 0 none). Main thread.
     */
    static void dress(TextView face, String name, int border, int borderColor) {
        if (name == null || name.trim().isEmpty()) return;
        final Kept k = kept;
        Spot s = new Spot(name, border, borderColor);
        k.shown.put(face, s);
        apply(k, face, s);
    }

    private static void again(Kept k, String name) {
        List<Map.Entry<TextView, Spot>> all = new ArrayList<>(k.shown.entrySet());
        for (Map.Entry<TextView, Spot> e : all) {
            TextView v = e.getKey();
            if (v != null && e.getValue().name.equalsIgnoreCase(name)) apply(k, v, e.getValue());
        }
    }

    private static void apply(final Kept k, TextView face, Spot s) {
        final FaceBook.Entry e = k.book.of(s.name);
        if (e == null || !e.has) return;
        final String key = e.key();
        Bitmap bm = k.pics.get(key);
        if (bm == null) bm = k.last.get(e.uid); // a new one is on its way: the old one meanwhile
        if (bm != null) {
            face.setText("");
            face.setBackground(new Round(bm, s.border, s.borderColor));
        }
        if (k.pics.containsKey(key) || k.asked.putIfAbsent(key, Boolean.TRUE) != null) return;
        final Context app = face.getContext().getApplicationContext();
        final String name = s.name;
        Work.PICS.execute(() -> {
            Bitmap got = fetch(app, e);
            if (got == null) {
                // not there, or no answer: asked again when a face of theirs is next made, at the earliest in a minute
                MAIN.postDelayed(() -> k.asked.remove(key), 60_000);
                return;
            }
            k.pics.put(key, got);
            k.last.put(e.uid, got);
            MAIN.post(() -> { if (k == kept) again(k, name); });
        });
    }

    /** The picture through the picture cache, at most 256 px a side. Not on the main thread. */
    private static Bitmap fetch(Context app, FaceBook.Entry e) {
        try {
            ImageCache pics = ImageCache.shared(app);
            String url = e.base + e.path();
            if (e.stamp > 0) pics.forget(e.path(), null); // a new one was saved: the stored copy is the old one
            ImageCache.Hit hit = pics.off() ? pics.direct(url) : pics.get(url, e.path(), null);
            if (hit == null) return null;
            byte[] bytes;
            try (java.io.InputStream in = hit.body) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[32768];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                bytes = out.toByteArray();
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 256 && o.outHeight / (sample * 2) >= 256) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
        } catch (Exception | OutOfMemoryError x) {
            return null;
        }
    }

    /** A picture cut to a circle that fills its bounds (the middle square of one that isn't square), with the face's ring. */
    private static final class Round extends Drawable {
        private final Bitmap bm;
        private final int border, borderColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix m = new Matrix();
        private final BitmapShader shader;

        Round(Bitmap bm, int border, int borderColor) {
            this.bm = bm;
            this.border = border;
            this.borderColor = borderColor;
            shader = new BitmapShader(bm, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            paint.setShader(shader);
            ring.setStyle(Paint.Style.STROKE);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            float size = Math.min(b.width(), b.height());
            if (size <= 0) return;
            float cx = b.exactCenterX(), cy = b.exactCenterY();
            float scale = size / Math.min(bm.getWidth(), bm.getHeight());
            m.setScale(scale, scale);
            m.postTranslate(cx - bm.getWidth() * scale / 2f, cy - bm.getHeight() * scale / 2f);
            shader.setLocalMatrix(m);
            c.drawCircle(cx, cy, size / 2f, paint);
            if (border > 0) {
                ring.setStrokeWidth(border);
                ring.setColor(borderColor);
                c.drawCircle(cx, cy, size / 2f - border / 2f, ring);
            }
        }

        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
