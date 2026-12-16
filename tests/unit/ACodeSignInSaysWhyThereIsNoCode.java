package com.yosemite.arcade;

/** Review L4: the code sign-in blamed the RomM version for every failure. */
public final class ACodeSignInSaysWhyThereIsNoCode {
    public static void testEachCauseHasItsOwnWords() {
        T.yes(SignInActivity.codeRefusedWords(false, 0).startsWith("Can't reach"), "no address answered");
        T.yes(SignInActivity.codeRefusedWords(true, 0).startsWith("Can't reach"), "no answer");
        T.yes(SignInActivity.codeRefusedWords(true, 404).contains("5.4"), "no such call: an older RomM");
        T.no(SignInActivity.codeRefusedWords(true, 502).contains("5.4"), "a server error is not the version");
        T.no(SignInActivity.codeRefusedWords(true, 429).contains("5.4"), "too many tries is not the version");
    }
}
