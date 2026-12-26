package com.yosemite.arcade;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.List;

/**
 * The profile pictures a person can choose (FaceActivity): their initial, one of the app's own drawings, or an emoji,
 * on one of eight colours. A choice is drawn here, for the chooser's tiles and preview (Pic) and as the image RomM
 * keeps (png): once saved it is a picture like any other, and nobody needs to know what it was made of (Faces shows it).
 *
 * A drawing is layers on a 24 x 24 box, in order: "+" in white, "-" cut back to the background colour. They are the
 * app's own, simple on purpose; none is taken from a game.
 */
final class FaceArt {
    private FaceArt() { }

    /** The choice that is the person's initial (the first tile). */
    static final String INITIAL = "initial";

    /** The background colours, the app's own (not final: the accent's family follows the setting, read where used). */
    static int[] colours() {
        return new int[]{Look.P1, Look.P2, Look.P3, Look.P4, Look.PINK, Look.BLUE, Look.LAVENDER, Look.RED};
    }

    /** The drawings: name, layers ("+" or "-" and SVG path data, " | " between them). */
    private static final String[][] DRAWN = {
        {"mountain", "+M1 20L9 6l4 6 3-4 7 12z"},
        {"flag", "+M5 2h2.2v20h-2.2z | +M8.2 3L20 7.6 8.2 12.2z"},
        {"star", "+M12 2L14.7 8.88L22.08 9.32L16.37 14.02L18.23 21.18L12 17.2L5.77 21.18L7.63 14.02L1.92 9.32L9.3 8.88z"},
        {"heart", "+M12 21C5 15.5 2 12 2 8.2 2 5.3 4.2 3 7 3c1.9 0 3.7 1 5 2.7C13.3 4 15.1 3 17 3c2.8 0 5 2.3 5 5.2 0 3.8-3 7.3-10 12.8z"},
        {"bolt", "+M13.5 1L4 13.5h6L8.5 23 20 9.5h-6z"},
        {"crown", "+M2 19V7l5.5 4.5L12 4l4.5 7.5L22 7v12z | -M2 15.6h20v1.2h-20z"},
        {"gem", "+M6.5 3h11L22 9 12 21.5 2 9z | -M2.6 9.6h18.8l-.9 1.1H3.5z | -M8.7 3.6l-1.3 5h1.2l1.2-5zM15.3 3.6l1.3 5h-1.2l-1.2-5z"},
        {"trophy", "+M6 2h12v6a6 6 0 0 1-12 0z | +M6.5 3.5H2.5V6a4 4 0 0 0 4 4h.5V8h-.5a2 2 0 0 1-2-2v-.5h2z | +M17.5 3.5h4V6a4 4 0 0 1-4 4H17V8h.5a2 2 0 0 0 2-2v-.5h-2z | +M10.9 13.5h2.2v4.5h-2.2z | +M7.6 17.5h8.8a0.6 0.6 0 0 1 0.6 0.6v1a0.6 0.6 0 0 1 -0.6 0.6h-8.8a0.6 0.6 0 0 1 -0.6 -0.6v-1a0.6 0.6 0 0 1 0.6 -0.6z | +M6.1 19.7h11.8a0.6 0.6 0 0 1 0.6 0.6v1.3a0.6 0.6 0 0 1 -0.6 0.6h-11.8a0.6 0.6 0 0 1 -0.6 -0.6v-1.3a0.6 0.6 0 0 1 0.6 -0.6z"},
        {"coin", "+M1.7 12A10.3 10.3 0 1 0 22.3 12A10.3 10.3 0 1 0 1.7 12z | -M4.1 12A7.9 7.9 0 1 0 19.9 12A7.9 7.9 0 1 0 4.1 12z | +M5.3 12A6.7 6.7 0 1 0 18.7 12A6.7 6.7 0 1 0 5.3 12z | -M12 8h0a1 1 0 0 1 1 1v6a1 1 0 0 1 -1 1h0a1 1 0 0 1 -1 -1v-6a1 1 0 0 1 1 -1z"},
        {"dpad", "+M8.5 2h7v6.5H22v7h-6.5V22h-7v-6.5H2v-7h6.5z | -M10.1 12A1.9 1.9 0 1 0 13.9 12A1.9 1.9 0 1 0 10.1 12z"},
        {"joystick", "+M7.5 6A4.5 4.5 0 1 0 16.5 6A4.5 4.5 0 1 0 7.5 6z | +M10.8 9h2.4v7h-2.4z | +M4 16h16a2 2 0 0 1 2 2v3H2v-3a2 2 0 0 1 2-2z"},
        {"cartridge", "+M4 2h16v20h-4v-3H8v3H4z | -M8 5h8a1 1 0 0 1 1 1v6a1 1 0 0 1 -1 1h-8a1 1 0 0 1 -1 -1v-6a1 1 0 0 1 1 -1z"},
        {"dice", "+M7 3h10a4 4 0 0 1 4 4v10a4 4 0 0 1 -4 4h-10a4 4 0 0 1 -4 -4v-10a4 4 0 0 1 4 -4z | -M6.3 8A1.7 1.7 0 1 0 9.7 8A1.7 1.7 0 1 0 6.3 8z | -M14.3 8A1.7 1.7 0 1 0 17.7 8A1.7 1.7 0 1 0 14.3 8z | -M10.3 12A1.7 1.7 0 1 0 13.7 12A1.7 1.7 0 1 0 10.3 12z | -M6.3 16A1.7 1.7 0 1 0 9.7 16A1.7 1.7 0 1 0 6.3 16z | -M14.3 16A1.7 1.7 0 1 0 17.7 16A1.7 1.7 0 1 0 14.3 16z"},
        {"sword", "+M12 1l2.2 3v11h-4.4V4z | +M7.5 15h9a1 1 0 0 1 1 1v0.2a1 1 0 0 1 -1 1h-9a1 1 0 0 1 -1 -1v-0.2a1 1 0 0 1 1 -1z | +M10.9 17.2h2.2v3.6h-2.2z | +M10.4 21.7A1.6 1.6 0 1 0 13.6 21.7A1.6 1.6 0 1 0 10.4 21.7z"},
        {"shield", "+M12 1.5l8.5 3v7c0 5-3.5 8.5-8.5 11-5-2.5-8.5-6-8.5-11v-7z | -M12 5.2l5 1.8v4.5c0 3-1.9 5.3-5 7.1z"},
        {"key", "+M2 8A6 6 0 1 0 14 8A6 6 0 1 0 2 8z | -M4.8 7A2.2 2.2 0 1 0 9.2 7A2.2 2.2 0 1 0 4.8 7z | +M11.3 9.7l1.8-1.8L22 16.8V22h-4.5v-2.5H15V17h-2.5z"},
        {"potion", "+M9.3 1.5h5.4a0.8 0.8 0 0 1 0.8 0.8v0.6a0.8 0.8 0 0 1 -0.8 0.8h-5.4a0.8 0.8 0 0 1 -0.8 -0.8v-0.6a0.8 0.8 0 0 1 0.8 -0.8z | +M9.8 3h4.4v5.5h-4.4z | +M4.4 15A7.6 7.6 0 1 0 19.6 15A7.6 7.6 0 1 0 4.4 15z | -M5.6 13.5h12.8l-.3-1.4H5.9z | -M8.3 16.6A1.3 1.3 0 1 0 10.9 16.6A1.3 1.3 0 1 0 8.3 16.6z | -M12.7 18.2A0.9 0.9 0 1 0 14.5 18.2A0.9 0.9 0 1 0 12.7 18.2z"},
        {"bomb", "+M2.3 14A8.2 8.2 0 1 0 18.7 14A8.2 8.2 0 1 0 2.3 14z | +M14.2 6.2L16.4 4L19.8 7.4L17.6 9.6z | +M20.6 0.3L21.38 2.62L23.7 3.4L21.38 4.18L20.6 6.5L19.82 4.18L17.5 3.4L19.82 2.62z | -M5.6 11.2A1.7 1.7 0 1 0 9 11.2A1.7 1.7 0 1 0 5.6 11.2z"},
        {"rocket", "+M12 1c4 3 5.5 7 5.5 11v4h-11v-4C6.5 8 8 4 12 1z | +M6.5 13l-4 5v3l4-2zM17.5 13l4 5v3l-4-2zM10 17.5h4L12 23z | -M10 9A2 2 0 1 0 14 9A2 2 0 1 0 10 9z"},
        {"planet", "+M5 12A7 7 0 1 0 19 12A7 7 0 1 0 5 12z | -M0.25 16.28A12.5 4.4 -20 1 0 23.75 7.72A12.5 4.4 -20 1 0 0.25 16.28z | +M1.1 15.97A11.6 3 -20 1 0 22.9 8.03A11.6 3 -20 1 0 1.1 15.97z | -M3.92 14.94A8.6 1.2 -20 1 0 20.08 9.06A8.6 1.2 -20 1 0 3.92 14.94z | +M5 12a7 7 0 0 1 13.6-2.4L5.2 14.1A7 7 0 0 1 5 12z"},
        {"moon", "+M20.5 14.5A9 9 0 1 1 9.5 3.5a7.2 7.2 0 0 0 11 11z"},
        {"sun", "+M7 12A5 5 0 1 0 17 12A5 5 0 1 0 7 12z | +M19.4 13.1L22.8 13.1L22.8 10.9L19.4 10.9z | +M16.45 18.01L18.86 20.41L20.41 18.86L18.01 16.45z | +M10.9 19.4L10.9 22.8L13.1 22.8L13.1 19.4z | +M5.99 16.45L3.59 18.86L5.14 20.41L7.55 18.01z | +M4.6 10.9L1.2 10.9L1.2 13.1L4.6 13.1z | +M7.55 5.99L5.14 3.59L3.59 5.14L5.99 7.55z | +M13.1 4.6L13.1 1.2L10.9 1.2L10.9 4.6z | +M18.01 7.55L20.41 5.14L18.86 3.59L16.45 5.99z"},
        {"cloud", "+M2.5 14.5A5 5 0 1 0 12.5 14.5A5 5 0 1 0 2.5 14.5z | +M7.3 11A6.2 6.2 0 1 0 19.7 11A6.2 6.2 0 1 0 7.3 11z | +M14.3 15.3A4.2 4.2 0 1 0 22.7 15.3A4.2 4.2 0 1 0 14.3 15.3z | +M7.5 14h11v5.5h-11z"},
        {"flame", "+M12.5 1c1 4 5.5 6.5 5.5 12a6 6 0 0 1-12 0c0-2.5 1-4 2.5-5.5 0 2 1 3 2 3.5C10 8 10.5 4 12.5 1z | -M12 13.5c1.5 1.2 2.3 2.3 2.3 3.8a2.3 2.3 0 0 1-4.6 0c0-1.5.8-2.6 2.3-3.8z"},
        {"tree", "+M12 1.5l6 7h-3l4.5 5.5H16l5 6H3l5-6H4.5L9 8.5H6z | +M10.5 20h3v2.5h-3z"},
        {"music", "+M3.3 18.5A3.2 3.2 0 1 0 9.7 18.5A3.2 3.2 0 1 0 3.3 18.5z | +M14.3 16.5A3.2 3.2 0 1 0 20.7 16.5A3.2 3.2 0 1 0 14.3 16.5z | +M7.5 5h2.2v13.5h-2.2z | +M18.5 3h2.2v13.5h-2.2z | +M7.5 5L20.7 3L20.7 6.6L7.5 8.6z"},
        {"anchor", "+M8.8 4.5A3.2 3.2 0 1 0 15.2 4.5A3.2 3.2 0 1 0 8.8 4.5z | -M10.7 4.5A1.3 1.3 0 1 0 13.3 4.5A1.3 1.3 0 1 0 10.7 4.5z | +M10.9 7h2.2v14.5h-2.2z | +M8 9.5h8a1 1 0 0 1 1 1v0.2a1 1 0 0 1 -1 1h-8a1 1 0 0 1 -1 -1v-0.2a1 1 0 0 1 1 -1z | +M2.5 13.5l3.7 1c.5 3 2.9 5 5.8 5s5.3-2 5.8-5l3.7-1c0 5-4.2 9-9.5 9s-9.5-4-9.5-9z"},
        {"robot", "+M11 1.5h2v4.5h-2z | +M10.2 2.2A1.8 1.8 0 1 0 13.8 2.2A1.8 1.8 0 1 0 10.2 2.2z | +M6.5 5.5h11a3.5 3.5 0 0 1 3.5 3.5v8a3.5 3.5 0 0 1 -3.5 3.5h-11a3.5 3.5 0 0 1 -3.5 -3.5v-8a3.5 3.5 0 0 1 3.5 -3.5z | +M0.8 10.5h1.7v5h-1.7z | +M21.5 10.5h1.7v5h-1.7z | -M6.3 12A2.2 2.2 0 1 0 10.7 12A2.2 2.2 0 1 0 6.3 12z | -M13.3 12A2.2 2.2 0 1 0 17.7 12A2.2 2.2 0 1 0 13.3 12z | -M8.9 16h6.2a0.9 0.9 0 0 1 0.9 0.9v0a0.9 0.9 0 0 1 -0.9 0.9h-6.2a0.9 0.9 0 0 1 -0.9 -0.9v0a0.9 0.9 0 0 1 0.9 -0.9z"},
        {"ghost", "+M4 21V10a8 8 0 0 1 16 0v11c-1.3 1.4-2.7 1.4-4 0-1.3 1.4-2.7 1.4-4 0-1.3 1.4-2.7 1.4-4 0-1.3 1.4-2.7 1.4-4 0z | -M7.5 9.5A1.5 2 0 1 0 10.5 9.5A1.5 2 0 1 0 7.5 9.5z | -M13.5 9.5A1.5 2 0 1 0 16.5 9.5A1.5 2 0 1 0 13.5 9.5z | -M10.3 14.6A1.7 2.2 0 1 0 13.7 14.6A1.7 2.2 0 1 0 10.3 14.6z"},
        {"skull", "+M12 2a9 9 0 0 0-9 9c0 3 1.4 5.4 3.5 6.8V21a1 1 0 0 0 1 1h9a1 1 0 0 0 1-1v-3.2C19.6 16.4 21 14 21 11a9 9 0 0 0-9-9z | -M6.1 11.5A2.4 2.4 0 1 0 10.9 11.5A2.4 2.4 0 1 0 6.1 11.5z | -M13.1 11.5A2.4 2.4 0 1 0 17.9 11.5A2.4 2.4 0 1 0 13.1 11.5z | -M12 14.3l1.3 2.3h-2.6z | -M9.3 19.2h0.9v2.8h-0.9z | -M11.55 19.2h0.9v2.8h-0.9z | -M13.8 19.2h0.9v2.8h-0.9z"},
        {"cat", "+M3 2l5.5 4.5h7L21 2v10.5a9 9 0 0 1-18 0z | -M7 12A1.5 2.2 0 1 0 10 12A1.5 2.2 0 1 0 7 12z | -M14 12A1.5 2.2 0 1 0 17 12A1.5 2.2 0 1 0 14 12z | -M10.8 15.5h2.4L12 17z"},
        {"bear", "+M1.5 5.8A3.5 3.5 0 1 0 8.5 5.8A3.5 3.5 0 1 0 1.5 5.8z | +M15.5 5.8A3.5 3.5 0 1 0 22.5 5.8A3.5 3.5 0 1 0 15.5 5.8z | +M3 13A9 9 0 1 0 21 13A9 9 0 1 0 3 13z | -M7 11.2A1.5 1.5 0 1 0 10 11.2A1.5 1.5 0 1 0 7 11.2z | -M14 11.2A1.5 1.5 0 1 0 17 11.2A1.5 1.5 0 1 0 14 11.2z | -M9.7 15.6A2.3 1.7 0 1 0 14.3 15.6A2.3 1.7 0 1 0 9.7 15.6z"},
        {"frog", "+M1.7 14.5A10.3 7.5 0 1 0 22.3 14.5A10.3 7.5 0 1 0 1.7 14.5z | +M2.5 7.5A4 4 0 1 0 10.5 7.5A4 4 0 1 0 2.5 7.5z | +M13.5 7.5A4 4 0 1 0 21.5 7.5A4 4 0 1 0 13.5 7.5z | -M4.8 7.5A1.7 1.7 0 1 0 8.2 7.5A1.7 1.7 0 1 0 4.8 7.5z | -M15.8 7.5A1.7 1.7 0 1 0 19.2 7.5A1.7 1.7 0 1 0 15.8 7.5z | -M6.3 15.8c3.7 2.6 7.7 2.6 11.4 0l.7 1c-4.2 3.1-8.6 3.1-12.8 0z"},
        {"paw", "+M12 12c3.5 0 6.5 3 6.5 6 0 2-1.5 3.5-3.5 3.5-1.2 0-2-.5-3-.5s-1.8.5-3 .5c-2 0-3.5-1.5-3.5-3.5 0-3 3-6 6.5-6z | +M2.6 10.8A2 2.5 0 1 0 6.6 10.8A2 2.5 0 1 0 2.6 10.8z | +M7 6A2.2 2.8 0 1 0 11.4 6A2.2 2.8 0 1 0 7 6z | +M12.6 6A2.2 2.8 0 1 0 17 6A2.2 2.8 0 1 0 12.6 6z | +M17.4 10.8A2 2.5 0 1 0 21.4 10.8A2 2.5 0 1 0 17.4 10.8z"},
        {"fish", "+M1.5 12c3-5 8-6.5 12-5 2 .8 3.7 2.3 5 4l4-3.5v9l-4-3.5c-1.3 1.7-3 3.2-5 4-4 1.5-9 0-12-5z | -M5.4 11A1.4 1.4 0 1 0 8.2 11A1.4 1.4 0 1 0 5.4 11z"},
    };

