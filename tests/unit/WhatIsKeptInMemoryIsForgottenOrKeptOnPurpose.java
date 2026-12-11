package com.yosemite.arcade;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rule 12 (docs/architecture.md, docs/people.md): a server switch, a sign-out and a sign-in as someone else keep the
 * process, so everything the app keeps in memory by game id, by person or by server has to be cleared then
 * (Who.forgetKept). Nothing checked that a new static cache was added there: it would show the last person's or the
 * last server's things to the next one, and nobody would see it in a review of the change that added it.
 *
 * So every static field that holds state is said once in tests/unit/kept-in-memory.txt as forgotten (and where),
 * kept on purpose (and why) or open (nothing clears it yet), and this test reads the app's source for them:
 *   - a field that is not in the list fails, so a new one is thought about before it ships;
 *   - a line whose field is gone fails, so the list can't go stale;
 *   - "forgotten: Class.method" is checked: the method names the field, and it is Who.forgetKept or Who.forgetKept
 *     calls it ("A.forget via B.forget": Who.forgetKept calls B.forget, which calls A.forget, which names the field);
 *   - "kept:" and "open:" are a person's word, not checked; the open ones are counted and printed.
 *
 * What counts as a static field that holds state (the scan reads declarations, it compiles nothing):
 *   - every static field that is not final;
 *   - a static final field, unless its type holds nothing: a primitive or its box, a String, a Pattern, an Icon, an
 *     Object (a lock or a tag), code (Runnable, Comparator, TimeInterpolator, ActivityLifecycleCallbacks, and any
 *     interface the app declares, by its simple name), what only runs code (Handler, Executor, ExecutorService,
 *     ScheduledExecutorService), Random, SecureRandom, ParcelUuid (HOLDS_NOTHING);
 *   - a static final array only when it is made empty to be filled (new int[4][2]); one written out as a table
 *     (= {...} or = new String[] {...}) is a constant.
 * So a Map, List, Set, LruCache, SparseArray, Atomic*, StringBuilder and the like are in, and so is a static final
 * object of one of the app's own classes (Listeners, OneAsk, ...): a new type fails until its field has a line.
 * Left out on purpose: fields of local and anonymous classes (Java 8 allows no static state there), and what an
 * object reached from a static field holds in its own fields (its static field stands for it).
 * A nested class's field is named Outer.Inner.field; a field of an interface is static and final as Java has it.
 */
public final class WhatIsKeptInMemoryIsForgottenOrKeptOnPurpose {

    private static final String SRC = "app/java/com/yosemite/arcade", LIST = "tests/unit/kept-in-memory.txt";
    private static final String FORGET = "Who.forgetKept";

    /** Types of a static final field that hold nothing of a person, a server or a game (by simple name). */
    private static final Set<String> HOLDS_NOTHING = new HashSet<>(Arrays.asList(
            "int", "long", "float", "double", "boolean", "byte", "short", "char",
            "Integer", "Long", "Float", "Double", "Boolean", "String", "CharSequence", "Pattern", "Object",
            "Runnable", "Handler", "Executor", "ExecutorService", "ScheduledExecutorService", "Comparator",
            "Random", "SecureRandom", "TimeInterpolator", "ParcelUuid", "Icon", "ActivityLifecycleCallbacks"));

    private static final Pattern TYPE = Pattern.compile("\\b(class|interface|enum)\\s+(\\w+)");
    private static final Pattern ANNOTATION = Pattern.compile("@\\w+(\\.\\w+)*(\\s*\\([^)]*\\))?");
    private static final Pattern MODIFIER = Pattern.compile("\\b(public|private|protected|static|final|volatile|transient)\\b");
    private static final Pattern STATIC = Pattern.compile("\\bstatic\\b"), FINAL = Pattern.compile("\\bfinal\\b");
    /** The name a declaration ends with, and the [] after it: "int a[]". */
    private static final Pattern LAST_NAME = Pattern.compile("(\\w+)\\s*((?:\\[\\s*\\])*)\\s*$");
    /** One more name after a comma: "b", "b[]", "b = 2". */
    private static final Pattern MORE = Pattern.compile("\\s*(\\w+)\\s*((?:\\[\\s*\\])*)\\s*(=.*)?", Pattern.DOTALL);
    /** An array written out as a table: "{}" or "new String[] {}" once its body is cut to {}. */
    private static final Pattern TABLE = Pattern.compile("(new\\s+[\\w.]+\\s*(\\[\\s*\\]\\s*)+)?\\{\\}");
    private static final Pattern LINE = Pattern.compile("([\\w.]+)\\s*\\|\\s*(forgotten|kept|open):\\s*(\\S.*)");
    private static final Pattern METHOD = Pattern.compile("\\w+(\\.\\w+)+");
    /** What follows a method's parameters when it is the method itself and not a call to it. */
    private static final Pattern BODY_OPENS = Pattern.compile("\\s*(throws\\s+[\\w.,\\s]+?)?\\s*\\{");

