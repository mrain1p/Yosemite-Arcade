package com.yosemite.arcade;

/**
 * StreamTouchPad.rumbleAmplitude: the game's rumble ("rumble,<pad>,<strong>,<weak>,<ms>") on a phone's one motor.
 * The strong motor counts fully, the weak one at 60%, and any rumble at all is felt (never amplitude 0, which
 * Android refuses).
 */
public final class TheGamesRumbleIsFeltOnThePhone {

    public static void testFullStrongIsFull() {
        T.eq(255, StreamTouchPad.rumbleAmplitude(1f, 0f), "strong motor at full");
        T.eq(255, StreamTouchPad.rumbleAmplitude(1f, 1f), "both at full");
    }

    public static void testTheWeakMotorCountsLess() {
        T.eq(153, StreamTouchPad.rumbleAmplitude(0f, 1f), "weak motor alone at full: 60%");
        T.eq(128, StreamTouchPad.rumbleAmplitude(0.5f, 0.5f), "the stronger of the two counts");
    }

    public static void testAFaintRumbleIsStillFelt() {
        T.eq(1, StreamTouchPad.rumbleAmplitude(0.001f, 0f), "never 0: Android refuses amplitude 0");
    }

    public static void testOutOfRangeValuesAreHeld() {
        T.eq(255, StreamTouchPad.rumbleAmplitude(3f, 0f), "above 1 is full");
    }
}
