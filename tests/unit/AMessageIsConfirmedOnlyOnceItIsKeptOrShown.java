package com.yosemite.arcade;

/**
 * The receipt a message's writer waits for means "it is kept, or a screen showed it". A TV sent it the moment the
 * message arrived, before anything had it: one that then waited for a screen and was dropped (more than ten waiting,
 * fifteen minutes, the app closed) was lost while its writer read "delivered" (review 2026-12-26, 8). A phone keeps
 * every message in its chat history first, so it still answers at once.
 */
public class AMessageIsConfirmedOnlyOnceItIsKeptOrShown {
    public static void testATvWaitsAndAPhoneDoesNot() {
        T.yes(Hangout.receiptWaits(false), "a TV keeps nothing of a message by itself");
        T.no(Hangout.receiptWaits(true), "a phone has it in its chat history already");
    }

    public static void testTheReceiptFollowsTheKeeping() {
        String deliver = Src.part(Src.read("Hangout.java"), "private static void deliver(String type, String from, JSONObject m)", "\n    }\n");
        T.yes(Src.before(deliver, "ChatStore.heard(app, from", "if (ack) {"), "after the chat history has it");
        T.yes(deliver.contains("if (l.message(type, from, m)) { taken(m); return; }"), "a screen took it: now the writer hears");
        T.no(deliver.contains("if (m.optBoolean(\"ack\") && !wid.isEmpty()) try { send(\"got\""), "never on arrival alone");
    }

    public static void testAMessageDroppedUnseenIsNeverConfirmed() {
        String s = Src.read("Hangout.java");
        T.yes(s.contains("gotOwed.remove(((JSONObject) waiting.remove(0)[2]).optString(\"wid\"))"), "pushed out by newer ones");
        T.yes(s.contains("{ it.remove(); gotOwed.remove(((JSONObject) w[2]).optString(\"wid\")); continue; }"), "waited too long");
        T.yes(s.contains("private static void forgetWaiting() { waiting.clear(); gotOwed.clear(); }"), "another person or server");
    }

    public static void testOneTakenLaterIsConfirmedThen() {
        String drain = Src.part(Src.read("Hangout.java"), "static void drain(Listener l)", "\n    }\n");
        T.yes(Src.before(drain, "it.remove();\n                taken((JSONObject) w[2]);", "Notify.taken("), "handed to a screen from the waiting list");
    }
}
