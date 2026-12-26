package com.yosemite.arcade;

import android.view.Gravity;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Where everything on the game screen goes, one per StreamActivity. A phone or tablet: the picture, the controller,
 * others' cameras, a DS's touch zone and the message strip where the screen's one plan puts them (GameLayout, from
 * layoutIn), placed again after every layout and every turn. A TV: the picture fills the screen and moves only for a
 * strip of cameras, or to show a DS's upper screen alone (placeTv). Also who plays here (the cameras' Auto goes by
 * it), the trackpad's pointer over the picture, and the loading and start pages laid out again for a turn. Main thread.
 */
final class StreamPlacing {
    private final StreamActivity a;

    StreamPlacing(StreamActivity a) { this.a = a; }

    private View lowerCover;             // a TV showing a DS's upper screen alone, smaller than its height: black over what hangs under it
    private int fixedW, fixedH;          // the picture buffer's size, once set (phone or tablet; a TV once it showed a DS's upper screen alone)

    /**
     * Phone or tablet (a TV keeps the whole screen, as always): everything on the game screen where its one plan puts it
     * (GameLayout.plan, from layoutIn): the picture cut to the game's own shape (StreamTouchPad.shape: the black bars
     * beside a 4:3 game are not shown upright); stacked, at the top below the camera cut-out, as wide as the screen
     * where the controller's room allows, the cameras under it; sideways on a phone in the middle, the face over it.
     * The controller's view, others' cameras, a DS's touch zone and the message strip follow the same plan. The screen
     * is free to turn while the game runs. Runs after every layout of the screen and every new configuration; changes
     * only what is different.
     */
    void placePicture() {
        if (!Device.touch(a) || a.root == null || a.surfaceView == null) return;
        int w = a.root.getWidth(), h = a.root.getHeight();
        if (w <= 0 || h <= 0) return;
        GameLayout.Plan plan = GameLayout.plan(layoutIn(w, h));
        if (a.touchPad != null) a.touchPad.apply(plan);
        Device.turn(a); // free to turn (turns()); asks only when something else changed it
        boolean tall = h > w;
        formPages(w, tall);
        // the phone turned with the game menu open: the menu is made again for the new way up (it places the picture)
        if (a.panel != null && a.panel.isOpen() && a.panel.sheet() != tall && !a.game.ending()) { a.main.post(a.menu::reopenMenuIfTurned); return; }
        // a Fold opened or closed with the menu open, the same way up: made again for the new window's size
        if (a.menu.menuResized && a.panel != null && a.panel.isOpen() && !a.game.ending()) { a.main.post(a.menu::reopenMenu); return; }
        a.menu.menuResized = false;
        RoomMedia rm = a.party.roomMedia;
        if (rm != null && plan.tiles != null) rm.apply(plan.tiles);
        // the DS / 3DS lower screen's touch zone follows Touch, the menu and Hide even when the picture stays put
        if (a.touchPad != null) a.touchPad.placeZone(plan.zone, plan.zoneGame);
        if (a.notes != null) a.notes.place(); // the message strip beside what moved
        // the decoder draws at the stream's own size and the display scales that to the view: a picture that moves
        // or changes size (the phone turned) never waits for the decoder to catch up with a new buffer size
        if (a.gotPicture && (fixedW != a.videoW || fixedH != a.videoH)) {
            fixedW = a.videoW;
            fixedH = a.videoH;
            a.surfaceView.getHolder().setFixedSize(a.videoW, a.videoH);
        }
        int ll = plan.surface[0], lt = plan.surface[1], lw = plan.surface[2], lh = plan.surface[3];
        ViewGroup.LayoutParams old = a.surfaceView.getLayoutParams();
        if (old instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams o = (FrameLayout.LayoutParams) old;
            if (o.width == lw && o.height == lh && o.leftMargin == ll && o.topMargin == lt) return;
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(lw, lh, Gravity.TOP | Gravity.START);
        lp.leftMargin = ll;
        lp.topMargin = lt;
        a.surfaceView.setLayoutParams(lp);
    }

    /**
     * The game screen's plan as it is now (GameLayout), for what places itself between placings (the controller's view,
     * the message strip); null before the screen has a size. Main thread.
     */
    GameLayout.Plan layout() {
        if (a.root == null) return null;
        int w = a.root.getWidth(), h = a.root.getHeight();
        return w > 0 && h > 0 ? GameLayout.plan(layoutIn(w, h)) : null;
    }

    /** What the game screen is now, for its one plan (GameLayout.In), on a w x h px window. Main thread. */
    GameLayout.In layoutIn(int w, int h) {
        GameLayout.In in = new GameLayout.In();
        in.w = w;
        in.h = h;
        in.top = a.topInset();
        in.d = a.getResources().getDisplayMetrics().density;
        in.tablet = Device.tablet(a);
        in.picAt = a.store.picPlace();
        in.live = a.game.ran() && !a.game.ending() && (a.launch == null || a.launch.getVisibility() != View.VISIBLE);
        StreamTouchPad tp = a.touchPad;
        in.touchOn = tp != null && tp.touchOn();
        in.partUnder = shown(true);
        in.partAlone = shown(false);
        PlayMenu m = a.panel;
        in.menu = m != null;
        in.menuSheet = m != null && m.sheet();
        in.sheetH = in.menuSheet ? m.sheetHeight() : 0;
        if (tp != null) tp.layoutIn(in, w, h);
        RoomMedia rm = a.party.roomMedia;
        if (rm != null) {
            in.cameras = true;
            in.k = rm.k();
            in.friends = rm.friends();
            in.self = rm.selfShown();
            in.overGame = rm.overGame(playersHere());
        }
        return in;
    }

    /**
     * Who plays on this device now, at least 1: its controllers, its phones and the finger controller (StreamInput), and
     * phones by it on seats of their own in the room (a controller-only phone, the https phone page:
     * StreamParty.seatedHere). Auto's choice for the cameras.
     */
    private int playersHere() {
        StreamInput in = a.input;
        return Math.max(1, (in == null ? 0 : in.playersHere()) + a.party.seatedHere);
    }

    /**
     * Who plays here changed (a controller or phone came or went, a seat moved, a phone by this TV took a seat in the
     * room): the "nobody plays" note, and the cameras (Auto: a strip from two players here). Main thread.
     */
    void playersChanged() {
        a.nobodyNote();
        cameras();
        a.menu.peopleChanged();
    }

    /**
     * Others' camera tiles changed (one came or went, "You", a setting, who plays here): placed again, and the picture
     * with them where a strip moves it. A phone or tablet places both in placePicture; a TV in placeTv. Main thread.
     */
    void cameras() {
        if (Device.touch(a)) placePicture(); else placeTv();
    }

    /**
     * A TV: the picture fills the screen, as it always has, and the cameras go where CameraPlace says: the bar beside
     * a 4:3 game, else over the top-right corner, else (In a strip; Auto with two or more players here) a column at
     * the right, the picture shrunk and moved left just enough. While a phone by this TV shows a DS or 3DS's lower
     * screen (StreamParty.touchScreenElsewhere) the upper screen alone shows here, as large as it fits: the stream's
     * whole picture is drawn larger than the screen, which cuts off the rest (tvSurface). Main thread.
     */
    private void placeTv() {
        if (Device.touch(a) || a.root == null || a.surfaceView == null) return;
        RoomMedia rm = a.party.roomMedia;
        int w = a.root.getWidth(), h = a.root.getHeight();
        if (rm == null || w <= 0 || h <= 0) return;
        boolean upper = a.gotPicture && a.party.touchScreenElsewhere() && PadScreen.has(a.consoleSlug());
        float[] g = GameLayout.gameIn(StreamTouchPad.shape(a.consoleSlug(), false)[0], w / (float) h);
        // the game's part of the stream's picture, and where it shows before the cameras move it
        float[] part = upper ? a.gamePart(true) : g;
        float[] game = upper ? GameLayout.middle(w, h, part[4]) : new float[]{g[0] * w, g[1] * h, (g[2] - g[0]) * w, (g[3] - g[1]) * h};
        float[] p = rm.onTv(w, h, game, playersHere()).picture; // (no controller on a TV's screen; the tiles inside its safe area)
        int[] at = StreamActivity.tvSurface(part, game, p);
        int lw = at[2], lh = at[3], ll = at[0], lt = at[1];
        // the lower screen hangs under the upper one in the stream's picture: off the screen's bottom when the upper
        // screen fills its height, covered when a strip of cameras made it smaller
        int under = upper ? Math.round(p[1] + p[3]) : h;
        if (under < h && lowerCover == null) {
            lowerCover = new View(a);
            lowerCover.setBackgroundColor(android.graphics.Color.BLACK);
            a.root.addView(lowerCover, a.root.indexOfChild(a.surfaceView) + 1); // over the picture, under everything else
        }
        if (lowerCover != null) {
            lowerCover.setVisibility(under < h ? View.VISIBLE : View.GONE);
            if (under < h) {
                FrameLayout.LayoutParams c = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h - under, Gravity.TOP | Gravity.START);
                c.topMargin = under;
                lowerCover.setLayoutParams(c);
            }
        }
        boolean whole = lw == w && lh == h && ll == 0 && lt == 0;
        // larger than the screen: the decoder keeps drawing at the stream's own size and the display scales that (as on
        // a phone), rather than a picture buffer twice the screen's size. Kept from then on: the screen's size is the
        // stream's on a TV, so nothing changes when the picture fills the screen again
        if (upper && (fixedW != a.videoW || fixedH != a.videoH)) {
            fixedW = a.videoW;
            fixedH = a.videoH;
            a.surfaceView.getHolder().setFixedSize(a.videoW, a.videoH);
        }
        FrameLayout.LayoutParams o = (FrameLayout.LayoutParams) a.surfaceView.getLayoutParams();
        if (whole ? o.width == ViewGroup.LayoutParams.MATCH_PARENT : o.width == lw && o.height == lh && o.leftMargin == ll && o.topMargin == lt) return;
        FrameLayout.LayoutParams lp = whole ? new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                : new FrameLayout.LayoutParams(lw, lh, Gravity.TOP | Gravity.START);
        if (!whole) { lp.leftMargin = ll; lp.topMargin = lt; }
        a.surfaceView.setLayoutParams(lp);
        DebugLog.add(a, DebugLog.EVENT, upper ? "Picture: the upper screen alone, " + lw + "x" + lh + " at " + ll + "," + lt
                : "Cameras: " + (whole ? "the picture fills the screen again" : "the picture makes room for a strip of cameras"));
    }

