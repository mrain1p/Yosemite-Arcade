package com.yosemite.arcade;

/**
 * A game's rumble comes from the stream server inside a system message; the app's readers want it bare
 * (WsSlot.unwrap). Seen 2026-12-10 on both seats: {@code system,{"action":"rumble,0,0.385,0.000,2000"}}.
 */
public final class AGamesRumbleIsUnwrapped {

    public static void testTheServersRumbleReachesTheReaders() {
        T.eq("rumble,0,0.385,0.000,2000", WsSlot.unwrap("system,{\"action\":\"rumble,0,0.385,0.000,2000\"}"), "start");
        T.eq("rumble,0,0.000,0.000,0", WsSlot.unwrap("system,{\"action\":\"rumble,0,0.000,0.000,0\"}"), "stop");
        T.eq("rumble,1,1.0,0.5,300", WsSlot.unwrap("system,{\"action\": \"rumble,1,1.0,0.5,300\"}"), "a space after the colon");
    }

    public static void testEverythingElsePassesAsItCame() {
        T.eq("rumble,0,0.3,0,200", WsSlot.unwrap("rumble,0,0.3,0,200"), "already bare");
        T.eq("system,{\"action\":\"reload\"}", WsSlot.unwrap("system,{\"action\":\"reload\"}"), "another action");
        T.eq("ROLE_UPDATE,{\"slot\":1}", WsSlot.unwrap("ROLE_UPDATE,{\"slot\":1}"), "not a system message");
        T.eq("system,{\"other\":1}", WsSlot.unwrap("system,{\"other\":1}"), "no action");
    }
}
