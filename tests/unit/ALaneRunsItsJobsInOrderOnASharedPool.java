package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Work: the app's background work runs on a few shared pools with a cap each, and what must keep its order (the
 * player's changes to RomM, the chat history's files, a slow lookup one at a time) runs on a lane of one of them.
 * Until 0.27.42 each class had its own executor, and four of them had no cap at all.
 */
public final class ALaneRunsItsJobsInOrderOnASharedPool {

    private static void pause(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) { } }

    public static void testALaneOfOneRunsItsJobsOneAtATimeInOrder() throws Exception {
        ExecutorService pool = Work.pool("test-pool", 4);
        Executor lane = Work.lane("test-lane", pool);
        final List<Integer> order = Collections.synchronizedList(new ArrayList<Integer>());
        final AtomicInteger inside = new AtomicInteger(), most = new AtomicInteger();
        final CountDownLatch all = new CountDownLatch(30);
        for (int i = 0; i < 30; i++) {
            final int n = i;
            lane.execute(() -> {
                most.accumulateAndGet(inside.incrementAndGet(), Math::max);
                pause(n % 3);
                order.add(n);
                inside.decrementAndGet();
                all.countDown();
            });
        }
        T.yes(all.await(10, TimeUnit.SECONDS), "every job ran");
        T.eq(1, most.get(), "never two at once");
        List<Integer> want = new ArrayList<>();
        for (int i = 0; i < 30; i++) want.add(i);
        T.eq(want, order, "in the order given (an add then a remove reaches RomM in that order)");
    }

    public static void testAWiderLaneRunsAtMostItsWidth() throws Exception {
        ExecutorService pool = Work.pool("test-pool", 6);
        Executor lane = Work.lane("test-lane", pool, 2);
        final AtomicInteger inside = new AtomicInteger(), most = new AtomicInteger();
        final CountDownLatch all = new CountDownLatch(12);
        for (int i = 0; i < 12; i++) {
            lane.execute(() -> {
                most.accumulateAndGet(inside.incrementAndGet(), Math::max);
                pause(15);
                inside.decrementAndGet();
                all.countDown();
            });
        }
        T.yes(all.await(10, TimeUnit.SECONDS), "every job ran");
        T.eq(2, most.get(), "two at a time, never more");
    }

    public static void testAPoolNeverRunsMoreThanItsCap() throws Exception {
        ExecutorService pool = Work.pool("test-pool", 3);
        final AtomicInteger inside = new AtomicInteger(), most = new AtomicInteger();
        final CountDownLatch all = new CountDownLatch(20);
        for (int i = 0; i < 20; i++) {
            pool.execute(() -> {
                most.accumulateAndGet(inside.incrementAndGet(), Math::max);
                pause(10);
                inside.decrementAndGet();
                all.countDown();
            });
        }
        T.yes(all.await(10, TimeUnit.SECONDS), "the work past the cap waited its turn and ran");
        T.eq(3, most.get(), "at most three threads");
    }

    public static void testAJobThatThrowsDoesntStopTheLane() throws Exception {
        Executor quiet = r -> new Thread(() -> { try { r.run(); } catch (RuntimeException ignored) { } }).start();
        Executor lane = Work.lane("test-lane", quiet);
        final CountDownLatch after = new CountDownLatch(1);
        lane.execute(() -> { throw new IllegalStateException("a job fails"); });
        lane.execute(after::countDown);
        T.yes(after.await(5, TimeUnit.SECONDS), "the next job still runs");
    }

    public static void testWhileALaneJobRunsItsThreadCarriesTheLanesName() throws Exception {
        ExecutorService pool = Work.pool("test-pool", 1);
        Executor lane = Work.lane("arcade-writes", pool);
        final String[] seen = new String[2];
        final CountDownLatch done = new CountDownLatch(2);
        lane.execute(() -> { seen[0] = Thread.currentThread().getName(); done.countDown(); });
        T.yes(done.getCount() >= 1 && waitFor(done, 1), "the lane's job ran");
        pool.execute(() -> { seen[1] = Thread.currentThread().getName(); done.countDown(); });
        T.yes(done.await(5, TimeUnit.SECONDS), "the pool's own job ran");
        T.eq("arcade-writes", seen[0], "the lane's name while its job runs");
        T.eq("test-pool-1", seen[1], "the pool's own name again after it");
    }

    private static boolean waitFor(CountDownLatch l, long left) throws InterruptedException {
        long until = System.currentTimeMillis() + 5000;
        while (l.getCount() > left && System.currentTimeMillis() < until) Thread.sleep(5);
        return l.getCount() <= left;
    }
}
