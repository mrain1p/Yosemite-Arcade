package com.yosemite.arcade;

import android.content.Context;

/**
 * Why the server couldn't be reached, in the player's words. There are two cases and they need different things from
 * the player: this device has no network at all (check its Wi-Fi), or it is online and the server doesn't answer (the
 * server is off, restarting, or can't be reached from this network: the connection test shows where it stops).
 * Asked at the moment of the failure; the words are the same wherever it is said (a game that can't start, the library).
 */
final class Reach {
    private Reach() { }

    /** This device has no network connection at all right now (no Wi-Fi, cable or mobile data). */
    static boolean offline(Context c) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            return cm != null && cm.getActiveNetwork() == null;
        } catch (Exception e) {
            return false; // (can't tell: the server is what didn't answer)
        }
    }

    /** The heading of a problem page: "This TV is offline" or "Your server isn't answering". */
    static String heading(boolean offline, String hereCap) {
        return offline ? hereCap + " is offline" : "Your server isn't answering";
    }

    /** What goes under the heading: what is known, and what to do about it. here: "this TV", hereCap: "This TV". */
    static String message(boolean offline, String here, String hereCap) {
        return offline ? "It has no Wi-Fi or network connection right now, so it can't reach your server. Check " + here + "'s network, then try again."
                : hereCap + " is online, but your RomM server didn't answer. It may be off, restarting, or out of reach from this network. "
                + "The connection test shows where it stops.";
    }

    /** One line for a page that keeps trying by itself (the library). */
    static String line(boolean offline, String hereCap) {
        return heading(offline, hereCap) + " · trying again";
    }

    static String heading(Context c) { return heading(offline(c), Device.hereCap(c)); }
    static String message(Context c) { return message(offline(c), Device.here(c), Device.hereCap(c)); }
    static String line(Context c) { return line(offline(c), Device.hereCap(c)); }
}
