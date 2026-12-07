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
import android.widget.LinearLayout;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Others' voices and cameras from the stream server's room, played on the TV: voices through the TV's
 * speakers, cameras as small tiles in the top-right corner of the game.
 *
 * Room media frames (Webstation): [8-byte media id][type][...]: 1 VP8 video ([9] = 1 on a keyframe, data from
 * [10]), 2 Opus 48 kHz mono ([9] = 0, data from [10]), 3 video config, 4 PCM16 16 kHz mono (data from [9]).
 *
 * Voices of people in this room (Yosemite Arcade's phone page opened from the TV's own QR) are NOT played: they're
 * sitting next to the TV, and their phone mics would send the TV's sound straight back as an echo.
 */
final class RoomMedia {
    static final int VOICES = 1, CAMERAS = 2;

    /** One person in the room, as the room's state tells us. */
    static final class Person {
        // local: by some TV of ours (its voice isn't played); scanned: scanned this TV's own code (works its menu;
        // in the room with us, so its camera gives way to a friend elsewhere, giveWay)
        final String name; final boolean local, scanned;
        Person(String name, boolean local, boolean scanned) { this.name = name; this.local = local; this.scanned = scanned; }
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LinearLayout column;
    private final float k;
    private volatile int mode;
    private volatile Map<String, Person> people = new HashMap<>(); // media id -> person
    private final Map<String, Voice> voices = new HashMap<>();     // guarded by itself
    private final Map<String, Tile> tiles = new java.util.LinkedHashMap<>(); // oldest first; guarded by itself
    private volatile boolean stopped;
    /** The player stepped away from the game (a phone's 2-minute wait): nothing is played or shown meanwhile. */
    private volatile boolean paused;
    /** Asks a friend's camera (by media id) for a full picture (RoomLink.wantKey, which keeps it to once a second). */
    private volatile java.util.function.Consumer<String> asker;

    /** Who asks a friend's camera for a full picture: a tile waiting for its first picture shows sooner. */
    void asker(java.util.function.Consumer<String> a) { asker = a; }

    private void ask(String id) {
        java.util.function.Consumer<String> a = asker;
        if (a != null && !stopped && !paused) a.accept(id);
    }

    RoomMedia(Context ctx, FrameLayout root, float k, int mode) {
        this.ctx = ctx;
        this.k = k;
        this.mode = mode;
        column = new LinearLayout(ctx);
        column.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        lp.setMargins(0, Math.round(28 * k), Math.round(32 * k), 0);
        root.addView(column, lp);
        main.postDelayed(sweep, 1000);
    }

    /** Where the camera tiles go: null = the top-right corner, as on a TV; else a row in this box (px of the root). */
    private android.graphics.Rect box;

    /**
     * A phone held upright: the tiles in a row in the free room above the game's picture, as big as it allows
     * (a box too small for them leaves them in the corner). Main thread.
     */
    void place(android.graphics.Rect r) {
        if ((r == null ? box == null : r.equals(box)) && Device.height(ctx) == arrangedH) return; // (turned: the corner fits again)
        box = r == null ? null : new android.graphics.Rect(r);
        arrange();
    }

    /** The screen's height the tiles were last arranged for (px). */
    private int arrangedH;

    /**
     * How much the corner column is shrunk so its n tiles (k: px per design px) end above the bottom of a screen
     * height px high: 1 when they fit, as they always do on a TV (five tiles, "You" and four friends, on 1080); less
     * on a phone held sideways, whose screen is under 900 design px high.
     */
    static float cornerScale(int n, float k, float height) {
        float column = n * 192 * k + (n - 1) * 14 * k, room = height - 28 * k;
        return n <= 0 || column <= room ? 1f : Math.max(0.1f, room / column);
    }

