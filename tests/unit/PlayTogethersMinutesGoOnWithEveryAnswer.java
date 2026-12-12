package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;

/**
 * Play together's cards say how long each game has run ("25 min"). PlayingWatch gives the screen a new list only when
 * the games change (Given), so until 0.27.86 the minutes stood still while nobody started or stopped a game, and a game
 * quit and started again between two answers kept its old start. Every other answer now goes to the screen as "same".
 */
public final class PlayTogethersMinutesGoOnWithEveryAnswer {

    static final class Heard implements PlayingWatch.Listener {
        final List<String> said = new ArrayList<>();
        @Override public void playing(List<LibraryActivity.Playing> now) { said.add("playing " + now.size()); }
        @Override public void same(List<LibraryActivity.Playing> now) { said.add("same " + now.get(0).since); }
    }

    static List<LibraryActivity.Playing> one(long since) {
        LibraryActivity.Playing p = new LibraryActivity.Playing();
        p.host = "sam"; p.romId = 3; p.platform = "snes"; p.container = "c1"; p.since = since;
        List<LibraryActivity.Playing> l = new ArrayList<>();
        l.add(p);
        return l;
    }

    public static void testEveryAnswerReachesTheScreen() {
        PlayingWatch.Given g = new PlayingWatch.Given();
        Heard h = new Heard();
        g.reset();
        String keys = one(1000).get(0).key() + ";";
        PlayingWatch.tell(g, keys, h, one(1000));
        PlayingWatch.tell(g, keys, h, one(1000));
        PlayingWatch.tell(g, keys, h, one(5000)); // quit and started again between two answers
        T.eq("[playing 1, same 1000, same 5000]", h.said.toString(), "the first as a change, then each answer with its own start");
    }

    public static void testAScreenThatShowsNoTimesIsLeftAlone() {
        PlayingWatch.Given g = new PlayingWatch.Given();
        PlayingWatch.Listener home = now -> { throw new AssertionError("not drawn again"); };
        g.reset();
        g.give("x;");
        PlayingWatch.tell(g, "x;", home, one(1)); // same list: Home's row (no same of its own) hears nothing
        PlayingWatch.tell(g, "x;", null, one(1)); // no screen listening
    }
}
