package com.yosemite.arcade;

import android.os.Process;
import android.util.Base64;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.concurrent.LinkedBlockingDeque;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * A small websocket client (RFC 6455) for the Selkies stream: one reading thread (high priority),
 * one writing thread fed by a queue so senders (controller input, frame acks, the menu) never block
 * on the network. No extra libraries. An owner keeps one connection at a time ({@link WsSlot}).
 *
 * At home the TCP connection can go straight to the NAS (connectHost) while TLS still checks the
 * certificate for the real name (tlsHost): no detour through the router.
 */
final class SelkiesSocket {

    interface Listener {
        void onOpen(String protocol);
        void onText(String text);
        /** Binary message; data is reused for the next message: copy what you keep. */
        void onBinary(byte[] data, int len);
        void onClosed(String why);
        /** A pong to pingTimed (reading thread): the round trip, ns. */
        default void onPong(long roundTripNs) { }
    }

    private final Listener listener;
    // (a deque: a pong goes first, ahead of a backlog of voice and camera frames)
    private final LinkedBlockingDeque<Object> outbox = new LinkedBlockingDeque<>();
    private final SecureRandom random = new SecureRandom();
    private volatile Socket socket;
    private volatile boolean closed;
    /** Who ended this socket first: close() (the owner: no onClosed then) or the reader (onClosed, once). SP-D7/D9 */
    private final java.util.concurrent.atomic.AtomicBoolean ended = new java.util.concurrent.atomic.AtomicBoolean();
    private volatile boolean open; // the handshake is done: what is sent goes out
    private Thread reader, writer;
    volatile long bytesIn;
    /** The bytes of the binary messages this socket has handed over (frame acks carry it, as the web client's do). */
    volatile long binaryIn;
    /** Give up when nothing at all arrives for this long (0 = wait forever). A live stream is never silent. */
    volatile int silenceTimeoutMs;
    /**
     * A connection whose server keeps it alive with pings (the stream server's room: every 20 s) and answers ours: once
     * a ping or pong came, this much silence (ms) means it is dead and it closes, where a half-open one (Wi-Fi gone, no
     * reset) would otherwise wait forever. 0: never. Set before connect.
     */
    volatile int aliveMs;
    private boolean alive; // (the reading thread's)
    /** More request header lines for the handshake, each ending in \r\n (a sign-in cookie, say). */
    volatile String extraHeaders;
    /**
     * The network this connection goes over (bound before it connects: a phone's game stream, StreamNet); null:
     * whatever is the default at connect. Set before connect.
     */
    volatile android.net.Network network;

    /** The biggest whole message taken; anything bigger ends the connection. The room's frames are small (RM-D11). */
    volatile int maxMessage = 24 << 20;

    SelkiesSocket(Listener listener) { this.listener = listener; }

    /**
     * Connects to `path` on a route's server, on a background thread: TCP to the route's next host (its direct route
     * the first time, at home), TLS and the Host header for its real name. A null route (an address with no host) ends
     * at once with onClosed, like any connection that can't be made. Returns where TCP goes (null: nowhere).
     */
    String connect(WsRoute route, String path, String[] protocols) {
        if (route == null) {
            connect(null, 0, null, null, path, protocols, null);
            return null;
        }
        String tcp = route.next();
        connect(tcp, route.tcpPort(), route.tls ? route.host : null, route.hostHeader(), path, protocols, route.origin);
        return tcp;
    }

