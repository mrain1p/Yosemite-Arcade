package com.yosemite.arcade;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A console's facts, one row per console slug (RomM's), all in one table (plain Java). Adding a console is one row.
 * <ul>
 * <li>tag: the short name on covers ("GC", "N64"; BrowseUi.shortName, which makes one from RomM's name otherwise).</li>
 * <li>chip: its name on Search's Console control ("GameCube"; BrowseUi.chipName, else RomM's name without its
 *     maker).</li>
 * <li>hue: its colour on the boards, in degrees (a console's page and grid, GamesActivity; others from the name,
 *     BrowseUi.nameHue).</li>
 * <li>tile: one of LibraryTiles.HUES for its art tiles (Home, Consoles; others by the name's hash). Two colours for one
 *     console, the board's and the tiles' palette: kept as they were drawn, not made one (a change players would
 *     see).</li>
 * <li>web: RomM plays it in the browser (EmulatorJS; RomM 5.4.1 frontend/src/utils _EJS_CORES_MAP, not served by its
 *     API). Left out: PSP and DOS, whose cores need multi-threading (https + a proxy header), which a TV usually
 *     doesn't have. Many slugs here are RomM's other names for a console that plays the same way.</li>
 * </ul>
 * -1 / null: the table doesn't say (the caller's own rule then).
 */
final class Consoles {
    private Consoles() { }

    static final class Row {
        final String slug, tag, chip;
        final int hue, tile;
        final boolean web;

        Row(String slug, String tag, String chip, int hue, int tile, boolean web) {
            this.slug = slug;
            this.tag = tag;
            this.chip = chip;
            this.hue = hue;
            this.tile = tile;
            this.web = web;
        }
    }

    private static final Map<String, Row> ROWS = new HashMap<>();
    private static final boolean WEB = true, NO = false;

    private static void c(String slug, String tag, String chip, int hue, int tile, boolean web) {
        Row was = ROWS.put(slug, new Row(slug, tag, chip, hue, tile, web));
        if (was != null) throw new IllegalStateException("two rows for " + slug);
    }

    /** Slugs with nothing to say but that they play in the browser. */
    private static void web(String... slugs) { for (String s : slugs) c(s, null, null, -1, -1, WEB); }

