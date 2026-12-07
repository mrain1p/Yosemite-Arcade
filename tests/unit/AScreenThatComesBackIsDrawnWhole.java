package com.yosemite.arcade;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * On a phone, a screen that was behind another while the phone turned came back (Back) with the lower part of its
 * window black, its page laid out right, until something on it moved: the frames it drew while Android was still
 * bringing it in stayed on screen cut off. Every screen (TvActivity) draws once more when it is in
 * (onEnterAnimationComplete), in the hand only: a TV draws as it always did.
 */
public final class AScreenThatComesBackIsDrawnWhole {

    public static void testEveryScreenDrawsAgainOnceItIsIn() throws Exception {
        File f = new File(T.repo(), "app/java/com/yosemite/arcade/TvActivity.java");
        String src = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replace("\r", "");
        int at = src.indexOf("public void onEnterAnimationComplete()");
        T.yes(at > 0, "TvActivity hears that its window is in");
        String body = src.substring(at, src.indexOf("\n    }\n", at));
        T.yes(body.contains("super.onEnterAnimationComplete()"), "Android's own handling kept");
        T.yes(body.contains("Device.touch(this)") && body.contains("getDecorView().invalidate()"),
                "in the hand the whole window is drawn once more");
    }
}
