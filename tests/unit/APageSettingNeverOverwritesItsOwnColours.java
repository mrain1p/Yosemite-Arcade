package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A page that sets a CSS variable from script (the controller's Brightness: setProperty on <html>) must never pick a
 * name its own :root already uses: the inline value wins over the stylesheet's everywhere. Until 0.27.86 the phone
 * page's Brightness was "--dim", also its grey text colour, so every grey word (hints, labels, the code line) took
 * "1" as a colour and lost its grey.
 */
public final class APageSettingNeverOverwritesItsOwnColours {

    public static void testNoPageSetsANameItsStylesheetDefines() throws Exception {
        java.io.File[] pages = new java.io.File(T.repo(), "app/assets").listFiles((d, n) -> n.endsWith(".html"));
        T.yes(pages != null && pages.length > 0, "the pages are there");
        int set = 0;
        for (java.io.File f : pages) {
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            Set<String> defined = new HashSet<>();
            Matcher root = Pattern.compile(":root\\s*\\{([^}]*)\\}").matcher(s);
            while (root.find()) {
                Matcher v = Pattern.compile("(--[\\w-]+)\\s*:").matcher(root.group(1));
                while (v.find()) defined.add(v.group(1));
            }
            Matcher sp = Pattern.compile("setProperty\\(\\s*'(--[\\w-]+)'").matcher(s);
            while (sp.find()) {
                set++;
                T.yes(!defined.contains(sp.group(1)), f.getName() + " sets " + sp.group(1) + ", which its :root already defines");
            }
        }
        T.yes(set > 0, "some page sets a variable (the test still looks at something)");
    }

}