    private static final String HOW = "A line is \"Class.field | forgotten: Class.method\" when Who.forgetKept, or a method it calls, clears it "
            + "at a server switch, a sign-out or a sign-in as someone else; \"Class.field | kept: why\" when it rightly survives one "
            + "(the device's, the process's, the screen in front's, a fixed table, keyed by server and person, cleared by something else: say what); "
            + "\"Class.field | open: what the next person or server would see\" when it holds a person's, a server's or a game's and "
            + "nothing clears it yet. Never \"kept\" just to pass.";

    // ---- the tests ----------------------------------------------------------------------------------------------

    public static void testEveryStaticFieldThatHoldsStateIsInTheList() throws Exception {
        Map<String, String[]> list = list();
        List<String> missing = new ArrayList<>();
        for (Found f : scanned().values()) {
            if (!list.containsKey(f.name)) missing.add(f.name + " (" + f.file + ": " + (f.isFinal ? "final " : "") + f.type + ")");
        }
        T.yes(missing.isEmpty(), missing.size() + " static field" + (missing.size() == 1 ? "" : "s") + " kept in memory with no line in " + LIST
                + ": " + String.join(", ", missing) + ". Read how each is used, then add its line in order (and its clearing to "
                + FORGET + " when it needs one, rule 12). " + HOW);
    }

    public static void testEveryLineNamesAFieldThatIsThere() throws Exception {
        Map<String, Found> scanned = scanned();
        List<String> gone = new ArrayList<>();
        for (String name : list().keySet()) if (!scanned.containsKey(name)) gone.add(name);
        T.yes(gone.isEmpty(), LIST + " names " + gone.size() + " field" + (gone.size() == 1 ? "" : "s") + " that the app no longer keeps as static state"
                + " (removed, renamed, moved, or a constant now): " + String.join(", ", gone) + ". Take the line out, or write it under the new name.");
    }

    public static void testTheListIsInOrder() throws Exception {
        String last = "";
        for (String name : list().keySet()) {
            T.yes(name.compareTo(last) > 0, LIST + " is sorted by name as plain text: " + name + " comes before " + last);
            last = name;
        }
    }

    public static void testWhatIsCalledForgottenIsClearedFromWhoForgetKept() throws Exception {
        List<String> wrong = new ArrayList<>();
        for (Map.Entry<String, String[]> e : list().entrySet()) {
            if (!e.getValue()[0].equals("forgotten")) continue;
            String field = e.getKey(), name = field.substring(field.lastIndexOf('.') + 1);
            // "A.forget", or "A.forget via B.forget": each is called by the one after it, the last by Who.forgetKept
            String[] chain = e.getValue()[1].split("\\s+via\\s+");
            String why = null;
            for (String hop : chain) {
                if (!METHOD.matcher(hop).matches()) why = "\"" + e.getValue()[1] + "\" is not Class.method (or Class.method via Class.method)";
            }
            if (why == null) {
                String body = body(chain[0]);
                if (body == null) why = chain[0] + " isn't there any more";
                else if (!Pattern.compile("\\b" + Pattern.quote(name) + "\\b").matcher(body).find()) why = chain[0] + " doesn't name " + name;
            }
            for (int i = 0; why == null && i < chain.length; i++) {
                boolean lastHop = i == chain.length - 1;
                if (lastHop && chain[i].equals(FORGET)) continue;
                String caller = lastHop ? FORGET : chain[i + 1], callerBody = body(caller);
                if (callerBody == null) why = caller + " isn't there any more";
                else if (!calls(callerBody, caller, chain[i])) why = caller + " doesn't call " + chain[i];
            }
            if (why != null) wrong.add(field + ": " + why);
        }
        T.yes(wrong.isEmpty(), LIST + " says forgotten, but: " + String.join("; ", wrong)
                + ". A forgotten field is cleared in " + FORGET + " or in a method it calls (rule 12); else its line is kept: or open:.");
    }

