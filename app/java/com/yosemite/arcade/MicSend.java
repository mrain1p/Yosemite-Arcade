package com.yosemite.arcade;

import android.Manifest;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.nio.ByteBuffer;

/**
 * Your microphone, sent to the game's room (LocalMedia's): its own thread records, cleans up (echo, noise, level where
 * Android has them) and encodes 20 ms at a time: Opus 48 kHz mono (frame type 2), or 16 kHz 16-bit PCM (type 4) where
 * Android has no Opus encoder (before Android 10). Reads that keep failing reopen it once (MicWatch); a mic that fails
 * goes off where you see it (Sink.micStopped).
 */
final class MicSend {

    private final Context app;
    private final LocalMedia owner; // (its problem: why the last start failed)
    private final LocalMedia.Sink sink;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean on;
    private volatile Thread thread; // read by the mic loop itself

    MicSend(Context app, LocalMedia owner, LocalMedia.Sink sink) {
        this.app = app;
        this.owner = owner;
        this.sink = sink;
    }

    boolean on() { return on; }

    /** true: the microphone is on (or was already), or off as asked. */
    synchronized boolean set(boolean to) {
        if (to == on) return true;
        if (!to) {
            on = false;
            Thread t = thread;
            thread = null;
            if (t != null) t.interrupt();
            sink.state("audio", false);
            return true;
        }
        if (!LocalMedia.allowed(app, Manifest.permission.RECORD_AUDIO)) {
            owner.problem = "Yosemite Arcade may not use the microphone";
            DebugLog.add(app, DebugLog.EVENT, "Your mic: " + owner.problem);
            return false;
        }
        on = true;
        thread = new Thread(this::loop, "arcade-mic");
        thread.start();
        sink.state("audio", true);
        return true;
    }

    /** The recorder and Android's clean-up of what it hears (echo, noise, level: null where Android has none). Mic thread. */
    private static final class Rec {
        AudioRecord rec;
        AcousticEchoCanceler aec;
        NoiseSuppressor ns;
        AutomaticGainControl agc;

        void release() {
            if (rec != null) { try { rec.stop(); } catch (Exception ignored) { } rec.release(); }
            if (aec != null) aec.release();
            if (ns != null) ns.release();
            if (agc != null) agc.release();
            rec = null; aec = null; ns = null; agc = null;
        }
    }

