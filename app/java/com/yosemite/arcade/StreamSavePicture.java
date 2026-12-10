package com.yosemite.arcade;

/**
 * The picture for the in-game save a stream files as it ends (FrameGrab, SavePictureUpload), one per StreamActivity.
 * The host's only: the saves the game files are the host's. While the game shows its picture is kept, now and every
 * FrameGrab.EVERY_MS while no menu is open; as the game ends the last one goes with the end, and is uploaded once RomM
 * has filed what the end saved. Main thread unless said.
 */
final class StreamSavePicture {
    private final StreamActivity a;
    /** The game's last picture, kept for its in-game save; null for a guest (the save is the host's) or before the game. */
    private FrameGrab frames;

    /** Keeps the game's picture while it shows: now, and every FrameGrab.EVERY_MS while no menu is open. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (a.game.ending()) return;
            if (a.panel == null) take();
            a.main.postDelayed(this, FrameGrab.EVERY_MS);
        }
    };

    StreamSavePicture(StreamActivity a) { this.a = a; }

    /** What the game's end hands on to the upload (Shot: taken on the main thread, read on the end's own). */
    static final class Shot { byte[] jpeg; String unreadable; int who; }

    /** The game's picture keeping starts, for the host only (the saves the game files are the host's). */
    void start() {
        if (frames != null || a.guest()) return;
        frames = new FrameGrab(a);
        a.main.postDelayed(tick, 3000); // (a moment in: past the emulator's first fade)
    }

    /**
     * The game's own part of what the player sees now, copied off it on FrameGrab's thread. A DS or 3DS: its upper
     * screen alone (as the upright view's main screen), so a save's wide tile shows one screen, not the join between
     * the two.
     */
    void take() {
        if (frames == null || a.game.ending() || a.stopped || !a.game.ran() || !a.gotPicture || a.surfaceView == null) return;
        frames.take(a.surfaceView, a.videoW, a.videoH, a.gamePart(true));
    }

    /**
     * Ending (before the picture goes): what goes to the save the game files as it ends. Handed with the end's answer
     * to afterEnd on the end's own thread: the upload starts only when this end ended the game on RomM.
     */
    Shot shot() {
        if (frames == null || a.guest() || a.gameRunsAt == 0) return null;
        Shot p = new Shot();
        p.jpeg = frames.latest();
        p.unreadable = frames.unreadable();
        p.who = Presence.myId();
        return p;
    }

    /** The end's answer is in (the end's own thread). notFiled: see SavePictureUpload.after (null none). */
    void afterEnd(Shot p, StreamSession s, StreamSession.End e, Runnable notFiled) {
        if (p == null || !e.over || e.overBefore) return; // (an end found over already: whoever ended it had its own)
        if (p.jpeg == null) {
            DebugLog.add(a, DebugLog.EVENT, "Save picture: not added (" + (p.unreadable != null
                    ? "the game's picture stopped being readable during the game: " + p.unreadable : "no picture of the game was kept") + ")");
        }
        // also with no picture: the job tells the game page when RomM has filed what the end saved
        SavePictureUpload.after(a, s.api, a.romId, s.claimedAt, s.emulator, s.startSave, p.who, p.jpeg, notFiled);
    }

    /** The screen goes (onDestroy). */
    void close() {
        if (frames != null) frames.close();
    }
}
