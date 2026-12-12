package com.yosemite.arcade;

import java.lang.reflect.Field;
import java.util.List;

import org.json.JSONObject;

/**
 * An invite that came while no screen could show it (a dialog up, the phone's app in the background) waits on the
 * hangout's list for 15 minutes. When its party or game ends first, on its host's word, it goes from that list
 * (Hangout.ends): until 0.27.86 it came back when the dialog closed, as an inbox entry and a card to join something
 * already over. Anyone else's word leaves it (rule 11).
 */
public final class AnInviteThatWaitedGoesWhenItsGameOrPartyEnds {

    private static JSONObject json(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i = 0; i < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (Exception e) { throw new RuntimeException(e); }
        return o;
    }

    @SuppressWarnings("unchecked")
    private static List<Object[]> waiting() {
        try {
            Field f = Hangout.class.getDeclaredField("waiting");
            f.setAccessible(true);
            return (List<Object[]>) f.get(null);
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    private static void deliver(String type, String from, JSONObject m) { T.priv(Hangout.class, "deliver", type, from, m); }

    public static void testAPartyInviteGoesWhenItsHostEndsTheParty() {
        waiting().clear();
        deliver("party-invite", "Kim", json("pid", "p1", "host", "Sam", "id", "a"));
        deliver("party-invite", "Jo", json("pid", "p2", "host", "Jo", "id", "b"));
        T.eq(2, Hangout.waitingNow().size(), "both wait for a screen");
        deliver("party-end", "Kim", json("pid", "p1"));
        deliver("party-end", "Alex", json("pid", "p1"));
        T.eq(2, Hangout.waitingNow().size(), "a member who invited, a stranger who knows the id: not the host");
        deliver("party-end", "Sam", json("pid", "p1"));
        T.eq(1, Hangout.waitingNow().size(), "Sam's party ended on Sam's word");
        T.eq("p2", ((JSONObject) Hangout.waitingNow().get(0)[2]).optString("pid"), "Jo's party is still on");
        waiting().clear();
    }

    public static void testAGameInviteGoesWhenItsHostEndsTheGame() {
        waiting().clear();
        deliver("invite", "Sam", json("rom_id", 7, "rom_name", "Tetris", "id", "c"));
        deliver("game-over", "Sam", json("rom_id", 8));
        deliver("game-over", "Kim", json("rom_id", 7));
        T.eq(1, Hangout.waitingNow().size(), "another game of Sam's, or Kim's word: it stays");
        deliver("game-over", "sam", json("rom_id", 7));
        T.eq(0, Hangout.waitingNow().size(), "Sam ended that game");
        waiting().clear();
    }

    public static void testOnlyTheHostsWordEndsIt() {
        JSONObject inv = json("pid", "p1", "host", "Sam");
        T.yes(Hangout.ends("party-end", "Sam", json("pid", "p1"), "party-invite", "Kim", inv), "the party's host");
        T.yes(Hangout.ends("party-end", "Sam", json("pid", "p1"), "party-invite", "Sam", json("pid", "p1")), "the host invited, named nobody");
        T.no(Hangout.ends("party-end", "Kim", json("pid", "p1"), "party-invite", "Kim", inv), "the member who invited");
        T.no(Hangout.ends("party-end", "Sam", json("pid", "p2"), "party-invite", "Kim", inv), "another party");
        T.no(Hangout.ends("party-end", "Sam", json(), "party-invite", "Kim", json("host", "Sam")), "no party named");
        T.no(Hangout.ends("party-end", "Sam", json("pid", "p1"), "msg", "Sam", json("pid", "p1")), "a message stays");
        T.no(Hangout.ends("game-over", "Sam", json("rom_id", 7), "party-invite", "Sam", inv), "a game's end is not a party's");
    }
}
