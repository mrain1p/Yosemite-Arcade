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
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

/**
 * The one stand-in for a game's cover, wherever a cover is shown: when RomM has no picture for the game, and when its
 * picture can't be loaded. The boards' own stand-in (BrowseUi.grad: hsl(h 55% 42%) to hsl(h+30 60% 22%), the hue from
 * the game's name), the name at the bottom left (white, bold, up to three lines) and the console's short name small
 * above it in muted text. It draws itself to its view's size, so it is the same at every spot, scaled to the cover:
 * the type follows the size of an upright cover that fits the box (22 / 17 design px on a 194 x 272 cover), so a wide
 * box in a row of one height has the same type as an upright one; never under 17, and upright on a phone through
 * Look.text like every other text there. The words sit above the marks a cover carries at its foot (a completion bar,
 * "Can't play here yet", region flags, the heart, a person's avatar): whatever lies over the lower half of the box.
 * Covers.into and Covers.same put it in; while a picture loads the spot keeps its own background, so a slow cover
 * never flashes this first.
 */
final class CoverStandIn extends Drawable {
    private final Context c;
    private final float k;
    private final String name, console;
    private final GradientDrawable back;
    private final TextPaint namePaint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private final TextPaint consolePaint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);

    // laid out for one size and one foot of marks, again when either changes ("Box's own shape" widens a tile)
    private int laidW = -1, laidH = -1, laidFoot = -1;
    private StaticLayout nameLines;
    private CharSequence consoleLine;
    private float pad, gap, bottomPad;
    private boolean tagNow, laidTag; // the tile's own console tag shows (then the stand-in leaves its console line out)

    /** The marker on a cover's console tag ("PS1" in its top corner): a stand-in under it doesn't repeat the console. */
    static final Object CONSOLE_TAG = new Object();

    /** name: the game's; console: its console's short name ("PS1"), or "" when not known. */
    CoverStandIn(Context c, String name, String console) {
        this.c = c;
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

    /** A game's stand-in (its name, its console's short name). */
    static CoverStandIn of(Context c, Library.Game g) { return of(c, g.name, g.platform, g.platformName); }

    /** The stand-in for a game known by its name and console (slug and display name; either may be empty). */
    static CoverStandIn of(Context c, String name, String slug, String platformName) {
        boolean known = slug != null && !slug.isEmpty();
        return new CoverStandIn(c, name, known ? BrowseUi.shortName(slug, platformName == null ? "" : platformName) : "");
    }

    /** A game's stand-in into iv. */
    static void show(ImageView iv, Library.Game g) { iv.setImageDrawable(of(iv.getContext(), g)); }

    /**
     * The marks on a cover changed after it was drawn (the heart came or went): its stand-in, if it shows one, lays its
     * words out again. frame: the layer the marks are in, or the cover's own box.
     */
    static void marksChanged(View frame) {
        redraw(frame);
        if (frame.getParent() instanceof View) redraw((View) frame.getParent());
    }

    private static void redraw(View v) {
        if (!(v instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch instanceof ImageView && ((ImageView) ch).getDrawable() instanceof CoverStandIn) ch.invalidate();
        }
    }

    private void lay(int w, int h, int foot) {
        laidW = w;
        laidH = h;
        laidFoot = foot;
        laidTag = tagNow;
        // the size of an upright cover (5:7) that fits the box, in design px: 1 on the usual 194 x 272 cover
        float s = Math.min(w, h * 194f / 272f) / k / 194f;
        float nameSize = Look.text(c, Math.max(17, Math.min(40, 22 * s)));
        float consoleSize = Look.text(c, Math.max(17, Math.min(28, 17 * s)));
        pad = Math.max(8, Math.min(26, 14 * s)) * k;
        gap = Math.max(2, 4 * s) * k;
        bottomPad = foot > 0 ? Math.max(pad, foot + 6 * k) : pad; // 6 design px clear of the highest mark
        namePaint.setTextSize(nameSize * k);
        consolePaint.setTextSize(consoleSize * k);
        float shadow = Math.max(4, 8 * Math.min(s, 1.5f)) * k;
        namePaint.setShadowLayer(shadow, 0, 2 * k, 0xB3000000);
        consolePaint.setShadowLayer(shadow, 0, 2 * k, 0xB3000000);
        int textW = Math.max(1, Math.round(w - 2 * pad));
        float room = h - pad - bottomPad;
        float consoleH = console.isEmpty() || tagNow ? 0 : consolePaint.getFontSpacing() + gap;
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

    /**
     * How far up from the box's foot the marks over its lower half reach, in pixels (0: none). The marks are the views
     * beside the cover in its box, and those in a layer of marks there (a FrameLayout over the cover); anything starting
     * in the upper half (the corner tags, a focus ring the size of the box) leaves the words where they are.
     */
    private int foot(Rect b) {
        tagNow = false;
        Drawable.Callback cb = getCallback();
        if (!(cb instanceof View) || !(((View) cb).getParent() instanceof ViewGroup)) return 0;
        View art = (View) cb;
        ViewGroup box = (ViewGroup) art.getParent();
        int left = art.getLeft() + b.left, right = art.getLeft() + b.right;
        int top = art.getTop() + b.top, bottom = art.getTop() + b.bottom;
        float mid = (top + bottom) / 2f;
        int reach = 0;
        for (int i = 0; i < box.getChildCount(); i++) {
            View v = box.getChildAt(i);
            if (v == art || v.getVisibility() != View.VISIBLE) continue;
            if (v.getTag() == CONSOLE_TAG) { // the console's badge (a plate with its picture): one mark, not a layer
                tagNow = true;
                reach = Math.max(reach, reach(v, 0, 0, left, right, mid, bottom));
            } else if (v instanceof ViewGroup) {
                ViewGroup layer = (ViewGroup) v;
                for (int j = 0; j < layer.getChildCount(); j++) {
                    View m = layer.getChildAt(j);
                    if (m.getTag() == CONSOLE_TAG && m.getVisibility() == View.VISIBLE) tagNow = true;
                    reach = Math.max(reach, reach(m, v.getLeft(), v.getTop(), left, right, mid, bottom));
                }
            } else {
                reach = Math.max(reach, reach(v, 0, 0, left, right, mid, bottom));
            }
        }
        return reach;
    }

    private static int reach(View v, int dx, int dy, int left, int right, float mid, int bottom) {
        if (v.getVisibility() != View.VISIBLE || v.getHeight() <= 0) return 0;
        int t = dy + v.getTop(), l = dx + v.getLeft(), r = dx + v.getRight();
        if (t <= mid || t >= bottom || r <= left || l >= right) return 0;
        return bottom - t;
    }

    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.width() <= 0 || b.height() <= 0) return;
        back.setBounds(b);
        back.draw(canvas);
        int foot = foot(b);
        if (b.width() != laidW || b.height() != laidH || foot != laidFoot || tagNow != laidTag) lay(b.width(), b.height(), foot);
        float bottom = b.bottom - bottomPad;
        if (nameLines != null) {
            float top = bottom - nameLines.getHeight();
            canvas.save();
            canvas.translate(b.left + pad, top);
            nameLines.draw(canvas);
            canvas.restore();
            bottom = top - gap;
        }
        if (consoleLine != null && consoleLine.length() > 0) {
            canvas.drawText(consoleLine, 0, consoleLine.length(), b.left + pad, bottom - consolePaint.descent(), consolePaint);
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
