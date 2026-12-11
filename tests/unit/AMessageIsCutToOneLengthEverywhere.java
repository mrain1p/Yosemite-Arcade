package com.yosemite.arcade;

/**
 * One message is at most ChatLog.MAX_CHARS characters wherever it is written: the chat screen, the party's chat,
 * the message dialog, a notification's reply. Review 2026-12-08 (SA-C8): the chat screen capped its field at 200,
 * the party's chat had no cap at all.
 */
public final class AMessageIsCutToOneLengthEverywhere {

    private static String src(String file) throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + file);
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
    }

    public static void testALongMessageIsCut() {
        T.eq(200, ChatLog.MAX_CHARS, "the length the chat screen always had");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 250; i++) b.append('x');
        T.eq(ChatLog.MAX_CHARS, ChatLog.cut(b.toString()).length(), "cut");
        T.eq("hi", ChatLog.cut("hi"), "a short one as it is");
        T.eq(null, ChatLog.cut(null), "nothing stays nothing");
    }

    public static void testBothTypingFieldsTakeTheSameLength() throws Exception {
        String filter = "new android.text.InputFilter.LengthFilter(ChatLog.MAX_CHARS)";
        T.yes(src("ChatActivity.java").contains(filter), "the chat screen's field");
        T.yes(src("PartyActivity.java").contains("sayField.setFilters(new android.text.InputFilter[]{" + filter), "the party's field");
    }

    public static void testThePartysChatCutsEveryWayIn() throws Exception {
        String party = src("Party.java");
        int at = party.indexOf("static boolean say(String text) {");
        T.yes(at > 0, "Party.say found");
        T.yes(party.substring(at, party.indexOf("\n    }\n", at)).contains("ChatLog.cut(text)"), "a game's chat or a notification too");
    }

    public static void testNoOtherLengthIsWrittenOut() throws Exception {
        for (String f : new String[]{"ChatActivity.java", "PartyActivity.java", "Messages.java", "NotifyReceiver.java"}) {
            String s = src(f);
            T.no(s.contains("LengthFilter(200)") || s.contains("substring(0, 200)"), f + " uses ChatLog.MAX_CHARS");
        }
    }
}
