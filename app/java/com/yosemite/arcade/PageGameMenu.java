package com.yosemite.arcade;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The game menu over a game in the website view (board TvGameMenu; a {@link PlayMenu}): L3 + R3, hold Select, hold
 * Back, Menu, or plain Back in an in-browser game. EmulatorJS's own controls (save and load state, swap disc, its
 * menu, mute; RomM's Save and quit and Quit), who is playing, the phones' panel; the game paused while it is open.
 * The game's header (name, console, box art) is asked of RomM once per game. Its owner (MainActivity) gives it the
 * page and says when the game starts and who came or went. Main thread. Review 2026-12-08, WL-C2 seam 1.
 */
final class PageGameMenu {

    /** What the menu needs from the screen it is drawn on. */
    interface Host {
        /** The page's view now (null: none). */
        WebView web();
        /** The page's address now. */
        String url();
        /** Asks the page; a page that hangs gets the way out offered instead of an answer (MainActivity.askPage). */
        void ask(String js, ValueCallback<String> then);
        /** The in-browser game's phone players (started on first use). */
        PagePhones phones();
        /** The phones if they were started (null: none yet). */
        PagePhones phonesIfAny();
        /** A menu opens over the page / closed (focus, the pads, the badge, what waited for a safe moment). */
        void opening();
        void closed();
        /** Closes every menu over the page, this one and the screen's own panels. */
        void closeAll();
        /** A short note over the page. */
        void notice(String text);
    }

    private final Activity a;
    private final FrameLayout root;
    private final PadBridge pads;
    private final Host host;
    private final PlayersKit kit;

    private PlayMenu menu;           // the menu (sidebar + panels) while it is open
    private PlayMenu.Row phonesRow;  // its "Players & invites" row
    private int rom;                 // the game the header below belongs to
    private String name, platform, slug;
    private Bitmap cover;
    private long gameAt, savedAt;    // when this game started, when the menu last saved a state (0 = not yet)
    private boolean ejsMenuOpen;     // EmulatorJS's own menu was opened from here: Back closes it first

    PageGameMenu(Activity a, FrameLayout root, PadBridge pads, Host host) {
        this.a = a;
        this.root = root;
        this.pads = pads;
        this.host = host;
        kit = new PlayersKit(a, new PlayersKit.Host() {
            @Override public PlayMenu menu() { return menu; }
            @Override public void backToGame() { host.closeAll(); }
            @Override public void notice(String text) { host.notice(text); }
            @Override public boolean leavingEndsGame() { return false; } // the game runs in the page: it stays
        });
    }

    boolean isOpen() { return menu != null; }

    /** Closes it (and its panels). */
    void close() { if (menu != null) menu.close(); }

    /** Back / B: the panel on top closes first, then the menu. */
    void back() { if (menu != null && !menu.back()) menu.close(); }

    /** A game started on the page: the header's "12 min tonight" counts from now. */
    void gameStarted() {
        gameAt = System.currentTimeMillis();
        savedAt = 0;
    }

    /**
     * Someone took seat `seat` (1-based): said over the game; when the menu waits in Add player for one, they're in,
     * back to the game (an open Players & invites panel shows them instead). True when it closed.
     */
    boolean joined(int seat, String name, boolean rejoined) {
        return kit.joined(seat, name, rejoined, PlayMenu.Kind.ADD_PLAYER);
    }

    /** The controller on seat `seat` (1-based) went: said over the game (PlayersKit.left). */
    void left(int seat) { kit.left(seat); }

