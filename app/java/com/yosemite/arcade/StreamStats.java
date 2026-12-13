package com.yosemite.arcade;

/**
 * The game screen's numbers, one per StreamActivity: the stats overlay each second, Debug mode's log of what arrives
 * in a start's first two minutes, and the one line in the app's event log when the game ends (how it went, for
 * checking stability from logs). It owns its counters, the server's bitrate and the start rate (openRate); the
 * picture and the sound it reads from the activity. Main thread unless said.
 */
final class StreamStats {
    private final StreamActivity a;

    // ---- the last tick's counters, and what this one worked out from them ----
    private long framesIn, framesShown, framesReleased, framesNew, bytes, at, decodeSum, decodeCount;
    private double secs = 1, mbps, decodeMs;
    private int fpsIn, fpsShown;

    // ---- for the summary ----
    private final StringBuilder summary = new StringBuilder();
    private final java.util.TreeMap<String, Integer> keyReasons = new java.util.TreeMap<>();
    private int keySent, keyHeld; // under keyReasons
    private int worstSoundMs = -1, soundSum, soundCount, queueSum, queueCount;
    /** This device gave a game its fast sound output before (Store.fastSoundSeen). */
    private boolean fastSoundSeen;

    // ---- the network: cable, Wi-Fi or mobile data, read at each connect (any thread) ----
    volatile boolean wired;
    /** A phone or tablet on mobile data (the stats say so; a TV never is). */
    volatile boolean cellular;
    /** wired/cellular were read at least once; how often they changed during this game. */
    private volatile boolean netKnown;
    private volatile int netChanges;
    /** A phone or tablet: the network the stream's connection was made on (StreamNet); null: the default (a TV). */
    private volatile android.net.Network socketNet;
    /** The stream path's round trip (a websocket ping on the game's socket): the overlay and the end line. */
    final NetDelay netDelay = new NetDelay();

    // ---- the server's side (network thread): the bitrate it steers to, the start rate, a poor connection ----
    /** The video bitrate the server steers this display to ("CC_RATE <kbps>"), for the end line: the last and the lowest. */
    private volatile int rateLast, rateLowest;
    /** The highest CC_RATE since this game's connection came onto rateKind (0: none yet), and since when (0: never). */
    private volatile int kindHighest;
    private volatile long kindSince;
    /**
     * The start rate (StartRate): what this game's first connection named as ccStartKbps (-1: not connected yet,
     * 0: nothing), and the kind of network the rate is kept for (null: a guest keeps none).
     */
    private volatile int rateOpened = -1;
    private volatile String rateKind;
    /** The server found the connection poor ("CONNECTION poor"): how many times it turned so, and whether it is now. */
    private volatile int poorTurns;
    private volatile boolean poorNow;

    // ---- Debug mode: what arrives in a start's first two minutes ----
    // Measured before anything acts on it: a game stuck on the emulator's own loading screen (Eden's "Launching...")
    // against a slow start, a quiet still title screen and a long black one. Logged, never shown or acted on.
    /** The first picture's time (0: none yet). */
    private long startLogFrom;
    /** Counters at the last tick: frames arriving, new frames, sound packets, bytes. */
    private final long[] sl = new long[4];
    /** Per tick since the last line: frames arriving (copies included), new frames, sound packets, kB. */
    private final StringBuilder[] slLine = { new StringBuilder(), new StringBuilder(), new StringBuilder(), new StringBuilder() };
    private int slTicks;
    private long slLineFrom;
    private boolean slDone;

    StreamStats(StreamActivity a, boolean fastSoundSeen) {
        this.a = a;
        this.fastSoundSeen = fastSoundSeen;
    }

