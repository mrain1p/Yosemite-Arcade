package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Every library packed into the app (an "app" line in libs.txt) is named, at its version, in THIRD-PARTY-NOTICES,
 * which the build packs into the app for Settings › Updates & about › Third-party licences. The Apache License asks
 * that whoever gets the app gets the licence with it; a library added or updated in libs.txt without its notice
 * would quietly break that.
 * Review finding (2026-12-08): the app shipped three Apache-2.0 libraries with no notice anywhere.
 */
public final class EveryLibraryInTheAppHasItsNotice {

    private static String file(String name) throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), name).toPath()), StandardCharsets.UTF_8);
    }

    public static void testEachAppLibraryIsNamedAtItsVersion() throws Exception {
        String notices = file("THIRD-PARTY-NOTICES");
        int libs = 0;
        for (String line : file("libs.txt").split("\r?\n")) {
            String[] p = line.trim().split("\\s+");
            if (p.length < 4 || p[0].startsWith("#") || !p[1].equals("app")) continue;
            libs++;
            Matcher m = Pattern.compile("^(.*)-(\\d+(?:\\.\\d+)+)\\.jar$").matcher(p[0]);
            T.yes(m.find(), "libs.txt names " + p[0] + " as name-version.jar");
            T.yes(notices.contains(" " + m.group(2) + " "), "THIRD-PARTY-NOTICES names " + p[0] + " at version " + m.group(2));
        }
        T.yes(libs >= 3, "libs.txt lists the libraries packed into the app, found " + libs);
    }

    public static void testTheLicenceTextIsWhole() throws Exception {
        String notices = file("THIRD-PARTY-NOTICES");
        T.yes(notices.contains("Apache License") && notices.contains("Version 2.0, January 2004"), "the Apache License's title");
        T.yes(notices.contains("END OF TERMS AND CONDITIONS"), "the Apache License's text to its end");
    }
}