    public static void testWhatIsStillOpenIsCounted() throws Exception {
        Map<String, String[]> list = list();
        int forgotten = 0, kept = 0;
        List<String> open = new ArrayList<>();
        for (Map.Entry<String, String[]> e : list.entrySet()) {
            String kind = e.getValue()[0];
            if (kind.equals("forgotten")) forgotten++;
            else if (kind.equals("kept")) kept++;
            else open.add(e.getKey());
        }
        // never a failure: an open line is a known gap, said out loud at every run until it is fixed or decided
        System.out.println("      kept in memory: " + list.size() + " static fields, " + forgotten + " forgotten, " + kept + " kept on purpose, "
                + open.size() + " open" + (open.isEmpty() ? "" : " (" + String.join(", ", open) + ")"));
    }

    /** The scan itself, on a class made up for it: what it takes for state and what it leaves out. */
    public static void testTheScanReadsDeclarationsAsTheClassCommentSays() {
        String src = String.join("\n",
                "package x;",
                "import static java.lang.Math.max;",
                "final class Outer {",
                "    static int a, b = 2;                        // two in one line",
                "    private static volatile String name;",
                "    static final int LIMIT = 3;                 // a constant",
                "    static final String[] NAMES = {\"x\", \"y\"};   // a table written out",
                "    static final int[][] held = new int[4][2];  // slots that get filled",
                "    static final java.util.Map<String, int[]> BY_ID = new java.util.HashMap<>();",
                "    static final Runnable AGAIN = () -> { a++; };",
                "    static final Listener HEARD = new Listener() { public void heard() { } };",
                "    @SuppressWarnings(\"unchecked\") static java.util.List<String> names = new java.util.ArrayList<>();",
                "    int notStatic;",
                "    static void method() { int local = 1; }",
                "    static native int nothing();",
                "    interface Listener { void heard(); }",
                "    static final class Inner {",
                "        static long at;",
                "        static final Object LOCK = new Object();",
                "    }",
                "    enum Kind { A, B { }, C; static int seen; }",
                "}",
                "");
        List<Found> all = new ArrayList<>();
        Set<String> interfaces = new HashSet<>();
        scan("Outer.java", blank(src), all, interfaces);
        Map<String, Found> held = new TreeMap<>();
        for (Found f : all) if (state(f, interfaces)) held.put(f.name, f);
        T.eq(Arrays.asList("Outer.BY_ID", "Outer.Inner.at", "Outer.Kind.seen", "Outer.a", "Outer.b", "Outer.held", "Outer.name", "Outer.names"),
                new ArrayList<>(held.keySet()), "the static fields of the made-up class that hold state");
        T.eq("int[][]", held.get("Outer.held").type, "an array's type keeps its brackets");
        T.yes(held.get("Outer.BY_ID").isFinal, "a final map is state all the same");
        T.no(held.get("Outer.b").isFinal, "the second name in a line is read with the first one's words");
    }

    // ---- the list -----------------------------------------------------------------------------------------------

    /** The list's lines in the file's order: field -> {kind, what it says}. */
    private static Map<String, String[]> list() throws Exception {
        Map<String, String[]> out = new LinkedHashMap<>();
        int n = 0;
        for (String line : read(new File(T.repo(), LIST)).split("\n")) {
            n++;
            String l = line.trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            Matcher m = LINE.matcher(l);
            T.yes(m.matches(), LIST + " line " + n + " is none of the three kinds: " + l + ". " + HOW);
            T.yes(out.put(m.group(1), new String[]{m.group(2), m.group(3).trim()}) == null, m.group(1) + " is in " + LIST + " twice");
        }
        return out;
    }

    // ---- the app's source ---------------------------------------------------------------------------------------

    /** One static field as its declaration says it. */
    private static final class Found {
        final String name, type, init, file;
        final boolean isFinal;

        Found(String name, String type, boolean isFinal, String init, String file) {
            this.name = name; this.type = type; this.isFinal = isFinal; this.init = init; this.file = file;
        }
    }

    private static Map<String, String> sources; // file name -> its source without comments and without what literals say
    private static Map<String, Found> scanned;  // every static field that holds state, by name

