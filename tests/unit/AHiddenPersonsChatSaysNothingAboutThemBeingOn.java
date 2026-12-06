package com.yosemite.arcade;

/**
 * A conversation with someone set to Hidden: the header says "Not on now" whether they are or not, so the word under
 * my lines must not say it either ("Waiting for Sam" turning "Sent" the moment Sam opens the app). Before 2026-12-06
 * it did. "Not delivered" still shows.
 */
public class AHiddenPersonsChatSaysNothingAboutThemBeingOn {

    public static void testWaitingOrSentSaysNothingForAHiddenPerson() {
        T.eq("", ChatLog.stateWord("waiting", "Sam", true), "no 'Waiting for'");
        T.eq("", ChatLog.stateWord("sent", "Sam", true), "no 'Sent'");
        T.eq("", ChatLog.stateWord("", "Sam", true), "a line that went at once: nothing, as for everyone");
    }

    public static void testANotDeliveredLineStillSaysSo() {
        T.eq("Not delivered", ChatLog.stateWord("failed", "Sam", true), "a failure is the sender's to know");
    }

    public static void testSomeoneNotHiddenIsShownAsBefore() {
        T.eq("Waiting for Sam", ChatLog.stateWord("waiting", "Sam", false), "waiting");
        T.eq("Sent", ChatLog.stateWord("sent", "Sam", false), "sent");
    }
}
