package com.yosemite.arcade;

/**
 * CrashLog.kind: what an end Android recorded counts as in Recent errors & events. A beta TV showed "1 error" for
 * "Android closed the app to free memory": Android tidying up, nothing the app did wrong (2026-12-24).
 */
public final class ClosedForMemoryIsNotAnError {

    public static void testClosedToFreeMemoryIsAnEvent() {
        T.yes(DebugLog.EVENT.equals(CrashLog.kind(3)), "REASON_LOW_MEMORY is " + CrashLog.kind(3));
    }

    public static void testALineKeptByAnOlderVersionStopsCountingToo() {
        T.no(DebugLog.isError("09:12:03  CRASH  Last time (Dec 24 09:12:03): Android closed the app to free memory"), "an old kept line");
        T.yes(DebugLog.isError("09:12:03  CRASH  Last time (Dec 24 09:12:03): Android closed the app: it wasn't responding"), "a freeze");
        T.yes(DebugLog.isError("09:12:03  ERROR  Save picture: refused (403)"), "an error");
        T.no(DebugLog.isError("09:12:03  EVENT  Party: started"), "an event");
    }

    public static void testAFreezeAndANativeCrashStillCount() {
        T.yes(DebugLog.CRASH.equals(CrashLog.kind(6)), "REASON_ANR");
        T.yes(DebugLog.CRASH.equals(CrashLog.kind(5)), "REASON_CRASH_NATIVE");
        T.yes(DebugLog.CRASH.equals(CrashLog.kind(9)), "REASON_EXCESSIVE_RESOURCE_USAGE");
        T.yes(DebugLog.CRASH.equals(CrashLog.kind(7)), "REASON_INITIALIZATION_FAILURE");
    }
}
