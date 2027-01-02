package com.yosemite.arcade;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 0.27.97 on a TV (2027-01-01): "Download and install" was disabled while it downloaded. Android takes the highlight
 * off a disabled view, so it jumped to "Your profile" in the list, and after allowing the install and pressing Back,
 * Right opened the profile instead of reaching Install. The button is dimmed now, and UpdateFlow ignores a press.
 */
public class TheUpdateButtonKeepsTheHighlight {

    public static void testItIsNeverDisabled() throws Exception {
        String s = read("SettingsAbout.java");
        T.yes(s.contains("dim(installButton, UpdateFlow.downloading())"), "a page built during a download dims the button");
        T.no(s.contains("installButton.setEnabled("), "the install button is never disabled: a disabled view loses the highlight");
    }

    public static void testAPressWhileItDownloadsDoesNothing() throws Exception {
        String s = read("UpdateFlow.java");
        int asks = s.indexOf("if (downloading) return;"), starts = s.indexOf("new Thread(");
        T.yes(asks > 0 && starts > asks, "a second press is ignored before another download starts");
    }

    private static String read(String name) throws Exception {
        return new String(Files.readAllBytes(new File(T.repo(), "app/java/com/yosemite/arcade/" + name).toPath()), StandardCharsets.UTF_8);
    }
}
