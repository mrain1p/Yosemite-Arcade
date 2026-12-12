package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Profiles.others (othersHere): after a sign-out, or a sign-in that ran out, Who's playing opens only when someone
 * other than the person in use is saved here; else the sign-in screen. One answer read by the library and by Settings
 * (its words and the screen it opens). Review 2026-12-12 (library-signin 3): an expired sign-in opened Who's playing
 * with only yourself on it, and Settings' words and the screen it opened could disagree.
 */
public final class WhosPlayingOpensOnlyWhenSomeoneElseIsHere {

    private static Profiles.Profile person(String id) {
        Profiles.Profile f = new Profiles.Profile();
        f.id = id;
        f.name = id;
        return f;
    }

    private static List<String> ids(List<Profiles.Profile> l) {
        List<String> out = new ArrayList<>();
        for (Profiles.Profile f : l) out.add(f.id);
        return out;
    }

    public static void testYouAloneAreNobodyElse() {
        T.yes(Profiles.others(Arrays.asList(person("me")), "me").isEmpty(), "only the person in use: the sign-in screen");
    }

    public static void testSomeoneElseSavedHereIsOffered() {
        T.eq(Arrays.asList("ann"), ids(Profiles.others(Arrays.asList(person("me"), person("ann")), "me")), "the other person");
    }

    public static void testAfterASignOutEveryoneLeftIsSomeoneElse() {
        T.eq(Arrays.asList("ann", "bo"), ids(Profiles.others(Arrays.asList(person("ann"), person("bo")), null)), "nobody in use");
        T.yes(Profiles.others(new ArrayList<Profiles.Profile>(), null).isEmpty(), "nobody saved");
    }
}