    /** EmulatorJS's own settings button in its menu bar (shown ones only), or null. From EmulatorJS's own list of its
     *  buttons (RomM words the label in the website's language); by the English label only when that list is gone.
     *  By textContent: while its menu is open the button's label is hidden, so innerText is "" and Back couldn't find
     *  the button to close it. */
    private static final String EMU_MENU_JS = "(function(){var s=function(b){return b.style.display!=='none'&&getComputedStyle(b).display!=='none';};"
            + "try{var e=window.EJS_emulator,o=e&&e.elements&&e.elements.bottomBar&&e.elements.bottomBar.settings,b0=o&&o[0];"
            + "if(Array.isArray(b0))b0=b0[0];if(b0&&b0.nodeType===1&&document.contains(b0)){return s(b0)?b0:null;}}catch(x){}"
            + "var l=document.querySelectorAll('.ejs_menu_bar .ejs_menu_button, .ejs_menu_bar button');"
            // (RomM's build keeps no such list: the button that carries the drawing EmulatorJS's own table gives "settings")
            + "try{var dr=function(h){var m=/\\sd=\"([^\"]{12,40})/.exec(String(h||''));return m?m[1].replace(/\\s+/g,' '):'';};"
            + "var w=dr(window.EJS_emulator.defaultButtonOptions.settings.icon);"
            + "if(w)for(var j=0;j<l.length;j++){if(dr(l[j].innerHTML)===w)return s(l[j])?l[j]:null;}}catch(y){}"
            + "for(var i=0;i<l.length;i++){var b=l[i];var t=(b.getAttribute('aria-label')||b.title||(b.textContent||'').trim()).toLowerCase();"
            + "if(t==='settings'&&s(b))return b;}return null;})()";
    /** Presses EmulatorJS's own settings button: 'done', or 'none' when it isn't there. */
    private static final String EMU_MENU_CLICK = "(function(){var b=" + EMU_MENU_JS + ";if(!b)return 'none';b.click();return 'done';})()";
    /** What the game menu can offer: tv.js's controls, plus whether EmulatorJS's own menu is there. */
    private static final String MENU_CONTROLS_JS = "(function(){var c={};try{c=JSON.parse(window.__arcadeStreamControls?__arcadeStreamControls():'{}')||{};}catch(e){}"
            + "if(" + EMU_MENU_JS + ")c.emuMenu=true;return JSON.stringify(c);})()";

    /** Opens it over the game (EmulatorJS's own menu, when that is up, closes first instead). */
    void open() {
        WebView web = host.web();
        if (web == null) return;
        boolean player = PageRoutes.isPlayer(host.url());
        if (ejsMenuOpen && player) { // EmulatorJS's own menu is up: Back (or the chord) closes it first
            ejsMenuOpen = false;
            host.ask(EMU_MENU_CLICK, r -> {
                if (r != null && r.contains("none")) open(); // gone already: the game menu as usual
            });
            return;
        }
        ejsMenuOpen = false;
        if (player) web.evaluateJavascript("window.__arcadeGamePause&&__arcadeGamePause(true)", null);
        host.ask(MENU_CONTROLS_JS, raw -> { // (a hung game never answers: the way out is offered instead)
            JSONObject c;
            try { c = new JSONObject(new org.json.JSONTokener(raw).nextValue().toString()); }
            catch (Exception ex) { c = new JSONObject(); }
            build(c);
        });
    }

