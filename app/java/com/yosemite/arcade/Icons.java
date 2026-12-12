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

    // the first icon set: callers move to I.* screen by screen
    static final String SERVER = "M5 4h14a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM5 13h14a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2zM7 7.5h.01M7 16.5h.01";
    static final String STREAM = "M4.9 19.1a10 10 0 0 1 0-14.2M19.1 4.9a10 10 0 0 1 0 14.2M7.8 16.2a6 6 0 0 1 0-8.4M16.2 7.8a6 6 0 0 1 0 8.4M12 12h.01";
    static final String USER = "M12 4a4 4 0 1 1 0 8 4 4 0 0 1 0-8zM4 21a8 8 0 0 1 16 0";
    static final String UPDATE = "M21 12a9 9 0 1 1-2.6-6.4M21 3v6h-6";
    static final String PLAY = "M7 4.5v15l13-7.5z";
    static final String SEARCH = "M11 4a7 7 0 1 1 0 14 7 7 0 0 1 0-14zM20 20l-4-4";
    static final String SHUFFLE = "M3 7h4l10 10h4M3 17h4l3-3M14 10l3-3h4M18 4l3 3-3 3M18 14l3 3-3 3";

    /** An icon of the redesign: a stroked path and a filled one (filled paths inherit the stroke, as in the SVGs). */
    static final class Icon {
        final String stroke, fill;
        final float sw;
        final boolean butt, miter;
        private Path strokePath, fillPath;

        Icon(String stroke, String fill, float sw, boolean butt, boolean miter) {
            this.stroke = stroke;
            this.fill = fill;
            this.sw = sw;
            this.butt = butt;
            this.miter = miter;
        }

        Path strokePath() { if (strokePath == null) strokePath = parse(stroke); return strokePath; }
        Path fillPath() { if (fillPath == null) fillPath = parse(fill); return fillPath; }
    }

    private static Path parse(String data) {
        if (data == null) return null;
        try { return androidx.core.graphics.PathParser.createPathFromPathData(data); }
        catch (Exception e) { return new Path(); }
    }

    private static Icon ic(String stroke, String fill, float sw, boolean butt, boolean miter) { return new Icon(stroke, fill, sw, butt, miter); }
    private static Icon ic(String stroke, String fill, float sw) { return new Icon(stroke, fill, sw, false, false); }

    /** The redesign's icon set (40 from the boards, 8 the app keeps). Default cap / join: round / round. */
    static final class I {
        private I() { }
        static final Icon PLAY = ic(null, "M7 4l13 8-13 8z", 0);
        static final Icon HEART = ic("M12 20s-7-4.4-7-10a4 4 0 0 1 7-2.5A4 4 0 0 1 19 10c0 5.6-7 10-7 10z", null, 2, true, false);
        static final Icon GEAR = ic("M10.22 5.02L10.38 2.54L13.62 2.54L13.78 5.02L15.67 5.81L17.54 4.16L19.84 6.46L18.19 8.33L18.98 10.22L21.46 10.38L21.46 13.62L18.98 13.78L18.19 15.67L19.84 17.54L17.54 19.84L15.67 18.19L13.78 18.98L13.62 21.46L10.38 21.46L10.22 18.98L8.33 18.19L6.46 19.84L4.16 17.54L5.81 15.67L5.02 13.78L2.54 13.62L2.54 10.38L5.02 10.22L5.81 8.33L4.16 6.46L6.46 4.16L8.33 5.81zM8.9 12a3.1 3.1 0 1 0 6.2 0a3.1 3.1 0 1 0 -6.2 0z", null, 1.8f); // a cog: eight teeth and the hole (it was a circle with rays, which read as a sun)
        static final Icon PEOPLE = ic("M5.5 8a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0zM2.5 20a6.5 6.5 0 0 1 13 0M14.4 9a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0 -5.2 0zM15.5 14.2a5.3 5.3 0 0 1 6 5.3", null, 2, false, true);
        static final Icon SEARCH = ic("M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0zM16 16l5 5", null, 2.2f, false, true);
        static final Icon PAD = ic("M6.5 7h11a4.5 4.5 0 0 1 4.4 5.4l-.9 4.2A2.5 2.5 0 0 1 16.8 18L14 15h-4l-2.8 3a2.5 2.5 0 0 1-4.2-1.4l-.9-4.2A4.5 4.5 0 0 1 6.5 7zM8 10v4M6 12h4",
                "M15.1 11a0.9 0.9 0 1 0 1.8 0a0.9 0.9 0 1 0 -1.8 0zM17.6 13a0.9 0.9 0 1 0 1.8 0a0.9 0.9 0 1 0 -1.8 0z", 1.9f);
        static final Icon SERVER = ic("M5 4h14a2 2 0 0 1 2 2v2a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-2a2 2 0 0 1 2 -2zM5 14h14a2 2 0 0 1 2 2v2a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-2a2 2 0 0 1 2 -2zM7 7h.01M7 17h.01", null, 1.9f, false, true);
        static final Icon STREAM = ic("M7 19a4.5 4.5 0 0 1-.7-8.95A6 6 0 0 1 17.6 9.1 5 5 0 0 1 17 19z", "M10.6 11.6v4.8l4-2.4z", 1.9f);
        static final Icon LOCK = ic("M6.5 11h11a2.5 2.5 0 0 1 2.5 2.5v5a2.5 2.5 0 0 1 -2.5 2.5h-11a2.5 2.5 0 0 1 -2.5 -2.5v-5a2.5 2.5 0 0 1 2.5 -2.5zM8 11V7.5a4 4 0 0 1 7.6-1.7",
                "M10.7 16a1.3 1.3 0 1 0 2.6 0a1.3 1.3 0 1 0 -2.6 0z", 1.9f);
        static final Icon SLIDERS = ic("M4 7h9M17 7h3M4 17h3M11 17h9M12.8 7a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0zM6.8 17a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0z", null, 1.9f);
        static final Icon GAUGE = ic("M4.5 17a8.5 8.5 0 1 1 15 0M12 13.5l4-4.5", "M10.6 14a1.4 1.4 0 1 0 2.8 0a1.4 1.4 0 1 0 -2.8 0z", 1.9f);
        static final Icon PICTURE = ic("M5 4h14a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2zM8 21h8M3 14l5-4 4 3 3-2 6 4", null, 1.9f);
        static final Icon WEB = ic("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0zM3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18", null, 1.9f, true, true);
        static final Icon INFO = ic("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0zM12 11v5M12 8h.01", null, 2, false, true);
        static final Icon SAVE = ic("M5 3h11l3 3v15H5zM8 3v6h8V3M8 21v-7h8v7", null, 1.8f, true, false);
        static final Icon LOAD = ic("M3 12a9 9 0 1 0 3-6.7M3 4v5h5M12 8v5l3 2", null, 1.8f);
        static final Icon MENU = ic("M4 7h16M4 12h16M4 17h16", null, 1.8f, false, true);
        static final Icon DISC = ic("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0zM9.5 12a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0z", null, 1.8f, true, true);
        static final Icon SOUND = ic("M4 9v6h4l5 4V5L8 9zM16.5 9a4 4 0 0 1 0 6M19 6.5a8 8 0 0 1 0 11", null, 1.8f);
        static final Icon MUTE = ic("M4 9v6h4l5 4V5L8 9zM17 9l4 6M21 9l-4 6", null, 1.8f);
        static final Icon PHONE = ic("M9 2.5h6a2 2 0 0 1 2 2v15a2 2 0 0 1 -2 2h-6a2 2 0 0 1 -2 -2v-15a2 2 0 0 1 2 -2zM11 18h2", null, 1.8f, true, true);
        static final Icon PLUS = ic("M12 5v14M5 12h14", null, 2.2f, false, true);
        static final Icon CHEV = ic("M9 6l6 6-6 6", null, 2.2f);
        static final Icon MIC = ic("M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1 -6 0v-5a3 3 0 0 1 3 -3zM5 11a7 7 0 0 0 14 0M12 18v3", null, 2, false, true);
        static final Icon HOME = ic("M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6h-6v6H4a1 1 0 0 1-1-1z", null, 2, true, false);
        static final Icon BOOKMARKS = ic("M8 6h10v15l-5-3.5L8 21zM5 3h10", null, 2);
        static final Icon SPARKLE = ic("M12 3l2.2 5.8L20 11l-5.8 2.2L12 19l-2.2-5.8L4 11l5.8-2.2zM19 17l.8 2 2 .8-2 .8-.8 2-.8-2-2-.8 2-.8z", null, 2, true, false);
        static final Icon STAR = ic("M12 3l2.8 5.8 6.2.9-4.5 4.4 1.1 6.2L12 17.3l-5.6 3 1.1-6.2L3 9.7l6.2-.9z", null, 2, true, false);
        static final Icon PLAYCIRCLE = ic("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", "M10 8.5l5 3.5-5 3.5z", 2, true, false);
        static final Icon BOOK = ic("M2 5h6a4 4 0 0 1 4 4v11a3 3 0 0 0-3-3H2zM22 5h-6a4 4 0 0 0-4 4v11a3 3 0 0 1 3-3h7z", null, 2);
        static final Icon DICE = ic("M7 4h10a3 3 0 0 1 3 3v10a3 3 0 0 1 -3 3h-10a3 3 0 0 1 -3 -3v-10a3 3 0 0 1 3 -3z",
                "M7.2 8.5a1.3 1.3 0 1 0 2.6 0a1.3 1.3 0 1 0 -2.6 0zM14.2 8.5a1.3 1.3 0 1 0 2.6 0a1.3 1.3 0 1 0 -2.6 0zM10.7 12a1.3 1.3 0 1 0 2.6 0a1.3 1.3 0 1 0 -2.6 0zM7.2 15.5a1.3 1.3 0 1 0 2.6 0a1.3 1.3 0 1 0 -2.6 0zM14.2 15.5a1.3 1.3 0 1 0 2.6 0a1.3 1.3 0 1 0 -2.6 0z", 2, true, false);
        static final Icon CAKE = ic("M4 20h16M5 20v-7a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v7M5 15c1.5 1.4 3 1.4 4.5 0s3 1.4 4.5 0 3 1.4 4.5 0M12 11V7M12 4v.5", null, 2);
        static final Icon CLOCK = ic("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0zM12 7v5l3 2", null, 2);
        static final Icon SORT = ic("M7 4v16M3 8l4-4 4 4M17 20V4M13 16l4 4 4-4", null, 2);
        static final Icon FILTER = ic("M4 5h16l-6 8v5l-4 2v-7z", null, 2);
        static final Icon TV = ic("M5 5h14a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2zM8 21h8M12 17v4", null, 2);
        static final Icon GRID = ic("M5.5 4h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1 -1.5 1.5h-4a1.5 1.5 0 0 1 -1.5 -1.5v-4a1.5 1.5 0 0 1 1.5 -1.5zM14.5 4h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1 -1.5 1.5h-4a1.5 1.5 0 0 1 -1.5 -1.5v-4a1.5 1.5 0 0 1 1.5 -1.5zM5.5 13h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1 -1.5 1.5h-4a1.5 1.5 0 0 1 -1.5 -1.5v-4a1.5 1.5 0 0 1 1.5 -1.5zM14.5 13h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1 -1.5 1.5h-4a1.5 1.5 0 0 1 -1.5 -1.5v-4a1.5 1.5 0 0 1 1.5 -1.5z", null, 2);
        static final Icon HISTORY = ic("M3 12a9 9 0 1 0 3-6.7M3 4v5h5M12 8v4l3 2", null, 2);
        static final Icon WIFI = ic("M2.5 9a14 14 0 0 1 19 0M6 12.5a9 9 0 0 1 12 0M9.5 16a4 4 0 0 1 5 0", "M10.8 19a1.2 1.2 0 1 0 2.4 0a1.2 1.2 0 1 0 -2.4 0z", 2, false, true);
        // kept from the app, no counterpart on the boards
        static final Icon UPDATE = ic(Icons.UPDATE, null, 2);
        static final Icon SHUFFLE = ic(Icons.SHUFFLE, null, 2);
        static final Icon USER = ic(Icons.USER, null, 2);
        static final Icon CHAT = ic("M4 5h16v11H10l-5 4v-4H4z", null, 2);
        static final Icon CAMERA = ic("M3 7h4l2-3h6l2 3h4v12H3zM12 10a3 3 0 1 0 0 6 3 3 0 0 0 0-6z", null, 2);
        // your mic and camera off (the party's bar): the same with a line through
        static final Icon MIC_OFF = ic("M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1 -6 0v-5a3 3 0 0 1 3 -3zM5 11a7 7 0 0 0 14 0M12 18v3M3 3l18 18", null, 2, false, true);
        static final Icon CAMERA_OFF = ic("M3 7h4l2-3h6l2 3h4v12H3zM12 10a3 3 0 1 0 0 6 3 3 0 0 0 0-6zM3 3l18 18", null, 2);
        static final Icon LEAVE = ic("M15 4h4v16h-4M10 8l-4 4 4 4M6 12h11", null, 2);
        static final Icon LINK = ic("M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1", null, 2);
        static final Icon ARROW = ic("M5 12h14M13 6l6 6-6 6", null, 2);
        // the trailer's own controls (TrailerPlayer); BACK / AHEAD leave their middle free for the "10" drawn in it
        static final Icon PAUSE = ic(null, "M6 4h4v16H6zM14 4h4v16h-4z", 0);
        static final Icon BACK = ic("M3 12a9 9 0 1 0 3-6.7M3 4v5h5", null, 2);
        static final Icon AHEAD = ic("M21 12a9 9 0 1 1-3-6.7M21 4v5h-5", null, 2);
        static final Icon FULL = ic("M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5", null, 2);
        static final Icon UNFULL = ic("M9 4v5H4M15 4v5h5M20 15h-5v5M4 15h5v5", null, 2);
        static final Icon CLOSE = ic("M6 6l12 12M18 6L6 18", null, 2.2f);
        // the first run's (Main, Check and Yours boards): a tick, Type an address's keyboard, Look and sound's palette
        static final Icon CHECK = ic("M5 12l5 5 9-10", null, 3);
        static final Icon KEYBOARD = ic("M4 6h16a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2zM6 10h.01M10 10h.01M14 10h.01M18 10h.01M7 14h10", null, 2);
        static final Icon PALETTE = ic("M12 3a9 9 0 1 0 0 18c1 0 1.5-.8 1.5-1.6 0-.5-.2-.9-.5-1.2-.3-.3-.5-.7-.5-1.2 0-.9.7-1.6 1.6-1.6H16a5 5 0 0 0 5-5c0-4.1-4-7.4-9-7.4z",
                "M6.5 11a1 1 0 1 0 2 0a1 1 0 1 0 -2 0zM9 7a1 1 0 1 0 2 0a1 1 0 1 0 -2 0zM14 7a1 1 0 1 0 2 0a1 1 0 1 0 -2 0z", 2);

        static final Icon[] ALL = {PLAY, HEART, GEAR, PEOPLE, SEARCH, PAD, SERVER, STREAM, LOCK, SLIDERS, GAUGE, PICTURE, WEB, INFO,
                SAVE, LOAD, MENU, DISC, MUTE, PHONE, PLUS, CHEV, MIC, HOME, BOOKMARKS, SPARKLE, STAR, PLAYCIRCLE, BOOK, DICE, CAKE,
                CLOCK, SORT, FILTER, TV, GRID, HISTORY, WIFI, UPDATE, SHUFFLE, USER, CHAT, CAMERA, MIC_OFF, CAMERA_OFF, LEAVE, LINK, ARROW,
                PAUSE, BACK, AHEAD, FULL, UNFULL, CLOSE, CHECK, KEYBOARD, PALETTE};
    }

    /** The icon of the device the app runs on: a TV, or a phone for a phone or tablet (goes with Device.here). */
    static Icon here(android.content.Context c) { return Device.tv(c) ? I.TV : I.PHONE; }

    private static boolean checked;

    /** Debug mode: every icon's path must parse (a bad one draws nothing). Logged once per app run. */
    static void check(android.content.Context c) {
        if (checked) return;
        checked = true;
        if (!new Store(c).debug()) return;
        StringBuilder bad = new StringBuilder();
        for (int i = 0; i < I.ALL.length; i++) {
            Icon x = I.ALL[i];
            if ((x.stroke != null && x.strokePath().isEmpty()) || (x.fill != null && x.fillPath().isEmpty())) bad.append(' ').append(i);
        }
        if (bad.length() > 0) DebugLog.add(c, DebugLog.ERROR, "Icons that don't parse (index in Icons.I.ALL):" + bad);
    }

    /** The icon in a colour at a size (bounds set). */
    static Drawable draw(Icon i, int color, int sizePx) {
        Drawable d = draw(i, color);
        d.setBounds(0, 0, sizePx, sizePx);
        return d;
    }

    /** The icon in a colour; the caller sets the bounds. */
    static Drawable draw(Icon i, int color) {
        return new IconDrawable(i.strokePath(), i.fillPath(), i.sw, i.butt, i.miter, color, false);
    }

    /** The stroke path filled in (the favourite heart). */
    static Drawable drawFilled(Icon i, int color, int sizePx) {
        Drawable d = new IconDrawable(i.strokePath(), i.fillPath(), i.sw, i.butt, i.miter, color, true);
        d.setBounds(0, 0, sizePx, sizePx);
        return d;
    }

    static Drawable line(String pathData, int color, float strokeWidth) {
        return new IconDrawable(parse(pathData), null, strokeWidth, false, false, color, false);
    }

    private static final class IconDrawable extends Drawable {
        private final Path stroke, fill;
        private final float sw;
        private final boolean solid; // the stroke path filled in too
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path scaled = new Path();
        private final android.graphics.Matrix m = new android.graphics.Matrix();

        IconDrawable(Path stroke, Path fill, float sw, boolean butt, boolean miter, int color, boolean solid) {
            this.stroke = stroke;
            this.fill = fill;
            this.sw = sw;
            this.solid = solid;
            paint.setColor(color);
            paint.setStrokeCap(butt ? Paint.Cap.BUTT : Paint.Cap.ROUND);
            paint.setStrokeJoin(miter ? Paint.Join.MITER : Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float s = Math.min(b.width(), b.height()) / 24f;
            m.reset();
            m.setScale(s, s);
            m.postTranslate(b.left + (b.width() - 24 * s) / 2f, b.top + (b.height() - 24 * s) / 2f);
            paint.setStrokeWidth(sw * s);
            if (stroke != null) {
                stroke.transform(m, scaled);
                paint.setStyle(solid ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
                c.drawPath(scaled, paint);
            }
            if (fill != null) {
                // fills sit inside a stroked SVG and inherit its stroke (only PLAY has none: sw 0)
                fill.transform(m, scaled);
                paint.setStyle(sw > 0 ? Paint.Style.FILL_AND_STROKE : Paint.Style.FILL);
                c.drawPath(scaled, paint);
            }
        }

        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
