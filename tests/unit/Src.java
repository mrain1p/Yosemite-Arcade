package com.yosemite.arcade;

/** Reads the app's own source, for tests of a rule that only shows in where a call stands (no test methods: a helper). */
final class Src {
    private Src() { }

    static final String DIR = "app/java/com/yosemite/arcade/";

    static String read(String name) {
        try {
            java.io.File f = new java.io.File(T.repo(), DIR + name);
            return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
        } catch (Exception e) {
            throw new T.Failed("can't read " + name + ": " + e);
        }
    }

    /** The source from the first line that holds `from` up to the next line that holds `to` (the end, when none). */
    static String part(String src, String from, String to) {
        int a = src.indexOf(from);
        if (a < 0) throw new T.Failed("not in the source any more: " + from);
        int b = src.indexOf(to, a + from.length());
        return b < 0 ? src.substring(a) : src.substring(a, b);
    }

    /** Whether `first` stands before `then` in that text (both there). */
    static boolean before(String text, String first, String then) {
        int a = text.indexOf(first), b = text.indexOf(then);
        return a >= 0 && b >= 0 && a < b;
    }
}
