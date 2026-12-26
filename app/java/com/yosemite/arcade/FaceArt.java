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
 * app's own, simple on purpose. The gaming ones nod to kinds of games (a kart, a maze ghost, a blocky alien); none is
 * a game's own character or mark. They are generated: design/avatars/gen_faces.py and gen_emoji.py.
 */
final class FaceArt {
    private FaceArt() { }

    /** The choice that is the person's initial (the first tile). */
    static final String INITIAL = "initial";

    /** The background colours, the app's own (not final: the accent's family follows the setting, read where used). */
    static int[] colours() {
        return new int[]{Look.P1, Look.P2, Look.P3, Look.P4, Look.PINK, Look.BLUE, Look.LAVENDER, Look.RED};
    }

    /** The drawings: name, group ("general" or "gaming"), layers ("+" or "-" and SVG path data, " | " between them). */
    private static final String[][] DRAWN = {
        {"mountain", "general", "+M1 20L9 6l4 6 3-4 7 12z"},
        {"flag", "general", "+M5 2h2.2v20h-2.2z | +M8.2 3L20 7.6 8.2 12.2z"},
        {"star", "general", "+M12 2L14.7 8.88L22.08 9.32L16.37 14.02L18.23 21.18L12 17.2L5.77 21.18L7.63 14.02L1.92 9.32L9.3 8.88z"},
        {"heart", "general", "+M12 21C5 15.5 2 12 2 8.2 2 5.3 4.2 3 7 3c1.9 0 3.7 1 5 2.7C13.3 4 15.1 3 17 3c2.8 0 5 2.3 5 5.2 0 3.8-3 7.3-10 12.8z"},
        {"bolt", "general", "+M13.5 1L4 13.5h6L8.5 23 20 9.5h-6z"},
        {"crown", "general", "+M2 19V7l5.5 4.5L12 4l4.5 7.5L22 7v12z | -M2 15.6h20v1.2h-20z"},
        {"gem", "general", "+M6.5 3h11L22 9 12 21.5 2 9z | -M2.6 9.6h18.8l-.9 1.1H3.5z | -M8.7 3.6l-1.3 5h1.2l1.2-5zM15.3 3.6l1.3 5h-1.2l-1.2-5z"},
        {"rocket", "general", "+M12 1c4 3 5.5 7 5.5 11v4h-11v-4C6.5 8 8 4 12 1z | +M6.5 13l-4 5v3l4-2zM17.5 13l4 5v3l-4-2zM10 17.5h4L12 23z | -M10 9A2 2 0 1 0 14 9A2 2 0 1 0 10 9z"},
        {"planet", "general", "+M5 12A7 7 0 1 0 19 12A7 7 0 1 0 5 12z | -M0.25 16.28A12.5 4.4 -20 1 0 23.75 7.72A12.5 4.4 -20 1 0 0.25 16.28z | +M1.1 15.97A11.6 3 -20 1 0 22.9 8.03A11.6 3 -20 1 0 1.1 15.97z | -M3.92 14.94A8.6 1.2 -20 1 0 20.08 9.06A8.6 1.2 -20 1 0 3.92 14.94z | +M5 12a7 7 0 0 1 13.6-2.4L5.2 14.1A7 7 0 0 1 5 12z"},
        {"moon", "general", "+M20.5 14.5A9 9 0 1 1 9.5 3.5a7.2 7.2 0 0 0 11 11z"},
        {"sun", "general", "+M7 12A5 5 0 1 0 17 12A5 5 0 1 0 7 12z | +M19.4 13.1L22.8 13.1L22.8 10.9L19.4 10.9z | +M16.45 18.01L18.86 20.41L20.41 18.86L18.01 16.45z | +M10.9 19.4L10.9 22.8L13.1 22.8L13.1 19.4z | +M5.99 16.45L3.59 18.86L5.14 20.41L7.55 18.01z | +M4.6 10.9L1.2 10.9L1.2 13.1L4.6 13.1z | +M7.55 5.99L5.14 3.59L3.59 5.14L5.99 7.55z | +M13.1 4.6L13.1 1.2L10.9 1.2L10.9 4.6z | +M18.01 7.55L20.41 5.14L18.86 3.59L16.45 5.99z"},
        {"cloud", "general", "+M2.5 14.5A5 5 0 1 0 12.5 14.5A5 5 0 1 0 2.5 14.5z | +M7.3 11A6.2 6.2 0 1 0 19.7 11A6.2 6.2 0 1 0 7.3 11z | +M14.3 15.3A4.2 4.2 0 1 0 22.7 15.3A4.2 4.2 0 1 0 14.3 15.3z | +M7.5 14h11v5.5h-11z"},
        {"flame", "general", "+M12.5 1c1 4 5.5 6.5 5.5 12a6 6 0 0 1-12 0c0-2.5 1-4 2.5-5.5 0 2 1 3 2 3.5C10 8 10.5 4 12.5 1z | -M12 13.5c1.5 1.2 2.3 2.3 2.3 3.8a2.3 2.3 0 0 1-4.6 0c0-1.5.8-2.6 2.3-3.8z"},
        {"tree", "general", "+M12 1.5l6 7h-3l4.5 5.5H16l5 6H3l5-6H4.5L9 8.5H6z | +M10.5 20h3v2.5h-3z"},
        {"music", "general", "+M3.3 18.5A3.2 3.2 0 1 0 9.7 18.5A3.2 3.2 0 1 0 3.3 18.5z | +M14.3 16.5A3.2 3.2 0 1 0 20.7 16.5A3.2 3.2 0 1 0 14.3 16.5z | +M7.5 5h2.2v13.5h-2.2z | +M18.5 3h2.2v13.5h-2.2z | +M7.5 5L20.7 3L20.7 6.6L7.5 8.6z"},
        {"anchor", "general", "+M8.8 4.5A3.2 3.2 0 1 0 15.2 4.5A3.2 3.2 0 1 0 8.8 4.5z | -M10.7 4.5A1.3 1.3 0 1 0 13.3 4.5A1.3 1.3 0 1 0 10.7 4.5z | +M10.9 7h2.2v14.5h-2.2z | +M8 9.5h8a1 1 0 0 1 1 1v0.2a1 1 0 0 1 -1 1h-8a1 1 0 0 1 -1 -1v-0.2a1 1 0 0 1 1 -1z | +M2.5 13.5l3.7 1c.5 3 2.9 5 5.8 5s5.3-2 5.8-5l3.7-1c0 5-4.2 9-9.5 9s-9.5-4-9.5-9z"},
        {"robot", "general", "+M11 1.5h2v4.5h-2z | +M10.2 2.2A1.8 1.8 0 1 0 13.8 2.2A1.8 1.8 0 1 0 10.2 2.2z | +M6.5 5.5h11a3.5 3.5 0 0 1 3.5 3.5v8a3.5 3.5 0 0 1 -3.5 3.5h-11a3.5 3.5 0 0 1 -3.5 -3.5v-8a3.5 3.5 0 0 1 3.5 -3.5z | +M0.8 10.5h1.7v5h-1.7z | +M21.5 10.5h1.7v5h-1.7z | -M6.3 12A2.2 2.2 0 1 0 10.7 12A2.2 2.2 0 1 0 6.3 12z | -M13.3 12A2.2 2.2 0 1 0 17.7 12A2.2 2.2 0 1 0 13.3 12z | -M8.9 16h6.2a0.9 0.9 0 0 1 0.9 0.9v0a0.9 0.9 0 0 1 -0.9 0.9h-6.2a0.9 0.9 0 0 1 -0.9 -0.9v0a0.9 0.9 0 0 1 0.9 -0.9z"},
        {"cat", "general", "+M3 2l5.5 4.5h7L21 2v10.5a9 9 0 0 1-18 0z | -M7 12A1.5 2.2 0 1 0 10 12A1.5 2.2 0 1 0 7 12z | -M14 12A1.5 2.2 0 1 0 17 12A1.5 2.2 0 1 0 14 12z | -M10.8 15.5h2.4L12 17z"},
        {"bear", "general", "+M1.5 5.8A3.5 3.5 0 1 0 8.5 5.8A3.5 3.5 0 1 0 1.5 5.8z | +M15.5 5.8A3.5 3.5 0 1 0 22.5 5.8A3.5 3.5 0 1 0 15.5 5.8z | +M3 13A9 9 0 1 0 21 13A9 9 0 1 0 3 13z | -M7 11.2A1.5 1.5 0 1 0 10 11.2A1.5 1.5 0 1 0 7 11.2z | -M14 11.2A1.5 1.5 0 1 0 17 11.2A1.5 1.5 0 1 0 14 11.2z | -M9.7 15.6A2.3 1.7 0 1 0 14.3 15.6A2.3 1.7 0 1 0 9.7 15.6z"},
        {"frog", "general", "+M1.7 14.5A10.3 7.5 0 1 0 22.3 14.5A10.3 7.5 0 1 0 1.7 14.5z | +M2.5 7.5A4 4 0 1 0 10.5 7.5A4 4 0 1 0 2.5 7.5z | +M13.5 7.5A4 4 0 1 0 21.5 7.5A4 4 0 1 0 13.5 7.5z | -M4.8 7.5A1.7 1.7 0 1 0 8.2 7.5A1.7 1.7 0 1 0 4.8 7.5z | -M15.8 7.5A1.7 1.7 0 1 0 19.2 7.5A1.7 1.7 0 1 0 15.8 7.5z | -M6.3 15.8c3.7 2.6 7.7 2.6 11.4 0l.7 1c-4.2 3.1-8.6 3.1-12.8 0z"},
        {"paw", "general", "+M12 12c3.5 0 6.5 3 6.5 6 0 2-1.5 3.5-3.5 3.5-1.2 0-2-.5-3-.5s-1.8.5-3 .5c-2 0-3.5-1.5-3.5-3.5 0-3 3-6 6.5-6z | +M2.6 10.8A2 2.5 0 1 0 6.6 10.8A2 2.5 0 1 0 2.6 10.8z | +M7 6A2.2 2.8 0 1 0 11.4 6A2.2 2.8 0 1 0 7 6z | +M12.6 6A2.2 2.8 0 1 0 17 6A2.2 2.8 0 1 0 12.6 6z | +M17.4 10.8A2 2.5 0 1 0 21.4 10.8A2 2.5 0 1 0 17.4 10.8z"},
        {"fish", "general", "+M1.5 12c3-5 8-6.5 12-5 2 .8 3.7 2.3 5 4l4-3.5v9l-4-3.5c-1.3 1.7-3 3.2-5 4-4 1.5-9 0-12-5z | -M5.4 11A1.4 1.4 0 1 0 8.2 11A1.4 1.4 0 1 0 5.4 11z"},
        {"gamepad", "gaming", "+M7 6.5h10a5.5 5.5 0 0 1 5.5 5.5v0a5.5 5.5 0 0 1 -5.5 5.5h-10a5.5 5.5 0 0 1 -5.5 -5.5v0a5.5 5.5 0 0 1 5.5 -5.5z | +M1.5 16.5A4 4 0 1 0 9.5 16.5A4 4 0 1 0 1.5 16.5z | +M14.5 16.5A4 4 0 1 0 22.5 16.5A4 4 0 1 0 14.5 16.5z | -M5.6 9.3h1.8v5.4h-1.8z | -M3.8 11.1h5.4v1.8h-5.4z | -M14.9 13.2A1.3 1.3 0 1 0 17.5 13.2A1.3 1.3 0 1 0 14.9 13.2z | -M17.9 10.6A1.3 1.3 0 1 0 20.5 10.6A1.3 1.3 0 1 0 17.9 10.6z"},
        {"dpad", "gaming", "+M8.5 2h7v6.5H22v7h-6.5V22h-7v-6.5H2v-7h6.5z | -M10.1 12A1.9 1.9 0 1 0 13.9 12A1.9 1.9 0 1 0 10.1 12z"},
        {"joystick", "gaming", "+M7.5 6A4.5 4.5 0 1 0 16.5 6A4.5 4.5 0 1 0 7.5 6z | +M10.8 9h2.4v7h-2.4z | +M4 16h16a2 2 0 0 1 2 2v3H2v-3a2 2 0 0 1 2-2z"},
        {"handheld", "gaming", "+M7.5 1.5h9a2.5 2.5 0 0 1 2.5 2.5v16a2.5 2.5 0 0 1 -2.5 2.5h-9a2.5 2.5 0 0 1 -2.5 -2.5v-16a2.5 2.5 0 0 1 2.5 -2.5z | -M8.5 4h7a1 1 0 0 1 1 1v5a1 1 0 0 1 -1 1h-7a1 1 0 0 1 -1 -1v-5a1 1 0 0 1 1 -1z | -M8.7 13.8h1.5v4.5h-1.5z | -M7.2 15.3h4.5v1.5h-4.5z | -M14.6 14.6A1.2 1.2 0 1 0 17 14.6A1.2 1.2 0 1 0 14.6 14.6z | -M12.4 17A1.2 1.2 0 1 0 14.8 17A1.2 1.2 0 1 0 12.4 17z"},
        {"cabinet", "gaming", "+M5 2L19 2L19 9L20.5 12L20.5 22L3.5 22L3.5 12L5 9z | -M7.8 4h8.4a0.8 0.8 0 0 1 0.8 0.8v3.9a0.8 0.8 0 0 1 -0.8 0.8h-8.4a0.8 0.8 0 0 1 -0.8 -0.8v-3.9a0.8 0.8 0 0 1 0.8 -0.8z | -M7.6 13.6A1.4 1.4 0 1 0 10.4 13.6A1.4 1.4 0 1 0 7.6 13.6z | -M12.8 13.6A1 1 0 1 0 14.8 13.6A1 1 0 1 0 12.8 13.6z | -M15.6 13.6A1 1 0 1 0 17.6 13.6A1 1 0 1 0 15.6 13.6z | -M11 17h2v3h-2z"},
        {"cartridge", "gaming", "+M4 2h16v20h-4v-3H8v3H4z | -M8 5h8a1 1 0 0 1 1 1v6a1 1 0 0 1 -1 1h-8a1 1 0 0 1 -1 -1v-6a1 1 0 0 1 1 -1z"},
        {"coin", "gaming", "+M1.7 12A10.3 10.3 0 1 0 22.3 12A10.3 10.3 0 1 0 1.7 12z | -M4.1 12A7.9 7.9 0 1 0 19.9 12A7.9 7.9 0 1 0 4.1 12z | +M5.3 12A6.7 6.7 0 1 0 18.7 12A6.7 6.7 0 1 0 5.3 12z | -M12 8h0a1 1 0 0 1 1 1v6a1 1 0 0 1 -1 1h0a1 1 0 0 1 -1 -1v-6a1 1 0 0 1 1 -1z"},
        {"trophy", "gaming", "+M6 2h12v6a6 6 0 0 1-12 0z | +M6.5 3.5H2.5V6a4 4 0 0 0 4 4h.5V8h-.5a2 2 0 0 1-2-2v-.5h2z | +M17.5 3.5h4V6a4 4 0 0 1-4 4H17V8h.5a2 2 0 0 0 2-2v-.5h-2z | +M10.9 13.5h2.2v4.5h-2.2z | +M7.6 17.5h8.8a0.6 0.6 0 0 1 0.6 0.6v1a0.6 0.6 0 0 1 -0.6 0.6h-8.8a0.6 0.6 0 0 1 -0.6 -0.6v-1a0.6 0.6 0 0 1 0.6 -0.6z | +M6.1 19.7h11.8a0.6 0.6 0 0 1 0.6 0.6v1.3a0.6 0.6 0 0 1 -0.6 0.6h-11.8a0.6 0.6 0 0 1 -0.6 -0.6v-1.3a0.6 0.6 0 0 1 0.6 -0.6z"},
        {"pixelheart", "gaming", "+M4.5 3L10.5 3L10.5 6L13.5 6L13.5 3L19.5 3L19.5 6L22.5 6L22.5 12L19.5 12L19.5 15L16.5 15L16.5 18L13.5 18L13.5 21L10.5 21L10.5 18L7.5 18L7.5 15L4.5 15L4.5 12L1.5 12L1.5 6L4.5 6z"},
        {"medkit", "gaming", "+M5 6.5h14a2.5 2.5 0 0 1 2.5 2.5v10a2.5 2.5 0 0 1 -2.5 2.5h-14a2.5 2.5 0 0 1 -2.5 -2.5v-10a2.5 2.5 0 0 1 2.5 -2.5z | +M9.5 2.5h5a1.5 1.5 0 0 1 1.5 1.5v2.5a1.5 1.5 0 0 1 -1.5 1.5h-5a1.5 1.5 0 0 1 -1.5 -1.5v-2.5a1.5 1.5 0 0 1 1.5 -1.5z | -M10.3 4.3h3.4a0.5 0.5 0 0 1 0.5 0.5v1.2a0.5 0.5 0 0 1 -0.5 0.5h-3.4a0.5 0.5 0 0 1 -0.5 -0.5v-1.2a0.5 0.5 0 0 1 0.5 -0.5z | -M10.6 10h2.8v8h-2.8z | -M8 12.6h8v2.8h-8z"},
        {"alien", "gaming", "+M6 2.5h2.2v2.6h-2.2z | +M15.8 2.5h2.2v2.6h-2.2z | +M4 5h16v9.2h-16z | +M1.8 8h2.3v6.2h-2.3z | +M19.9 8h2.3v6.2h-2.3z | +M5 14h3.2v3.2h-3.2z | +M15.8 14h3.2v3.2h-3.2z | +M8.2 17.1h3v2.4h-3z | +M12.8 17.1h3v2.4h-3z | -M7.4 8h2.6v2.6h-2.6z | -M14 8h2.6v2.6h-2.6z"},
        {"ghost", "gaming", "+M4 21V10a8 8 0 0 1 16 0v11c-1.3 1.4-2.7 1.4-4 0-1.3 1.4-2.7 1.4-4 0-1.3 1.4-2.7 1.4-4 0-1.3 1.4-2.7 1.4-4 0z | -M7.5 9.5A1.5 2 0 1 0 10.5 9.5A1.5 2 0 1 0 7.5 9.5z | -M13.5 9.5A1.5 2 0 1 0 16.5 9.5A1.5 2 0 1 0 13.5 9.5z | -M10.3 14.6A1.7 2.2 0 1 0 13.7 14.6A1.7 2.2 0 1 0 10.3 14.6z"},
        {"paddles", "gaming", "+M2 5h2.8v9h-2.8z | +M19.2 10h2.8v9h-2.8z | +M13.5 8.5h3v3h-3z | +M11.5 2h1v2.4h-1z | +M11.5 6.6h1v2.4h-1z | +M11.5 11.2h1v2.4h-1z | +M11.5 15.8h1v2.4h-1z | +M11.5 20.4h1v2.4h-1z"},
        {"blocks", "gaming", "+M2.4 5h4.6a1 1 0 0 1 1 1v4.6a1 1 0 0 1 -1 1h-4.6a1 1 0 0 1 -1 -1v-4.6a1 1 0 0 1 1 -1z | +M9.7 5h4.6a1 1 0 0 1 1 1v4.6a1 1 0 0 1 -1 1h-4.6a1 1 0 0 1 -1 -1v-4.6a1 1 0 0 1 1 -1z | +M17 5h4.6a1 1 0 0 1 1 1v4.6a1 1 0 0 1 -1 1h-4.6a1 1 0 0 1 -1 -1v-4.6a1 1 0 0 1 1 -1z | +M9.7 12.3h4.6a1 1 0 0 1 1 1v4.6a1 1 0 0 1 -1 1h-4.6a1 1 0 0 1 -1 -1v-4.6a1 1 0 0 1 1 -1z"},
        {"dice", "gaming", "+M7 3h10a4 4 0 0 1 4 4v10a4 4 0 0 1 -4 4h-10a4 4 0 0 1 -4 -4v-10a4 4 0 0 1 4 -4z | -M6.3 8A1.7 1.7 0 1 0 9.7 8A1.7 1.7 0 1 0 6.3 8z | -M14.3 8A1.7 1.7 0 1 0 17.7 8A1.7 1.7 0 1 0 14.3 8z | -M10.3 12A1.7 1.7 0 1 0 13.7 12A1.7 1.7 0 1 0 10.3 12z | -M6.3 16A1.7 1.7 0 1 0 9.7 16A1.7 1.7 0 1 0 6.3 16z | -M14.3 16A1.7 1.7 0 1 0 17.7 16A1.7 1.7 0 1 0 14.3 16z"},
        {"d20", "gaming", "+M12 1.4L21.18 6.7L21.18 17.3L12 22.6L2.82 17.3L2.82 6.7z | -M12 5.6L17.6 15.2L6.4 15.2z | +M12 7.6L15.9 14.2L8.1 14.2z | -M12.5 6L12.5 1.2L11.5 1.2L11.5 6z | -M17.29 15.63L21.1 17.83L21.6 16.97L17.79 14.77z | -M6.21 14.77L2.4 16.97L2.9 17.83L6.71 15.63z | -M11.5 15.2L11.5 22.8L12.5 22.8L12.5 15.2z | -M15.11 10.78L21.6 7.03L21.1 6.17L14.61 9.92z | -M9.39 9.92L2.9 6.17L2.4 7.03L8.89 10.78z"},
        {"mushroom", "gaming", "+M1.5 13.5A10.5 10.5 0 0 1 22.5 13.5z | +M10.5 13h3a3 3 0 0 1 3 3v3a3 3 0 0 1 -3 3h-3a3 3 0 0 1 -3 -3v-3a3 3 0 0 1 3 -3z | -M9.7 7.3A2.3 2.3 0 1 0 14.3 7.3A2.3 2.3 0 1 0 9.7 7.3z | -M4.7 10.6A1.5 1.5 0 1 0 7.7 10.6A1.5 1.5 0 1 0 4.7 10.6z | -M16.3 10.6A1.5 1.5 0 1 0 19.3 10.6A1.5 1.5 0 1 0 16.3 10.6z"},
        {"kart", "gaming", "+M1.5 16v-3l3-2.5h5l1.5-3h4l1.5 3 4.5 1.5 1.5 4z | +M1.5 7.2h4v1.6h-4z | +M2.8 8.5h1.3v2.5h-1.3z | +M3.1 17A3.4 3.4 0 1 0 9.9 17A3.4 3.4 0 1 0 3.1 17z | +M14.1 17A3.4 3.4 0 1 0 20.9 17A3.4 3.4 0 1 0 14.1 17z | -M5.2 17A1.3 1.3 0 1 0 7.8 17A1.3 1.3 0 1 0 5.2 17z | -M16.2 17A1.3 1.3 0 1 0 18.8 17A1.3 1.3 0 1 0 16.2 17z | +M10.5 4.6A2.5 2.5 0 1 0 15.5 4.6A2.5 2.5 0 1 0 10.5 4.6z"},
        {"raceflag", "gaming", "+M3 2h2.2v20h-2.2z | +M5 3h16.5v1h-16.5z | +M5 13.5h16.5v1h-16.5z | +M20.5 3h1v11.5h-1z | +M5 3.5h4.05v3.55h-4.05z | +M5 10.5h4.05v3.55h-4.05z | +M9 7h4.05v3.55h-4.05z | +M13 3.5h4.05v3.55h-4.05z | +M13 10.5h4.05v3.55h-4.05z | +M17 7h4.05v3.55h-4.05z"},
        {"sword", "gaming", "+M12 1l2.2 3v11h-4.4V4z | +M7.5 15h9a1 1 0 0 1 1 1v0.2a1 1 0 0 1 -1 1h-9a1 1 0 0 1 -1 -1v-0.2a1 1 0 0 1 1 -1z | +M10.9 17.2h2.2v3.6h-2.2z | +M10.4 21.7A1.6 1.6 0 1 0 13.6 21.7A1.6 1.6 0 1 0 10.4 21.7z"},
        {"shield", "gaming", "+M12 1.5l8.5 3v7c0 5-3.5 8.5-8.5 11-5-2.5-8.5-6-8.5-11v-7z | -M12 5.2l5 1.8v4.5c0 3-1.9 5.3-5 7.1z"},
        {"bow", "gaming", "+M6 2a10 10 0 0 1 0 20z | -M7.2 4.7a7.4 7.4 0 0 1 0 14.6z | +M1.5 11.3h18v1.4h-18z | +M18 8.4L23 12L18 15.6z"},
        {"wand", "gaming", "+M2.2 20.2L3.8 21.8L14.3 11.3L12.7 9.7z | +M17 1L18.47 4.98L22.71 5.15L19.38 7.77L20.53 11.85L17 9.5L13.47 11.85L14.62 7.77L11.29 5.15L15.53 4.98z | +M6.5 3.2L7.21 5.29L9.3 6L7.21 6.71L6.5 8.8L5.79 6.71L3.7 6L5.79 5.29z | +M19.5 15.2L20.21 17.29L22.3 18L20.21 18.71L19.5 20.8L18.79 18.71L16.7 18L18.79 17.29z"},
        {"potion", "gaming", "+M9.3 1.5h5.4a0.8 0.8 0 0 1 0.8 0.8v0.6a0.8 0.8 0 0 1 -0.8 0.8h-5.4a0.8 0.8 0 0 1 -0.8 -0.8v-0.6a0.8 0.8 0 0 1 0.8 -0.8z | +M9.8 3h4.4v5.5h-4.4z | +M4.4 15A7.6 7.6 0 1 0 19.6 15A7.6 7.6 0 1 0 4.4 15z | -M5.6 13.5h12.8l-.3-1.4H5.9z | -M8.3 16.6A1.3 1.3 0 1 0 10.9 16.6A1.3 1.3 0 1 0 8.3 16.6z | -M12.7 18.2A0.9 0.9 0 1 0 14.5 18.2A0.9 0.9 0 1 0 12.7 18.2z"},
        {"key", "gaming", "+M2 8A6 6 0 1 0 14 8A6 6 0 1 0 2 8z | -M4.8 7A2.2 2.2 0 1 0 9.2 7A2.2 2.2 0 1 0 4.8 7z | +M11.3 9.7l1.8-1.8L22 16.8V22h-4.5v-2.5H15V17h-2.5z"},
        {"chest", "gaming", "+M3 10.6V8a5 5 0 0 1 5-5h8a5 5 0 0 1 5 5v2.6z | +M4 11.8h16a1 1 0 0 1 1 1v7.7a1 1 0 0 1 -1 1h-16a1 1 0 0 1 -1 -1v-7.7a1 1 0 0 1 1 -1z | +M10.2 9.5h3.6v3.5h-3.6z | -M10.6 15.3A1.4 1.4 0 1 0 13.4 15.3A1.4 1.4 0 1 0 10.6 15.3z | -M11.5 15.5h1v2.8h-1z"},
        {"castle", "gaming", "+M4 10h16v12h-16z | +M4 6.5h3.4v4h-3.4z | +M10.3 6.5h3.4v4h-3.4z | +M16.6 6.5h3.4v4h-3.4z | -M9.8 22v-4.8a2.2 2.2 0 0 1 4.4 0V22z | +M11.5 1h1v5.6h-1z | +M12.5 1L16.4 2.4L12.5 3.8z"},
        {"slime", "gaming", "+M2.5 21.5v-3.5a9.5 9.5 0 0 1 19 0v3.5z | -M7.5 15.5A1.3 1.9 0 1 0 10.1 15.5A1.3 1.9 0 1 0 7.5 15.5z | -M13.9 15.5A1.3 1.9 0 1 0 16.5 15.5A1.3 1.9 0 1 0 13.9 15.5z | -M5.97 12.06A1.5 0.8 -35 1 0 8.43 10.34A1.5 0.8 -35 1 0 5.97 12.06z"},
        {"skull", "gaming", "+M12 2a9 9 0 0 0-9 9c0 3 1.4 5.4 3.5 6.8V21a1 1 0 0 0 1 1h9a1 1 0 0 0 1-1v-3.2C19.6 16.4 21 14 21 11a9 9 0 0 0-9-9z | -M6.1 11.5A2.4 2.4 0 1 0 10.9 11.5A2.4 2.4 0 1 0 6.1 11.5z | -M13.1 11.5A2.4 2.4 0 1 0 17.9 11.5A2.4 2.4 0 1 0 13.1 11.5z | -M12 14.3l1.3 2.3h-2.6z | -M9.3 19.2h0.9v2.8h-0.9z | -M11.55 19.2h0.9v2.8h-0.9z | -M13.8 19.2h0.9v2.8h-0.9z"},
        {"bomb", "gaming", "+M2.3 14A8.2 8.2 0 1 0 18.7 14A8.2 8.2 0 1 0 2.3 14z | +M14.2 6.2L16.4 4L19.8 7.4L17.6 9.6z | +M20.6 0.3L21.38 2.62L23.7 3.4L21.38 4.18L20.6 6.5L19.82 4.18L17.5 3.4L19.82 2.62z | -M5.6 11.2A1.7 1.7 0 1 0 9 11.2A1.7 1.7 0 1 0 5.6 11.2z"},
        {"crosshair", "gaming", "+M3.4 12A8.6 8.6 0 1 0 20.6 12A8.6 8.6 0 1 0 3.4 12z | -M5.6 12A6.4 6.4 0 1 0 18.4 12A6.4 6.4 0 1 0 5.6 12z | +M11 1h2v6.5h-2z | +M11 16.5h2v6.5h-2z | +M1 11h6.5v2h-6.5z | +M16.5 11h6.5v2h-6.5z | +M10.3 12A1.7 1.7 0 1 0 13.7 12A1.7 1.7 0 1 0 10.3 12z"},
        {"helmet", "gaming", "+M2.7 10.5A9.3 9.3 0 1 0 21.3 10.5A9.3 9.3 0 1 0 2.7 10.5z | +M6.2 18.3h11.6a1.2 1.2 0 0 1 1.2 1.2v1.3a1.2 1.2 0 0 1 -1.2 1.2h-11.6a1.2 1.2 0 0 1 -1.2 -1.2v-1.3a1.2 1.2 0 0 1 1.2 -1.2z | -M9.4 6.6h5.2a3.6 3.6 0 0 1 3.6 3.6v0.4a3.6 3.6 0 0 1 -3.6 3.6h-5.2a3.6 3.6 0 0 1 -3.6 -3.6v-0.4a3.6 3.6 0 0 1 3.6 -3.6z | +M8.2 8.2h2.4a0.6 0.6 0 0 1 0.6 0.6v0.1a0.6 0.6 0 0 1 -0.6 0.6h-2.4a0.6 0.6 0 0 1 -0.6 -0.6v-0.1a0.6 0.6 0 0 1 0.6 -0.6z"},
        {"saucer", "gaming", "+M6.5 11a5.5 5.5 0 0 1 11 0z | +M1.5 13A10.5 3.6 0 1 0 22.5 13A10.5 3.6 0 1 0 1.5 13z | -M5.3 13A1 1 0 1 0 7.3 13A1 1 0 1 0 5.3 13z | -M11 14A1 1 0 1 0 13 14A1 1 0 1 0 11 14z | -M16.7 13A1 1 0 1 0 18.7 13A1 1 0 1 0 16.7 13z | +M9.5 18L14.5 18L17 23L7 23z"},
        {"pickaxe", "gaming", "+M3.8 22.4L1.8 20.4L11.6 10.6L13.6 12.6z | +M3.5 9.5C8 3 17 1.5 22.5 12.5c-4.5-5-8-6-10.5-4.8L9.8 9.9C7.5 9 5.5 9 3.5 9.5z"},
        {"hourglass", "gaming", "+M5.3 2h13.4a0.8 0.8 0 0 1 0.8 0.8v0.8a0.8 0.8 0 0 1 -0.8 0.8h-13.4a0.8 0.8 0 0 1 -0.8 -0.8v-0.8a0.8 0.8 0 0 1 0.8 -0.8z | +M5.3 19.6h13.4a0.8 0.8 0 0 1 0.8 0.8v0.8a0.8 0.8 0 0 1 -0.8 0.8h-13.4a0.8 0.8 0 0 1 -0.8 -0.8v-0.8a0.8 0.8 0 0 1 0.8 -0.8z | +M6.5 4.4L17.5 4.4L13 12L17.5 19.6L6.5 19.6L11 12z | -M8.8 5.6L15.2 5.6L13.6 8.3L10.4 8.3z"},
    };

