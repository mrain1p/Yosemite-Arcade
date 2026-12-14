package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/**
 * GamePace: in Frame rate Auto the host has a 30 fps game whose copies cost bits (this server's constant-bitrate
 * encoder) streamed at 30 (`DECODE_PACE 30`). It asks only after 5 windows of that kind in a row, believes the seat only
 * once about 30 frames a second arrive, gives up for the game when the seat keeps 60, checks now and then whether the
 * game runs at 60 again, and takes the pace off whenever the host stops decoding. VideoPipe says the decoder's pace and
 * the game's as one. Why (2026-12-13): on mobile data every copy of a 30 fps game cost as much as a new picture.
 */
public final class AThirtyFpsGameIsStreamedAtThirty {

    // ---- GamePace on its own: FrameRate's window counts set by hand --------------------------------------------

    /** One second in Auto, decoding, the decoder unpaced: these windows closed and this many frames arrived. */
    private static String second(GamePace p, FrameRate r, int costly30, int sixty, int tiny, int still, int frames) {
        r.costly30Windows += costly30;
        r.sixtyWindows += sixty;
        r.tiny30Windows += tiny;
        r.stillWindows += still;
        return p.second(true, true, false, frames, r);
    }

    private static String costly(GamePace p, FrameRate r) { return second(p, r, 1, 0, 0, 0, 60); }

    /** Seconds at the seat's 30 with nothing closing (a window takes 2 s there). */
    private static String at30(GamePace p, FrameRate r) { return second(p, r, 0, 0, 0, 0, 30); }

    /** Asked, and the seat obeyed (2 s of 30 frames). */
    private static GamePace streaming(FrameRate r) {
        GamePace p = new GamePace();
        for (int i = 0; i < GamePace.ASK_WINDOWS; i++) costly(p, r);
        T.eq(30, p.wanted(), "asked for 30");
        at30(p, r);
        at30(p, r);
        T.yes(p.streaming30(), "the seat streams 30");
        return p;
    }

    /** From a still screen or the timer, a check has started (the pace off) and its 2 s have passed. */
    private static void settled(GamePace p, FrameRate r) {
        T.eq(GamePace.CHECKING, p.state, "checking");
        T.eq(0, p.wanted(), "the pace is off while it checks");
        T.eq(null, second(p, r, 5, 0, 0, 0, 60), "the first second after the lift is skipped (its window mixes both rates)");
        T.eq(null, second(p, r, 5, 0, 0, 0, 60), "and so is the second");
    }

    /** Runs the timer to its check. */
    private static String toTimer(GamePace p, FrameRate r, int seconds) {
        String why = null;
        for (int i = 0; i < seconds && why == null; i++) why = at30(p, r);
        return why;
    }

    public static void testItAsksAfterFiveCostlyWindowsInARow() {
        FrameRate r = new FrameRate();
        GamePace p = new GamePace();
        for (int i = 0; i < GamePace.ASK_WINDOWS - 1; i++) T.eq(null, costly(p, r), "window " + (i + 1));
        T.eq(null, second(p, r, 0, 1, 0, 0, 60), "a window at 60");
        for (int i = 0; i < GamePace.ASK_WINDOWS - 1; i++) T.eq(null, costly(p, r), "counted again from 0: window " + (i + 1));
        T.eq(null, second(p, r, 0, 0, 1, 0, 60), "a window of tiny copies (left out under Smooth, nothing to ask)");
        for (int i = 0; i < GamePace.ASK_WINDOWS - 1; i++) costly(p, r);
        T.eq(null, second(p, r, 0, 0, 0, 1, 60), "a still window neither counts nor starts again");
        T.eq(null, second(p, r, 0, 0, 0, 0, 60), "nor does a second with no window");
        T.eq("the game runs at 30 fps and its copies cost data", costly(p, r), "the fifth in a row");
        T.eq(30, p.wanted(), "30 asked");
        T.no(p.streaming30(), "but not streaming 30 until the frames say so");
    }

