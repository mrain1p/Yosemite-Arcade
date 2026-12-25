package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 2026-12-25: two devices that can't reach each other directly (two test emulators; a phone on mobile data, a strict
 * router) had no party voice at all: the server lists no relay, and the tile said "Voice can't connect". RomM's
 * netplay room (the hangout) passes small private messages between two of its members, measured at 50 a second with
 * none lost and about 10 ms of delay, so the call page now sends its microphone through it while the direct call
 * hasn't connected (call.html, call_relay.js). The coder itself is tried in node: tests/call/relay.mjs.
 */
public class VoiceGoesThroughTheHangoutWhenTheCallCant {

    private static String read(String f) throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), f).toPath()), StandardCharsets.UTF_8);
    }

    public static void testItStartsOnlyAfterAFailedStartAndOnlyTowardsADeviceThatCan() throws Exception {
        String s = read("app/assets/call.html");
        T.yes(s.contains("<script src=\"call_relay.js\"></script>"), "the coder is loaded with the page");
        T.yes(s.contains("return o.pc.connectionState !== 'connected' && !!(far[o.key] && far[o.key].relay) && ((tries[o.key] || 0) >= 1 || (o.offers || 0) >= 2);"),
                "not connected, they said they can, and the call was started again once on either side");
        T.yes(s.contains("send(o.key, { kind: 'media', mic: !!audioTrack, relay: 1 });"), "each side says it can");
        T.yes(s.contains("offer(o).then(function () { if (peers[key] === o) tell(o); });"), "said before any connection, by the one that offers");
        int answer = s.indexOf("await pc.setLocalDescription(await pc.createAnswer());");
        T.yes(s.substring(answer, answer + 220).contains("tell(o);"), "and by the one that answers");
    }

    public static void testADirectCallTakesOverAgain() throws Exception {
        String s = read("app/assets/call.html");
        int in = s.indexOf("function relayIn(");
        T.yes(s.substring(in, s.indexOf("\n}", in)).contains("if (o.pc.connectionState === 'connected' || typeof m.t !== 'number') return;"),
                "a packet is not played beside the direct call");
        T.yes(s.contains("if (cap && (!any || cap.tr !== audioTrack)) capStop();"), "nothing is recorded for it once nobody needs it");
        T.yes(s.contains("window.callEnd = function () { Object.keys(peers).forEach(hang); far = {}; capStop();"), "nor after the call");
    }

    public static void testQuietIsNotSentAndAMutedPersonIsNotPlayed() throws Exception {
        String s = read("app/assets/call.html");
        T.yes(s.contains("if (!speaking(buf)) return; // quiet: nothing sent"), "only speech goes through RomM");
        int in = s.indexOf("function relayIn(");
        String body = s.substring(in, s.indexOf("\n}", in));
        T.yes(body.indexOf("if (muted.indexOf(") < body.indexOf("s.start(at)"), "someone muted for you stays silent here too");
    }

    public static void testTheirTileSaysWhatIsTrue() throws Exception {
        String s = read("app/assets/call.html");
        T.yes(s.contains("stuck: stuck(o) && !rl, relay: rl"), "heard through the hangout is not \"can't connect\"");
        T.yes(s.contains("if (rl) { mic = o.mic === true; o.talk = Date.now() < (farOf(k).heardUntil || 0); }"), "mic as they said, talking while their packets play");
    }

    public static void testEveryPacketStandsAlone() throws Exception {
        String s = read("app/assets/call_relay.js");
        T.yes(s.contains("out[0] = st.p & 255; out[1] = (st.p >> 8) & 255; out[2] = st.i;"), "a packet starts with the coder's state: a lost one garbles nothing");
        T.yes(s.contains("if (at < now) { late++; return -1; }"), "a packet that is late is dropped, not played out of place");
        T.yes(s.contains("if (!b || b.length < 4 || b[2] > 88) return new Int16Array(0);"), "junk decodes to nothing");
    }

    public static void testThePartysPhoneCodeIsMadeOffTheMainThread() throws Exception {
        String s = read("app/java/com/yosemite/arcade/PartyActivity.java");
        int box = s.indexOf("private View phoneCodeBox(String url) {");
        String body = s.substring(box, s.indexOf("\n    }", box));
        T.yes(body.contains("else Work.SOON.execute(() -> {"), "the first code of a run is made in the background");
        T.eq(body.split("Ui\\.qr\\(", -1).length - 1, 1, "and nowhere else");
    }
}
