package com.yosemite.arcade;

/**
 * Updates & about shows what's new from GitHub's release notes as plain lines: no markdown marks, no checksum
 * line, the first line as the title. plain() and splitNotes() are private in the app: reached through T.priv.
 */
public final class ReleaseNotesReadAsPlainLines {

    private static String plain(String body) { return (String) T.priv(Updates.class, "plain", body); }

    private static String[] split(String notes) { return (String[]) T.priv(SettingsActivity.class, "splitNotes", new Object[]{notes}); }

    public static void testMarkdownMarksGo() {
        T.eq("What's new\n• Phones work pop-ups\n• Players are labelled with their seat",
                plain("## What's new\r\n- **Phones** work `pop-ups`\r\n* Players are labelled with their seat\r\n"), "headings, bullets, bold, code");
    }

    public static void testTheChecksumLineGoes() {
        T.eq("Fixes for Fire TV", plain("Fixes for Fire TV\n\nSHA-256: 0f3a9c\n"), "upper case");
        T.eq("Fixes for Fire TV", plain("Fixes for Fire TV\n\n`sha-256` of the APK: 0f3a9c"), "lower case");
    }

    public static void testBlankLinesAreKeptOnceBetweenParagraphs() {
        T.eq("One\n\nTwo", plain("\n\nOne\n\n\n\nTwo\n\n"), "no blank start or end, one blank between");
        T.eq("", plain(""), "no notes");
    }

    public static void testTheFirstLineIsTheTitle() {
        T.eq(new String[]{"Version 0.26.9", "Players are labelled with their seat\nPhone pads work pop-ups"},
                split("Version 0.26.9\n• Players are labelled with their seat\n\n• Phone pads work pop-ups\n"), "title, then the rest without bullets");
        T.eq(new String[]{"Only a title", ""}, split("# Only a title"), "one line");
        T.eq(new String[]{"", ""}, split(null), "no notes");
        T.eq(new String[]{"", ""}, split("  \n \n"), "blank notes");
    }
}