    /** Emoji every device this app runs on has (Android 7.0's set: nothing newer than Unicode 9). */
    private static final String[] EMOJI = {
            "\uD83D\uDE00", "\uD83D\uDE0E", "\uD83D\uDE1C", "\uD83E\uDD13", "\uD83E\uDD20", "\uD83D\uDE08", "\uD83E\uDD16", "\uD83D\uDC7B", "\uD83D\uDC7D",
            "\uD83D\uDC7E", "\uD83D\uDC80", "\uD83C\uDF83", "\uD83D\uDC36", "\uD83D\uDC31", "\uD83E\uDD8A", "\uD83D\uDC3C", "\uD83D\uDC38", "\uD83D\uDC35",
            "\uD83E\uDD84", "\uD83D\uDC19", "\uD83D\uDC22", "\uD83D\uDC32", "\uD83E\uDD89", "\uD83E\uDD8B", "\uD83C\uDF55", "\uD83C\uDF69", "\uD83C\uDF44",
            "\uD83C\uDF49", "\u26BD", "\uD83C\uDFC0", "\uD83C\uDFAE", "\uD83C\uDFB2", "\uD83C\uDFB8", "\uD83D\uDE80", "\uD83C\uDF08", "\uD83D\uDD25"};

    /** The drawings' names, in the chooser's order. */
    static List<String> drawn() {
        List<String> out = new ArrayList<>();
        for (String[] d : DRAWN) out.add(d[0]);
        return out;
    }

