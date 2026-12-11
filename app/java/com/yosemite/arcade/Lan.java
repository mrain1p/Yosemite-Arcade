package com.yosemite.arcade;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

/**
 * The TV on the home network. Its own IPv4 address: what a phone on the same
 * Wi-Fi can reach (phone sign-in) and the subnet to sweep (discovery).
 *
 * Asks Android which network it is actually using (Wi-Fi or Ethernet) rather
 * than taking the first address found: TVs also carry addresses a phone can't
 * reach, e.g. Wi-Fi Direct / casting groups (often 192.168.49.x), VPNs and
 * container bridges.
 */
final class Lan {

    private Lan() { }

    /**
     * A listener for the pages this device serves to phones. It listens on every interface, and each connection is
     * let in or turned away by where it arrived (home): Android closes a listener bound to the Wi-Fi address alone
     * the moment Wi-Fi blinks, and the code on the screen then leads nowhere until the app starts again (seen on a
     * TV, 2026-12-08: a six second drop, and no phone could come back to its seat).
     */
    static java.net.ServerSocket listen() throws java.io.IOException {
        return new java.net.ServerSocket(0);
    }

    /**
     * Whether a connection to one of those pages arrived on the home network: not on a mobile-data or VPN
     * interface, where nobody who should reach it is. One from this device itself counts (a test through adb).
     */
    static boolean home(java.net.Socket s) {
        try {
            InetAddress a = s.getLocalAddress();
            if (a == null) return false;
            if (a.isLoopbackAddress()) return arrivedAtHome(true, false, "");
            NetworkInterface ni = NetworkInterface.getByInetAddress(a);
            return ni != null && arrivedAtHome(false, a instanceof Inet4Address && a.isSiteLocalAddress(), ni.getName() == null ? "" : ni.getName());
        } catch (Exception e) {
            return false;
        }
    }

    /** home(), as plain facts: from this device itself, or on a private address of an interface phones can reach. */
    static boolean arrivedAtHome(boolean loopback, boolean privateAddress, String interfaceName) {
        return loopback || privateAddress && !notOnTheHomeNetwork(interfaceName);
    }

    static String address(Context c) {
        String a = fromActiveNetwork(c);
        return a != null ? a : fromInterfaces();
    }

