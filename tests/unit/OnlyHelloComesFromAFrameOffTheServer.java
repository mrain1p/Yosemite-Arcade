package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The website view's bridge (PageBridge) is one table: each kind of message, who may send it, what it does. Review
 * 2026-12-08: each kind had its own check (WL-C6), and three took any page in the main frame, a sign-on provider's too
 * (WL-D14). The rule: only hello from a frame off the server; what tv.js sends (it runs in the main frame only) from
 * the server's main frame; rumble from any frame of the server; a kind not in the table, never.
 */
public final class OnlyHelloComesFromAFrameOffTheServer {

    private static final List<String> heard = new ArrayList<>();

    private static PageBridge bridge() {
        heard.clear();
        return new PageBridge(() -> "{}")
                .on(PageBridge.PCM, PageBridge.From.SERVER_MAIN_FRAME, m -> heard.add("pcm " + m.data.length))
                .on("rumble", PageBridge.From.SERVER, m -> heard.add("rumble " + m.text))
                .on("toobig", PageBridge.From.SERVER_MAIN_FRAME, m -> heard.add("toobig " + m.text))
                .on("edit", PageBridge.From.SERVER_MAIN_FRAME, m -> heard.add("edit " + m.text));
    }

    public static void testHelloIsOpenToEveryFrame() {
        T.yes(PageBridge.allowed(PageBridge.From.ANY_FRAME, false, false), "a frame off the server");
        Map<String, PageBridge.From> table = bridge().table();
        T.eq(PageBridge.From.ANY_FRAME, table.get("hello"), "hello is in every table, open to every frame");
        for (Map.Entry<String, PageBridge.From> e : table.entrySet()) {
            if (!e.getKey().equals("hello")) T.no(e.getValue() == PageBridge.From.ANY_FRAME, e.getKey() + " only from the server");
        }
    }

    public static void testNothingElseFromOffTheServer() {
        PageBridge b = bridge();
        T.no(b.deliver("rumble:0:200:1:0", null, false, true, null), "rumble from a sign-on provider's page");
        T.no(b.deliver("toobig:N64:/rom/1/ejs", null, false, true, null), "toobig from off the server");
        T.no(b.deliver("edit:1", null, false, true, null), "edit from off the server");
        T.no(b.deliver(null, new byte[8], false, true, null), "sound from off the server");
        T.eq(0, heard.size(), "nothing was done");
    }

    public static void testWhatTvJsSendsComesFromTheMainFrame() {
        PageBridge b = bridge();
        T.no(b.deliver("toobig:N64:/rom/1/ejs", null, true, false, null), "a frame inside the server's page");
        T.no(b.deliver("edit:1", null, true, false, null), "edit too");
        T.no(b.deliver(null, new byte[8], true, false, null), "sound too");
        T.yes(b.deliver("toobig:N64:/rom/1/ejs", null, true, true, null), "the server's page itself");
        T.yes(b.deliver("edit:1", null, true, true, null), "edit");
        T.yes(b.deliver(null, new byte[8], true, true, null), "sound");
        T.eq("[toobig N64:/rom/1/ejs, edit 1, pcm 8]", heard.toString(), "each handed its part after the kind");
    }

    public static void testRumbleFromAnyFrameOfTheServer() {
        PageBridge b = bridge();
        T.yes(b.deliver("rumble:1:200:0.5:0.25", null, true, false, null), "the game's frame");
        T.eq("[rumble 1:200:0.5:0.25]", heard.toString(), "its values");
    }

    public static void testAnUnknownKindIsDropped() {
        PageBridge b = bridge();
        T.no(b.deliver("stats:{}", null, true, true, null), "not in the table");
        T.no(b.deliver("", null, true, true, null), "nothing");
        T.eq("rumble", PageBridge.kindOf("rumble:1:2"), "the kind is before the first colon");
        T.eq("hello", PageBridge.kindOf("hello"), "a kind alone");
    }

    public static void testAMalformedRumbleIsNoRumble() {
        T.eq(null, PageBridge.rumble("1:200"), "too short");
        T.eq(null, PageBridge.rumble("x:200:1:0"), "not a number");
        float[] r = PageBridge.rumble("2:300:1:0.5");
        T.eq(2f, r[0], "the slot");
        T.eq(300f, r[1], "how long");
        T.eq(0.5f, r[3], "the weak motor");
    }
}
