package com.yosemite.arcade;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Look.java is the one place a colour is chosen, and the web pages that ship with the app carry its colours as a
 * block of CSS variables that tools/colours.py writes. Until 0.27.96 every page had them typed in by hand, and they
 * had drifted: lavender was #C08CFF in the app, #C9A7FF on the touch controller and #D7C2FB on the site; a raised
 * surface #2A2534 in the app and #2A2435 on three pages. So:
 * <ul>
 * <li>each page's block is exactly what Look.java says today (a colour changed there and not written out fails);</li>
 * <li>no page, and no page of the site under docs/, holds a colour that is neither one of Look's nor listed with
 * its reason in tests/colours-known.txt;</li>
 * <li>the pages in the app never type in a colour of the accent family: they name its variable, so
 * Settings > Accent color reaches them (Look.webAccent sets those variables inside the app).</li>
 * </ul>
 */
public final class WebPagesTakeTheirColoursFromLook {
    private static final String[] PAGES = {"phone.html", "touchpad.html", "call.html", "friend.html"};
    private static final String START = "/* colours: written by tools/colours.py from Look.java.", END = "/* end of the colours from Look.java */";

    private static final String ACCENTS = "/* accents: written by tools/colours.py", ACCENTS_END = "/* end of the accents */";

    /** One colour constant of Look.java: its name, its value, and whether the accent setting changes it. */
    private static final class C {
        final String name; final int value; final boolean follows;
        C(String n, int v, boolean f) { name = n; value = v; follows = f; }
        String var() { return "--" + name.toLowerCase().replace('_', '-'); }
        String rgb() { return String.format("%06X", value & 0xFFFFFF); }
    }

