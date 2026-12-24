package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The server the website view was built for, at the address it uses, as one value that never changes (plain Java):
 * WebView's own threads read it (requests, the bridge) while the main thread may put a new one in its place, so they
 * always see one whole site, never a new server with an old address. It answers the one question every part of the
 * view asks, "is this address my server?" ({@link #ours}), from one list: the server's own origins ({@link
 * Auth#origins}: home, away, and where it was reached after a redirect), the address in use, and where this view's
 * check of it was sent on to (http -> https). Review 2026-12-08, WL-C7 / C16.
 */
final class PageSite {

    final Store.Server server;
    /** The address in use (home or away, as chosen). */
    final String base;
    /** What the server said about itself there (null: not asked). */
    final Romm.Probe probe;
    private final List<String> origins;

    PageSite(Store.Server server, String base, Romm.Probe probe) {
        this.server = server;
        this.base = base;
        this.probe = probe;
        // Only what its sign-in trusts (Auth.origins: an address saved without having answered as this RomM is not
        // there), and the address in use when it answered as this server just now, with where its check was sent on
        // to. Phase 5 X3 (2026-12-16): the home and away addresses were added back whatever they were, and an address
        // that never answered as this server got the page, its phone sign-in, and so the typed password.
        List<String> o = new ArrayList<>(server == null ? Collections.<String>emptyList() : Auth.origins(server));
        if (server != null && base != null && server.answersAs(base, probe)) add(o, base, probe.base);
        origins = Collections.unmodifiableList(o);
    }

    private static void add(List<String> to, String... addresses) {
        for (String a : addresses) {
            String k = PageRoutes.originOf(a); // (also an address saved without its scheme)
            if (k != null && !to.contains(k)) to.add(k);
        }
    }

    /** The server's origins, each once, in one spelling. */
    List<String> origins() { return origins; }

    /** Its https origins: the only ones that may run threaded emulator cores (a secure context). */
    List<String> httpsOrigins() {
        List<String> out = new ArrayList<>();
        for (String o : origins) if (o.startsWith("https://")) out.add(o);
        return out;
    }

    /**
     * The address in use is https, as chosen or where this view's check of it was sent on to (http -> https): its pages
     * then take nothing over plain http (MainActivity.buildWebView).
     */
    boolean https() { return https(base) || (probe != null && https(probe.base)); }

    private static boolean https(String address) {
        String k = PageRoutes.originOf(address);
        return k != null && k.startsWith("https://");
    }

    /** Whether an address (a page, a request, a frame's origin) is on this server: scheme, host and port. */
    boolean ours(String url) {
        String k = Romm.origin(url);
        return k != null && origins.contains(k);
    }

    /** A page that isn't on the server (a single sign-on provider's), false for no page or no address in use. */
    boolean elsewhere(String url) {
        if (url == null || !url.startsWith("http") || PageRoutes.originOf(url) == null) return false;
        return base != null && !ours(url);
    }

    /** The server's other address (home <-> away) to an address of its own, or null. */
    String other(String address) {
        if (server == null || address == null) return null;
        String o = Romm.origin(address);
        if (o == null) return null;
        if (o.equals(PageRoutes.originOf(server.local))) return server.remote;
        if (o.equals(PageRoutes.originOf(server.remote))) return server.local;
        return null;
    }

    /** s is this server, at the same addresses. */
    boolean same(Store.Server s) {
        return s != null && server != null && s.id.equals(server.id) && eq(s.local, server.local) && eq(s.remote, server.remote);
    }

    private static boolean eq(String a, String b) { return a == null ? b == null : a.equals(b); }
}
