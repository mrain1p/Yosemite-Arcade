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
 * The TV's own IPv4 address on the home network: what a phone on the same
 * Wi-Fi can reach (phone sign-in) and the subnet to sweep (discovery).
 *
 * Asks Android which network it is actually using (Wi-Fi or Ethernet) rather
 * than taking the first address found: TVs also carry addresses a phone can't
 * reach, e.g. Wi-Fi Direct / casting groups (often 192.168.49.x), VPNs and
 * container bridges.
 */
final class Lan {

    private Lan() { }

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
            // a VPN as the active network: its address isn't on the home network
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return null;
            LinkProperties lp = cm.getLinkProperties(n);
            if (lp == null) return null;
            for (LinkAddress la : lp.getLinkAddresses()) {
                InetAddress a = la.getAddress();
                if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** Fallback: a private address on an ordinary interface (not Wi-Fi Direct, VPN or bridges). */
    private static String fromInterfaces() {
        String fallback = null;
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual() || ni.isPointToPoint()) continue;
                String name = ni.getName() == null ? "" : ni.getName();
                if (name.startsWith("p2p") || name.startsWith("tun") || name.startsWith("docker")
                        || name.startsWith("br-") || name.startsWith("veth") || name.startsWith("dummy")) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress() || a.isLinkLocalAddress()) continue;
                    if (a.isSiteLocalAddress()) {
                        if (name.startsWith("wlan") || name.startsWith("eth")) return a.getHostAddress();
                        if (fallback == null) fallback = a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) { }
        return fallback;
    }
}
