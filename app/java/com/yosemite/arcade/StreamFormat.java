package com.yosemite.arcade;

import org.json.JSONObject;

/**
 * H.264 or H.265 for this game, one per StreamActivity: what each connect asks the seat for (CodecChoice decides;
 * H.265 only for a game played alone, on a device and a seat that do it in hardware), the trial on a device that
 * hasn't been measured yet, the move back to H.264 in the middle of a game when someone else comes to see the picture
 * or the seat turns out to encode in software, and what the device learnt at the game's end. A guest asks for nothing:
 * the seat ignores a guest's SETTINGS. Each method says its thread.
 */
final class StreamFormat {
    private final StreamActivity a;

    StreamFormat(StreamActivity a) { this.a = a; }

    /** The encoder this connection asks for: Debug mode's codec hook, else CodecChoice's (H.265 only for a game played alone). */
    String encoder() {
        if (a.guest()) return CodecChoice.H264; // (the seat ignores a guest's SETTINGS: said as ever)
        String e = forcedEncoder();
        return e != null ? e : codec.asked();
    }

    private String forcedEncoder() {
        String e = StreamActivity.debugEncoder;
        return e != null && a.store.debug() && !StreamActivity.CODEC_AUTO.equals(e) ? e : null;
    }

    private boolean mayChooseCodec() {
        return CodecChoice.FOR_PLAYERS || (a.store.debug() && StreamActivity.CODEC_AUTO.equals(StreamActivity.debugEncoder));
    }

    /** H.264 or H.265 for this game, and what the device learns from it (CodecChoice). */
    final CodecChoice codec = new CodecChoice();
    /** The device's hardware H.265 decoder (null: none) and its H.264 decoder, read once a game before its start (work thread). */
    private volatile String hevcDecoder, avcDecoder;
    private boolean codecSaid, seatSaid; // (the event log: once a game)
    /** The SETTINGS the current connection sent (a move back to H.264 sends them again, only the encoder changed). */
    volatile String sentSettings;

    void readDecoders() {
        try {
            hevcDecoder = Decoders.hardware("video/hevc");
            avcDecoder = Decoders.pick("video/avc");
        } catch (Exception e) { DebugLog.add(a, DebugLog.ERROR, "Native stream: the decoders not read: " + e); }
    }

    private CodecChoice.Device codecFacts() { return a.store.codecFacts(hevcDecoder, avcDecoder); }

    /**
     * Nobody else sees this game's picture, as far as is known: not a guest, nobody in the room who takes the picture,
     * not the party's game, and the room has listed who is in it (a game gone back into, or a reconnect, may have guests
     * already; a fresh start has nobody until the room says so). Joining allowed alone does not count, nor phones that
     * are only controllers. Main thread (othersSeePicture).
     */
    private boolean aloneNow() {
        return !a.guest() && !a.party.othersSeePicture() && !a.partyGame && (a.freshStart || a.party.roomListed());
    }

    /** Each connect, main thread: the format it asks for (CodecChoice.connect; encoder() reads it on the reading thread). */
    void askCodec() {
        if (a.guest()) return;
        String was = codec.asked();
        if (!mayChooseCodec() && forcedEncoder() == null) { codec.stayOff(); return; }
        String now = codec.connect(System.currentTimeMillis(), aloneNow(), a.store.seatHevc(), codecFacts(), forcedEncoder() != null);
        if (!codecSaid) {
            codecSaid = true;
            if (a.store.debug() && forcedEncoder() == null) DebugLog.add(a, DebugLog.EVENT, CodecChoice.H265.equals(now)
                    ? "Native stream: H.265 for this game (" + (codec.trial() ? "this device's trial" : "played alone") + ", decoder " + hevcDecoder + ")"
                    : "Native stream: H.264 for this game (" + codec.firstWhy() + ")");
        } else if (CodecChoice.H265.equals(was) && CodecChoice.H264.equals(now)) {
            DebugLog.add(a, DebugLog.EVENT, "Native stream: H.265 -> H.264 at this connect (someone else sees the picture)");
        }
    }

    /** Each stats tick, a game of our own: the trial, and a move back to H.264 when one is due (CodecChoice.tick). */
    void codecTick() {
        if (a.guest()) return;
        String hevc = hevcDecoder;
        boolean outOfTries = hevc == null || a.video.codecNow() != CodecChoice.HEVC || Decoders.firstAttempt(hevc) >= Decoders.ATTEMPTS - 1;
        String why = codec.tick(System.currentTimeMillis(), aloneNow(), a.video.codecNow(), a.video.framesIn, a.video.decodeUsSum, a.video.decodeCount, outOfTries);
        String v = codec.takeVerdict();
        if (v != null) {
            CodecChoice.Device d = codecFacts();
            double avc = d.baseline();
            d.verdict = v;
            d.verdictFor = d.hevcDecoder;
            d.hevcMs = codec.verdictMs();
            a.store.setCodecFacts(d);
            String figure = d.hevcMs > 0 ? String.format(java.util.Locale.ROOT, "%.1f ms a frame, H.264 %.1f", d.hevcMs, avc) : "no frame decoded";
            DebugLog.add(a, DebugLog.EVENT, "Native stream: H.265 on " + d.hevcDecoder + ": " + figure
                    + (CodecChoice.BAD.equals(v) ? "; H.264 on this device from now on" : "; good, H.265 for games played alone"));
        }
        if (why != null) toH264(why);
    }

