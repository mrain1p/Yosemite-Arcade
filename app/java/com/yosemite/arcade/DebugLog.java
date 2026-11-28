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
 * mode. Persisted so it survives the app being closed; capped at 150 lines.
 */
final class DebugLog {

    static final String ERROR = "error", NETWORK = "network", CRASH = "crash", PAGE = "page", EVENT = "event";
    private static final int MAX = 150;
    private static List<String> lines;
    private static File file;

    private DebugLog() { }

    static synchronized void add(Context c, String kind, String message) {
        android.util.Log.i("ArcadeTV", kind + ": " + message); // also in logcat (adb logcat -s ArcadeTV)
        load(c);
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String line = time + "  " + kind.toUpperCase(Locale.US) + "  " + message.replace('\n', ' ');
        if (line.length() > 400) line = line.substring(0, 400) + "…";
        // the same error repeating in a burst: keep one
        if (!lines.isEmpty() && lines.get(lines.size() - 1).substring(10).equals(line.substring(10))) return;
        lines.add(line);
        if (lines.size() > MAX) lines = new ArrayList<>(lines.subList(lines.size() - MAX, lines.size()));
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
            if (l.contains("  ERROR  ") || l.contains("  CRASH  ") || l.contains("  NETWORK  ")) n++;
        }
        return n;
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
        try {
            if (file.isFile()) {
                for (String l : new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\n")) {
                    if (!l.isEmpty()) lines.add(l);
                }
            }
        } catch (Exception ignored) { }
    }

    private static void save() {
        try (FileOutputStream o = new FileOutputStream(file)) {
            o.write(String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { }
    }
}
