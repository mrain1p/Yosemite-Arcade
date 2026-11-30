package com.yosemite.arcade;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** Line icons (24×24 SVG path data, stroked) for the app's own screens. No image files needed. */
final class Icons {
    private Icons() { }

    static final String GAMEPAD = "M6 10h4M8 8v4M15 9h.01M18 11h.01M7.5 5h9a5 5 0 0 1 4.9 6l-.9 4.6a2.6 2.6 0 0 1-4.6 1.1L14 15h-4l-1.9 1.7a2.6 2.6 0 0 1-4.6-1.1L2.6 11A5 5 0 0 1 7.5 5z";
    static final String SERVER = "M5 4h14a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM5 13h14a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2zM7 7.5h.01M7 16.5h.01";
    static final String SERVER_BIG = SERVER + "M11 7.5h6M11 16.5h6";
    static final String DISPLAY = "M5 4h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM8 20h8M12 16v4";
    static final String STREAM = "M4.9 19.1a10 10 0 0 1 0-14.2M19.1 4.9a10 10 0 0 1 0 14.2M7.8 16.2a6 6 0 0 1 0-8.4M16.2 7.8a6 6 0 0 1 0 8.4M12 12h.01";
    static final String WIFI = "M2 8.8a15 15 0 0 1 20 0M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0M12 19.5h.01";
    static final String ETHERNET = "M7.5 3h9A1.5 1.5 0 0 1 18 4.5v7A1.5 1.5 0 0 1 16.5 13h-9A1.5 1.5 0 0 1 6 11.5v-7A1.5 1.5 0 0 1 7.5 3zM9 13v3M12 13v3M15 13v3M12 16v5";
    static final String SOUND = "M11 5L6 9H2v6h4l5 4V5zM15.5 8.5a5 5 0 0 1 0 7M19 5a10 10 0 0 1 0 14";
    static final String USER = "M12 4a4 4 0 1 1 0 8 4 4 0 0 1 0-8zM4 21a8 8 0 0 1 16 0";
    static final String UPDATE = "M21 12a9 9 0 1 1-2.6-6.4M21 3v6h-6";
    static final String PLAY = "M7 4.5v15l13-7.5z";
    static final String SEARCH = "M11 4a7 7 0 1 1 0 14 7 7 0 0 1 0-14zM20 20l-4-4";
    static final String SETTINGS = "M4 6h9M17 6h3M4 12h3M11 12h9M4 18h11M19 18h1M15 4v4M9 10v4M17 16v4";
    static final String SHUFFLE = "M3 7h4l10 10h4M3 17h4l3-3M14 10l3-3h4M18 4l3 3-3 3M18 14l3 3-3 3";
    static final String WARN = "M12 3l10 18H2zM12 10v5M12 18h.01";

    static Drawable line(String pathData, int color, float strokeWidth) {
        return new IconDrawable(pathData, color, strokeWidth, false);
    }

    static Drawable filled(String pathData, int color) {
        return new IconDrawable(pathData, color, 0, true);
    }

    private static final class IconDrawable extends Drawable {
        private final Path path;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path scaled = new Path();
        private final android.graphics.Matrix m = new android.graphics.Matrix();

        IconDrawable(String data, int color, float stroke, boolean fill) {
            Path p;
            try { p = androidx.core.graphics.PathParser.createPathFromPathData(data); }
            catch (Exception e) { p = new Path(); }
            path = p;
            paint.setColor(color);
            if (fill) {
                paint.setStyle(Paint.Style.FILL);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(stroke);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
            }
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float s = Math.min(b.width(), b.height()) / 24f;
            m.reset();
            m.setScale(s, s);
            m.postTranslate(b.left + (b.width() - 24 * s) / 2f, b.top + (b.height() - 24 * s) / 2f);
            path.transform(m, scaled);
            float w = paint.getStrokeWidth();
            if (paint.getStyle() == Paint.Style.STROKE) paint.setStrokeWidth(w * s);
            c.drawPath(scaled, paint);
            paint.setStrokeWidth(w);
        }

        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