    /**
     * Back to H.264 in the middle of a game (CodecChoice said why): the same SETTINGS again with only the encoder
     * changed. The seat restarts its capture and sends a keyframe in H.264; the decoder opens again on it
     * (VideoDecoder). With no connection up, the next connect asks H.264 itself. Main thread.
     */
    private void toH264(String why) {
        DebugLog.add(a, DebugLog.EVENT, "Native stream: H.265 -> H.264 (" + why + ")");
        sendH264();
    }

    /**
     * The latest SETTINGS again with the encoder H.264, when they asked another (main thread). A connection opening
     * meanwhile (onOpen, reading thread) looks at encoder() again after its own SETTINGS, so the seat's last word is
     * the encoder asked now whichever goes first.
     */
    void sendH264() {
        SelkiesSocket s = a.link.socket();
        String last = sentSettings;
        if (a.guest() || s == null || !s.isOpen() || last == null) return;
        try {
            JSONObject o = new JSONObject(last);
            if (CodecChoice.H264.equals(o.optString("encoder"))) return;
            o.put("encoder", CodecChoice.H264);
            sentSettings = o.toString();
            s.sendText("SETTINGS," + o);
        } catch (Exception e) { DebugLog.add(a, DebugLog.ERROR, "Native stream: SETTINGS for H.264 not sent: " + e); }
    }

    /** The game's end (StreamStats.summary, once): what this device learnt, and the end line's words for the format. */
    String codecEnd() {
        String words = codec.endWords(a.video.codecNow(), a.startedAt);
        CodecChoice.Device d = codecFacts();
        String learnt = codec.end(d);
        if (learnt != null) {
            a.store.setCodecFacts(d);
            DebugLog.add(a, DebugLog.EVENT, "Native stream: " + learnt);
        }
        return words;
    }

    /**
     * Whether this server's seat encodes H.265 on its graphics card (CodecChoice.seat), kept for the next connect. A
     * payload without encoder_backends (the seat hasn't looked at its graphics card yet) changes nothing kept; until a
     * seat has said, H.264. A seat seen streaming H.265 in software stays so a while (CodecChoice.keep). This
     * connection's seat saying it has none moves a game on H.265 back at once (a kept "hw" was another seat's, or
     * from before). The reading thread.
     */
    void noteSeatHevc(JSONObject settings) {
        String seat = CodecChoice.seat(settings), was = a.store.seatHevc();
        String kept = CodecChoice.keep(was, seat, System.currentTimeMillis());
        if (!kept.equals(was)) a.store.setSeatHevc(kept);
        if (CodecChoice.NO.equals(seat)) {
            final String why = codec.noHardware(System.currentTimeMillis());
            if (why != null) a.main.post(() -> toH264(why));
        }
        if (seatSaid || !a.store.debug() || !mayChooseCodec()) return;
        seatSaid = true;
        String engine = CodecChoice.seatEngine(settings);
        DebugLog.add(a, DebugLog.EVENT, "Native stream: the seat's H.265: " + (seat.isEmpty() ? "not said (no encoder_backends yet)"
                : CodecChoice.HW.equals(seat) ? "on its graphics card (" + engine + ")" : "no hardware encoder" + (engine.isEmpty() ? "" : " offered (" + engine + ")"))
                + (kept.startsWith(CodecChoice.SW) ? "; streamed in software lately, so H.264 for now" : ""));
    }

    /**
     * stream_info, to the host when the seat's capture changes: what it streams, and on what. H.265 in software (no
     * graphics card took it) goes back to H.264 at once, and this server's seat counts as without one. The reading thread.
     */
    void noteStreamInfo(String json) {
        try {
            JSONObject info = new JSONObject(json).optJSONObject("info");
            if (info == null || a.guest()) return;
            if (a.store.debug()) DebugLog.add(a, DebugLog.EVENT, "Native stream: the seat streams " + info.optString("codec")
                    + " with " + info.optString("encoder") + (info.optBoolean("hardware") ? " (hardware)" : " (software)"));
            if (!CodecChoice.hevcInSoftware(info)) return;
            a.store.setSeatHevc(CodecChoice.softwareSeen(System.currentTimeMillis()));
            final String why = codec.software(System.currentTimeMillis());
            if (why != null) a.main.post(() -> toH264(why));
        } catch (Exception e) { DebugLog.add(a, DebugLog.EVENT, "Native stream: the seat's stream_info not read: " + e); }
    }
}
