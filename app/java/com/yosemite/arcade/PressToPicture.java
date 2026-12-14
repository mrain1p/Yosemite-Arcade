package com.yosemite.arcade;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Debug mode's press-to-picture probe (DelayProbe), the plain-Java part: what a start command asked for, whether a copy
 * of the picture differs from the one before the press, and the figures kept for the event log. No Android.
 *
 * Why: the whole delay from a press to the changed picture on this device had never been measured on a TV; the camera
 * and screen-recording rigs disagreed with each other by about 110 ms on one phone. This times it inside the app, the
 * same way on every device, so trials (Turbo, crf, H.265, Smooth against Lowest delay) can be compared. It leaves out
 * Android's own delivery of a key and the screen's scan-out and panel: it ends where the changed frame was handed to
 * the display.
 */
final class PressToPicture {
    private PressToPicture() { }

    /** How long each press is held (a game needs at least StreamInput's 80 ms to see it). */
    static final long HOLD_MS = 100;
    /** Before the first press, and after each, the picture settles this long; then it is learnt for LEARN_MS. */
    static final long FIRST_SETTLE_MS = 650, SETTLE_MS = 500;
    /**
     * A change sooner than this after a press is not its answer (the way to the seat and back, a capture and a decode
     * take longer): the picture moved by itself, the press is left out of the figures and counted (tooSoon).
     */
    static final int MIN_ANSWER_MS = 30;
    /** No change this long after a press: it timed out. */
    static final long WAIT_MS = 1500;
    /** The picture is learnt this long before each press (and over LEARN_COPIES at least): see differs. */
    static final long LEARN_MS = 600;
    static final int LEARN_COPIES = 6;
    /** Changed: this many pixels (see differs) each more than PIXEL_DIFF of 255 outside what they showed before. */
    static final int PIXEL_DIFF = 24, CHANGED_PX = 10;
    /** The copy's width in px (its height in the picture's shape): a small menu cursor is a few dozen px of it. */
    static final int COPY_W = 256;

    /** The gamepad buttons a probe may press (the standard gamepad's numbers, StreamInput's). */
    private static final String[] NAMES = {"a", "b", "x", "y", "start", "select", "up", "down", "left", "right"};
    private static final int[] BUTTONS = {0, 1, 2, 3, 9, 8, 12, 13, 14, 15};

    /** What a start command asked: --es probe "n=20,keys=down/up,region=x0:y0:x1:y1" (each part optional). */
    static final class Plan {
        /** Scored presses (one unscored warm-up press comes first). */
        final int n;
        /** The keys pressed in turn: their names and the gamepad's button numbers. */
        final String[] keys;
        final int[] buttons;
        /** Where to look, {x0, y0, x1, y1} as fractions 0..1 of the game's own picture. */
        final float[] region;
        /** What in the command was not understood (and left at its default), or null. */
        final String unread;

        private Plan(int n, String[] keys, int[] buttons, float[] region, String unread) {
            this.n = n; this.keys = keys; this.buttons = buttons; this.region = region; this.unread = unread;
        }

        static Plan parse(String asked) {
            int n = 20;
            String[] keys = {"down", "up"};
            float[] region = {0f, 0f, 1f, 1f};
            List<String> bad = new ArrayList<>();
            for (String part : (asked == null ? "" : asked).split(",")) {
                String p = part.trim();
                if (p.isEmpty()) continue;
                int eq = p.indexOf('=');
                String k = eq < 0 ? p : p.substring(0, eq).trim().toLowerCase(Locale.ROOT), v = eq < 0 ? "" : p.substring(eq + 1).trim();
                if (k.equals("n")) {
                    try { int x = Integer.parseInt(v); if (x >= 1 && x <= 200) { n = x; continue; } } catch (NumberFormatException ignored) { }
                } else if (k.equals("keys")) {
                    String[] ks = v.toLowerCase(Locale.ROOT).split("/");
                    boolean ok = ks.length >= 1 && ks.length <= 4;
                    for (String x : ks) ok &= button(x) >= 0;
                    if (ok) { keys = ks; continue; }
                } else if (k.equals("region")) {
                    float[] r = region(v);
                    if (r != null) { region = r; continue; }
                }
                bad.add(p);
            }
            int[] b = new int[keys.length];
            for (int i = 0; i < keys.length; i++) b[i] = button(keys[i]);
            return new Plan(n, keys, b, region, bad.isEmpty() ? null : join(", ", bad.toArray(new String[0])));
        }