    /**
     * What of the stream's picture is shown, with something under the picture (under: the controller or the menu) or
     * not: {x0, y0, x1, y1} of the stream picture (0..1), its width over its height, the game's own shape. A DS's lower
     * screen is cut off only while the controller sits there (upright, or under the picture either way up on an open
     * Fold); hidden, or with Touch on (the lower screen by finger), both screens show.
     */
    private float[] shown(boolean under) { return a.gamePart(under && !(a.touchPad != null && a.touchPad.touchOn())); }

    /**
     * The console's touch screen in the seat's display {left, top, right, bottom} px (StreamTouchPad.touchScreen in the
     * game's part of the picture), null for a console without one, and for a guest (the seat hears only its host's
     * mouse: no ring for a pointer that moves nothing): where a phone's trackpad points (StreamInput).
     */
    int[] touchZone() {
        String slug = a.consoleSlug();
        float[] scr = StreamTouchPad.touchScreen(slug);
        if (scr == null || a.guest()) return null;
        int[] d = a.deskSize();
        float[] g = GameLayout.gameIn(StreamTouchPad.shape(slug, false)[0], d[0] / (float) d[1]);
        int[] a = StreamTouchPad.desk(0, 0, g, scr, d[0], d[1]), b = StreamTouchPad.desk(1, 1, g, scr, d[0], d[1]);
        return new int[]{a[0], a[1], b[0], b[1]};
    }

