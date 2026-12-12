package com.yosemite.arcade;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * A note a screen gives in its own onResume (SetupTips.show after a game: 2.4 GHz Wi-Fi, surround sound;
 * PartyService.sayEnded: how a held game ended while you were away) went to Android's own toast, short and maybe
 * unseen on a TV: at that moment the screen has no window focus yet and PlayingWatch has not heard of it, so
 * Toasts.activity found no screen in front. The screen is marked in front (TvActivity.front) first thing in
 * onResume, and Toasts takes that mark as "this screen is in front". Activity is a View-world class, so this reads
 * the sources.
 */
public final class ANoteGivenAsAScreenComesBackSitsOnIt {

    private static String read(String name) throws Exception {
        File f = new File(T.repo(), "app/java/com/yosemite/arcade/" + name);
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replace("\r", "");
    }

    private static String method(String src, String head) {
        int at = src.indexOf(head);
        T.yes(at > 0, head + " found");
        return src.substring(at, src.indexOf("\n    }\n", at));
    }

    public static void testAScreenMarkedInFrontIsTheNotesScreen() throws Exception {
        String activity = method(read("Toasts.java"), "private static Activity activity(Context c)");
        T.yes(activity.contains("a == TvActivity.front()"), "the screen TvActivity marked in front takes its own note");
    }

    public static void testTheMarkComesBeforeTheNotesOnResumeGives() throws Exception {
        String resume = method(read("TvActivity.java"), "protected void onResume()");
        int mark = resume.indexOf("front = new java.lang.ref.WeakReference<>(this);");
        T.yes(mark > 0, "onResume marks the screen in front");
        for (String note : new String[]{"SetupTips.show(this)", "PartyService.sayEnded(this)"}) {
            int at = resume.indexOf(note);
            T.yes(at > mark, note + " comes after the mark");
        }
    }
}
