package com.yosemite.arcade;

import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.SystemClock;

/**
 * Quiet background music while browsing the RomM website (an internet radio or audio address from Settings):
 * never during a game. One player at a time; a changed address starts a new one.
 *
 * A player is started only once it is ready: start() on one still getting ready (a radio takes seconds) throws, and
 * on the main thread that closed the app (WL-D2); it starts by itself when ready, if still wanted. An address that
 * can't be played is said once and not tried again for RETRY_MS (WL-D3), rather than again at every return.
 */
final class BackgroundMusic {

    /** Says whether a game is on screen right now (music must not start over it). */
    interface Guard { boolean inGame(); }

    static final long RETRY_MS = 10 * 60_000L;

    private final Guard guard;
    private MediaPlayer player;
    private String playing;
    private boolean prepared;   // player is ready: start() is allowed
    private boolean wanted;     // asked to play and not paused or stopped since
    private String failedUrl;   // the address that last couldn't be played, and when
    private long failedAt;

    BackgroundMusic(Guard guard) { this.guard = guard; }

    /** Whether to try url now: not an address that failed within RETRY_MS (a changed address is tried at once). */
    static boolean worthTrying(String url, String failedUrl, long failedAt, long now) {
        return url != null && !url.isEmpty() && !(url.equals(failedUrl) && now - failedAt < RETRY_MS);
    }

    /** Plays url (resumes when it's already loaded). failed: run once when the address can't be played (may be null). */
    void start(String url, final Runnable failed) {
        if (url == null || url.isEmpty() || guard.inGame()) return;
        if (!worthTrying(url, failedUrl, failedAt, SystemClock.uptimeMillis())) return;
        wanted = true;
        if (player != null && url.equals(playing)) {
            // still getting ready: it starts itself when it is (onPrepared), since it is wanted
            try { if (prepared && !player.isPlaying()) player.start(); } catch (Exception ignored) { }
            return;
        }
        stop();
        wanted = true;
        try {
            final MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setDataSource(url);
            mp.setLooping(true);
            mp.setVolume(0.35f, 0.35f);
            // (ready a moment later: only if nobody paused it meanwhile, e.g. the website view was left)
            mp.setOnPreparedListener(m -> {
                if (player != m) return;
                prepared = true;
                if (wanted && !guard.inGame()) m.start();
            });
            mp.setOnErrorListener((m, w, x) -> {
                if (player != m) return true; // an older player's
                boolean first = !url.equals(failedUrl);
                failedUrl = url;
                failedAt = SystemClock.uptimeMillis();
                stop();
                if (first && failed != null) failed.run();
                return true;
            });
            player = mp;
            playing = url;
            mp.prepareAsync();
        } catch (Exception e) {
            failedUrl = url;
            failedAt = SystemClock.uptimeMillis();
            stop();
        }
    }

    void pause() {
        wanted = false;
        try { if (player != null && prepared && player.isPlaying()) player.pause(); } catch (Exception ignored) { }
    }

    void stop() {
        wanted = false;
        prepared = false;
        if (player != null) { try { player.release(); } catch (Exception ignored) { } }
        player = null;
        playing = null;
    }
}