    /**
     * The host's connection opens (each one; socket thread): the start rate for SETTINGS' ccStartKbps (StartRate), so
     * the picture is sharp from its first second: the rate the last game reached on this kind of network (a reconnect:
     * this game's own on it). A connection on another kind of network than the last keeps what this game reached on the
     * old kind under that kind, and opens at the rate kept for the new one. The caller has already run readNetwork.
     * kbps: the rate asked for. 0: none to name.
     */
    synchronized int openRate(int kbps) {
        long now = System.currentTimeMillis();
        String kind = StartRate.kind(wired, cellular, Library.atHome()), was = rateKind;
        boolean moved = was != null && !kind.equals(was);
        if (!kind.equals(was)) {
            if (moved) {
                int keep = StartRate.keep(kindHighest, (now - kindSince) / 1000);
                if (keep > 0) a.store.setStartRate(was, keep, now);
            }
            kindHighest = 0; kindSince = now; rateKind = kind;
        }
        int open = StartRate.open(kindHighest, a.store.startRateKbps(kind), a.store.startRateAt(kind), now, kbps);
        if (moved) DebugLog.add(a, DebugLog.EVENT, "Native stream: reconnected on " + kind + " (was " + was + "), opens at "
                + (open > 0 ? open + " kbps" : "the seat's own rate"));
        if (rateOpened < 0) rateOpened = open;
        return open;
    }

    /** "CC_RATE <kbps>" (network thread): the seat's congestion control moved the bitrate. Only remembered for the log. */
    void rate(String kbps) {
        int k;
        try { k = Math.round(Float.parseFloat(kbps.trim())); } catch (Exception e) { return; }
        if (k <= 0) return;
        rateLast = k;
        if (rateLowest == 0 || k < rateLowest) rateLowest = k;
        if (k > kindHighest) kindHighest = k;
    }

    /** "CONNECTION ok|poor" (network thread): the web client shows it as a mark over the picture; we log it. */
    void path(String state) {
        boolean poor = "poor".equals(state);
        if (poor == poorNow) return;
        poorNow = poor;
        if (poor) poorTurns++;
        DebugLog.add(a, DebugLog.NETWORK, poor ? "Native stream: the server finds the connection poor"
                : "Native stream: the server finds the connection ok again");
    }

    /** A keyframe was asked for, and why (any thread). */
    void keyframeAsked(String reason) {
        synchronized (keyReasons) { Integer n = keyReasons.get(reason); keyReasons.put(reason, n == null ? 1 : n + 1); }
    }

    /** That ask went out as REQUEST_KEYFRAME (any thread). */
    void keyframeSent() { synchronized (keyReasons) { keySent++; } }

    /** That ask was held back: one went out too recently (KeyAsk; any thread). */
    void keyframeHeld() { synchronized (keyReasons) { keyHeld++; } }

    /** The reasons and their counts as text, read under the lock they are written under (the summary: any thread). */
    private String keyReasonsNow() {
        synchronized (keyReasons) { return keyReasons.toString(); }
    }

    /** "(S asked here, H held back)" for the end line, read under the same lock. */
    private String keyAsksNow() {
        synchronized (keyReasons) { return "(" + keySent + " asked here, " + keyHeld + " held back)"; }
    }

    /** The picture came (each connection): the start log counts from this screen's first one, not a reconnect's. */
    void firstPicture(long at) {
        if (startLogFrom != 0) return;
        startLogFrom = at;
        VideoPipe video = a.video;
        sl[0] = video.framesIn; sl[1] = video.framesNew(); sl[2] = a.audio.packetsIn; sl[3] = video.bytesIn;
    }

    /**
     * The stats tick's first step: this second's frames. Returns the frames shown per second (Android's "rendered"
     * reports, else the frames handed to the screen).
     */
    int frames(long now) {
        VideoPipe video = a.video;
        long in = video.framesIn, shown = video.framesShown, released = video.framesReleased, b = video.bytesIn;
        long dSum = video.decodeUsSum, dCount = video.decodeCount;
        secs = at == 0 ? 1 : (now - at) / 1000.0;
        fpsIn = (int) Math.round((in - framesIn) / secs);
        fpsShown = (int) Math.round((shown - framesShown) / secs);
        // Android's "rendered" reports can stop coming on some TVs while the picture plays fine:
        // then count the frames handed to the screen instead
        int fpsReleased = (int) Math.round((released - framesReleased) / secs);
        if (fpsShown == 0 && fpsReleased > 0) fpsShown = fpsReleased;
        framesReleased = released;
        mbps = (b - bytes) * 8 / secs / 1e6;
        decodeMs = dCount > decodeCount ? (dSum - decodeSum) / 1000.0 / (dCount - decodeCount) : 0;
        framesIn = in; framesShown = shown; bytes = b; decodeSum = dSum; decodeCount = dCount; at = now;
        return fpsShown;
    }

