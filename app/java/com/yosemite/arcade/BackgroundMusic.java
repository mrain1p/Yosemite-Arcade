package com.yosemite.arcade;

import android.media.AudioAttributes;
import android.media.MediaPlayer;

/**
 * Quiet background music while browsing the RomM website (an internet radio or audio address from Settings):
 * never during a game. One player at a time; a changed address starts a new one.
 */
final class BackgroundMusic {

    /** Says whether a game is on screen right now (music must not start over it). */
    interface Guard { boolean inGame(); }

    private final Guard guard;
    private MediaPlayer player;
    private String playing;

    BackgroundMusic(Guard guard) { this.guard = guard; }

    /** Plays url (resumes when it's already loaded). failed: run when the address can't be played (may be null). */
    private boolean wanted; // asked to play and not paused or stopped since

    void start(String url, final Runnable failed) {
        if (url == null || url.isEmpty() || guard.inGame()) return;
        wanted = true;
        if (player != null && url.equals(playing)) { if (!player.isPlaying()) player.start(); return; }
        stop();
        try {
            final MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setDataSource(url);
            mp.setLooping(true);
            mp.setVolume(0.35f, 0.35f);
            // (ready a moment later: only if nobody paused it meanwhile, e.g. the website view was left)
            mp.setOnPreparedListener(m -> { if (player == m && wanted && !guard.inGame()) m.start(); });
            mp.setOnErrorListener((m, w, x) -> {
                stop();
                if (failed != null) failed.run();
                return true;
            });
            player = mp;
            playing = url;
            mp.prepareAsync();
        } catch (Exception e) {
            stop();
        }
    }

    void pause() {
        wanted = false;
        try { if (player != null && player.isPlaying()) player.pause(); } catch (Exception ignored) { }
    }

    void stop() {
        wanted = false;
        if (player != null) { try { player.release(); } catch (Exception ignored) { } }
        player = null;
        playing = null;
    }
}
