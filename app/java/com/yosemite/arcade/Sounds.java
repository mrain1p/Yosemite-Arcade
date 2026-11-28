package com.yosemite.arcade;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

/** Short navigation sounds (optional, off by default). */
final class Sounds {
    private final SoundPool pool;
    private final int move, select;

    Sounds(Context c) {
        pool = new SoundPool.Builder().setMaxStreams(2).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        move = pool.load(c, R.raw.nav_move, 1);
        select = pool.load(c, R.raw.nav_select, 1);
    }

    void play(boolean isSelect) {
        pool.play(isSelect ? select : move, 0.5f, 0.5f, 1, 0, 1f);
    }

    void release() {
        pool.release();
    }
}