    private static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replace("\r", "");
    }

    private static Map<String, String> sources() throws Exception {
        if (sources != null) return sources;
        File[] files = new File(T.repo(), SRC).listFiles();
        T.yes(files != null && files.length > 0, SRC + " is there in the checkout the tests run against");
        Arrays.sort(files);
        Map<String, String> out = new LinkedHashMap<>();
        for (File f : files) if (f.isFile() && f.getName().endsWith(".java")) out.put(f.getName(), blank(read(f)));
        sources = out;
        return out;
    }

    private static Map<String, Found> scanned() throws Exception {
        if (scanned != null) return scanned;
        List<Found> all = new ArrayList<>();
        Set<String> interfaces = new HashSet<>();
        for (Map.Entry<String, String> e : sources().entrySet()) scan(e.getKey(), e.getValue(), all, interfaces);
        Map<String, Found> out = new TreeMap<>();
        for (Found f : all) if (state(f, interfaces)) out.put(f.name, f); // (after every file: an interface may be declared in another one)
        scanned = out;
        return out;
    }

    /** Whether a static field holds state, as the class comment says it. */
    private static boolean state(Found f, Set<String> interfaces) {
        if (!f.isFinal) return true;
        if (f.type.endsWith("]")) return !TABLE.matcher(f.init).matches();
        String t = f.type;
        int generic = t.indexOf('<');
        if (generic >= 0) t = t.substring(0, generic);
        t = t.substring(t.lastIndexOf('.') + 1);
        return !HOLDS_NOTHING.contains(t) && !interfaces.contains(t);
    }

    /** The source with every comment, and what every string and char literal says, turned to spaces (lines stay). */
    private static String blank(String s) {
        StringBuilder out = new StringBuilder(s.length());
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i), d = i + 1 < n ? s.charAt(i + 1) : ' ';
            if (c == '/' && d == '/') {
                while (i < n && s.charAt(i) != '\n') { out.append(' '); i++; }
            } else if (c == '/' && d == '*') {
                int end = s.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                for (; i < end; i++) out.append(s.charAt(i) == '\n' ? '\n' : ' ');
            } else if (c == '"' || c == '\'') {
                out.append(c);
                i++;
                while (i < n && s.charAt(i) != c && s.charAt(i) != '\n') {
                    if (s.charAt(i) == '\\') { out.append(' '); i++; } // (the character after it is not the literal's end)
                    out.append(' ');
                    i++;
                }
                if (i < n) { out.append(s.charAt(i)); i++; }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** Where the block that opens at s[open] closes. */
    private static int closing(String s, int open) {
        int depth = 0;
        for (int j = open; j < s.length(); j++) {
            char c = s.charAt(j);
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return j;
        }
        return s.length() - 1;
    }

    /** The = of a declaration (the first one outside an annotation's brackets), or -1. */
    private static int assignAt(String h) {
        int paren = 0;
        for (int i = 0; i < h.length(); i++) {
            char c = h.charAt(i);
            if (c == '(') paren++;
            else if (c == ')') paren--;
            else if (c == '=' && paren <= 0) return i;
        }
        return -1;
    }

    /** "static int a, b = f(1, 2)" cut at the commas between its names (not those inside brackets or a type's &lt;&gt;). */
    private static List<String> declarators(String h) {
        List<String> parts = new ArrayList<>();
        int depth = 0, angle = 0, start = 0;
        for (int i = 0; i < h.length(); i++) {
            char c = h.charAt(i);
            if (c == '(' || c == '[' || c == '{') depth++;
            else if (c == ')' || c == ']' || c == '}') depth--;
            else if (c == '<') {
                // a type's bracket follows its name at once (Map<String, X>, HashMap<>); "a < b" and "1 << 2" are not one
                char prev = i > 0 ? h.charAt(i - 1) : ' ', next = i + 1 < h.length() ? h.charAt(i + 1) : ' ';
                if ((Character.isLetterOrDigit(prev) || prev == '_') && !Character.isWhitespace(next) && next != '<' && next != '=') angle++;
            } else if (c == '>' && angle > 0) angle--;
            else if (c == ',' && depth == 0 && angle == 0) {
                parts.add(h.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(h.substring(start));
        return parts;
    }

    /**
     * Every static field one file declares, into `into`; the interfaces it declares, into `interfaces`. It walks the
     * classes' own levels only: a method's body, an initialiser block and a field's own { } are stepped over whole.
     */
    private static void scan(String file, String s, List<Found> into, Set<String> interfaces) {
        List<String> names = new ArrayList<>(), kinds = new ArrayList<>(); // the classes we are inside, outermost first
        StringBuilder head = new StringBuilder();                          // the declaration being read, up to its ; or {
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '{') {
                String h = head.toString();
                if (!names.isEmpty() && assignAt(h) >= 0) { // a field's value with a body (a table, a lambda, an anonymous class): the field goes on
                    i = closing(s, i) + 1;
                    head.append(" {} ");
                    continue;
                }
                Matcher m = TYPE.matcher(h);
                if (m.find()) {
                    names.add(m.group(2));
                    kinds.add(m.group(1));
                    if (m.group(1).equals("interface")) interfaces.add(m.group(2));
                    i++;
                } else {
                    i = closing(s, i) + 1; // a method, a constructor, an initialiser block, an enum constant's body
                }
                head.setLength(0);
                continue;
            }
            if (c == '}') { // (only a class's own: every other block was stepped over)
                if (!names.isEmpty()) { names.remove(names.size() - 1); kinds.remove(kinds.size() - 1); }
                head.setLength(0);
                i++;
                continue;
            }
            if (c == ';') {
                if (!names.isEmpty()) field(file, head.toString(), names, kinds.get(kinds.size() - 1), into);
                head.setLength(0);
                i++;
                continue;
            }
            head.append(c);
            i++;
        }
    }

    /** One declaration at a class's own level: its static fields, if it is one. */
    private static void field(String file, String h, List<String> names, String kind, List<Found> into) {
        List<String> parts = declarators(h);
        String first = parts.get(0);
        int eq = assignAt(first);
        String decl = ANNOTATION.matcher(eq < 0 ? first : first.substring(0, eq)).replaceAll(" ");
        if (decl.indexOf('(') >= 0) return; // a method without a body (abstract, native)
        boolean inInterface = kind.equals("interface");
        if (!STATIC.matcher(decl).find() && !(inInterface && eq >= 0)) return;
        boolean isFinal = inInterface || FINAL.matcher(decl).find();
        String rest = MODIFIER.matcher(decl).replaceAll(" ").trim();
        Matcher m = LAST_NAME.matcher(rest);
        if (!m.find()) return;
        String type = rest.substring(0, m.start()).replaceAll("\\s+", "");
        if (type.isEmpty()) return;
        String owner = String.join(".", names);
        into.add(new Found(owner + "." + m.group(1), type + m.group(2).replaceAll("\\s+", ""), isFinal,
                eq < 0 ? "" : tidy(first.substring(eq + 1)), file));
        for (int p = 1; p < parts.size(); p++) {
            Matcher more = MORE.matcher(parts.get(p));
            if (!more.matches()) continue; // (a comma inside the value before it, not another name)
            into.add(new Found(owner + "." + more.group(1), type + more.group(2).replaceAll("\\s+", ""), isFinal,
                    more.group(3) == null ? "" : tidy(more.group(3).substring(1)), file));
        }
    }

    private static String tidy(String s) { return s.replaceAll("\\s+", " ").trim(); }

    /**
     * The body, braces included, of every method of that name in the class's file (an overload, or a nested class's
     * method of the same name, counts too), or null when there is none. "Outer.Inner.method" is looked for in Outer.java.
     */
    private static String body(String classMethod) throws Exception {
        int dot = classMethod.lastIndexOf('.');
        String owner = classMethod.substring(0, dot), method = classMethod.substring(dot + 1);
        int inner = owner.indexOf('.');
        String s = sources().get((inner < 0 ? owner : owner.substring(0, inner)) + ".java");
        if (s == null) return null;
        StringBuilder all = new StringBuilder();
        Matcher m = Pattern.compile("\\b" + Pattern.quote(method) + "\\s*\\(").matcher(s);
        while (m.find()) {
            int depth = 0, j = m.end() - 1;
            for (; j < s.length(); j++) {
                char c = s.charAt(j);
                if (c == '(') depth++;
                else if (c == ')' && --depth == 0) break;
            }
            Matcher opens = BODY_OPENS.matcher(s);
            opens.region(Math.min(j + 1, s.length()), s.length());
            if (!opens.lookingAt()) continue; // a call to it, not the method itself
            int from = opens.end() - 1;
            all.append(s, from, closing(s, from) + 1).append('\n');
        }
        return all.length() == 0 ? null : all.toString();
    }

    /** Whether a method's body calls callee ("Class.method(...)" or "Class::method"; inside its own class the bare name will do). */
    private static boolean calls(String body, String caller, String callee) {
        int dot = callee.lastIndexOf('.');
        String owner = callee.substring(0, dot), method = callee.substring(dot + 1);
        if (Pattern.compile("\\b" + Pattern.quote(owner) + "\\s*(\\.|::)\\s*" + Pattern.quote(method) + "\\b").matcher(body).find()) return true;
        return caller.substring(0, caller.lastIndexOf('.')).equals(owner)
                && Pattern.compile("(?<![\\w.])" + Pattern.quote(method) + "\\s*\\(").matcher(body).find();
    }
}