    public static void testNeverWithAutoOffTheDecoderPacedOrNotDecoding() {
        FrameRate r = new FrameRate();
        GamePace p = new GamePace();
        for (int i = 0; i < 10; i++) {
            r.costly30Windows++;
            T.eq(null, p.second(false, true, false, 60, r), "Frame rate 60");
        }
        for (int i = 0; i < 10; i++) {
            r.costly30Windows++;
            T.eq(null, p.second(true, true, true, 60, r), "the decoder's pace holds");
        }
        for (int i = 0; i < 10; i++) {
            r.costly30Windows++;
            T.eq(null, p.second(true, false, false, 60, r), "the host isn't decoding");
        }
        T.eq(0, p.wanted(), "nothing asked");
        for (int i = 0; i < GamePace.ASK_WINDOWS - 1; i++) T.eq(null, costly(p, r), "none of those counted: window " + (i + 1));
        T.yes(costly(p, r) != null, "five of its own");
    }

    public static void testTheSeatIsBelievedOnlyOnceAbout30FramesArrive() {
        FrameRate r = new FrameRate();
        GamePace p = new GamePace();
        for (int i = 0; i < GamePace.ASK_WINDOWS; i++) costly(p, r);
        T.eq(null, at30(p, r), "one second of 30");
        T.no(p.streaming30(), "isn't enough");
        T.eq(null, second(p, r, 0, 0, 0, 0, 40), "40 (neither)");
        T.no(p.streaming30(), "starts again");
        at30(p, r);
        T.eq(null, at30(p, r), "two seconds of 30");
        T.yes(p.streaming30(), "the seat streams 30");
    }

    public static void testASeatThatKeeps60IsNotAskedAgainThisGame() {
        FrameRate r = new FrameRate();
        GamePace p = new GamePace();
        for (int i = 0; i < GamePace.ASK_WINDOWS; i++) costly(p, r);
        T.eq(null, second(p, r, 0, 0, 0, 0, 60), "1 s at 60 (a round trip late)");
        T.eq(null, second(p, r, 0, 0, 0, 0, 60), "2 s");
        T.eq("the server still sends 60 after asking for 30; not asked again this game", second(p, r, 0, 0, 0, 0, 60), "3 s");
        T.eq(0, p.wanted(), "the ask is taken back");
        T.yes(p.refused(), "the seat kept 60");
        for (int i = 0; i < 20; i++) T.eq(null, costly(p, r), "never asked again");
        T.no(p.rest(), "a rest holds nothing");
        for (int i = 0; i < 20; i++) costly(p, r);
        T.eq(GamePace.DONE, p.state, "and doesn't start it over");
    }

    public static void testAFewSecondsAt60ThenAt30IsNotARefusal() {
        FrameRate r = new FrameRate();
        GamePace p = new GamePace();
        for (int i = 0; i < GamePace.ASK_WINDOWS; i++) costly(p, r);
        second(p, r, 0, 0, 0, 0, 60);
        second(p, r, 0, 0, 0, 0, 60);
        at30(p, r);
        second(p, r, 0, 0, 0, 0, 60);
        second(p, r, 0, 0, 0, 0, 60);
        T.eq(30, p.wanted(), "two seconds above 45 at a time: still asked");
    }

    public static void testAStillScreenChecksOnlyLongAfterTheAsk() {
        FrameRate r = new FrameRate();
        GamePace p = streaming(r); // (2 s since the ask)
        for (int s = 3; s < GamePace.MIN_CHECK_GAP_S; s++) T.eq(null, second(p, r, 0, 0, 0, 1, 30), s + " s: a still screen");
        T.eq("a still screen, checking the game's frame rate", second(p, r, 0, 0, 0, 1, 30), GamePace.MIN_CHECK_GAP_S + " s");
        T.eq(0, p.wanted(), "the pace comes off");
        T.eq(1, p.checks, "one check");
    }

