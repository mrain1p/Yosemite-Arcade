package com.yosemite.arcade;

/**
 * Seven places where the app did the right thing without a word, or with words written for the server's owner
 * (review 2026-12-24: 9, 18, 27, 28, 30, 38; wordings approved 2026-12-24). The screens can't run on the PC, so the
 * rules are read from the source; the sign-in key is plain logic.
 */
public final class SetupAndStartSayWhatIsGoingOn {

    private static String read(String name) throws Exception {
        String path = name.contains("/") ? name : "app/java/com/yosemite/arcade/" + name;
        return new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)), "UTF-8").replace("\r\n", "\n");
    }

    private static String body(String src, String head) {
        int at = src.indexOf(head);
        T.yes(at >= 0, head + " is there");
        return src.substring(at, src.indexOf("\n    }\n", at));
    }

    public static void testARefusedSavePictureIsSaidOncePerSignIn() throws Exception {
        T.eq(SavePictureUpload.signInKey("s1", "abc"), SavePictureUpload.signInKey("s1", "abc"), "the same sign-in: the same key");
        T.no(SavePictureUpload.signInKey("s1", "abc").equals(SavePictureUpload.signInKey("s1", "abd")), "signed in again: told again if it is still refused");
        T.no(SavePictureUpload.signInKey("s1", "abc").equals(SavePictureUpload.signInKey("s2", "abc")), "another server: its own");
        T.no(SavePictureUpload.signInKey("s1", "abc").contains("abc"), "the sign-in itself is never kept");
        String src = read("SavePictureUpload.java");
        T.yes(src.contains("if (r.forbidden()) oldSignIn(app);"), "a refusal that stands is said on screen");
        String told = body(src, "private static void oldSignIn(");
        T.yes(told.indexOf("key.equals(st.oldSignInTold())") < told.indexOf("Toasts.show("), "only when this sign-in wasn't told yet");
        T.yes(src.contains("Sign out and in again (Settings › Server & sign-in). Your saves are fine."), "what to do, and that nothing is lost");
    }

    public static void testTheSignInScreenSaysItIsChecking() throws Exception {
        String src = read("SignInActivity.java");
        int line = src.indexOf("\"Checking \" + serverName() + \"…\""), work = src.indexOf("Work.NET.execute(", line);
        T.yes(line > 0 && work > line, "the line is up before the server is asked");
        T.yes(src.indexOf("sect.removeView(checking);", work) > work, "and gone when the page is built");
    }

    public static void testSignInSaysWhoseAccountAndWhoMakesOne() throws Exception {
        String src = read("SignInActivity.java");
        T.yes(src.contains("\"No account yet? Ask whoever runs the server.\""), "an account is the server owner's to make");
        T.yes(src.contains("\"Type the user name and password of your account on \" + serverName()"), "typed in the hand: the server's account");
        T.yes(src.contains("\"Type the user name and password of your \" + serverName() + \" account there\""), "typed on a phone for a TV: the same");
        T.yes(src.contains("(live ? \"\" : NO_ACCOUNT + \" \")"), "with a live invite the screen offers to make one instead");
    }

    public static void testTheInternetAddressLeadsWhenNoServerWasFound() throws Exception {
        String form = body(read("StartActivity.java"), "private void typeAddress()");
        T.yes(form.contains("final boolean elsewhere = found == 0;"), "nothing found on this network: most likely a friend somewhere else");
        T.yes(form.indexOf("\"Address on the internet\"") < form.indexOf("\"Home-network address (optional)\""), "their address first");
        T.yes(form.contains("Ui.press(first.rest)"), "and the cursor in the first field, whichever it is");
        T.yes(form.contains("check(home.target(), away.target()"), "each field still goes where it belongs");
    }

    public static void testACallThatNeverConnectsIsSaid() throws Exception {
        String page = read("app/assets/call.html");
        T.yes(page.contains("(tries[o.key] || 0) >= 3 || (o.offers || 0) >= 4"), "three fresh starts without a connection, on either side");
        T.yes(page.contains("o.offers = 0; delete tries[key];"), "a connection clears it");
        T.yes(page.contains("stuck: stuck(o) && !rl"), "told to the app with who is heard, unless their voice comes through the hangout");
        T.yes(read("PartyActivity.java").contains("if (stuck) bits.add(\"Voice can't connect\");"), "their tile says so");
        T.yes(read("PartyActivity.java").contains("t.sub.setMaxLines(stuck ? 2 : 1);"), "and has room to say it whole");
        String call = read("PartyCall.java");
        T.yes(call.contains("\"Voice couldn't connect between your networks. It works once the game starts.\""), "one note says what still works");
        T.yes(call.contains("if (p.stuck && !stuckTold && on != null)") && call.contains("stuckTold = false;"), "once per call");
    }

    public static void testALinkFromAPhoneIsAskedAboutOnTheScreen() throws Exception {
        String src = read("JoinActivity.java");
        T.yes(src.contains("String err = join(link, true);"), "the phone page's link is marked as such");
        T.yes(src.contains("() -> join(link.getText().toString(), false)"), "one typed here is not");
        String join = body(src, "private String join(String raw, final boolean fromPhone)");
        int ask = join.indexOf("\"Join a game at \" + Uri.parse(link).getHost() + \"?\"");
        T.yes(ask > 0 && join.lastIndexOf("if (!asksFirst(fromPhone)) { main.post(go); return null; }") < ask
                && join.lastIndexOf("if (!asksFirst(fromPhone))") > 0, "only a phone's link is asked about, with the host shown");
        T.yes(JoinActivity.asksFirst(true) && !JoinActivity.asksFirst(false), "only a phone's link");
        // (the question itself is one method for a game's link and a TV's controller code: review 2026-12-26, 15)
        String asked = body(src, "private void askFirst(String title, final Runnable go)");
        T.yes(asked.contains(".setNegativeButton(\"Cancel\", (d, w) -> no.run())") && asked.contains("started.set(false)"), "Cancel starts nothing and the next link is taken");
    }

    public static void testUnreadSavesAreAskedAboutOnSavePickerConsolesToo() throws Exception {
        String start = read("StreamStart.java");
        T.yes(start.contains("\"Your server didn't hand over this game's saves, so a newer save may be missing here.\""), "in words that fit them");
        String claim = body(start, "void claim(final Integer stateId, Integer pickedSave, String cardImport)");
        T.yes(claim.contains("savesAnyway ? a.session.savesList() : a.session.savesRead()"), "a state's own save is paired from a real read");
        T.yes(claim.indexOf("savesUnread(") < claim.indexOf("pairedSave(stateId, saves)"), "asked before a state starts with no save");
        String act = read("StreamActivity.java");
        T.yes(act.contains("cardMatters || (session.savePicker && !start.savesAnyway) ? session.savesRead() : session.savesList()"), "the start screen reads them as not known too");
        T.yes(act.contains("if (session.savePicker) start.savesUnread(this::prepare, this::prepare);"), "and asks with those words");
    }
}
