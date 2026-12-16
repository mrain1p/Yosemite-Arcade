package com.yosemite.arcade;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Every web view of the app shares one page process (Android 8+). When Android ends that process (memory on a small
 * TV, a web view update), each web view's client is asked onRenderProcessGone, and ONE that doesn't answer closes the
 * whole app. Until 2026-12-15 the party's call page, the trailer player and the device check's test page didn't:
 * in a party, whose call page lives through its games, the app closed in the middle of a game.
 *
 * So: a class that makes a web view answers it. Read from the sources, since no test here can end a page process.
 */
public final class EveryWebViewAnswersItsPageProcessEnding {

    private static List<File> sources() {
        File[] all = new File(T.repo(), "app/java/com/yosemite/arcade").listFiles((d, n) -> n.endsWith(".java"));
        T.yes(all != null && all.length > 100, "the app's sources are where they were");
        List<File> out = new ArrayList<>();
        for (File f : all) out.add(f);
        return out;
    }

    private static String text(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    public static void testAClassThatMakesAWebViewAnswersItsProcessEnding() throws Exception {
        List<String> makers = new ArrayList<>(), silent = new ArrayList<>();
        for (File f : sources()) {
            String s = text(f);
            if (!s.contains("new WebView(")) continue;
            makers.add(f.getName());
            if (!s.contains("boolean onRenderProcessGone(")) silent.add(f.getName());
        }
        T.yes(makers.size() >= 5, "the web views are found at all (the website, the touch controller, the party call, "
                + "the trailer, the device check): " + makers);
        T.eq("[]", silent.toString(), "a web view with no onRenderProcessGone closes the app when the page process ends");
    }

    public static void testAnAnswerNeverLeavesItToAndroid() throws Exception {
        // "return false" (or super's answer) is the same as no answer: Android then ends the app
        for (File f : sources()) {
            String s = text(f);
            int at = s.indexOf("boolean onRenderProcessGone(");
            while (at >= 0) {
                int end = s.indexOf("\n            }", at); // the method's own closing brace, at the client's depth
                String body = end < 0 ? s.substring(at) : s.substring(at, end);
                T.no(body.contains("return false") || body.contains("super.onRenderProcessGone"),
                        f.getName() + " leaves a page process's end to Android, which closes the app");
                at = s.indexOf("boolean onRenderProcessGone(", at + 1);
            }
        }
    }
}
