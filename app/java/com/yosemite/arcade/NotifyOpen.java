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
        Activity g = Notify.game();
        if (g != null) { // the game under us goes on (or the controller screen's seat): back to it, the item keeps waiting
            Intent back = new Intent(this, g.getClass()).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            if (g instanceof PadActivity) back.putExtra(StreamActivity.EXTRA_KEEPER, true); // (nothing new for the seat)
            else if ("ask".equals(str(i, EXTRA_KIND)) && "allow".equals(str(i, EXTRA_ACT))) { // Allow: the game lets them in
                back.setAction(StreamActivity.ACTION_ALLOW).putExtra(StreamActivity.EXTRA_ALLOW, str(i, EXTRA_FROM))
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                Notify.cancel(this, tag, nid);
            }
            startActivity(back);
            return;
        }
        Notify.cancel(this, tag, nid);
        String kind = str(i, EXTRA_KIND), from = str(i, EXTRA_FROM), pid = str(i, EXTRA_PID);
        JSONObject m = null;
        try { if (i.getStringExtra(EXTRA_M) != null) m = new JSONObject(i.getStringExtra(EXTRA_M)); } catch (Exception ignored) { }
        if ("join".equals(str(i, EXTRA_ACT)) && join(kind, from, pid, m)) return;
        switch (kind) {
            case "msg": {
                // every message of theirs still waiting is in Play together's inbox now (no corner card follows), and the chat shows it
                List<JSONObject> took = Hangout.takeFrom("msg", from);
                if (took.isEmpty() && m != null) took.add(m); // (the app was started again: only the notification had it)
                for (JSONObject x : took) TogetherData.record(this, Notify.entry("msg", from, x));
                ChatStore.read(this, ChatLog.personKey(from));
                if (from.isEmpty()) together();
                else ChatActivity.open(this, from); // their conversation on the chat screen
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
            case "party": // the party's conversation on the chat screen (readable after the party, too)
                ChatStore.read(this, ChatLog.partyKey(pid));
                if (!pid.isEmpty()) ChatActivity.openParty(this, pid);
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

    /**
     * The Join button: straight in, the same as joining from Play together (a party's own game follows the party).
     * False when it can't from here (the server's address isn't known in a fresh start, already in another party):
     * the tap's screen then opens instead, where the inbox has it.
     */
    private boolean join(String kind, String from, String pid, JSONObject m) {
        Store.Server s = new Store(this).active();
        String base = s == null ? null : Library.known(s);
        switch (kind) {
            case "invite": {
                if (m == null || base == null) return false;
                Hangout.take(m.optString("id")); // (no corner card for it after the game)
                LibraryActivity.Playing p = new LibraryActivity.Playing();
                p.host = m.optString("host", from);
                p.game = m.optString("rom_name");
                p.romId = m.optInt("rom_id");
                p.platform = m.optString("platform");
                p.container = m.optString("container");
                p.joinable = true;
                p.streamed = true;
                if (p.romId <= 0) return false;
                DebugLog.add(this, DebugLog.EVENT, "Join from a notification: " + p.host + "'s game " + p.romId);
                PlayingWatch.join(this, p, base);
                return true;
            }
            case "party-invite": {
                if (m == null || pid.isEmpty()) return false;
                Hangout.take(m.optString("id"));
                if (Party.in() && !pid.equals(Party.id)) { // already in a party: Play together asks first
                    TogetherData.Entry e = Notify.entry(kind, from, m);
                    if (e != null) TogetherData.record(this, e);
                    return false;
                }
                if (!Party.in()) Party.join(this, pid, m.optString("host", from));
                startActivity(Party.screen(this));
                return true;
            }
            case "pgame":
                if (!Party.in() || !pid.equals(Party.id)) return false;
                if (Party.game != null && !Party.inGame && base != null) { DebugLog.add(this, DebugLog.EVENT, "Join the party's game from a notification"); Party.follow(this); }
                else startActivity(Party.screen(this));
                return true;
            default:
                return false;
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
