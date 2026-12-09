package com.yosemite.arcade;

import android.view.KeyEvent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Buttons is the app's one table of the standard buttons: Android's key, the label, what each does on a menu. The
 * phone page keeps its own copies (a page on the stream server can't ask the TV): MENU_BUTTONS, the buttons it leaves
 * lit while a TV's menu is open, and the room frames it sends a TV (padToTv 0x51, home 0x52). They are held to the
 * app's here. Review 2026-12-08 (PP-C5): the table was written three times in Java, and the page's copies unchecked.
 */
public final class ThePhonePageAndTheAppKnowTheSameButtons {

    private static String page() throws Exception {
        return new String(Files.readAllBytes(new java.io.File(T.repo(), "app/assets/phone.html").toPath()), StandardCharsets.UTF_8);
    }

    /** The buttons that work our menus: those with a menu key, and Home (it opens and closes the menu). */
    private static List<Integer> appMenuButtons() {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < Buttons.COUNT; i++) if (Buttons.menuKey(i) != 0 || i == Buttons.HOME) out.add(i);
        return out;
    }

    public static void testThePageLightsTheButtonsTheMenuReads() throws Exception {
        Matcher m = Pattern.compile("var MENU_BUTTONS = \\[([0-9, ]+)\\];").matcher(page());
        T.yes(m.find(), "phone.html has `var MENU_BUTTONS = [...];`");
        List<Integer> page = new ArrayList<>();
        for (String s : m.group(1).split(",")) page.add(Integer.parseInt(s.trim()));
        T.eq(appMenuButtons().toString(), page.toString(), "the page's MENU_BUTTONS (expected: Buttons.menuKey and Home)");
    }

    public static void testAPhonesButtonsOnAMenu() {
        T.eq(KeyEvent.KEYCODE_BUTTON_A, Buttons.menuKey(Buttons.A), "A is A (OK where nothing takes it)");
        T.eq(KeyEvent.KEYCODE_BACK, Buttons.menuKey(Buttons.B), "B is Back");
        T.eq(KeyEvent.KEYCODE_DPAD_LEFT, Buttons.menuKey(Buttons.LEFT), "the D-pad moves");
        T.eq(0, Buttons.menuKey(Buttons.START), "Start does nothing on a menu");
        T.eq(0, Buttons.menuKey(Buttons.HOME), "Home has its own way");
    }

    public static void testLabels() {
        T.eq("LB", Buttons.label(Buttons.LB), "a shoulder");
        T.eq("Select", Buttons.label(Buttons.SELECT), "Select");
        T.eq("Home", Buttons.label(Buttons.HOME), "Home");
        T.eq("Home", Buttons.label(40), "past the last: Home, as the controller test always said");
    }

    public static void testThePagesRoomFramesAreTheAppsOwn() throws Exception {
        String p = page();
        T.yes(Pattern.compile("function padToTv\\(kind, i, v\\) \\{[^}]*f\\[8\\] = 0x" + Integer.toHexString(StreamParty.FRAME_PAD) + ";").matcher(p).find(),
                "padToTv sends FRAME_PAD (0x" + Integer.toHexString(StreamParty.FRAME_PAD) + ")");
        T.yes(Pattern.compile("f\\[8\\] = 0x" + Integer.toHexString(StreamParty.FRAME_HOME) + "; f\\[10\\] = \\(k >> 8\\) & 0xFF; f\\[11\\] = k & 0xFF;").matcher(p).find(),
                "home() sends FRAME_HOME (0x" + Integer.toHexString(StreamParty.FRAME_HOME) + ") with the TV's number");
        byte[] pad = PadSeat.padBytes(1, 2, -0.5f);
        T.eq((byte) StreamParty.FRAME_PAD, pad[8], "the app's pad frame");
        T.eq((byte) 1, pad[9], "a stick");
        T.eq((byte) 2, pad[10], "its index");
        T.eq((byte) (-50 & 0xFF), pad[11], "hundredths, as the page's Math.round(v * 100) & 0xFF");
        byte[] home = PadSeat.homeBytes(4321);
        T.eq((byte) StreamParty.FRAME_HOME, home[8], "the app's Home frame");
        T.eq(4321, ((home[10] & 0xFF) << 8) | (home[11] & 0xFF), "the TV's number");
    }
}
