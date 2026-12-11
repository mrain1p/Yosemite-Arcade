package com.yosemite.arcade;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Names and text that come from RomM, the stream server or GitHub are read with RommApi.str, never optString.
 * On Android, optString(key) and optString(key, fallback) answer the word "null" for a JSON null (the fallback is
 * never used), so a game without a name read "null" and a guest without a name read "null is player 2".
 * Checked on the source: every such read in a moved-over file, not only the ones a test happens to run (the PC's
 * org.json stand-in answers "null" the same way).
 * Only the files already moved over are checked: others still have such reads (mostly the app's own messages
 * between devices, which always carry the field). Add a file here once it is moved over.
 */
public final class ServerTextIsReadThroughRommApiStr {

    private static final String[] CHECKED = {"GameActivity", "RoomLink", "Updates", "StreamSession", "Library", "Favorites", "QuickActions"};
    private static final Pattern RAW = Pattern.compile(
            "\\.optString\\(\"(name|username|sender|message|text|body|label|rom_name|tag_name|html_url|browser_download_url"
                    + "|platform_display_name|platform_name|emulator)\"");

    public static void testNoRawServerTextReadsInTheMovedFiles() throws Exception {
        List<String> found = new ArrayList<>();
        for (String name : CHECKED) {
            File f = new File(T.repo(), "app/java/com/yosemite/arcade/" + name + ".java");
            String[] lines = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\n");
            for (int i = 0; i < lines.length; i++) {
                Matcher m = RAW.matcher(lines[i]);
                if (m.find()) found.add(name + ".java:" + (i + 1) + " " + m.group());
            }
        }
        T.eq("[]", found.toString(), "server text read with optString instead of RommApi.str");
    }

    /** The guard itself sees a raw read, with or without a fallback. */
    public static void testTheGuardSeesARawRead() {
        T.yes(RAW.matcher("String who = v.optString(\"username\", \"Someone\");").find(), "with a fallback");
        T.yes(RAW.matcher("ui.text(rom.optString(\"name\"), 28)").find(), "without one");
        T.no(RAW.matcher("RommApi.str(v, \"username\", \"Someone\")").find(), "the safe read");
        T.no(RAW.matcher("v.optString(\"publicId\")").find(), "an id is not shown text");
    }
}
