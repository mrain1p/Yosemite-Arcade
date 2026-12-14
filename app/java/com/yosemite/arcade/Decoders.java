package com.yosemite.arcade;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;

/**
 * Which decoder the stream's picture gets, and how it is asked to open (VideoPipe opens it): the header's codec number
 * to Android's name for it, the device's best decoder for that (hardware first, a low-latency one before any other:
 * the Google TV Streamer's c2.mtk.avc.decoder.lowlatency), and the low-latency keys (Moonlight's), dropped one by one
 * on later attempts for a decoder that refuses them, or that took them and then broke.
 */
final class Decoders {
    private Decoders() { }

    /** Android's name for the header's codec number (1 H.264, 2 VP8, 3 VP9, 4 AV1, 5 H.265); null for one not decoded. */
    static String mimeOf(int codecId) {
        switch (codecId) {
            case 1: return "video/avc";
            case 2: return "video/x-vnd.on2.vp8";
            case 3: return "video/x-vnd.on2.vp9";
            case 4: return "video/av01";
            case 5: return "video/hevc";
            default: return null;
        }
    }

    /** The device's best decoder for a format: hardware first, a low-latency one before any other; null = Android's default. */
    static String pick(String mime) { return best(mime, false); }

    /**
     * The decoder pick would give a format, when it is a hardware one; null when the device has none for it (only
     * Android's software decoder, or nothing): H.265 is never asked of a device without one (CodecChoice).
     */
    static String hardware(String mime) {
        String h = best(mime, true);
        return h != null && h.equals(pick(mime)) ? h : null; // (the one the game would open, or none)
    }

    /**
     * Software decoders by name that Android before 10 can't tell from hardware ones, by their names: a chip maker's
     * own software H.265 (Qualcomm's hevcswvdec, Samsung's .sw.) and FFmpeg's. Never asked for H.265.
     */
    static boolean softwareByName(String lowerName) {
        return lowerName.contains(".sw.") || lowerName.contains("swvdec") || lowerName.contains("ffmpeg") || lowerName.contains("avcodec");
    }

