package com.yosemite.arcade;

import android.content.Context;

/**
 * The device's network now, read once: wired, Wi-Fi (its band and signal), mobile data. The one reader of it for
 * Settings (the Connection card's word), the connection test and the setup tips, and the one ladder for what a
 * Wi-Fi signal and band are called.
 */
final class NetState {

    boolean connected, wired, wifi, cellular;
    boolean failed;     // the system couldn't be asked
    boolean wifiKnown;  // on Wi-Fi, and its details could be read
    int mhz, rssi, linkMbps;

    @SuppressWarnings("deprecation")
    static NetState now(Context c) {
        NetState n = new NetState();
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.Network active = cm == null ? null : cm.getActiveNetwork();
            android.net.NetworkCapabilities caps = active == null ? null : cm.getNetworkCapabilities(active);
            if (caps == null) return n;
            n.connected = true;
            n.wired = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET);
            n.wifi = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI);
            n.cellular = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR);
            if (n.wifi) {
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                android.net.wifi.WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
                if (wi != null) {
                    n.wifiKnown = true;
                    n.mhz = Math.max(0, wi.getFrequency());
                    n.rssi = wi.getRssi();
                    n.linkMbps = wi.getLinkSpeed();
                }
            }
        } catch (Exception e) {
            n.failed = true;
        }
        return n;
    }

    /** One word for it (Settings' Connection card): offline, wired, the Wi-Fi signal, mobile data, on, or ? */
    String word() {
        if (failed) return "?";
        if (!connected) return "offline";
        if (wired) return "wired";
        if (wifi) return wifiKnown ? signal(rssi) : "on";
        if (cellular) return "mobile data"; // (ST-D8)
        return "on";
    }

    /** On 2.4 GHz Wi-Fi now: slow and crowded, it stalls streams. */
    boolean slowWifi() { return wifi && slowBand(mhz); }

    // ---- the words: plain Java ------------------------------------------------------------------------------

    /** A Wi-Fi signal in words. */
    static String signal(int rssi) {
        return rssi >= -55 ? "excellent" : steady(rssi) ? "good" : rssi >= -75 ? "fair" : "weak";
    }

    /** Good or excellent: below this the signal is worth a word of advice. */
    static boolean steady(int rssi) { return rssi >= -67; }

    /** The Wi-Fi band of a frequency in MHz ("" when unknown). */
    static String band(int mhz) {
        return mhz >= 5925 ? "6 GHz" : mhz >= 4900 ? "5 GHz" : mhz > 0 ? "2.4 GHz" : "";
    }

    /** 2.4 GHz: the band that stalls streams (0: unknown, not slow). */
    static boolean slowBand(int mhz) { return mhz > 0 && mhz < 4900; }
}
