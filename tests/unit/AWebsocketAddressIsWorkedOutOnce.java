package com.yosemite.arcade;

/**
 * WsRoute: where a websocket goes is worked out once from an address, for the stream, a phone
 * controller's seat, the room, the hangout and RomM's live feed. Before (review 2026-12-08, SP-K1) six places each
 * parsed the address and two kept their own "direct route tried" flag; an address with no host crashed each of them.
 */
public final class AWebsocketAddressIsWorkedOutOnce {

    public static void testHttpsGoesTo443AndNamesNoPort() {
        WsRoute r = WsRoute.of("https://romm.example.com", null);
        T.yes(r.tls, "https is TLS");
        T.eq(443, r.tcpPort(), "the scheme's port");
        T.eq("romm.example.com", r.hostHeader(), "Host names no port it wasn't given");
        T.eq("romm.example.com", r.next(), "no direct route: the name");
        T.eq("https://romm.example.com", r.origin, "the Origin header is the address as given");
    }

    public static void testAPortGivenIsKeptInTheHostHeader() {
        WsRoute r = WsRoute.of("http://192.168.0.10:8443", null);
        T.no(r.tls, "plain http");
        T.eq(8443, r.tcpPort(), "its own port");
        T.eq("192.168.0.10:8443", r.hostHeader(), "Host with the port");
        T.eq(80, WsRoute.of("http://nas.local", null).tcpPort(), "http's own port");
    }

    /** At home: straight to the NAS once (no router detour), then the name, the way every connection did it. */
    public static void testTheDirectRouteIsTriedOnceThenTheName() {
        WsRoute r = WsRoute.of("https://romm.example.com", "192.168.0.10");
        T.no(r.lastWasDirect(), "not yet");
        T.eq("192.168.0.10", r.next(), "first: straight to the NAS");
        T.yes(r.lastWasDirect(), "said for the stream's fallback");
        T.eq("romm.example.com", r.next(), "then the normal route");
        T.eq("romm.example.com", r.next(), "and on");
        T.eq("romm.example.com", r.hostHeader(), "TLS and Host always name the real server");
    }

    /**
     * Only a connect that went to the direct route is "the direct route refused" when it fails. A Reconnect picked after
     * the app gave up was taken for one (2026-12-12, through the fault proxy): an uncounted extra try, wrongly named.
     */
    public static void testOnlyAConnectThatWentDirectIsTheDirectRoutesFailure() {
        WsRoute r = WsRoute.of("https://romm.example.com", "192.168.0.10");
        T.no(r.lastWasDirect(), "nothing yet");
        r.next();
        T.yes(r.lastWasDirect(), "the first connect went straight to the NAS");
        r.next();
        T.no(r.lastWasDirect(), "the next by name");
        r.next();
        T.no(r.lastWasDirect(), "and every later one, a reconnect picked by the player too");
        WsRoute away = WsRoute.of("https://romm.example.com", null);
        away.next();
        T.no(away.lastWasDirect(), "away from home there is no direct route");
    }

    /** A game that opened on the direct route reconnects on it (review 2026-12-24, 31); one failure there and it is the name. */
    public static void testAConnectThatOpenedDirectGoesDirectAgain() {
        WsRoute r = WsRoute.of("https://romm.example.com", "192.168.0.10");
        T.eq("192.168.0.10", r.next(), "first: straight to the NAS");
        r.opened();
        T.eq("192.168.0.10", r.next(), "it opened there: the reconnect goes there too");
        T.yes(r.lastWasDirect(), "and says so");
        T.eq("romm.example.com", r.next(), "that one never opened: the name");
        r.opened();
        T.eq("romm.example.com", r.next(), "opened by name: it stays by name");
    }

    public static void testPlainHttpNeverTakesTheDirectRoute() {
        WsRoute r = WsRoute.of("http://romm.example.com", "192.168.0.10");
        T.eq("romm.example.com", r.next(), "http goes where its address says");
        T.no(r.lastWasDirect(), "nothing tried");
    }

    public static void testAHostWithAnUnderscoreIsAHost() {
        WsRoute r = WsRoute.of("http://my_nas:8080", null);
        T.yes(r != null, "a name java.net.URI reads no host from (SI-D7)");
        T.eq("my_nas", r.host, "its host");
        T.eq(8080, r.tcpPort(), "its port");
    }

    /** A Wi-Fi blip: the one direct try fails with no network at all; back on Wi-Fi it is tried again (2026-12-25). */
    public static void testBackOnANetworkTheHomeRouteGetsOneMoreTry() {
        WsRoute r = WsRoute.of("https://romm.example.com", "192.168.0.10");
        r.next();
        r.opened();
        T.eq("192.168.0.10", r.next(), "the reconnect: direct, and it fails (no network)");
        T.eq("romm.example.com", r.next(), "so the name");
        r.networkChanged(true);
        T.eq("romm.example.com", r.next(), "mobile data came up: the home machine isn't there, no 5 s wasted");
        r.networkChanged(false);
        T.eq("192.168.0.10", r.next(), "Wi-Fi is back: straight to the NAS again");
        T.eq("romm.example.com", r.next(), "once: a Wi-Fi that isn't home falls to the name as a first connect does");
        WsRoute plain = WsRoute.of("http://nas.local:8080", "192.168.0.10");
        plain.networkChanged(false);
        T.eq("nas.local", plain.next(), "plain http never had a direct route");
    }

    public static void testAnAddressWithoutAHostIsNoRoute() {
        T.eq(null, WsRoute.of(null, null), "nothing");
        T.eq(null, WsRoute.of("https://", null), "no host");
        T.eq(null, WsRoute.of("not an address", null), "words");
    }

    public static void testTheStreamSocketCarriesTheSeatsTokenAsTheWebClientDoes() {
        String[] p = SelkiesSocket.streamProtocols("ab?c");
        T.eq(2, p.length, "two subprotocols");
        T.eq("selkies", p[0], "the stream's own");
        T.eq("selkies.token.YWI_Yw", p[1], "the token, base64url without padding");
        T.eq("/streaming/stream/api/websockets", SelkiesSocket.streamPath("/streaming"), "on the seat's station");
    }
}
