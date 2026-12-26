package com.yosemite.arcade;

import android.view.View;
import android.widget.TextView;

/**
 * "Are you still playing?" over a stream, one per StreamActivity. Every second while the game runs (the stats tick) a
 * game of your own that nobody has touched for the time chosen in Settings (Store.stillPlayingMinutes, 10 by default)
 * asks, and saves and closes two minutes later when nobody answers: a console left running is free for others again,
 * and the save is kept (saveAndQuit, as the menu's own button). Any press answers it. Never asked in someone else's
 * game, while someone else is in yours, while the app is behind (a phone's five minutes away are their own rule), on
 * the loading or the connection-lost page. IdleWatch decides; this shows it. Main thread.
 */
final class StreamIdle {
    private final StreamActivity a;
    private IdleWatch idle;     // made when the game first runs (tick)
    private Dlg dlg;            // the question over the game
    private TextView line;      // its countdown
    /**
     * When someone last pressed a key or touched this screen (elapsedRealtime ms). What goes to the game itself
     * (controllers, phones, the finger controller) is StreamInput.usedAt.
     */
    private volatile long usedAt;

    StreamIdle(StreamActivity a) { this.a = a; }

    /** Someone is here: a key or a touch on this screen. */
    void used() { usedAt = android.os.SystemClock.elapsedRealtime(); }

    /** Every second while the game runs (the stats tick). */
    void tick() {
        if (!a.game.ran()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        // read anew when the setting changed during the game (review L22: it was read once per game)
        long limit = a.store.stillPlayingMinutes() * 60_000L;
        if (idle == null || idle.limitMs() != limit) idle = new IdleWatch(limit, now);
        StreamInput in = a.input;
        idle.used(Math.max(usedAt, in == null ? 0 : in.usedAt));
        boolean counts = a.inFront && !a.away() && !a.guest() && !a.party.roomHasOthers() && !a.lostShowing()
                && a.launch.getVisibility() != View.VISIBLE;
        switch (idle.tick(now, counts)) {
            case IdleWatch.ASK: ask(); break;
            case IdleWatch.WITHDRAW:
                DebugLog.add(a, DebugLog.EVENT, "Still playing: someone is, the question is gone");
                dismiss();
                break;
            case IdleWatch.CLOSE: {
                dismiss();
                String g = a.gameName == null || a.gameName.isEmpty() ? "your game" : a.gameName;
                String waited = IdleWatch.words(a.store.stillPlayingMinutes());
                DebugLog.add(a, DebugLog.EVENT, "Still playing: no answer, saving and closing (nothing pressed for " + waited + ")");
                // said on the next screen (and as a notification on a phone): the game is saved, not lost
                PartyService.gameClosedIdle(a, g, waited);
                a.saveAndQuit();
                return;
            }
            default: break;
        }
        TextView l = line;
        if (l != null && idle.asking()) l.setText("Saves and quits in " + IdleWatch.clock(idle.left(now)));
    }

    /** The question over the game: Keep playing first and focused (OK, A, Back and a tap beside it all keep playing). */
    private void ask() {
        if (!Ui.alive(a) || a.game.ending()) return;
        dismiss();
        a.menu.closeMenu();
        // the dialog takes the keys from here: nothing may stay held in the game (its key-ups go to the dialog)
        if (a.input != null) a.input.releaseRemote();
        if (a.touchPad != null) a.touchPad.releaseAll();
        a.pads.setSuspended(true);
        TextView l = new TextView(a);
        l.setTextColor(Look.AMBER);
        l.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Look.px(a, Look.text(a, 17)));
        l.setTypeface(Look.font(400));
        l.setIncludeFontPadding(false);
        l.setPadding(0, Look.px(a, 14), 0, 0);
        l.setText("Saves and quits in " + IdleWatch.clock(IdleWatch.ANSWER_MS));
        line = l;
        dlg = Ui.dialog(a, "Are you still playing?")
                .setMessage("Nobody has pressed anything for " + IdleWatch.words(a.store.stillPlayingMinutes())
                        + ". With no answer the game saves and quits, so the console is free for others.")
                .setView(l)
                .setPositiveButton("Keep playing", (d, w) -> keepPlaying())
                .setNegativeButton("Save and quit", (d, w) -> { gone(); a.saveAndQuit(); })
                .setOnCancelListener(d -> keepPlaying())
                .setPrimaryFirst(true)
                .show();
        UiSounds.popup(a, true);
        DebugLog.add(a, DebugLog.EVENT, "Still playing: asked (nothing pressed for " + IdleWatch.words(a.store.stillPlayingMinutes()) + ")");
    }

    private void keepPlaying() {
        gone();
        if (idle != null) idle.keep(android.os.SystemClock.elapsedRealtime());
        DebugLog.add(a, DebugLog.EVENT, "Still playing: Keep playing");
    }

    /** The question closed by one of its own buttons: the controllers are the game's again. */
    private void gone() {
        if (dlg == null) return;
        dlg = null;
        line = null;
        if (!a.lostShowing() && a.panel == null) a.pads.setSuspended(false);
    }

    /** The question goes, if it is up (the game ends, goes away or loses its connection). */
    void dismiss() {
        Dlg d = dlg;
        if (d != null && idle != null) idle.keep(android.os.SystemClock.elapsedRealtime()); // (no countdown without its question)
        gone();
        if (d != null && d.isShowing()) { try { d.dismiss(); } catch (Exception ignored) { } }
    }
}
