package com.yosemite.arcade;

import java.util.Arrays;
import java.util.Collections;

/**
 * Romm: whatever is typed for a server becomes one base address, and the addresses to try come in the right order
 * (http first at home, https first for internet names).
 * Why it matters (0.7.2, 2026-11-28): RomM's sign-in cookies belong to one origin. The app copies them between a
 * server's home and away address by Romm.origin, so two spellings of one address must give one origin.
 */
public final class TypedAddressesBecomeOneCleanBase {

    public static void testSpacesAndEndSlashesGo() {
        T.eq("https://romm.example.com", Romm.clean("  https://romm.example.com/  "), "spaces and a slash");
        T.eq("http://192.168.0.10:7777", Romm.clean("http://192.168.0.10:7777///"), "several slashes");
        T.eq("", Romm.clean(null), "nothing typed");
        T.eq("", Romm.clean("   "), "only spaces");
    }

    /** Scheme and host are the same in any case; a path goes: RomM lives at its address's root (SI-D8). */
    public static void testSchemeAndHostAreLowerCaseThePathGoes() {
        T.eq("https://romm.example.com", Romm.clean("HTTPS://Romm.Example.COM"), "scheme and host");
        T.eq("http://nas.local:8080", Romm.clean("http://NAS.local:8080/RomM/"), "a path pasted with it");
        T.eq("https://romm.example.com", Romm.clean("https://romm.example.com/rom/12?x=1"), "a game page's address");
        T.eq("nas.local", Romm.clean("NAS.local/RomM"), "also without a scheme: the path goes");
    }

    /** A host name with an underscore: URI has no host for it, the probe found it anyway (SI-D7). */
    public static void testAHostWithAnUnderscoreKeepsItsOriginAndKey() {
        T.eq("http://my_nas:8080", Romm.origin("http://my_nas:8080"), "origin");
        T.eq("http://my_nas:8080", Romm.origin("http://my_nas:8080/api/heartbeat"), "the token's key");
        T.eq("my_nas", Romm.host("http://my_nas:8080"), "host");
        T.eq("http://my_nas", Romm.origin("http://my_nas"), "no port");
    }

    public static void testAtHomeHttpIsTriedFirst() {
        T.eq(Arrays.asList("http://192.168.0.10:7777", "https://192.168.0.10:7777"), Romm.candidates("192.168.0.10:7777"), "a home address");
        T.eq(Arrays.asList("http://nas:7777", "https://nas:7777"), Romm.candidates("NAS:7777/"), "a bare name");
        T.eq(Arrays.asList("http://romm.local", "https://romm.local"), Romm.candidates("romm.local"), "a .local name");
    }

    public static void testOnTheInternetHttpsIsTriedFirst() {
        T.eq(Arrays.asList("https://romm.example.com", "http://romm.example.com"), Romm.candidates("romm.example.com"), "an internet name");
        T.eq(Arrays.asList("https://8.8.8.8:8080", "http://8.8.8.8:8080"), Romm.candidates("8.8.8.8:8080"), "a public number");
    }

    public static void testATypedSchemeIsTheOnlyOneTried() {
        T.eq(Collections.singletonList("http://romm.example.com"), Romm.candidates("http://romm.example.com/"), "http typed");
        T.eq(Collections.singletonList("https://192.168.0.10"), Romm.candidates("HTTPS://192.168.0.10"), "https typed");
        T.eq(Collections.emptyList(), Romm.candidates("  "), "nothing typed");
    }

    public static void testHomeNetworkAddresses() {
        for (String h : new String[]{"192.168.0.10", "10.0.0.7", "172.16.0.1", "172.31.255.254", "127.0.0.1", "100.64.0.1", "100.127.1.1",
                "localhost", "nas", "NAS", "romm.local", "tv.lan", "box.home", "srv.internal", "pi.home.arpa"}) {
            T.yes(Romm.isLocalHost(h), h + " is on the home network");
        }
        for (String h : new String[]{"romm.example.com", "8.8.8.8", "172.15.0.1", "172.32.0.1", "192.169.1.1", "100.63.0.1", "100.128.0.1",
                "11.0.0.1", "192.168.0", "192.168.0.2.3", "localhost.example.com"}) {
            T.no(Romm.isLocalHost(h), h + " is not");
        }
        T.no(Romm.isLocalHost(null), "no host at all");
        T.yes(Romm.isLocalUrl("http://192.168.0.10:7777/romm"), "a home address with port and path");
        T.no(Romm.isLocalUrl("https://romm.example.com"), "the away address");
        T.no(Romm.isLocalUrl(null), "no address");
    }

    /** What cookies and the token are tied to: scheme, host and a port only when one was typed; never the path. */
    public static void testOriginIsSchemeHostAndPort() {
        T.eq("https://romm.example.com", Romm.origin("https://romm.example.com/romm/"), "path dropped");
        T.eq("http://192.168.0.10:7777", Romm.origin("http://192.168.0.10:7777"), "port kept");
        T.eq("http://192.168.0.10:7777", Romm.origin("http://192.168.0.10:7777/api/roms?limit=1"), "an API address has its server's origin");
        T.eq(null, Romm.origin("romm.example.com"), "no scheme, no origin");
        T.eq(null, Romm.origin("not an address"), "junk");
        T.eq("https://romm.example.com", Romm.origin("HTTPS://Romm.Example.com:443/"), "one spelling: case and the scheme's own port go");
        T.yes(Romm.sameOrigin("https://romm.example.com:443", "https://romm.example.com"), "so these are one address");
        T.no(Romm.sameOrigin(null, null), "nothing is no address");
    }

    public static void testHostAndShortForm() {
        T.eq("192.168.0.10", Romm.host("http://192.168.0.10:7777/x"), "host of a home address");
        T.eq(null, Romm.host("http://bad host/"), "junk has no host");
        T.eq("romm.example.com", Romm.shortForm("https://romm.example.com"), "shown without https://");
        T.eq("192.168.0.10:7777/romm", Romm.shortForm("http://192.168.0.10:7777/romm"), "port and path stay");
        T.eq("", Romm.shortForm(null), "nothing");
    }
}
