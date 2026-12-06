package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A phone pad's key ("key:f9") becomes an X11 key number in two places: StreamInput.keysym, for presses the TV
 * passes on, and phone.html's KEYSYM plus keysym(), for a phone on the stream server's https page, which talks to
 * the stream without the TV. Both copies stay (the server's page can't ask the TV for the table); this keeps them
 * the same, name for name and number for number. tests/pads/check_faces.py only checks that a face's key names are
 * in both, and only when run by hand.
 */
public final class ThePhonePageAndTheAppKnowTheSameKeys {

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), path).toPath()), StandardCharsets.UTF_8);
    }

    /** The page's KEYSYM table: name -> number. */
    private static Map<String, Integer> pageTable() throws Exception {
        Matcher m = Pattern.compile("var KEYSYM = \\{(.*?)\\};", Pattern.DOTALL).matcher(read("app/assets/phone.html"));
        T.yes(m.find(), "phone.html has `var KEYSYM = {...};`");
        Map<String, Integer> t = new LinkedHashMap<>();
        Matcher e = Pattern.compile("'?([A-Za-z0-9_]+)'?\\s*:\\s*0x([0-9A-Fa-f]+)").matcher(m.group(1));
        while (e.find()) t.put(e.group(1), Integer.parseInt(e.group(2), 16));
        T.yes(t.size() > 10, "read the page's KEYSYM entries, got " + t.keySet());
        return t;
    }

    /** The characters keysym(k) in the page sends as themselves: the character class in its pattern. */
    private static Pattern pageCharacters() throws Exception {
        Matcher m = Pattern.compile("function keysym\\(k\\) \\{[^\\n]*?/(\\[[^\\]]+\\])/").matcher(read("app/assets/phone.html"));
        T.yes(m.find(), "phone.html's keysym(k) has a /[...]/ pattern for single characters");
        return Pattern.compile(m.group(1));
    }

    /** What the page sends for this name, as its keysym(k) works it out. */
    private static int page(Map<String, Integer> table, Pattern chars, String k) {
        Integer n = table.get(k);
        if (n != null && n != 0) return n;
        return k.length() == 1 && chars.matcher(k).find() ? k.charAt(0) : 0;
    }

    /** The names StreamInput.keysym has a case for. */
    private static Set<String> appNames() throws Exception {
        String src = read("app/java/com/yosemite/arcade/StreamInput.java");
        int at = src.indexOf("static int keysym(String name)");
        T.yes(at >= 0, "StreamInput.java has keysym(String name)");
        String body = src.substring(at, src.indexOf("return 0;", at));
        Set<String> names = new LinkedHashSet<>();
        Matcher c = Pattern.compile("case \"([^\"]+)\"").matcher(body);
        while (c.find()) names.add(c.group(1));
        T.yes(names.size() > 10, "read StreamInput.keysym's cases, got " + names);
        return names;
    }

    public static void testEveryNameThePageKnowsMeansTheSameKeyInTheApp() throws Exception {
        Map<String, Integer> table = pageTable();
        for (Map.Entry<String, Integer> e : table.entrySet()) {
            T.eq(String.format("0x%x", e.getValue()), String.format("0x%x", StreamInput.keysym(e.getKey())),
                    "key \"" + e.getKey() + "\" (expected: phone.html KEYSYM, was: StreamInput.keysym)");
        }
    }

    public static void testEveryNameTheAppKnowsThePageKnowsToo() throws Exception {
        Map<String, Integer> table = pageTable();
        Pattern chars = pageCharacters();
        for (String n : appNames()) {
            T.eq(String.format("0x%x", StreamInput.keysym(n)), String.format("0x%x", page(table, chars, n)),
                    "key \"" + n + "\" (expected: StreamInput.keysym, was: phone.html keysym)");
        }
    }

    /** Letters, digits and the keypad's * # - = go as themselves on both paths; nothing else does. */
    public static void testSingleCharactersAreTheSameOnBothPaths() throws Exception {
        Map<String, Integer> table = pageTable();
        Pattern chars = pageCharacters();
        for (char ch = 0x20; ch <= 0x7e; ch++) {
            String k = String.valueOf(ch);
            T.eq(String.format("0x%x", StreamInput.keysym(k)), String.format("0x%x", page(table, chars, k)),
                    "key \"" + k + "\" (expected: StreamInput.keysym, was: phone.html keysym)");
        }
    }
}
