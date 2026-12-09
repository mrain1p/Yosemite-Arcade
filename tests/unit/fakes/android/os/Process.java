package android.os;

/** Test stand-in: thread priorities are not set on a PC (a socket's reading thread starts by setting its own). */
public class Process {
    public static final int THREAD_PRIORITY_DISPLAY = -4;
    public static final int THREAD_PRIORITY_URGENT_DISPLAY = -8;
    public static final int THREAD_PRIORITY_URGENT_AUDIO = -19;

    public static void setThreadPriority(int priority) { }
    public static void setThreadPriority(int tid, int priority) { }
    public static int myPid() { return 1; }
    public static void killProcess(int pid) { throw new UnsupportedOperationException("not in a test"); }
}
