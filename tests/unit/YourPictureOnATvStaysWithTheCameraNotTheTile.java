package com.yosemite.arcade;

/**
 * SelfHold: on a TV, your own picture's texture belongs to the camera's capture for the camera's whole life. A "You"
 * tile only shows it and lets go of it; the texture goes once the camera is closed and no tile shows it, never before.
 */
public final class YourPictureOnATvStaysWithTheCameraNotTheTile {

    public static void testATileComingAndGoingNeverLetsItGoWhileTheCameraRuns() {
        SelfHold h = new SelfHold();
        Object tile = new Object();
        T.yes(h.take(tile), "a tile shows it");
        T.no(h.drop(tile), "the tile goes (the People setting, a dialog): the camera still draws into it");
        T.yes(h.take(tile), "back again: the same texture");
        T.no(h.drop(tile), "and gone again: still kept");
        T.yes(h.cameraDone(), "the camera closed with no tile showing it: let go now");
        T.no(h.take(tile), "gone: no tile shows it again");
    }

    public static void testATileStillShowingItKeepsItUntilItGoes() {
        SelfHold h = new SelfHold();
        Object tile = new Object();
        h.take(tile);
        T.no(h.cameraDone(), "the camera closed, but a tile still shows it");
        T.no(h.cameraDone(), "said twice: nothing more");
        T.yes(h.drop(tile), "the tile goes: let go now");
        T.no(h.drop(tile), "only once");
    }

    public static void testOneTileAtATime() {
        SelfHold h = new SelfHold();
        Object a = new Object(), b = new Object();
        T.yes(h.take(a), "the first tile");
        T.no(h.take(b), "a second tile can't show it while the first does");
        T.no(h.drop(b), "a tile that never showed it changes nothing");
        T.yes(h.take(a), "the first still may");
        h.drop(a);
        T.yes(h.take(b), "once it went, the next one may");
    }

    public static void testATileThatMovedOnToANewerOneLetItGoItself() {
        SelfHold h = new SelfHold();
        Object tile = new Object();
        h.take(tile);
        T.no(h.cameraDone(), "the camera closed (it is opened again) while the tile shows it");
        h.gone(tile); // the tile showed the new camera's texture, which let go of this one
        T.no(h.drop(tile), "nothing left to let go");
        T.no(h.take(tile), "and it is not shown again");
    }
}