        /** "down/up, the whole game picture" or "start, region 0.1:0.2:0.5:0.6". */
        String words() {
            boolean whole = region[0] == 0f && region[1] == 0f && region[2] == 1f && region[3] == 1f;
            return join("/", keys) + ", " + (whole ? "the whole game picture" : String.format(Locale.ROOT,
                    "region %.2f:%.2f:%.2f:%.2f of the game picture", region[0], region[1], region[2], region[3]));
        }
    }

    /** (String.join is Android 8's.) */
    private static String join(String between, String[] parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) { if (b.length() > 0) b.append(between); b.append(p); }
        return b.toString();
    }

    /** A key's gamepad button, -1 for a name not known. */
    static int button(String name) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(name)) return BUTTONS[i];
        return -1;
    }

    /** "x0:y0:x1:y1", each 0..1, at least 2% wide and high; null otherwise. */
    private static float[] region(String v) {
        String[] f = v.split(":");
        if (f.length != 4) return null;
        float[] r = new float[4];
        try { for (int i = 0; i < 4; i++) r[i] = Float.parseFloat(f[i].trim()); } catch (NumberFormatException e) { return null; }
        for (float x : r) if (!(x >= 0f && x <= 1f)) return null;
        return r[2] - r[0] >= 0.02f && r[3] - r[1] >= 0.02f ? r : null;
    }

    /**
     * Where to look in a copy w x h px of the whole stream picture: game {x0, y0, x1, y1}, the game's own part of the
     * stream's picture (StreamActivity.gamePart), and region, the plan's part of that. {x0, y0, x1, y1} px, at least
     * 1 px each way.
     */
    static int[] rect(int w, int h, float[] game, float[] region) {
        float gw = game[2] - game[0], gh = game[3] - game[1];
        int x0 = clamp(Math.round((game[0] + region[0] * gw) * w), 0, w - 1), y0 = clamp(Math.round((game[1] + region[1] * gh) * h), 0, h - 1);
        int x1 = clamp(Math.round((game[0] + region[2] * gw) * w), x0 + 1, w), y1 = clamp(Math.round((game[1] + region[3] * gh) * h), y0 + 1, h);
        return new int[]{x0, y0, x1, y1};
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    /** The luma (0..255) of the region r in a copy's pixels (argb, rows w wide), row by row into out. */
    static int[] luma(int[] argb, int w, int[] r, int[] out) {
        int rw = r[2] - r[0], rh = r[3] - r[1];
        if (out == null || out.length != rw * rh) out = new int[rw * rh];
        int k = 0;
        for (int y = r[1]; y < r[3]; y++) for (int x = r[0]; x < r[2]; x++) {
            int p = argb[y * w + x];
            out[k++] = (77 * ((p >> 16) & 0xFF) + 150 * ((p >> 8) & 0xFF) + 29 * (p & 0xFF)) >> 8;
        }
        return out;
    }

    /** The picture before a press, pixel by pixel: the lowest luma seen there while learning (learn). */
    static void learn(int[] now, int[] lo, int[] hi, boolean first) {
        int n = Math.min(now.length, Math.min(lo.length, hi.length));
        for (int i = 0; i < n; i++) {
            if (first || now[i] < lo[i]) lo[i] = now[i];
            if (first || now[i] > hi[i]) hi[i] = now[i];
        }
    }

    /**
     * Does a copy show something the picture did not show before the press? Each pixel has the range of luma it had
     * over the LEARN_MS before the press (lo..hi): a still pixel one value, a pixel of a spinning cursor or a blinking
     * label its whole swing. A pixel counts when it is more than PIXEL_DIFF outside its range, and CHANGED_PX of them
     * (at least; a thousandth of the region on a large one) are a change. So what already moved before the press
     * (the cursor turning in its place, the encoder's grain, a paint-over) is no change, and the cursor arriving in
     * a new place is one in the first frame that shows it. (Measured 2026-12-13, Fire TV, Mario Kart 64's pause
     * menu: the first rule, a mean of three copies against a grid of cells, saw the small spinning cursor only at
     * some of its angles and read 150 ms in one game and 300 in the next.)
     */
    static boolean differs(int[] now, int[] lo, int[] hi) {
        int n = Math.min(now.length, Math.min(lo.length, hi.length));
        if (n == 0) return false;
        int need = Math.max(CHANGED_PX, n / 1000), count = 0;
        for (int i = 0; i < n; i++) {
            if (now[i] < lo[i] - PIXEL_DIFF || now[i] > hi[i] + PIXEL_DIFF) { if (++count >= need) return true; }
        }
        return false;
    }

    /** The header's codec number in words (VideoPipe's numbers). */
    static String codec(int id) {
        switch (id) {
            case 1: return "H.264";
            case 2: return "VP8";
            case 3: return "VP9";
            case 4: return "AV1";
            case 5: return "H.265";
            default: return "codec not seen";
        }
    }

    /**
     * The presses' figures, ms. Any thread (the probe's thread adds the copies' times, the main thread the presses).
     * A figure not known is -1 (the socket's when the press never left, the first new frame's when none was seen).
     */
    static final class Tally {
        private final List<String> key = new ArrayList<>();
        private final List<int[]> press = new ArrayList<>(); // {ms (-1: timed out), earliest, socket, first new frame}
        private final List<Integer> copies = new ArrayList<>();

        /** A press that changed the picture: ms from the press to the copy that showed it; earliest, the copy before's request. */
        synchronized void timed(String k, int ms, int earliest, int socket, int firstNew) {
            key.add(k); press.add(new int[]{ms, earliest, socket, firstNew});
        }

        /** A press after which the picture didn't change within WAIT_MS. */
        synchronized void timedOut(String k, int socket) { key.add(k); press.add(new int[]{-1, -1, socket, -1}); }

        /** One copy's round trip (request to answer). */
        synchronized void copy(int ms) { if (copies.size() < 100_000) copies.add(ms); }

        private int tooSoon;

        /** A press whose picture changed before any answer could have come (MIN_ANSWER_MS): left out, counted. */
        synchronized void tooSoon() { tooSoon++; }

        synchronized int presses() { return press.size(); }

        synchronized int timeouts() { int t = 0; for (int[] p : press) if (p[0] < 0) t++; return t; }

        /** The figure `at` (0 ms, 2 socket, 3 first new frame) of the presses of key k (null: all), known ones only, sorted. */
        synchronized int[] sorted(int at, String k) {
            int[] out = new int[press.size()];
            int n = 0;
            for (int i = 0; i < press.size(); i++) {
                int v = press.get(i)[at];
                if (v >= 0 && (k == null || k.equals(key.get(i)))) out[n++] = v;
            }
            out = Arrays.copyOf(out, n);
            Arrays.sort(out);
            return out;
        }

        synchronized int median() { return TouchDelay.median(sorted(0, null)); }
        synchronized int min() { int[] s = sorted(0, null); return s.length == 0 ? -1 : s[0]; }
        synchronized int max() { int[] s = sorted(0, null); return s.length == 0 ? -1 : s[s.length - 1]; }

        synchronized int mean() {
            int[] s = sorted(0, null);
            if (s.length == 0) return -1;
            long sum = 0;
            for (int v : s) sum += v;
            return (int) Math.round(sum / (double) s.length);
        }

        synchronized int copyMedian() {
            int[] s = new int[copies.size()];
            for (int i = 0; i < s.length; i++) s[i] = copies.get(i);
            Arrays.sort(s);
            return TouchDelay.median(s);
        }

        /**
         * "median 83 ms, mean 85, min 61, max 120, down median 80, up median 88; to the socket 1 ms median; first new
         * frame 41 ms median (a still picture's only); 2 timed out; copy 6 ms". keys: the plan's, in order.
         */
        synchronized String figures(String[] keys) {
            StringBuilder b = new StringBuilder();
            int[] all = sorted(0, null);
            if (all.length == 0) b.append("no press changed the picture");
            else {
                b.append("median ").append(median()).append(" ms, mean ").append(mean()).append(", min ").append(min()).append(", max ").append(max());
                if (keys.length > 1) for (String k : distinct(keys)) {
                    int[] s = sorted(0, k);
                    b.append(", ").append(k).append(" median ").append(s.length == 0 ? "none" : String.valueOf(TouchDelay.median(s)));
                }
            }
            int[] sock = sorted(2, null), first = sorted(3, null);
            b.append("; to the socket ").append(sock.length == 0 ? "not seen" : TouchDelay.median(sock) + " ms median");
            if (first.length > 0) b.append("; first new frame in ").append(TouchDelay.median(first)).append(" ms median (a still picture's only)");
            b.append("; ").append(timeouts()).append(" timed out");
            if (tooSoon > 0) b.append(", ").append(tooSoon).append(" left out (the picture moved by itself)");
            b.append("; copy ").append(copyMedian()).append(" ms");
            return b.toString();
        }

        /**
         * Presses from..to-1 in order: "1 down 83 [71] s1 f41, 2 up out s1, ..." ([earliest], s: to the socket, f: first
         * new frame).
         */
        synchronized String each(int from, int to) {
            StringBuilder b = new StringBuilder();
            for (int i = Math.max(0, from); i < Math.min(to, press.size()); i++) {
                int[] p = press.get(i);
                if (i > from) b.append(", ");
                b.append(i + 1).append(' ').append(key.get(i)).append(' ');
                if (p[0] < 0) b.append("out"); else b.append(p[0]).append(" [").append(p[1]).append(']');
                if (p[2] >= 0) b.append(" s").append(p[2]);
                if (p[3] >= 0) b.append(" f").append(p[3]);
            }
            return b.toString();
        }

        private static List<String> distinct(String[] keys) {
            List<String> out = new ArrayList<>();
            for (String k : keys) if (!out.contains(k)) out.add(k);
            return out;
        }
    }

    /**
     * The seat's own figures for the same time: what it sends while asked (`_stats,1`, `{"type": "stream_stats",
     * "stats": {...}}` about once a second, each an average over the time since the last): encode, capture to the end
     * of the encode (pipeline), capture to the socket (send, with its least and most). Any thread (the reading thread
     * adds, the main thread reads).
     */
    static final class Seat {
        private final List<Double> encode = new ArrayList<>(), pipeline = new ArrayList<>(), send = new ArrayList<>();
        private double sendMin = Double.MAX_VALUE, sendMax = -1;

        /** One stream_stats message's text; anything else is left. */
        synchronized void add(String message) {
            try {
                JSONObject m = new JSONObject(message);
                if (!"stream_stats".equals(m.optString("type"))) return;
                JSONObject s = m.optJSONObject("stats");
                if (s == null) return;
                keep(encode, s.optDouble("encode_ms", Double.NaN));
                keep(pipeline, s.optDouble("pipeline_ms", Double.NaN));
                keep(send, s.optDouble("send_ms", Double.NaN));
                double lo = s.optDouble("send_min_ms", Double.NaN), hi = s.optDouble("send_max_ms", Double.NaN);
                if (lo == lo && lo >= 0) sendMin = Math.min(sendMin, lo);
                if (hi == hi && hi >= 0) sendMax = Math.max(sendMax, hi);
            } catch (Exception ignored) { } // (not JSON: not the seat's figures)
        }

        private static void keep(List<Double> to, double v) { if (v == v && v >= 0 && to.size() < 10_000) to.add(v); }

        /** "seat: encode 2.1 ms, capture to encoded 4.0 ms, capture to sent 4.6 ms (3.9 to 12.0)", or that none came. */
        synchronized String words() {
            if (encode.isEmpty() && pipeline.isEmpty() && send.isEmpty()) return "seat: no figures (it sent none)";
            StringBuilder b = new StringBuilder("seat:");
            if (!encode.isEmpty()) b.append(" encode ").append(ms(median(encode))).append(" ms,");
            if (!pipeline.isEmpty()) b.append(" capture to encoded ").append(ms(median(pipeline))).append(" ms,");
            if (!send.isEmpty()) {
                b.append(" capture to sent ").append(ms(median(send))).append(" ms");
                if (sendMax >= 0) b.append(" (").append(ms(sendMin)).append(" to ").append(ms(sendMax)).append(')');
            }
            String s = b.toString();
            return s.endsWith(",") ? s.substring(0, s.length() - 1) : s;
        }

        private static double median(List<Double> v) {
            double[] s = new double[v.size()];
            for (int i = 0; i < s.length; i++) s[i] = v.get(i);
            Arrays.sort(s);
            int n = s.length;
            return n % 2 == 1 ? s[n / 2] : (s[n / 2 - 1] + s[n / 2]) / 2;
        }

        private static String ms(double v) { return String.format(Locale.ROOT, "%.1f", v); }
    }
}
