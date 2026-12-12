package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The rules of a phone's chat history, on plain lists (no Android, no JSON: the unit tests read them on the PC).
 * ChatStore keeps the lists on the device; this class decides what is kept and what counts as unread.
 * A conversation ({@link Talk}) is one person ("p:name") or one party ("party:pid").
 */
final class ChatLog {

    private ChatLog() { }

    static final int MAX_TALKS = 40, MAX_LINES = 200;
    /** The most one message says, wherever it is written: the chat screen, the party's chat, the message dialog, a
     *  notification's reply. */
    static final int MAX_CHARS = 200;

    /** What was written, cut to MAX_CHARS. */
    static String cut(String text) {
        return text == null || text.length() <= MAX_CHARS ? text : text.substring(0, MAX_CHARS);
    }
    static final long KEEP_MS = 30L * 24 * 3600_000L;

    /** One line. from "": a line about a party ("Sam joined the party"). wid: the same message sent again has the
     *  same one. state: "" (it arrived or went out), "waiting" (kept until they are on), "sent", "failed". */
    static final class Line {
        String from = "", text = "", wid = "", state = "";
        long at;
        boolean mine;
    }

    /**
     * The time beside a line of the party's chat ("now", "5 min", "2 h"): from when it was said (Party.chat's third
     * field), never from when a screen first drew it. 0.27.51 counted from the party screen's first sight of a line,
     * so "left" and "joined" lines that came while you were in a game read "now" under older lines that read "5 min".
     */
    static String saidAgo(String[] line, long now) {
        long at = now;
        if (line != null && line.length > 2) try { at = Long.parseLong(line[2]); } catch (NumberFormatException ignored) { }
        long min = Math.max(0, now - at) / 60_000L;
        return min < 1 ? "now" : min < 60 ? min + " min" : (min / 60) + " h";
    }

    /**
     * How long until the first of these lines' times (saidAgo) reads differently: the next whole minute of a line under
     * an hour old, the next whole hour of an older one; at most a minute, at least a second. 0: none would change (no
     * lines, or none with a time). The party screen redraws the times then, while it is in front.
     */
    static long nextChange(java.util.Collection<String[]> lines, long now) {
        long soonest = 0;
        if (lines != null) for (String[] l : lines) {
            if (l == null || l.length < 3) continue;
            long at;
            try { at = Long.parseLong(l[2]); } catch (NumberFormatException notATime) { continue; }
            long age = Math.max(0, now - at);
            long step = age < 3600_000L ? 60_000L : 3600_000L;
            long in = step - age % step;
            if (soonest == 0 || in < soonest) soonest = in;
        }
        return soonest == 0 ? 0 : Math.max(1000, Math.min(60_000, soonest));
    }

    static final class Talk {
        String key = "", title = "";
        long lastRead;
        final List<Line> lines = new ArrayList<>();

        long last() { return lines.isEmpty() ? 0 : lines.get(lines.size() - 1).at; }
    }

    /** Adds a line in time order. False when a line with the same wid is there already (kept once). Writing in a
     *  conversation reads it up to there. A line someone wrote that arrives after the conversation was read (it
     *  waited on their phone) goes at the end, unread, whatever time it was written. */
    static boolean add(Talk t, Line l) {
        if (l.wid != null && !l.wid.isEmpty()) for (Line o : t.lines) if (l.wid.equals(o.wid)) return false;
        if (!l.mine && !l.from.isEmpty() && l.at <= t.lastRead) l.at = Math.max(t.lastRead, t.last()) + 1;
        int i = t.lines.size();
        while (i > 0 && t.lines.get(i - 1).at > l.at) i--;
        t.lines.add(i, l);
        if (l.mine && l.at > t.lastRead) t.lastRead = l.at;
        return true;
    }

    /** Drops lines older than 30 days, keeps the newest 200 per conversation and the 40 most recent conversations. */
    static void trim(List<Talk> talks, long now) {
        for (int i = talks.size() - 1; i >= 0; i--) {
            Talk t = talks.get(i);
            for (int j = t.lines.size() - 1; j >= 0; j--) if (now - t.lines.get(j).at > KEEP_MS) t.lines.remove(j);
            while (t.lines.size() > MAX_LINES) t.lines.remove(0);
            if (t.lines.isEmpty()) talks.remove(i);
        }
        Collections.sort(talks, (a, b) -> Long.compare(b.last(), a.last()));
        while (talks.size() > MAX_TALKS) talks.remove(talks.size() - 1);
    }

    /** Lines someone else wrote after the conversation was last read (a party's own news lines don't count). */
    static int unread(Talk t) {
        int n = 0;
        if (t != null) for (Line l : t.lines) if (!l.mine && !l.from.isEmpty() && l.at > t.lastRead) n++;
        return n;
    }

    static int unreadTotal(List<Talk> talks) {
        int n = 0;
        for (Talk t : talks) n += unread(t);
        return n;
    }

    static Talk find(List<Talk> talks, String key) {
        for (Talk t : talks) if (t.key.equals(key)) return t;
        return null;
    }

    static Line byWid(Talk t, String wid) {
        if (t == null || wid == null || wid.isEmpty()) return null;
        for (Line l : t.lines) if (wid.equals(l.wid)) return l;
        return null;
    }

