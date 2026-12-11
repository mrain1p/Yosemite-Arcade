package android.content;

import java.util.HashMap;
import java.util.Map;

/**
 * Test stand-in: an Intent is its extras, its target class, its action and its flags, nothing more (the stream start
 * reads its launch's extras, and "Try again" and "start again" hand the next screen one). Nothing is ever sent.
 */
public class Intent implements android.os.Parcelable, Cloneable {
    // (Android's values: tests compile against this class)
    public static final int FLAG_ACTIVITY_NEW_TASK = 0x10000000, FLAG_ACTIVITY_CLEAR_TOP = 0x04000000,
            FLAG_ACTIVITY_SINGLE_TOP = 0x20000000, FLAG_ACTIVITY_MULTIPLE_TASK = 0x08000000,
            FLAG_GRANT_READ_URI_PERMISSION = 0x00000001;

    private final Map<String, Object> extras = new HashMap<>();
    private Class<?> target;
    private String action;
    private int flags;

    public Intent() { }
    public Intent(String action) { this.action = action; }
    public Intent(Context packageContext, Class<?> cls) { target = cls; }
    public Intent(Intent o) { extras.putAll(o.extras); target = o.target; action = o.action; flags = o.flags; }

    /** For tests: the class this intent opens (null: none named). */
    public Class<?> target() { return target; }

    public Intent putExtra(String name, boolean value) { extras.put(name, value); return this; }
    public Intent putExtra(String name, int value) { extras.put(name, value); return this; }
    public Intent putExtra(String name, long value) { extras.put(name, value); return this; }
    public Intent putExtra(String name, String value) { extras.put(name, value); return this; }
    public void removeExtra(String name) { extras.remove(name); }
    public boolean hasExtra(String name) { return extras.containsKey(name); }

    public boolean getBooleanExtra(String name, boolean fallback) { Object v = extras.get(name); return v instanceof Boolean ? (Boolean) v : fallback; }
    public int getIntExtra(String name, int fallback) { Object v = extras.get(name); return v instanceof Integer ? (Integer) v : fallback; }
    public long getLongExtra(String name, long fallback) { Object v = extras.get(name); return v instanceof Long ? (Long) v : fallback; }
    public String getStringExtra(String name) { Object v = extras.get(name); return v instanceof String ? (String) v : null; }

    public Intent setAction(String action) { this.action = action; return this; }
    public String getAction() { return action; }
    public Intent setClass(Context packageContext, Class<?> cls) { target = cls; return this; }
    public Intent addFlags(int f) { flags |= f; return this; }
    public Intent setFlags(int f) { flags = f; return this; }
    public int getFlags() { return flags; }

    @Override public Object clone() { return new Intent(this); }
    @Override public int describeContents() { return 0; }
    @Override public void writeToParcel(android.os.Parcel out, int f) { throw new UnsupportedOperationException("not in a test"); }
}
