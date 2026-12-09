package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Listeners: the one way a screen is told about a change (the party, the phones, the chat history, Play together's
 * inbox, a save's picture). Until 0.27.42 each of these was a single slot: the last screen to set it won, and a
 * screen that cleared it with "= null" as it went could take away the next screen's (PartyActivity's
 * Party.onChange(null), SettingsPlayers' Phones.onChange = null).
 */
public final class AScreenThatGoesTakesAwayOnlyItsOwnListener {

    public static void testEachListenerIsToldInTheOrderAdded() {
        Listeners<Runnable> l = new Listeners<>();
        List<String> told = new ArrayList<>();
        Runnable a = () -> told.add("a"), b = () -> told.add("b");
        T.no(l.any(), "nobody yet");
        l.add(a);
        l.add(b);
        Listeners.run(l);
        T.eq("[a, b]", told.toString(), "both, in order");
        T.yes(l.any(), "someone listens");
    }

    public static void testTheSameListenerAddedTwiceIsToldOnce() {
        Listeners<Runnable> l = new Listeners<>();
        List<String> told = new ArrayList<>();
        Runnable a = () -> told.add("a");
        l.add(a);
        l.add(a); // (a screen's onResume twice without an onPause between)
        Listeners.run(l);
        T.eq("[a]", told.toString(), "once");
        l.remove(a);
        T.no(l.any(), "one remove takes it away");
    }

    public static void testAScreenGoingLateLeavesTheNextOnesListener() {
        Listeners<Runnable> l = new Listeners<>();
        List<String> told = new ArrayList<>();
        Runnable first = () -> told.add("first"), next = () -> told.add("next");
        l.add(first);
        l.add(next);     // the next screen comes up before the first one's onPause
        l.remove(first); // the first one goes
        Listeners.run(l);
        T.eq("[next]", told.toString(), "the next screen still hears");
        l.remove(first);
        T.yes(l.has(next), "removing a listener that isn't there changes nothing");
    }

    public static void testAnEqualButOtherListenerIsNotTakenAway() {
        Listeners<String> l = new Listeners<>();
        String mine = new String("screen"), theirs = new String("screen");
        l.add(mine);
        l.add(theirs);
        l.remove(new String("screen"));
        List<String> told = new ArrayList<>();
        l.each(told::add);
        T.eq(2, told.size(), "removal is by identity, not equals");
        l.remove(mine);
        T.yes(l.has(theirs), "theirs stays");
        T.no(l.has(mine), "mine went");
    }

    public static void testAListenerThatRemovesItselfWhileToldDoesntStopTheOthers() {
        final Listeners<Runnable> l = new Listeners<>();
        final List<String> told = new ArrayList<>();
        final Runnable[] self = new Runnable[1];
        self[0] = () -> { told.add("a"); l.remove(self[0]); l.add(() -> told.add("late")); };
        l.add(self[0]);
        l.add(() -> told.add("b"));
        Listeners.run(l);
        T.eq("[a, b]", told.toString(), "this telling goes through the list as it was");
        told.clear();
        Listeners.run(l);
        T.eq("[b, late]", told.toString(), "the next one has the change");
    }

    public static void testChangesFromOtherThreadsWhileTellingAreSafe() throws Exception {
        final Listeners<Runnable> l = new Listeners<>();
        final AtomicBoolean stop = new AtomicBoolean();
        final List<Throwable> broke = Collections.synchronizedList(new ArrayList<Throwable>());
        final CountDownLatch done = new CountDownLatch(2);
        Runnable changer = () -> {
            try {
                while (!stop.get()) { Runnable r = () -> { }; l.add(r); l.remove(r); }
            } catch (Throwable t) { broke.add(t); }
            done.countDown();
        };
        new Thread(changer).start();
        new Thread(changer).start();
        long until = System.currentTimeMillis() + 300;
        try {
            while (System.currentTimeMillis() < until) Listeners.run(l);
        } catch (Throwable t) { broke.add(t); }
        stop.set(true);
        T.yes(done.await(5, TimeUnit.SECONDS), "the changers end");
        T.eq(0, broke.size(), "nothing broke: " + broke);
        T.no(l.any(), "every one added was taken away");
    }
}