    /** The stream socket's subprotocols for a seat's token (the web client's: "selkies" and the token, base64url). */
    static String[] streamProtocols(String token) {
        String b64 = Base64.encodeToString(token.getBytes(StandardCharsets.UTF_8), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        return new String[]{"selkies", "selkies.token." + b64};
    }

    /** The stream socket's path on a stream seat (its station, "/streaming" or a seat's own). */
    static String streamPath(String station) { return station + "/stream/api/websockets"; }

    /**
     * Connects on a background thread. connectHost/port: where TCP goes; tlsHost: the name for TLS and
     * the Host header (null for plain ws).
     */
    void connect(final String connectHost, final int port, final String tlsHost, final String hostHeader,
                 final String path, final String[] protocols, final String origin) {
        reader = new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
            String why = "closed";
            try {
                if (connectHost == null) throw new IOException("no address");
                Socket s = new Socket();
                s.setTcpNoDelay(true);
                s.setReceiveBufferSize(1 << 20);
                android.net.Network net = network;
                // (a network gone meanwhile: the default's then, so the try isn't wasted)
                if (net != null) try { net.bindSocket(s); } catch (IOException gone) { net = null; network = null; }
                s.connect(net != null ? new InetSocketAddress(net.getByName(connectHost), port) // (its own DNS too)
                        : new InetSocketAddress(connectHost, port), 5000);
                s.setSoTimeout(HANDSHAKE_MS); // the TLS and websocket handshakes can't hang forever
                if (tlsHost != null) {
                    SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                            .createSocket(s, tlsHost, port, true);
                    ssl.startHandshake();
                    if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(tlsHost, ssl.getSession())) {
                        ssl.close();
                        throw new IOException("certificate isn't for " + tlsHost);
                    }
                    s = ssl;
                }
                socket = s;
                if (closed) { s.close(); return; }
                final Socket made = s;
                InputStream in = new BufferedInputStream(new QuietRead(s.getInputStream(), new QuietRead.Limit() {
                    @Override public int ms() { return limit(); }
                    @Override public void waitFor(int ms) throws IOException { made.setSoTimeout(ms); }
                }), 1 << 16);
                OutputStream out = new BufferedOutputStream(s.getOutputStream(), 1 << 14);
                String protocol = handshake(in, out, hostHeader, path, protocols, origin);
                s.setSoTimeout(silenceTimeoutMs);
                if (closed) return;
                startWriter(out);
                open = true;
                listener.onOpen(protocol);
                readLoop(new DataInputStream(in));
            } catch (java.net.SocketTimeoutException e) {
                why = "the server went silent";
            } catch (Exception e) {
                why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            } catch (OutOfMemoryError e) {
                why = "a message too big to hold";
            } finally {
                closeQuietly();
                if (ended.compareAndSet(false, true)) { closed = true; listener.onClosed(why); }
            }
        }, "arcade-stream-net");
        reader.start();
    }

    void sendText(String text) {
        if (!closed) outbox.offer(text);
    }

    /** A websocket ping (the server answers with a pong), first in line: with aliveMs, a dead connection shows. */
    void ping() {
        if (open && !closed) outbox.offerFirst(new byte[] { (byte) 0x89, 0 });
    }

    /**
     * A ping carrying the time it was queued (first in line), for NetDelay: its pong echoes it and reaches onPong. It
     * goes out as ping() does, a prepared control frame: the writer takes no other kind of message for it.
     */
    void pingTimed() {
        if (!open || closed) return;
        long t = System.nanoTime();
        byte[] f = new byte[10];
        f[0] = (byte) 0x89; f[1] = 8;
        for (int i = 0; i < 8; i++) f[2 + i] = (byte) (t >>> (56 - 8 * i));
        outbox.offerFirst(f);
    }

    /**
     * A new silence limit, also on a connection already open. The read already waiting keeps the wait it began with
     * (a socket's timeout counts only for reads begun after it was set): when that one runs out, QuietRead asks the
     * limit again, so a limit lifted meanwhile is never "the server went silent".
     */
    void setSilence(int ms) {
        silenceTimeoutMs = ms;
        Socket s = socket;
        if (s != null) try { s.setSoTimeout(ms); } catch (IOException ignored) { }
    }

    private static final int HANDSHAKE_MS = 10_000;

    /** The silence limit in force now (ms; 0: none), asked on the reading thread. */
    private int limit() { return !open ? HANDSHAKE_MS : alive ? aliveMs : silenceTimeoutMs; }

    /**
     * The socket's bytes for the reading thread. A read that ran out of time is not yet a silent server: the wait it
     * ran out of may be older than the limit in force (setSilence from another thread). It asks the limit again and
     * ends only when that much time has really passed since the last byte; otherwise it waits for what is left. It
     * sits under the buffer, so a frame half read loses nothing.
     */
    static class QuietRead extends java.io.FilterInputStream {
        interface Limit {
            /** The limit in force now (ms; 0: none). */
            int ms();
            /** The longest the next read may wait (the socket's timeout; 0: forever). */
            void waitFor(int ms) throws IOException;
        }

        private final Limit limit;
        private long lastMs;
        private final byte[] one = new byte[1];

        QuietRead(InputStream in, Limit limit) { super(in); this.limit = limit; lastMs = now(); }

        /** Uptime in ms (a test's own clock). */
        long now() { return System.nanoTime() / 1_000_000; }

        /** How long the next read may still wait: 0 forever, -1 not at all (the limit has passed). */
        static long left(int limitMs, long silentMs) {
            if (limitMs <= 0) return 0;
            return silentMs >= limitMs ? -1 : limitMs - silentMs;
        }

        @Override public int read() throws IOException {
            int n = read(one, 0, 1);
            return n < 0 ? -1 : one[0] & 0xFF;
        }

        @Override public int read(byte[] b, int off, int len) throws IOException {
            for (;;) {
                try {
                    int n = in.read(b, off, len);
                    lastMs = now();
                    return n;
                } catch (java.net.SocketTimeoutException e) {
                    long left = left(limit.ms(), now() - lastMs);
                    if (left < 0) throw e;
                    limit.waitFor((int) left);
                }
            }
        }
    }

    /** Told (on the writing thread) the uptime in ms when a marked message went out: a delay measurement. */
    interface Sent { void sent(long uptimeMs); }

    /** A text message that reports when it was written (TouchDelay); otherwise the same as sendText. */
    void sendText(String text, Sent then) {
        if (then == null) { sendText(text); return; }
        if (!closed) outbox.offer(new Marked(text, then));
    }

    private static final class Marked { final String text; final Sent then; Marked(String t, Sent s) { text = t; then = s; } }

    /** Connected and not closed (before the handshake, and once closed, binary messages may be refused). */
    boolean isOpen() { return open && !closed; }

    /**
     * A binary message (voice / camera frames). Dropped when the connection is backed up: live media can't wait.
     * The array is masked in place as it goes out (writeFrame): hand over a fresh one, never one kept or sent again.
     */
    boolean sendBinary(byte[] data) {
        if (closed || outbox.size() > 40) return false;
        return outbox.offer(new Binary(data));
    }

    /**
     * A binary message that must go even with a backlog of voice and camera frames (a word, not live media): ahead of
     * that backlog, so it is out before a close that follows (the host's "I'm ending the game" was lost behind it).
     * Masked in place too, as sendBinary.
     */
    boolean sendBinaryAlways(byte[] data) {
        if (closed) return false;
        outbox.offerFirst(new Binary(data, true));
        return true;
    }

    private static final class Binary {
        final byte[] data; final boolean word;
        Binary(byte[] d) { this(d, false); }
        Binary(byte[] d, boolean word) { data = d; this.word = word; }
    }

    void close() {
        if (!ended.compareAndSet(false, true)) return;
        closed = true;
        // live media still waiting is of no use now: the close (and any word before it) goes out within its 150 ms
        outbox.removeIf(m -> m instanceof Binary && !((Binary) m).word);
        outbox.offer(new byte[]{(byte) 0x88, 0x02, 0x03, (byte) 0xE8}); // close 1000 (unmasked marker, rebuilt by writer)
        new Thread(() -> {
            try { Thread.sleep(150); } catch (InterruptedException ignored) { }
            closeQuietly();
        }).start();
    }

    // ---- internals -------------------------------------------------------------------------

    private String handshake(InputStream in, OutputStream out, String host, String path, String[] protocols,
                             String origin) throws Exception {
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        String key = Base64.encodeToString(nonce, Base64.NO_WRAP);
        StringBuilder req = new StringBuilder();
        req.append("GET ").append(path).append(" HTTP/1.1\r\n")
                .append("Host: ").append(host).append("\r\n")
                .append("Upgrade: websocket\r\nConnection: Upgrade\r\n")
                .append("Sec-WebSocket-Key: ").append(key).append("\r\n")
                .append("Sec-WebSocket-Version: 13\r\n")
                .append("User-Agent: YosemiteArcade/").append(BuildInfo.VERSION).append("\r\n");
        if (origin != null) req.append("Origin: ").append(origin).append("\r\n");
        String more = extraHeaders;
        if (more != null && !more.isEmpty()) req.append(more);
        if (protocols != null && protocols.length > 0) {
            req.append("Sec-WebSocket-Protocol: ").append(android.text.TextUtils.join(", ", protocols)).append("\r\n");
        }
        req.append("\r\n");
        out.write(req.toString().getBytes(StandardCharsets.US_ASCII));
        out.flush();
        String status = readLine(in);
        if (status == null || !status.contains(" 101")) throw new IOException("server said: " + status);
        String accept = null, protocol = "";
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int c = line.indexOf(':');
            if (c < 0) continue;
            String name = line.substring(0, c).trim().toLowerCase(java.util.Locale.ROOT), value = line.substring(c + 1).trim();
            if (name.equals("sec-websocket-accept")) accept = value;
            else if (name.equals("sec-websocket-protocol")) protocol = value;
        }
        byte[] sha = MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII));
        if (!Base64.encodeToString(sha, Base64.NO_WRAP).equals(accept)) throw new IOException("bad websocket answer");
        return protocol;
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 8192) throw new IOException("header too long");
        }
        return c < 0 && sb.length() == 0 ? null : sb.toString();
    }

    private void readLoop(DataInputStream in) throws IOException {
        byte[] buf = new byte[1 << 17];
        int msgLen = 0, msgOp = 0;
        while (!closed) {
            int b0 = in.readUnsignedByte(), b1 = in.readUnsignedByte();
            boolean fin = (b0 & 0x80) != 0;
            int op = b0 & 0x0F;
            long len = b1 & 0x7F;
            if (len == 126) len = in.readUnsignedShort();
            else if (len == 127) len = in.readLong();
            byte[] mask = null;
            if ((b1 & 0x80) != 0) { mask = new byte[4]; in.readFully(mask); }
            if (len < 0 || len > 16 << 20) throw new IOException("message too big"); // (a 64-bit length with its top bit set)
            if (op >= 8 && (len > 125 || !fin)) throw new IOException("bad control frame"); // RFC 6455 5.5
            if (op >= 8) { // control frame
                byte[] p = new byte[(int) len];
                in.readFully(p);
                if (op == 8) throw new IOException("server closed the stream");
                if ((op == 9 || op == 10) && !alive && aliveMs > 0) { // it keeps the line alive: silence now means dead
                    alive = true;
                    Socket s = socket;
                    if (s != null) s.setSoTimeout(aliveMs);
                }
                if (op == 9) { // ping -> pong
                    byte[] f = new byte[p.length + 2];
                    f[0] = (byte) 0x8A; f[1] = (byte) p.length;
                    System.arraycopy(p, 0, f, 2, p.length);
                    // first in line: behind a slow upload of cameras the server's ping went unanswered long enough
                    // for it to close the room (a guest's room dropped and came back about every 38 s)
                    outbox.offerFirst(f);
                }
                if (op == 10 && p.length == 8) { // our pingTimed's echo (RoomLink's pings are empty)
                    long t = 0;
                    for (int i = 0; i < 8; i++) t = (t << 8) | (p[i] & 0xFF);
                    listener.onPong(System.nanoTime() - t);
                }
                continue;
            }
            if (op != 0) { msgOp = op; msgLen = 0; }
            int need = msgLen + (int) len;
            if (need < 0 || need > maxMessage) throw new IOException("message too big"); // whole message, all its pieces
            if (need > buf.length) {
                byte[] nb = new byte[Math.max(need, buf.length * 2)];
                System.arraycopy(buf, 0, nb, 0, msgLen);
                buf = nb;
            }
            in.readFully(buf, msgLen, (int) len);
            if (mask != null) for (int i = 0; i < len; i++) buf[msgLen + i] ^= mask[i & 3];
            msgLen = need;
            bytesIn += len;
            if (!fin) continue;
            if (msgOp == 1) listener.onText(new String(buf, 0, msgLen, StandardCharsets.UTF_8));
            else if (msgOp == 2) { binaryIn += msgLen; listener.onBinary(buf, msgLen); } // (only this thread writes it)
            msgLen = 0;
        }
    }

    private void startWriter(final OutputStream out) {
        writer = new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
            byte[] maskKey = new byte[4];
            try {
                while (true) {
                    Object m = outbox.take();
                    if (m instanceof Marked) {
                        writeFrame(out, 0x81, ((Marked) m).text.getBytes(StandardCharsets.UTF_8), maskKey);
                        if (outbox.isEmpty()) out.flush();
                        try { ((Marked) m).then.sent(android.os.SystemClock.uptimeMillis()); } catch (Exception ignored) { }
                        continue;
                    }
                    if (m instanceof String) {
                        writeFrame(out, 0x81, ((String) m).getBytes(StandardCharsets.UTF_8), maskKey);
                    } else if (m instanceof Binary) {
                        writeFrame(out, 0x82, ((Binary) m).data, maskKey);
                    } else {
                        byte[] f = (byte[]) m; // control frame prepared unmasked: opcode + payload
                        byte[] payload = new byte[f[1] & 0x7F];
                        System.arraycopy(f, 2, payload, 0, payload.length);
                        writeFrame(out, f[0] & 0xFF, payload, maskKey);
                        if ((f[0] & 0x0F) == 8) { out.flush(); return; } // the socket closes soon: send it now
                    }
                    if (outbox.isEmpty()) out.flush();
                }
            } catch (Exception ignored) {
                // the reader notices the closed socket and reports it
            }
        }, "arcade-stream-send");
        writer.start();
    }

    /** Client frames must be masked (RFC 6455 5.3). The payload is masked in place: the caller's own array for a binary message. */
    private void writeFrame(OutputStream out, int b0, byte[] payload, byte[] maskKey) throws IOException {
        int len = payload.length;
        out.write(b0);
        if (len < 126) out.write(0x80 | len);
        else if (len < 65536) { out.write(0x80 | 126); out.write(len >> 8); out.write(len); }
        else { out.write(0x80 | 127); for (int i = 7; i >= 0; i--) out.write((int) ((long) len >> (8 * i))); }
        random.nextBytes(maskKey);
        out.write(maskKey);
        for (int i = 0; i < len; i++) payload[i] ^= maskKey[i & 3];
        out.write(payload);
    }

    private void closeQuietly() {
        Socket s = socket;
        if (s != null) try { s.close(); } catch (IOException ignored) { }
        if (writer != null) writer.interrupt();
    }
}