    /** The trackpad's pointer is at x, y (seat px): its ring drawn there over the picture, held or not. Main thread. */
    void showPointer(float x, float y, boolean held) {
        SurfaceView v = a.surfaceView;
        if (a.seatPointer == null || v == null || v.getWidth() <= 0) return;
        int[] d = a.deskSize();
        a.seatPointer.at(v.getLeft() + x / d[0] * v.getWidth(), v.getTop() + y / d[1] * v.getHeight(), held);
    }

    /**
     * Phone or tablet, after a layout: the loading steps and a problem (Launch.arrange) and the start screen (made again
     * from the same choices: ResumePicker.again) for the way the phone is held. Only views change: no step, claim, save
     * or pick runs again, so a turn while saving or loading saves or loads once.
     */
    private void formPages(int w, boolean tall) {
        if (a.launch != null) a.launch.arrange(tall, Math.round(w / StreamScreens.scale(a)));
        StreamScreens.ResumePicker old = a.picker;
        if (old == null || old.upright() == tall || old.getParent() != a.root) return;
        StreamScreens.ResumePicker p = old.again(tall);
        int at = a.root.indexOfChild(old);
        a.root.removeView(old);
        a.root.addView(p, at, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        a.picker = p;
        p.focusFirst();
        DebugLog.add(a, DebugLog.EVENT, "Native stream: start screen laid out " + (tall ? "upright" : "sideways"));
    }
}
