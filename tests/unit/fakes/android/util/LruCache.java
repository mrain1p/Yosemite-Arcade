package android.util;

/** Test stand-in: a cache by size that drops the least recently used. Enough for the app's static caches to load. */
public class LruCache<K, V> {
    private final java.util.LinkedHashMap<K, V> map = new java.util.LinkedHashMap<>(16, .75f, true);
    private final int max;
    private int size;

    public LruCache(int maxSize) { max = maxSize; }

    protected int sizeOf(K key, V value) { return 1; }

    public synchronized V get(K key) { return map.get(key); }

    public synchronized V put(K key, V value) {
        V old = map.put(key, value);
        if (old != null) size -= sizeOf(key, old);
        size += sizeOf(key, value);
        java.util.Iterator<java.util.Map.Entry<K, V>> it = map.entrySet().iterator();
        while (size > max && it.hasNext()) { java.util.Map.Entry<K, V> e = it.next(); size -= sizeOf(e.getKey(), e.getValue()); it.remove(); }
        return old;
    }

    public synchronized V remove(K key) { V v = map.remove(key); if (v != null) size -= sizeOf(key, v); return v; }

    public synchronized void evictAll() { map.clear(); size = 0; }

    public synchronized int size() { return size; }

    public synchronized void trimToSize(int s) {
        java.util.Iterator<java.util.Map.Entry<K, V>> it = map.entrySet().iterator();
        while (size > s && it.hasNext()) { java.util.Map.Entry<K, V> e = it.next(); size -= sizeOf(e.getKey(), e.getValue()); it.remove(); }
    }

    public synchronized java.util.Map<K, V> snapshot() { return new java.util.LinkedHashMap<>(map); }
}