    /** What the chat screen's list shows of one conversation. */
    static final class Brief {
        String key = "", title = "", last = "";
        long at;
        int unread;
        boolean party;
    }

    /** The list of conversations, the most recent first: each one's title, last line ("You: …", "Sam: …" in a
     *  party, a party's own news as it is) and how many lines are unread. Empty conversations are left out. */
    static List<Brief> briefs(List<Talk> talks) {
        List<Brief> out = new ArrayList<>();
        for (Talk t : talks) {
            if (t.lines.isEmpty()) continue;
            Line l = t.lines.get(t.lines.size() - 1);
            Brief b = new Brief();
            b.key = t.key;
            b.party = t.key.startsWith("party:");
            b.title = t.title == null || t.title.isEmpty() ? (b.party ? "A party" : t.key.substring(Math.min(2, t.key.length()))) : t.title;
            b.last = l.mine ? "You: " + l.text : b.party && !l.from.isEmpty() ? l.from + ": " + l.text : l.text;
            b.at = l.at;
            b.unread = unread(t);
            out.add(b);
        }
        Collections.sort(out, (a, b) -> Long.compare(b.at, a.at));
        return out;
    }

    /** What a line we wrote says under it: "Waiting for Sam" (kept until they are on), "Not delivered", or nothing. */
    static String stateWord(String state, String to) {
        if ("waiting".equals(state)) return "Waiting for " + (to == null || to.isEmpty() ? "them" : to);
        if ("failed".equals(state)) return "Not delivered";
        if ("sent".equals(state)) return "Sent";
        return "";
    }

    /**
     * The word under one of my lines to someone who is Hidden: none while it waits or once it went (either would say
     * whether they are on, which Hidden hides); "Not delivered" still shows.
     */
    static String stateWord(String state, String to, boolean hidden) {
        return hidden && !"failed".equals(state) ? "" : stateWord(state, to);
    }

    // ---- times as the chat screen says them (the phone's clock: zone and language passed in, so the tests can fix them)

    /** Calendar days from `at` to `now` on this clock: 0 the same day, 1 the day before (a line from the future: 0). */
    static long daysBetween(long at, long now, java.util.TimeZone tz) {
        java.util.Calendar a = midnight(at, tz), b = midnight(now, tz);
        return Math.max(0, Math.round((b.getTimeInMillis() - a.getTimeInMillis()) / 86_400_000.0)); // (a 23 or 25 hour day rounds)
    }

    private static java.util.Calendar midnight(long t, java.util.TimeZone tz) {
        java.util.Calendar c = java.util.Calendar.getInstance(tz);
        c.setTimeInMillis(t);
        c.set(java.util.Calendar.HOUR_OF_DAY, 0);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        return c;
    }

    private static String format(String pattern, long t, java.util.TimeZone tz, java.util.Locale loc) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(pattern, loc);
        f.setTimeZone(tz);
        return f.format(new java.util.Date(t));
    }

    /** A date: "Dec 2" this year, "Dec 2, 2025" another. */
    private static String date(long at, long now, java.util.TimeZone tz, java.util.Locale loc) {
        boolean thisYear = format("yyyy", at, tz, loc).equals(format("yyyy", now, tz, loc));
        return format(thisYear ? "MMM d" : "MMM d, yyyy", at, tz, loc);
    }

    /**
     * The time beside a conversation in the chat list: today how long ago ("now", "2 min", "1 h"), then "Yesterday",
     * the weekday this past week ("Mon"), then the date ("Dec 2").
     */
    static String listTime(long at, long now, java.util.TimeZone tz, java.util.Locale loc) {
        if (at <= 0) return "";
        long days = daysBetween(at, now, tz);
        if (days == 0) {
            long min = Math.max(0, now - at) / 60_000L;
            return min < 1 ? "now" : min < 60 ? min + " min" : (min / 60) + " h";
        }
        if (days == 1) return "Yesterday";
        if (days < 7) return format("EEE", at, tz, loc);
        return date(at, now, tz, loc);
    }

    /** The mark between one day's lines and the next's: "Today", "Yesterday", the weekday this past week ("Monday"), the date. */
    static String dayLabel(long at, long now, java.util.TimeZone tz, java.util.Locale loc) {
        long days = daysBetween(at, now, tz);
        if (days == 0) return "Today";
        if (days == 1) return "Yesterday";
        if (days < 7) return format("EEEE", at, tz, loc);
        return date(at, now, tz, loc);
    }

    /** The time under a line: "8:02 PM", or "20:02" on a phone set to the 24-hour clock. */
    static String clock(long at, boolean h24, java.util.TimeZone tz, java.util.Locale loc) {
        return format(h24 ? "HH:mm" : "h:mm a", at, tz, loc);
    }

    /** True when the line at `at` is the first of its day (prev: the line before it, 0 for none). */
    static boolean newDay(long prev, long at, java.util.TimeZone tz) {
        return prev <= 0 || midnight(prev, tz).getTimeInMillis() != midnight(at, tz).getTimeInMillis();
    }

    /** The conversation with one person. */
    static String personKey(String name) { return "p:" + (name == null ? "" : name.toLowerCase(java.util.Locale.ROOT)); }

    /** A party's conversation. */
    static String partyKey(String pid) { return "party:" + (pid == null ? "" : pid); }
}
