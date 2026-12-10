package com.yosemite.arcade;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

/**
 * How much a TV cuts off its picture's edges (overscan): coloured bands, BAND real pixels each, from every edge
 * inward, and a key in the middle. A photo of the TV shows the outermost band still seen on each side, so the
 * TV-safe area (Look.SAFE_X, SAFE_Y) can be what this TV needs. Debug mode only (HomeActivity's --ez edges hook);
 * Back closes it.
 */
public class EdgeRulerActivity extends TvActivity {
    /** Band width in real pixels, and the colours from the edge inward. */
    static final int BAND = 8;
    static final int[] COLOURS = {0xFFFF2020, 0xFFFF9000, 0xFFFFF000, 0xFF20E020, 0xFF00E0FF, 0xFF3050FF, 0xFFB040FF,
            0xFFFF40C0, 0xFFFFFFFF, 0xFF909090, 0xFFFF2020, 0xFFFF9000, 0xFFFFF000, 0xFF20E020};
    static final String[] NAMES = {"red", "orange", "yellow", "green", "cyan", "blue", "purple", "pink", "white", "grey",
            "red again", "orange again", "yellow again", "green again"};

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        View v = new Ruler(this);
        v.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        setContentView(v);
    }

    private static final class Ruler extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Ruler(Context c) { super(c); }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            c.drawColor(0xFF000000);
            p.setStyle(Paint.Style.FILL);
            for (int i = 0; i < COLOURS.length; i++) {
                int d = i * BAND;
                p.setColor(COLOURS[i]);
                c.drawRect(d, d, w - d, d + BAND, p);           // top
                c.drawRect(d, h - d - BAND, w - d, h - d, p);   // bottom
                c.drawRect(d, d, d + BAND, h - d, p);           // left
                c.drawRect(w - d - BAND, d, w - d, h - d, p);   // right
            }
            int inner = COLOURS.length * BAND;
            p.setColor(0xFF000000);
            c.drawRect(inner, inner, w - inner, h - inner, p);
            // the key: which band is how far in
            p.setTextSize(h / 36f);
            float y = h * 0.2f, line = h / 26f, x = w * 0.32f;
            p.setColor(0xFFFFFFFF);
            c.drawText("Screen " + w + " x " + h + " pixels. Each band is " + BAND + " pixels, from the edge inward:", x, y, p);
            for (int i = 0; i < COLOURS.length; i++) {
                y += line;
                p.setColor(COLOURS[i]);
                c.drawRect(x, y - line * 0.6f, x + line, y, p);
                p.setColor(0xFFFFFFFF);
                c.drawText(NAMES[i] + "  " + (i * BAND) + " to " + ((i + 1) * BAND), x + line * 1.5f, y, p);
            }
        }
    }
}
