package com.yosemite.arcade;

/**
 * Updates & about shows what's new from GitHub's release notes as plain lines: no markdown marks, no checksum
 * line, the first line as the title. plain() and splitNotes() are private in the app: reached through T.priv.
 */
public final class ReleaseNotesReadAsPlainLines {

    private static String plain(String body) { return (String) T.priv(Updates.class, "plain", body); }

    private static String[] split(String notes) { return (String[]) T.priv(SettingsAbout.class, "splitNotes", new Object[]{notes}); }

    public static void testMarkdownMarksGo() {
        T.eq("What's new\n• **Phones** work pop-ups\n• Players are labelled with their seat",
                plain("## What's new\r\n- **Phones** work `pop-ups`\r\n* Players are labelled with their seat\r\n"), "headings, bullets, code; a bold lead-in stays marked for the card");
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

    public static void testABoldLeadInStaysMarkedAndOtherBoldGoes() {
        T.eq("**Pop-ups, tidied up.** Notes fade in", plain("**Pop-ups, tidied up.** Notes **fade** in"), "lead kept, inner bold gone");
        T.eq("Plain words here", plain("Plain **words** here"), "no lead: every mark goes");
    }

    public static void testEveryItemIsKeptInFull() {
        String[] s = split("Version 0.27.84\n**One.** a\n\n**Two.** b\n\nVersion 0.27.83\n**Three.** c");
        T.eq("Version 0.27.84", s[0], "the title has no marks");
        T.eq(java.util.Arrays.asList("**One.** a", "**Two.** b", "Version 0.27.83", "**Three.** c"), SettingsAbout.noteItems(s[1]),
                "one item per line, a skipped version heads its own, nothing cut");
    }

    public static void testShortNotesShowEachChangesHeading() {
        T.eq("Pop-ups, tidied up.", SettingsAbout.heading("**Pop-ups, tidied up.** Short notes now"), "the bold heading");
        T.eq("Fixes for Fire TV", SettingsAbout.heading("Fixes for **Fire** TV"), "no heading: the line without marks");
    }
}
