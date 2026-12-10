package com.yosemite.arcade;

/**
 * PlayingWatch.Given: a screen that lists who plays (Play together, Home's row) keeps its own copy, so the list goes to
 * the screen in front whenever it differs from what THAT screen was given. On 0.27.49 a phone's Play together kept
 * "michael · Contra · Open · Join" for ten minutes after the game ended: the party screen in front meanwhile had taken
 * the empty list as "given", so Play together, back in front, was never told.
 */
public final class AGameThatEndedLeavesPlayTogetherAtTheNextAnswer {

    public static void testAScreenBackInFrontGetsTheFirstAnswerEvenIfAnotherScreenSawItAlready() {
        PlayingWatch.Given g = new PlayingWatch.Given();
        g.reset(); // Play together comes to the front
        T.yes(g.give("michael|12|nes|c1|true;"), "it is given michael's open game");
        g.reset(); // the party screen comes to the front (it keeps no list, but its answers are asked all the same)
        g.reset(); // ... and Play together again, the game over meanwhile
        T.yes(g.give(""), "Play together hears that nobody plays now");
    }

    public static void testTheSameListIsNotGivenTwiceToTheSameScreen() {
        PlayingWatch.Given g = new PlayingWatch.Given();
        g.reset();
        T.yes(g.give(""), "the first answer, even an empty one");
        T.no(g.give(""), "nothing changed: the screen isn't drawn again every 10 s");
        T.yes(g.give("sam|3|snes||false;"), "someone started playing");
        T.no(g.give("sam|3|snes||false;"), "still the same");
        T.yes(g.give(""), "their game ended: the card goes at the next answer");
    }
}
