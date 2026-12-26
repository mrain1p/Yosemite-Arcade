package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 2026-12-25: a party invite pressed in the second RomM replaced both devices' connections never arrived, and nothing
 * said so. An invite now waits for the connection (and one that went down with it is sent again); what a message says
 * about its age is read by the receiving device's clock; and an invite offers Join only while its host is here.
 */
public class AnInviteWaitsForTheConnection {

    private static String read(String f) throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + f).toPath()), StandardCharsets.UTF_8);
    }

    public static void testAnInviteThatWentDownWithTheConnectionIsOwed() {
        T.yes(Party.lostWith(10_000, 12_000), "sent 2 s before the connection was lost");
        T.yes(Party.lostWith(10_000, 10_000), "the same moment");
        T.no(Party.lostWith(10_000, 16_000), "the connection held for 6 s after it: it went");
        T.no(Party.lostWith(10_000, 9_000), "sent on the connection that came after the loss");
        T.no(Party.lostWith(10_000, 0), "nothing was lost");
        T.no(Party.lostWith(0, 5_000), "nothing was sent");
    }

    public static void testBetweenConnectionsAnInviteIsKeptNotDropped() throws Exception {
        String s = read("Party.java");
        int i = s.indexOf("static boolean invite(List<String> names)");
        String body = s.substring(i, s.indexOf("\n    }", i));
        T.yes(body.contains("if (!owes(n)) owed.add(n);"), "kept");
        T.yes(body.contains("The invite goes as soon as you're back."), "and said so");
        T.no(body.contains("Try again in a moment"), "nobody is asked to press again");
        int p = s.indexOf("private static void people()");
        T.yes(s.substring(p, p + 160).contains("sendOwed();"), "sent when the hangout is back");
    }

    /** Review of 2026-12-25: sent once 4 s in, an invite reached only the dead connection of someone who came back later. */
    public static void testAnOwedInviteWaitsForThatPersonsConnection() throws Exception {
        T.no(Party.owedGoes(true, 1000), "heard, but we are only just back");
        T.yes(Party.owedGoes(true, 4000), "heard since the loss, a few seconds in: it goes");
        T.no(Party.owedGoes(false, 4000), "not heard since: their old connection is all RomM lists");
        T.no(Party.owedGoes(false, 30_000), "still waiting for them");
        T.yes(Party.owedGoes(false, 60_000), "after a minute it goes as a last try");
        String s = read("Party.java");
        int i = s.indexOf("private static void owedNow()");
        String body = s.substring(i, s.indexOf("\n    }", i));
        T.yes(body.contains("owedGoes(Hangout.heardSince(n, lost), waited)"), "each name by its own connection");
        T.yes(body.contains("if (!owed.isEmpty()) MAIN.postDelayed(OWED, OWED_STEP_MS);"), "the rest is asked about again");
    }

    public static void testAMessagesAgeIsReadByThisDevicesClock() throws Exception {
        String s = read("Hangout.java");
        int i = s.indexOf("private static void incoming(");
        String body = s.substring(i, s.indexOf("\n    }", i));
        T.yes(body.contains("m.put(\"at\", System.currentTimeMillis());"), "stamped on arrival");
        T.yes(body.indexOf("m.put(\"at\", System.currentTimeMillis());") > body.indexOf("if (\"here\".equals(type))"), "for every kind that is handed on");
    }

    private static TogetherData.Entry invite(String from, String host, String pid) {
        TogetherData.Entry e = new TogetherData.Entry();
        e.kind = "party"; e.from = from; e.host = host; e.pid = pid;
        return e;
    }

    public static void testANewInviteReplacesTheSameHostsOlderParty() {
        T.yes(TogetherData.replaces(invite("sam", "sam", "p2"), invite("Sam", "", "p1")), "the same host, another party: the old one is over");
        T.no(TogetherData.replaces(invite("sam", "sam", "p1"), invite("sam", "sam", "p1")), "the same party (the copy rule handles it)");
        T.no(TogetherData.replaces(invite("sam", "sam", "p2"), invite("ann", "ann", "p1")), "someone else's party stays");
        T.yes(TogetherData.replaces(invite("ann", "sam", "p2"), invite("sam", "sam", "p1")), "a member invited to the host's new party");
        TogetherData.Entry msg = new TogetherData.Entry();
        msg.kind = "message"; msg.from = "sam";
        T.no(TogetherData.replaces(invite("sam", "sam", "p2"), msg), "a message is never replaced");
    }

    public static void testJoinIsOfferedOnlyWhileTheHostIsHere() throws Exception {
        String s = read("TogetherActivity.java");
        T.yes(s.contains("live = mine || System.currentTimeMillis() - e.at < 3 * 3600_000L && (!Hangout.on() || Hangout.online(host));"),
                "the host here, or this device itself between connections");
    }
}
