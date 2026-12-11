package com.yosemite.arcade;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * SearchFilters keeps the consoles and the genre / region values of the server in use. A read that was asked for
 * on one server and carried out after a switch comes with the last server's address: what it brings is handed to
 * its caller and not kept as this server's (Auth.ours is the one home for "an address of the server in use").
 * And a switch never waits for a read: forget() only replaces what is kept.
 * Review 2026-12-11 (read in the code, never seen on a device): forget() took the lock the consoles are read
 * under, so a switch could hold the main thread for one request; and Filters could list the last server's genres.
 */
public final class WhatAnotherServerAnswersIsNotKeptAsThisOnes {

    private static final String CONSOLES = "[{\"slug\":\"nes\",\"id\":7,\"rom_count\":12}]";

    private static Web.Page romm(final CountDownLatch hold) {
        return x -> {
            if (hold != null) hold.await(10, TimeUnit.SECONDS);
            Web.send(x, 200, "application/json", CONSOLES.getBytes("UTF-8"));
        };
    }

    /** Makes base the server in use (null: none), as Auth.load does from the store. */
    private static void ours(String base) throws Exception {
        java.lang.reflect.Field f = Auth.class.getDeclaredField("active");
        f.setAccessible(true);
        java.lang.reflect.Constructor<?> k = f.getType().getDeclaredConstructors()[0];
        k.setAccessible(true);
        f.set(null, k.newInstance(null, null, base == null ? null : Romm.origin(base), null, null));
    }

    public static void testConsolesOfTheServerInUseAreKept() throws Exception {
        try (Web web = new Web(romm(null))) {
            ours(web.base);
            SearchFilters.forget();
            Map<String, Integer> ids = SearchFilters.platforms(web.base);
            T.eq(7, (int) ids.get("nes"), "the caller gets the consoles");
            T.eq(12, SearchFilters.libraryTotal(), "and they are kept");
            SearchFilters.platforms(web.base);
            T.eq(1, web.asked.size(), "kept: not read again");
        } finally { SearchFilters.forget(); ours(null); }
    }

    public static void testConsolesOfAnotherServerAreHandedOverButNotKept() throws Exception {
        try (Web web = new Web(romm(null))) {
            ours("http://another.example:8080");
            SearchFilters.forget();
            Map<String, Integer> ids = SearchFilters.platforms(web.base);
            T.eq(7, (int) ids.get("nes"), "the caller still gets what was read, for its own question");
            T.eq(0, SearchFilters.libraryTotal(), "nothing of it is kept as this server's");
        } finally { SearchFilters.forget(); ours(null); }
    }

    public static void testValuesAreNotAskedOfAnotherServer() throws Exception {
        try (Web web = new Web(romm(null))) {
            ours("http://another.example:8080");
            SearchFilters.forget();
            SearchFilters.loadValues(web.base);
            T.eq(0, web.asked.size(), "nothing asked of a server that is not the one in use");
        } finally { SearchFilters.forget(); ours(null); }
    }

    public static void testASwitchDoesNotWaitForAReadOfTheConsoles() throws Exception {
        final CountDownLatch hold = new CountDownLatch(1);
        try (Web web = new Web(romm(hold))) {
            ours(web.base);
            SearchFilters.forget();
            final String base = web.base;
            Thread read = new Thread(() -> SearchFilters.platforms(base));
            read.start();
            for (int i = 0; i < 200 && web.asked.isEmpty(); i++) Thread.sleep(10); // (the read is under way, lock held)
            T.eq(1, web.asked.size(), "the read is under way");
            Thread forget = new Thread(SearchFilters::forget);
            forget.start();
            forget.join(2000);
            T.no(forget.isAlive(), "forget came back while the read was still waiting for RomM");
            hold.countDown();
            read.join(5000);
            T.eq(0, SearchFilters.libraryTotal(), "the late answer went into what was kept before the switch");
        } finally { hold.countDown(); SearchFilters.forget(); ours(null); }
    }
}