    /** Main thread: the tiles where place() said, at the size that fits there. */
    private void arrange() {
        arrangedH = Device.height(ctx);
        int n;
        synchronized (tiles) { n = Math.max(1, tiles.size() + (selfBox != null && selfBox.getParent() != null ? 1 : 0)); }
        float gap = 14 * k, tw = 256 * k, th = 192 * k;
        float s = box == null ? 1f : Math.min(Math.min((box.height() - 2 * gap) / th, (box.width() - (n + 1) * gap) / (n * tw)), 3f);
        boolean row = box != null && th * s >= 90; // smaller than that, the corner is better
        column.setOrientation(row ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        for (int i = 0; i < column.getChildCount(); i++) {
            LinearLayout.LayoutParams t = (LinearLayout.LayoutParams) column.getChildAt(i).getLayoutParams();
            t.bottomMargin = row ? 0 : Math.round(gap);
            t.rightMargin = row && i < column.getChildCount() - 1 ? Math.round(gap) : 0;
        }
        FrameLayout.LayoutParams lp;
        if (row) {
            // its own size, unscaled (the scale shrinks it after): measured against the screen it would squeeze the last tile
            lp = new FrameLayout.LayoutParams(Math.round(n * tw + (n - 1) * gap), Math.round(th), Gravity.TOP | Gravity.START);
            lp.leftMargin = Math.round(box.left + (box.width() - (n * tw + (n - 1) * gap) * s) / 2);
            lp.topMargin = Math.round(box.top + (box.height() - th * s) / 2);
        } else {
            s = cornerScale(n, k, arrangedH); // shrunk toward the corner when the column would run off the bottom
            lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            lp.setMargins(0, Math.round(28 * k), Math.round(32 * k), 0);
        }
        column.setPivotX(row ? 0 : tw); // the corner column keeps its right edge
        column.setPivotY(0);
        column.setScaleX(s);
        column.setScaleY(s);
        column.setLayoutParams(lp);
    }

    /** Your own picture of yourself ("You"), first among the tiles; null when there is none. Main thread. */
    private FrameLayout selfBox;

    /**
     * Your camera is on (a phone, or a TV with a USB webcam): your own picture as the first tile, labelled "You", in
     * the same box as a friend's (on a TV, the top of the corner column); null takes it away. Main thread.
     */
    void self(View picture) {
        if (selfBox != null) {
            column.removeView(selfBox);
            selfBox = null;
        }
        if (picture != null && !stopped) {
            TextView name = new TextView(ctx);
            name.setText("You");
            selfBox = tileBox(picture, name, new GradientDrawable());
        }
        showSelf();
        arrange();
    }

    /**
     * Main thread: "You" shows while cameras are shown (the People on the TV setting), like the friends' tiles, and
     * comes back with them. Only the view comes and goes: what the camera captures and sends stays as it is
     * (LocalMedia.SelfTexture), so the others see no gap.
     */
    private void showSelf() {
        if (selfBox == null) return;
        boolean want = !stopped && (mode & CAMERAS) != 0, shown = selfBox.getParent() != null;
        if (want == shown) return;
        if (want) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Math.round(14 * k);
            column.addView(selfBox, 0, lp);
        } else column.removeView(selfBox);
        arrange();
    }

    void setMode(int m) {
        mode = m;
        if ((m & VOICES) == 0) synchronized (voices) { for (Voice v : voices.values()) v.release(); voices.clear(); }
        if ((m & CAMERAS) == 0) main.post(() -> { synchronized (tiles) { for (String id : tiles.keySet().toArray(new String[0])) dropTile(id); } });
        main.post(this::showSelf);
    }

    /** Who's in the room now (media id -> person). Any thread. */
    /** This person's phone scanned this TV's own code, not another TV's (RoomLink.scannedHere). Any thread. */
    boolean scannedHere(String mediaId) {
        Person p = people.get(mediaId);
        return p != null && p.scanned;
    }

    void setPeople(Map<String, Person> p) {
        people = p;
        synchronized (voices) {
            for (String id : voices.keySet().toArray(new String[0])) {
                Person who = p.get(id);
                if (who == null || who.local) voices.remove(id).release();
            }
        }
        main.post(() -> {
            synchronized (tiles) {
                for (String id : tiles.keySet().toArray(new String[0])) {
                    Person who = p.get(id);
                    if (who == null) dropTile(id); else tiles.get(id).name.setText(who.name);
                }
            }
        });
    }

