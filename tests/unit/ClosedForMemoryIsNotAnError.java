package com.yosemite.arcade;

/**
 * CrashLog.kind: what an end Android recorded counts as in Recent errors & events. A beta TV showed "1 error" for
 * "Android closed the app to free memory": Android tidying up, nothing the app did wrong (2026-12-24).
 */
public final class ClosedForMemoryIsNotAnError {

    public static void testClosedToFreeMemoryIsAnEvent() {
        T.yes(DebugLog.EVENT.equals(CrashLog.kind(3)), "REASON_LOW_MEMORY is " + CrashLog.kind(3));
    }

    public static void testAFreezeAndANativeCrashStillCount() {
        T.yes(DebugLog.CRASH.equals(CrashLog.kind(6)), "REASON_ANR");
        T.yes(DebugLog.CRASH.equals(CrashLog.kind(5)), "REASON_CRASH_NATIVE");
        T.yes(DebugLog.CRASH.equals(CrashLog.kind(9)), "REASON_EXCESSIVE_RESOURCE_USAGE");
        T.yes(DebugLog.CRASH.equals(CrashLog.kind(7)), "REASON_INITIALIZATION_FAILURE");
    }
}