    static {
        //  slug, cover tag, Search's chip, board hue, tile hue, in the browser
        c("ngc", "GC", "GameCube", 265, 0, NO);
        c("wii", "Wii", "Wii", 190, 2, NO);
        c("wiiu", "Wii U", "Wii U", 185, 2, NO);
        c("n64", "N64", "N64", 110, 1, WEB);
        c("snes", "SNES", "SNES", 275, 0, WEB);
        c("nes", "NES", "NES", 0, 4, WEB);
        c("nds", "DS", "DS", 200, 2, WEB);
        c("3ds", "3DS", "3DS", 350, 4, NO);
        c("gba", "GBA", "GBA", 250, 3, WEB);
        c("gbc", "GBC", "GBC", 285, 0, WEB);
        c("gb", "GB", "Game Boy", 95, 1, WEB);
        c("psx", "PS1", "PS1", 215, 3, WEB);
        c("ps2", "PS2", "PS2", 220, 3, NO);
        c("psp", "PSP", "PSP", 230, 3, NO);
        c("genesis", "GEN", "Genesis", 5, 4, WEB);
        c("dc", "DC", "Dreamcast", 25, 5, NO);
        c("saturn", "SAT", "Saturn", 240, 3, WEB);
        c("segacd", "SCD", "Sega CD", 205, -1, WEB);
        c("sms", "SMS", "Master System", 355, 4, WEB);
        c("sega-pico", "PICO", null, 320, 6, NO);
        c("arcade", "ARC", "Arcade", 300, 6, WEB);
        c("neogeoaes", "NEO", "Neo Geo", 45, 5, WEB);
        c("c64", "C64", "C64", 35, 5, WEB);
        c("amiga", "AMI", "Amiga", 15, 5, WEB);
        c("atari2600", "2600", "Atari 2600", 25, -1, WEB);
        c("vectrex", "VEC", null, 160, 2, NO);
        c("pokemon-mini", "PM", null, -1, 0, NO);
        c("gamegear", "GG", "Game Gear", -1, -1, WEB);
        c("sega32", "32X", "32X", -1, -1, WEB);
        c("tg16", "PCE", "TurboGrafx-16", -1, -1, WEB);
        c("turbografx16--1", "PCE", "TurboGrafx-16", -1, -1, NO);
        c("ps3", "PS3", "PS3", -1, -1, NO);
        c("xbox", "XBOX", "Xbox", -1, -1, NO);
        c("switch", "NSW", "Switch", -1, -1, NO);
        c("virtualboy", "VB", "Virtual Boy", -1, -1, WEB);
        c("atari7800", "7800", null, -1, -1, WEB);
        c("atari5200", "5200", null, -1, -1, WEB);
        c("lynx", "LYNX", null, -1, -1, WEB);
        c("jaguar", "JAG", null, -1, -1, WEB);
        c("ngp", "NGP", null, -1, -1, NO);
        c("ngpc", "NGPC", null, -1, -1, NO);
        c("wonderswan", "WS", null, -1, -1, WEB);
        c("wonderswan-color", "WSC", null, -1, -1, WEB);
        c("colecovision", "CV", null, -1, 1, WEB);
        c("msx", "MSX", null, -1, -1, NO);
        c("msx2", "MSX2", null, -1, -1, NO);
        c("dos", "DOS", "DOS", -1, -1, NO);
        c("zxs", "ZX", null, -1, -1, WEB);
        c("3do", "3DO", null, -1, -1, WEB);
        c("nintendo-dsi", "DSi", null, -1, -1, WEB);
        c("n3ds", "N3DS", "New 3DS", -1, -1, NO);
        c("sg1000", "SG-1000", null, -1, -1, NO);
        c("atari-st", "ST", null, -1, -1, NO);
        c("atari-jaguar-cd", "JAG CD", null, -1, -1, NO);
        c("jaguar-cd", "JAG CD", null, -1, -1, NO);
        c("supervision", "SV", null, -1, -1, NO);
        c("supergrafx", "SGX", null, -1, -1, WEB);
        c("epoch-super-cassette-vision", "SCV", null, -1, -1, NO);
        c("fairchild-channel-f", "CH F", null, -1, -1, NO);
        c("odyssey-2", "O2", null, -1, -1, NO);
        c("odyssey", "ODY", null, -1, -1, NO);
        c("intellivision", "INTV", null, -1, -1, NO);
        c("neo-geo-cd", "NGCD", null, -1, 5, NO);
        c("neo-geo", "NEO", null, -1, -1, NO);
        c("neo-geo-pocket", "NGP", null, -1, -1, WEB);
        c("neo-geo-pocket-color", "NGPC", null, -1, -1, WEB);
        c("arcadia-2001", "A2001", null, -1, -1, NO);
        c("amiga-cd32", "CD32", null, -1, -1, WEB);
        c("amiga-cdtv", "CDTV", null, -1, -1, NO);
        c("turbografx-cd", "PCE CD", null, -1, -1, WEB);
        c("pocket-challenge-v2", "PCV2", null, -1, -1, NO);
        c("benesse-pocket-challenge-v2", "PCV2", null, -1, -1, NO);
        c("psvita", "VITA", "Vita", -1, -1, NO);
        c("ps4", "PS4", null, -1, -1, NO);
        c("xbox360", "X360", "Xbox 360", -1, -1, NO);
        c("famicom", "FC", "Famicom", -1, 4, WEB);
        c("sfam", "SFC", "Super Famicom", -1, -1, WEB);
        c("fds", "FDS", null, -1, -1, WEB);
        c("vic-20", "VIC", null, -1, -1, WEB);
        c("c-plus-4", "+4", null, -1, -1, WEB);
        c("cpc", "CPC", "Amstrad", -1, -1, NO);
        c("amstrad-cpc", "CPC", "Amstrad", -1, -1, NO);
        c("acpc", null, "Amstrad", -1, -1, WEB);
        c("philips-cd-i", "CD-i", null, -1, -1, WEB);
        c("x68000", "X68K", null, -1, -1, NO);
        c("atari8bit", "A8", null, -1, -1, NO);
        c("atari-8-bit", "A8", null, -1, -1, NO);
        c("g-and-w", "G&W", null, -1, -1, NO);
        c("64dd", "64DD", null, -1, -1, NO);
        c("satellaview", "BS", null, -1, -1, NO);
        c("pc-fx", "PC-FX", null, -1, -1, WEB);
        c("sega-cd", "SCD", null, -1, -1, NO);
        c("game-gear", "GG", null, -1, -1, NO);
        c("leapster", "LEAP", null, -1, -1, NO);
        c("vsmile", "VSM", null, -1, -1, NO);
        c("zeebo", "ZEEBO", null, -1, -1, NO);
        c("gp32", "GP32", null, -1, -1, NO);
        c("casio-loopy", "LOOPY", null, -1, -1, NO);
        c("game-dot-com", "G.COM", null, -1, -1, NO);
        c("adventure-vision", "AV", null, -1, -1, NO);
        c("ngage", "NGAGE", null, -1, -1, NO);
        c("mame", "ARC", null, -1, -1, NO);
        c("fbneo", "ARC", null, -1, -1, NO);
        c("scummvm", "ScummVM", null, -1, -1, NO);
        c("genesis-slash-megadrive", null, "Genesis", -1, -1, NO);
        c("megadrive", null, "Mega Drive", -1, -1, NO);
        web("neogeomvs", "atari-2600-plus", "cpet", "commodore-64c", "c128", "commmodore-128", "doom",
                "atari-lynx-mkii", "game-televisison", "new-style-nes", "ique-player", "nintendo-ds-lite",
                "nintendo-dsi-xl", "game-boy-pocket", "game-boy-light", "game-boy-adavance-sp", "game-boy-micro",
                "sega-mark-iii", "sega-game-box-9", "sega-master-system-ii", "master-system-super-compact",
                "master-system-girl", "sega-mega-drive-2-slash-genesis", "sega-mega-jet", "mega-pc", "tera-drive",
                "sega-nomad", "super-nintendo-original-european-version", "super-famicom-shvc-001",
                "super-famicom-jr-model-shvc-101", "new-style-super-nes-model-sns-101", "swancrystal");
    }

