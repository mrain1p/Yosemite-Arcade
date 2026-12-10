package com.yosemite.arcade;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The controller's Spread (Michael, 2026-12-10: "the spread should also have an intermediate option"): Wide, Auto,
 * Close and Medium, halfway between Wide and Close. Medium is number 3, so a choice kept before (0 Wide, 1 Auto,
 * 2 Close, in Store.padSpread and the phone page's arcade.padSpread) means what it meant; a tap goes Auto, Wide,
 * Medium, Close and round. The app (TouchFace, the game menu's row) and the pages (pad_touch.js, the strip) agree.
 */
public final class SpreadHasAMediumStepAndKeepsTheOldChoices {

    public static void testTheKeptNumbersKeepTheirMeaning() {
        T.eq("Wide", TouchFace.SPREAD_NAMES[0], "0 is Wide");
        T.eq("Auto", TouchFace.SPREAD_NAMES[1], "1 is Auto");
        T.eq("Close", TouchFace.SPREAD_NAMES[2], "2 is Close");
        T.eq("Medium", TouchFace.SPREAD_NAMES[3], "3 is the new Medium");
    }

    public static void testATapGoesThroughEveryValueOutwardToInward() {
        int v = 1;
        StringBuilder seen = new StringBuilder();
        for (int i = 0; i < 4; i++) { v = TouchFace.next(TouchFace.SPREAD_ORDER, v, 4); seen.append(TouchFace.SPREAD_NAMES[v]).append(' '); }
        T.eq("Wide Medium Close Auto ", seen.toString(), "from Auto");
        T.eq(1, TouchFace.next(TouchFace.SPREAD_ORDER, 9, 4), "a value it doesn't know goes to Auto");
        T.eq(0, TouchFace.next(null, 2, 3), "the others go 0, 1, 2 and round");
    }

    public static void testThePagesSayTheSame() throws Exception {
        String js = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/assets/pad_touch.js").toPath()), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("spread: \\[([^\\]]*)\\], lift").matcher(js);
        T.yes(m.find(), "pad_touch.js has PadTouch.VALUES.spread");
        StringBuilder want = new StringBuilder();
        for (String n : TouchFace.SPREAD_NAMES) want.append(want.length() > 0 ? ", " : "").append('\'').append(n).append('\'');
        T.eq(want.toString(), m.group(1), "the strip's words are the app's, in the same numbers");
        Matcher o = Pattern.compile("ORDER = \\{ spread: \\[([^\\]]*)\\] \\}").matcher(js);
        T.yes(o.find(), "pad_touch.js has PadTouch.ORDER.spread");
        T.eq(java.util.Arrays.toString(TouchFace.SPREAD_ORDER), "[" + o.group(1) + "]", "and goes through them in the same order");
        String phone = new String(Files.readAllBytes(new java.io.File(T.repo(), "app/assets/phone.html").toPath()), StandardCharsets.UTF_8);
        T.yes(phone.contains("Math.min(3, +(localStorage.getItem('arcade.padSpread')"), "the phone page keeps Medium (3) when it reads the choice back");
        T.yes(phone.contains("PadTouch.next('spread'"), "and its tap goes the same way");
    }
}
