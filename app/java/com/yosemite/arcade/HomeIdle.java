package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The idle screen (Settings > Home & library > Idle screen): after a few quiet minutes on the library, your library's
 * art slowly drifts by, one picture at a time. Any button brings the library back exactly as it was.
 */
final class HomeIdle {

    private static final long EACH_MS = 9000, FADE_MS = 1600;

    final FrameLayout view;
    private final Activity a;
    private final LibraryUi ui;
    private final List<String[]> pictures; // {path, name}
    private final ImageView[] art = new ImageView[2];
    private final TextView name;
    private int at = -1, on;
    private boolean stopped;

    private final Runnable next = new Runnable() {
        @Override public void run() {
            if (stopped) return;
            step();
            view.postDelayed(this, EACH_MS);
        }
    };

    /** pictures: {path, game name}, in the order they should come (at least one). */
    HomeIdle(Activity a, LibraryUi ui, List<String[]> pictures) {
        this.a = a;
        this.ui = ui;
        this.pictures = new ArrayList<>(pictures);
        java.util.Collections.shuffle(this.pictures);
        view = new FrameLayout(a);
        view.setBackgroundColor(Look.PAGE);
        view.setClickable(true); // nothing under it can be pressed
        view.setFocusable(false);
        for (int i = 0; i < 2; i++) {
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setAlpha(0f);
            art[i] = iv;
            view.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        View shade = new View(a);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xE60C0B0F, 0x400C0B0F, 0x000C0B0F}));
        view.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(420), Gravity.BOTTOM));

        LinearLayout foot = new LinearLayout(a);
        foot.setOrientation(LinearLayout.VERTICAL);
        TextClock clock = new TextClock(a);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        clock.setTextColor(Look.TEXT);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(72));
        clock.setTypeface(Look.font(700));
        clock.setIncludeFontPadding(false);
        foot.addView(clock);
        name = ui.text("", 24, Look.SOFT, 500);
        name.setSingleLine(true);
        LinearLayout.LayoutParams nl = LibraryUi.wrap();
        nl.topMargin = ui.px(12);
        foot.addView(name, nl);
        TextView hint = ui.text("Press any button to come back", 19, Look.DIM, 400);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.topMargin = ui.px(18);
        foot.addView(hint, hl);
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        fl.setMargins(ui.px(96), 0, ui.px(96), ui.px(80));
        view.addView(foot, fl);
        view.setAlpha(0f);
    }

    void start() {
        view.animate().alpha(1f).setDuration(FADE_MS).setInterpolator(Look.EASE).start();
        next.run();
    }

    void stop() {
        stopped = true;
        view.removeCallbacks(next);
        for (ImageView iv : art) iv.animate().cancel();
    }

    private void step() {
        if (pictures.isEmpty()) return;
        at = (at + 1) % pictures.size();
        String[] p = pictures.get(at);
        ImageView in = art[1 - on], out = art[on];
        on = 1 - on;
        in.animate().cancel();
        in.setImageDrawable(null);
        in.setScaleX(1f);
        in.setScaleY(1f);
        in.setTranslationX(0);
        DisplayFit.load(a, in, p[0], ui);
        // a slow drift: a little closer and a little sideways while it's on screen
        float dx = (at % 2 == 0 ? 1 : -1) * ui.px(40);
        in.animate().alpha(.85f).setDuration(FADE_MS).setInterpolator(Look.EASE).start();
        in.animate().scaleX(1.08f).scaleY(1.08f).translationX(dx).setDuration(EACH_MS + FADE_MS).setInterpolator(new android.view.animation.LinearInterpolator()).start();
        out.animate().alpha(0f).setDuration(FADE_MS).setInterpolator(Look.EASE).start();
        name.setText(p[1] == null ? "" : p[1]);
    }

    /** Pictures load at half the screen's size: plenty for a slow, darkened backdrop. */
    private static final class DisplayFit {
        static void load(Activity a, ImageView iv, String path, LibraryUi ui) {
            Library.picture(a, iv, path, ui.px(960), ui.px(540));
        }
    }
}
