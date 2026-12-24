package com.yosemite.arcade;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * A short, readable record of what went wrong (and, in debug mode, what
 * happened) inside RomM's pages, so problems can be diagnosed on the TV
 * itself. Errors are always kept; page changes and presses only in debug
 * mode. Persisted so it survives the app being closed; capped at MAX (600) lines.
 */
final class DebugLog {

    static final String ERROR = "error", NETWORK = "network", CRASH = "crash", PAGE = "page", EVENT = "event";
    private static final int MAX = 600;
    /**
     * The longest line kept. A stream's end line ("Native stream ended ...") is the longest the app writes, about
     * 1600 characters with every note in it (a phone's game at 30 fps, touch and network notes), and the Connection
     * test reads its sound figures near the end: cut at 400 it lost them, and "Last stream" found nothing to show;
     * cut at 1200 it lost its last field, the network.
     */
    static final int LINE_MAX = 2000;
    private static List<String> lines;
    private static File file;
    /** A copy in the app's shared folder (Android/data/&lt;package&gt;/files): readable over adb on release builds. */
    private static File shared;

    private DebugLog() { }

    /** A secret in an address (a stream page's room token, a sign-in code): its value never reaches the log. */
    private static final java.util.regex.Pattern SECRET =
            java.util.regex.Pattern.compile("(?i)(?<![a-z0-9])((?:[a-z]+_)?(?:token|code|ticket|invite|state|password|secret|session|csrftoken))=[^&;\\s#\"']+");
    /** The same in JSON ("token":"…") and a bearer header (Bearer …). Review S20: user_code=, device_code=,
     *  romm_session= and these two forms passed uncut. */
    private static final java.util.regex.Pattern SECRET_JSON =
            java.util.regex.Pattern.compile("(?i)(\"(?:[a-z]+_)?(?:token|code|password|secret|session)\"\\s*:\\s*\")[^\"]*\"");
    private static final java.util.regex.Pattern BEARER =
            java.util.regex.Pattern.compile("(?i)\\b(bearer\\s+)[A-Za-z0-9._~+/=-]+");

    /** The line with every token=, code=, ticket=, invite=, state=, password= and secret= value cut to "…" (logcat, the stored log and its shared copy). */
    static String scrub(String s) {
        if (s == null) return "";
        s = SECRET.matcher(s).replaceAll("$1=…");
        s = SECRET_JSON.matcher(s).replaceAll("$1…\"");
        return BEARER.matcher(s).replaceAll("$1…");
    }

    static synchronized void add(Context c, String kind, String message) {
        message = scrub(message);
        load(c); // (first: it reads whether Debug mode is on)
        if (shared != null) android.util.Log.i("ArcadeTV", kind + ": " + message); // in logcat too while Debug mode is on (Phase 5 X15)
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String line = time + "  " + kind.toUpperCase(Locale.US) + "  " + message.replace('\n', ' ');
        if (line.length() > LINE_MAX) line = line.substring(0, LINE_MAX) + "…";
        // the same error repeating in a burst: keep one
        String last = lines.isEmpty() ? "" : lines.get(lines.size() - 1);
        if (last.length() > 10 && last.substring(10).equals(line.substring(10))) return;
        lines.add(line);
        if (lines.size() > MAX) {
            // over the limit: drop the oldest noise first (debug-mode presses, focus notes, page changes) so
            // stream results and errors outlive a long session of button presses; then the oldest anything
            for (java.util.Iterator<String> it = lines.iterator(); it.hasNext() && lines.size() > MAX; ) {
                String l = it.next();
                if (l.contains("  EVENT  controller ") || l.contains("  EVENT  remote ") || l.contains("browser picked focus")
                        || l.contains("  PAGE  ") || l.contains("  EVENT  click on ")) it.remove();
            }
            if (lines.size() > MAX) lines = new ArrayList<>(lines.subList(lines.size() - MAX, lines.size()));
        }
        save();
    }

    static synchronized List<String> entries(Context c) {
        load(c);
        return new ArrayList<>(lines);
    }

