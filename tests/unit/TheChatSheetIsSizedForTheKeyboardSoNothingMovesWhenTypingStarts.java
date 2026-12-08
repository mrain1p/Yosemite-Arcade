package com.yosemite.arcade;

/**
 * A phone held upright, the controller bar's Chat: the sheet that opens in the face's place (TouchFace.chatSheet) holds
 * the bar, who it goes to, what was said, the field, and a quick pad as tall as the keyboard, which then slides over
 * the quick pad alone. So the field is never under the keyboard and nothing moves when typing starts. The sheet is
 * never shorter than the controller it stands in for, takes the empty room under the picture and stops at the
 * picture's foot where it can (the picture itself never moves for the chat), and always leaves some of the screen.
 * Density 2.625, a 1080 x 2400 phone, as on the emulator.
 */
public class TheChatSheetIsSizedForTheKeyboardSoNothingMovesWhenTypingStarts {
    private static final float D = 2.625f;
    private static final int H = 2400, KB = Math.round(TouchFace.KEYBOARD_DP * D);

    private static int fixed() { return Math.round((TouchFace.BAR_DP + TouchFace.CHAT_TO_DP + TouchFace.CHAT_FIELD_DP) * D) + KB; }

    public static void testTheFieldAndWhatWasSaidStayAboveTheKeyboardAndUnderThePicture() {
        int foot = Math.round(1080 / (4 / 3f)), pad = TouchFace.stackedHeight(D, 1080, H, 0, 272, 4 / 3f);
        int sheet = TouchFace.chatSheet(D, H, KB, pad, H - foot);
        T.yes(sheet - KB >= fixed() - KB + Math.round(TouchFace.CHAT_LINES_MIN_DP * D),
                "above the keyboard: the bar, who it goes to, the field and at least a few lines, got " + (sheet - KB) + " px");
        T.eq(fixed() + Math.round(TouchFace.CHAT_LINES_DP * D), sheet, "the room it wants for what was said");
        T.yes(sheet + foot <= H, "a 4:3 picture at the top is not covered");
    }

    public static void testTheSheetIsNeverShorterThanTheController() {
        int pad = TouchFace.stackedHeight(D, 1080, H, 0, 460, 4 / 3f); // the tallest face (a computer's keys)
        T.yes(TouchFace.chatSheet(D, H, KB, pad, H - 810) >= pad, "the controller never shows under the chat");
        T.eq(pad, TouchFace.chatSheet(D, H, Math.round(120 * D), pad, H - 810), "a low keyboard: the sheet is the controller's own room");
    }

    public static void testATallPictureGivesTheLinesLessButNeverNone() {
        int foot = Math.round(1080 / (5 / 6f)); // Vectrex, taller than wide
        int least = fixed() + Math.round(TouchFace.CHAT_LINES_MIN_DP * D);
        T.eq(least, TouchFace.chatSheet(D, H, KB, 0, H - foot), "the least room for what was said, over the picture's foot only as far as that needs");
        T.eq(fixed() + Math.round(TouchFace.CHAT_LINES_DP * D), TouchFace.chatSheet(D, H, KB, 0, 0),
                "nothing above it to keep clear of: the room it wants");
    }

    public static void testTheRoomUnderThePictureIsUsedBeforeThePictureIsCovered() {
        int free = fixed() + Math.round(110 * D); // between the least and the wanted room for what was said
        T.eq(free, TouchFace.chatSheet(D, H, KB, 0, free), "up to the picture's foot, not over it");
    }

    public static void testAShortScreenKeepsSomeOfThePicture() {
        int h = Math.round(568 * D); // a small phone
        T.yes(TouchFace.chatSheet(D, h, KB, 0, h - 810) <= Math.round(h * TouchFace.CHAT_MOST), "never more than its share of the screen");
    }
}
