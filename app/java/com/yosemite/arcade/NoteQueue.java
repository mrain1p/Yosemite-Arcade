package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/**
 * What the one message strip on a phone's game screen or controller screen shows, and when (PhoneNotes draws it):
 * plain Java.
 *
 * One at a time. A chat line from someone else (a message) comes before any notice ("Sam joined", "Your mic is on"):
 * it cuts a notice that is up short and goes ahead of the notices that wait; messages never cut each other, they
 * wait their turn. A line is in one conversation (PARTY: the party's chat; GAME: the game's own, its room and private
 * messages). While the chat is open a line of the conversation it lists goes into its list only and is read; any
 * other line, and every notice, waits for the chat to close (nothing shows over it). With the chat closed every line
 * counts as unread until its conversation is read: the chat opened on it, its strip tapped, or the game menu's Party
 * tab. A notice that waited too long is old news and goes; one that must be seen (kept: someone asks to join, a notice
 * said only once) never grows old, and one a line cut short comes back after it.
 */
final class NoteQueue {
    /** How long a message shows (ms). */
    static final long MESSAGE_MS = 4000;
    /** A notice shows for what its caller asked, kept between these (ms). */
    static final long NOTICE_MIN_MS = 2500, NOTICE_MAX_MS = 4000;
    /** A kept notice (someone asks to join, a notice said once) shows for what its caller asked, up to this (ms). */
    static final long KEPT_MAX_MS = 12_000;
    /** Words past SHORT_CHARS take PER_CHAR_MS more each to read, up to LONGEST_MS in all (a short notice's own cap stays). */
    static final int SHORT_CHARS = 60;
    static final long PER_CHAR_MS = 50, LONGEST_MS = 7000;
    /** A notice that waited this long (ms) for its turn is old news: dropped. Messages and kept notices never go stale. */
    static final long STALE_MS = 10_000;
    /** At most this many messages and notices wait; past that the oldest waiting one goes (a message is in the chat). */
    static final int MOST_MESSAGES = 3, MOST_NOTICES = 3;
    /** The conversation a line is in: the party's chat, or the game's own (its room, and private messages). */
    static final int PARTY = 0, GAME = 1;

    /**
     * One line for the strip: a message (who said text, in conv) or a notice (text; warn: something to know before going
     * on; keep: it must be seen). tap: a notice's action on a tap, or null.
     */
    static final class Note {
        final boolean message, warn, keep;
        final String who, text;
        final long ms, at;
        final Runnable tap;
        final int conv;
        /** What the notice is about ("seat"), or null: a newer one of the same kind replaces it. */
        String kind;

        Note(boolean message, String who, String text, long ms, long at, boolean warn, Runnable tap, int conv, boolean keep) {
            this.message = message;
            this.who = who;
            this.text = text;
            this.ms = ms;
            this.at = at;
            this.warn = warn;
            this.tap = tap;
            this.conv = conv;
            this.keep = keep;
        }

        /** A tap on it does something: a message opens its conversation, a notice only when it has an action. */
        boolean tappable() { return message || tap != null; }
    }

    private final List<Note> waiting = new ArrayList<>(); // oldest first
    private Note current;
    private long endsAt;
    private final int[] unread = new int[2];

    /** How long words take to read: base, plus PER_CHAR_MS for each character past SHORT_CHARS, up to LONGEST_MS. */
    static long readMs(String text, long base) {
        int extra = Math.max(0, (text == null ? 0 : text.length()) - SHORT_CHARS);
        return extra == 0 ? base : Math.max(base, Math.min(LONGEST_MS, base + PER_CHAR_MS * extra));
    }

    /**
     * A chat line from someone else in conv. listed: the chat is open on that conversation, so the line is in its list
     * and read: nothing more. Else unread and waiting.
     */
    void message(String who, String text, int conv, long now, boolean listed) {
        if (listed || text == null || text.trim().isEmpty()) return;
        conv = conv == PARTY ? PARTY : GAME;
        unread[conv]++;
        int n = 0;
        for (Note x : waiting) if (x.message) n++;
        for (int i = 0; i < waiting.size() && n >= MOST_MESSAGES; i++) if (waiting.get(i).message) { waiting.remove(i--); n--; }
        String t = text.trim();
        waiting.add(new Note(true, who == null ? "" : who, t, readMs(t, MESSAGE_MS), now, false, null, conv, false));
        Note c = current;
        if (c != null && !c.message) { // a notice gives way at once; one that must be seen comes back after the lines
            current = null;
            if (c.keep) waiting.add(0, c);
        }
    }

