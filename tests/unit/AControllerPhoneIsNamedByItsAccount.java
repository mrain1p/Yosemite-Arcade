package com.yosemite.arcade;

/**
 * 0.27.58 (2026-12-10, the phone emulator as a controller only, by the Fire TV's code): the TV said "Phone joined as
 * player 1" for a phone signed in as arcade-test. PadActivity named the seat with Hangout.me(), which is "" until the
 * hangout is in, and a controller opened from a code starts before that. Profiles.myName answers from the person in
 * use on the device first (known at once), then the hangout.
 */
public final class AControllerPhoneIsNamedByItsAccount {

    private static String src(String file) throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + file);
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
    }

    public static void testThePersonInUseComesFirst() {
        T.eq("arcade-test", Profiles.nameOf("arcade-test", ""), "the hangout not in yet: the profile's name");
        T.eq("arcade-test", Profiles.nameOf("arcade-test", "arcade-test"), "both agree");
        T.eq("arcade-test", Profiles.nameOf(" arcade-test ", null), "trimmed");
    }

    public static void testTheHangoutsNameWhenNoProfileIsKnown() {
        T.eq("sam", Profiles.nameOf(null, "sam"), "no profile yet");
        T.eq("sam", Profiles.nameOf("  ", "sam"), "an empty profile name");
        T.eq("", Profiles.nameOf(null, null), "nobody known: the caller says \"Phone\"");
    }

    public static void testTheControllerAndTheChatAskTheSameQuestion() throws Exception {
        String pad = src("PadActivity.java");
        T.yes(pad.contains("Profiles.myName(this)"), "PadActivity names its seat by Profiles.myName");
        T.no(pad.contains("Hangout.me()"), "and never by the hangout's name alone");
        T.yes(src("ChatStore.java").contains("Profiles.myName(c)"), "a phone's chat history belongs to the same name");
    }
}
