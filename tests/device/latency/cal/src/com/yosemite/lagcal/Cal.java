package com.yosemite.lagcal;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;

/** Calibration screen for the latency kit: white, and each press flips it black / white with one drawn frame.
 *  Logs, per press, the event's own time (set by the presser as it injects) and the time it arrived here, both
 *  on the uptime clock that the device's frame times use. Extras: "hz" (float) asks the screen for that rate;
 *  "busy" (boolean) adds a strip that changes on every frame, as a game stream does. */
public class Cal extends Activity implements Choreographer.FrameCallback {
    View v, strip;
    boolean dark, stripOn;
    int n;
    long quietUntil;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        float hz = getIntent().getFloatExtra("hz", 0f);
        if (hz > 0) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.preferredRefreshRate = hz;
            getWindow().setAttributes(lp);
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        View top = new View(this);
        top.setBackgroundColor(Color.BLACK);   // the recording's clock stamp sits here and needs a dark ground
        box.addView(top, new LinearLayout.LayoutParams(-1, 0, 1f));
        v = new View(this);
        v.setBackgroundColor(Color.WHITE);
        box.addView(v, new LinearLayout.LayoutParams(-1, 0, 4f));
        if (getIntent().getBooleanExtra("busy", false)) {
            strip = new View(this);
            strip.setBackgroundColor(Color.DKGRAY);
            box.addView(strip, new LinearLayout.LayoutParams(-1, 12));
            Choreographer.getInstance().postFrameCallback(this);
        }
        setContentView(box);
    }

    /** The moving strip. After a press it rests for 120 ms, so the press's own frame is the last one before a gap
     *  in the device's frame times. */
    @Override public void doFrame(long t) {
        if (SystemClock.uptimeMillis() > quietUntil) {
            stripOn = !stripOn;
            strip.setBackgroundColor(stripOn ? Color.GRAY : Color.DKGRAY);
        }
        Choreographer.getInstance().postFrameCallback(this);
    }

    void flip(String what, long eventMs) {
        long got = SystemClock.uptimeMillis();
        quietUntil = got + 120;
        dark = !dark;
        v.setBackgroundColor(dark ? Color.BLACK : Color.WHITE);
        Log.i("LagCal", "press " + (++n) + " " + what + " event " + eventMs + " got " + got + " to " + (dark ? "dark" : "white"));
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) flip("key", e.getEventTime());
        return true;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) flip("tap", e.getEventTime());
        return true;
    }
}
