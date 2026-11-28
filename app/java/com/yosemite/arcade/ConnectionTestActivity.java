package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks the TV's connection to the RomM server and says what to change:
 * how the TV is connected (Ethernet, Wi-Fi band, signal), the delay to each of
 * the server's addresses, and roughly how fast data comes down. Plain-language
 * advice at the end, in the spirit of Steam Link's network test.
 */
public class ConnectionTestActivity extends TvActivity {

    private LinearLayout results;
    private TextView status;
    private Store store;
    private volatile boolean running;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        LinearLayout col = Ui.page(this);
        col.addView(Ui.title(this, "Connection test"));
        col.addView(Ui.text(this, "Checks how this TV reaches your RomM server and what would make games and menus "
                + "smoother. Takes about 15 seconds.", 16, Ui.MUTED));
        status = Ui.text(this, "", 16, Ui.TEXT);
        status.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 6));
        col.addView(status);
        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        col.addView(results);
        TextView again = Ui.button(this, "Run the test again", v -> run());
        col.addView(again);
        again.requestFocus();
        run();
    }

    @Override
    protected void onDestroy() {
        running = false;
        super.onDestroy();
    }

    private void line(String head, String text, int color) {
        runOnUiThread(() -> {
            if (head != null) results.addView(Ui.heading(this, head));
            if (text != null) results.addView(Ui.text(this, text, 16, color));
        });
    }

    private void run() {
        if (running) return;
        running = true;
        results.removeAllViews();
        status.setText("Testing…");
        final Store.Server s = store.active();
        new Thread(() -> {
            List<String> advice = new ArrayList<>();
            // 1. how the TV is connected
            Net net = network(this);
            line("This TV", net.description, Ui.TEXT);
            if (net.advice != null) advice.add(net.advice);

            // 2. each address of the server
            if (s == null) {
                line("Server", "No server chosen yet.", Ui.BAD);
            } else {
                String[][] addrs = {{"Home address", s.local}, {"Away address", s.remote}};
                double homeDelay = -1, awayDelay = -1;
                boolean homeOk = false;
                for (String[] a : addrs) {
                    if (a[1] == null || !running) continue;
                    runOnUiThread(() -> status.setText("Testing " + Romm.shortForm(a[1]) + "…"));
                    Result r = measure(a[1]);
                    if (!r.reachable) {
                        line(a[0], Romm.shortForm(a[1]) + "\nDidn't answer from here"
                                + (a[1].equals(s.local) ? " (normal when you're away from home)." : "."), Ui.BAD);
                        continue;
                    }
                    String speed = r.mbps < 0 ? "speed couldn't be measured" : String.format(java.util.Locale.US, "%.0f Mbps", r.mbps);
                    line(a[0], String.format(java.util.Locale.US, "%s\nDelay %.0f ms (varies by %.0f ms)   ·   %s",
                            Romm.shortForm(a[1]), r.delayMs, r.spreadMs, speed),
                            r.delayMs < 30 && (r.mbps < 0 || r.mbps >= 25) ? Ui.OK : Ui.TEXT);
                    if (a[1].equals(s.local)) { homeDelay = r.delayMs; homeOk = true; }
                    else awayDelay = r.delayMs;
                    if (r.mbps >= 0 && r.mbps < 15) advice.add("Data from " + Romm.shortForm(a[1]) + " is slow (about "
                            + Math.round(r.mbps) + " Mbps). 1080p game streams need roughly 15-25 Mbps, so expect lower "
                            + "quality or stutter. This is a rough guide.");
                    if (r.spreadMs > 25) advice.add("The delay to " + Romm.shortForm(a[1]) + " jumps around a lot, which "
                            + "shows up as stutter. That's usually Wi-Fi interference or a busy network.");
                }
                if (s.local == null && awayDelay >= 0) advice.add("This server only has an internet address. If it's in "
                        + "your home, add its home-network address (Settings › Servers › Edit): menus, pictures and "
                        + "streams get faster at home.");
                if (homeOk && homeDelay > 15) advice.add("Even the home address takes " + Math.round(homeDelay)
                        + " ms. On a good home network this is under 10 ms.");
            }
            if (!store.perf()) advice.add("Turn on TV performance mode (Settings › Display) for faster menus.");
            if (advice.isEmpty()) advice.add("Everything looks good for streaming.");
            StringBuilder sb = new StringBuilder();
            for (String a : advice) sb.append("•  ").append(a).append("\n");
            line("What to do", sb.toString().trim(), Ui.TEXT);
            runOnUiThread(() -> status.setText("Done."));
            running = false;
        }, "arcade-nettest").start();
    }

    // ---- network type ------------------------------------------------------------

    static final class Net { String description; String advice; }

    @SuppressWarnings("deprecation")
    static Net network(Context c) {
        Net n = new Net();
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network active = cm == null ? null : cm.getActiveNetwork();
        NetworkCapabilities caps = active == null ? null : cm.getNetworkCapabilities(active);
        if (caps == null) { n.description = "Not connected to a network."; n.advice = "Connect the TV to your network."; return n; }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            n.description = "Wired (Ethernet): the best connection for streaming.";
            return n;
        }
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
            if (wi == null) { n.description = "Wi-Fi"; return n; }
            int f = wi.getFrequency(), rssi = wi.getRssi(), link = wi.getLinkSpeed();
            String band = f >= 5925 ? "6 GHz" : f >= 4900 ? "5 GHz" : f > 0 ? "2.4 GHz" : "unknown band";
            String signal = rssi >= -55 ? "excellent" : rssi >= -67 ? "good" : rssi >= -75 ? "fair" : "weak";
            n.description = "Wi-Fi " + band + "   ·   signal " + signal + " (" + rssi + " dBm)   ·   link " + link + " Mbps";
            if (f > 0 && f < 4900) n.advice = "The TV is on 2.4 GHz Wi-Fi, which is slow and crowded. Use your router's 5 GHz "
                    + "network, or better, an Ethernet cable (Valve recommends wiring both the TV and the server).";
            else if (rssi < -67) n.advice = "Wi-Fi signal is " + signal + ". Move the router or TV closer, add a mesh point, "
                    + "or use an Ethernet cable.";
            else n.advice = "Wi-Fi is fine, but an Ethernet cable is still the most reliable for game streaming.";
            return n;
        }
        n.description = "Connected (not Wi-Fi or Ethernet).";
        return n;
    }

    // ---- measurements --------------------------------------------------------------

    static final class Result { boolean reachable; double delayMs, spreadMs, mbps = -1; }

    static Result measure(String base) {
        Result r = new Result();
        if (!Romm.probe(base, 3000).isRomm) return r; // also warms up the connection (TLS etc.)
        List<Double> times = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            double ms = ping(base);
            if (ms >= 0) times.add(ms);
        }
        if (times.size() < 3) return r;
        r.reachable = true;
        Collections.sort(times);
        r.delayMs = times.get(times.size() / 2);
        // spread between the faster and slower requests, ignoring the single worst outlier
        r.spreadMs = times.get(times.size() - 2) - times.get(0);
        r.mbps = throughput(base);
        return r;
    }

    /** Download RomM's own web app files (cache-busted) for a few seconds; Mbps or -1. */
    static double throughput(String base) {
        try {
            String html = get(base + "/");
            if (html == null) return -1;
            List<String> files = new ArrayList<>();
            Matcher m = Pattern.compile("(?:src|href)=\"(/assets/[^\"]+\\.(?:js|css))\"").matcher(html);
            while (m.find()) files.add(m.group(1));
            if (files.isEmpty()) return -1;
            final AtomicLong bytes = new AtomicLong();
            final long t0 = System.nanoTime();
            final long deadline = t0 + 6_000_000_000L;
            final String nonce = Long.toHexString(System.nanoTime());
            List<Thread> workers = new ArrayList<>();
            for (int w = 0; w < 4; w++) {
                final int start = w;
                Thread t = new Thread(() -> {
                    for (int round = 0; System.nanoTime() < deadline && bytes.get() < 40_000_000L && round < 6; round++) {
                        for (int i = start; i < files.size() && System.nanoTime() < deadline; i += 4) {
                            bytes.addAndGet(download(base + files.get(i) + "?arcade-speedtest=" + nonce + round));
                        }
                    }
                });
                t.start();
                workers.add(t);
            }
            for (Thread t : workers) t.join(8000);
            double secs = (System.nanoTime() - t0) / 1e9;
            if (bytes.get() < 200_000 || secs <= 0) return -1; // too little to judge
            return bytes.get() * 8 / secs / 1e6;
        } catch (Exception e) {
            return -1;
        }
    }

    /** One heartbeat request on a kept-alive connection; ms, or -1. */
    private static double ping(String base) {
        try {
            long t0 = System.nanoTime();
            HttpURLConnection c = (HttpURLConnection) new URL(base + "/api/heartbeat").openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(3000);
            if (c.getResponseCode() != 200) return -1;
            try (InputStream in = c.getInputStream()) { byte[] b = new byte[8192]; while (in.read(b) > 0) { } }
            return (System.nanoTime() - t0) / 1e6; // no disconnect(): the connection is reused
        } catch (Exception e) {
            return -1;
        }
    }

    private static String get(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(4000);
            return c.getResponseCode() == 200 ? Romm.read(c.getInputStream()) : null;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static long download(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(4000);
            c.setRequestProperty("Accept-Encoding", "identity"); // measure real bytes on the wire
            if (c.getResponseCode() != 200) return 0;
            long n = 0;
            byte[] buf = new byte[32768];
            try (InputStream in = c.getInputStream()) {
                int k;
                while ((k = in.read(buf)) > 0) n += k;
            }
            return n;
        } catch (Exception e) {
            return 0;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
