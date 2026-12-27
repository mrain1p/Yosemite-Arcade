package com.yosemite.arcade;

import java.util.Arrays;
import java.util.List;

/**
 * A screen left open under Settings or Who's playing comes back after a server or person switch. Each screen says
 * what happens to it then: it shows one server's games and closes (ofOneLibrary), it shows one person's things and
 * builds itself again or closes (whoChanged), or it is listed here as holding nothing of a person or server.
 * Review 2026-12-26 (16): Play together kept the last server's address, showed the last person's face, and asked the
 * old server for the new server's game. A new screen fails this test until it is put in one of the three.
 */
public class EveryScreenSaysWhatASwitchDoesToIt {
    /** Screens that hold nothing of one person or server past their own flow, and why. */
    private static final List<String> NOTHING_KEPT = Arrays.asList(
            "ConnectionTestActivity",  // measures the connection it is opened with, once
            "ControllerTestActivity",  // the controller in the hand
            "DebugActivity",           // the event log
            "DeviceCheckActivity",     // this device's own abilities
            "FaceActivity",            // opened and closed inside one person's profile
            "InviteActivity",          // carries its own server through its steps (stepServer)
            "JoinActivity",            // a guest's way in: no person of this device
            "LibraryActivity",         // draws the new server's library by itself (onResume)
            "LicencesActivity",
            "PartyActivity",           // a switch leaves the party first: closes with no party (onResume)
            "PopupsActivity",
            "ProfilesActivity",        // the switch itself
            "ScreenEdgesActivity",
            "ServersActivity",         // the switch itself
            "SettingsActivity",        // the switch itself; builds its pages again on return
            "SignInActivity",          // tied to the server it was opened for (here())
            "StartActivity",           // decides who and where at every start
            "WelcomeActivity");

    public static void testEveryScreenIsInOneOfTheThree() {
        java.io.File[] files = new java.io.File(T.repo(), Src.DIR).listFiles();
        int seen = 0;
        for (java.io.File f : files == null ? new java.io.File[0] : files) {
            String n = f.getName();
            if (!n.endsWith(".java")) continue;
            String src = Src.read(n);
            if (!src.contains(" extends TvActivity")) continue;
            seen++;
            String name = n.substring(0, n.length() - 5);
            boolean library = src.contains("protected boolean ofOneLibrary() { return true; }");
            boolean person = src.contains("protected void whoChanged()");
            T.yes(library || person || NOTHING_KEPT.contains(name), name + " doesn't say what a server or person switch does to it");
            T.no((library || person) && NOTHING_KEPT.contains(name), name + " is listed as keeping nothing, and says otherwise");
        }
        T.yes(seen >= 20, "the screens were found (" + seen + ")");
    }

    public static void testPlayTogetherIsMadeAgainAndAConversationCloses() {
        T.yes(Src.read("TogetherActivity.java").contains("protected void whoChanged() { recreate(); }"), "Play together");
        T.yes(Src.read("ChatActivity.java").contains("protected void whoChanged() { finish(); }"), "a conversation");
    }

    public static void testOnlyAChangeCounts() {
        T.no(TvActivity.whoMoved("s1|p1", "s1|p1"), "the same person on the same server");
        T.yes(TvActivity.whoMoved("s1|p1", "s2|p1"), "another server");
        T.yes(TvActivity.whoMoved("s1|p1", "s1|p2"), "another person");
        T.yes(TvActivity.whoMoved("s1|p1", ""), "nobody");
        T.no(TvActivity.whoMoved(null, "s1|p1"), "a screen that was never built");
    }
}
