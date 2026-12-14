package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * H.265 for a game played alone (plain Java): which format a game asks the seat for, and what this device learns from
 * the games it plays. No setting and nothing for the server owner to set up.
 *
 * Why: H.265 gives a better picture at the same bitrate (on the Streamer, the same game took 2262 kbps against H.264's
 * 3897 at the same smoothness), but the Fire TV's decoder takes about 20 ms a frame for it against 6 for H.264, and the
 * one encoder is shared by everyone in the game: a guest's device or a browser would have to decode it too. So H.265
 * only when (a) the seat encodes it on its graphics card (server_settings' encoder_backends), (b) this device was
 * measured to decode it well, and (c) nobody else sees the picture. Otherwise H.264, exactly as before.
 *
 * (b) is learnt, per decoder name (a firmware update that brings another decoder learns again): first a game of
 * H.264 of at least a minute gives the device's H.264 decode time (a running average); the next game that may is the
 * H.265 trial: from its first H.265 frame, 3 s skipped, then the average decode time over 20 s. Over max(H.264 x 1.5,
 * H.264 + 4 ms) is too slow: back to H.264 at once, and never again on this device; else good. A good verdict is
 * checked again at the end of each later H.265 game. A trial cut short decides nothing.
 *
 * In a game it only ever moves from H.265 to H.264 (someone else sees the picture, the trial says too slow, the seat
 * says it encodes H.265 in software): H.265 is asked only at a connect, and never again in the game once left.
 * One per game screen (StreamActivity.codec): main thread, except stream_info (the reading thread) and the game's end
 * (wherever it ends); hence synchronized.
 */
final class CodecChoice {

    /**
     * Off for players: every game asks H.264 (Michael, 2026-12-14: "leave it off unless you find something really
     * juicy payoff"). Measured that night on this code: the Fire TV Stick 4K fails the trial (18.5 ms a frame against
     * 7.7) and goes back by itself; the Google TV Streamer passes (4.8 against 5.4) and gains nothing a player sees
     * at home (press to picture 113 ms against 112, 1.8 Mbps against 2.0 on Mario Kart 64). What could still pay is
     * a heavy game at a mobile-data rate, not measured. Debug mode's `--es codec auto` lets a game choose as written
     * above (StreamActivity.mayChooseCodec); nothing else reads the facts a device learnt.
     */
    static final boolean FOR_PLAYERS = false;

    static final String H264 = "h264enc", H265 = "h265enc";
    /** The header's codec numbers (Decoders.mimeOf). */
    static final int AVC = 1, HEVC = 5;
    /** The seat: encodes H.265 on its graphics card, or not; "" not known yet. */
    static final String HW = "hw", NO = "no";
    /**
     * The seat named a graphics card for H.265 but streamed it in software (stream_info), kept as "sw@" and the time
     * (ms): its server_settings goes on naming the card (encoder_backends is what it found at its own start), so
     * that HW is not believed over it for SW_KEEP_MS.
     */
    static final String SW = "sw@";
    static final long SW_KEEP_MS = 24 * 3600_000L;
    /** This device's H.265 verdict; "" none yet. */
    static final String GOOD = "good", BAD = "bad";

    /** The trial: skipped after the first H.265 frame, then measured at least this long and this many frames. */
    static final long TRIAL_SKIP_MS = 3_000, TRIAL_MS = 20_000;
    static final long TRIAL_FRAMES = 300;
    /** A game of H.264 this long or longer adds to the device's H.264 decode time. */
    static final int BASELINE_S = 60;
    /** A game of H.265 this long or longer checks a good verdict again. */
    static final int RECHECK_S = 20;
    /** Frames come and none is decoded this many seconds in a row: H.265 doesn't work here. */
    static final int STUCK_S = 5;
    /** Two moves of the format at least this far apart. */
    static final long SWITCH_GAP_MS = 10_000;
    /**
     * Someone else seems to see the picture this long before the game leaves H.265: a phone that joins the room is
     * listed a moment before it says it is only a controller (RoomLink.seatGuests waits 1500 ms for the same).
     */
    static final long NOT_ALONE_MS = 2_000;
    /** The H.264 average follows the last few games, not all of them. */
    static final int BASELINE_GAMES = 5;

    // ---- what the seat says -----------------------------------------------------------------------------------------

    /**
     * server_settings' settings object: HW when it offers h265enc (encoder.allowed) and names a hardware engine for it
     * (encoder_backends.value.h265.hardware, "nvenc" or "vaapi"), NO when it says otherwise, "" when it doesn't say:
     * no encoder_backends before the seat has looked at its graphics card (stream server source settings/mod.rs,
     * encoder_backends).
     */
    static String seat(JSONObject settings) {
        if (settings == null) return "";
        JSONObject b = settings.optJSONObject("encoder_backends");
        JSONObject all = b == null ? null : b.optJSONObject("value");
        if (all == null) return "";
        JSONObject enc = settings.optJSONObject("encoder");
        JSONArray allowed = enc == null ? null : enc.optJSONArray("allowed");
        boolean offered = false;
        if (allowed != null) for (int i = 0; i < allowed.length(); i++) if (H265.equals(allowed.optString(i))) offered = true;
        JSONObject h = all.optJSONObject("h265");
        String engine = h == null || h.isNull("hardware") ? "" : h.optString("hardware", "");
        return offered && !engine.isEmpty() ? HW : NO;
    }

    /**
     * What is kept for the seat after a server_settings said `said` (seat()): its word, except that a seat seen
     * streaming H.265 in software (SW, stream_info) stays so for SW_KEEP_MS against a server_settings that names the
     * card again. Nothing said keeps what was kept.
     */
    static String keep(String kept, String said, long now) {
        if (said == null || said.isEmpty()) return kept == null ? "" : kept;
        if (HW.equals(said) && kept != null && kept.startsWith(SW)) {
            long at;
            try { at = Long.parseLong(kept.substring(SW.length())); } catch (NumberFormatException e) { at = 0; }
            if (now - at >= 0 && now - at < SW_KEEP_MS) return kept;
        }
        return said;
    }

    /** What stream_info's H.265 in software is kept as (keep). */
    static String softwareSeen(long now) { return SW + now; }

    /** The hardware engine the seat names for H.265 ("nvenc"), "" none (the event log's words). */
    static String seatEngine(JSONObject settings) {
        JSONObject b = settings == null ? null : settings.optJSONObject("encoder_backends");
        JSONObject all = b == null ? null : b.optJSONObject("value");
        JSONObject h = all == null ? null : all.optJSONObject("h265");
        return h == null || h.isNull("hardware") ? "" : h.optString("hardware", "");
    }

    /**
     * stream_info's info object (sent to the host when the seat's capture changes): the seat streams H.265 in software
     * (x265 or kvazaar: slow, and a keyframe for every lost frame).
     */
    static boolean hevcInSoftware(JSONObject info) {
        return info != null && "h265".equals(info.optString("codec")) && info.has("hardware") && !info.optBoolean("hardware", true);
    }

    /** The header's codec number in words, null for none. */
    static String words(int codecId) {
        switch (codecId) {
            case AVC: return "H.264";
            case 2: return "VP8";
            case 3: return "VP9";
            case 4: return "AV1";
            case HEVC: return "H.265";
            default: return null;
        }
    }

    // ---- what this device knows -------------------------------------------------------------------------------------

    /** This device's facts, as Store keeps them, and the decoders it picks now. */
    static final class Device {
        /** The hardware H.265 decoder Decoders.pick gives now (null: none, or only a software one). */
        String hevcDecoder;
        /** The decoder H.264 gets now. */
        String avcDecoder;
        /** The kept verdict and the decoder it was for, and its trial's figure. */
        String verdict = "", verdictFor = "";
        double hevcMs;
        /** The kept H.264 decode time, the decoder it was for, and the games in it. */
        double avcMs;
        String avcFor = "";
        int avcGames;

        /** The verdict for the decoder picked now ("" when the kept one was another decoder's). */
        String verdict() { return hevcDecoder != null && hevcDecoder.equals(verdictFor) ? verdict : ""; }

        /** The H.264 decode time for the decoder picked now, -1 not known. */
        double baseline() { return avcDecoder != null && avcDecoder.equals(avcFor) && avcGames > 0 ? avcMs : -1; }
    }

    /** H.265 slower than this is too slow whatever H.264 takes: three quarters of a 60 fps frame. */
    static final double HEVC_MAX_MS = 12;

    /**
     * H.265 decodes too slowly here: over H.264's time by half, and by 4 ms at least; or over HEVC_MAX_MS whatever
     * H.264 takes (measured 2026-12-13 on the phone emulator: 44 ms passed against an H.264 time of 30 ms learnt
     * in a game that stalled, and no device keeps 60 fps at that).
     */
    static boolean tooSlow(double hevcMs, double avcMs) {
        return hevcMs > Math.max(avcMs * 1.5, avcMs + 4) || hevcMs > HEVC_MAX_MS;
    }

    /** Why a game asks for H.264, or null: it may ask for H.265 (a trial when the device has no verdict yet). */
    static String notHevc(boolean alone, String seat, Device d) {
        if (d.hevcDecoder == null) return "no hardware H.265 decoder here";
        if (!HW.equals(seat)) return seat == null || seat.isEmpty() ? "the seat's encoders not known yet"
                : seat.startsWith(SW) ? "the seat streamed H.265 in software lately" : "the seat has no hardware H.265 encoder";
        if (!alone) return "others may see the picture";
        if (BAD.equals(d.verdict())) return "H.265 decodes too slowly here";
        if (d.baseline() < 0) return "this game measures H.264's decode time here first";
        return null;
    }

    // ---- this game ---------------------------------------------------------------------------------------------------

    private boolean decided, forced;
    private boolean hevcGame; // the game's first connect asked for H.265
    private boolean trial;    // ...as this device's trial
    private boolean recheck;  // ...with a good verdict, checked again at its end
    private double baselineAtTrial; // the H.264 time the trial is judged against (at the first connect)
    private boolean left;     // ...and it went back to H.264
    private String firstWhy;  // why the first connect asked for H.264 (null: it asked H.265)
    private long leftAt, lastSwitchAt;
    private String leftWhy;
    private String pendingWhy; // a move back that waits out SWITCH_GAP_MS
    private volatile String asked = H264;

    /** The trial: when H.265 frames first came, and the counts the window starts from (-1: not started). */
    private long hevcSeenAt, windowAt = -1, windowUs, windowCount;
    private String verdictNew;
    private double verdictMs;

    /** Decode time and seconds of each format this game (from the per-second counts). */
    private long lastUs = -1, lastCount, lastIn;
    private int lastCodec; // the format open at the tick before (a second the format changed in counts to neither)
    private long notAloneSince = -1; // when someone else began to seem to see the picture (-1: alone)
    private int stuck; // seconds in a row frames came and none was decoded
    private long avcUs, avcCount, hevcUs, hevcCount;
    private int avcSeconds, hevcSeconds;

    /**
     * Each connect (main thread): the encoder it asks. The game's first decides H.264 or H.265; a reconnect keeps
     * that, unless H.265 was left or the game is no longer alone. forced: Debug mode's codec hook names the encoder
     * (this game neither switches nor teaches anything).
     */
    synchronized String connect(long now, boolean alone, String seat, Device d, boolean forced) {
        if (!decided) {
            decided = true;
            this.forced = forced;
            firstWhy = forced ? "Debug mode's codec" : notHevc(alone, seat, d);
            hevcGame = firstWhy == null;
            trial = hevcGame && d.verdict().isEmpty();
            recheck = hevcGame && GOOD.equals(d.verdict());
            baselineAtTrial = d.baseline();
        } else if (hevcGame && !left && !alone) {
            leave(now, "someone else sees the picture");
        }
        asked = hevcGame && !left ? H265 : H264;
        return asked;
    }

    /** A connect of a game that may not choose (FOR_PLAYERS): H.264, and the device learns nothing from it. */
    synchronized String stayOff() {
        if (!decided) { decided = true; forced = true; firstWhy = "H.265 is off for players"; }
        asked = H264;
        return asked;
    }

    /** What the latest connect asked, or the move back since (any thread). */
    String asked() { return asked; }

    /** Why the first connect asked H.264 (null: it asked H.265). */
    synchronized String firstWhy() { return firstWhy; }

    synchronized boolean trial() { return trial; }

    /**
     * Each stats tick (main thread): counts this second's decode time to the format the decoder has open, runs the
     * trial, and says whether to go back to H.264 now (the reason) or not (null). alone: as at connect; framesIn,
     * decodeUs, decodeCount: VideoStats' counts. outOfTries: the H.265 decoder never opened in this game, or has
     * been opened every way there is (Decoders.ATTEMPTS) and still broke.
     */
    synchronized String tick(long now, boolean alone, int codecNow, long framesIn, long decodeUs, long decodeCount, boolean outOfTries) {
        boolean decoded = lastUs >= 0 && decodeCount > lastCount, came = lastUs >= 0 && framesIn > lastIn;
        // the second the format changed in holds frames of both: counted to neither (H.264's time is H.264's alone)
        if (decoded && codecNow == lastCodec) {
            long us = decodeUs - lastUs, n = decodeCount - lastCount;
            if (codecNow == AVC) { avcUs += us; avcCount += n; avcSeconds++; }
            else if (codecNow == HEVC) { hevcUs += us; hevcCount += n; hevcSeconds++; }
        }
        lastUs = decodeUs; lastCount = decodeCount; lastIn = framesIn; lastCodec = codecNow;
        if (!onHevc()) return null;
        if (alone) notAloneSince = -1;
        else if (notAloneSince < 0) notAloneSince = now;
        if (pendingWhy == null && notAloneSince >= 0 && now - notAloneSince >= NOT_ALONE_MS) pendingWhy = "someone else sees the picture";
        // frames come and none is decoded: the H.265 decoder won't open or broke (a frozen picture otherwise). In the
        // trial, one that never decoded a frame of H.265 here with no way left to open it is this device's verdict
        // too; anywhere else, or with ways left (they wait on keyframes), it only ends H.265 for this game
        stuck = came && !decoded ? stuck + 1 : 0;
        if (pendingWhy == null && stuck >= STUCK_S) {
            pendingWhy = "no H.265 frame decoded in " + STUCK_S + " s";
            if (trial && hevcCount == 0 && outOfTries) { verdictNew = BAD; verdictMs = 0; }
        }
        if (pendingWhy == null && trial && codecNow == HEVC) {
            if (hevcSeenAt == 0) hevcSeenAt = now;
            if (windowAt < 0 && now - hevcSeenAt >= TRIAL_SKIP_MS) { windowAt = now; windowUs = decodeUs; windowCount = decodeCount; }
            if (windowAt >= 0 && now - windowAt >= TRIAL_MS && decodeCount - windowCount >= TRIAL_FRAMES) {
                double ms = (decodeUs - windowUs) / 1000.0 / (decodeCount - windowCount);
                trial = false;
                verdictMs = ms;
                verdictNew = tooSlow(ms, baselineAtTrial) ? BAD : GOOD;
                if (BAD.equals(verdictNew)) pendingWhy = String.format(Locale.ROOT, "H.265 decodes in %.1f ms here, H.264 in %.1f", ms, baselineAtTrial);
            }
        }
        if (pendingWhy == null) return null;
        if (lastSwitchAt != 0 && now - lastSwitchAt < SWITCH_GAP_MS) return null; // (it goes at a later tick)
        String why = pendingWhy;
        leave(now, why);
        return why;
    }

    /**
     * The seat said it encodes H.265 in software (stream_info), from any thread: back to H.264 now (the reason
     * returned), or at a later tick when a move was made less than SWITCH_GAP_MS ago (null; null too when this game
     * is not on H.265).
     */
    synchronized String software(long now) { return seatMoves(now, "the seat encodes H.265 in software"); }

    /** This connection's server_settings say the seat has no hardware H.265 encoder (a kept HW was another's): as software. */
    synchronized String noHardware(long now) { return seatMoves(now, "the seat has no hardware H.265 encoder"); }

    private String seatMoves(long now, String why) {
        if (!onHevc()) return null;
        trial = false; // (no figure of a software encoder's stream says anything about this device)
        if (lastSwitchAt != 0 && now - lastSwitchAt < SWITCH_GAP_MS) { pendingWhy = why; return null; }
        leave(now, why);
        return why;
    }

    /** The trial's verdict, once (null: none new). */
    synchronized String takeVerdict() { String v = verdictNew; verdictNew = null; return v; }

    synchronized double verdictMs() { return verdictMs; }

    private boolean onHevc() { return hevcGame && !left; }

    private void leave(long now, String why) {
        left = true;
        trial = false; // a trial cut short decides nothing
        leftAt = now;
        lastSwitchAt = now;
        leftWhy = why;
        pendingWhy = null;
        asked = H264;
    }

    /**
     * The game ended (once): what this device learns, into d. A game of H.264 of a minute or more adds to the H.264
     * time; a good verdict is checked against a later H.265 game's time. Returns what changed in words (the event
     * log), null when nothing did.
     */
    synchronized String end(Device d) {
        if (forced || !decided) return null;
        StringBuilder said = new StringBuilder();
        if (avcSeconds >= BASELINE_S && avcCount > 0 && d.avcDecoder != null) {
            double ms = avcUs / 1000.0 / avcCount;
            if (!d.avcDecoder.equals(d.avcFor)) { d.avcFor = d.avcDecoder; d.avcGames = 0; d.avcMs = 0; }
            int n = Math.min(d.avcGames, BASELINE_GAMES - 1);
            d.avcMs = (d.avcMs * n + ms) / (n + 1);
            d.avcGames++;
            said.append(String.format(Locale.ROOT, "H.264 decodes in %.1f ms here (this game %.1f)", d.avcMs, ms));
        }
        if (recheck && GOOD.equals(d.verdict()) && hevcSeconds >= RECHECK_S && hevcCount > 0 && d.baseline() >= 0) {
            double ms = hevcUs / 1000.0 / hevcCount;
            if (tooSlow(ms, d.baseline())) {
                d.verdict = BAD;
                d.hevcMs = ms;
                if (said.length() > 0) said.append("; ");
                said.append(String.format(Locale.ROOT, "H.265 decoded in %.1f ms this game, too slow against H.264's %.1f: H.264 from now on", ms, d.baseline()));
            }
        }
        return said.length() == 0 ? null : said.toString();
    }

    /** The end line's words after the decoder's name: " (H.265)", and ", H.265 -> H.264 at N s (why)" when it moved. */
    synchronized String endWords(int codecNow, long startedAt) {
        String w = words(codecNow);
        String s = w == null ? "" : " (" + w + ")";
        if (left) s += ", H.265 -> H.264 at " + Math.max(0, (leftAt - startedAt) / 1000) + " s (" + leftWhy + ")";
        return s;
    }
}