    /**
     * The emoji, in groups: the group's name, then its emoji with a space between them. More than any one device
     * has: groups() leaves out those the device's own emoji font lacks (an old TV offers fewer).
     */
    private static final String[][] EMOJI = {
        {"Gaming",
                "\uD83C\uDFAE \uD83D\uDD79\uFE0F \uD83D\uDC7E \uD83C\uDFB2 \uD83C\uDFAF \uD83C\uDFC6 \uD83E\uDD47 \uD83C\uDFB0 " +
                "\uD83E\uDDE9 \u265F\uFE0F \uD83C\uDCCF \uD83C\uDC04 \uD83C\uDFB4 \uD83C\uDFB3 \uD83C\uDFC1 \uD83D\uDEA9 " +
                "\uD83C\uDFCE\uFE0F \uD83D\uDE80 \uD83D\uDEF8 \uD83E\uDD16 \uD83D\uDC7B \uD83D\uDC80 \uD83D\uDC09 \uD83E\uDDD9 " +
                "\uD83E\uDDDD \uD83E\uDDDB \uD83E\uDDDF \uD83E\uDD77 \uD83E\uDDB8 \uD83E\uDDB9 \uD83C\uDFF9 \uD83D\uDDE1\uFE0F " +
                "\u2694\uFE0F \uD83D\uDEE1\uFE0F \uD83E\uDE84 \uD83D\uDD2E \uD83D\uDC8E \uD83E\uDE99 \uD83D\uDC51 \uD83D\uDDDD\uFE0F " +
                "\uD83E\uDDEA \uD83D\uDCA3 \uD83E\uDDE8 \uD83D\uDCA5 \u26A1 \uD83D\uDD25 \u2744\uFE0F \uD83C\uDF1F " +
                "\u2764\uFE0F \uD83D\uDCAF \uD83C\uDFF0 \uD83D\uDDFA\uFE0F \uD83E\uDDED \u26CF\uFE0F \uD83E\uDE93 \uD83D\uDD2B " +
                "\uD83C\uDFA3 \uD83C\uDFF4\u200D\u2620\uFE0F"},
        {"Faces",
                "\uD83D\uDE00 \uD83D\uDE03 \uD83D\uDE04 \uD83D\uDE01 \uD83D\uDE06 \uD83D\uDE05 \uD83D\uDE02 \uD83E\uDD23 " +
                "\uD83D\uDE0A \uD83D\uDE07 \uD83D\uDE42 \uD83D\uDE43 \uD83D\uDE09 \uD83D\uDE0C \uD83D\uDE0D \uD83E\uDD70 " +
                "\uD83D\uDE18 \uD83D\uDE0B \uD83D\uDE1B \uD83D\uDE1C \uD83E\uDD2A \uD83D\uDE1D \uD83E\uDD11 \uD83E\uDD17 " +
                "\uD83E\uDD2D \uD83E\uDD2B \uD83E\uDD14 \uD83E\uDD28 \uD83D\uDE10 \uD83D\uDE11 \uD83D\uDE36 \uD83D\uDE0F " +
                "\uD83D\uDE12 \uD83D\uDE44 \uD83D\uDE2C \uD83D\uDE34 \uD83E\uDD24 \uD83D\uDE37 \uD83E\uDD12 \uD83E\uDD15 " +
                "\uD83E\uDD22 \uD83E\uDD27 \uD83E\uDD75 \uD83E\uDD76 \uD83D\uDE35 \uD83E\uDD2F \uD83E\uDD20 \uD83E\uDD73 " +
                "\uD83D\uDE0E \uD83E\uDD13 \uD83E\uDDD0 \uD83D\uDE15 \uD83D\uDE1F \uD83D\uDE2E \uD83D\uDE32 \uD83D\uDE33 " +
                "\uD83E\uDD7A \uD83D\uDE22 \uD83D\uDE2D \uD83D\uDE31 \uD83D\uDE24 \uD83D\uDE21 \uD83E\uDD2C \uD83D\uDE08 " +
                "\uD83D\uDC7F \uD83D\uDC7D \uD83E\uDD21 \uD83D\uDC79 \uD83D\uDC7A \uD83D\uDCA9 \uD83D\uDE3A \uD83D\uDE38 " +
                "\uD83D\uDE39 \uD83D\uDE3B \uD83D\uDE3C \uD83D\uDE40"},
        {"People",
                "\uD83D\uDC4B \u270B \uD83D\uDD96 \uD83D\uDC4C \u270C\uFE0F \uD83E\uDD1E \uD83E\uDD1F \uD83E\uDD18 " +
                "\uD83E\uDD19 \uD83D\uDC4D \uD83D\uDC4E \u270A \uD83D\uDC4A \uD83D\uDC4F \uD83D\uDE4C \uD83D\uDE4F " +
                "\uD83D\uDCAA \uD83D\uDC40 \uD83E\uDDE0 \uD83D\uDC76 \uD83E\uDDD2 \uD83E\uDDD1 \uD83E\uDDD3 \uD83D\uDC78 " +
                "\uD83E\uDD34 \uD83D\uDC6E \uD83D\uDD75\uFE0F \uD83D\uDC77 \uD83D\uDC82 \uD83E\uDDD1\u200D\uD83D\uDE80 \uD83E\uDDD1\u200D\uD83C\uDFA4 \uD83E\uDDD1\u200D\uD83C\uDF73 " +
                "\uD83E\uDDD1\u200D\uD83D\uDD27 \uD83E\uDDD1\u200D\uD83C\uDFA8 \uD83E\uDDD1\u200D\uD83D\uDCBB \uD83E\uDDDC \uD83E\uDDDA \uD83E\uDDDE \uD83C\uDF85 \uD83E\uDD36 " +
                "\uD83D\uDC83 \uD83D\uDD7A \uD83C\uDFC4 \uD83D\uDEB4 \uD83C\uDFCB\uFE0F \uD83E\uDD38 \uD83E\uDDD7 \uD83E\uDDD8"},
        {"Animals",
                "\uD83D\uDC36 \uD83D\uDC31 \uD83D\uDC2D \uD83D\uDC39 \uD83D\uDC30 \uD83E\uDD8A \uD83D\uDC3B \uD83D\uDC3C " +
                "\uD83D\uDC28 \uD83D\uDC2F \uD83E\uDD81 \uD83D\uDC2E \uD83D\uDC37 \uD83D\uDC38 \uD83D\uDC35 \uD83D\uDE48 " +
                "\uD83D\uDE49 \uD83D\uDE4A \uD83D\uDC14 \uD83D\uDC27 \uD83D\uDC26 \uD83D\uDC24 \uD83E\uDD86 \uD83E\uDD85 " +
                "\uD83E\uDD89 \uD83E\uDD87 \uD83D\uDC3A \uD83D\uDC17 \uD83D\uDC34 \uD83E\uDD84 \uD83D\uDC1D \uD83D\uDC1B " +
                "\uD83E\uDD8B \uD83D\uDC0C \uD83D\uDC1E \uD83D\uDC1C \uD83D\uDD77\uFE0F \uD83E\uDD82 \uD83D\uDC22 \uD83D\uDC0D " +
                "\uD83E\uDD8E \uD83E\uDD96 \uD83E\uDD95 \uD83D\uDC19 \uD83E\uDD91 \uD83E\uDD90 \uD83E\uDD80 \uD83D\uDC21 " +
                "\uD83D\uDC20 \uD83D\uDC1F \uD83D\uDC2C \uD83D\uDC33 \uD83E\uDD88 \uD83D\uDC0A \uD83D\uDC05 \uD83D\uDC06 " +
                "\uD83E\uDD93 \uD83E\uDD8D \uD83D\uDC18 \uD83E\uDD8F \uD83D\uDC2A \uD83E\uDD92 \uD83E\uDD98 \uD83D\uDC04 " +
                "\uD83D\uDC0E \uD83D\uDC16 \uD83D\uDC11 \uD83D\uDC10 \uD83E\uDD8C \uD83D\uDC15 \uD83D\uDC29 \uD83D\uDC08 " +
                "\uD83D\uDC13 \uD83E\uDD83 \uD83E\uDD9A \uD83E\uDD9C \uD83E\uDDA2 \uD83D\uDD4A\uFE0F \uD83D\uDC07 \uD83E\uDD9D " +
                "\uD83D\uDC3F\uFE0F \uD83E\uDD94 \uD83D\uDC32"},
        {"Nature",
                "\uD83C\uDF35 \uD83C\uDF84 \uD83C\uDF32 \uD83C\uDF33 \uD83C\uDF34 \uD83C\uDF31 \uD83C\uDF3F \u2618\uFE0F " +
                "\uD83C\uDF40 \uD83C\uDF41 \uD83C\uDF42 \uD83C\uDF43 \uD83C\uDF44 \uD83C\uDF37 \uD83C\uDF39 \uD83C\uDF3A " +
                "\uD83C\uDF38 \uD83C\uDF3C \uD83C\uDF3B \uD83C\uDF1E \uD83C\uDF1D \uD83C\uDF1B \uD83C\uDF1A \uD83C\uDF15 " +
                "\uD83C\uDF19 \u2B50 \u2728 \u2604\uFE0F \uD83C\uDF08 \u2600\uFE0F \u26C5 \u2601\uFE0F " +
                "\uD83C\uDF27\uFE0F \u26C8\uFE0F \uD83C\uDF2A\uFE0F \u2603\uFE0F \u26C4 \uD83C\uDF0A \uD83D\uDCA7 \uD83C\uDF0D " +
                "\uD83C\uDF0E \uD83C\uDF0F \uD83E\uDE90 \uD83C\uDF0B \uD83C\uDFD4\uFE0F \uD83C\uDFDD\uFE0F"},
        {"Food",
                "\uD83C\uDF4F \uD83C\uDF4E \uD83C\uDF50 \uD83C\uDF4A \uD83C\uDF4B \uD83C\uDF4C \uD83C\uDF49 \uD83C\uDF47 " +
                "\uD83C\uDF53 \uD83C\uDF52 \uD83C\uDF51 \uD83E\uDD6D \uD83C\uDF4D \uD83E\uDD65 \uD83E\uDD5D \uD83C\uDF45 " +
                "\uD83C\uDF46 \uD83E\uDD51 \uD83E\uDD66 \uD83C\uDF3D \uD83C\uDF36\uFE0F \uD83E\uDD55 \uD83E\uDD54 \uD83C\uDF5E " +
                "\uD83E\uDD50 \uD83E\uDD68 \uD83E\uDDC0 \uD83E\uDD5A \uD83C\uDF73 \uD83E\uDD5E \uD83E\uDD53 \uD83C\uDF57 " +
                "\uD83C\uDF56 \uD83C\uDF2D \uD83C\uDF54 \uD83C\uDF5F \uD83C\uDF55 \uD83E\uDD6A \uD83C\uDF2E \uD83C\uDF2F " +
                "\uD83C\uDF5D \uD83C\uDF5C \uD83C\uDF63 \uD83C\uDF71 \uD83C\uDF59 \uD83C\uDF64 \uD83C\uDF66 \uD83C\uDF69 " +
                "\uD83C\uDF6A \uD83C\uDF82 \uD83C\uDF70 \uD83E\uDDC1 \uD83C\uDF6B \uD83C\uDF6C \uD83C\uDF6D \uD83C\uDF7F " +
                "\u2615 \uD83E\uDD64 \uD83E\uDDC3 \uD83E\uDDCB"},
        {"Sport & music",
                "\u26BD \uD83C\uDFC0 \uD83C\uDFC8 \u26BE \uD83E\uDD4E \uD83C\uDFBE \uD83C\uDFD0 \uD83C\uDFC9 " +
                "\uD83E\uDD4F \uD83C\uDFB1 \uD83C\uDFD3 \uD83C\uDFF8 \uD83C\uDFD2 \uD83C\uDFD1 \uD83E\uDD4D \uD83C\uDFCF " +
                "\u26F3 \uD83E\uDD4A \uD83E\uDD4B \uD83D\uDEF9 \u26F8\uFE0F \uD83C\uDFBF \uD83C\uDFC2 \uD83E\uDD48 " +
                "\uD83E\uDD49 \uD83C\uDFC5 \uD83C\uDFAA \uD83C\uDFAD \uD83C\uDFA8 \uD83C\uDFAC \uD83C\uDFA4 \uD83C\uDFA7 " +
                "\uD83C\uDFBC \uD83C\uDFB5 \uD83C\uDFB9 \uD83E\uDD41 \uD83C\uDFB7 \uD83C\uDFBA \uD83C\uDFB8 \uD83C\uDFBB " +
                "\uD83D\uDCEF \uD83E\uDE80 \uD83E\uDE81"},
        {"Places",
                "\uD83D\uDE97 \uD83D\uDE95 \uD83D\uDE99 \uD83D\uDE8C \uD83D\uDE93 \uD83D\uDE91 \uD83D\uDE92 \uD83D\uDE9A " +
                "\uD83D\uDE9C \uD83D\uDEF5 \uD83C\uDFCD\uFE0F \uD83D\uDEB2 \uD83D\uDEF4 \uD83D\uDE82 \uD83D\uDE86 \uD83D\uDE87 " +
                "\u2708\uFE0F \uD83D\uDEE9\uFE0F \uD83D\uDE81 \u26F5 \uD83D\uDEA4 \uD83D\uDEF3\uFE0F \u2693 \uD83D\uDDFD " +
                "\uD83D\uDDFC \uD83C\uDFEF \uD83C\uDFA1 \uD83C\uDFA2 \uD83C\uDFA0 \u26FA \uD83D\uDDFB \uD83C\uDFD9\uFE0F " +
                "\uD83C\uDF03 \uD83C\uDF09 \uD83C\uDF86 \uD83C\uDF87 \uD83C\uDFE0 \uD83C\uDFDF"},
        {"Things",
                "\uD83E\uDDE1 \uD83D\uDC9B \uD83D\uDC9A \uD83D\uDC99 \uD83D\uDC9C \uD83D\uDDA4 \uD83E\uDD0D \uD83E\uDD0E " +
                "\uD83D\uDC94 \uD83D\uDCAB \uD83D\uDCA2 \uD83D\uDCA4 \uD83E\uDDFF \uD83D\uDCA1 \uD83D\uDD26 \uD83D\uDD11 " +
                "\uD83D\uDD12 \uD83C\uDF81 \uD83C\uDF88 \uD83C\uDF89 \uD83C\uDF8A \uD83C\uDF83 \uD83D\uDC53 \uD83D\uDD76\uFE0F " +
                "\uD83C\uDFA9 \uD83E\uDDE2 \uD83D\uDC5F \uD83C\uDF92 \uD83D\uDCF7 \uD83D\uDCBB \uD83D\uDCF1 \u231A " +
                "\uD83D\uDCBE \uD83D\uDCBF \uD83D\uDCFA \uD83D\uDCFB \uD83D\uDD2D \uD83D\uDD2C \uD83E\uDDF2 \u2699\uFE0F " +
                "\u2622\uFE0F \u2623\uFE0F \u267B\uFE0F \u262E\uFE0F \u262F\uFE0F \u267E\uFE0F \u269B\uFE0F \uD83D\uDD14 " +
                "\uD83D\uDCCC \u270F\uFE0F \uD83D\uDCDA \uD83D\uDCB0"},
    };