    void stop() {
        stopped = true;
        main.removeCallbacksAndMessages(null);
        synchronized (voices) { for (Voice v : voices.values()) v.release(); voices.clear(); }
        main.post(() -> {
            synchronized (tiles) { for (String id : tiles.keySet().toArray(new String[0])) dropTile(id); }
            if (selfBox != null) { column.removeView(selfBox); selfBox = null; }
        });
    }

    /**
     * The player stepped away (true): friends' voices are let go and their frames dropped, so their tiles go by
     * themselves; back (false): they come again with the next frames. Main thread.
     */
    void pause(boolean on) {
        paused = on;
        if (on) synchronized (voices) { for (Voice v : voices.values()) v.release(); voices.clear(); }
    }

    /** A media frame from the room socket (its reader thread; the buffer is reused after this returns). */
    void onFrame(byte[] b, int len) {
        if (stopped || paused || len < 10) return;
        String id = new String(b, 0, 8, StandardCharsets.US_ASCII);
        Person who = people.get(id);
        if (who == null) return;
        int type = b[8] & 0xFF;
        if (type == 2 || type == 4) {
            if ((mode & VOICES) == 0 || who.local) return;
            Voice v;
            synchronized (voices) {
                if (stopped) return; // a frame racing stop() must not open a decoder nobody closes
                v = voices.get(id);
                if (v == null) {
                    if (voices.size() >= 6) return; // six people talking at once is plenty for one TV
                    voices.put(id, v = new Voice());
                }
            }
            try {
                if (type == 2) v.opus(b, 10, len - 10); else v.pcm(b, 9, len - 9, 16000);
            } catch (Exception e) {
                v.release(); // a sound output that won't open: skip this bit, the room link stays up
            }
            Tile t; synchronized (tiles) { t = tiles.get(id); }
            if (t != null) t.spoke = SystemClock.uptimeMillis();
        } else if (type == 1) {
            if ((mode & CAMERAS) == 0) return;
            Tile t;
            synchronized (tiles) { t = tiles.get(id); }
            if (t == null) { main.post(() -> tileFor(id)); return; } // frames start once its picture is ready
            t.frame(b, len);
        }
    }

    // ---- voices ------------------------------------------------------------------------------------

    /** One person's voice: Opus decoder (when they send Opus) and their own AudioTrack (Android mixes them). */
    private static final class Voice {
        MediaCodec dec;
        AudioTrack track;
        int rate;
        long written;
        final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        byte[] pcm = new byte[0];

