package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Shows exactly what the controller bridge sends to RomM: every button lights
 * up as it's pressed, sticks and triggers show their values. Uses the same
 * PadBridge as the player, so what you see here is what games receive.
 * Leave with the remote's Back, or Select + LB + RB on the controller.
 */
public class ControllerTestActivity extends Activity implements PadBridge.Listener {

    private static final String[] NAMES = {"A", "B", "X", "Y", "LB", "RB", "LT", "RT", "Select", "Start",
            "L3", "R3", "Up", "Down", "Left", "Right", "Home"};

    private PadBridge pads;
    private final TextView[] cells = new TextView[NAMES.length];
    private TextView sticks;
    private TextView who;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pads = new PadBridge(this, new Store(this).slots());
        LinearLayout col = Ui.page(this);
        col.addView(Ui.title(this, "Controller test"));
        col.addView(Ui.text(this, "Press buttons and move the sticks. To leave: hold B for a second "
                + "(or Back on the remote).", 16, Ui.MUTED));
        who = Ui.text(this, "No controller input yet. Press any button.", 16, Ui.TEXT);
        who.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 10));
        col.addView(who);

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(6);
        for (int i = 0; i < NAMES.length; i++) {
            TextView t = Ui.text(this, NAMES[i], 18, Ui.TEXT);
            t.setGravity(Gravity.CENTER);
            t.setBackground(cell(false));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = Ui.dp(this, 100); // six across fit the page (120 clipped RB and R3)
            lp.height = Ui.dp(this, 56);
            lp.setMargins(0, 0, Ui.dp(this, 10), Ui.dp(this, 10));
            grid.addView(t, lp);
            cells[i] = t;
        }
        col.addView(grid);
        sticks = Ui.text(this, "", 17, Ui.MUTED);
        sticks.setPadding(0, Ui.dp(this, 14), 0, 0);
        col.addView(sticks);
        render("{\"pads\":[]}");
    }

    // Here a short press of B is a button being tested, not "back": holding it for a second leaves.
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable leave = this::finish;

    @Override
    protected void onDestroy() {
        main.removeCallbacks(leave);
        super.onDestroy();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_B && PadBridge.isFromController(e.getDevice(), e.getSource())) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) main.postDelayed(leave, 1000);
            else if (e.getAction() == KeyEvent.ACTION_UP) main.removeCallbacks(leave);
        }
        if (PadBridge.isFromController(e.getDevice(), e.getSource()) && pads.onKey(e)) return true;
        return super.dispatchKeyEvent(e);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if (PadBridge.isFromController(e.getDevice(), e.getSource()) && pads.onMotion(e)) return true;
        return super.dispatchGenericMotionEvent(e);
    }

    @Override
    public void onPadState(String json) { render(json); }

    @Override
    public void onChord(PadBridge.Chord chord) {
        if (chord == PadBridge.Chord.SETTINGS) finish();
    }

    private void render(String json) {
        try {
            JSONArray arr = new JSONObject(json).getJSONArray("pads");
            float[] b = new float[NAMES.length];
            StringBuilder names = new StringBuilder();
            StringBuilder axes = new StringBuilder();
            for (int i = 0; i < arr.length(); i++) {
                if (arr.isNull(i)) continue;
                JSONObject p = arr.getJSONObject(i);
                if (names.length() > 0) names.append("\n");
                names.append("Player ").append(i + 1).append(":  ").append(p.optString("id"));
                JSONArray pb = p.getJSONArray("b");
                for (int k = 0; k < b.length && k < pb.length(); k++) b[k] = Math.max(b[k], (float) pb.getDouble(k));
                JSONArray a = p.getJSONArray("a");
                axes.append(String.format(java.util.Locale.US,
                        "P%d   Left stick  %+.2f, %+.2f     Right stick  %+.2f, %+.2f     LT %.2f   RT %.2f%n",
                        i + 1, a.getDouble(0), a.getDouble(1), a.getDouble(2), a.getDouble(3),
                        pb.getDouble(6), pb.getDouble(7)));
            }
            if (names.length() > 0) who.setText(names);
            for (int i = 0; i < NAMES.length; i++) cells[i].setBackground(cell(b[i] > 0.5f));
            sticks.setText(axes.length() == 0 ? "" : axes.toString().trim());
        } catch (Exception ignored) { }
    }

    private GradientDrawable cell(boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(on ? Ui.ACCENT : Ui.PANEL);
        g.setCornerRadius(Ui.dp(this, 10));
        if (on) g.setStroke(Ui.dp(this, 2), Look.LAVENDER);
        return g;
    }
}