    /** Mic thread: the microphone opened and recording (16-bit mono at rate). Throws when Android gives none. */
    private static Rec openRec(int rate, int block) {
        Rec r = new Rec();
        try {
            int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            r.rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, block * 8));
            if (r.rec.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("no microphone");
            int sid = r.rec.getAudioSessionId();
            // the game and the others' voices come out of this device's speaker: keep them out of what we send
            if (AcousticEchoCanceler.isAvailable()) { r.aec = AcousticEchoCanceler.create(sid); if (r.aec != null) r.aec.setEnabled(true); }
            if (NoiseSuppressor.isAvailable()) { r.ns = NoiseSuppressor.create(sid); if (r.ns != null) r.ns.setEnabled(true); }
            if (AutomaticGainControl.isAvailable()) { r.agc = AutomaticGainControl.create(sid); if (r.agc != null) r.agc.setEnabled(true); }
            r.rec.startRecording();
            return r;
        } catch (RuntimeException e) {
            r.release();
            throw e;
        }
    }

    private void loop() {
        Thread me = Thread.currentThread();
        Rec r = null;
        MediaCodec enc = null;
        boolean heard = false; // a read gave sound data: the mic ran, so a failure from now on is no failed start
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                try {
                    enc = MediaCodec.createEncoderByType("audio/opus");
                    MediaFormat f = MediaFormat.createAudioFormat("audio/opus", 48000, 1);
                    f.setInteger(MediaFormat.KEY_BIT_RATE, 32000);
                    enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                    enc.start();
                } catch (Exception e) {
                    if (enc != null) try { enc.release(); } catch (Exception ignored) { }
                    enc = null;
                    DebugLog.add(app, DebugLog.EVENT, "Your mic: no Opus encoder (" + e.getClass().getSimpleName() + "), sending PCM 16 kHz");
                }
            }
            int rate = enc != null ? 48000 : 16000;
            int block = rate / 50 * 2; // 20 ms of 16-bit mono
            r = openRec(rate, block);
            DebugLog.add(app, DebugLog.EVENT, "Your mic: sending " + (enc != null ? "Opus" : "PCM 16 kHz")
                    + ", echo cancelling " + (r.aec != null && r.aec.getEnabled() ? "on" : "off"));
            byte[] buf = new byte[block];
            long pts = 0, started = SystemClock.uptimeMillis(), asked = 0;
            boolean hushed = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            MicWatch watch = new MicWatch();
            while (on && thread == me) {
                int n = r.rec.read(buf, 0, buf.length);
                long ms = SystemClock.uptimeMillis() - started;
                if (n <= 0) { // an error for good after Android's audio server restarted or took the recording away
                    int next = watch.failed(n == AudioRecord.ERROR_DEAD_OBJECT, ms);
                    if (next == MicWatch.GIVE_UP) throw new IllegalStateException("reading it fails (" + n + ")");
                    if (next == MicWatch.REOPEN) {
                        say("reading it fails (" + n + "): opening the microphone again");
                        r.release();
                        r = openRec(rate, block);
                    } else SystemClock.sleep(5);
                    continue;
                }
                heard = true;
                if (ms - asked >= 1000) { asked = ms; hushed = silenced(r.rec); } // asks Android: once a second
                say(watch.read(buf, n, ms, hushed));
                if (enc == null) { // 16 kHz PCM (type 4, no flag byte)
                    byte[] f = new byte[9 + n];
                    f[8] = 4;
                    System.arraycopy(buf, 0, f, 9, n);
                    say(watch.sent(sink.frame(f), sink.up()));
                    continue;
                }
                int ii = enc.dequeueInputBuffer(10_000);
                if (ii >= 0) {
                    ByteBuffer ib = enc.getInputBuffer(ii);
                    ib.clear();
                    ib.put(buf, 0, n);
                    enc.queueInputBuffer(ii, 0, n, pts, 0);
                    pts += n / 2 * 1_000_000L / 48000;
                }
                int oi;
                while ((oi = enc.dequeueOutputBuffer(info, 0)) >= 0) {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        ByteBuffer ob = enc.getOutputBuffer(oi);
                        byte[] f = new byte[10 + info.size];
                        f[8] = 2;
                        ob.position(info.offset);
                        ob.get(f, 10, info.size);
                        say(watch.sent(sink.frame(f), sink.up()));
                    }
                    enc.releaseOutputBuffer(oi, false);
                }
            }
        } catch (Exception e) {
            failed(me, heard, e);
        } finally {
            if (r != null) r.release();
            if (enc != null) { try { enc.stop(); } catch (Exception ignored) { } enc.release(); }
        }
    }

    /**
     * Mic thread: this start of the mic failed (ran: it had sent sound, so it stopped; else it never started). The
     * switch goes off, the others are told, a failed start is remembered as off (Store.mediaFailed: a TV doesn't try
     * it at every game) and you are told (Sink.micStopped), as the camera does. Both on the main thread, after
     * whatever switched it on: its "on" is never written or said after this. A start switched off meanwhile says nothing.
     */
    private void failed(Thread me, final boolean ran, Exception e) {
        String why = (ran ? "stopped" : "didn't start") + " (" + e.getClass().getSimpleName()
                + (e.getMessage() == null ? "" : ": " + e.getMessage()) + ")";
        synchronized (this) {
            if (thread != me) return; // switched off (or off and on) meanwhile: not this start's to say
            on = false;
            thread = null;
            sink.state("audio", false);
        }
        owner.problem = "The microphone " + why;
        DebugLog.add(app, DebugLog.EVENT, "Your mic: " + why + ": switched off");
        main.post(() -> {
            if (!ran) new Store(app).mediaFailed(false);
            sink.micStopped(ran ? "Your mic stopped. Switch it on to try again." : "Your mic didn't start. Switch it on to try again.");
        });
    }

    /** A line about the mic for the event log (MicWatch says each at most once); null says nothing. */
    private void say(String line) { if (line != null) DebugLog.add(app, DebugLog.EVENT, "Your mic: " + line); }

    /** Android 10+: is Android handing this recording only silence (another app has the mic, a call)? */
    private static boolean silenced(AudioRecord rec) {
        if (Build.VERSION.SDK_INT < 29) return false;
        try {
            android.media.AudioRecordingConfiguration c = rec.getActiveRecordingConfiguration();
            return c != null && c.isClientSilenced();
        } catch (Exception e) {
            return false;
        }
    }
}
