package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 2026-12-25: RomM dropped a host TV's hangout connection twice in a minute ("server closed the stream": it recycles a
 * worker now and then). Each device came back as a new connection, RomM went on listing the old ones, and an old one
 * had been heard seconds before, so it counted as here for up to 150 s. The party took a member's new connection for a
 * second device of theirs: its "my call is on" was dropped, the host kept calling the dead connection ("Voice can't
 * connect"), and nobody said it again once the old one had timed out. Three things now: a connection in doubt is asked
 * privately and stops counting after 4 s of silence (Hangout.probe); a device tells its watchers when its own
 * connection is new; and when someone's connection in the party changes, the call is set up with the new one.
 */
public class AReconnectKeepsThePartyAndItsCall {

    private static String read(String f) throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + f).toPath()), StandardCharsets.UTF_8);
    }

    public static void testAConnectionThatAnsweredStillCounts() {
        T.yes(Hangout.answered(5000L, 5000L), "heard at the moment it was asked");
        T.yes(Hangout.answered(5100L, 5000L), "heard after it was asked");
        T.no(Hangout.answered(4999L, 5000L), "last heard before the question: silence");
        T.no(Hangout.answered(null, 5000L), "never heard");
    }

    public static void testOnlyAConnectionThatAnswersSuchQuestionsIsDropped() throws Exception {
        String s = read("Hangout.java");
        T.yes(s.contains("if (room == null || !probesFrom.contains(k) || !heard.containsKey(k) || probing.containsKey(k)) return;"),
                "a device on a build that never answers is not taken for gone");
        T.yes(s.contains(".put(\"probes\", true)"), "every \"here\" says we answer");
        T.yes(s.contains("if (direct && m.optBoolean(\"probes\")) probesFrom.add(k);"), "taken only from its private word");
        T.yes(s.contains("if (direct && m.optBoolean(\"again\")) { try { sendKey(\"here\", hereBody(false), k); }"),
                "answered every time, to that connection only, with a plain \"here\" (no question back)");
        T.eq(Hangout.PROBE_MS, 4000L, "four seconds of silence");
    }

    public static void testThePartyAsksWhereverItTurnsAConnectionAway() throws Exception {
        String s = read("Party.java");
        T.yes(s.contains("Hangout.probe(at.get(k)); // (is the known one really still there?"), "a join from another connection");
        T.yes(s.contains("{ Hangout.probe(theirs); return true; }\n                PartyCall.heard(") || s.contains("{ Hangout.probe(theirs); return true; }\r\n                PartyCall.heard("),
                "a call switch from another connection");
        T.yes(s.contains("if (!takesOver(hostKey, fk, Hangout.alive(hostKey))) { Hangout.probe(hostKey); return true; }"), "the host's word from another connection");
        T.yes(s.contains("if (Hangout.alive(theirs)) { Hangout.probe(theirs); return false; }"), "a leave from another connection");
    }

    public static void testTheCallFollowsAConnectionThatChanged() throws Exception {
        T.yes(Party.callMoves("sam#a1", "sam#b2"), "another connection than the one known");
        T.no(Party.callMoves("sam#a1", "sam#a1"), "the same one");
        T.no(Party.callMoves(null, "sam#b2"), "none known before: a first join, the usual call start");
        T.no(Party.callMoves("", "sam#b2"), "none known before (empty)");
        T.no(Party.callMoves("sam#a1", ""), "no new one");
        String s = read("Party.java");
        T.yes(s.contains("movedTo(from, at.put(from.toLowerCase(java.util.Locale.ROOT), m.optString(\"fromKey\")), m.optString(\"fromKey\"));"), "host: a join on a new connection");
        T.yes(s.contains("movedTo(n, at.put(k, theirs = later), later);"), "host: the old one is gone and they wait on a new one");
        T.yes(s.contains("if (was != null && !e.getKey().equalsIgnoreCase(Hangout.me())) movedTo(e.getKey(), was, e.getValue());"), "member: the host says someone moved");
        int m = s.indexOf("private static void movedTo(");
        String body = s.substring(m, s.indexOf("\n    }", m));
        T.yes(body.contains("PartyCall.heard(was, name, false);"), "the call to the old connection ends");
        T.yes(body.contains("put(\"on\", true).put(\"ask\", true)"), "and both say their call is on again");
    }

    public static void testADevicesOwnNewConnectionIsToldAtOnce() throws Exception {
        String s = read("Hangout.java");
        int in = s.indexOf("if (!was) log(\"Hangout: in (\"");
        T.yes(s.substring(in, in + 520).contains("for (Runnable r : watchers) r.run();"), "the party and the call hear it without waiting for someone to come or go");
    }

    public static void testAnInviteNobodyAnswersStopsOfferingJoin() throws Exception {
        String s = read("Party.java");
        int n = s.indexOf("private static final Runnable NO_ANSWER");
        T.yes(s.substring(n, n + 420).contains("TogetherData.partyOver(app, id);"), "no answer: its invite goes");
        int l = s.indexOf("endedBy(\"The party ended: the connection to \"");
        T.yes(s.substring(l - 200, l).contains("TogetherData.partyOver(app, id);"), "the host was lost: its invite goes");
    }

    public static void testTheCameraQuestionNeverWaitsOnAScreen() throws Exception {
        String s = read("LocalMedia.java");
        T.yes(s.contains("if (known == null) return askCamera(app);"), "only the first question of a run asks Android itself");
        T.yes(s.contains("Work.SOON.execute(() -> askCamera(app));"), "later ones are asked again in the background");
        T.yes(read("Hangout.java").contains("LocalMedia.warmCamera(app);"), "and the first is asked in the background, when a screen first holds the hangout");
    }

    /**
     * The same night: after a member's second reconnect the host said "connecting" every 30 s and the member's call
     * said nothing. The member's page had kept its call to the host from before its key changed, and with it the old
     * answer to "who offers": both sides waited, or the kept call answered an offer it could never complete. Every
     * order of the keys is tried in node: tests/call/rekey.mjs.
     */
    public static void testOurOwnNewConnectionStartsEveryCallAgain() throws Exception {
        String s = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/assets/call.html").toPath()), StandardCharsets.UTF_8);
        T.yes(s.contains("if (!was || !me || was === me) return;"), "only when our key really changed (the helpers arriving is no reason)");
        T.yes(s.contains("Object.keys(peers).forEach(function (k) { var n = tries[k]; hang(k); if (n) tries[k] = n; });"),
                "each call is hung up, for callPeers to start it with today's keys; what was tried so far is kept");
        T.yes(new java.io.File(T.repo(), "tests/call/rekey.mjs").isFile(), "the node run that tries every order of the keys");
    }

    /**
     * Both devices of a party dropped at the same moment (the fault proxy in front of two emulators, 2026-12-25): the
     * member came back first and sent its join to the host's old connection, where nobody was. It is said once per
     * connection, so the host never learned the member's new one: it threw the member's "my call is on" away,
     * dropped the member half a minute later, took it back in with no connection known before, and asked for no
     * call. The party held, the voice never came back.
     */
    public static void testAMemberJoinsAgainWhenTheHostIsOnANewConnection() throws Exception {
        T.yes(Party.joinsAgain("kim#a1", "kim#b2"), "the host speaks from another connection than the one known");
        T.no(Party.joinsAgain("kim#a1", "kim#a1"), "the same one: the join it has stands");
        T.no(Party.joinsAgain("", "kim#b2"), "none known yet: the first state of a party just joined");
        T.no(Party.joinsAgain(null, "kim#b2"), "none known yet");
        T.no(Party.joinsAgain("kim#a1", ""), "no connection named");
        String s = read("Party.java");
        T.yes(s.contains("boolean hostMoved = joinsAgain(hostKey, fk);"), "decided before the new one is taken as known");
        T.yes(s.contains("if (hostMoved && sentAs.equals(asKey) && !asKey.isEmpty()) to(host, \"party-join\", null);"),
                "sent again, unless this very state made us send it (our own connection was new too and unsaid)");
    }

    public static void testSomeoneBackWithNoConnectionKnownIsAskedForTheirCall() throws Exception {
        T.yes(Party.callAsks("sam#a1", "sam#b2"), "another connection than the one known");
        T.yes(Party.callAsks(null, "sam#b2"), "none known: taken for gone and back, their call was on all along");
        T.yes(Party.callAsks("", "sam#b2"), "none known (empty)");
        T.no(Party.callAsks("sam#a1", "sam#a1"), "the same one: nothing to ask");
        T.no(Party.callAsks("sam#a1", ""), "no connection named");
        String s = read("Party.java");
        T.yes(s.contains("if (!callAsks(was, now)) return;"), "asked whenever the connection is news");
        T.yes(s.contains("if (callMoves(was, now)) PartyCall.heard(was, name, false);"), "and the old call ends only where one was known");
    }
}
