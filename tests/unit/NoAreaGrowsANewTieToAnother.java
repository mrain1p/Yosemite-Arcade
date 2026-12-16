package com.yosemite.arcade;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The app is one Java package, so the compiler lets any class use any other. The borders between its areas
 * (tests/areas.txt) are kept here instead: any area may use core and ui; every other use of another area's class is
 * a tie, and the ties that exist are listed in tests/area-ties.txt. A change that adds a tie fails here, so an area
 * can't quietly start to depend on another, and core and ui can't start to reach up into features. The list can
 * only get shorter: a tie that is gone must be taken off it.
 *
 * To add a tie on purpose (a feature that really needs another area's class), add its line to area-ties.txt in the
 * same change; the line is then there for whoever reviews it.
 */
public final class NoAreaGrowsANewTieToAnother {

    private static Map<String, String> areas() throws Exception {
        Map<String, String> of = new HashMap<>();
        String area = null;
        for (String line : Files.readAllLines(new File(T.repo(), "tests/areas.txt").toPath())) {
            if (line.startsWith("#") || line.trim().isEmpty()) continue;
            String rest = line;
            if (!line.startsWith(" ")) { area = line.substring(0, line.indexOf(':')); rest = line.substring(line.indexOf(':') + 1); }
            for (String c : rest.trim().split("\\s+")) if (!c.isEmpty()) {
                T.yes(of.put(c, area) == null, c + " is on one line of tests/areas.txt, not two");
            }
        }
        return of;
    }

    /** The source without comments and without the insides of strings: what is left names a class only by using it. */
    static String code(String src) {
        StringBuilder b = new StringBuilder(src.length());
        int n = src.length();
        for (int i = 0; i < n; i++) {
            char c = src.charAt(i);
            if (c == '/' && i + 1 < n && src.charAt(i + 1) == '/') { while (i < n && src.charAt(i) != '\n') i++; b.append('\n'); }
            else if (c == '/' && i + 1 < n && src.charAt(i + 1) == '*') { i = src.indexOf("*/", i + 2); if (i < 0) break; i++; b.append(' '); }
            else if (c == '"' || c == '\'') {
                for (i++; i < n && src.charAt(i) != c; i++) if (src.charAt(i) == '\\') i++;
                b.append(c).append(c);
            } else b.append(c);
        }
        return b.toString();
    }

    private static TreeSet<String> tiesNow(Map<String, String> of, List<String> unfiled) throws Exception {
        TreeSet<String> ties = new TreeSet<>();
        File[] files = new File(T.repo(), "app/java/com/yosemite/arcade").listFiles();
        Pattern word = Pattern.compile("(?<![.\\w])[A-Z][A-Za-z0-9_]*\\b"); // (after a dot it is another class's inner name, as in CodecChoice.Device)
        for (File f : files) {
            if (!f.getName().endsWith(".java")) continue;
            String me = f.getName().substring(0, f.getName().length() - 5);
            String mine = of.get(me);
            if (mine == null) { unfiled.add(me); continue; }
            Matcher m = word.matcher(code(new String(Files.readAllBytes(f.toPath()), "UTF-8")));
            while (m.find()) {
                String theirs = of.get(m.group());
                if (theirs == null || theirs.equals(mine) || theirs.equals("core")) continue; // (core: free to all)
                if (theirs.equals("ui") && !mine.equals("core")) continue;                      // (ui: free to all but core)
                ties.add(mine + " -> " + m.group());
            }
        }
        return ties;
    }

    public static void testEveryClassIsFiledUnderOneArea() throws Exception {
        Map<String, String> of = areas();
        List<String> unfiled = new ArrayList<>();
        tiesNow(of, unfiled);
        T.yes(unfiled.isEmpty(), "every class is in tests/areas.txt; not there: " + unfiled);
        for (String c : of.keySet()) {
            T.yes(new File(T.repo(), "app/java/com/yosemite/arcade/" + c + ".java").isFile(), c + " in tests/areas.txt is a class that exists");
        }
    }

    public static void testNoNewTieAndNoneListedThatIsGone() throws Exception {
        TreeSet<String> listed = new TreeSet<>();
        for (String line : Files.readAllLines(new File(T.repo(), "tests/area-ties.txt").toPath())) {
            if (!line.startsWith("#") && !line.trim().isEmpty()) listed.add(line.trim());
        }
        TreeSet<String> now = tiesNow(areas(), new ArrayList<String>());
        if ("1".equals(System.getProperty("arcade.areas.print"))) for (String t : now) System.out.println("TIE " + t);
        TreeSet<String> added = new TreeSet<>(now), gone = new TreeSet<>(listed);
        added.removeAll(listed);
        gone.removeAll(now);
        T.yes(added.isEmpty(), "no area uses a class of another area that it didn't use before (tests/area-ties.txt). New: " + added);
        T.yes(gone.isEmpty(), "a tie that is gone is taken off tests/area-ties.txt. Gone: " + gone);
    }

    public static void testCommentsAndStringsNameNoClass() {
        T.eq("a = \"\"; b = '';\n  Party.x();", code("a = \"Party\"; b = 'P';// Party\n /* Party */Party.x();"), "only real uses are left");
    }
}