    public static void testTheTimerChecksThenWaitsTwiceAsLongUpToItsCap() {
        FrameRate r = new FrameRate();
        GamePace p = streaming(r);
        int wait = GamePace.CHECK_FIRST_S;
        for (int round = 0; round < 4; round++) {
            String why = toTimer(p, r, 1000);
            T.eq("checking the game's frame rate after " + wait + " s", why, "check " + (round + 1));
            settled(p, r);
            T.eq(null, second(p, r, 1, 0, 0, 0, 60), "one window");
            T.eq(null, second(p, r, 0, 0, 0, 1, 60), "a still one doesn't count");
            wait = Math.min(GamePace.CHECK_MAX_S, wait * 2);
            T.eq("the game still runs at 30 fps (next check in " + wait + " s)", second(p, r, 1, 1, 0, 0, 60),
                    "two costly-30 of three in motion");
            T.eq(30, p.wanted(), "asked again");
            at30(p, r);
            at30(p, r);
        }
        T.eq(GamePace.CHECK_MAX_S, wait, "capped");
    }

    public static void testACheckThatSeesTinyCopiesLeavesThePaceOff() {
        FrameRate r = new FrameRate();
        GamePace p = streaming(r);
        toTimer(p, r, 1000);
        settled(p, r);
        T.eq("the game's copies are tiny now (left out under Smooth)", second(p, r, 0, 1, 2, 0, 60), "two windows of tiny copies");
        T.eq(GamePace.OFF, p.state, "off");
        T.eq(0, p.backTo60, "not counted as 60");
    }

    public static void testTheThirdTimeBackTo60StopsAskingThisGame() {
        FrameRate r = new FrameRate();
        GamePace p = new GamePace();
        for (int round = 1; round <= GamePace.MAX_BACK; round++) {
            for (int i = 0; i < GamePace.ASK_WINDOWS; i++) costly(p, r);
            at30(p, r);
            at30(p, r);
            toTimer(p, r, 1000);
            settled(p, r);
            T.eq(null, second(p, r, 0, 2, 0, 0, 60), "two windows at 60");
            String why = second(p, r, 0, 1, 0, 0, 60);
            T.eq(round < GamePace.MAX_BACK ? "the game runs at 60 fps again" : "the game's frame rate keeps changing; not asked again this game",
                    why, "round " + round);
            T.eq(round, p.backTo60, "counted");
        }
        T.eq(GamePace.DONE, p.state, "given up");
        T.no(p.refused(), "not because the seat kept 60");
        for (int i = 0; i < 20; i++) T.eq(null, costly(p, r), "never asked again");
    }

    public static void testARestTakesItOffAndSaysWhetherItWasHeld() {
        FrameRate r = new FrameRate();
        GamePace p = streaming(r);
        T.yes(p.rest(), "30 was held");
        T.eq(0, p.wanted(), "off");
        T.no(p.rest(), "nothing held now");
        for (int i = 0; i < GamePace.ASK_WINDOWS - 1; i++) T.eq(null, costly(p, r), "counted from 0 again: " + (i + 1));
        T.yes(costly(p, r) != null, "asked again once it decodes");
        T.eq("Frame rate set to 60", p.autoOff(), "Frame rate 60 ends the ask");
        T.eq(null, p.autoOff(), "once");
    }

    // ---- VideoPipe: the two paces said as one ----------------------------------------------------------------

    /** What the pipe told the server and logged. */
    private static final class Heard implements VideoPipe.Listener {
        final List<String> sent = new ArrayList<>();
        final List<String> notes = new ArrayList<>();
        @Override public void needKeyframe(String why) { }
        @Override public void lostFrame(int id) { }
        @Override public void onFirstFrame(int width, int height) { }
        @Override public void decodePace(int fps, String why) { sent.add(fps + (why == null ? "" : " (" + why + ")")); }
        @Override public void paceNote(String words) { notes.add(words); }
    }

    /** A paced (Smooth) host pipe with no screen behind it. */
    private static VideoPipe pipe(Heard h) {
        VideoPipe p = new VideoPipe(h, true, 0, 0);
        android.os.Handler.forget(); // (its refresh clock: there is no screen here; the test calls paceSecond itself)
        return p;
    }

    private static void frame(VideoPipe p, int bytes) {
        byte[] d = new byte[12];
        d[0] = 0x04;
        d[1] = 0x10;
        p.onFrame(d, bytes);
    }

    /** One second of a 30 fps game streamed at 60 on a constant-bitrate encoder (copies 18 KB, new pictures 30 KB). */
    private static void at60(VideoPipe p) {
        for (int i = 0; i < 60; i++) frame(p, i % 2 == 0 ? 30_000 : 18_000);
        p.paceSecond();
    }

