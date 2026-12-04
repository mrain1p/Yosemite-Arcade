package android.os;

/** Test stand-in: there is no message loop on the PC. Just an object a Handler can be made with. */
public final class Looper {
    private static final Looper MAIN = new Looper();
    Looper() { }
    public static Looper getMainLooper() { return MAIN; }
    public static Looper myLooper() { return MAIN; }
}