    private static String best(String mime, boolean hardwareOnly) {
        String best = null;
        int bestScore = -1;
        for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (i.isEncoder()) continue;
            boolean avc = false;
            for (String t : i.getSupportedTypes()) if (t.equalsIgnoreCase(mime)) avc = true;
            if (!avc) continue;
            String n = i.getName().toLowerCase(java.util.Locale.ROOT);
            if (n.contains("secure")) continue;
            int score = 0;
            boolean software = Build.VERSION.SDK_INT >= 29 ? i.isSoftwareOnly() : n.startsWith("omx.google") || n.startsWith("c2.android");
            if (!software) score += 10;
            else if (hardwareOnly) continue;
            if (hardwareOnly && softwareByName(n)) continue;
            try {
                if (Build.VERSION.SDK_INT >= 30 && i.getCapabilitiesForType(mime)
                        .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)) score += 5;
            } catch (Exception ignored) { }
            if (n.endsWith(".lowlatency") || n.contains("low-latency") || n.contains("lowlatency")) score += 5;
            if (score > bestScore) { bestScore = score; best = i.getName(); }
        }
        return best;
    }

    /** How many ways a decoder is asked to open, most low-latency keys first ({@link #keys}); the last asks nothing. */
    static final int ATTEMPTS = 6;

    /**
     * Decoders that opened with the keys of an attempt and then failed before turning out a single frame: their
     * name to the attempt they open with from then on (while the app runs). Moonlight's gap: a decoder that takes a
     * key and then breaks on it would otherwise be opened with the same key after every error.
     */
    private static final java.util.Map<String, Integer> firstAttempt = new java.util.HashMap<>();

    /** The attempt a decoder named `codecName` opens with: 0, or later for one that broke on the keys of an earlier one. */
    static synchronized int firstAttempt(String codecName) {
        Integer a = codecName == null ? null : firstAttempt.get(codecName);
        return a == null ? 0 : a;
    }

    /**
     * The decoder opened with attempt `attempt` failed before turning out a frame: from now on it opens with the next
     * attempt. Returns that attempt, or -1 when nothing changed (no name, already the last attempt or a later one).
     */
    static synchronized int brokeAt(String codecName, int attempt) {
        if (codecName == null || attempt + 1 >= ATTEMPTS || firstAttempt(codecName) > attempt) return -1;
        firstAttempt.put(codecName, attempt + 1);
        return attempt + 1;
    }

    /** The format a decoder named `codecName` is configured with on open attempt 0 to {@link #ATTEMPTS}-1 ({@link #keys}). */
    static MediaFormat format(String mime, int w, int h, int attempt, String codecName) {
        MediaFormat f = MediaFormat.createVideoFormat(mime, w, h);
        for (String[] k : keys(attempt, codecName, Build.VERSION.SDK_INT)) f.setInteger(k[0], Integer.parseInt(k[1]));
        return f;
    }

    /**
     * The keys of open attempt `attempt` for a decoder named `codecName`, as {name, value} pairs, Moonlight's ladder
     * (`MediaCodecHelper.setDecoderLowLatencyOptions`): every attempt drops the riskiest key the one before had, so a
     * decoder that refuses one at configure is opened with the rest.
     * <ul>
     * <li>0: Android's own "low-latency" (Android 11+), and everything below.</li>
     * <li>below 2: "vdec-lowlatency", to every decoder. MediaTek's decoders read it, and so do Amazon's on Amlogic Fire
     * TVs; the others ignore a key they don't know.</li>
     * <li>below 3: real-time priority. (Moonlight asks Qualcomm's for the highest operating rate instead, except on one
     * GPU it can tell by its OpenGL name, which the app never opens; priority is Android's documented key.)</li>
     * <li>below 4: the chip maker's own keys ({@link #vendorKeys}), Android 8+.</li>
     * <li>4: Qualcomm's low-latency key alone (without picture order).</li>
     * <li>5: nothing.</li>
     * </ul>
     * Every decoder gets the whole set at attempt 0. Moonlight sends only "low-latency" to one that says it supports
     * low latency (FEATURE_LowLatency); the app keeps the rest there too, as before, so the Google TV Streamer's
     * low-latency decoder keeps opening as it does today.
     */
    static String[][] keys(int attempt, String codecName, int sdk) {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        if (attempt < 1 && sdk >= 30) out.add(new String[] { "low-latency", "1" });
        if (attempt < 2) out.add(new String[] { "vdec-lowlatency", "1" });
        if (attempt < 3) out.add(new String[] { "priority", "0" });
        if (sdk >= 26) {
            if (attempt < 4) {
                for (String[] k : vendorKeys(codecName, sdk)) out.add(k);
            } else if (attempt < 5 && qualcomm(codecName)) {
                out.add(new String[] { "vendor.qti-ext-dec-low-latency.enable", "1" });
            }
        }
        return out.toArray(new String[0][]);
    }

    private static boolean qualcomm(String codecName) {
        String n = codecName == null ? "" : codecName.toLowerCase(java.util.Locale.ROOT);
        return n.startsWith("omx.qcom.") || n.startsWith("c2.qti.");
    }

    /**
     * The chip maker's own keys that make its decoder give each frame out as soon as it is decoded, instead of filling
     * its picture buffer first (Moonlight's list, `MediaCodecHelper`): {name, value} pairs, none for a decoder not on
     * it, none before Android 8 (vendor parameters came with it). MediaTek's own key, "vdec-lowlatency", is not one of
     * these: {@link #keys} sends it to every decoder.
     */
    static String[][] vendorKeys(String codecName, int sdk) {
        String n = codecName == null ? "" : codecName.toLowerCase(java.util.Locale.ROOT);
        if (sdk < 26) return new String[0][];
        if (qualcomm(codecName)) { // most phones (Snapdragon); the picture-order key is dropped alone at attempt 4
            return new String[][] { { "vendor.qti-ext-dec-picture-order.enable", "1" },
                    { "vendor.qti-ext-dec-low-latency.enable", "1" } };
        }
        if (n.startsWith("omx.amlogic.") || n.startsWith("c2.amlogic.")) { // Chromecast with Google TV, onn and many TV boxes
            return new String[][] { { "vendor.low-latency.enable", "1" } };
        }
        if (n.startsWith("omx.exynos.") || n.startsWith("c2.exynos.")) { // Samsung
            return new String[][] { { "vendor.rtc-ext-dec-low-latency.enable", "1" } };
        }
        if (n.startsWith("omx.hisi.") || n.startsWith("c2.hisi.")) { // Huawei
            return new String[][] { { "vendor.hisi-ext-low-latency-video-dec.video-scene-for-low-latency-req", "1" },
                    { "vendor.hisi-ext-low-latency-video-dec.video-scene-for-low-latency-rdy", "-1" } };
        }
        return new String[0][];
    }

    /** Android's own software decoder (it freezes on a gap in the frames rather than take one built past a lost one). */
    static boolean software(String codecName) {
        String n = codecName.toLowerCase(java.util.Locale.ROOT);
        return n.startsWith("c2.android.") || n.startsWith("omx.google.");
    }
}
