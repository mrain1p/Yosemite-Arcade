package com.yosemite.arcade;

/**
 * Review 2026-12-08 (room-media D11): RoomMedia handed any frame a room member sent to the decoders, so a stream of
 * huge ones made a camera tile's decoder fail and be made again on every frame. A frame larger than any camera
 * picture or voice bit of ours is dropped first (RoomMedia.tooBig).
 */
public final class AnOversizedRoomFrameNeverReachesADecoder {

    public static void testRealFramesPass() {
        T.no(RoomMedia.tooBig(1, 40 * 1024), "a full camera picture");
        T.no(RoomMedia.tooBig(2, 10 + 400), "an Opus voice bit");
        T.no(RoomMedia.tooBig(4, 9 + 640), "20 ms of 16 kHz PCM from the phone page");
    }

    public static void testHugeOnesAreDropped() {
        T.yes(RoomMedia.tooBig(1, RoomMedia.MAX_PICTURE + 1), "a picture over the cap");
        T.yes(RoomMedia.tooBig(2, 64 * 1024), "a voice bit the size of a picture");
        T.yes(RoomMedia.tooBig(4, RoomMedia.MAX_VOICE + 1), "PCM over the cap");
    }

    public static void testOtherKindsAreNotJudgedHere() {
        T.no(RoomMedia.tooBig(StreamParty.FRAME_END, 100_000), "not a camera or a voice: its own reader decides");
    }
}
