package com.yosemite.arcade;

/**
 * Where a websocket goes, worked out once from an address (plain Java): TLS for https, the port (443 / 80 when the
 * address names none), the host for TLS's name check and the Host header, and at home the direct route (an https name
 * reached straight on the NAS, no router detour: TCP to `direct` while TLS still checks the real name). The direct
 * route is tried once per route, and again for as long as the connect before it opened there (`opened`): a game that
 * started on it reconnects on it after a Wi-Fi blip. One that fails there takes the normal one from then on (`next`). Each connection owner keeps its
 * own route: the stream, a controller phone's stream socket, the room. Hangout and Presence use one with no direct route.
 */
final class WsRoute {

    /** The address as given (the handshake's Origin), its host and port (-1: the scheme's own). */
    final String origin, host;
    final int port;
    final boolean tls;
    private final String direct;
    private volatile boolean triedDirect, lastDirect, directOpened;

    private WsRoute(String origin, String host, int port, boolean tls, String direct) {
        this.origin = origin;
        this.host = host;
        this.port = port;
        this.tls = tls;
        this.direct = tls ? direct : null; // plain http goes where its address says
    }

    /** The route for an address (scheme, host, port; any path is ignored), or null when it names no host. */
    static WsRoute of(String origin, String direct) {
        if (origin == null) return null;
        try {
            java.net.URI u = new java.net.URI(origin.trim());
            String h = Romm.hostOf(u); // (also a name java.net.URI reads no host from: my_nas)
            if (h == null || h.isEmpty()) return null;
            return new WsRoute(origin, h, Romm.portOf(u), "https".equalsIgnoreCase(u.getScheme()), direct);
        } catch (Exception badAddress) {
            return null;
        }
    }

    /** The TCP port. */
    int tcpPort() { return port > 0 ? port : tls ? 443 : 80; }

    /** The Host header: the name, with the port only when the address names one. */
    String hostHeader() { return port > 0 ? host + ":" + port : host; }

    /**
     * Where TCP goes for the next connect: the direct route the first time (https at home only) and after a connect
     * that opened on it, else the name. (It has to open again each time: one failure there and it is the name.)
     */
    synchronized String next() {
        lastDirect = direct != null && (!triedDirect || directOpened);
        if (lastDirect) {
            triedDirect = true;
            directOpened = false;
            return direct;
        }
        return host;
    }

    /** The latest connect opened (its owner's onOpen): the direct route, when it went there, is good for the next one. */
    synchronized void opened() { if (lastDirect) directOpened = true; }

    /**
     * The device is on another network (or its network came back): the direct route gets one more try, unless that
     * network is mobile data, where the home machine can't be reached and the try would only cost its 5 s. A Wi-Fi
     * blip fails the one direct try while there is no network at all (ENETUNREACH); without this the rest of the
     * game went through the web address though the phone was back on home Wi-Fi (seen 2026-12-25: 19 ms for 8).
     */
    synchronized void networkChanged(boolean mobile) {
        if (mobile) return;
        triedDirect = false;
        directOpened = false;
    }

    /** The latest connect went to the direct route (its failure is that route refused, not a drop). */
    boolean lastWasDirect() { return lastDirect; }
}