    static List<String> emoji() { return java.util.Arrays.asList(EMOJI); }

    private static final class Layer { boolean cut; Path path; }

    private static final java.util.Map<String, Layer[]> PARSED = new java.util.HashMap<>();

    /** A drawing's layers, parsed once; null when pick is no drawing (the initial, an emoji). */
    private static synchronized Layer[] layers(String pick) {
        Layer[] got = PARSED.get(pick);
        if (got != null) return got;
        for (String[] d : DRAWN) {
            if (!d[0].equals(pick)) continue;
            String[] parts = d[1].split(" \\| ");
            Layer[] ls = new Layer[parts.length];
            for (int i = 0; i < parts.length; i++) {
                ls[i] = new Layer();
                ls[i].cut = parts[i].charAt(0) == '-';
                try { ls[i].path = androidx.core.graphics.PathParser.createPathFromPathData(parts[i].substring(1)); }
                catch (RuntimeException e) { ls[i].path = new Path(); }
            }
            PARSED.put(pick, ls);
            return ls;
        }
        return null;
    }

    /** The first letter of a name, as the app's faces show it ("?" for none). */
    static String initial(String name) {
        String n = name == null ? "" : name.trim();
        return n.isEmpty() ? "?" : n.substring(0, 1).toUpperCase(java.util.Locale.ROOT);
    }

