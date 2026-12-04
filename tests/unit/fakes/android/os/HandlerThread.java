package android.os;

/** Test stand-in: a thread with a Looper to hand out; it does nothing when started. */
public class HandlerThread extends Thread {
    private final Looper looper = new Looper();
    public HandlerThread(String name) { super(name); setDaemon(true); }
    public HandlerThread(String name, int priority) { this(name); }
    @Override public void run() { }
    public Looper getLooper() { return looper; }
    public boolean quit() { return true; }
    public boolean quitSafely() { return true; }
}