        synchronized void opus(byte[] b, int off, int n) {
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
                    }
                    dec.releaseOutputBuffer(o, false);
                }
            } catch (Exception e) {
                release(); // a broken decoder: start over with the next packet
            }
        }

        synchronized void pcm(byte[] b, int off, int n, int r) { play(b, off, n & ~1, r); }

        /** 16-bit mono PCM: a small cushion when the queue ran dry, and never more than 300 ms behind. */
        private void play(byte[] b, int off, int n, int r) {
            if (track == null || rate != r) {
                if (track != null) track.release();
                rate = r;
                int min = AudioTrack.getMinBufferSize(r, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(r).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(Math.max(min, r)) // 500 ms of room
                        .setTransferMode(AudioTrack.MODE_STREAM).build();
                written = 0;
                track.play();
            }
            long queued = written - (track.getPlaybackHeadPosition() & 0xFFFFFFFFL);
            if (queued > r * 3L / 10) return; // too far behind: skip this bit
            if (queued < r / 50) { // ran dry (or the first words): 60 ms of quiet first, so it doesn't stutter
                byte[] quiet = new byte[r * 6 / 100 * 2];
                written += track.write(quiet, 0, quiet.length, AudioTrack.WRITE_NON_BLOCKING) / 2;
            }
            int w = track.write(b, off, n, AudioTrack.WRITE_NON_BLOCKING);
            if (w > 0) written += w / 2;
        }

        synchronized void release() {
            try { if (dec != null) { dec.stop(); dec.release(); } } catch (Exception ignored) { }
            try { if (track != null) track.release(); } catch (Exception ignored) { }
            dec = null; track = null;
        }
    }

    // ---- cameras -----------------------------------------------------------------------------------

    /**
     * One camera tile: a TextureView the VP8 decoder draws into, the name under it, a ring while they talk. Its
     * decoder is never given up on (TileDecode): one that failed to start or broke is made again with a later frame,
     * which then waits for that friend's next full picture (asked for).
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
            if (state.mayMake(SystemClock.uptimeMillis())) make();
        }
        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { }
        @Override public synchronized boolean onSurfaceTextureDestroyed(SurfaceTexture st) { close(); return true; }
        @Override public void onSurfaceTextureUpdated(SurfaceTexture st) { }

        /** The decoder, made (again) into the picture's surface; then its first full picture is asked for. */
        private void make() {
            MediaCodec d = null;
            try {
                MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_VP8, 320, 240);
                // Android's own software VP8 decoder: tiny pictures, and the TV's hardware one is busy with the game
                try { d = MediaCodec.createByCodecName("c2.android.vp8.decoder"); }
                catch (Exception e) { d = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_VP8); }
                d.configure(f, out, null, 0);
                d.start();
                dec = d;
                state.made(true);
            } catch (Exception e) {
                if (d != null) try { d.release(); } catch (Exception ignored) { }
                dec = null;
                state.made(false); // made again with a later frame
                android.util.Log.w("ArcadeTV", "camera tile decoder: " + e);
                return;
            }
            ask(id); // its first full picture now
        }

        /** Main thread: a later frame found no decoder: made again, if the picture is still there. */
        synchronized void remake() {
            if (out != null && !state.hasDecoder()) make();
        }

        synchronized void frame(byte[] b, int len) {
            long now = SystemClock.uptimeMillis();
            lastFrame = now;
            boolean isKey = b[9] == 1;
            switch (state.frame(isKey, now)) {
                case TileDecode.MAKE: main.post(this::remake); return; // (made off the room's reader)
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

        private void letGo() {
            MediaCodec d = dec;
            dec = null;
            if (d == null) return;
            try { d.stop(); } catch (Exception ignored) { } // (a broken one may refuse to stop: released all the same)
            try { d.release(); } catch (Exception ignored) { }
        }

        synchronized void close() {
            state.surface(false);
            letGo();
            if (out != null) out.release();
            out = null;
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
     * (Person.scanned): on a guest TV, or a phone, a phone by the host's TV is someone seen only here. shown: the
     * tiles' media ids, oldest first, each with its person (null: gone from the room).
     */
    static String giveWay(Map<String, Person> shown, Person newcomer, int max) {
        if (shown.size() < max || newcomer.scanned) return null;
        for (Map.Entry<String, Person> e : shown.entrySet()) if (e.getValue() != null && e.getValue().scanned) return e.getKey();
        return null;
    }

    private void tileFor(String id) {
        if (stopped || (mode & CAMERAS) == 0) return;
        Person who = people.get(id);
        if (who == null) return;
        synchronized (tiles) {
            if (tiles.containsKey(id)) return;
            if (tiles.size() >= MAX_TILES) {
                Map<String, Person> shown = new java.util.LinkedHashMap<>();
                for (String s : tiles.keySet()) shown.put(s, people.get(s));
                String out = giveWay(shown, who, MAX_TILES);
                if (out == null) return;
                dropTile(out);
            }
            Tile t = new Tile(id, who.name);
            tiles.put(id, t);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Math.round(14 * k);
            column.addView(t.box, lp);
        }
        arrange(); // one more: sizes again
    }

    /** Main thread, tiles locked. */
    private void dropTile(String id) {
        Tile t = tiles.remove(id);
        if (t == null) return;
        column.removeView(t.box); // its TextureView's surface goes away -> decoder closed
        t.close();
        main.post(this::arrange);
    }

    /** Once a second: cameras that stopped (turned off, phone locked) go away; a ring shows who's talking. */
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
            if (!stopped) main.postDelayed(this, 300);
        }
    };
}