    private void build(JSONObject c) {
        host.closeAll();
        WebView web = host.web();
        if (web == null) return;
        String url = host.url();
        final boolean player = PageRoutes.isPlayer(url);
        if (player) web.evaluateJavascript("window.__arcadeGamePause&&__arcadeGamePause(true)", null);
        final PlayMenu m = new PlayMenu(a);
        menu = m;
        final int game = PageRoutes.romOf(url);
        header(m, player, game);
        if (game > 0 && game != rom) { // the game's name, console and box art, from RomM
            final String origin = Romm.origin(url);
            new Thread(() -> {
                JSONObject o = origin == null ? null : RommApi.json(origin + "/api/roms/" + game);
                if (o == null) return;
                String n = RommApi.str(o, "name");
                final String sl = RommApi.str(o, "platform_slug");
                String pl = RommApi.str(o, "platform_custom_name");
                if (pl.isEmpty()) pl = RommApi.str(o, "platform_display_name");
                Bitmap art = RommPictures.image(a, origin, RommApi.str(o, "path_cover_large"), 400, 600);
                final String plf = pl;
                a.runOnUiThread(() -> {
                    rom = game; name = n; platform = plf; slug = sl; cover = art;
                    if (menu == m) header(m, player, game);
                });
            }, "arcade-menu-game").start();
        }
        faces(m);
        Map<Integer, String> onPhones = onPhones();

        m.resume(host::closeAll);
        boolean emu = c.optBoolean("emuMenu");
        boolean hasGame = c.optBoolean("save") || c.optBoolean("load") || c.optBoolean("disc") || emu;
        if (hasGame) m.head("Game");
        if (c.optBoolean("save")) m.row(Icons.I.SAVE, "Save state", "RomM keeps it", false, LibraryUi.ROW_PLAIN,
                () -> { savedAt = System.currentTimeMillis(); press("save", "Saving…"); });
        if (c.optBoolean("load")) m.row(Icons.I.LOAD, "Load save state", savedAt > 0 ? StreamScreens.clock(savedAt) : "your latest",
                false, LibraryUi.ROW_PLAIN, () -> press("load", "Loading your save state…"));
        if (c.optBoolean("disc")) m.row(Icons.I.DISC, "Swap disc", null, false, LibraryUi.ROW_PLAIN, () -> press("disc", null));
        if (emu) m.row(Icons.I.MENU, "Emulator menu", "RomM's own", false, LibraryUi.ROW_PLAIN, this::emulatorMenu);

        m.head("People");
        phonesRow = !player ? null : m.row(Icons.I.PEOPLE, "Players & invites", phonesWord(onPhones.size()), true,
                LibraryUi.ROW_PLAIN, this::showPhonePlayers);
        m.row(Icons.I.PAD, "Players & controllers", null, true, LibraryUi.ROW_PLAIN, this::playersScreen);

        final JSONObject controls = c;
        boolean sound = c.optBoolean("mute") || c.optBoolean("unmute");
        if (sound) {
            m.head("Picture & sound");
            m.row(Icons.I.SLIDERS, "Picture & sound", c.optBoolean("unmute") ? "Muted" : "Sound on", true,
                    LibraryUi.ROW_PLAIN, () -> showGameSound(controls));
        }
        if (c.length() == 0 || (c.length() == 1 && emu)) m.note("The game's controls aren't ready yet. Try again in a moment.");

        if (c.optBoolean("saveExit")) m.whiteButton("Save and quit", () -> press("saveExit", "Saving and quitting…"));
        if (c.optBoolean("stop")) m.quietDanger("Quit without saving", () -> press("stop", null));
        m.hints("OK", "Choose", "Back", "Resume", "Hold Select", "Opens this menu in a game");
        m.onClose = () -> { if (menu == m) { menu = null; phonesRow = null; } host.closed(); };
        host.opening();
        m.show(root);
    }

    private Map<Integer, String> onPhones() {
        PagePhones p = host.phonesIfAny();
        return p == null ? new TreeMap<>() : p.players();
    }

    private void playersScreen() {
        host.closeAll();
        a.startActivity(SettingsActivity.players(a));
    }

