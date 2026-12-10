package com.yosemite.arcade;

import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * The game page's Screenshots: RomM's, the title screen and your own (GameData.shots) in a row, and full screen
 * (left / right or a swipe to page, Back or a tap to close). Main thread.
 */
final class GameShots {

    private final GameActivity a;

    GameShots(GameActivity a) { this.a = a; }

    // ---- screenshots --------------------------------------------------------------------------------

    /** RomM's screenshots, the title screen and your own (GameData.shots). */
    void add() {
        final List<GameData.Shot> shots = GameData.shots(a.rom);
        if (shots.isEmpty()) return;
        LinearLayout sec = a.section(Icons.I.PICTURE, Look.BLUE, "Screenshots",
                Device.say(a, "OK opens them full screen", "Tap one to see it full screen"), true);
        LinearLayout items = a.strip(sec);
        for (int i = 0; i < shots.size(); i++) {
            final int idx = i;
            GameData.Shot s = shots.get(i);
            FrameLayout box = a.picture(326, 184, s.path);
            if (s.tag != null) a.tag(box, s.tag);
            a.ui.clickable(box, () -> showShots(shots, idx));
            a.holdForMore(box);
            a.name(box, "shot" + i);
            a.add(items, box, 24);
        }
        a.page.addView(sec);
    }

    /** Full screen: left / right to page, Back to close. */
    private void showShots(final List<GameData.Shot> shots, int start) {
        final Dialog d = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        FrameLayout box = new FrameLayout(a);
        box.setBackgroundColor(0xFF000000);
        final ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        box.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // plain centred text over the picture, 40 from the bottom (as on the board), on a soft dark fade so a bright
        // screenshot doesn't swallow it
        View scrim = new View(a);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xB3000000, 0x00000000}));
        box.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.ui.px(200), Gravity.BOTTOM));
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        final boolean touch = Device.touch(a); // by finger: swipe to page, tap to close; the line is only the count
        if (!touch) bar.addView(a.ui.key("Left Right"));
        final TextView count = a.ui.text("", 21, Look.SOFT, 400);
        count.setShadowLayer(a.ui.px(8), 0, a.ui.px(2), 0xB3000000);
        bar.addView(count);
        if (!touch) {
            TextView back = a.ui.key("Back");
            ((LinearLayout.LayoutParams) back.getLayoutParams()).leftMargin = a.ui.px(30);
            bar.addView(back);
            TextView close = a.ui.text("Close", 21, Look.SOFT, 400);
            close.setShadowLayer(a.ui.px(8), 0, a.ui.px(2), 0xB3000000);
            bar.addView(close);
        }
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bl.bottomMargin = a.ui.px(40);
        box.addView(bar, bl);
        final int[] at = {start};
        final int w = Device.width(a), h = Device.height(a);
        final Runnable show = () -> {
            GameData.Shot s = shots.get(at[0]);
            Library.picture(a, iv, s.path, w, h);
            count.setText("Screenshot " + (at[0] + 1) + " of " + shots.size() + (s.tag == null ? "" : " · " + s.tag));
        };
        show.run();
        d.setContentView(box);
        d.setOnKeyListener((dlg, key, ev) -> {
            if (key == KeyEvent.KEYCODE_BUTTON_B) {
                // closed on the release, as Dlg does: closed on the press, the release goes to the page under it,
                // which takes a controller's B release for Back and closes too
                if (ev.getAction() == KeyEvent.ACTION_UP) d.dismiss();
                return true;
            }
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            int step = key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_BUTTON_R1 ? 1
                    : key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 0;
            if (step == 0) return false;
            at[0] = (at[0] + step + shots.size()) % shots.size();
            show.run();
            return true;
        });
        if (touch) {
            final float min = 48 * a.getResources().getDisplayMetrics().density;
            final int slop = android.view.ViewConfiguration.get(a).getScaledTouchSlop();
            final float[] down = new float[2];
            box.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) { down[0] = e.getX(); down[1] = e.getY(); }
                else if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                    float dx = e.getX() - down[0], dy = e.getY() - down[1];
                    int step = Device.swipeStep(dx, dy, min);
                    if (step != 0) {
                        at[0] = (at[0] + step + shots.size()) % shots.size();
                        show.run();
                    } else if (Math.abs(dx) < slop && Math.abs(dy) < slop) d.dismiss(); // a tap closes it
                }
                return true;
            });
        }
        d.show();
        if (touch) Device.edges(d.getWindow()); // the whole screen, as every other window in the hand
    }
}