    /** A group of choices under one tab of the chooser. */
    static final class Group {
        final String name;
        final List<String> choices = new ArrayList<>();
        Group(String name) { this.name = name; }
    }

    /**
     * The groups in the chooser's order: Pictures (the letter and the general drawings), Gaming (its drawings, then
     * its emoji), then the emoji groups. Asked once by the chooser (it asks the device's font about each emoji).
     */
    static List<Group> groups() {
        List<Group> out = new ArrayList<>();
        Group pictures = new Group("Pictures"), gaming = new Group("Gaming");
        pictures.choices.add(INITIAL);
        for (String[] d : DRAWN) ("gaming".equals(d[1]) ? gaming : pictures).choices.add(d[0]);
        out.add(pictures);
        out.add(gaming);
        Paint p = new Paint();
        for (String[] e : EMOJI) {
            Group g = e[0].equals(gaming.name) ? gaming : new Group(e[0]);
            for (String one : e[1].split(" ")) if (has(p, one)) g.choices.add(one);
            if (g != gaming && !g.choices.isEmpty()) out.add(g);
        }
        return out;
    }

    /** Whether this device can draw an emoji (one that needs U+FE0F to be a picture: with it, or as it is without). */
    private static boolean has(Paint p, String emoji) {
        if (p.hasGlyph(emoji)) return true;
        return emoji.length() > 1 && emoji.endsWith("\uFE0F") && emoji.indexOf('\u200D') < 0 && p.hasGlyph(emoji.substring(0, emoji.length() - 1));
    }

    private static final class Layer { boolean cut; Path path; }

    private static final java.util.Map<String, Layer[]> PARSED = new java.util.HashMap<>();

    /** A drawing's layers, parsed once; null when pick is no drawing (the initial, an emoji). */
    private static synchronized Layer[] layers(String pick) {
        Layer[] got = PARSED.get(pick);
        if (got != null) return got;
        for (String[] d : DRAWN) {
            if (!d[0].equals(pick)) continue;
            String[] parts = d[2].split(" \\| ");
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
