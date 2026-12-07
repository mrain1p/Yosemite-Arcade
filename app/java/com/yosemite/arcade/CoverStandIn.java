package com.yosemite.arcade;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.widget.ImageView;

/**
 * The one stand-in for a game's cover, wherever a cover is shown: when RomM has no picture for the game, and when its
 * picture can't be loaded. The boards' own stand-in (BrowseUi.grad: hsl(h 55% 42%) to hsl(h+30 60% 22%), the hue from
 * the game's name), the name at the bottom left (white, bold, up to three lines) and the console's short name small
 * above it in muted text. It draws itself to its view's size, so it is the same at every spot, scaled to the tile:
 * the type follows the tile's width (22 / 17 design px on a 194 px cover), never under 17. Covers.into and Covers.same
 * put it in; while a picture loads the spot keeps its own background, so a slow cover never flashes this first.
 */
final class CoverStandIn extends Drawable {
    private final float k;
    private final String name, console;
    private final GradientDrawable back;
    private final TextPaint namePaint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private final TextPaint consolePaint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);

    // laid out for one size, again when the view's size changes ("Box's own shape" widens a tile)
    private int laidW = -1, laidH = -1;
    private StaticLayout nameLines;
    private CharSequence consoleLine;
    private float pad, gap;

    CoverStandIn(Context c, String name, String console) {
        k = Look.k(c);
        this.name = name == null ? "" : name.trim();
        this.console = console == null ? "" : console.trim();
        back = BrowseUi.grad(BrowseUi.nameHue(this.name), 0); // the view clips the corners
        namePaint.setColor(Look.TEXT);
        namePaint.setTypeface(Look.font(700));
        consolePaint.setColor(Look.MUTED);
        consolePaint.setTypeface(Look.font(700));
        consolePaint.setLetterSpacing(.06f);
    }

    /** A game's stand-in into iv (its name, its console's short name). */
    static void show(ImageView iv, Library.Game g) {
        boolean known = g.platform != null && !g.platform.isEmpty();
        iv.setImageDrawable(new CoverStandIn(iv.getContext(), g.name, known ? BrowseUi.shortName(g.platform, g.platformName) : ""));
    }

    private void lay(int w, int h) {
        laidW = w;
        laidH = h;
        float dw = w / k; // the tile's width in design px
        float s = dw / 194f; // 1 on the usual cover
        float nameSize = Math.max(17, Math.min(40, 22 * s)), consoleSize = Math.max(17, Math.min(28, 17 * s));
        pad = Math.max(8, Math.min(26, 14 * s)) * k;
        gap = Math.max(2, 4 * s) * k;
        namePaint.setTextSize(nameSize * k);
        consolePaint.setTextSize(consoleSize * k);
        float shadow = Math.max(4, 8 * Math.min(s, 1.5f)) * k;
        namePaint.setShadowLayer(shadow, 0, 2 * k, 0xB3000000);
        consolePaint.setShadowLayer(shadow, 0, 2 * k, 0xB3000000);
        int textW = Math.max(1, Math.round(w - 2 * pad));
        float room = h - 2 * pad;
        float consoleH = console.isEmpty() ? 0 : consolePaint.getFontSpacing() + gap;
        float lineH = namePaint.getFontSpacing();
        int lines = (int) Math.floor((room - consoleH) / lineH);
        if (lines < 1 && consoleH > 0) { consoleH = 0; lines = (int) Math.floor(room / lineH); } // a tiny tile: the name only
        lines = Math.max(1, Math.min(3, lines));
        consoleLine = consoleH > 0 ? TextUtils.ellipsize(console, consolePaint, textW, TextUtils.TruncateAt.END) : null;
        nameLines = name.isEmpty() ? null : StaticLayout.Builder.obtain(name, 0, name.length(), namePaint, textW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setMaxLines(lines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build();
    }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        if (b.width() <= 0 || b.height() <= 0) return;
        back.setBounds(b);
        back.draw(c);
        if (b.width() != laidW || b.height() != laidH) lay(b.width(), b.height());
        float bottom = b.bottom - pad;
        if (nameLines != null) {
            float top = bottom - nameLines.getHeight();
            c.save();
            c.translate(b.left + pad, top);
            nameLines.draw(c);
            c.restore();
            bottom = top - gap;
        }
        if (consoleLine != null && consoleLine.length() > 0) {
            c.drawText(consoleLine, 0, consoleLine.length(), b.left + pad, bottom - consolePaint.descent(), consolePaint);
        }
    }

    @Override public void setAlpha(int a) {
        back.setAlpha(a);
        namePaint.setAlpha(a);
        consolePaint.setAlpha(a);
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter f) {
        back.setColorFilter(f);
        namePaint.setColorFilter(f);
        consolePaint.setColorFilter(f);
        invalidateSelf();
    }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
