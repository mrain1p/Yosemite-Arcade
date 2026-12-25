package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A call that goes through the hangout carries voice only. The tiles say so: theirs "Voice only", and yours, while your
 * camera is on, who can't see it (PartyCall.unseenBy), or a tile without a picture looks like a fault.
 */
public class APartyTileSaysVoiceOnly {
    private static String read(String f) throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), f).toPath()), StandardCharsets.UTF_8);
    }

    private static PartyCall.Person person(String name, boolean relay) {
        PartyCall.Person p = new PartyCall.Person();
        p.name = name;
        p.relay = relay;
        return p;
    }

    public static void testEveryoneDirectSaysNothing() {
        Map<String, PartyCall.Person> all = new LinkedHashMap<>();
        all.put("@me", person("@me", false));
        all.put("sam", person("Sam", false));
        T.eq(null, PartyCall.unseenBy(all), "everyone sees the camera: nothing is said");
    }

    public static void testOnePersonIsNamedAsTheyWriteIt() {
        Map<String, PartyCall.Person> all = new LinkedHashMap<>();
        all.put("@me", person("@me", true)); // our own entry never counts
        all.put("sam", person("Sam", true));
        all.put("kim", person("Kim", false));
        T.eq("Sam can't see it", PartyCall.unseenBy(all), "one person, by name");
    }

    public static void testSeveralAreCounted() {
        Map<String, PartyCall.Person> all = new LinkedHashMap<>();
        all.put("sam", person("Sam", true));
        all.put("kim", person("Kim", true));
        T.eq("2 people can't see it", PartyCall.unseenBy(all), "several are counted");
    }

    public static void testTheCallPageSaysWhoIsVoiceOnly() throws Exception {
        String page = read("app/assets/call.html");
        T.yes(page.contains("relay: rl"), "call.html tells the app whose voice comes through the hangout");
        String act = read("app/java/com/yosemite/arcade/PartyActivity.java");
        T.yes(act.contains("bits.add(\"Voice only\")"), "the tile says Voice only");
    }
}
