package com.yosemite.arcade;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * A note that can be taken back ("Removed from favorites · hold OK to undo") is placed again when it follows you to
 * the next screen or onto a dialog (Toasts.reattach: every onResume, Dlg's onStart and onStop). Placing it
 * again took its undo away, so its words still said "hold OK to undo" while holding OK (or a tap on it) did nothing.
 * The same note placed again keeps what it offers, and by finger its new pill answers a tap. The pill is a View, so
 * this reads Toasts.place itself.
 */
public final class AnUndoNotePlacedAgainStillUndoes {

    private static String method(String head) throws Exception {
        File f = new File(T.repo(), "app/java/com/yosemite/arcade/Toasts.java");
        String src = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replace("\r", "");
        int at = src.indexOf(head);
        T.yes(at > 0, head + " found");
        return src.substring(at, src.indexOf("\n    }\n", at));
    }

    public static void testTheSameNoteKeepsItsOfferAcrossBeingPlacedAgain() throws Exception {
        String place = method("private static void place(");
        int same = place.indexOf("boolean same ="), kept = place.indexOf("same ? offer : null"),
                gone = place.indexOf("hide(false);", same), back = place.indexOf("offer = carried;");
        T.yes(same > 0 && kept > same, "the offer is taken aside only for the same note");
        T.yes(gone > kept, "taken aside before hide(false) clears it");
        T.yes(back > gone, "and given back to the note once it is up again");
        T.yes(place.indexOf("tapTakes(a);", back) > back, "its new pill answers a tap again");
    }

    public static void testAnotherNoteTakesNoOfferAlong() throws Exception {
        String place = method("private static void place(");
        T.yes(place.contains("Runnable carried = same ? offer : null;"), "a different note starts with no undo");
    }

    public static void testHideStillEndsTheOffer() throws Exception {
        T.yes(method("private static void hide(boolean fade)").contains("offer = null;"),
                "a note that goes (its time is up, the undo was taken) takes its offer with it");
    }
}
