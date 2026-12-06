package com.yosemite.arcade;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import org.json.JSONObject;

import java.util.List;

/**
 * Where a tap on one of our notifications goes first: a see-through screen with nothing on it that decides and ends.
 * See-through, so a game under it keeps running (a screen that covered the game would stop it, and a stopped game
 * saves and quits). With a game alive it only brings the game forward: what the notification was about keeps
 * waiting for the next of our screens, as the game's own card says. Otherwise it opens the screen for it.
 * A notification made for another person or server (a profile switch since) is refused and taken away.
 */
public class NotifyOpen extends Activity {

    static final String EXTRA_KIND = "kind", EXTRA_TAG = "tag", EXTRA_NID = "nid", EXTRA_FROM = "from", EXTRA_PID = "pid",
            EXTRA_M = "m", EXTRA_ACT = "act";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { route(getIntent()); } catch (Exception e) { DebugLog.add(this, DebugLog.EVENT, "Notification tap failed: " + e.getClass().getSimpleName()); }
        finish();
        overridePendingTransition(0, 0);
    }

    private void route(Intent i) {
        if (i == null || Device.tv(this)) return;
        String tag = i.getStringExtra(EXTRA_TAG);
        int nid = i.getIntExtra(EXTRA_NID, 0);
        if (!Notify.isFor(this, i)) {
            Notify.cancel(this, tag, nid);
            Toasts.show(getApplicationContext(), "That was for another profile on " + Device.here(this) + ".", Toasts.INFO, 3500);
            return;
        }
        if (Notify.game() != null) { // the game under us goes on: back to it, the item keeps waiting
            startActivity(new Intent(this, StreamActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            return;
        }
        Notify.cancel(this, tag, nid);
        String kind = str(i, EXTRA_KIND), from = str(i, EXTRA_FROM), pid = str(i, EXTRA_PID);
        JSONObject m = null;
        try { if (i.getStringExtra(EXTRA_M) != null) m = new JSONObject(i.getStringExtra(EXTRA_M)); } catch (Exception ignored) { }
        switch (kind) {
            case "msg": {
                // every message of theirs still waiting is in Play together's inbox now, and no corner card follows
                List<JSONObject> took = Hangout.takeFrom("msg", from);
                if (took.isEmpty() && m != null) took.add(m); // (the app was started again: only the notification had it)
                for (JSONObject x : took) TogetherData.record(this, Notify.entry("msg", from, x));
                ChatStore.read(this, ChatLog.personKey(from));
                together();
                return;
            }
            case "invite": case "party-invite": case "answer": {
                JSONObject x = m == null ? null : Hangout.take(m.optString("id"));
                if (x == null) x = m;
                TogetherData.Entry e = x == null ? null : Notify.entry(kind, from, x);
                if (e != null) TogetherData.record(this, e);
                together();
                return;
            }
            case "party":
                ChatStore.read(this, ChatLog.partyKey(pid));
                if (Party.in() && pid.equals(Party.id)) startActivity(Party.screen(this));
                else together();
                return;
            case "pgame":
                if (Party.in() && pid.equals(Party.id)) startActivity(Party.screen(this));
                else together();
                return;
            default:
                together();
        }
    }

    private void together() {
        startActivity(new Intent(this, TogetherActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    private static String str(Intent i, String k) {
        String s = i.getStringExtra(k);
        return s == null ? "" : s;
    }
}
