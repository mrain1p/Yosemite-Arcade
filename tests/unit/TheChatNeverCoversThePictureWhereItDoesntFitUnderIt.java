package com.yosemite.arcade;

/**
 * The chat on a phone or tablet's game screen, held so the picture is on top (GameLayout.plan, stacked). On an open
 * Fold the picture takes the full width, and the room under it is less than the whole chat sheet needs (the quick pad
 * is as tall as the keyboard): the sheet then reached over the bottom third of the picture (2026-12-10, 0.27.58).
 * There the chat is brief (TouchFace.chatBrief: the reactions in one line above the field, no phrase pad) and keeps to
 * the room under the picture; only while the keyboard is up does it reach over the picture's foot, ending above the
 * keyboard. A phone, where the whole sheet fits, keeps it as it was.
 */
public class TheChatNeverCoversThePictureWhereItDoesntFitUnderIt {
    private static final float D = 2.625f, SQUARE = 4 / 3f;
    private static final int NES = 272;

    /** The game's part of a 16:9 stream picture: {x0, y0, x1, y1, shape, game}. */
    private static float[] part(float game) {
        float f = 16 / 9f, cw = game < f ? game / f : 1f, ch = game > f ? f / game : 1f;
        return new float[]{(1 - cw) / 2, (1 - ch) / 2, (1 + cw) / 2, (1 + ch) / 2, game, game};
    }

    /** A w x h px window held with the picture on top, the controller up, the chat open (or not). */
    private static GameLayout.In screen(int w, int h, float game, boolean chat) {
        GameLayout.In in = new GameLayout.In();
        in.w = w; in.h = h; in.d = D; in.k = Math.max(w, h) / 1920f;
        in.live = true; in.pad = true; in.shown = true; in.chat = chat;
        in.partUnder = part(game);
        in.partAlone = in.partUnder;
        in.room = TouchFace.stackedHeight(D, w, h, 0, NES, game);
        in.kb = Math.round(TouchFace.KEYBOARD_DP * D);
        return in;
    }

    private static float foot(GameLayout.Plan p) { return p.picture[1] + p.picture[3]; }

    public static void testOnAnOpenFoldTheChatKeepsToTheRoomUnderThePicture() {
        for (int[] fold : new int[][]{{1812, 2176}, {1968, 2184}, {2176, 1812}}) {
            String what = fold[0] + "x" + fold[1];
            GameLayout.Plan play = GameLayout.plan(screen(fold[0], fold[1], SQUARE, false));
            GameLayout.Plan chat = GameLayout.plan(screen(fold[0], fold[1], SQUARE, true));
            T.yes(chat.chatBrief, what + ": the whole sheet doesn't fit under the picture, so the chat is brief");
            T.yes(chat.faceTop >= Math.round(foot(chat)), what + ": the chat starts under the picture: " + chat.faceTop + " against " + foot(chat));
            T.yes(chat.faceHeight >= play.faceHeight, what + ": and never shorter than the controller");
            T.eq(play.picture[3], chat.picture[3], what + ": the picture keeps its size");
        }
    }

    public static void testTypingOnAFoldTheFieldIsAboveTheKeyboard() {
        GameLayout.In in = screen(1812, 2176, SQUARE, true);
        GameLayout.Plan rest = GameLayout.plan(in);
        in.kbUp = Math.round(TouchFace.KEYBOARD_DP * D);
        GameLayout.Plan typing = GameLayout.plan(in);
        int above = Math.round((TouchFace.BAR_DP + TouchFace.CHAT_LINES_MIN_DP + TouchFace.CHAT_FIELD_DP) * D);
        T.yes(typing.faceHeight - in.kbUp >= above, "above the keyboard: the bar, a few lines and the field, got " + (typing.faceHeight - in.kbUp));
        T.eq(rest.picture[1], typing.picture[1], "the picture doesn't move for the keyboard");
        T.eq(rest.picture[3], typing.picture[3], "nor change size");
        in.kbUp = 0;
        T.eq(rest.faceHeight, GameLayout.plan(in).faceHeight, "the keyboard down: back in the room under the picture");
    }

    public static void testAPhoneKeepsTheWholeSheet() {
        GameLayout.In in = screen(1080, 2400, SQUARE, true);
        GameLayout.Plan p = GameLayout.plan(in);
        T.no(p.chatBrief, "a phone upright: the whole sheet fits under a 4:3 picture");
        in.kbUp = in.kb;
        T.eq(p.faceHeight, GameLayout.plan(in).faceHeight, "and the keyboard slides over its quick pad: nothing moves");
        T.yes(p.faceTop >= Math.round(foot(p)), "under the picture");
    }

    public static void testTheRuleIsTheRoomNotTheDevice() {
        int kb = Math.round(TouchFace.KEYBOARD_DP * D), least = TouchFace.chatLeast(D, kb);
        T.no(TouchFace.chatBrief(D, kb, least), "room for the least: the whole sheet");
        T.yes(TouchFace.chatBrief(D, kb, least - 1), "a px less: brief");
        T.no(TouchFace.chatBrief(D, kb, 0), "nothing above to keep clear of: the whole sheet");
        T.eq(900, TouchFace.briefSheet(D, 700, 900, 0), "brief: all the room under the picture");
        T.eq(700, TouchFace.briefSheet(D, 700, 500, 0), "never less than the controller's own");
    }
}
