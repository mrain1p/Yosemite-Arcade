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
    static final long KEEP_MS = 30L * 24 * 3600_000L;

    /** One line. from "": a line about a party ("Sam joined the party"). wid: the same message sent again has the
     *  same one. state: "" (it arrived or went out), "waiting" (kept until they are on), "sent", "failed". */
    static final class Line {
        String from = "", text = "", wid = "", state = "";
        long at;
        boolean mine;
    }

    static final class Talk {
        String key = "", title = "";
        long lastRead;
        final List<Line> lines = new ArrayList<>();

        long last() { return lines.isEmpty() ? 0 : lines.get(lines.size() - 1).at; }
    }

    /** Adds a line in time order. False when a line with the same wid is there already (kept once). Writing in a
     *  conversation reads it up to there. */
    static boolean add(Talk t, Line l) {
        if (l.wid != null && !l.wid.isEmpty()) for (Line o : t.lines) if (l.wid.equals(o.wid)) return false;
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

    /** The conversation with one person. */
    static String personKey(String name) { return "p:" + (name == null ? "" : name.toLowerCase(java.util.Locale.ROOT)); }

    /** A party's conversation. */
    static String partyKey(String pid) { return "party:" + (pid == null ? "" : pid); }
}
