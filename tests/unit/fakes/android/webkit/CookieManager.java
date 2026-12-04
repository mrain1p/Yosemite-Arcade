package android.webkit;

/** Test stand-in: a browser with no cookies (a TV that isn't signed in on RomM's website). */
public class CookieManager {
    private static final CookieManager ONE = new CookieManager();
    public static CookieManager getInstance() { return ONE; }
    public String getCookie(String url) { return null; }
}