    private static String read(String path) throws Exception {
        File f = new File(T.repo(), path);
        T.yes(f.isFile(), "found " + path);
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static List<C> look() throws Exception {
        String src = read("app/java/com/yosemite/arcade/Look.java");
        int a = src.indexOf("// ---- surfaces and text"), b = src.indexOf("static int alpha(");
        T.yes(a > 0 && b > a, "Look.java still has its colour section (tools/colours.py reads the same part)");
        List<C> out = new ArrayList<>();
        for (String statement : src.substring(a, b).split(";")) {
            boolean follows = Pattern.compile("\\bstatic\\s+int\\b").matcher(statement).find(); // (not "static final int")
            Matcher m = Pattern.compile("\\b([A-Z][A-Z0-9_]*)\\s*=\\s*0x([0-9A-Fa-f]{8})\\b").matcher(statement);
            while (m.find()) out.add(new C(m.group(1), (int) Long.parseLong(m.group(2), 16), follows));
        }
        T.yes(out.size() >= 40, "Look.java's colours were found (" + out.size() + ")");
        return out;
    }

    private static String css(int v) {
        int a = v >>> 24;
        if (a == 255) return String.format("#%06X", v & 0xFFFFFF);
        String alpha = String.format(java.util.Locale.ROOT, "%.3f", a / 255.0).replaceAll("0+$", "").replaceAll("\\.$", "");
        return "rgba(" + (v >> 16 & 255) + "," + (v >> 8 & 255) + "," + (v & 255) + "," + alpha + ")";
    }

    /** The variables a page's block should hold, in order: name to value. */
    private static Map<String, String> expected(List<C> look) {
        Map<String, String> want = new LinkedHashMap<>();
        for (C c : look) {
            want.put(c.var(), css(c.value));
            if (c.follows && c.value >>> 24 == 255) want.put(c.var() + "-rgb", (c.value >> 16 & 255) + "," + (c.value >> 8 & 255) + "," + (c.value & 255));
        }
        return want;
    }

    private static String block(String page, String s) {
        int a = s.indexOf(START), b = s.indexOf(END);
        T.yes(a >= 0 && b > a, page + " has its colour block (the two marker comments; python tools/colours.py writes between them)");
        return s.substring(a, b);
    }

    public static void testEveryPagesBlockIsWhatLookSays() throws Exception {
        String want = expected(look()).toString();
        for (String page : PAGES) {
            String blk = block(page, read("app/assets/" + page));
            Map<String, String> got = new LinkedHashMap<>();
            Matcher m = Pattern.compile("(--[a-z0-9-]+):([^;]+);").matcher(blk);
            while (m.find()) got.put(m.group(1), m.group(2).trim());
            T.eq(want, got.toString(), page + "'s colours are not Look.java's: run  python tools/colours.py  (never edit the block by hand)");
        }
    }

    /** Every colour written in a text, as RRGGBB: #RGB, #RRGGBB, #RRGGBBAA, rgb(r,g,b) and rgba(r,g,b,a). */
    private static Set<String> coloursIn(String s) {
        Set<String> out = new TreeSet<>();
        Matcher h = Pattern.compile("(?<![\\w&])#([0-9A-Fa-f]{8}|[0-9A-Fa-f]{6}|[0-9A-Fa-f]{3})(?![\\w-])").matcher(s);
        while (h.find()) {
            String x = h.group(1).toUpperCase();
            if (x.length() == 3) x = "" + x.charAt(0) + x.charAt(0) + x.charAt(1) + x.charAt(1) + x.charAt(2) + x.charAt(2);
            out.add(x.substring(0, 6));
        }
        Matcher r = Pattern.compile("rgba?\\(\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})\\s*,\\s*(\\d{1,3})").matcher(s);
        while (r.find()) out.add(String.format("%02X%02X%02X", Integer.parseInt(r.group(1)), Integer.parseInt(r.group(2)), Integer.parseInt(r.group(3))));
        return out;
    }

    /** tests/colours-known.txt: "file or folder/ | #RRGGBB | why", one colour a page keeps that Look.java does not have. */
    private static Set<String> known() throws Exception {
        Set<String> out = new LinkedHashSet<>();
        for (String line : read("tests/colours-known.txt").split("\n")) {
            if (line.trim().isEmpty() || line.startsWith("#")) continue;
            String[] p = line.split("\\|", 3);
            T.yes(p.length == 3 && p[1].trim().matches("#[0-9A-F]{6}") && p[2].trim().length() >= 12,
                    "tests/colours-known.txt: a line is 'file | #RRGGBB | why it is not one of Look.java's': " + line);
            T.yes(out.add(p[0].trim() + " " + p[1].trim().substring(1)), "tests/colours-known.txt lists a colour twice: " + line);
        }
        return out;
    }

    /** The line of the list that covers this colour in this file (the file itself, or a folder it is in: "docs/"), or null. */
    private static String knownFor(Set<String> known, String file, String colour) {
        for (String k : known) {
            String where = k.substring(0, k.indexOf(' '));
            if (!k.endsWith(" " + colour)) continue;
            if (where.equals(file) || (where.endsWith("/") && file.startsWith(where))) return k;
        }
        return null;
    }

    private static List<String> sitePages() {
        List<String> out = new ArrayList<>();
        out.add("docs/index.html");
        File[] guide = new File(T.repo(), "docs/guide").listFiles((d, n) -> n.endsWith(".html") || n.endsWith(".css"));
        T.yes(guide != null && guide.length > 0, "the guide's pages are there");
        java.util.Arrays.sort(guide);
        for (File f : guide) out.add("docs/guide/" + f.getName());
        return out;
    }

    public static void testNoPageHoldsAColourOfItsOwnUnlessListed() throws Exception {
        List<C> look = look();
        Set<String> ours = new TreeSet<>(), accent = new TreeSet<>();
        for (C c : look) { ours.add(c.rgb()); if (c.follows) accent.add(c.rgb()); }
        ours.add("000000");
        Set<String> known = known(), used = new TreeSet<>();
        List<String> wrong = new ArrayList<>();
        List<String> files = new ArrayList<>();
        for (String page : PAGES) files.add("app/assets/" + page);
        files.addAll(sitePages());
        for (String file : files) {
            String s = read(file);
            boolean inApp = file.startsWith("app/");
            if (inApp) {
                s = s.substring(0, s.indexOf(START)) + s.substring(s.indexOf(END));
                int from = s.indexOf(ACCENTS), to = s.indexOf(ACCENTS_END);
                if (from >= 0 && to > from) s = s.substring(0, from) + s.substring(to);
                // the browser's own bar is coloured from a tag that cannot read a variable
                s = s.replaceAll("<meta name=\"theme-color\" content=\"#0C0B0F\">", "");
            }
            for (String c : coloursIn(s)) {
                String key = knownFor(known, file, c);
                if (key != null) { used.add(key); continue; }
                if (inApp && accent.contains(c)) wrong.add(file + ": #" + c + " is typed in; it is one of the accent's, so name its variable (var(--accent), var(--lavender), rgba(var(--accent-rgb),.4): the accent setting changes it)");
                else if (!ours.contains(c)) wrong.add(file + ": #" + c + " is not one of Look.java's colours (use one of its variables, or list it with its reason in tests/colours-known.txt)");
            }
        }
        for (String k : known) if (!used.contains(k)) wrong.add("tests/colours-known.txt still lists " + k.replace(" ", " | #") + ", which that file no longer uses: take the line out");
        T.eq("", String.join("\n", wrong), "colours that drifted from Look.java");
    }

    /** A phone's own browser has no Look.webAccent: phone.html carries every accent of the setting, with the app's own steps. */
    public static void testThePhonePageKnowsEveryAccentOfTheSetting() throws Exception {
        String s = read("app/assets/phone.html");
        int from = s.indexOf(ACCENTS), to = s.indexOf(ACCENTS_END);
        T.yes(from > 0 && to > from, "phone.html has its accents block");
        Map<String, String> got = new LinkedHashMap<>();
        Matcher m = Pattern.compile(":root\\[data-accent=\"(\\w+)\"\\] \\{([^}]*)\\}").matcher(s.substring(from, to));
        while (m.find()) got.put(m.group(1), vars(m.group(2), "(--[a-z0-9-]+):([^;]+);"));
        T.eq(UiPrefs.ACCENT_IDS.length - 1, got.size(), "every accent but purple, which the page starts with");
        try {
            for (int i = 1; i < UiPrefs.ACCENT_IDS.length; i++) {
                Look.applyAccent(UiPrefs.ACCENT_COLORS[i]);
                T.eq(vars(Look.webAccent(), "setProperty\\('(--[a-z0-9-]+)','([^']+)'\\)"), got.get(UiPrefs.ACCENT_IDS[i]),
                        "phone.html's " + UiPrefs.ACCENT_IDS[i] + " is not the app's: run  python tools/colours.py");
            }
        } finally { Look.applyAccent(UiPrefs.ACCENT_COLORS[0]); }
        T.yes(read("app/java/com/yosemite/arcade/PhoneHub.java").contains("o.put(\"accent\", UiPrefs.accentId("), "the TV's own page is told the accent");
        T.yes(read("app/java/com/yosemite/arcade/StreamParty.java").contains("\"&ac=\" + UiPrefs.accentId("), "the server's page is told it in the link");
    }

    private static String vars(String s, String pattern) {
        Map<String, String> out = new java.util.TreeMap<>();
        Matcher m = Pattern.compile(pattern).matcher(s);
        while (m.find()) out.put(m.group(1), m.group(2).trim());
        return out.toString();
    }

    /** Inside the app the accent setting reaches a page through Look.webAccent: it sets the block's accent variables, all of them. */
    public static void testTheAccentSettingSetsEveryAccentVariable() throws Exception {
        Set<String> want = new TreeSet<>();
        for (C c : look()) if (c.follows) { want.add(c.var()); if (c.value >>> 24 == 255) want.add(c.var() + "-rgb"); }
        Set<String> got = new TreeSet<>();
        String js = Look.webAccent();
        Matcher m = Pattern.compile("setProperty\\('(--[a-z0-9-]+)','([^']+)'\\)").matcher(js);
        while (m.find()) got.add(m.group(1));
        T.eq(want.toString(), got.toString(), "Look.webAccent sets the variables of the colours that follow the accent setting");
        T.yes(js.contains("setProperty('--accent','" + css(Look.ACCENT) + "')"), "with the accent as it is now: " + js);
        for (String[] page : new String[][]{{"TouchFace", "touchpad.html"}, {"PartyCall", "call.html"}}) {
            T.yes(read("app/java/com/yosemite/arcade/" + page[0] + ".java").contains("Look.webAccent()"), page[0] + " hands " + page[1] + " the accent");
        }
    }
}