    /**
     * A notice for ms (kept to NOTICE_MIN_MS..NOTICE_MAX_MS, or KEPT_MAX_MS when it must be seen, plus time for long
     * words); the same words already up or waiting aren't said twice. keep: it must be seen (one with a tap always is).
     */
    void notice(String text, long ms, boolean warn, Runnable tap, long now, boolean keep) {
        if (text == null || text.trim().isEmpty()) return;
        String t = text.trim();
        keep |= tap != null;
        if (current != null && !current.message && current.text.equals(t)) return;
        for (int i = 0; i < waiting.size(); i++) if (!waiting.get(i).message && waiting.get(i).text.equals(t)) waiting.remove(i--);
        int n = 0;
        for (Note x : waiting) if (!x.message && !x.keep) n++;
        // too many: the oldest plain notices go (a kept one never does)
        for (int i = 0; i < waiting.size() && n >= MOST_NOTICES; i++) if (!waiting.get(i).message && !waiting.get(i).keep) { waiting.remove(i--); n--; }
        long time = Math.max(NOTICE_MIN_MS, Math.min(keep ? KEPT_MAX_MS : NOTICE_MAX_MS, ms));
        waiting.add(new Note(false, null, t, readMs(t, time), now, warn, tap, -1, keep));
    }

    /**
     * A notice about something that changes (kind: "seat"): only the newest says it. One of that kind waiting goes, and
     * one up now ends, so "You're watching" never shows after "You're player 1" already holds.
     */
    void notice(String text, long ms, String kind, long now) {
        if (text == null || text.trim().isEmpty()) return;
        if (kind != null) {
            for (int i = 0; i < waiting.size(); i++) if (kind.equals(waiting.get(i).kind)) waiting.remove(i--);
            if (current != null && kind.equals(current.kind) && !current.text.equals(text.trim())) current = null;
        }
        notice(text, ms, false, null, now, false);
        if (kind == null) return;
        String t = text.trim();
        for (Note x : waiting) if (!x.message && x.text.equals(t)) x.kind = kind;
    }

    /** A notice that need not be seen. */
    void notice(String text, long ms, boolean warn, Runnable tap, long now) { notice(text, ms, warn, tap, now, false); }

    /**
     * What shows now: the one that is up while its time runs, else the next (messages first, then the freshest notices
     * in order; stale ones go), from now on for its time; null for nothing. chatOpen: nothing shows (the one up waits
     * again: a line of the open conversation was read as the chat opened). room: the screen has a place for the strip
     * now; without one nothing shows, what waits keeps waiting and the one up keeps its time unseen (a turn of the
     * phone doesn't lose it).
     */
    Note advance(long now, boolean chatOpen, boolean room) {
        if (chatOpen) {
            if (current != null) { waiting.add(0, current); current = null; } // shown again once the chat closes
            return null;
        }
        if (current != null && now >= endsAt) current = null;
        if (!room) return null;
        if (current != null) return current;
        Note next = null;
        for (Note x : waiting) if (x.message) { next = x; break; }
        if (next == null) {
            for (int i = 0; i < waiting.size(); i++) {
                Note x = waiting.get(i);
                if (!x.keep && now - x.at >= STALE_MS) { waiting.remove(i--); continue; }
                next = x;
                break;
            }
        }
        if (next == null) return null;
        waiting.remove(next);
        current = next;
        endsAt = now + next.ms;
        return current;
    }

    /** The one up is done (its tap opened what it offered): the next one's turn. */
    void done() { current = null; }

    /** When the one up goes (as advance set it). */
    long endsAt() { return endsAt; }

    /** The one up now (null: none). */
    Note current() { return current; }

    /** Something waits for its turn. */
    boolean waits() { return !waiting.isEmpty(); }

    /** Lines of conv not yet read: the count on the Chat button, for the conversation the chat lists. */
    int unread(int conv) { return unread[conv == PARTY ? PARTY : GAME]; }

    /** Lines not yet read, both conversations. */
    int unread() { return unread[PARTY] + unread[GAME]; }

    /**
     * The chat opened on conv (or a strip of it was tapped): its lines are read, none of them waits any more and its
     * strip goes; the other conversation's lines and the notices wait for the chat to close.
     */
    void read(int conv) {
        conv = conv == PARTY ? PARTY : GAME;
        unread[conv] = 0;
        for (int i = 0; i < waiting.size(); i++) if (waiting.get(i).message && waiting.get(i).conv == conv) waiting.remove(i--);
        if (current != null && current.message && current.conv == conv) current = null;
    }

    /** Every line is read (the game menu's Party tab shows them and answers a message; the game is over). */
    void read() {
        read(PARTY);
        read(GAME);
    }

    /** Notices whose tap opens where they are answered (someone asks to join) go: that place is open now. */
    void answered() {
        for (int i = 0; i < waiting.size(); i++) if (!waiting.get(i).message && waiting.get(i).tap != null) waiting.remove(i--);
        if (current != null && !current.message && current.tap != null) current = null;
    }

    /** Everything goes (the screen ends, or the game it was about). */
    void clear() {
        waiting.clear();
        current = null;
        unread[PARTY] = unread[GAME] = 0;
    }

    /**
     * Across a screen w px wide, where the strip goes between from and to (px; what is left and right of that is taken:
     * the bar, others' cameras) at most want px wide: {left, width}. In the screen's middle when it fits there, else
     * in the middle of the room between; never narrower than the room allows (0 when there is none).
     */
    static int[] across(int w, int from, int to, int want) {
        from = Math.max(0, from);
        to = Math.min(w, to);
        int width = Math.max(0, Math.min(want, to - from));
        int left = (w - width) / 2;
        if (left < from || left + width > to) left = from + (to - from - width) / 2;
        return new int[]{left, width};
    }
}