    static synchronized int errorCount(Context c) {
        load(c);
        int n = 0;
        for (String l : lines) {
            if (isError(l)) n++;
        }
        return n;
    }

    /**
     * Whether a kept line counts as an error (the count in Settings, "Show errors only" and the red mark). The one
     * exception: "Android closed the app to free memory", which versions up to 0.27.91 filed as a crash. It is
     * Android's housekeeping, so those kept lines stop counting too, not only new ones (CrashLog.kind).
     */
    static boolean isError(String l) {
        if (l == null || l.contains("closed the app to free memory")) return false;
        return l.contains("  ERROR  ") || l.contains("  CRASH  ") || l.contains("  NETWORK  ");
    }

    static synchronized void clear(Context c) {
        load(c);
        lines.clear();
        save();
    }

    private static void load(Context c) {
        if (lines != null) return;
        file = new File(c.getApplicationContext().getFilesDir(), "debug-log.txt");
        lines = new ArrayList<>();
        shareCopy(c, new Store(c.getApplicationContext()).debug());
        try {
            if (file.isFile()) {
                for (String l : new String(ImageCache.readFile(file), StandardCharsets.UTF_8).split("\n")) {
                    if (l.length() > 10) lines.add(l); // a line cut short by a kill mid-write is dropped
                }
            }
        } catch (Exception ignored) { }
        if (shared != null && !lines.isEmpty()) save(); // the adb-readable copy starts with the history
    }

    /**
     * The copy in the shared folder exists only while Debug mode is on: on Android 10 and older other apps with
     * the storage permission can read that folder, and the log holds names, games and the server's address.
     * Switching Debug mode on writes the whole history there; switching it off deletes the copy.
     */
    static synchronized void shareCopy(Context c, boolean on) {
        File ext = null;
        try { ext = c.getApplicationContext().getExternalFilesDir(null); } catch (Exception ignored) { }
        if (ext == null) { shared = null; return; }
        File f = new File(ext, "debug-log.txt");
        if (on) {
            shared = f;
            if (lines != null && !lines.isEmpty()) save();
        } else {
            shared = null;
            final File gone = f;
            WRITER.execute(() -> { gone.delete(); new File(gone.getPath() + ".tmp").delete(); });
        }
    }

    /**
     * Writing the file costs a TV's slow storage tens of milliseconds; doing that on the main thread
     * for every logged press made the remote feel sluggish in debug mode. Writes go to one background
     * thread, a burst of entries coalesced into a single write half a second later.
     */
    private static final java.util.concurrent.ScheduledExecutorService WRITER =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "arcade-debuglog");
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
    private static boolean writeQueued;

    private static void save() {
        if (writeQueued) return;
        writeQueued = true;
        WRITER.schedule(DebugLog::writeNow, 500, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    /** Writes the log now, on this thread: the app is about to end (a crash), and the 500 ms wait wouldn't come. */
    static void flushNow() {
        synchronized (DebugLog.class) { if (lines == null || file == null) return; }
        writeNow();
    }

    private static void writeNow() {
        // One write at a time (the writer thread and a crash's flushNow), each taking the lines as they are when its
        // turn comes: an older copy can never land after a newer one and drop the crash line. (Lock order: WRITING,
        // then DebugLog.class; nothing holds DebugLog.class while waiting for WRITING.)
        synchronized (WRITING) {
            String text;
            File f, s;
            synchronized (DebugLog.class) {
                writeQueued = false;
                text = android.text.TextUtils.join("\n", lines); // (String.join is Android 8+)
                f = file;
                s = shared;
            }
            write(text.getBytes(StandardCharsets.UTF_8), f, s);
        }
    }

    private static final Object WRITING = new Object();

    private static void write(byte[] bytes, File f, File s) {
        // write beside it, then swap: a kill mid-write leaves the old file whole
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(bytes);
            o.getFD().sync();
        } catch (Exception e) { tmp = null; }
        if (tmp != null && !tmp.renameTo(f)) tmp.delete();
        if (s != null) {
            try (FileOutputStream o = new FileOutputStream(s)) {
                o.write(bytes);
            } catch (Exception ignored) { }
        }
    }
}
