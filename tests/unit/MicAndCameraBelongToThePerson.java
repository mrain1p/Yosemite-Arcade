package com.yosemite.arcade;

/** Review S15: mic and camera choices are kept with each person, so the next person never starts with the last one's camera on. */
public final class MicAndCameraBelongToThePerson {
    public static void testTheyAreAmongAPersonsOwnSettings() {
        java.util.Set<String> names = new java.util.HashSet<>();
        for (Prefs.Key k : Prefs.PERSON) names.add(k.name);
        for (String n : new String[]{"sendMic", "sendCam", "micChoice", "camChoice", "micTvChoice"})
            T.yes(names.contains(n), n + " is kept per person");
    }
}