    /** How far the sound is behind the picture this second (ms, -1 not known), counted for the summary while it plays. */
    void sound(int sound, boolean playing) {
        if (sound < 0 || !playing) return;
        AudioEngine audio = a.audio;
        soundSum += sound; soundCount++; worstSoundMs = Math.max(worstSoundMs, sound);
        int q = audio.queueMs(); // our own queue's part of that delay (the rest is the device's output)
        if (q >= 0 && audio.flowing) { queueSum += q; queueCount++; } // (a silent game's queue is empty)
        if (audio.fast() && !fastSoundSeen) { fastSoundSeen = true; a.store.setFastSoundSeen(); }
    }

    /** The overlay's numbers for this second, when it shows any. */
    void overlay(int sound) {
        long fresh = a.video.framesNew();
        int gameFps = (int) Math.round((fresh - framesNew) / secs);
        framesNew = fresh;
        if (a.statsView.level() > 0) show(fpsShown, fpsIn, gameFps, mbps, decodeMs, sound);
    }

    /** Each stats tick (about a second) up to 120 s after the first picture; one line every 5 ticks. */
    void startLog(long now) {
        if (startLogFrom == 0 || slDone || !a.store.debug()) return;
        long s = (now - startLogFrom) / 1000;
        if (s > 120) { slDone = true; startLogLine(s); return; }
        long[] c = { a.video.framesIn, a.video.framesNew(), a.audio.packetsIn, a.video.bytesIn };
        if (slTicks == 0) slLineFrom = s;
        for (int i = 0; i < 4; i++) {
            long d = c[i] - sl[i];
            slLine[i].append(' ').append(i == 3 ? d / 1000 : d);
            sl[i] = c[i];
        }
        if (++slTicks >= 5) startLogLine(s);
    }

    private void startLogLine(long s) {
        if (slTicks == 0) return;
        DebugLog.add(a, DebugLog.EVENT, "Native stream: start " + slLineFrom + "-" + s + " s after the first picture, each second:"
                + " frames in" + slLine[0] + " · new" + slLine[1] + " · sound packets" + slLine[2] + " · kB" + slLine[3]);
        for (StringBuilder b : slLine) b.setLength(0);
        slTicks = 0;
    }

    /**
     * Each connect (StreamActivity.connect): the network the connection goes over, which the stats and the start rate
     * read from then on, not whatever is the default (a phone's default can move to mobile data while its stream stays
     * on the Wi-Fi). null: the default (a TV).
     */
    void network(android.net.Network n) { socketNet = n; }

    /**
     * Cable, Wi-Fi or mobile data now, of the network the connection is on: each connect (StreamActivity.onOpen). The
     * stats name it; the start rate is kept per kind. Any thread.
     */
    synchronized void readNetwork() {
        android.net.Network on = socketNet;
        NetState n = on != null ? NetState.on(a, on) : NetState.now(a);
        if (n.failed || !n.connected) return; // between two networks: the last reading stands
        boolean w = n.wired, c = Device.touch(a) && n.cellular;
        if (netKnown && (w != wired || c != cellular)) {
            netChanges++;
            DebugLog.add(a, DebugLog.EVENT, "Native stream: the network is " + netWord(w, c) + " now (was " + netWord(wired, cellular) + ")");
        }
        wired = w; cellular = c; netKnown = true;
    }

    /** The network in words, for the event log. */
    static String netWord(boolean wired, boolean cellular) { return wired ? "Ethernet" : cellular ? "mobile data" : "Wi-Fi"; }

