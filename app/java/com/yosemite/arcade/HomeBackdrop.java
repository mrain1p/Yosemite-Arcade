package com.yosemite.arcade;

import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.PaintDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RectShape;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * Home's backdrop (board: 1920x870 from the very top, under the top bar): two picture layers cross-faded under
 * shades that darken it toward the left and the bottom; as tall as the billboard (a little more upright). The
 * billboard (HomePage) says which picture. Main thread.
 */
final class HomeBackdrop {

    private final LibraryActivity a;

    HomeBackdrop(LibraryActivity a) { this.a = a; }

    FrameLayout backdropLayer;
    private View backdropDim;
    final ImageView[] backdrop = new ImageView[2];
    int backdropOn;
    String backdropPath;

    /** Home's backdrop: as tall as the billboard and a little more upright (where the billboard is tall), 870 wide. */
    void fitBackdrop() {
        if (backdropLayer == null || a.bar == null) return;
        if (backdropDim != null) backdropDim.setVisibility(Look.narrow(a) ? View.VISIBLE : View.GONE);
        int h = Look.narrow(a) && a.homePage.heroSection != null && a.homePage.heroSection.getHeight() > 0
                ? a.bar.topH() + a.homePage.heroSection.getBottom() + a.ui.px(120) : a.ui.px(870);
        ViewGroup.LayoutParams lp = backdropLayer.getLayoutParams();
        if (lp != null && lp.height != h) { lp.height = h; backdropLayer.setLayoutParams(lp); }
    }

    /**
     * Home's backdrop (board: 1920x870 from the very top, under the top bar): the focused game's screenshot, or its
     * box art blurred, on the console's hue; darkened toward the left and the bottom so the text stays readable.
     */
    void buildBackdrop() {
        backdropPath = null; // new picture views: the game's backdrop is put into them again
        backdropOn = 0;
        backdropLayer = new FrameLayout(a);
        backdropLayer.setClipChildren(true);
        for (int i = 0; i < 2; i++) {
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setAlpha(0f);
            backdrop[i] = iv;
            backdropLayer.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        int page = Look.PAGE & 0x00FFFFFF;
        backdropLayer.addView(shade(0, new int[]{page | 0xFF000000, page | 0xE6000000, page | 0x73000000, page | 0x0D000000},
                new float[]{0, .30f, .60f, 1}, 0), match());
        backdropLayer.addView(shade(1, new int[]{page | 0xFF000000, page | 0xBF000000, page}, new float[]{0, .22f, .52f}, 0), match());
        backdropLayer.addView(shade(2, new int[]{page | 0xBF000000, page}, new float[]{0, 1}, a.ui.px(190)), match());
        if (Device.touch(a)) { // upright on a phone the words sit across the whole picture, not in its dark left third
            backdropDim = new View(a);
            backdropDim.setBackgroundColor(page | 0x99000000);
            backdropDim.setVisibility(Look.narrow(a) ? View.VISIBLE : View.GONE);
            backdropLayer.addView(backdropDim, match());
        }
        backdropLayer.setVisibility(View.GONE);
        a.root.addView(backdropLayer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.ui.px(870), Gravity.TOP));
    }

    static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /** A gradient with stops. dir 0: left to right, 1: bottom up, 2: top down over `length` px. */
    private View shade(final int dir, final int[] colors, final float[] stops, final int length) {
        PaintDrawable p = new PaintDrawable();
        p.setShape(new RectShape());
        p.setShaderFactory(new ShapeDrawable.ShaderFactory() {
            @Override public Shader resize(int w, int h) {
                if (dir == 0) return new LinearGradient(0, 0, w, 0, colors, stops, Shader.TileMode.CLAMP);
                if (dir == 1) return new LinearGradient(0, h, 0, 0, colors, stops, Shader.TileMode.CLAMP);
                return new LinearGradient(0, 0, 0, length, colors, stops, Shader.TileMode.CLAMP);
            }
        });
        View v = new View(a);
        v.setBackground(p);
        return v;
    }

    /** The billboard's backdrop: the game's screenshot (sharp) or its box art (blurred), cross-faded on a change. */
    void showBackdrop() {
        Library.Game g = a.homePage.heroGame();
        if (a.tab != 0 || g == null || a.homePage.heroSection == null || UiPrefs.homeBackdrop(a) == UiPrefs.BACKDROP_OFF) {
            backdropLayer.setVisibility(View.GONE);
            return;
        }
        backdropLayer.setVisibility(View.VISIBLE);
        LibraryFeed.Extra x = a.homePage.extraOf(g.id);
        boolean shot = x != null && !x.shot.isEmpty();
        String path = shot ? x.shot : g.cover;
        String id = g.id + "|" + path;
        if (id.equals(backdropPath)) return;
        backdropPath = id;
        ImageView in = backdrop[1 - backdropOn], out = backdrop[backdropOn];
        backdropOn = 1 - backdropOn;
        in.animate().cancel();
        in.setImageDrawable(null);
        in.setAlpha(0f);
        int hue = LibraryTiles.hue(g.platform);
        in.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{LibraryTiles.toPage(hue, .7f), LibraryTiles.toPage(hue, .35f), LibraryTiles.toPage(hue, .15f)}));
        if (Build.VERSION.SDK_INT >= 31) {
            in.setRenderEffect(shot ? null : android.graphics.RenderEffect.createBlurEffect(a.ui.px(40), a.ui.px(40), Shader.TileMode.CLAMP));
        }
        in.setImageAlpha(shot ? 255 : 150);
        // sized down (it sits under a heavy shade): a full-size screenshot would push the covers out of the picture cache
        if (path != null && !path.isEmpty()) Library.picture(a, in, path, a.ui.px(shot ? 800 : 480), a.ui.px(shot ? 363 : 218));
        in.animate().alpha(1f).setDuration(400).setInterpolator(Look.EASE).start();
        out.animate().alpha(0f).setDuration(400).setInterpolator(Look.EASE).start();
    }
}
