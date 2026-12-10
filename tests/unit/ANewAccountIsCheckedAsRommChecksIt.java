package com.yosemite.arcade;

/** Making an account with a friend's invite (ServerInvite, release A2): the app checks a new username, password and
 *  email by RomM's own rules before sending them, reads RomM's answers (made, taken, used up, refused) into plain words,
 *  and asks whether an invite is still good only of a RomM that checks the invite first (5.3.1 on). The RomM answers
 *  here are the ones its register route gives (endpoints/user.py, utils/validation.py, RomM 5.5). */
public class ANewAccountIsCheckedAsRommChecksIt {

    public static void testAGoodAccount() {
        T.eq(null, ServerInvite.accountProblem("sam_99", "secret1", ""), "letters, numbers and _; six characters");
        T.eq(null, ServerInvite.accountProblem("Sam-B", "secret1", "sam@example.com"), "an email is fine too");
        T.eq(null, ServerInvite.accountProblem("abc", "123456", null), "no email at all");
    }

    public static void testWhatRommWouldRefuse() {
        T.yes(ServerInvite.accountProblem("", "secret1", "") != null, "no username");
        T.yes(ServerInvite.accountProblem("  ", "secret1", "") != null, "spaces only");
        T.yes(ServerInvite.accountProblem("ab", "secret1", "") != null, "two letters: RomM wants three");
        T.yes(ServerInvite.accountProblem("sam b", "secret1", "") != null, "a space inside");
        T.yes(ServerInvite.accountProblem("sam.b", "secret1", "") != null, "a full stop");
        T.yes(ServerInvite.accountProblem("sámi", "secret1", "") != null, "a letter outside English");
        T.yes(ServerInvite.accountProblem("sam", "12345", "") != null, "five characters: RomM wants six");
        T.yes(ServerInvite.accountProblem("sam", "      ", "") != null, "a password of spaces");
        T.yes(ServerInvite.accountProblem("sam", "pässword", "") != null, "a password outside ASCII");
        T.yes(ServerInvite.accountProblem("sam", "secret1", "not-an-email") != null, "an email without @");
        T.yes(ServerInvite.accountProblem("sam", "secret1", "sam@example") != null, "an email without a dot after @");
    }

    public static void testRommsAnswersInWords() {
        T.eq("ok", ServerInvite.registered(201, "{\"id\":7,\"username\":\"sam\"}"), "made");
        T.eq("used", ServerInvite.registered(400, "{\"detail\":\"Invite token has already been used or is invalid.\"}"), "used up or run out");
        T.eq("used", ServerInvite.registered(400, "{\"detail\":\"Invalid token\"}"), "not RomM's token");
        T.eq("used", ServerInvite.registered(400, "{\"detail\":\"Invalid token type.\"}"), "another kind of token");
        String taken = ServerInvite.registered(400, "{\"detail\":\"Username sam already exists\"}");
        T.yes(taken.startsWith("taken:"), "the username is taken");
        T.yes(ServerInvite.words(taken).contains("username is taken"), "said as the username");
        String mail = ServerInvite.registered(400, "{\"detail\":\"User with email sam@example.com already exists\"}");
        T.yes(ServerInvite.words(mail).contains("email"), "said as the email");
        String emailName = ServerInvite.registered(400, "{\"detail\":\"Username myemail already exists\"}");
        T.yes(ServerInvite.words(emailName).contains("username is taken"), "a taken username with 'email' in it is still the username");
        T.eq("bad:Password must be at least 6 characters long",
                ServerInvite.registered(400, "{\"detail\":\"Password must be at least 6 characters long\"}"), "RomM's own words");
        T.yes(ServerInvite.registered(422, "{\"detail\":[{\"loc\":[\"body\",\"email\"]}]}").startsWith("bad:"), "a field missing");
        T.eq("error:403", ServerInvite.registered(403, "{\"detail\":\"CSRF token verification failed\"}"), "refused before the route");
        T.eq("error:no answer", ServerInvite.registered(0, null), "no answer");
        T.yes(ServerInvite.words("used").contains("Ask the person who invited you"), "used up: who to ask");
        T.yes(ServerInvite.words("made:denied").contains("Your account is made"), "made but the sign-in failed: says it is made");
        T.yes(ServerInvite.words("made:error:503").contains("503"), "and why");
        T.no(ServerInvite.words("made:error:503").contains("error:"), "without the code word");
    }

    public static void testIsTheInviteStillGood() {
        T.eq("live", ServerInvite.probed(400, "{\"detail\":\"Username cannot be empty\"}"), "RomM checked the invite, then wanted a name");
        T.eq("used", ServerInvite.probed(400, "{\"detail\":\"Invite token has already been used or is invalid.\"}"), "used up");
        T.eq("unknown", ServerInvite.probed(403, "{\"detail\":\"CSRF token verification failed\"}"), "refused before the route");
        T.eq("unknown", ServerInvite.probed(404, "{\"detail\":\"Not Found\"}"), "no such route");
        T.eq("unknown", ServerInvite.probed(0, null), "no answer");
    }

    public static void testOnlyARommThatChecksTheInviteFirstIsAsked() {
        T.yes(ServerInvite.probeable("5.5.0-beta.3"), "5.5 beta");
        T.yes(ServerInvite.probeable("5.3.1"), "5.3.1 itself");
        T.yes(ServerInvite.probeable("6.0"), "a later major");
        T.yes(ServerInvite.probeable("v5.4.0"), "with a v");
        T.no(ServerInvite.probeable("5.3.0"), "5.3.0 checks the username first");
        T.no(ServerInvite.probeable("4.8.1"), "older");
        T.no(ServerInvite.probeable(""), "unknown version");
        T.no(ServerInvite.probeable(null), "none");
        T.no(ServerInvite.probeable("development"), "a build without a number");
    }

    public static void testTheDetailIsReadWithItsEscapes() {
        T.eq("Say \"hi\"\nthen", ServerInvite.detail("{\"detail\": \"Say \\\"hi\\\"\\nthen\"}"), "quotes and a new line");
        T.eq("caf\u00e9", ServerInvite.detail("{\"detail\":\"caf\\u00e9\"}"), "a \\u escape");
        T.eq(null, ServerInvite.detail("{\"detail\":[1,2]}"), "a list is no words");
        T.eq(null, ServerInvite.detail("not json"), "not RomM's reply");
    }

    public static void testATokenThatSaysItRanOut() {
        String old = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJmcmllbmQiLCJleHAiOjE1MDAwMDAwMDB9.c2ln"; // exp 1500000000
        T.yes(ServerInvite.ranOut(old, 1600000000L), "ran out");
        T.no(ServerInvite.ranOut(old, 1400000000L), "not yet");
        T.no(ServerInvite.ranOut("abc.def.ghi", 1600000000L), "says nothing: never ran out");
        T.no(ServerInvite.ranOut(null, 1600000000L), "no token");
    }
}
