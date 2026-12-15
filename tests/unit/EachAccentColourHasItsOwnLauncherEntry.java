package com.yosemite.arcade;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The app's icon on a launcher and its banner on a TV's home screen follow the accent colour (AppIcon): the manifest
 * has one launcher entry per colour, in UiPrefs.ACCENT_IDS order, each with its own icon and banner, all opening the
 * start screen, and only purple's is on until the player picks another. A colour added in Settings without its
 * entry, or an entry without its pictures, would leave the launcher without the app or the build without a picture.
 */
public final class EachAccentColourHasItsOwnLauncherEntry {

    private static String manifest() throws Exception {
        String m = new String(Files.readAllBytes(new File(T.repo(), "app/AndroidManifest.xml").toPath()), StandardCharsets.UTF_8);
        return m.replaceAll("(?s)<!--.*?-->", "");
    }

    private static String attr(String tag, String name) {
        Matcher m = Pattern.compile("android:" + name + "=\"([^\"]*)\"").matcher(tag);
        return m.find() ? m.group(1) : null;
    }

    /** The whole activity-alias element named name, or null. */
    private static String entry(String manifest, String name) {
        Matcher m = Pattern.compile("(?s)<activity-alias\\s[^>]*android:name=\"" + Pattern.quote(name) + "\"[^>]*>.*?</activity-alias>").matcher(manifest);
        return m.find() ? m.group() : null;
    }

    /** A picture of that name in that res folder, whatever its kind (png, webp, xml). */
    private static boolean picture(String folder, String name) {
        File[] in = new File(T.repo(), "app/res/" + folder).listFiles();
        if (in != null) for (File f : in) if (f.getName().startsWith(name + ".")) return true;
        return false;
    }

    public static void testOneEntryPerAccentColour() {
        T.eq(UiPrefs.ACCENT_IDS.length, AppIcon.ENTRY.length, "launcher entries against accent colours");
        T.eq("purple", UiPrefs.ACCENT_IDS[AppIcon.ON_BY_DEFAULT], "the entry on by default is purple's, the default accent");
        T.eq(".HomeActivity", AppIcon.ENTRY[AppIcon.ON_BY_DEFAULT], "purple's entry keeps the old launcher name (rule 15)");
    }

    public static void testEachEntryOpensTheStartScreenWithItsOwnColours() throws Exception {
        String m = manifest();
        for (int i = 0; i < AppIcon.ENTRY.length; i++) {
            String name = AppIcon.ENTRY[i], id = UiPrefs.ACCENT_IDS[i], e = entry(m, name);
            T.yes(e != null, "the manifest has the launcher entry " + name);
            T.eq(".StartActivity", attr(e, "targetActivity"), name + " opens the start screen");
            T.eq("true", attr(e, "exported"), name + " is open to the launcher");
            T.yes(e.contains("android.intent.category.LAUNCHER\""), name + " is on a phone's launcher");
            T.yes(e.contains("android.intent.category.LEANBACK_LAUNCHER\""), name + " is on a TV's home screen");
            boolean purple = i == AppIcon.ON_BY_DEFAULT;
            T.eq(purple ? null : "false", attr(e, "enabled"), name + (purple ? " is on until another colour is picked" : " is off until its colour is picked"));
            String icon = purple ? "ic_launcher" : "ic_launcher_" + id, banner = purple ? "banner" : "banner_" + id;
            T.eq("@mipmap/" + icon, attr(e, "icon"), name + "'s icon");
            T.eq("@drawable/" + banner, attr(e, "banner"), name + "'s banner");
            for (String d : new String[]{"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"})
                T.yes(picture("mipmap-" + d, icon), icon + " in mipmap-" + d);
            T.yes(picture("mipmap-anydpi-v26", icon), icon + " as an adaptive icon");
            for (String d : new String[]{"xhdpi", "xxhdpi", "xxxhdpi"})
                T.yes(picture("drawable-" + d, banner), banner + " in drawable-" + d);
            String sfx = purple ? "" : "_" + id;
            T.yes(picture("drawable-nodpi", "logo_mark_small" + sfx), "the top bar's mark for " + id);
            T.yes(picture("drawable-nodpi", "players_mountain" + sfx), "the Players mountain for " + id);
        }
    }

    /** The start screen itself is on no launcher: otherwise a second icon would stay whatever the colour. */
    public static void testOnlyTheEntriesAreOnTheLauncher() throws Exception {
        Matcher m = Pattern.compile("android\\.intent\\.category\\.LAUNCHER\"").matcher(manifest());
        int n = 0;
        while (m.find()) n++;
        T.eq(AppIcon.ENTRY.length, n, "launcher entries in the manifest");
    }

    public static void testAStoredSettingSaysWhatItWasSetTo() {
        for (boolean byDefault : new boolean[]{true, false})
            for (boolean on : new boolean[]{true, false})
                T.eq(on, AppIcon.isOn(AppIcon.setting(on, byDefault), byDefault), "on " + on + ", on by default " + byDefault);
    }
}
