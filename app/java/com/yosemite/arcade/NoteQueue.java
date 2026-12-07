package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/**
 * What the one message strip on a phone's game screen or controller screen shows, and when (PhoneNotes draws it):
 * plain Java.
 *
 * One at a time. A chat line from someone else (a message) comes before any notice ("Sam joined", "Your mic is on"):
 * it cuts a notice that is up short and goes ahead of the notices that wait; messages never cut each other, they
 * wait their turn. While the chat is open nothing shows: a line goes into the chat's list only and counts as read.
 * With the chat closed every line counts as unread (the count on the Chat button) until the chat is opened, the
 * strip is tapped or the game menu's Party tab shows it. A notice that waited too long is old news and goes.
 */
final class NoteQueue {
    /** How long a message shows (ms). */
    static final long MESSAGE_MS = 4000;
    /** A notice shows for what its caller asked, kept between these (ms). */
    static final long NOTICE_MIN_MS = 2500, NOTICE_MAX_MS = 4000;
    /** A notice that waited this long (ms) for its turn is old news: dropped. Messages never go stale. */
    static final long STALE_MS = 10_000;
    /** At most this many messages and notices wait; past that the oldest waiting one goes (a message is in the chat). */
    static final int MOST_MESSAGES = 3, MOST_NOTICES = 3;

    /**
     * One line for the strip: a message (who said text) or a notice (text; warn: something to know before going on).
     * tap: a notice's action on a tap, or null.
     */
    static final class Note {
        final boolean message, warn;
        final String who, text;
        final long ms, at;
        final Runnable tap;

        Note(boolean message, String who, String text, long ms, long at, boolean warn, Runnable tap) {
            this.message = message;
            this.who = who;
            this.text = text;
            this.ms = ms;
            this.at = at;
            this.warn = warn;
            this.tap = tap;
        }

        /** A tap on it does something: a message opens the chat, a notice only when it has an action. */
        boolean tappable() { return message || tap != null; }
    }

    private final List<Note> waiting = new ArrayList<>(); // oldest first
    private Note current;
    private long endsAt;
    private int unread;

    /** A chat line from someone else. Chat open: in the chat's list only, nothing more. Else unread and waiting. */
    void message(String who, String text, long now, boolean chatOpen) {
        if (chatOpen || text == null || text.trim().isEmpty()) return;
        unread++;
        int n = 0;
        for (Note x : waiting) if (x.message) n++;
        for (int i = 0; i < waiting.size() && n >= MOST_MESSAGES; i++) if (waiting.get(i).message) { waiting.remove(i--); n--; }
        waiting.add(new Note(true, who == null ? "" : who, text.trim(), MESSAGE_MS, now, false, null));
        if (current != null && !current.message) current = null; // a notice gives way at once
    }

    /** A notice for ms (kept to NOTICE_MIN_MS..NOTICE_MAX_MS); the same words already up or waiting aren't said twice. */
    void notice(String text, long ms, boolean warn, Runnable tap, long now) {
        if (text == null || text.trim().isEmpty()) return;
        String t = text.trim();
        if (current != null && !current.message && current.text.equals(t)) return;
        for (int i = 0; i < waiting.size(); i++) if (!waiting.get(i).message && waiting.get(i).text.equals(t)) waiting.remove(i--);
        int n = 0;
        for (Note x : waiting) if (!x.message) n++;
        for (int i = 0; i < waiting.size() && n >= MOST_NOTICES; i++) if (!waiting.get(i).message) { waiting.remove(i--); n--; }
        waiting.add(new Note(false, null, t, Math.max(NOTICE_MIN_MS, Math.min(NOTICE_MAX_MS, ms)), now, warn, tap));
    }

    /**
     * What shows now: the one that is up while its time runs, else the next (messages first, then the freshest notices
     * in order; stale ones go), from now on for its time; null for nothing. chatOpen: nothing shows (the one up goes:
     * the chat has it). room: the screen has a place for the strip now; without one nothing shows, what waits keeps
     * waiting and the one up keeps its time unseen (a turn of the phone doesn't lose it).
     */
    Note advance(long now, boolean chatOpen, boolean room) {
        if (chatOpen) { current = null; return null; }
        if (current != null && now >= endsAt) current = null;
        if (!room) return null;
        if (current != null) return current;
        Note next = null;
        for (Note x : waiting) if (x.message) { next = x; break; }
        if (next == null) {
            for (int i = 0; i < waiting.size(); i++) {
                Note x = waiting.get(i);
                if (now - x.at >= STALE_MS) { waiting.remove(i--); continue; }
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

    /** Messages not yet read: the count on the Chat button. */
    int unread() { return unread; }

    /**
     * The chat opened (or the strip was tapped, or the game menu's Party tab shows the lines): every message is read,
     * none waits any more and the strip goes; the notices wait for the chat to close.
     */
    void read() {
        unread = 0;
        for (int i = 0; i < waiting.size(); i++) if (waiting.get(i).message) waiting.remove(i--);
        current = null;
    }

    /** Everything goes (the screen ends, or the game it was about). */
    void clear() {
        waiting.clear();
        current = null;
        unread = 0;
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
