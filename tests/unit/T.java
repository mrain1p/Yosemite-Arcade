package com.yosemite.arcade;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * The whole test framework. A test class is any class here with `public static void test...()` methods; its NAME
 * says what it defends (SameSaveFilesMeanSameCard). run.ps1 passes every class in tests/unit to main(); classes
 * without test methods (this one, Web) are helpers and are skipped.
 *
 *   T.eq(expected, actual, "why")   T.yes(condition, "why")   T.no(condition, "why")
 *   T.priv(SomeClass.class, "privateStaticMethod", args...)   // logic that is private in the app
 */
public final class T {

    /**
     * Tests that fail today because the APP is suspected wrong, not the test: "Class.method" -> what is wrong.
     * They run and are shown, but don't fail the run. Fix the app, then delete the line (a listed test that passes
     * is reported, so the list can't go stale quietly).
     */
    static final String[][] KNOWN_FAILING = {
            {"PlayersPackOntoSeatsInOrder.testAPhoneJoiningOnALowerNumberIsNotCutOffAgain",
                    "StreamInput.remap() walks the players in order and announces a phone inside the loop: when a phone joins on a"
                    + " lower number than a phone already playing, its \"js,c\" for our seat goes out BEFORE the other phone's \"js,d\""
                    + " for that same gamepad, so the server is told the pad left right after it joined"},
            {"DaysAgoAreCalendarDays.testYesterdayIsStillYesterdayAfterTheClocksWentForward",
                    "HomeFeed.ago / dayTag count days as (midnight - midnight) / 24 h. The day the clocks go forward is 23 h long, so"
                    + " across it everything reads one day too recent (yesterday shows as today)"},
    };

    private T() { }

    static final class Failed extends RuntimeException { Failed(String m) { super(m); } }

    static void yes(boolean cond, String why) { if (!cond) throw new Failed(why); }

    static void no(boolean cond, String why) { if (cond) throw new Failed(why); }

    static void eq(Object expected, Object actual, String why) {
        if (!Objects.deepEquals(expected, actual)) throw new Failed(why + ": expected <" + show(expected) + "> but was <" + show(actual) + ">");
    }

    private static String show(Object o) {
        if (o instanceof Object[]) return Arrays.deepToString((Object[]) o);
        if (o instanceof int[]) return Arrays.toString((int[]) o);
        if (o instanceof byte[]) return Arrays.toString((byte[]) o);
        return String.valueOf(o);
    }

    /** Calls a private static method of an app class (found by name and number of arguments). */
    static Object priv(Class<?> c, String name, Object... args) {
        for (Method m : c.getDeclaredMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != args.length || !Modifier.isStatic(m.getModifiers())) continue;
            try {
                m.setAccessible(true);
                return m.invoke(null, args);
            } catch (InvocationTargetException e) {
                Throwable t = e.getCause();
                throw t instanceof RuntimeException ? (RuntimeException) t : new RuntimeException(t);
            } catch (IllegalArgumentException wrongTypes) {
                // another method of the same name: keep looking
            } catch (IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        }
        throw new Failed(c.getSimpleName() + "." + name + "(" + args.length + " arguments) isn't there any more");
    }

    /** The checkout the tests run against (run.ps1 passes it), for the few tests that read a project file. */
    static java.io.File repo() { return new java.io.File(System.getProperty("arcade.repo", ".")); }

    private static String known(String test) {
        for (String[] k : KNOWN_FAILING) if (k[0].equals(test)) return k[1];
        return null;
    }

    public static void main(String[] classNames) throws Exception {
        long t0 = System.nanoTime();
        int passed = 0, classes = 0;
        List<String> failed = new ArrayList<>(), knownBad = new ArrayList<>(), healed = new ArrayList<>();
        Arrays.sort(classNames);
        for (String cn : classNames) {
            Class<?> c = Class.forName("com.yosemite.arcade." + cn, false, T.class.getClassLoader());
            List<Method> tests = new ArrayList<>();
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().startsWith("test") && Modifier.isStatic(m.getModifiers()) && Modifier.isPublic(m.getModifiers())
                        && m.getParameterCount() == 0) tests.add(m);
            }
            if (tests.isEmpty()) continue;
            tests.sort((a, b) -> a.getName().compareTo(b.getName()));
            classes++;
            int ok = 0;
            long c0 = System.nanoTime();
            List<String> lines = new ArrayList<>();
            for (Method m : tests) {
                String id = cn + "." + m.getName(), why = known(id), err = null;
                try {
                    m.invoke(null);
                } catch (InvocationTargetException e) {
                    Throwable t = e.getCause();
                    while (t instanceof ExceptionInInitializerError && t.getCause() != null) t = t.getCause();
                    err = t instanceof Failed ? t.getMessage() : t + where(t);
                }
                if (err == null && why == null) { ok++; passed++; }
                else if (err == null) { passed++; ok++; healed.add(id); }
                else if (why != null) { knownBad.add(id); lines.add("known " + id + ": " + err + "\n      (" + why + ")"); }
                else { failed.add(id); lines.add("FAIL  " + id + ": " + err); }
            }
            System.out.println((ok == tests.size() ? "ok    " : "      ") + cn + "  (" + ok + " of " + tests.size() + ", " + (System.nanoTime() - c0) / 1_000_000 + " ms)");
            for (String l : lines) System.out.println(l);
        }
        for (String h : healed) System.out.println("note  " + h + " passes now: take it out of T.KNOWN_FAILING");
        long ms = (System.nanoTime() - t0) / 1_000_000;
        String tail = (knownBad.isEmpty() ? "" : ", " + knownBad.size() + " known failing (suspected app bugs)") + " [" + classes + " classes, " + ms + " ms]";
        if (failed.isEmpty()) System.out.println("unit tests: " + passed + " passed" + tail);
        else System.out.println("UNIT TESTS FAILED: " + failed.size() + " failed (" + String.join(", ", failed) + "), " + passed + " passed" + tail);
        System.exit(failed.isEmpty() ? 0 : 1); // exit: some app classes own thread pools that would keep the JVM up
    }

    /** Where in the app (or test) an unexpected exception came from: its first frame of ours. */
    private static String where(Throwable t) {
        for (StackTraceElement e : t.getStackTrace()) {
            if (e.getClassName().startsWith("com.yosemite.arcade.") && !e.getClassName().endsWith(".T")) return " at " + e.getFileName() + ":" + e.getLineNumber();
        }
        return "";
    }
}