    /** One second of it streamed at 30: every frame a new picture. */
    private static void at30(VideoPipe p) {
        for (int i = 0; i < 30; i++) frame(p, 30_000 + (i * 37 % 11) * 75);
        p.paceSecond();
    }

    /** A host pipe whose game is streamed at 30. */
    private static VideoPipe pacedGame(Heard h) {
        VideoPipe p = pipe(h);
        for (int i = 0; i < GamePace.ASK_WINDOWS; i++) at60(p);
        T.eq("[30 (the game's frame rate)]", h.sent.toString(), "30 asked after five seconds of the rhythm");
        T.eq("[the game runs at 30 fps and its copies cost data; asked the server for 30]", h.notes.toString(), "and logged");
        at30(p);
        at30(p);
        T.yes(p.gameStreaming30(), "the seat streams 30");
        T.yes(p.evenCadence(), "each frame shown two refreshes");
        T.yes(p.game30(), "still a 30 fps game (the votes hold while the seat streams 30)");
        return p;
    }

    public static void testThe30GoesOutOnce() {
        Heard h = new Heard();
        VideoPipe p = pacedGame(h);
        for (int i = 0; i < 20; i++) at30(p);
        T.eq(1, h.sent.size(), "said once");
        T.yes(p.gamePacedSeconds > 0, "counted for the end line");
    }

    public static void testANewConnectionSaysThePaceAgainZeroToo() {
        Heard h = new Heard();
        VideoPipe fresh = pipe(h);
        fresh.restatePace();
        T.eq("[0 (a new connection)]", h.sent.toString(), "never paced: 0 (a pace left from before goes)");

        Heard k = new Heard();
        VideoPipe p = pacedGame(k);
        p.restatePace();
        T.eq("30 (a new connection)", k.sent.get(k.sent.size() - 1), "the game's 30 again");
    }

    public static void testARestSendsZeroOnceAndNoAskComesUntilThePictureIsBack() {
        Heard h = new Heard();
        VideoPipe p = pacedGame(h);
        T.eq(VideoPipe.RESTED_GAME, p.restPace("stepped away"), "the game's pace was held");
        T.eq("0 (stepped away)", h.sent.get(h.sent.size() - 1), "0 goes out");
        T.no(p.gameStreaming30(), "not streaming 30");
        int n = h.sent.size();
        T.eq(0, p.restPace("the picture is hidden"), "nothing held");
        T.eq(n, h.sent.size(), "nothing more goes out");
        for (int i = 0; i < 20; i++) at60(p); // (watched while away: frames arrive, nothing is decoded)
        T.eq(n, h.sent.size(), "no ask while the picture is away");
        p.restatePace();
        T.eq("0 (a new connection)", h.sent.get(h.sent.size() - 1), "a new connection meanwhile says 0");
    }

    public static void testFrameRate60TakesItOffAndAutoAsksAgain() {
        Heard h = new Heard();
        VideoPipe p = pacedGame(h);
        p.setAutoRate(false);
        T.eq("0 (the game's frame rate)", h.sent.get(h.sent.size() - 1), "0 goes out");
        T.eq("Frame rate set to 60; asked the server for the full frame rate", h.notes.get(h.notes.size() - 1), "and is logged");
        T.no(p.evenCadence(), "nothing evened out at 60");
        int n = h.sent.size();
        for (int i = 0; i < 10; i++) at60(p);
        T.eq(n, h.sent.size(), "no ask at 60");
        p.setAutoRate(true);
        for (int i = 0; i < GamePace.ASK_WINDOWS; i++) at60(p);
        T.eq("30 (the game's frame rate)", h.sent.get(h.sent.size() - 1), "Auto again: asked after five windows");
    }

    public static void testAGuestNeverAsks() {
        Heard h = new Heard();
        VideoPipe p = pipe(h);
        p.host = false;
        for (int i = 0; i < 20; i++) at60(p);
        p.setAutoRate(false);
        T.eq(0, h.sent.size(), "a guest sets nobody's capture rate (rule 10)");
    }
}