    /** The overlay's numbers in words (board "Stream · Stats overlay"). */
    private void show(int fpsShown, int fpsIn, int gameFps, double mbps, double dec, int sound) {
        VideoPipe video = a.video;
        AudioEngine audio = a.audio;
        boolean thirty = video.game30();
        boolean evenCadence = video.evenCadence();
        double ratio = StatsVerdict.frameRatio(fpsShown, evenCadence ? gameFps : fpsIn);
        long gaps = audio.lastGaps25;
        int netQ = StatsVerdict.netQuality(ratio, gaps), soundQ = StatsVerdict.soundQuality(sound);
        String sd = sound < 0 ? "?" : sound + " ms";
        // sound behind = our queue + the device's own output; when the device's part is most of it, say so
        int queue = audio.queueMs(), device = sound >= 0 && queue >= 0 ? sound - queue : -1;
        String soundSub = audio.underruns() + " dropouts · queue " + queue + " ms (target "
                + audio.targetMs() + ") · " + audio.output;
        if (soundQ > 0 && device > sound / 2) {
            soundSub = (fastSoundLost(device) ? SetupTips.fastSoundLost(a, device)
                    : Device.tv(a) ? "The TV adds " + device + " ms: try its Game mode or stereo sound"
                    : Device.hereCap(a) + " adds " + device + " ms of its own (Bluetooth sound adds most)")
                    + " · queue " + queue + " ms";
        }
        String shown = evenCadence ? fpsShown + " game frames/s, each shown twice" : fpsShown + " of " + fpsIn + " fps on screen";
        if (!netKnown) readNetwork(); // (each connect reads it again)
        int d = netDelay.recentMedian(), lo = netDelay.recentLow(), hi = netDelay.recentHigh(); // (-1: not measured yet)
        String[][] rows = {
                { shown, String.format(java.util.Locale.ROOT, "Decode %.1f ms · %s · %d dropped · %d keyframes",
                        dec, a.pacedNow ? "smooth pacing" : "lowest delay, " + video.framesHeld + " held", video.framesDropped,
                        video.keyframes) },
                { gameFps < 5 ? "Still picture (menu or pause)" : thirty ? "Game runs at 30 fps" : "Game runs at " + Math.min(gameFps, 60) + " fps",
                        "Frame rate " + (video.autoRate ? "Auto" : "60") + (video.gameStreaming30()
                                ? (evenCadence ? ": stream at 30, each frame shown twice, evenly" : ": stream at 30, the game's own rate")
                                : evenCadence ? ": each frame shown twice, evenly"
                                : thirty ? ": stream at 60, each game frame sent twice"
                                : fpsIn >= 24 && fpsIn <= 36 && gameFps >= 24 ? ": the server streams 30" // (a guest of a game at 30)
                                : ": stream at 60") },
                { sd + " behind the picture", soundSub },
                { String.format(java.util.Locale.ROOT, "%.1f Mbps · %s", mbps, wired ? "Ethernet" : cellular ? "Mobile data" : "Wi-Fi")
                        + (d >= 0 ? " · delay " + d + " ms" : ""),
                        (d < 0 ? "" : hi > lo ? "To your server and back, lately " + lo + " to " + hi + " ms · " : "To your server and back · ")
                                + (a.wentDirect() ? "Straight to your server (home route)" : "Through your server's web address")
                                + (wired || cellular || !Device.tv(a) ? "" : " · Ethernet is steadier") }, // (Ethernet: a TV's word)
        };
        // held upright on a phone the one-line pill has no room for both: the delay takes the Mbps' place
        boolean upright = Device.touch(a) && Device.formFor(Look.designWidth(a)) == Device.NARROW;
        String simple = (evenCadence ? "30 fps" : fpsShown + " fps") + "  ·  sound " + sd
                + (d >= 0 && upright ? "" : String.format(java.util.Locale.ROOT, "  ·  %.1f Mbps", mbps))
                + (d >= 0 ? "  ·  delay " + d + " ms" : "");
        a.statsView.show(netQ, soundQ, simple, rows);
    }

    /**
     * This device has a fast sound output and this game didn't get it: sound runs far behind the picture until the
     * device is restarted (AudioEngine). deviceMs: what the output adds by itself.
     */
    private boolean fastSoundLost(int deviceMs) {
        return fastSoundSeen && a.audio.slow() && AudioEngine.late(deviceMs);
    }