    private static String fromActiveNetwork(Context c) {
        if (Build.VERSION.SDK_INT < 23) return null;
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm == null ? null : cm.getActiveNetwork();
            if (n == null) return null;
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            // a VPN as the active network: its address isn't on the home network; nor is mobile data's (a carrier
            // can hand out 10.x addresses no phone can reach): then a phone or tablet's own hotspot is looked for
            if (caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))) return null;
            LinkProperties lp = cm.getLinkProperties(n);
            if (lp == null) return null;
            for (LinkAddress la : lp.getLinkAddresses()) {
                InetAddress a = la.getAddress();
                if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** Fallback: a private address on an ordinary interface (not Wi-Fi Direct, VPN, bridges or mobile data). */
    private static String fromInterfaces() {
        String fallback = null;
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual() || ni.isPointToPoint()) continue;
                String name = ni.getName() == null ? "" : ni.getName();
                if (notOnTheHomeNetwork(name)) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress() || a.isLinkLocalAddress()) continue;
                    if (a.isSiteLocalAddress()) {
                        if (homeLike(name)) return a.getHostAddress();
                        if (fallback == null) fallback = a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) { }
        return fallback;
    }

    /** An interface no phone beside us can reach: Wi-Fi Direct, VPN, container bridges, the phone's mobile data. */
    static boolean notOnTheHomeNetwork(String name) {
        return name.startsWith("p2p") || name.startsWith("tun") || name.startsWith("docker")
                || name.startsWith("br-") || name.startsWith("veth") || name.startsWith("dummy")
                || name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("v4-")
                || name.startsWith("wwan") || name.startsWith("pdp");
    }

    /** Wi-Fi, Ethernet, or a phone or tablet's own hotspot: taken first. */
    static boolean homeLike(String name) {
        return name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("swlan") || name.startsWith("ap");
    }

    // ---- the app's little one-page web servers (phone controllers, phone sign-in, join a friend) ----

    /** A random path secret, as hex: only someone who scanned the TV's code knows the address. */
    static String secret(int bytes) {
        byte[] b = new byte[bytes];
        new java.security.SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    /** How long a new connection may stay silent before its first byte (readHead with the socket). */
    static final int FIRST_BYTE_MS = 3000;

    /**
     * How many connections one of those pages takes at a time: so many from one address, so many in all. Counted
     * before anything is read, so a device that opens connections and says nothing takes only its own share and
     * the other phones still get in.
     */
    static final class Doors {
        private final int each, all;
        private final java.util.HashMap<String, Integer> byAddress = new java.util.HashMap<>();
        private int open;

        Doors(int each, int all) {
            this.each = each;
            this.all = all;
        }

        /** One connection let in: handed back with out(), once (a second out() does nothing). */
        final class Pass {
            private final String from;
            private boolean left;
            private Pass(String from) { this.from = from; }

            void out() {
                synchronized (Doors.this) {
                    if (left) return;
                    left = true;
                    open--;
                    Integer n = byAddress.get(from);
                    if (n == null || n <= 1) byAddress.remove(from);
                    else byAddress.put(from, n - 1);
                }
            }
        }

        /** A place for this connection, or null when its address or the page has its fill (the caller closes it). */
        Pass in(java.net.Socket s) {
            InetAddress a = s == null ? null : s.getInetAddress();
            return in(a == null ? "" : a.getHostAddress());
        }

        synchronized Pass in(String from) {
            Integer n = byAddress.get(from);
            int mine = n == null ? 0 : n;
            if (mine >= each || open >= all) return null;
            byAddress.put(from, mine + 1);
            open++;
            return new Pass(from);
        }
    }

    /**
     * The same, for a connection just taken: its first byte must come within FIRST_BYTE_MS (else a
     * SocketTimeoutException), so a connection that says nothing is dropped quickly. A browser's spare connection
     * that stays silent goes the same way; the browser opens another when it needs one.
     */
    static String readHead(java.net.Socket s, java.io.InputStream in, int max) throws java.io.IOException {
        int was = s.getSoTimeout();
        s.setSoTimeout(FIRST_BYTE_MS);
        int first = in.read();
        s.setSoTimeout(was);
        return first < 0 ? "" : readHead(first, in, max);
    }

    /** The request line and headers, up to the empty line. Null when they're longer than max bytes. */
    static String readHead(java.io.InputStream in, int max) throws java.io.IOException {
        int first = in.read();
        return first < 0 ? "" : readHead(first, in, max);
    }

    private static String readHead(int first, java.io.InputStream in, int max) throws java.io.IOException {
        StringBuilder sb = new StringBuilder();
        sb.append((char) first);
        int c, last4 = first;
        // one deadline for the whole head: a client that sends a byte now and then can't hold the connection open
        long until = System.nanoTime() + 8_000_000_000L;
        while ((c = in.read()) >= 0) {
            if (System.nanoTime() > until) return null;
            sb.append((char) c);
            last4 = last4 << 8 | c;
            if (last4 == 0x0D0A0D0A) break;
            if (sb.length() > max) return null;
        }
        return sb.toString();
    }

    /** A header's value ("" when absent). */
    static String header(String head, String name) {
        for (String line : head.split("\r\n")) {
            int c = line.indexOf(':');
            if (c > 0 && line.substring(0, c).trim().equalsIgnoreCase(name)) return line.substring(c + 1).trim();
        }
        return "";
    }

    /** Content-Length, or -1. */
    static int contentLength(String head) {
        try { return Integer.parseInt(header(head, "Content-Length")); } catch (Exception e) { return -1; }
    }

    /** One complete answer; the connection closes after it. Never cached, never framed, no referrer. */
    static void respond(java.io.OutputStream out, int code, String type, byte[] body) throws java.io.IOException {
        respond(out, code, type, body, false);
    }

    /**
     * The same; page: the phone page itself, its faces and what it reads about the game (nothing secret in them) are
     * "no-cache" instead (asked for anew every time, but not "no-store"): a browser keeps no page in its back-forward
     * cache that came with no-store or read anything with it, so a phone that went Back and then forward again would
     * load the page anew instead of coming back to its seat (PhoneHub's hello with the seat it had).
     */
    static void respond(java.io.OutputStream out, int code, String type, byte[] body, boolean page) throws java.io.IOException {
        String status = code == 200 ? "OK" : code == 404 ? "Not Found" : code == 405 ? "Method Not Allowed"
                : code == 400 ? "Bad Request" : "Unavailable";
        out.write(("HTTP/1.1 " + code + " " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: " + (page ? "no-cache" : "no-store") + "\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n")
                .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    static void respond(java.io.OutputStream out, int code, String type, String body) throws java.io.IOException {
        respond(out, code, type, body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
