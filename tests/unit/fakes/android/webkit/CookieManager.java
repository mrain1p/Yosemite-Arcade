package android.webkit;

/**
 * Test stand-in: a browser's cookie jar, empty until a test (or the app under test) sets a cookie. One jar per
 * scheme://host:port, cookies by name in the order set; "Max-Age=0" removes one. Attributes are otherwise ignored.
 */
public class CookieManager {
    private static final CookieManager ONE = new CookieManager();
    private final java.util.Map<String, java.util.LinkedHashMap<String, String>> jars = new java.util.HashMap<>();
    public static CookieManager getInstance() { return ONE; }

    private static String at(String url) {
        java.net.URI u = java.net.URI.create(url.replace(" ", "%20")); // a real jar takes any address
        return u.getScheme() + "://" + u.getHost() + ":" + u.getPort();
    }

    public synchronized String getCookie(String url) {
        java.util.Map<String, String> jar = jars.get(at(url));
        if (jar == null || jar.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : jar.entrySet()) sb.append(sb.length() == 0 ? "" : "; ").append(e.getKey()).append('=').append(e.getValue());
        return sb.toString();
    }

    public synchronized void setCookie(String url, String value) {
        String[] parts = value.split(";");
        int eq = parts[0].indexOf('=');
        String name = parts[0].substring(0, eq).trim(), v = parts[0].substring(eq + 1).trim();
        java.util.LinkedHashMap<String, String> jar = jars.computeIfAbsent(at(url), k -> new java.util.LinkedHashMap<>());
        jar.remove(name);
        if (!value.replace(" ", "").toLowerCase(java.util.Locale.US).contains("max-age=0")) jar.put(name, v);
    }

    public void flush() { }
}
