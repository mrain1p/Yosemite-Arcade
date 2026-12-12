package com.yosemite.arcade;

/**
 * The words of a short note (Toasts' pill): how they are cut into what happened and what to do, and how long they
 * stay. Plain logic, no screen. The rule a note's writer follows: "What happened  ·  what to do about it", or two
 * sentences; a chat line is "Name:  their words".
 */
final class NoteWords {

    private NoteWords() { }

    /**
     * How long a note stays at least: time to notice it plus time to read it (about 17 letters a second from a sofa),
     * 12 s at most. A caller's longer time stands; its shorter one is for words that short.
     */
    static long readMs(CharSequence text, long asked) {
        int n = text == null ? 0 : text.length();
        return Math.max(asked, Math.min(12_000, 1500 + 60L * n));
    }

    /** "What happened  ·  what to do": the dot the app writes between a note's two parts, with the spaces around it. */
    private static final java.util.regex.Pattern DOT = java.util.regex.Pattern.compile("\\s+\u00b7\\s+");

    /**
     * A note's two parts: what happened, and (or null) what follows from it or what to do. Cut at the first dot the
     * app writes between the two (DOT), else after the first sentence when more follows; a chat line ("Sam:  gg") is
     * the name and their words as they wrote them. So a note that asks something of the player is written
     * "What happened  ·  what to do" or as two sentences, and the pill shows it as a heading and a line under it.
     */
    static String[] split(CharSequence text) {
        String t = text == null ? "" : text.toString().trim();
        int said = t.indexOf(":  ");
        if (said > 0 && said <= 40 && said + 3 < t.length()) return new String[]{t.substring(0, said), t.substring(said + 3).trim()};
        int at = -1, next = -1; // where the first part ends, where the second begins
        java.util.regex.Matcher m = DOT.matcher(t);
        if (m.find()) { at = m.start(); next = m.end(); }
        else for (int i = 8; i < t.length() - 2; i++) { // (a first sentence has a few words in it)
            char c = t.charAt(i);
            if ((c == '.' || c == '?' || c == '!') && t.charAt(i + 1) == ' ') { at = i + 1; next = i + 2; break; }
        }
        if (at <= 0 || next >= t.length()) return new String[]{t, null};
        String first = t.substring(0, at).trim(), rest = t.substring(next).trim();
        if (rest.isEmpty()) return new String[]{t, null};
        if (first.endsWith(".")) first = first.substring(0, first.length() - 1); // (a heading has no full stop)
        return new String[]{first, Character.toUpperCase(rest.charAt(0)) + rest.substring(1)};
    }
}
