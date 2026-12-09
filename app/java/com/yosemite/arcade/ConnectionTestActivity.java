package com.yosemite.arcade;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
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
 * Connection test (board "ConnectionTest"): how this TV reaches the RomM server, as six cards: This TV (Ethernet or
 * Wi-Fi band and signal), Home address and Away address (delay), Speed to your server, Steadiness (stalls in your
 * last streams) and Last stream (frames, lost frames, sound delay), then what to do, in plain words. Steadiness and
 * Last stream come from the app's own event log (the "Native stream ended (...)" line each stream writes).
 */
public class ConnectionTestActivity extends TvActivity {

    private Store store;
    private ToolsUi t;
    private TextView line;
    private ToolsUi.Fact tv, home, away, speed, steady, last;
    private ToolsUi.Advice advice;
    private volatile boolean running;
    private History history;
    private LinearLayout col;
    private TextView again;

    /** Turns with the phone: upright the cards stack one per line and Run again sits under the advice. */
    @Override
    public boolean turns() { return true; }

    /** The phone turned: the same cards re-arranged; a test that is running carries on (never started again). */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (!newForm) return;
        t.arrange();
        placeAgain();
    }

    /**
     * Run again: beside the advice (the board's place), or upright on its own line under it, so the advice keeps
     * the page's width. Only on a phone or tablet does it ever move.
     */
    private void placeAgain() {
        if (!Device.touch(this)) return;
        boolean n = Look.narrow(this);
        if (n == (again.getParent() == col)) return;
        ((ViewGroup) again.getParent()).removeView(again);
        int in = t.ui.inset();
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, again.getLayoutParams().height);
        if (n) {
            al.topMargin = t.px(16) - in;
            al.leftMargin = -in;
            col.addView(again, col.indexOfChild(advice.view) + 1, al);
        } else {
            al.gravity = Gravity.CENTER_VERTICAL;
            al.leftMargin = t.px(20) - in;
            al.rightMargin = -in;
            advice.view.addView(again, al);
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        t = new ToolsUi(this);
        FrameLayout content = t.frame("OK", "Run again", "Back", "Streaming & picture");
        // the page scrolls: long advice (weak Wi-Fi, a jumpy delay, stalls in past streams) can run past the bottom;
        // Down from Run again scrolls the rest into view
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        sv.setClipChildren(false);
        sv.setOverScrollMode(ScrollView.OVER_SCROLL_NEVER);
        content.addView(sv, ToolsUi.fill());
        col = t.column(80);
        col.setPadding(col.getPaddingLeft(), col.getPaddingTop(), col.getPaddingRight(), t.px(40));
        sv.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout head = t.header("Streaming & picture", "Connection test", "Testing…", 10);
        line = t.headerLine(head);
        col.addView(head);

        tv = t.fact(Icons.here(this), Device.hereCap(this));
        home = t.fact(Icons.I.HOME, "Home address");
        away = t.fact(Icons.I.WEB, "Away address");
        speed = t.fact(Icons.I.GAUGE, "Speed to your server");
        steady = t.fact(Icons.I.WIFI, "Steadiness");
        last = t.fact(Icons.I.PLAYCIRCLE, "Last stream");
        col.addView(t.row3(tv, home, away), ToolsUi.top(t.px(32)));
        col.addView(t.row3(speed, steady, last), ToolsUi.top(t.px(18)));

        advice = t.advice("What to do");
        advice.body.setText("Checking…");
        again = t.ui.button(LibraryUi.SECONDARY, "Run again", null, this::run);
        LinearLayout.LayoutParams al = (LinearLayout.LayoutParams) again.getLayoutParams();
        al.gravity = Gravity.CENTER_VERTICAL;
        al.leftMargin = t.px(20) - t.ui.inset();
        al.rightMargin = -t.ui.inset();
        advice.view.addView(again, al);
        col.addView(advice.view, ToolsUi.top(t.px(22)));
        placeAgain();
        again.requestFocus();

        history = History.read(this);
        showHistory();
        run();
    }

    @Override
    protected void onDestroy() {
        running = false;
        super.onDestroy();
    }

    // ---- from the event log: steadiness and the last stream ---------------------------------------------------

    private void showHistory() {
        if (history.streams == 0) {
            t.set(steady, "No streams yet", "Measured while you play a streamed game", ToolsUi.PLAIN);
            t.set(last, "None yet", "Play a streamed game, then look here", ToolsUi.PLAIN);
            return;
        }
        String in = "your last " + (history.streams == 1 ? "stream" : history.streams + " streams");
        if (history.dips == 0) {
            t.set(steady, "Steady", "No stalls in " + in, ToolsUi.GOOD);
        } else {
            String drops = history.drops > 0 ? " · the connection dropped " + times(history.drops) : "";
            t.set(steady, history.dips + (history.dips == 1 ? " dip" : " dips"),
                    "Stalls in " + in + (history.worstMs > 0 ? ", up to " + history.worstMs + " ms" : "") + drops, ToolsUi.WARN);
        }
        Session s = history.last;
        StringBuilder sub = new StringBuilder();
        if (s.game != null) sub.append(s.game).append(" · ");
        sub.append(s.lost).append(s.lost == 1 ? " frame lost" : " frames lost");
        if (s.soundMs >= 0) sub.append(" · sound ").append(s.soundMs).append(" ms");
        if (s.fps <= 0) t.set(last, "Too short", sub.toString(), ToolsUi.PLAIN);
        else t.set(last, s.fps + " fps", sub.toString(), s.fps >= 55 && s.lost == 0 ? ToolsUi.GOOD : s.fps >= 40 ? ToolsUi.PLAIN : ToolsUi.WARN);
    }

    private static String times(int n) { return n == 1 ? "once" : n == 2 ? "twice" : n + " times"; }

    /** One stream session, read back from its "Native stream ended (...)" line. */
    static final class Session {
        String game;
        int secs, fps, lost, soundMs = -1, gapMaxMs;
        boolean dropped; // a "connection lost" line in this session
    }

    /** The streams in the event log (it keeps 600 lines, so this is the last several streams, not a calendar week). */
    static final class History {
        int streams, dips, drops, worstMs;
        Session last;

        /** Package-private for the tests: the end line grows notes in brackets ("6 lost (6 let go behind)", "31 underruns (...)"). */
        static final Pattern ENDED = Pattern.compile("Native stream ended \\((.*?)\\) after (\\d+) s: (\\d+)/(\\d+) frames to the screen"
                + ".*? (\\d+) lost[ ,].*?; sound (?:\\?|(\\d+) ms avg, \\d+ ms worst), (\\d+) underruns[^,]*, (\\d+) sound gaps >25 ms \\(max (\\d+) ms\\)");
        /** The game's name only: the line goes on with the seat's address and the time ("... in container http://...). */
        static final Pattern CLAIMED = Pattern.compile("Native stream: claimed .*? for (.+?)(?: in container .*)?$");
        static final Pattern JOINED = Pattern.compile("Native stream: joined \\(?(.+?)\\)?$");
        private static final Pattern SEATED = Pattern.compile("Join a friend's game: seated in (.+?) \\(");
        /** The first picture of a session: the time before it (picker, claim, loading) isn't play time. */
        private static final Pattern PICTURE = Pattern.compile("Native stream: picture \\d+x\\d+ after (\\d+) s");
        /** A stall that shows: a sound gap this long, or the connection dropping. */
        static final int DIP_MS = 200;

        static History read(Context c) {
            History h = new History();
            List<String> lines = DebugLog.entries(c);
            String game = null;
            boolean dropped = false;
            int pictureAfter = -1;
            for (String l : lines) {
                String msg = l.length() > 10 ? l.substring(10) : l;
                int sp = msg.indexOf("  ");
                if (sp > 0) msg = msg.substring(sp + 2); // after "KIND  "
                Matcher m;
                if ((m = CLAIMED.matcher(msg)).find() || (m = JOINED.matcher(msg)).find() || (m = SEATED.matcher(msg)).find()) {
                    game = m.group(1).trim();
                    continue;
                }
                if ((m = PICTURE.matcher(msg)).find()) {
                    if (pictureAfter < 0) pictureAfter = toInt(m.group(1)); // a reconnect's picture isn't the first
                    continue;
                }
                if (msg.startsWith("Native stream: connection lost")) { dropped = true; continue; }
                m = ENDED.matcher(msg);
                if (!m.find()) continue;
                Session s = new Session();
                s.game = game == null || game.isEmpty() ? null : game;
                s.secs = toInt(m.group(2));
                int frames = toInt(m.group(3));
                // frames per second of play: the seconds count from the start screen, so the time before the first
                // picture (resume picker, claiming the console, loading) is left out when the log has it
                int played = pictureAfter >= 0 && pictureAfter < s.secs ? s.secs - pictureAfter : s.secs;
                s.fps = played >= 5 ? Math.min(60, Math.round(frames / (float) played)) : 0;
                s.lost = toInt(m.group(5));
                s.soundMs = m.group(6) == null ? -1 : toInt(m.group(6));
                s.gapMaxMs = toInt(m.group(9));
                s.dropped = dropped;
                h.streams++;
                if (s.dropped) h.drops++;
                if (s.dropped || s.gapMaxMs >= DIP_MS) {
                    h.dips++;
                    h.worstMs = Math.max(h.worstMs, s.gapMaxMs);
                }
                h.last = s;
                game = null;
                dropped = false;
                pictureAfter = -1;
            }
            return h;
        }

        private static int toInt(String s) {
            try { return Integer.parseInt(s); } catch (Exception e) { return 0; }
        }
    }

    // ---- the test --------------------------------------------------------------------------------------------

    private void run() {
        if (running) return;
        running = true;
        final long t0 = System.currentTimeMillis();
        line.setText("Testing… takes about 15 seconds");
        t.set(tv, "…", "Checking", ToolsUi.PLAIN);
        t.set(home, "…", "Waiting", ToolsUi.PLAIN);
        t.set(away, "…", "Waiting", ToolsUi.PLAIN);
        t.set(speed, "…", "Measured with your server's own files", ToolsUi.PLAIN);
        advice.body.setText("Checking…");
        t.tone(advice, ToolsUi.GOOD);
        final Store.Server s = store.active();
        // the size the next stream uses: on mobile data that is its own setting (ST-D8)
        final boolean small = (SettingsKit.cellular(this) ? store.mobileHeight() : store.streamHeight()) == 720;
        new Thread(() -> {
            final List<String> urgent = new ArrayList<>(), tips = new ArrayList<>();
            // 1. how the TV is connected
            final Net net = network(this);
            ui(() -> t.set(tv, net.label, Build.MODEL + " · " + net.detail, net.tone));
            if (net.advice != null) (net.urgent ? urgent : tips).add(net.advice);

            // 2. each address of the server
            double bestMbps = -1;
            String bestFrom = null;
            if (s == null) {
                ui(() -> {
                    t.set(home, "No server", "Pick one in Settings › Server & sign-in", ToolsUi.BAD);
                    t.set(away, "No server", "", ToolsUi.PLAIN);
                });
                urgent.add("Yosemite Arcade has no server yet: add yours in Settings › Server & sign-in.");
            } else {
                double homeDelay = -1, awayDelay = -1;
                boolean homeOk = false;
                String[] addrs = {s.local, s.remote};
                for (int i = 0; i < 2; i++) {
                    final String addr = addrs[i];
                    final ToolsUi.Fact card = i == 0 ? home : away;
                    final boolean isHome = i == 0;
                    if (!running) break;
                    if (addr == null) {
                        ui(() -> t.set(card, "Not set", isHome ? "Add a home address in Settings › Server & sign-in"
                                : "Only needed away from home", ToolsUi.PLAIN));
                        continue;
                    }
                    ui(() -> { line.setText("Testing " + Romm.shortForm(addr) + "…"); t.set(card, "…", Romm.shortForm(addr) + " · testing", ToolsUi.PLAIN); });
                    final Result r = measure(addr);
                    if (!r.reachable) {
                        ui(() -> t.set(card, "No answer", Romm.shortForm(addr) + (isHome ? " · normal when you're away from home" : " · didn't answer from here"),
                                isHome ? ToolsUi.WARN : ToolsUi.BAD));
                        continue;
                    }
                    final int tone = r.delayMs < 30 ? ToolsUi.GOOD : r.delayMs < 80 ? ToolsUi.PLAIN : ToolsUi.WARN;
                    // each address keeps its own speed (the Speed card shows the better one)
                    ui(() -> t.set(card, Math.round(r.delayMs) + " ms", Romm.shortForm(addr) + " · answers · varies by "
                            + Math.round(r.spreadMs) + " ms" + (r.mbps >= 0 ? " · " + Math.round(r.mbps) + " Mbps" : ""), tone));
                    if (isHome) { homeDelay = r.delayMs; homeOk = true; } else awayDelay = r.delayMs;
                    if (r.mbps > bestMbps) { bestMbps = r.mbps; bestFrom = isHome ? "home" : "away"; }
                    // measured on the TV: a 1080p stream takes about 12 Mbps, a 720p one about 6.5
                    if (r.mbps >= 0 && r.mbps < 15 && !small) urgent.add("Data from " + Romm.shortForm(addr) + " is slow (about "
                            + Math.round(r.mbps) + " Mbps). A 1080p stream needs about 16 Mbps, so expect stutter. "
                            + (r.mbps >= 8 ? "Recommended: set Stream picture to 720p (Settings › Streaming & picture). It needs "
                            + "about half and looks almost the same." : "Stream picture 720p (Settings › Streaming & picture) "
                            + "needs about 8 Mbps, which is still more than this.") + " This is a rough guide.");
                    else if (r.mbps >= 0 && r.mbps < 8) urgent.add("Data from " + Romm.shortForm(addr) + " is slow (about "
                            + Math.round(r.mbps) + " Mbps). Even a 720p stream needs about 8 Mbps, so expect stutter. "
                            + "This is a rough guide.");
                    if (r.spreadMs > 25) urgent.add("The delay to " + Romm.shortForm(addr) + " jumps around a lot, which shows "
                            + "up as stutter. That's usually Wi-Fi interference or a busy network.");
                }
                if (s.local == null && awayDelay >= 0) tips.add("This server only has an internet address. If it's in your "
                        + "home, add its home-network address (Settings › Server & sign-in): menus, pictures and streams get "
                        + "faster at home.");
                if (homeOk && homeDelay > 15) tips.add("Even the home address takes " + Math.round(homeDelay)
                        + " ms. On a good home network this is under 10 ms.");
            }
            final double mbps = bestMbps;
            final String from = bestFrom;
            ui(() -> {
                if (mbps >= 0) t.set(speed, Math.round(mbps) + " Mbps", (small ? "A 720p stream needs about 8 Mbps"
                        : "A 1080p stream needs about 16 Mbps, 720p about 8")
                        + (from != null && s != null && s.local != null && s.remote != null ? " · " + from + " address" : ""),
                        mbps < (small ? 8 : 15) ? ToolsUi.WARN : ToolsUi.PLAIN);
                else t.set(speed, "Unknown", "Couldn't be measured this time", ToolsUi.PLAIN);
            });

            // 3. what the last streams showed
            if (history.dips > 0) {
                String what = history.dips + (history.dips == 1 ? " stall" : " stalls") + " in your last streams";
                if (net.wifi) (history.dips >= 3 ? urgent : tips).add(Device.tv(this)
                        ? "The " + what + " look like Wi-Fi: an Ethernet cable between the TV and your router fixes them."
                        : "The " + what + " look like Wi-Fi: move closer to the router or use its 5 GHz network.");
                else (history.dips >= 3 ? urgent : tips).add("There were " + what + ". If it keeps happening, check what else "
                        + "is busy on your network while you play.");
            }
            if (!store.perf()) tips.add("Turn on Lighter effects (Settings › RomM website): RomM's own pages get quicker.");

            final long took = (System.currentTimeMillis() - t0 + 500) / 1000;
            ui(() -> {
                StringBuilder sb = new StringBuilder();
                if (urgent.isEmpty()) {
                    sb.append(tips.isEmpty() ? "Everything looks good for streaming." : "Nothing urgent.");
                    for (String x : tips) sb.append(' ').append(x);
                    t.tone(advice, ToolsUi.GOOD);
                } else {
                    for (String x : urgent) sb.append(sb.length() > 0 ? "\n" : "").append(x);
                    for (String x : tips) sb.append('\n').append(x);
                    t.tone(advice, ToolsUi.WARN);
                }
                advice.body.setText(sb.toString());
                line.setText("Ran just now · took " + took + " s");
            });
            running = false;
        }, "arcade-nettest").start();
    }

    private void ui(Runnable r) {
        runOnUiThread(() -> { if (!isFinishing()) r.run(); });
    }

    // ---- network type ------------------------------------------------------------

    /** How the TV is connected: a short label ("Wi-Fi 5 GHz"), the details, and advice when there is some. */
    static final class Net {
        String label, detail, advice;
        String description; // label + detail in one line (older callers)
        int tone = ToolsUi.PLAIN;
        boolean wifi, urgent;
    }

    @SuppressWarnings("deprecation")
    static Net network(Context c) {
        Net n = new Net();
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network active = cm == null ? null : cm.getActiveNetwork();
        NetworkCapabilities caps = active == null ? null : cm.getNetworkCapabilities(active);
        if (caps == null) {
            n.label = "Not connected";
            n.detail = "no network";
            n.tone = ToolsUi.BAD;
            n.advice = Device.tv(c) ? "Connect the TV to your network." : "Connect " + Device.here(c) + " to your network.";
            n.urgent = true;
        } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            n.label = "Ethernet";
            n.detail = "wired: the best connection for streaming";
            n.tone = ToolsUi.GOOD;
        } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            n.wifi = true;
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
            if (wi == null) {
                n.label = "Wi-Fi";
                n.detail = "signal unknown";
            } else {
                int f = wi.getFrequency(), rssi = wi.getRssi(), link = wi.getLinkSpeed();
                String band = f >= 5925 ? "6 GHz" : f >= 4900 ? "5 GHz" : f > 0 ? "2.4 GHz" : "";
                String signal = rssi >= -55 ? "excellent" : rssi >= -67 ? "good" : rssi >= -75 ? "fair" : "weak";
                n.label = band.isEmpty() ? "Wi-Fi" : "Wi-Fi " + band;
                n.detail = "signal " + signal + " (" + rssi + " dBm)" + (link > 0 ? " · link " + link + " Mbps" : "");
                if (f > 0 && f < 4900) {
                    n.tone = ToolsUi.WARN;
                    n.urgent = true;
                    n.advice = Device.tv(c) ? "The TV is on 2.4 GHz Wi-Fi, which is slow and crowded. Use your router's 5 GHz network, or "
                            + "better, an Ethernet cable (Valve recommends wiring both the TV and the server)."
                            : Device.hereCap(c) + " is on 2.4 GHz Wi-Fi, which is slow and crowded. Use your router's 5 GHz network.";
                } else if (rssi < -67) {
                    n.tone = ToolsUi.WARN;
                    n.urgent = true;
                    n.advice = "Wi-Fi signal is " + signal + (Device.tv(c) ? ". Move the router or TV closer, add a mesh point, or use an "
                            + "Ethernet cable." : ". Move closer to the router or add a mesh point.");
                } else {
                    if (Device.tv(c)) n.advice = "Wi-Fi is fine, but an Ethernet cable is still the steadiest for game streams.";
                }
            }
        } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            n.label = "Mobile data";
            n.detail = "streams use the mobile data picture size";
        } else {
            n.label = "Connected";
            n.detail = "not Wi-Fi or Ethernet";
        }
        n.description = n.label + " · " + n.detail;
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

    /** Median delay of a few heartbeat requests, ms, or -1 when it doesn't answer (no speed test). */
    static double quickDelay(String base) {
        if (base == null || !Romm.probe(base, 3000).isRomm) return -1;
        List<Double> times = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            double ms = ping(base);
            if (ms >= 0) times.add(ms);
        }
        if (times.isEmpty()) return -1;
        Collections.sort(times);
        return times.get(times.size() / 2);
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
                Thread th = new Thread(() -> {
                    for (int round = 0; System.nanoTime() < deadline && bytes.get() < 40_000_000L && round < 6; round++) {
                        for (int i = start; i < files.size() && System.nanoTime() < deadline; i += 4) {
                            bytes.addAndGet(download(base + files.get(i) + "?arcade-speedtest=" + nonce + round));
                        }
                    }
                });
                th.start();
                workers.add(th);
            }
            for (Thread th : workers) th.join(8000);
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
