package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Home on a phone's face is the app's: it opens (or closes) the game's menu once per press and never reaches the
 * game. Before 2026-12-06 it went to the seat as Guide, and on some seats opened RetroArch's Quick Menu over the game.
 */
public class HomeOnAPhoneOpensTheMenuNeverTheGame {

    /** A game as Phones sees it: counts Home and keeps every press that went to the game. */
    private static final class Game implements PhoneHub.Host {
        int homes;
        final List<String> input = new ArrayList<>();
        @Override public String gameName() { return "Game"; }
        @Override public String consoleSlug() { return "switch"; }
        @Override public String consoleName() { return "Switch"; }
        @Override public String invite(String permission) { return null; }
        @Override public int claimSlot(String name, int prefer) { return 1; }
        @Override public void releaseSlot(int slot, String name) { }
        @Override public void input(int slot, boolean button, int index, float value) { input.add((button ? "b" : "a") + index + "=" + value); }
        @Override public void chat(String from, String text) { }
        @Override public void key(String name, boolean down) { }
        @Override public void mouse(int dx, int dy) { }
        @Override public void mouseButtons(int mask) { }
        @Override public void home() { homes++; }
    }

    private static Object field(String name) throws Exception {
        Field f = Phones.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private static PhoneHub.Host attach(PhoneHub.Host g) throws Exception {
        Field f = Phones.class.getDeclaredField("game");
        f.setAccessible(true);
        f.set(null, g);
        return (PhoneHub.Host) field("RELAY");
    }

    private static void detach() throws Exception {
        Field f = Phones.class.getDeclaredField("game");
        f.setAccessible(true);
        f.set(null, null);
        for (boolean[] b : (boolean[][]) field("held")) java.util.Arrays.fill(b, false);
    }

    public static void testAPressOpensTheMenuOnceAndNothingReachesTheGame() throws Exception {
        Game g = new Game();
        PhoneHub.Host relay = attach(g);
        try {
            relay.input(1, true, 16, 1f);
            relay.input(1, true, 16, 1f); // still held: the same press
            T.eq(1, g.homes, "one press, one menu");
            relay.input(1, true, 16, 0f);
            T.eq(1, g.homes, "letting go does nothing");
            relay.input(1, true, 16, 1f);
            T.eq(2, g.homes, "a second press closes it again");
            relay.input(1, true, 0, 1f);
            T.eq("[b0=1.0]", g.input.toString(), "only A reached the game, never Home");
        } finally { detach(); }
    }

    public static void testEachPhoneHasItsOwnHome() throws Exception {
        Game g = new Game();
        PhoneHub.Host relay = attach(g);
        try {
            relay.input(1, true, 16, 1f);
            relay.input(2, true, 16, 1f);
            T.eq(2, g.homes, "two phones, two presses");
        } finally { detach(); }
    }

    /** A phone that drops off mid-press: the next phone on that seat gets its first Home. */
    public static void testTheNextPhoneOnASeatIsNotHeldByTheLastOne() throws Exception {
        Game g = new Game();
        PhoneHub.Host relay = attach(g);
        try {
            relay.input(1, true, 16, 1f);       // held when the phone went away
            relay.releaseSlot(1, "Old phone");
            relay.input(1, true, 16, 1f);       // the next phone given seat 2
            T.eq(2, g.homes, "the new phone's first press opens the menu");
        } finally { detach(); }
    }

    public static void testAGameWithoutAMenuIgnoresIt() throws Exception {
        PhoneHub.Host page = new PhoneHub.Host() { // as PagePhones' in-browser game: no home()
            @Override public String gameName() { return ""; }
            @Override public String consoleSlug() { return ""; }
            @Override public String consoleName() { return ""; }
            @Override public String invite(String permission) { return null; }
            @Override public int claimSlot(String name, int prefer) { return 1; }
            @Override public void releaseSlot(int slot, String name) { }
            @Override public void input(int slot, boolean button, int index, float value) { throw new T.Failed("Home reached the game"); }
            @Override public void chat(String from, String text) { }
            @Override public void key(String name, boolean down) { }
            @Override public void mouse(int dx, int dy) { }
            @Override public void mouseButtons(int mask) { }
        };
        PhoneHub.Host relay = attach(page);
        try {
            relay.input(1, true, 16, 1f); // the default home(): nothing, and the game never hears it
            relay.input(1, true, 16, 0f);
        } finally { detach(); }
    }
}
