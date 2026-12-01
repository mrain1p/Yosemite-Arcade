package com.yosemite.arcade;

import android.app.Activity;
import android.os.Bundle;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * Who is Player 1-4. Pick a slot, then press A on the controller that should
 * take it; whoever had that slot swaps to the controller's old one.
 * Assignments are remembered per controller across sessions.
 */
public class PlayersActivity extends Activity {

    private Store store;
    private int waitingSlot = -1;
    private TextView status;
    private final TextView[] rows = new TextView[PadBridge.SLOTS];

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        render();
    }

    private void render() {
        LinearLayout col = Ui.page(this);
        col.addView(Ui.title(this, "Players"));
        col.addView(Ui.text(this, "Pick a player, then press A on the controller that should be that player. "
                + "Controllers keep their player number next time. Up to four players.", 16, Ui.MUTED));
        col.addView(Ui.heading(this, "Players"));
        Set<String> connected = connectedDescriptors();
        JSONObject all = store.players();
        for (int i = 0; i < PadBridge.SLOTS; i++) {
            final int slot = i;
            String who = "empty", desc = null;
            Iterator<String> it = all.keys();
            while (it.hasNext()) {
                String d = it.next();
                JSONObject o = all.optJSONObject(d);
                if (o != null && o.optInt("slot", -1) == slot) {
                    who = o.optString("name", "Controller") + (connected.contains(d) ? "   ·   connected" : "   ·   not connected");
                    desc = d;
                }
            }
            TextView row = Ui.button(this, "Player " + (slot + 1) + ":   " + who, v -> waitFor(slot));
            rows[i] = row;
            col.addView(row);
            if (desc != null) {
                final String d = desc;
                int opts = store.padOptions(d);
                option(col, "Swap A/B and X/Y (Nintendo-style controller)", d, Store.OPT_SWAP_FACE, opts);
                option(col, "Invert left stick up/down", d, Store.OPT_INVERT_LEFT_Y, opts);
                option(col, "Invert right stick up/down (camera)", d, Store.OPT_INVERT_RIGHT_Y, opts);
            }
        }
        status = Ui.text(this, "", 16, Ui.OK);
        status.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        col.addView(status);
        col.addView(Ui.heading(this, "More"));
        col.addView(Ui.button(this, "Forget all assignments", v -> { store.forgetPlayers(); waitingSlot = -1; render(); }));
        col.addView(Ui.text(this, "Back (remote) or B (controller) to leave. In a game, a controller that joins late "
                + "takes the first free player.", 14, Ui.MUTED));
        rows[0].requestFocus();
    }

    /** One toggle under a player: works in streams and in-browser games (applied in PadBridge). */
    private void option(LinearLayout col, String label, String descriptor, int bit, int opts) {
        boolean on = (opts & bit) != 0;
        TextView t = Ui.button(this, "      " + label + ":   " + (on ? "On" : "Off"), v -> {
            store.setPadOption(descriptor, bit, (store.padOptions(descriptor) & bit) == 0);
            View f = getCurrentFocus();
            int at = f == null ? -1 : ((LinearLayout) f.getParent()).indexOfChild(f);
            render();
            if (at >= 0) {
                LinearLayout page = (LinearLayout) rows[0].getParent();
                View again = page.getChildAt(at);
                if (again != null) again.requestFocus();
            }
        });
        t.setTextSize(15);
        col.addView(t);
    }

    private void waitFor(int slot) {
        waitingSlot = slot;
        status.setText("Press A on the controller for Player " + (slot + 1) + "…");
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        InputDevice dev = e.getDevice();
        if (PadBridge.isFromController(dev, e.getSource())) {
            int k = e.getKeyCode();
            if (e.getAction() == KeyEvent.ACTION_UP) {
                if (k == KeyEvent.KEYCODE_BUTTON_A && waitingSlot >= 0) {
                    String name = dev.getName() == null ? "Controller" : dev.getName();
                    store.assignPlayer(dev.getDescriptor(), waitingSlot, name);
                    int done = waitingSlot;
                    waitingSlot = -1;
                    render();
                    status.setText(name + " is now Player " + (done + 1) + ".");
                    rows[done].requestFocus();
                    return true;
                }
                if (k == KeyEvent.KEYCODE_BUTTON_A) {
                    Ui.press(getCurrentFocus());
                    return true;
                }
                if (k == KeyEvent.KEYCODE_BUTTON_B) {
                    if (waitingSlot >= 0) { waitingSlot = -1; status.setText(""); }
                    else finish();
                    return true;
                }
            }
            if (k == KeyEvent.KEYCODE_BUTTON_A || k == KeyEvent.KEYCODE_BUTTON_B) return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private static Set<String> connectedDescriptors() {
        Set<String> out = new HashSet<>();
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (PadBridge.isController(d)) out.add(d.getDescriptor());
        }
        return out;
    }
}
