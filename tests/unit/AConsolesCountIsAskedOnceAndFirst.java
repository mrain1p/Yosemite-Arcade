package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A console's page asks RomM for its number of games ahead of the library's round of every console, and the two never
 * ask at once for the same console (OneAsk). Up to 0.27.19 the page's question queued behind the whole round on
 * GameCounts' two threads: on a first start the page showed the number of files for many seconds, and RomM was asked
 * twice for that console.
 */
public final class AConsolesCountIsAskedOnceAndFirst {

    private static final String SRC = "app/java/com/yosemite/arcade/";

    private static String read(String name) throws Exception {
        java.io.File f = new java.io.File(T.repo(), SRC + name);
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
    }

    public static void testASecondAskerWhileTheFirstIsOnItsWayGetsThatAnswer() throws Exception {
        final OneAsk<String> once = new OneAsk<>();
        final AtomicInteger asked = new AtomicInteger();
        final CountDownLatch inside = new CountDownLatch(1), release = new CountDownLatch(1);
        final List<Integer> got = Collections.synchronizedList(new ArrayList<Integer>());
        Thread round = new Thread(() -> once.ask("home:21", () -> {
            asked.incrementAndGet();
            inside.countDown();
            try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            return 592;
        }, got::add));
        round.start();
        T.yes(inside.await(5, TimeUnit.SECONDS), "the round is asking");
        boolean pageAsked = once.ask("home:21", () -> { asked.incrementAndGet(); return 600; }, got::add);
        T.no(pageAsked, "the page doesn't ask again: it waits for the round's answer");
        T.eq(0, got.size(), "and returns at once, nothing answered yet");
        release.countDown();
        round.join(5000);
        T.eq(1, asked.get(), "RomM asked once");
        T.eq("[592, 592]", got.toString(), "both have the one answer");
        T.yes(once.ask("home:21", () -> 593, n -> { }), "nothing on its way any more: the next one asks");
    }

    public static void testOnceAnsweredTheNextOneAsksAgain() {
        OneAsk<String> once = new OneAsk<>();
        AtomicInteger asked = new AtomicInteger();
        List<Integer> got = new ArrayList<>();
        T.yes(once.ask("home:21", () -> { asked.incrementAndGet(); return 592; }, got::add), "asked");
        T.yes(once.ask("home:21", () -> { asked.incrementAndGet(); return 593; }, got::add), "asked again later");
        T.eq(2, asked.get(), "two questions, one after the other");
        T.eq("[592, 593]", got.toString(), "each its own answer");
    }

    public static void testAFailedQuestionAnswersEveryoneWithMinusOne() {
        OneAsk<String> once = new OneAsk<>();
        List<Integer> got = new ArrayList<>();
        once.ask("home:4", () -> { throw new RuntimeException("no answer"); }, got::add);
        T.eq("[-1]", got.toString(), "RomM didn't answer: -1, and the waiters are let go");
        T.yes(once.ask("home:4", () -> 5, got::add), "not stuck on its way: the next one asks");
        T.eq("[-1, 5]", got.toString(), "and hears its own answer");
    }

    public static void testTheConsolesPageAsksFirstAndOnItsOwnThreads() throws Exception {
        String counts = read("GameCounts.java");
        int at = counts.indexOf("static void askAside(");
        T.yes(at > 0, "askAside found");
        String aside = counts.substring(at, counts.indexOf("\n    }\n", at));
        T.no(aside.contains("ASK.execute"), "the page's question doesn't queue behind the library's round");
        T.yes(aside.contains("askOnce("), "and is asked once with the round's");
        at = counts.indexOf("static void fill(");
        T.yes(counts.substring(at).contains("askOnce("), "the round asks through the same door");

        String page = read("GamesActivity.java");
        at = page.indexOf("private void loadConsole()");
        String load = page.substring(at, page.indexOf("\n    }\n", at));
        int ask = load.indexOf("askCount(b, files)"), played = load.indexOf("loadPlayed(b)");
        T.yes(ask > 0 && ask < played, "the page asks for its number before its rows");
    }
}