    /** The console's row, or null when the table has none. */
    static Row of(String slug) { return slug == null ? null : ROWS.get(slug); }

    static String tag(String slug) { Row r = of(slug); return r == null ? null : r.tag; }

    static String chip(String slug) { Row r = of(slug); return r == null ? null : r.chip; }

    /** The consoles a sentence or a row of chips names first: the big ones people know, in this order. */
    private static final String[] HEADLINE = { "switch", "ps2", "ngc", "wii", "ps3", "wiiu", "3ds", "psp", "n64", "psx", "dc", "saturn" };

    /**
     * Streamed consoles by their short names, the best known first (HEADLINE), then the rest by name. A console with no
     * short name (a slug only) is left out: a list of names never shows a raw slug.
     */
    static List<String> named(Collection<String> slugs) {
        List<String> first = new ArrayList<>(), rest = new ArrayList<>();
        if (slugs == null) return first;
        for (String h : HEADLINE) if (slugs.contains(h) && chip(h) != null) first.add(chip(h));
        for (String s : slugs) {
            String c = chip(s);
            if (c == null || c.isEmpty() || first.contains(c) || rest.contains(c)) continue;
            boolean head = false;
            for (String h : HEADLINE) if (h.equals(s)) head = true;
            if (!head) rest.add(c);
        }
        Collections.sort(rest, String.CASE_INSENSITIVE_ORDER);
        first.addAll(rest);
        return first;
    }

    /** The board's hue in degrees, or -1. */
    static int hue(String slug) { Row r = of(slug); return r == null ? -1 : r.hue; }

    /** The tile palette's index (LibraryTiles.HUES), or -1. */
    static int tile(String slug) { Row r = of(slug); return r == null ? -1 : r.tile; }

    /** RomM plays it in the browser (EmulatorJS). */
    static boolean inBrowser(String slug) { Row r = of(slug); return r != null && r.web; }

    /** How many rows (the tests' count). */
    static int size() { return ROWS.size(); }
}