    /**
     * who's playing: "You" (the first controller; on a phone or tablet its touch controls), other controllers, phones
     * ("You · Sam's phone"). The TV remote is never a player: with nobody here at all a TV shows only your face, in a
     * plain colour, never player 1's.
     */
    private void faces(PlayMenu m) {
        List<String> names = new ArrayList<>(), words = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        Map<Integer, String> onPhones = onPhones();
        String me = Hangout.me() == null || Hangout.me().isEmpty() ? "You" : Hangout.me();
        boolean tv = Device.tv(a);
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            String phone = onPhones.get(s);
            boolean pad = pads.present(s), finger = !tv && s == 0 && !pad && phone == null; // EmulatorJS's touch pad
            if (!pad && phone == null && !finger) continue;
            boolean you = names.isEmpty() && phone == null;
            names.add(you ? me : phone != null ? phone : pads.name(s));
            words.add(you ? "You" : phone != null ? phone + "'s phone" : pads.name(s));
            colors.add(Look.SEATS[s % Look.SEATS.length]);
        }
        if (names.isEmpty()) { names.add(me); words.add("You"); colors.add(Look.face(me)); } // only the remote here
        m.people(names, colors, android.text.TextUtils.join(" · ", words));
    }

    private static String phonesWord(int n) { return n > 0 ? n + (n == 1 ? " phone" : " phones") : "phones"; }

    /**
     * A phone or controller came or went: the faces, the phones count, and an open Players & invites panel show who
     * is here now (they were read once, when the menu opened).
     */
    void peopleChanged() {
        PlayMenu m = menu;
        if (m == null) return;
        faces(m);
        if (phonesRow != null && phonesRow.value != null) phonesRow.value.setText(phonesWord(onPhones().size()));
        if (m.topIs(PlayMenu.Kind.PLAYERS)) { m.back(); showPhonePlayers(); }
    }

    private void header(PlayMenu m, boolean player, int game) {
        boolean known = game > 0 && game == rom;
        String pl = known ? platform : null;
        long now = System.currentTimeMillis();
        String played = gameAt > 0 ? StreamScreens.joinWords(StreamScreens.duration(now - gameAt) + StreamScreens.partOfDay(now),
                savedAt > 0 ? "saved " + StreamScreens.clock(savedAt) : null) : null;
        m.header(player ? "Game on " + Device.here(a) : "Streamed in RomM's player",
                known && name != null && !name.isEmpty() ? name : "Game menu",
                StreamScreens.joinWords(BrowseUi.plainConsoleName(pl), player ? "EmulatorJS" : "RomM's own stream player"),
                // as drawn: "1 h 12 min tonight · saved 8:40 PM" (games on this TV also say they're paused)
                played == null ? (player ? "Paused while this menu is open" : "The game keeps running")
                        : played + (player ? " · paused" : ""));
        if (known) m.setCover(cover, name, slug, platform);
    }

    /** EmulatorJS's own menu (its settings: controls, shaders, core options), over the game. */
    private void emulatorMenu() {
        host.closeAll();
        WebView web = host.web();
        if (web == null) return;
        web.evaluateJavascript(EMU_MENU_CLICK, r -> {
            if (r != null && r.contains("none")) host.notice("The emulator's menu isn't showing right now.");
            else { ejsMenuOpen = true; host.notice("Back closes the emulator's menu"); }
        });
    }

    /** Picture & sound for this in-browser game: its sound on / off. */
    private void showGameSound(JSONObject c) {
        final PlayMenu m = menu;
        if (m == null) return;
        PlayMenu.Panel p = m.panel("Picture & sound", "For this game.");
        if (c.optBoolean("mute") || c.optBoolean("unmute")) {
            final boolean[] on = { c.optBoolean("mute") }; // a Mute button means the sound is on now
            final PlayMenu.Row[] r = new PlayMenu.Row[1];
            r[0] = p.switchRow(Icons.I.MUTE, "Sound", "On", "Off", on[0], () -> pageDo(on[0] ? "mute" : "unmute", ok -> {
                if (!ok) return;
                on[0] = !on[0];
                if (r[0].sw != null) r[0].sw.show(on[0], true);
            }));
        }
        m.push(p);
    }

    /** A callback with a value. */
    private interface Got<T> { void got(T value); }

    /** Presses one of the game's controls and keeps the menu open; done(true) when it was there. */
    private void pageDo(String action, Got<Boolean> done) {
        WebView web = host.web();
        if (web == null) return;
        web.evaluateJavascript("window.__arcadeStreamDo?__arcadeStreamDo('" + action + "'):'none'", r -> {
            boolean ok = r != null && !r.contains("none");
            if (!ok) host.notice("That isn't available in this game right now.");
            done.got(ok);
        });
    }

    /** Presses one of the game's controls and closes the menu, with a word on what it does. */
    private void press(String action, String message) {
        host.closeAll();
        WebView web = host.web();
        if (web == null) return;
        web.evaluateJavascript("window.__arcadeStreamDo?__arcadeStreamDo('" + action + "'):'none'", r -> {
            if (r != null && r.contains("none")) host.notice("That isn't available in this game right now.");
            else if (message != null) host.notice(message);
        });
    }

    /** Phones as controllers (board MenuPhones): the QR phones scan, who's here, done, remove a phone player. */
    private void showPhonePlayers() {
        final PlayMenu m = menu;
        if (m == null) return;
        final PagePhones phones = host.phones();
        final String url = phones.start();
        PlayMenu.Panel p = kit.players(m,
                Device.tv(a) ? "Phones on the same Wi-Fi as the TV join here. People elsewhere can't join a game on this TV."
                        : "Phones on the same Wi-Fi as " + Device.here(a) + " join here. People elsewhere can't join a game in the browser.");
        if (url == null) p.note(Device.hereCap(a) + " isn't on a network phones can reach right now.");
        else p.add(m.qrCentred(Ui.qr(url, 520), (Device.tv(a) ? "Same Wi-Fi as the TV." : "Same Wi-Fi as " + Device.here(a) + ".")
                        + " Each phone gets a touch pad for this console and the next free seat.",
                () -> PlayMenu.bigQr(a, PlayersKit.SCAN, url)));
        p.head("Who's here");
        Map<Integer, String> onPhones = phones.players();
        String pad = phones.padName();
        boolean youShown = false;
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            String phone = onPhones.get(s);
            int seat = Look.SEATS[s % Look.SEATS.length];
            if (phone != null) p.person(phone, seat, "player " + (s + 1) + " · phone" + (pad != null ? " · " + pad : ""));
            else if (pads.present(s)) { p.person(youShown ? Device.hereCap(a) : "You", seat, "player " + (s + 1) + " · " + pads.name(s)); youShown = true; }
            else if (s == 0 && !Device.tv(a)) { p.person("You", seat, "player 1 · touch controls"); youShown = true; } // EmulatorJS's touch pad on a phone
        }
        // the TV remote is never a player: with nobody here at all, no controller yet (and player 1 is free to add)
        if (!youShown && onPhones.isEmpty()) p.person("You", Look.face(Hangout.me() == null ? "You" : Hangout.me()), "no controller yet");
        List<Integer> free = new ArrayList<>();
        for (int s = 0; s < PadBridge.SLOTS; s++) {
            if (onPhones.get(s) == null && !pads.present(s) && (s > 0 || Device.tv(a))) free.add(s + 1);
        }
        PlayMenu.Row firstSeat = kit.seats(p, free, "controller or phone", seat -> addPlayer(seat, url));
        PlayMenu.Row done = p.row(Icons.I.PLAY, "Done, back to the game", null, false, LibraryUi.ROW_PLAIN, host::closeAll);
        if (!onPhones.isEmpty()) kit.removePhones(p, () -> {
            phones.restart(); // (its playersChanged() draws this panel again with the new code)
            DebugLog.add(a, DebugLog.EVENT, "Phone players removed (in-browser game)");
            return true;
        });
        p.row(Icons.I.PAD, "Players & controllers", null, true, LibraryUi.ROW_PLAIN, this::playersScreen);
        p.first = firstSeat != null ? firstSeat.view : done.view; // the first empty seat, else Done
        m.push(p);
    }

    /** An empty seat in an in-browser game: a controller here or a phone on the same Wi-Fi (nobody elsewhere: no stream). */
    private void addPlayer(int seat, final String url) {
        final PlayMenu m = menu;
        if (m == null) return;
        PlayMenu.Panel p = kit.adding(m, "Add player " + seat, "Turn a controller on and press any button: it takes the first "
                + "free seat and this menu closes. Or scan with a phone on " + (Device.tv(a) ? "the TV's Wi-Fi." : "the same Wi-Fi."));
        p.hints("Back", "Players & invites");
        if (url != null) p.add(m.qrCentred(Ui.qr(url, 520), "A phone on the same Wi-Fi gets a touch pad for this console.",
                () -> PlayMenu.bigQr(a, PlayersKit.SCAN, url)));
        kit.pairing(p); // (an in-browser game is not closed by leaving the screen)
        // the first focus, not Pair: a new controller's first press must not start a search
        p.first = p.row(Icons.I.PLAY, "Back to the game", null, false, LibraryUi.ROW_PLAIN, host::closeAll).view;
        m.push(p);
    }
}
