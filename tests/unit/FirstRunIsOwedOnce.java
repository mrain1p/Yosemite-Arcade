package com.yosemite.arcade;

/**
 * The first run's steps after the sign-in (Check, Make it yours, the Tour; design/first-run-build.md) are one value a
 * device owes (FirstRun, Store.firstRunOwed): an owed step, never a done one, so an install from before the first run
 * never sees it, and a run closed half-way goes on from the step it reached. While it is owed a sign-in is the first
 * run's, and the first run never shows the typed pairing code (the owner's decision: password by phone or on the TV,
 * else RomM's website).
 */
public final class FirstRunIsOwedOnce {

    private static String src(String file) throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + file);
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
    }

    public static void testOweStartsAtCheckAndNeverMovesALaterStepBack() {
        T.eq(FirstRun.CHECK, FirstRun.afterOwe(FirstRun.NONE), "a new device owes Check");
        T.eq(FirstRun.CHECK, FirstRun.afterOwe(FirstRun.CHECK), "owed already: stays");
        T.eq(FirstRun.YOURS, FirstRun.afterOwe(FirstRun.YOURS), "Make it yours reached: the first-run screen again doesn't send it back to Check");
        T.eq(FirstRun.TOUR, FirstRun.afterOwe(FirstRun.TOUR), "the Tour reached: stays");
        T.eq(FirstRun.CHECK, FirstRun.afterOwe(42), "a value no version wrote counts as nothing owed");
    }

    public static void testAnUpdatedInstallOwesNothing() {
        T.eq(FirstRun.NONE, FirstRun.known(0), "no key in the store (every install from before): nothing owed");
        T.eq(FirstRun.NONE, FirstRun.known(-1), "nonsense: nothing owed");
        T.eq(FirstRun.NONE, FirstRun.known(1), "steps 1 and 2 are the first-run screen's and the sign-in's, never owed");
        T.eq(FirstRun.NONE, FirstRun.known(2), "steps 1 and 2 are never owed");
        T.eq(FirstRun.TOUR, FirstRun.known(FirstRun.TOUR), "the Tour is owed as itself");
    }

    public static void testASignInIsTheFirstRunsOnlyWhileAStepIsOwed() throws Exception {
        T.no(FirstRun.tags(FirstRun.NONE), "nothing owed: a plain sign-in (Settings, the library, Add someone)");
        T.yes(FirstRun.tags(FirstRun.CHECK), "Check owed: the first run's sign-in");
        T.yes(FirstRun.tags(FirstRun.YOURS), "Make it yours owed (a sign-in again after a sign-out): still the first run's");
        T.yes(FirstRun.tags(FirstRun.TOUR), "the Tour owed: still the first run's");
    }

    public static void testTheStepsOpenOnlyWhenOwedAndSignedIn() {
        T.no(FirstRun.shouldOpen(FirstRun.NONE, true), "nothing owed: the app's own start");
        T.no(FirstRun.shouldOpen(FirstRun.CHECK, false), "owed but not signed in: the sign-in comes first");
        T.yes(FirstRun.shouldOpen(FirstRun.CHECK, true), "owed and signed in: Check opens");
        T.yes(FirstRun.shouldOpen(FirstRun.TOUR, true), "the Tour owed and signed in: it opens there");
        T.no(FirstRun.shouldOpen(42, true), "a value no version wrote: nothing opens");
    }

    public static void testARunClosedHalfWayGoesOnAndEndsOnce() {
        int owed = FirstRun.afterOwe(FirstRun.NONE); // the first-run screen: a new device
        T.eq(FirstRun.CHECK, owed, "a new device owes Check");
        owed = FirstRun.afterReached(owed, FirstRun.YOURS); // Continue on Check
        T.eq(FirstRun.YOURS, owed, "Make it yours reached: a run closed now goes on from there");
        T.yes(FirstRun.shouldOpen(owed, true), "the next start (signed in) opens it again, at Make it yours");
        owed = FirstRun.afterReached(owed, 1);
        T.eq(FirstRun.YOURS, owed, "a step that isn't the run's (the header's 1 and 2) changes nothing");
        owed = FirstRun.afterOwe(owed); // the first-run screen again (a sign-out, then setup)
        T.eq(FirstRun.YOURS, owed, "owing again doesn't send it back to Check");
        owed = FirstRun.afterReached(owed, FirstRun.TOUR);
        T.eq(FirstRun.TOUR, owed, "the Tour reached");
        owed = FirstRun.NONE; // done(): Start playing or Skip
        T.no(FirstRun.shouldOpen(owed, true), "done: never opens again");
        T.no(FirstRun.tags(owed), "done: a sign-in is a plain one again");
    }

    public static void testTheFirstRunNeverShowsTheTypedCode() throws Exception {
        String s = src("SignInActivity.java");
        int at = s.indexOf("private void showCode() {");
        T.yes(at >= 0, "SignInActivity.showCode is there");
        String body = s.substring(at, Math.min(s.length(), at + 400));
        T.yes(body.contains("private void showCode() {\n        if (FirstRun.in(getIntent())) {"),
                "showCode's first line turns a first-run sign-in away from the code, whoever calls it");
    }

    public static void testAddSomeoneGetsNoneOfTheFirstRun() throws Exception {
        String i = src("InviteActivity.java");
        T.yes(i.contains("startActivityForResult(FirstRun.tag(this, signInIntent(i)), REQ_SIGNIN)"), "the invite's account sign-in is the first run's");
        T.yes(i.contains("startActivityForResult(signInIntent(i), REQ_ADD)"), "Add someone's sign-in is never marked");
        String p = src("Profiles.java");
        int at = p.indexOf("static void startAdding(");
        T.yes(at >= 0 && p.indexOf("FirstRun.done(a)", at) > at && p.indexOf("FirstRun.done(a)", at) < p.indexOf("static void addResult(", at),
                "adding a second person ends what was owed: they get none of the first run (the invite's and Profiles' Add someone)");
    }

    public static void testTheFirstRunKeepsToTheSafeArea() throws Exception {
        String w = src("WelcomeActivity.java");
        T.yes(w.contains("Look.safeX(this, ") && w.contains("Look.safeY(this, "), "WelcomeActivity's pages sit inside a TV's safe area");
        String h = src("SetupSteps.java");
        T.yes(h.contains("Look.safeX(a, ") && h.contains("Look.safeY(a, "), "the buttons at a step's foot keep to the safe area on a TV");
    }
}
