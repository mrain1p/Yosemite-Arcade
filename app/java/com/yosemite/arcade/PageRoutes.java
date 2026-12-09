package com.yosemite.arcade;

import android.net.Uri;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The RomM website's addresses as the website view reads them, in one place (plain Java): which of RomM's routes is a
 * game (streamed or in the browser), a sign-in page or a game's page, the rom id in them, and whether an address is on
 * the server at all ({@link #onServer}). tv.js keeps its own copies of the route shapes (it runs in the page); they
 * are the same patterns. Review 2026-12-08, WL-C7.
 */
final class PageRoutes {

    private PageRoutes() { }

    /** RomM's web stream pages (the app's own player takes every one: {@link #streamRom}). */
    private static final Pattern STREAM = Pattern.compile("^/(rom/\\d+/stream|stream/|streaming/).*");
    /** RomM's in-browser player (EmulatorJS, js-dos): the game runs on this device. */
    private static final Pattern PLAYER = Pattern.compile("^/rom/(\\d+)/(ejs|jsdos)/?$");
    /** A game's Stream page. */
    private static final Pattern GAME_STREAM = Pattern.compile("^/rom/(\\d+)/stream/?$");
    /** A game's own page. */
    private static final Pattern GAME_PAGE = Pattern.compile("^/rom/\\d+/?$");
    /** Any page of a game: its rom id. */
    private static final Pattern ROM = Pattern.compile("^/rom/(\\d+)/");
    /** A route the library asks for that opens the in-browser player (its query, ?arcadeplay=1, may follow). */
    private static final Pattern PLAYER_ROUTE = Pattern.compile("^/rom/(\\d+)/(ejs|jsdos)(/|\\?|$)");

    /** The path of an address ("" for none). */
    static String path(String url) {
        if (url == null || url.isEmpty()) return "";
        String p = Uri.parse(url).getPath();
        return p == null ? "" : p;
    }

    /** RomM's in-browser player page. */
    static boolean isPlayer(String url) { return PLAYER.matcher(path(url)).matches(); }

    /** One of RomM's web stream pages. */
    static boolean isStream(String url) { return STREAM.matcher(path(url)).matches(); }

    /** Any game: streamed from the server or played in the browser. */
    static boolean isGame(String url) { return isStream(url) || isPlayer(url); }

    /** A game's own page (/rom/12). */
    static boolean isGamePage(String path) { return path != null && GAME_PAGE.matcher(path).matches(); }

    /** RomM's sign-in pages (going back into one looked like being signed out). */
    static boolean isSignedOutPage(String path) {
        return path != null && (path.startsWith("/login") || path.startsWith("/setup") || path.startsWith("/register")
                || path.startsWith("/reset-password"));
    }

    /** The game a Stream page asks for (0: not one). */
    static int streamRom(String path) {
        Matcher m = GAME_STREAM.matcher(path == null ? "" : path);
        return m.matches() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** The game any page of a game belongs to (0: none). */
    static int romOf(String url) {
        Matcher m = ROM.matcher(path(url) + "/");
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** The game a route the library asked for plays in the browser (0: it opens no player). */
    static int playerRom(String route) {
        Matcher m = PLAYER_ROUTE.matcher(route == null ? "" : route);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** A player page's address (toobig's path), the game's page (/rom/12); null when it isn't a player page. */
    static String gamePageOfPlayer(String playerPath) {
        Matcher m = PLAYER.matcher(playerPath == null ? "" : playerPath);
        return m.matches() ? "/rom/" + m.group(1) : null;
    }

    /**
     * The page Back from the library's route returns to the library on: the route without its query, its player or
     * stream step and its last slash (/rom/12/ejs?arcadeplay=1 is /rom/12).
     */
    static String libraryPage(String route) {
        if (route == null) return null;
        return route.replaceAll("\\?.*$", "").replaceAll("/(ejs|jsdos|stream)/?$", "").replaceAll("/+$", "");
    }

    /**
     * The address a rebuilt page opens: a player page can't be loaded on its own (it loses the chosen core), so the
     * game's page instead; any other as it is.
     */
    static String reloadable(String url) {
        String game = gamePageOfPlayer(path(url));
        return game == null ? url : Romm.origin(url) + game;
    }

    /**
     * An address's origin in the one spelling (Romm.origin); an address kept without its scheme is http (an address
     * saved as typed: "192.168.0.10:7777").
     */
    static String originOf(String address) {
        if (address == null || address.isEmpty()) return null;
        return Romm.origin(address.contains("://") ? address : "http://" + address);
    }

    /**
     * Whether an address is on the server: one of its addresses by scheme, host and port, in one spelling. Never by
     * host name alone: another service on the same machine (a NAS's own pages on another port) is not RomM, and gets
     * no bridge, no picture or core from the app's copies, and opens no page here. Review 2026-12-08, WL-D15.
     */
    static boolean onServer(String url, String... addresses) {
        String k = Romm.origin(url);
        if (k == null) return false;
        for (String a : addresses) if (k.equals(originOf(a))) return true;
        return false;
    }

    /**
     * Where RomM's login page sends you once signed in: its "next", when that is a path on this server, else "/"
     * ("//other.example" and "/\other.example" are other sites).
     */
    static String nextAfterLogin(String loginUrl) {
        String next = null;
        try { next = Uri.parse(loginUrl).getQueryParameter("next"); } catch (Exception ignored) { /* none */ }
        return next != null && next.matches("/(?![/\\\\])[^\\r\\n]*") ? next : "/";
    }

    /** A single sign-on's trip off the server: this long at most... */
    static final long AWAY_MS = 15 * 60_000L;
    /** ...on this many hosts at most. */
    static final int AWAY_HOSTS = 6;

    /** Whether a page off the server may open during a single sign-on: within its time, on a host already visited or one of its few. */
    static boolean awayAllowed(long sinceMs, int hosts, boolean knownHost) {
        return sinceMs >= 0 && sinceMs < AWAY_MS && (knownHost || hosts < AWAY_HOSTS);
    }
}
