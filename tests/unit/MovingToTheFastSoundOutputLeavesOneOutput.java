package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A game on the slow sound output moves to the fast one when it is free (AudioEngine.tryFast). The move is whole or
 * not at all: whichever step fails, exactly one output is left playing and the other is closed. And no output is
 * closed under the sound lock: a close waits up to 200 ms for the output to stop, and the sound thread, the stats and
 * the network thread all take that lock (review 2026-12-08, SP-K9).
 */
public final class MovingToTheFastSoundOutputLeavesOneOutput {

    /** Outputs that are only numbers: 1 is the slow one the game opened on, 2 the fast one. Any step can fail. */
    static final class Outputs implements AudioEngine.Outputs {
        final Set<Long> open = new LinkedHashSet<>();
        final List<String> closedUnderLock = new ArrayList<>();
        Object lock;
        String failAt = "";

        Outputs() { open.add(1L); }
        private void step(String what) { if (failAt.equals(what)) throw new IllegalStateException(what); }

        public long open(int rate, int channels, int target, int high, boolean fastOnly) { step("open"); open.add(2L); return 2L; }
        public int write(long h, short[] pcm, int frames) { return frames; }
        public void stats(long h, long[] st) { step("stats " + h); st[1] = h == 1 ? 7 : 0; st[4] = h == 2 ? 1 : 0; }
        public void setLevels(long h, int target, int high) { }
        public void setGain(long h, int gainQ8) { step("gain " + h); }
        public void setQuiet(long h) { }
        public void close(long h) {
            if (Thread.holdsLock(lock)) closedUnderLock.add("output " + h);
            step("close " + h);
            open.remove(h);
        }
    }

    /** An engine playing a game on the slow output, with the stand-in's outputs. */
    private static AudioEngine playingSlow(Outputs o) {
        AudioEngine e = new AudioEngine(o);
        set(e, "running", true);
        set(e, "out", 1L);
        o.lock = get(e, "outLock");
        return e;
    }

    public static void testTheGameMovesAndTheSlowOutputClosesOffTheLock() {
        Outputs o = new Outputs();
        AudioEngine e = playingSlow(o);
        call(e, "tryFast");
        T.eq("[2]", o.open.toString(), "only the fast output is left open");
        T.eq(2L, get(e, "out"), "the game plays on the fast one");
        T.yes(e.fast(), "and knows it");
        T.eq(7L, e.underruns(), "the slow output's dropouts still count");
        T.eq("[]", o.closedUnderLock.toString(), "the slow output was closed with the sound lock let go");
        T.eq("the fast sound output is free: moved to it", e.targetNote, "the event log says so");
    }

    public static void testAFailureAtAnyStepLeavesTheSlowOutputPlaying() {
        for (String step : new String[] { "stats 1", "gain 2", "stats 2" }) {
            Outputs o = new Outputs();
            AudioEngine e = playingSlow(o);
            o.failAt = step;
            call(e, "tryFast");
            T.eq("[1]", o.open.toString(), step + " failed: the fast output is closed again, the slow one plays on");
            T.eq(1L, get(e, "out"), step + " failed: the game is still on the slow output");
            T.no(e.fast(), step + " failed: not called fast");
            T.eq("[]", o.closedUnderLock.toString(), step + " failed: closed with the sound lock let go");
            T.yes(e.targetNote.endsWith("stayed on the slow one, the fast one closed"), step + " failed: the event log says so: " + e.targetNote);
            T.no((Boolean) get(e, "fastTrying"), step + " failed: it will be asked for again later");
        }
    }

    public static void testAFastOutputThatWontOpenChangesNothing() {
        Outputs o = new Outputs();
        AudioEngine e = playingSlow(o);
        o.failAt = "open";
        call(e, "tryFast");
        T.eq("[1]", o.open.toString(), "the slow output plays on");
        T.eq(1L, get(e, "out"), "the game is still on it");
        T.yes(e.targetNote.contains("stayed on the slow one"), "the event log says so: " + e.targetNote);
    }

    public static void testAGameThatEndedMeanwhileClosesTheFastOne() {
        Outputs o = new Outputs();
        AudioEngine e = playingSlow(o);
        set(e, "running", false);
        call(e, "tryFast");
        T.eq("[1]", o.open.toString(), "the fast output is closed (the slow one is the ending game's to close)");
        T.eq(1L, get(e, "out"), "nothing moved");
        T.eq("[]", o.closedUnderLock.toString(), "closed with the sound lock let go");
    }

    public static void testASlowOutputThatWontCloseStillLeavesTheGameOnTheFastOne() {
        Outputs o = new Outputs();
        AudioEngine e = playingSlow(o);
        o.failAt = "close 1";
        call(e, "tryFast");
        T.eq(2L, get(e, "out"), "the game plays on the fast output");
        T.yes(e.fast(), "and knows it");
        T.yes(e.targetNote.startsWith("closing the slow sound output failed"), "the event log says what went wrong: " + e.targetNote);
    }

    public static void testClosingAnOutputHoldsNobodyUp() {
        Outputs o = new Outputs();
        AudioEngine e = playingSlow(o);
        call(e, "closeOutput");
        T.eq("[]", o.open.toString(), "the output is closed");
        T.eq(0L, get(e, "out"), "and gone from the engine before it was closed");
        T.eq("[]", o.closedUnderLock.toString(), "closed with the sound lock let go");
    }

    // ---- the engine's private state ------------------------------------------------------------

    private static Field field(String name) throws Exception {
        Field f = AudioEngine.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static Object get(AudioEngine e, String name) {
        try { return field(name).get(e); } catch (Exception x) { throw new RuntimeException(x); }
    }

    private static void set(AudioEngine e, String name, Object value) {
        try { field(name).set(e, value); } catch (Exception x) { throw new RuntimeException(x); }
    }

    private static void call(AudioEngine e, String name) {
        try {
            Method m = AudioEngine.class.getDeclaredMethod(name);
            m.setAccessible(true);
            m.invoke(e);
        } catch (Exception x) { throw new RuntimeException(x); }
    }
}
