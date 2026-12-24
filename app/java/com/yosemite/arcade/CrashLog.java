package com.yosemite.arcade;

import android.content.Context;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The app's own end, in its own event log. A crash or a freeze otherwise leaves its trace only in logcat, gone by
 * the time a player says "it closed": arcade-diagnose starts from the event log and found nothing.
 * <ul>
 * <li>A Java crash: one CRASH line (thread, exception, where), written before Android's own handler ends the app.</li>
 * <li>Android 11+: at the next start, the ends Android recorded that no handler sees: a freeze it closed ("isn't
 * responding", with where the main thread was), a crash in native code, or the app closed to free memory.</li>
 * </ul>
 * Only on the device, like the rest of the log: nothing is sent anywhere (PRIVACY.md).
 */
final class CrashLog {

    private CrashLog() { }

    /** Once per process, from ArcadeApp.onCreate. */
    static void install(Context app) {
        final Context c = app.getApplicationContext();
        final Thread.UncaughtExceptionHandler android = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
            try {
                DebugLog.add(c, DebugLog.CRASH, "The app crashed on " + thread.getName() + ": " + describe(e));
                DebugLog.flushNow(); // (the process ends next: the log's usual write a moment later wouldn't happen)
            }
            catch (Throwable ignored) { } // (never in the way of the crash being reported)
            if (android != null) android.uncaughtException(thread, e);
        });
        if (Build.VERSION.SDK_INT >= 30) new Thread(() -> Ends.write(c), "arcade-last-exit").start();
    }

    /** "IllegalStateException: why (cause X: why), at Ours.method:12 ← Ours.caller:34": the root cause's first frames of our own. */
    static String describe(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        StringBuilder sb = new StringBuilder(e.getClass().getSimpleName());
        if (e.getMessage() != null) sb.append(": ").append(e.getMessage());
        if (root != e) sb.append(" (cause ").append(root.getClass().getSimpleName())
                .append(root.getMessage() == null ? "" : ": " + root.getMessage()).append(')');
        List<String> ours = new ArrayList<>();
        for (StackTraceElement f : root.getStackTrace()) {
            if (f.getClassName().startsWith("com.yosemite.arcade.")) ours.add(frame(f));
            if (ours.size() == 3) break;
        }
        StackTraceElement[] st = root.getStackTrace();
        if (ours.isEmpty() && st.length > 0) ours.add(frame(st[0]));
        for (int i = 0; i < ours.size(); i++) sb.append(i == 0 ? ", at " : " ← ").append(ours.get(i));
        return sb.toString();
    }

    /**
     * The log's kind for an end Android recorded (an ApplicationExitInfo reason). Closed to free memory is Android's
     * housekeeping, not a fault of the app: an event, so Recent errors &amp; events never counts it as an error.
     */
    static String kind(int reason) {
        return reason == 3 /* REASON_LOW_MEMORY */ ? DebugLog.EVENT : DebugLog.CRASH;
    }

    private static String frame(StackTraceElement f) {
        return f.getClassName().replace("com.yosemite.arcade.", "") + "." + f.getMethodName() + ":" + f.getLineNumber();
    }

    /** Android 11+ only, kept apart so older Android never loads the types it names. */
    private static final class Ends {
        /** The newest end already written (a time in ms), kept next to the log; 0: none yet. */
        private static File seenFile(Context c) { return new File(c.getFilesDir(), "last-exit-seen.txt"); }

        /** Android 11+: the ends Android recorded since the last start that a handler can't see. Worker thread. */
        static void write(Context c) {
            try {
                android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
                if (am == null) return;
                List<android.app.ApplicationExitInfo> ends = am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 10);
                long seen = 0;
                File f = seenFile(c);
                try { seen = Long.parseLong(new String(ImageCache.readFile(f), StandardCharsets.UTF_8).trim()); } catch (Exception ignored) { }
                long newest = seen;
                // oldest first, so the log reads in order
                for (int i = ends.size() - 1; i >= 0; i--) {
                    android.app.ApplicationExitInfo x = ends.get(i);
                    if (x.getTimestamp() <= seen) continue;
                    newest = Math.max(newest, x.getTimestamp());
                    final int why = x.getReason(); // (asked once: this class is only loaded on Android 11 and later)
                    String what = words(x, why);
                    if (what == null) continue;
                    String at = new java.text.SimpleDateFormat("MMM d HH:mm:ss", java.util.Locale.US).format(new java.util.Date(x.getTimestamp()));
                    DebugLog.add(c, kind(why), "Last time (" + at + "): " + what);
                }
                if (newest > seen) {
                    try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(Long.toString(newest).getBytes(StandardCharsets.UTF_8)); }
                }
            } catch (Throwable ignored) { } // (a look back: nothing depends on it)
        }

        /** The end in plain words; null for an ordinary one (the player left, Android tidied up a background app). */
        private static String words(android.app.ApplicationExitInfo x, int why) {
            String d = x.getDescription() == null ? "" : " (" + x.getDescription() + ")";
            switch (why) {
                case android.app.ApplicationExitInfo.REASON_ANR:
                    String where = mainThreadAt(x);
                    return "Android closed the app: it wasn't responding" + (where == null ? "" : ", the main thread was at " + where) + d;
                case android.app.ApplicationExitInfo.REASON_CRASH_NATIVE: return "the app crashed in native code" + d;
                case android.app.ApplicationExitInfo.REASON_LOW_MEMORY: return "Android closed the app to free memory" + d;
                case android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "Android closed the app for using too much" + d;
                case android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "the app failed to start" + d;
                default: return null; // (a Java crash has its own line already, from the handler)
            }
        }

        /** From a freeze's trace: our first frames on the main thread ("SettingsActivity.reset:764 ← ..."); null if none. */
        private static String mainThreadAt(android.app.ApplicationExitInfo x) {
            try (InputStream in = x.getTraceInputStream()) {
                if (in == null) return null;
                BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                boolean main = false;
                List<String> ours = new ArrayList<>();
                String top = null;
                for (String l; (l = r.readLine()) != null; ) {
                    if (l.startsWith("\"main\"")) { main = true; continue; }
                    if (!main) continue;
                    if (l.trim().isEmpty()) break; // the end of the main thread's block
                    String t = l.trim();
                    if (!t.startsWith("at ")) continue;
                    if (top == null) top = t.substring(3);
                    if (t.startsWith("at com.yosemite.arcade.")) {
                        ours.add(t.substring(3).replace("com.yosemite.arcade.", "").replaceAll("\\(\\w+\\.java:(\\d+)\\)", ":$1"));
                        if (ours.size() == 3) break;
                    }
                }
                if (!ours.isEmpty()) return android.text.TextUtils.join(" ← ", ours);
                return top;
            } catch (Exception e) { return null; }
        }
    }
}
