package android.net;

/**
 * Test stand-in for the few read-only calls the tested code makes, on top of java.net.URI. Only for well-formed
 * addresses: the real class never throws and copes with spaces and other loose input; this one answers null there.
 */
public final class Uri {
    private final String text;
    private Uri(String s) { text = s; }

    public static Uri parse(String s) { return new Uri(s); }

    public static String encode(String s) {
        try { return s == null ? null : java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20"); }
        catch (java.io.UnsupportedEncodingException e) { throw new IllegalStateException(e); }
    }

    private java.net.URI uri() { try { return new java.net.URI(text); } catch (Exception e) { return null; } }

    public String getPath() { java.net.URI u = uri(); return u == null ? null : u.getPath(); }
    public String getHost() { java.net.URI u = uri(); return u == null ? null : u.getHost(); }
    public String getScheme() { java.net.URI u = uri(); return u == null ? null : u.getScheme(); }
    public int getPort() { java.net.URI u = uri(); return u == null ? -1 : u.getPort(); }

    public String getQueryParameter(String name) {
        java.net.URI u = uri();
        String q = u == null ? null : u.getRawQuery();
        if (q == null) return null;
        for (String part : q.split("&")) {
            int eq = part.indexOf('=');
            String k = eq < 0 ? part : part.substring(0, eq);
            if (!k.equals(name)) continue;
            try { return java.net.URLDecoder.decode(eq < 0 ? "" : part.substring(eq + 1), "UTF-8"); } catch (Exception e) { return null; }
        }
        return null;
    }

    @Override public String toString() { return text; }
}
