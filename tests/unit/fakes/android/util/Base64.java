package android.util;

/** Test stand-in: Java's own Base64 behind Android's flags (same numbers as the real class). */
public final class Base64 {
    public static final int DEFAULT = 0, NO_PADDING = 1, NO_WRAP = 2, URL_SAFE = 8;
    private Base64() { }

    public static String encodeToString(byte[] in, int flags) {
        java.util.Base64.Encoder e = (flags & URL_SAFE) != 0 ? java.util.Base64.getUrlEncoder() : java.util.Base64.getEncoder();
        if ((flags & NO_PADDING) != 0) e = e.withoutPadding();
        String s = e.encodeToString(in);
        return (flags & NO_WRAP) != 0 ? s : s + "\n"; // Android ends a wrapped result with a line break
    }

    public static byte[] decode(String s, int flags) {
        return ((flags & URL_SAFE) != 0 ? java.util.Base64.getUrlDecoder() : java.util.Base64.getDecoder()).decode(s.trim());
    }
}
