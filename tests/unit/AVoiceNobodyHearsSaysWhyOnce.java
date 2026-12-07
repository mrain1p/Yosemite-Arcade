package com.yosemite.arcade;

/**
 * 2026-12-07: Michael's voice from his phone never reached the emulator's game, and neither device's event log said
 * why. Every place a voice stops now says so in the log, once (never once a frame): why a friend's voice isn't played
 * (RoomMedia.unheard), and what keeps your own mic from being heard (MicWatch).
 */
public final class AVoiceNobodyHearsSaysWhyOnce {

    public static void testWhyAFriendIsNotPlayed() {
        RoomMedia.Person far = new RoomMedia.Person("Sam", false), near = new RoomMedia.Person("Sam", true);
        int both = RoomMedia.VOICES | RoomMedia.CAMERAS;
        T.eq(null, RoomMedia.unheard(both, far), "played");
        T.eq("People is set to Cameras", RoomMedia.unheard(RoomMedia.CAMERAS, far), "the People setting");
        T.eq("People is set to Off", RoomMedia.unheard(0, far), "the People setting");
        T.yes(RoomMedia.unheard(both, near).startsWith("sits by the TV here"), "by this TV");
        T.eq("not in the room list", RoomMedia.unheard(both, null), "an unknown sender");
    }

    public static void testAMicGivingOnlyZerosIsSaidOnceAfterFiveSeconds() {
        MicWatch w = new MicWatch();
        byte[] zeros = new byte[1920];
        T.eq(null, w.read(zeros, zeros.length, 1000, false), "too early to tell");
        String said = w.read(zeros, zeros.length, MicWatch.QUIET_MS, false);
        T.yes(said != null && said.startsWith("only zeros"), "five seconds of zeros: " + said);
        T.eq(null, w.read(zeros, zeros.length, 2 * MicWatch.QUIET_MS, false), "said once");
    }

    public static void testARealMicIsNeverCalledSilent() {
        MicWatch w = new MicWatch();
        byte[] hiss = new byte[1920];
        hiss[100] = 40; // one sample of room noise
        T.eq(null, w.read(hiss, hiss.length, 0, false), "sound");
        byte[] zeros = new byte[1920];
        T.eq(null, w.read(zeros, zeros.length, 60_000, false), "a quiet moment later is no silenced mic");
        T.yes(MicWatch.anySound(hiss, 0, hiss.length), "a sample above the floor");
        T.no(MicWatch.anySound(new byte[] {2, 0, (byte) 0xFE, (byte) 0xFF}, 0, 4), "+2 and -2 are zeros to a mic");
    }

    public static void testAndroidSilencingTheMicIsSaidOnce() {
        MicWatch w = new MicWatch();
        byte[] zeros = new byte[1920];
        String said = w.read(zeros, zeros.length, 1000, true);
        T.yes(said != null && said.startsWith("Android is silencing it"), "Android says so: " + said);
        T.eq(null, w.read(zeros, zeros.length, 2000, true), "said once");
    }

    public static void testVoiceThatCannotGoOutIsSaidOnce() {
        MicWatch w = new MicWatch();
        for (int i = 1; i < MicWatch.DROPS; i++) T.eq(null, w.sent(false), "a few lost bits: nothing yet");
        T.eq(null, w.sent(true), "one that went");
        T.yes(w.sent(false) != null, "the " + MicWatch.DROPS + "th lost bit says so");
        for (int i = 0; i < 100; i++) T.eq(null, w.sent(false), "said once");
    }
}