    /** One line in the app's event log per session: how it went (once, however the game ends). */
    void summary(String how) {
        if (a.startedAt == 0 || summary.length() > 0) return;
        VideoPipe video = a.video;
        AudioEngine audio = a.audio;
        long secs = (System.currentTimeMillis() - a.startedAt) / 1000;
        String g = video.gamePacedSeconds == 0 ? "" : "streamed at 30 for " + video.gamePacedSeconds + " s, "
                + video.gamePaceChecks + " checks, " + video.gamePaceBackTo60 + " back to 60, " + video.twiceAt30() + " caught twice";
        if (video.gamePaceRefused) g += (g.isEmpty() ? "" : ", ") + "the server kept 60";
        summary.append("Native stream ended (").append(how).append(", was ").append(a.game.before().word()).append(") after ").append(secs).append(" s: ")
                .append(video.framesReleased).append("/").append(video.framesIn).append(" frames to the screen (")
                .append(video.framesShown).append(" reported shown), ")
                .append(video.framesDropped).append(" dropped, ")
                .append(video.game30() ? "game 30 fps (" + video.repeatsSkipped + " copies left out" + (g.isEmpty() ? "" : ", " + g) + "), "
                        : g.isEmpty() ? "" : g + ", ").append(video.framesLost).append(" lost (").append(video.gateDrops).append(" let go behind), ").append(video.olderRefs).append(" on older frames, ").append(video.keyframes).append(" keyframes ").append(keyAsksNow()).append(", ")
                .append(video.flushes).append(" caught up at a keyframe, ").append(video.inputWaits).append(" waited for the decoder (it holds ")
                .append(video.decoderHolds()).append("), ")
                .append(video.pacedSeconds == 0 ? "never paced" : "paced " + video.pacedSeconds + " s (lowest " + video.lowestPace + " fps)")
                .append(rateLast == 0 ? ", no bitrate from the server" : ", server bitrate last " + rateLast + " kbps (lowest " + rateLowest
                        + (rateOpened > 0 ? ", opened at " + rateOpened : "") + ")")
                .append(", picture ").append(secs > 0 ? video.bytesIn * 8 / 1000 / secs : 0).append(" kbps avg")
                .append(poorTurns == 0 ? "" : ", connection poor " + poorTurns + "x").append(netDelay.summary()).append(", decode avg ")
                .append(video.decodeCount == 0 ? 0 : video.decodeUsSum / video.decodeCount / 1000).append(" ms; sound ")
                .append(soundCount == 0 ? "?" : (soundSum / soundCount) + " ms avg, " + worstSoundMs + " ms worst")
                .append(", ").append(audio.underruns()).append(" underruns")
                .append(audio.trackDropped() > 0 ? " (" + audio.trackDropped() / 48 + " ms left out to keep the delay), " : ", ")
                .append(audio.gaps25Total)
                .append(" sound gaps >25 ms (max ").append(audio.gapMaxTotal).append(" ms), ").append(audio.quietGates)
                .append(" quiet gates, sound queue ").append(queueCount == 0 ? "?" : (queueSum / queueCount) + " ms avg")
                .append(" over ").append(queueCount).append(" s of sound (target ").append(audio.targetMs()).append(" ms); keyframe reasons ")
                .append(keyReasonsNow()).append("; ").append(audio.output)
                .append("; decoder ").append(video.decoderName());
        String queue = video.queueSummary();
        if (!queue.isEmpty()) summary.append("; ").append(queue);
        if (a.touchPad != null) {
            String d = a.touchPad.delaySummary();
            if (!d.isEmpty()) summary.append("; ").append(d);
        }
        long away = a.stepAway.ms();
        if (away > 0) summary.append("; away ").append(away / 1000).append(" s (not in the counts)");
        summary.append("; network ").append(netWord(wired, cellular)).append(netChanges > 0 ? " (changed " + netChanges + "x)" : "");
        DebugLog.add(a, DebugLog.EVENT, summary.toString());
        // the next game on this kind of network opens where this one got to on it (the kind of the last connection:
        // the network that carried these rates; each earlier kind was kept when the game left it)
        synchronized (this) {
            String kind = rateKind;
            int keep = StartRate.keep(kindHighest, kindSince == 0 ? 0 : (System.currentTimeMillis() - kindSince) / 1000);
            if (keep > 0 && kind != null) a.store.setStartRate(kind, keep, System.currentTimeMillis());
        }
        // (time away stops and restarts the sound: its gaps say nothing about the Wi-Fi or the sound settings)
        if (away == 0) SetupTips.afterStream(a, secs, audio.outputMs, audio.underruns(), video.framesIn, video.framesDropped,
                fastSoundLost(audio.deviceMs()) ? audio.deviceMs() : 0);
    }
}
