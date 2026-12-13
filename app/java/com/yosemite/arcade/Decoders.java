package com.yosemite.arcade;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;

/**
 * Which decoder the stream's picture gets, and how it is asked to open (VideoPipe opens it): the header's codec number
 * to Android's name for it, the device's best decoder for that (hardware first, a low-latency one before any other:
 * the Google TV Streamer's c2.mtk.avc.decoder.lowlatency), and the low-latency keys (Moonlight's), dropped on a later
 * attempt for a decoder that refuses them.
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
    static String pick(String mime) {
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
            try {
                if (Build.VERSION.SDK_INT >= 30 && i.getCapabilitiesForType(mime)
                        .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)) score += 5;
            } catch (Exception ignored) { }
            if (n.endsWith(".lowlatency") || n.contains("low-latency") || n.contains("lowlatency")) score += 5;
            if (score > bestScore) { bestScore = score; best = i.getName(); }
        }
        return best;
    }

    /**
     * The format a decoder named `codecName` is configured with on open attempt 0, 1 or 2: the first two ask for low
     * latency and real-time priority, the first also the chip maker's own low-latency keys ({@link #vendorKeys}); the
     * third asks nothing (a decoder that refused).
     */
    static MediaFormat format(String mime, int w, int h, int attempt, String codecName) {
        MediaFormat f = MediaFormat.createVideoFormat(mime, w, h);
        if (attempt < 2) {
            if (Build.VERSION.SDK_INT >= 30) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
            f.setInteger(MediaFormat.KEY_PRIORITY, 0); // real time
        }
        if (attempt == 0) {
            for (String[] k : vendorKeys(codecName, Build.VERSION.SDK_INT)) f.setInteger(k[0], Integer.parseInt(k[1]));
        }
        return f;
    }

    /**
     * The chip maker's own keys that make its decoder give each frame out as soon as it is decoded, instead of filling
     * its picture buffer first (Moonlight's list, `MediaCodecHelper`): {name, value} pairs, none for a decoder not on
     * it. Before Android 8 only MediaTek's (the Fire TV Stick 4K's, Android 7.1), as Moonlight does: the others are
     * vendor parameters, which older decoders don't take. A decoder that refuses one fails to configure and is opened
     * again without them (attempt 1).
     */
    static String[][] vendorKeys(String codecName, int sdk) {
        String n = codecName == null ? "" : codecName.toLowerCase(java.util.Locale.ROOT);
        if (n.contains("mtk")) return new String[][] { { "vdec-lowlatency", "1" } };
        if (sdk < 26) return new String[0][];
        if (n.startsWith("omx.qcom.") || n.startsWith("c2.qti.")) { // most phones (Snapdragon)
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
