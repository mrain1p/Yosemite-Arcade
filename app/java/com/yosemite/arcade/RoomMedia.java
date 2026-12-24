package com.yosemite.arcade;

import android.content.Context;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Others' voices and cameras from the stream server's room, played on this device (a TV, a phone in a game, the
 * controller screen): voices through its speakers, cameras as small tiles where CameraPlace puts them (free space beside or under the game first; else over
 * its top-right corner, see-through, or in a strip the picture makes room for), placed by the screen (Host).
 *
 * Room media frames (Webstation): [8-byte media id][type][...]: 1 VP8 video ([9] = 1 on a keyframe, data from
 * [10]), 2 Opus 48 kHz mono ([9] = 0, data from [10]), 3 video config, 4 PCM16 16 kHz mono (data from [9]).
 *
 * Voices of people by this TV (their phone sent back the number from this TV's own code, RoomLink.scannedHere) are
 * NOT played: they're sitting next to it, and their phone mics would send its sound straight back as an echo. Everyone
 * else is heard: a phone by another TV (the host's or a guest's) and a player on their own phone.
 */
final class RoomMedia {
    static final int VOICES = 1, CAMERAS = 2;

    /** One person in the room, as the room's state tells us. */
    static final class Person {
        // here: by this TV (RoomLink.scannedHere): its voice isn't played, it works this TV's menu, and it is in the
        // room with us, so its camera gives way to a friend elsewhere (giveWay)
        final String name; final boolean here;
        Person(String name, boolean here) { this.name = name; this.here = here; }
    }

    /** Is this person's voice played here, with the People setting at mode? The one place that decides it. */
    static boolean heard(int mode, Person who) { return unheard(mode, who) == null; }

    /** Why this person's voice is not played here (for the event log), or null when it is. */
    static String unheard(int mode, Person who) {
        if (who == null) return "not in the room list";
        if ((mode & VOICES) == 0) return "People is set to " + ((mode & CAMERAS) != 0 ? "Cameras" : "Off");
        if (who.here) return "sits by the TV here (their phone sent its number)";
        return null;
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final FrameLayout layer;
    private final float k;
    private volatile int mode;
    private volatile Map<String, Person> people = new HashMap<>(); // media id -> person
    private final TileAsks asks = new TileAsks(); // a camera with no tile: when it asks the main thread for one
    private final Map<String, Voice> voices = new HashMap<>();     // guarded by itself
    private final Map<String, Tile> tiles = new java.util.LinkedHashMap<>(); // oldest first; guarded by itself
    private volatile boolean stopped;
    /** The player stepped away from the game (a phone's 5-minute wait): nothing is played or shown meanwhile. */
    private volatile boolean paused;
    /** What the event log was told already (media id + why): each once a game, never once a frame. */
    private final java.util.Set<String> told = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    /** One line in the event log about this person's voice, the first time it is true. Any thread. */
    private void tell(String id, String what, String line) {
        if (told.add(id + "|" + what)) DebugLog.add(ctx, DebugLog.EVENT, "Voice: " + line);
    }

    private String nameOf(String id, Person who) { return who != null ? who.name : "someone (" + id.trim() + ")"; }

    /** Asks a friend's camera (by media id) for a full picture (RoomLink.wantKey, which keeps it to once a second). */
    private volatile java.util.function.Consumer<String> asker;

    /** Who asks a friend's camera for a full picture: a tile waiting for its first picture shows sooner. */
    void asker(java.util.function.Consumer<String> a) { asker = a; }

    private void ask(String id) {
        java.util.function.Consumer<String> a = asker;
        if (a != null && !stopped && !paused) a.accept(id);
    }

    /**
     * The screen that shows the tiles: it places them (a TV's game screen: side; the controller screen: box; a phone or
     * tablet's game screen: GameLayout's plan, then apply; a strip may move its picture) whenever they change. Main thread.
     */
    interface Host {
        /** A tile came or went, "You" came or went, or a camera setting changed: place the tiles again (and the picture). */
        void cameras();
    }

    private final Host host;
    private final Store store;

    /**
     * Where friends' tiles make their picture decoders (TileDecode): never the main thread, where making one stalled a
     * phone's screen 0.4-3 s. Ends with stop().
     */
    private final android.os.HandlerThread decoders = new android.os.HandlerThread("arcade-tile-decoders");
    private final Handler build;

    /**
     * Where friends' voices and camera pictures are decoded (decode), in the order they came: never the room socket's
     * reader, which also carries the room's messages and answers its pings, so a slow or stuck decoder never holds
     * those up. Ends with stop().
     */
    private final android.os.HandlerThread decoding = new android.os.HandlerThread("arcade-room-decode");
    private final Handler decode;
    /** Frames handed to the decoding thread and not decoded yet. */
    private final java.util.concurrent.atomic.AtomicInteger queued = new java.util.concurrent.atomic.AtomicInteger();
    /**
     * At most this many frames wait to be decoded (about two seconds of four cameras and six voices); one more is
     * dropped: a decoder that is stuck never piles up memory behind it.
     */
    static final int MAX_QUEUED = 200;
    private volatile boolean saidBehind; // (the event log was told once)

    RoomMedia(Context ctx, FrameLayout root, float k, int mode, Host host) { this(ctx, root, -1, k, mode, host); }

    /** at: where among root's children the tiles' layer goes (under a game's loading screen), -1 on top of them all. */
    RoomMedia(Context ctx, FrameLayout root, int at, float k, int mode, Host host) {
        this.ctx = ctx;
        this.k = k;
        this.mode = mode;
        this.host = host;
        store = new Store(ctx);
        // the tiles, each at a place and size of its own (CameraPlace): a layer over the screen that takes no touch
        layer = new FrameLayout(ctx);
        root.addView(layer, at, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        decoders.start();
        build = new Handler(decoders.getLooper());
        decoding.start();
        decode = new Handler(decoding.getLooper());
        main.postDelayed(sweep, 1000);
    }

    /** Where the tiles are now (CameraPlace), as last placed; null before the first placing. */
    private CameraPlace.Plan plan;

    /** px per design px of a tile. */
    float k() { return k; }

    /** Others' cameras over the game for playersHere players on this device (the setting; Auto: one at most). */
    boolean overGame(int playersHere) { return CameraPlace.overGame(store.camLayout(), playersHere); }

    /** The friends' tiles shown now. Main thread. */
    int friends() { synchronized (tiles) { return tiles.size(); } }

    /** "You" is among the tiles now. Main thread. */
    boolean selfShown() { return selfBox != null && selfBox.getParent() != null; }

    /**
     * A TV: the tiles placed (CameraPlace.onTv, inside the TV-safe area) beside or over the game's picture at game {left,
     * top, width, height} px on a w x h px screen; playersHere: who plays on this device (Auto's choice). Returns the
     * plan: its picture is where the game's picture goes (moved only for a strip). A phone or tablet's game screen places
     * them in GameLayout's plan instead (apply).
     */
    CameraPlace.Plan onTv(int w, int h, float[] game, int playersHere) {
        return apply(CameraPlace.onTv(w, h, game, k, friends(), selfShown(), overGame(playersHere)));
    }

    /** No game picture (the controller screen): in the box {left, top, width, height} px if they fit, else the corner; never over keep. */
    void box(int w, int h, float[] b, float[][] keep) {
        apply(CameraPlace.box(w, h, b, k, friends(), selfShown(), keep));
    }

    /** Main thread: every tile where the plan says, at its size, as see-through as it says (a phone's game screen: GameLayout's). */
    CameraPlace.Plan apply(CameraPlace.Plan p) {
        plan = p;
        java.util.List<View> views = new java.util.ArrayList<>();
        synchronized (tiles) { for (Tile t : tiles.values()) views.add(t.box); }
        if (selfShown()) views.add(selfBox); // "You" last, the smallest
        for (int i = 0; i < views.size(); i++) {
            View v = views.get(i);
            if (i >= p.s.length) { v.setAlpha(0f); continue; } // (placed again at once: the host was told)
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
            int x = Math.round(p.x[i]), y = Math.round(p.y[i]);
            if (lp.leftMargin != x || lp.topMargin != y) {
                lp.leftMargin = x;
                lp.topMargin = y;
                v.setLayoutParams(lp);
            }
            v.setPivotX(0);
            v.setPivotY(0);
            v.setScaleX(p.s[i]);
            v.setScaleY(p.s[i]);
        }
        fade();
        return p;
    }

    /**
     * Main thread: how see-through each tile is. Over the game (the corner): the Camera opacity setting; with Fade
     * quiet cameras, half of it while that person says nothing (QUIET_MS); talking brings it back at once. In free
     * space or a strip: solid. "You" never fades.
     */
    private void fade() {
        CameraPlace.Plan p = plan;
        if (p == null) return;
        int opacity = store.camOpacity();
        boolean fade = store.camFade();
        long now = SystemClock.uptimeMillis();
        synchronized (tiles) {
            int i = 0;
            for (Tile t : tiles.values()) {
                boolean quiet = now - t.spoke > CameraPlace.QUIET_MS;
                t.faded = p.where == CameraPlace.CORNER && fade && quiet;
                // (a tile the last placing didn't count stays unseen until it is placed)
                float a = i++ < p.s.length ? CameraPlace.alpha(p.where, opacity, fade, quiet) : 0f;
                if (t.box.getAlpha() != a) t.box.setAlpha(a);
            }
        }
        if (selfShown()) selfBox.setAlpha(p.s.length > friends() ? CameraPlace.alpha(p.where, opacity, false, false) : 0f);
    }

    /** The tiles changed: the screen places them again (Host.cameras). Main thread. */
    private void again() {
        if (!stopped && host != null) host.cameras();
    }

    /** A camera setting changed here (Others' cameras, its opacity, fading): placed again at once. Any thread. */
    void settingsChanged() { main.post(this::again); }

    /** Your own picture of yourself ("You"), last among the tiles; null when there is none. Main thread. */
    private FrameLayout selfBox;

    /**
     * Your camera is on (a phone, or a TV with a USB webcam): your own picture as a tile labelled "You", the smallest
     * and last; null takes it away. Main thread.
     */
    void self(View picture) {
        if (selfBox != null) {
            layer.removeView(selfBox);
            selfBox = null;
        }
        if (picture != null && !stopped) {
            TextView name = new TextView(ctx);
            name.setText("You");
            selfBox = tileBox(picture, name, new GradientDrawable());
        }
        showSelf();
        again();
    }

    /**
     * Main thread: "You" shows while cameras are shown (the People setting), like the friends' tiles, and only while
     * someone else is in the game (alone, nobody sees you: no tile). Only the view comes and goes: what the camera
     * captures and sends stays as it is (SelfView.Texture), so the others see no gap.
     */
    private void showSelf() {
        if (selfBox == null) return;
        boolean want = !stopped && (mode & CAMERAS) != 0 && !people.isEmpty(), shown = selfBox.getParent() != null;
        if (want == shown) return;
        if (want) layer.addView(selfBox, new FrameLayout.LayoutParams(Math.round(CameraPlace.TILE_W * k),
                Math.round(CameraPlace.TILE_H * k), Gravity.TOP | Gravity.START));
        else layer.removeView(selfBox);
        again();
    }

    void setMode(int m) {
        mode = m;
        asks.changed(); // (cameras turned away may fit now, or not be wanted at all)
        if ((m & VOICES) == 0) letVoicesGo();
        if ((m & CAMERAS) == 0) main.post(() -> { synchronized (tiles) { for (String id : tiles.keySet().toArray(new String[0])) dropTile(id); } });
        main.post(this::showSelf);
    }

    /** This person's phone scanned this TV's own code, not another TV's (RoomLink.scannedHere). Any thread. */
    boolean scannedHere(String mediaId) {
        Person p = people.get(mediaId);
        return p != null && p.here;
    }

    /** Who's in the room now (media id -> person). Any thread. */
    void setPeople(Map<String, Person> p) {
        people = p;
        asks.changed(); // (someone gone or by this TV now: who gives way changes)
        synchronized (voices) {
            for (String id : voices.keySet().toArray(new String[0])) {
                Person who = p.get(id);
                if (!heard(mode, who)) retire(voices.remove(id));
            }
        }
        main.post(() -> {
            synchronized (tiles) {
                for (String id : tiles.keySet().toArray(new String[0])) {
                    Person who = p.get(id);
                    if (who == null) dropTile(id); else tiles.get(id).name.setText(who.name);
                }
            }
            showSelf(); // (someone else in the game now, or nobody any more)
        });
    }

    void stop() {
        stopped = true;
        main.removeCallbacksAndMessages(null);
        letVoicesGo(); // (first: the decoding thread lets them go before it ends)
        decoding.quitSafely(); // (a frame still queued finds it stopped: it opens nothing)
        main.post(() -> {
            synchronized (tiles) { for (String id : tiles.keySet().toArray(new String[0])) dropTile(id); }
            if (selfBox != null) { layer.removeView(selfBox); selfBox = null; }
            decoders.quitSafely(); // (a decoder still being made is let go there: its tile is gone)
        });
    }

    /**
     * The player stepped away (true): friends' voices are let go and their frames dropped, so their tiles go by
     * themselves; back (false): they come again with the next frames. Main thread.
     */
    void pause(boolean on) {
        paused = on;
        if (on) letVoicesGo();
    }

    /** Every friend's voice, let go for good (retire) and out of the map. Any thread. */
    private void letVoicesGo() {
        synchronized (voices) { for (Voice v : voices.values()) retire(v); voices.clear(); }
    }

    /**
     * A voice taken out of the map is let go for good (Voice.retire) on the decoding thread, ahead of the frames that
     * wait there: stopping its decoder and sound output takes a while and waits for the bit being decoded, so never on
     * the caller's thread (the main thread, the room socket's reader). Any thread.
     */
    private void retire(final Voice v) {
        if (!decode.postAtFrontOfQueue(v::retire)) Work.SOON.execute(v::retire); // (the decoding thread has ended)
    }

    /**
     * The largest frame of each kind that is played: a camera's picture (VP8 at 320 x 240 or less, 400 kbit/s: a full
     * picture is a few tens of KB) and a voice bit (20 ms: Opus a few hundred bytes, 16 kHz PCM 649). One that is
     * larger is no camera or voice of ours and is dropped before any decoder sees it: one member sending huge frames
     * made the decoders fail and be made again on every frame.
     */
    static final int MAX_PICTURE = 64 * 1024, MAX_VOICE = 4 * 1024;

    /** Too large to be a camera picture (type 1) or a voice bit (types 2 and 4) of len bytes, header included. */
    static boolean tooBig(int type, int len) {
        if (type == 1) return len > MAX_PICTURE;
        if (type == 2 || type == 4) return len > MAX_VOICE;
        return false;
    }

    /**
     * A media frame from the room socket (its reader thread; the buffer is reused after this returns): what is to be
     * played or shown is copied and decoded on the decoding thread (decoded), never here.
     */
    void onFrame(byte[] b, int len) {
        if (stopped || len < 10) return;
        int type = b[8] & 0xFF;
        boolean voice = type == 2 || type == 4;
        if (tooBig(type, len) || paused) {
            String id = new String(b, 0, 8, StandardCharsets.US_ASCII);
            Person who = people.get(id);
            if (tooBig(type, len)) tell(id, "big", nameOf(id, who) + ": a frame of " + len / 1024 + " KB dropped (too large for a camera or a voice)");
            else if (voice && who != null) tell(id, "away", who.name + " not played while you're away");
            return;
        }
        if (!voice && type != 1) return;
        if (type == 1 && asks.noRoomFor(new String(b, 0, 8, StandardCharsets.US_ASCII))) return; // no tile for it: not even copied
        if (queued.get() >= MAX_QUEUED) {
            if (!saidBehind) {
                saidBehind = true;
                DebugLog.add(ctx, DebugLog.EVENT, "Room media: decoding fell " + MAX_QUEUED + " frames behind; frames dropped until it catches up");
            }
            return;
        }
        final byte[] f = java.util.Arrays.copyOf(b, len);
        queued.incrementAndGet();
        if (!decode.post(() -> { queued.decrementAndGet(); decoded(f, len); })) queued.decrementAndGet(); // (stopped)
    }

    /** The decoding thread: one friend's voice bit played, or a camera picture shown (onFrame let it through). */
    private void decoded(byte[] b, int len) {
        if (stopped || paused) return;
        String id = new String(b, 0, 8, StandardCharsets.US_ASCII);
        Person who = people.get(id);
        int type = b[8] & 0xFF;
        boolean voice = type == 2 || type == 4;
        if (voice) {
            // they talk: their tile is back to its opacity at once, whether or not their voice is played here (a phone
            // by this TV, People set to Cameras, six voices already); a mic that is on but silent doesn't count
            Tile t; synchronized (tiles) { t = tiles.get(id); }
            if (t != null && (type == 2 ? CameraPlace.talking(2, b, 10, len - 10) : CameraPlace.talking(4, b, 9, len - 9))) {
                t.spoke = SystemClock.uptimeMillis();
                if (t.faded) { t.faded = false; main.post(this::fade); }
            }
            String why = unheard(mode, who);
            if (why != null) { tell(id, why, nameOf(id, who) + " not played: " + why); return; }
            Voice v;
            synchronized (voices) {
                if (stopped) return; // a frame racing stop() must not open a decoder nobody closes
                v = voices.get(id);
                if (v == null) {
                    if (voices.size() >= 6) { tell(id, "six", who.name + " not played: six voices already"); return; } // plenty for one TV
                    voices.put(id, v = new Voice());
                }
            }
            try {
                if (type == 2) v.opus(b, 10, len - 10); else v.pcm(b, 9, len - 9, 16000);
            } catch (Exception e) {
                v.release(); // a sound output that won't open: skip this bit, the room link stays up
                v.problem = "its sound output didn't open (" + e + ")";
            }
            String p = v.problem;
            if (p != null) { v.problem = null; tell(id, p, who.name + ": " + p); }
            if (v.playing && !v.saidPlaying) { v.saidPlaying = true; tell(id, "playing", "playing " + who.name + (type == 2 ? " (Opus)" : " (PCM 16 kHz)") + ": sound comes out"); }
            if (v.silent && !v.saidSilent) { v.saidSilent = true; tell(id, "silent", who.name + " sends only silence (5 s of zeros: Android gives their app no sound)"); }
            if (v.behind && !v.saidBehind) { v.saidBehind = true; tell(id, "behind", who.name + " over 300 ms behind: bits skipped to catch up"); }
        } else if (who == null) {
            return;
        } else if (type == 1) {
            if ((mode & CAMERAS) == 0) return;
            Tile t;
            synchronized (tiles) { t = tiles.get(id); }
            if (t == null) { if (asks.ask(id)) main.post(() -> tileFor(id)); return; } // frames start once its picture is ready
            t.frame(b, len);
        }
    }

    // ---- voices ------------------------------------------------------------------------------------

    /** One person's voice: Opus decoder (when they send Opus) and their own AudioTrack (Android mixes them). */
    private static final class Voice {
        MediaCodec dec;
        AudioTrack track;
        VoiceFeed feed; // what goes into track (a new one with each track)
        int rate;
        final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        byte[] pcm = new byte[0];
        // for the event log (RoomMedia.tell): what went wrong last, what happened at least once, and what was said
        volatile String problem;
        volatile boolean playing, silent, behind; // playing: sound came out of its output (VoiceFeed.playing)
        boolean saidPlaying, saidSilent, saidBehind; // the decoding thread's only
        private long firstSound; // when the first bit was played (0: not yet)
        private boolean sound;   // anything but zeros so far

        private boolean retired; // let go for good (retire): a frame that took it before that opens nothing again

        private long retryAt, retryWait; // a decoder that broke is made again after a wait that doubles (0.5 s to 4 s)

        synchronized void opus(byte[] b, int off, int n) {
            if (retired) return;
            if (dec == null && SystemClock.elapsedRealtime() < retryAt) return; // (bits that can't be decoded: not a new decoder per packet)
            try {
                if (dec == null) {
                    MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 48000, 1);
                    ByteBuffer head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN);
                    head.put("OpusHead".getBytes(StandardCharsets.US_ASCII)).put((byte) 1).put((byte) 1).putShort((short) 0)
                            .putInt(48000).putShort((short) 0).put((byte) 0);
                    head.flip();
                    f.setByteBuffer("csd-0", head);
                    f.setByteBuffer("csd-1", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(0, 0L));
                    f.setByteBuffer("csd-2", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(0, 80_000_000L));
                    dec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS);
                    dec.configure(f, null, null, 0);
                    dec.start();
                }
                int i = dec.dequeueInputBuffer(5_000);
                if (i >= 0) {
                    ByteBuffer in = dec.getInputBuffer(i);
                    in.clear();
                    in.put(b, off, n);
                    dec.queueInputBuffer(i, 0, n, SystemClock.elapsedRealtimeNanos() / 1000, 0);
                }
                for (int o; (o = dec.dequeueOutputBuffer(info, 0)) != MediaCodec.INFO_TRY_AGAIN_LATER; ) {
                    if (o < 0) continue;
                    ByteBuffer out = dec.getOutputBuffer(o);
                    if (info.size > 0 && out != null) {
                        if (pcm.length < info.size) pcm = new byte[info.size];
                        out.position(info.offset);
                        out.get(pcm, 0, info.size);
                        play(pcm, 0, info.size, 48000);
                        retryWait = 0; // it decodes
                    }
                    dec.releaseOutputBuffer(o, false);
                }
            } catch (Exception e) {
                release(); // a broken decoder: start over, a little later each time it breaks again
                retryWait = retryWait == 0 ? 500 : Math.min(4000, retryWait * 2);
                retryAt = SystemClock.elapsedRealtime() + retryWait;
                problem = "can't be decoded (" + e + ")";
            }
        }

        synchronized void pcm(byte[] b, int off, int n, int r) { if (!retired) play(b, off, n & ~1, r); }

        /** 16-bit mono PCM to this person's own sound output (VoiceFeed decides what is queued, skipped, started). */
        private void play(byte[] b, int off, int n, int r) {
            if (track == null || rate != r) {
                if (track != null) track.release();
                rate = r;
                int min = AudioTrack.getMinBufferSize(r, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                final AudioTrack t = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(r).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(Math.max(min, r)) // 500 ms of room
                        .setTransferMode(AudioTrack.MODE_STREAM).build();
                track = t;
                feed = new VoiceFeed(new VoiceFeed.Out() {
                    @Override public int write(byte[] d, int o, int bytes) { return t.write(d, o, bytes, AudioTrack.WRITE_NON_BLOCKING); }
                    @Override public long head() { return t.getPlaybackHeadPosition(); }
                    @Override public int size(int frames) { return t.setBufferSizeInFrames(frames); }
                }, r, t.getBufferCapacityInFrames());
                t.play();
            }
            int did = feed.feed(b, off, n, SystemClock.uptimeMillis());
            if (feed.behind) behind = true;
            if (feed.playing) playing = true; // sound came out, not just written
            if (did == VoiceFeed.QUEUED) listen(b, off, n);
            else if (did == VoiceFeed.STUCK) {
                problem = feed.playing ? "its sound output stopped; opened again"
                        : "its sound output never started (nothing came out in over a second); opened again";
                closeTrack();
            } else if (did == VoiceFeed.DEAD) { // the sound device changed, the audio server restarted
                problem = "its sound output failed (" + feed.error + "); opened again";
                closeTrack();
            }
        }

        /** The sound output goes; the next bit opens a new one. */
        private void closeTrack() {
            try { if (track != null) track.release(); } catch (Exception ignored) { }
            track = null;
        }

        /**
         * Queued: is it sound at all? Five seconds of nothing but zeros is what Android gives an app whose mic it
         * silences (another app holds the mic, a call, the mic switched off): said once.
         */
        private void listen(byte[] b, int off, int n) {
            if (sound || silent) return;
            long now = SystemClock.uptimeMillis();
            if (firstSound == 0) firstSound = now;
            if (MicWatch.anySound(b, off, n)) { sound = true; return; }
            if (now - firstSound > MicWatch.QUIET_MS) silent = true;
        }

        /** Its decoder and sound output go; the next bit opens new ones (a broken one: start over). */
        synchronized void release() {
            try { if (dec != null) { dec.stop(); dec.release(); } } catch (Exception ignored) { }
            try { if (track != null) track.release(); } catch (Exception ignored) { }
            dec = null; track = null;
        }

        /**
         * For good: taken out of voices (stop, stepping away, People without voices, they left), on the decoding
         * thread (RoomMedia.retire). A frame that took it from the map before plays nothing and opens nothing after
         * this, where it made a decoder and a sound output no map held, never released, and played a moment of their
         * voice.
         */
        synchronized void retire() {
            retired = true;
            release();
        }
    }

    // ---- cameras -----------------------------------------------------------------------------------

    /**
     * One camera tile: a TextureView the VP8 decoder draws into, the name under it, a ring while they talk. Its
     * decoder is never given up on (TileDecode): one that failed to start or broke is made again with a later frame,
     * which then waits for that friend's next full picture (asked for). It is made on the decoders' thread (build),
     * never the main thread; one made for a surface that went meanwhile (the tile removed) is let go there.
     */
    private final class Tile implements TextureView.SurfaceTextureListener {
        final String id;
        final FrameLayout box;
        final TextView name;
        final GradientDrawable ring = new GradientDrawable();
        MediaCodec dec;          // guarded by this
        Surface out;             // the picture's surface while the view has one (guarded by this)
        final TileDecode state = new TileDecode(); // guarded by this
        long lastFrame = SystemClock.uptimeMillis();
        volatile long spoke;
        /** Over the game, faded to half while quiet (CameraPlace.alpha). */
        volatile boolean faded;
        final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

        Tile(String id, String label) {
            this.id = id;
            TextureView tv = new TextureView(ctx);
            tv.setSurfaceTextureListener(this);
            name = new TextView(ctx);
            name.setText(label);
            box = tileBox(tv, name, ring);
        }

        @Override public synchronized void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
            out = new Surface(st);
            state.surface(true);
            make(state.mayMake(SystemClock.uptimeMillis()));
        }
        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { }
        @Override public synchronized boolean onSurfaceTextureDestroyed(SurfaceTexture st) { close(); return true; }
        @Override public void onSurfaceTextureUpdated(SurfaceTexture st) { }

        /** Under the tile's lock: try n (TileDecode.mayMake; 0: none) makes the decoder on the decoders' thread. */
        private void make(final int n) {
            if (n == 0) return;
            final Surface s = out;
            if (!build.post(() -> build(n, s))) state.made(n, false); // (stopped: no thread to make it on)
        }

        /**
         * The decoders' thread: the decoder for try n, made into the picture's surface s; then its first full picture
         * is asked for. Taken only if the try is still this tile's (TileDecode.made), else let go here.
         */
        private void build(int n, Surface s) {
            MediaCodec d = null;
            try {
                MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_VP8, 320, 240);
                // Android's own software VP8 decoder: tiny pictures, and the TV's hardware one is busy with the game
                // (before Android 10 the same software decoder has its older name; only then whatever the device lists first)
                try { d = MediaCodec.createByCodecName("c2.android.vp8.decoder"); }
                catch (Exception e) {
                    try { d = MediaCodec.createByCodecName("OMX.google.vp8.decoder"); }
                    catch (Exception e2) { d = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_VP8); }
                }
                d.configure(f, s, null, 0);
                d.start();
            } catch (Exception e) {
                if (d != null) try { d.release(); } catch (Exception ignored) { }
                d = null;
                android.util.Log.w("ArcadeTV", "camera tile decoder: " + e); // (made again with a later frame)
            }
            boolean taken;
            synchronized (this) {
                taken = state.made(n, d != null);
                if (taken) dec = d;
            }
            if (taken) { ask(id); return; } // its first full picture now
            if (d != null) { // its surface went meanwhile (the tile removed, or a newer surface): not this tile's now
                try { d.stop(); } catch (Exception ignored) { }
                try { d.release(); } catch (Exception ignored) { }
            }
        }

        synchronized void frame(byte[] b, int len) {
            long now = SystemClock.uptimeMillis();
            lastFrame = now;
            boolean isKey = b[9] == 1;
            switch (state.frame(isKey, now)) {
                case TileDecode.MAKE: make(state.making()); return; // (made on the decoders' thread)
                case TileDecode.WAIT_KEY: ask(id); return; // wait for a keyframe (asked for; the phone page sends one every 2 s)
                case TileDecode.FEED: break;
                default: return;
            }
            try {
                int i = dec.dequeueInputBuffer(5_000);
                if (i >= 0) {
                    ByteBuffer in = dec.getInputBuffer(i);
                    in.clear();
                    in.put(b, 10, len - 10);
                    dec.queueInputBuffer(i, 0, len - 10, SystemClock.elapsedRealtimeNanos() / 1000,
                            isKey ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                }
                for (int o; (o = dec.dequeueOutputBuffer(info, 0)) != MediaCodec.INFO_TRY_AGAIN_LATER; ) {
                    if (o >= 0) dec.releaseOutputBuffer(o, true);
                }
            } catch (Exception e) {
                // broken (or found released): let go; a later frame makes it again and waits for a full picture
                letGo();
                state.broke();
                android.util.Log.w("ArcadeTV", "camera tile: " + e);
            }
        }

        private void letGo() { letGo(null); }

        /** then (may be null): the surface it drew on, released once the decoder has stopped (never under it). */
        private void letGo(final Surface then) {
            MediaCodec d = dec;
            dec = null;
            if (d == null) { if (then != null) then.release(); return; }
            final MediaCodec gone = d;
            final Runnable end = () -> {
                try { gone.stop(); } catch (Exception ignored) { } // (a broken one may refuse to stop: released all the same)
                try { gone.release(); } catch (Exception ignored) { }
                if (then != null) then.release();
            };
            // on the thread that makes them (a stop can take a while; never on the main thread), in order with the next one made
            if (Thread.currentThread() == build.getLooper().getThread() || !build.post(end)) end.run();
        }

        synchronized void close() {
            state.surface(false);
            Surface s = out;
            out = null;
            letGo(s);
        }
    }

    /** A camera tile's box: the picture (256 x 192), the name at its bottom-left, the talking ring, round corners. */
    private FrameLayout tileBox(View picture, TextView name, GradientDrawable ring) {
        FrameLayout b = new FrameLayout(ctx);
        int w = Math.round(256 * k), h = Math.round(192 * k);
        b.addView(picture, new FrameLayout.LayoutParams(w, h));
        name.setTextColor(Color.WHITE);
        name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 20 * k);
        name.setSingleLine(true);
        name.setPadding(Math.round(10 * k), Math.round(4 * k), Math.round(10 * k), Math.round(4 * k));
        name.setBackgroundColor(0x99000000);
        b.addView(name, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START));
        View edge = new View(ctx);
        ring.setCornerRadius(10 * k);
        ring.setStroke(Math.round(4 * k), 0x00000000);
        edge.setBackground(ring);
        b.addView(edge, new FrameLayout.LayoutParams(w, h));
        b.setClipToOutline(true);
        b.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 10 * k); }
        });
        return b;
    }

    /** At most this many friends' cameras at once ("You" comes on top). */
    static final int MAX_TILES = 4;

    /**
     * The cameras are full: which tile gives way to a newcomer, or null for none. Someone who isn't by this TV (a friend
     * elsewhere, whom these tiles are the only way to see) takes the place of the phone by this TV shown longest; a phone
     * by this TV pushes nobody out (its people are in the room anyway). By this TV means it scanned this TV's own code
     * (Person.here): on a guest TV, or a phone, a phone by the host's TV is someone seen only here. shown: the
     * tiles' media ids, oldest first, each with its person (null: gone from the room).
     */
    static String giveWay(Map<String, Person> shown, Person newcomer, int max) {
        if (shown.size() < max || newcomer.here) return null;
        for (Map.Entry<String, Person> e : shown.entrySet()) if (e.getValue() != null && e.getValue().here) return e.getKey();
        return null;
    }

    /** Main thread: a tile for this camera, when there is room (TileAsks: told either way). */
    private void tileFor(String id) {
        int round = asks.round();
        boolean made = makeTile(id);
        asks.answered(id, made, round);
        if (made) again(); // one more: places and sizes again
    }

    private boolean makeTile(String id) {
        if (stopped || (mode & CAMERAS) == 0) return false;
        Person who = people.get(id);
        if (who == null) return false;
        synchronized (tiles) {
            if (tiles.containsKey(id)) return true;
            if (tiles.size() >= MAX_TILES) {
                Map<String, Person> shown = new java.util.LinkedHashMap<>();
                for (String s : tiles.keySet()) shown.put(s, people.get(s));
                String out = giveWay(shown, who, MAX_TILES);
                if (out == null) return false;
                dropTile(out);
            }
            Tile t = new Tile(id, who.name);
            tiles.put(id, t);
            layer.addView(t.box, new FrameLayout.LayoutParams(Math.round(CameraPlace.TILE_W * k), Math.round(CameraPlace.TILE_H * k),
                    Gravity.TOP | Gravity.START));
            t.box.setAlpha(0f); // (shown once placed: the host places it now)
        }
        return true;
    }

    /** Main thread, tiles locked. */
    private void dropTile(String id) {
        Tile t = tiles.remove(id);
        if (t == null) return;
        asks.changed(); // (room for a camera turned away)
        layer.removeView(t.box); // its TextureView's surface goes away -> decoder closed
        t.close();
        main.post(this::again);
    }

    /**
     * Every 300 ms: cameras that stopped (turned off, phone locked) go away; a ring shows who's talking; over the game
     * a quiet camera fades (fade).
     */
    private final Runnable sweep = new Runnable() {
        @Override public void run() {
            long now = SystemClock.uptimeMillis();
            synchronized (tiles) {
                for (String id : tiles.keySet().toArray(new String[0])) {
                    Tile t = tiles.get(id);
                    if (now - t.lastFrame > 3000) { dropTile(id); continue; }
                    t.ring.setStroke(Math.round(4 * k), now - t.spoke < 600 ? Look.GREEN : 0x00000000);
                }
            }
            fade();
            if (!stopped) main.postDelayed(this, 300);
        }
    };
}
