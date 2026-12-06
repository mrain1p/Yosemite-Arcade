package com.yosemite.arcade;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import org.json.JSONObject;

/**
 * A Reply typed in one of our notifications (a person's message, or the party's chat), and Not now on "can I join?".
 * Nothing opens: the words go straight out through the hangout, and the notification is posted again with them in it
 * (Android keeps a spinner on it until then); Not now is answered by the game that was asked. A reply made for someone else (a profile switch since) is refused and the notification goes.
 * Main thread (a broadcast's onReceive); nothing in here waits on the network.
 */
public class NotifyReceiver extends BroadcastReceiver {

    /** The RemoteInput's key. */
    static final String KEY = "reply";

    @Override
    public void onReceive(Context c, Intent i) {
        if (c == null || i == null || Device.tv(c)) return;
        String kind = str(i, NotifyOpen.EXTRA_KIND), name = str(i, NotifyOpen.EXTRA_FROM), pid = str(i, NotifyOpen.EXTRA_PID);
        String tag = str(i, NotifyOpen.EXTRA_TAG);
        int nid = i.getIntExtra(NotifyOpen.EXTRA_NID, 0);
        if (!Notify.isFor(c, i)) { Notify.cancel(c, tag, nid); return; }
        if ("ask".equals(kind)) { notNow(c, name, tag, nid); return; } // Not now on "can I join?"
        Bundle r = android.app.RemoteInput.getResultsFromIntent(i);
        CharSequence typed = r == null ? null : r.getCharSequence(KEY);
        String text = typed == null ? "" : typed.toString().trim();
        if (text.length() > 200) text = text.substring(0, 200); // (as the message dialog cuts it)
        if ("msg".equals(kind)) toPerson(c, name, text);
        else if ("party".equals(kind)) toParty(c, pid, name, text);
    }

    private static void toPerson(Context c, String name, String text) {
        if (name.isEmpty()) return;
        if (text.isEmpty()) { Notify.message(c, name, null, null, true); return; }
        if (Hangout.online(name) && Hangout.tooOld(name)) { // their Yosemite Arcade can't get it: kept here as not delivered
            ChatStore.said(c, name, text, "failed");
            ChatStore.read(c, ChatLog.personKey(name));
            Notify.message(c, name, null, Messages.needsUpdate(java.util.Collections.singletonList(name)), true);
            return;
        }
        boolean sent = false;
        if (Hangout.online(name)) { // they just wrote: their Yosemite Arcade is open
            try { sent = Hangout.send("msg", new JSONObject().put("text", text), name); } catch (Exception ignored) { }
        }
        if (!sent) { // kept until both are on (Outbox): it goes by itself
            Outbox.add(c, name, text);
            ChatStore.read(c, ChatLog.personKey(name));
            Notify.message(c, name, null, "Goes to " + name + " when you're both on.", true);
            return;
        }
        ChatStore.said(c, name, text, "");
        ChatStore.read(c, ChatLog.personKey(name));
        // what of theirs still waited is answered now: no corner card for it later, and it is in the inbox
        for (JSONObject x : Hangout.takeFrom("msg", name)) TogetherData.record(c, Notify.entry("msg", name, x));
        Notify.message(c, name, null, null, true);
        DebugLog.add(c, DebugLog.EVENT, "Replied from a notification");
    }

    private static void toParty(Context c, String pid, String host, String text) {
        if (!Party.in() || !pid.equals(Party.id)) {
            Notify.party(c, pid, host, "", "", "The party is over. Your line wasn't sent.", true);
            return;
        }
        if (!text.isEmpty()) Party.say(text);
        ChatStore.read(c, ChatLog.partyKey(pid));
        Notify.party(c, pid, Party.host, Hangout.me(), text, null, true);
    }

    /** Not now on "Sam asks to join": Sam hears so from the game, which stops waiting on them. */
    private static void notNow(Context c, String name, String tag, int nid) {
        android.app.Activity g = Notify.game();
        if (g instanceof StreamActivity) ((StreamActivity) g).notNow(name);
        Notify.cancel(c, tag, nid);
    }

    private static String str(Intent i, String k) {
        String s = i.getStringExtra(k);
        return s == null ? "" : s;
    }
}