    /**
     * Draws a choice into the square at (left, top) of that size: the colour (a circle when round, else the whole
     * square, which is what RomM gets: its pages and ours cut the circle themselves) and the picture on it. pick: INITIAL,
     * a drawing's name or an emoji; null: the colour alone (a colour's swatch).
     */
    static void draw(Canvas c, float left, float top, float size, String pick, int colour, String initial, boolean round) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(colour);
        if (round) c.drawCircle(left + size / 2, top + size / 2, size / 2, p);
        else c.drawRect(left, top, left + size, top + size, p);
        if (pick == null) return;
        Layer[] ls = layers(pick);
        if (ls != null) {
            float s = size * .56f / 24f, off = size * .22f;
            c.save();
            c.translate(left + off, top + off);
            c.scale(s, s);
            for (Layer l : ls) {
                p.setColor(l.cut ? colour : Look.WHITE);
                c.drawPath(l.path, p);
            }
            c.restore();
            return;
        }
        boolean letter = INITIAL.equals(pick);
        String text = letter ? initial : pick;
        p.setColor(Look.WHITE);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(size * (letter ? .47f : .54f));
        if (letter) p.setTypeface(Look.font(700));
        Rect b = new Rect();
        p.getTextBounds(text, 0, text.length(), b);
        // upright by what is drawn (the letter's or the emoji's own box), not by the line
        c.drawText(text, left + size / 2, top + size / 2 - (b.top + b.bottom) / 2f, p);
    }

    /** The image RomM keeps for a choice: a square PNG (RomM takes png, jpg, gif and webp), 256 px. */
    static byte[] png(String pick, int colour, String initial) {
        Bitmap bm = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
        draw(new Canvas(bm), 0, 0, 256, pick, colour, initial, false);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.PNG, 100, out);
        bm.recycle();
        return out.toByteArray();
    }

    /**
     * A choice as a round picture that fills its bounds (a tile of the chooser, its preview, a colour's swatch).
     * chosen: the one picked now: it is drawn a little smaller inside a lavender ring (the white ring stays the focus's).
     */
    static final class Pic extends Drawable {
        String pick;
        int colour;
        String initial;
        boolean chosen;
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);

        Pic(String pick, int colour, String initial) {
            this.pick = pick;
            this.colour = colour;
            this.initial = initial;
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            float size = Math.min(b.width(), b.height());
            float left = b.left + (b.width() - size) / 2f, top = b.top + (b.height() - size) / 2f;
            if (!chosen) { FaceArt.draw(c, left, top, size, pick, colour, initial, true); return; }
            float w = Math.max(2f, size * .05f), gap = w;
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(w);
            ring.setColor(Look.LAVENDER);
            c.drawCircle(left + size / 2, top + size / 2, size / 2 - w / 2, ring);
            float in = w + gap;
            FaceArt.draw(c, left + in, top + in, size - 2 * in, pick, colour, initial, true);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
