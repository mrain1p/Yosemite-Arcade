package com.yosemite.arcade;

import androidx.webkit.JavaScriptReplyProxy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The website view's message bridge (the page's {@code ArcadeTV} object), as one table: each kind of message the
 * pages send, who may send it, and what it does. Review 2026-12-08, WL-C6 (it was prefix strings, each with its own
 * trust check) and WL-D14.
 *
 * The rule: only {@code hello} is taken from a frame that isn't on one of the server's own addresses (padshim.js needs
 * it in every frame for controllers, and it only gets pad snapshots back). Everything else comes from the server only,
 * and what tv.js sends (it runs in the main frame only: the game's sound, toobig, edit, sound cues) from its main frame
 * too. A kind not in the table is dropped. A message is "kind" or "kind:the rest"; an in-browser game's sound comes
 * as binary data ({@link #PCM}). The main thread only (WebView calls the listener there).
 */
final class PageBridge {

    /** Who may send a kind. */
    enum From {
        /** Any frame of any page (hello only). */
        ANY_FRAME,
        /** A frame on one of the server's own addresses. */
        SERVER,
        /** The main frame, on one of the server's own addresses. */
        SERVER_MAIN_FRAME
    }

    /** What arrived: the part after "kind:" (or the binary data) and the frame's reply channel. */
    static final class Message {
        final String text;
        final byte[] data;
        final JavaScriptReplyProxy reply;
        Message(String text, byte[] data, JavaScriptReplyProxy reply) { this.text = text; this.data = data; this.reply = reply; }
    }

    interface Handler { void on(Message m); }

    /** The pads' state now, for a frame that just said hello. */
    interface Snapshot { String json(); }

    /** The kind binary data comes as: an in-browser game's sound (tv.js, PageAudio). */
    static final String PCM = "pcm";

    private static final class Kind {
        final From from;
        final Handler handler;
        Kind(From from, Handler handler) { this.from = from; this.handler = handler; }
    }

    private final Map<String, Kind> kinds = new LinkedHashMap<>();
    private final List<JavaScriptReplyProxy> frames = new ArrayList<>();

    /** hello registers the frame for the pads' state (pad snapshots, nothing else) and sends it the state now. */
    PageBridge(Snapshot pads) {
        on("hello", From.ANY_FRAME, m -> {
            if (m.reply == null) return;
            synchronized (frames) { if (!frames.contains(m.reply)) frames.add(m.reply); }
            m.reply.postMessage(pads.json());
        });
    }

    /** Adds a kind to the table. */
    PageBridge on(String kind, From from, Handler handler) {
        kinds.put(kind, new Kind(from, handler));
        return this;
    }

    /** The kinds in the table and who may send each (for the event log and the tests). */
    Map<String, From> table() {
        Map<String, From> out = new LinkedHashMap<>();
        for (Map.Entry<String, Kind> e : kinds.entrySet()) out.put(e.getKey(), e.getValue().from);
        return out;
    }

    /** Whether a sender may send a kind of this trust. */
    static boolean allowed(From from, boolean onServer, boolean mainFrame) {
        switch (from) {
            case ANY_FRAME: return true;
            case SERVER: return onServer;
            case SERVER_MAIN_FRAME: return onServer && mainFrame;
            default: return false;
        }
    }

    /** A text message's kind: "rumble:0:200:1:0" is rumble, "hello" is hello. */
    static String kindOf(String text) {
        if (text == null) return null;
        int colon = text.indexOf(':');
        return colon < 0 ? text : text.substring(0, colon);
    }

    /**
     * One message from a frame. Returns whether it was taken: false for a kind not in the table, or one this sender
     * may not send.
     */
    boolean deliver(String text, byte[] data, boolean onServer, boolean mainFrame, JavaScriptReplyProxy reply) {
        String kind = data != null ? PCM : kindOf(text);
        Kind k = kind == null ? null : kinds.get(kind);
        if (k == null || !allowed(k.from, onServer, mainFrame)) return false;
        String rest = data != null || text.length() == kind.length() ? "" : text.substring(kind.length() + 1);
        k.handler.on(new Message(rest, data, reply));
        return true;
    }

    /** The pads' state to every frame that said hello. Any thread. */
    void send(String json) {
        synchronized (frames) {
            for (JavaScriptReplyProxy f : frames) {
                try { f.postMessage(json); } catch (Exception ignored) { /* the frame went away */ }
            }
        }
    }

    /** A new page (or no view): its frames say hello again. */
    void forgetFrames() {
        synchronized (frames) { frames.clear(); }
    }

    /**
     * A rumble message's "slot:ms:strong:weak", or null when it isn't one (dropped; the caller may say so in the
     * event log rather than swallow it).
     */
    /**
     * tv.js's "speed" message ("<frames a second x10>:<steps>"): how fast an in-browser game really ran, the middle
     * value of its 2 s steps. null when it isn't one.
     */
    static int[] speed(String text) {
        String[] f = text == null ? new String[0] : text.split(":");
        if (f.length != 2) return null;
        try {
            int fps10 = Integer.parseInt(f[0]), steps = Integer.parseInt(f[1]);
            return fps10 > 0 && fps10 < 5000 && steps > 0 ? new int[] { fps10, steps } : null;
        } catch (NumberFormatException e) { return null; }
    }

    /**
     * The game ran below full speed on this device: under 45 frames a second over a minute of play or more. Consoles
     * run at 60 or 50; between 45 and 60 a game may be a 50-a-second one at full speed, so nothing is said there.
     */
    static boolean belowFullSpeed(int fps10, int steps) { return steps >= 30 && fps10 > 0 && fps10 < 450; }

    static float[] rumble(String text) {
        String[] f = text == null ? new String[0] : text.split(":");
        if (f.length < 4) return null;
        try {
            return new float[]{Integer.parseInt(f[0]), Integer.parseInt(f[1]), Float.parseFloat(f[2]), Float.parseFloat(f[3])};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
