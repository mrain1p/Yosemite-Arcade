package com.yosemite.arcade;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * tools/versions.txt names the build tools exactly, and every way the app is built reads it: the PC's finder
 * (tests/_env.ps1), the bash one (tests/_env.sh) and the workflows on GitHub.
 * Found 2026-12-16: both finders took "the newest build-tools 35 or later", so CI built and checked with
 * build-tools 37 while the releases, made on the owner's PC, were built with 35. A workflow that names a version of
 * its own, or takes the runner's newest NDK, brings that back.
 */
public final class EveryBuildUsesThePinnedTools {

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(T.repo(), path).toPath()), StandardCharsets.UTF_8);
    }

    private static Map<String, String> pins() throws Exception {
        Map<String, String> m = new HashMap<>();
        for (String line : read("tools/versions.txt").split("\r?\n")) {
            Matcher x = Pattern.compile("^([a-z][a-z-]*)\\s+(\\S+)").matcher(line);
            if (x.find()) m.put(x.group(1), x.group(2));
        }
        return m;
    }

    public static void testTheFileNamesAllFourExactly() throws Exception {
        Map<String, String> p = pins();
        T.yes(p.getOrDefault("build-tools", "").matches("\\d+\\.\\d+\\.\\d+"), "build-tools is x.y.z, was " + p.get("build-tools"));
        T.yes(p.getOrDefault("platform", "").matches("android-\\d+"), "platform is android-N, was " + p.get("platform"));
        T.yes(p.getOrDefault("ndk", "").matches("\\d+\\.\\d+\\.\\d+"), "ndk is x.y.z, was " + p.get("ndk"));
        T.yes(p.getOrDefault("jdk", "").matches("\\d+"), "jdk is a major version, was " + p.get("jdk"));
    }

    public static void testBothFindersReadTheFileAndTakeNoNewest() throws Exception {
        for (String f : new String[] {"tests/_env.sh", "tests/_env.ps1"}) {
            String s = read(f);
            T.yes(s.contains("versions.txt"), f + " reads tools/versions.txt");
            T.yes(!s.contains("sort -V") && !s.contains("Sort-Object { Get-ToolVersion"), f + " does not pick the newest of anything");
        }
    }

    public static void testNoWorkflowNamesAToolVersionOfItsOwn() throws Exception {
        Map<String, String> p = pins();
        File[] all = new File(T.repo(), ".github/workflows").listFiles();
        T.yes(all != null && all.length > 0, "there are workflows");
        for (File f : all) {
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            String n = f.getName();
            T.yes(!Pattern.compile("build-tools[;/]\\d").matcher(s).find(), n + " takes build-tools from tools/versions.txt, not a number of its own");
            T.yes(!Pattern.compile("\"ndk;\\d").matcher(s).find(), n + " takes the NDK from tools/versions.txt");
            T.yes(!s.contains("ANDROID_NDK_LATEST_HOME"), n + " does not take the runner's newest NDK");
            Matcher j = Pattern.compile("java-version:\\s*'?([0-9.]+)'?").matcher(s);
            while (j.find()) T.eq(p.get("jdk"), j.group(1), n + " sets up the JDK tools/versions.txt names");
            // (the old-Android check's own platform, android-24, is the app's floor and is named where it is used)
            Matcher a = Pattern.compile("platforms;android-(\\d+)").matcher(s);
            while (a.find()) T.eq("24", a.group(1), n + " names no platform but the old-Android one");
        }
    }
}
