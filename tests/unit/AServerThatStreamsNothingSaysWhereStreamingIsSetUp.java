package com.yosemite.arcade;

/** A server with no stream seats: "can't play" says streaming is set up on the server, and where to read how (How.noStreamsHint). */
public class AServerThatStreamsNothingSaysWhereStreamingIsSetUp {
    public static void testTheHintNamesTheServerAndRommsDocs() {
        String h = How.noStreamsHint("your server");
        T.yes(h.startsWith(" Your server doesn't stream"), "follows the can't-play sentence, the server's name capitalised: " + h);
        T.yes(h.contains("set up on the server"), "says it's the server's to set up, not the app's");
        T.yes(h.contains("docs.romm.app"), "points at RomM's own documentation");
    }

    public static void testANamedServerKeepsItsName() {
        T.yes(How.noStreamsHint("Basement").startsWith(" Basement doesn't stream"), "a server's own name as given");
    }
}
