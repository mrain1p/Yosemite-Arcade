package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.BitmapFactory;
import android.widget.FrameLayout;

/**
 * The Yosemite Arcade menu over the RomM website (hold Back, L3 or hold Select; R3 opens its Quick settings): the
 * library, Quick settings, Players & controllers and all settings. Drawn as a {@link PlayMenu}, the game menu's own
 * look and keys, so the website view has one menu system. Only what RomM itself can't do: searching, random picks
 * and lists are RomM's own. Main thread. Review 2026-12-08, WL-C9.
 */
final class PageQuickMenu {

    /** What the menu needs from the screen it is drawn on (MainActivity). */
    interface Host {
        /** A menu opens over the page / closed (focus, the pads, the badge, what waited for a safe moment). */
        void opening();
        void closed();
        /** Closes every menu over the page, this one and the game menu. */
        void closeAll();
        /** The library, Yosemite Arcade's settings, Players & controllers (the menus close first). */
        void library();
        void settings();
        void players();
        /** Layout or performance mode changed: applied once the menu closes (PageLife). */
        void settingChanged();
        /** An in-browser game is on the page: its layout and performance wait until it ends. */
        boolean inGame();
    }

    private final Activity a;
    private final FrameLayout root;
    private final Store store;
    private final Host host;
    private PlayMenu menu; // while it is open

    PageQuickMenu(Activity a, FrameLayout root, Store store, Host host) {
        this.a = a;
        this.root = root;
        this.store = store;
        this.host = host;
    }

    boolean isOpen() { return menu != null; }

    /** Closes it (and its panels). */
    void close() { if (menu != null) menu.close(); }

    /** Back / B: the panel on top closes first, then the menu. */
    void back() { if (menu != null && !menu.back()) menu.close(); }

    /** Opens it; quickSettings: straight into its Quick settings (R3). */
    void open(boolean quickSettings) {
        host.closeAll();
        final PlayMenu m = new PlayMenu(a);
        menu = m;
        m.home = "Yosemite Arcade";
        Store.Server s = store.active();
        m.header("RomM website", "Yosemite Arcade", s == null ? null : s.displayName(), null);
        m.noFaces();
        try { m.setCover(BitmapFactory.decodeResource(a.getResources(), AppIcon.mountain(a))); }
        catch (Exception ignored) { } // (only the picture: the menu works without it)

        m.row(Icons.I.HOME, "Yosemite Arcade library", null, false, LibraryUi.ROW_ON, host::library);
        m.head("This view");
        final PlayMenu.Row quick = m.row(Icons.I.SLIDERS, "Quick settings", quickWord(), true, LibraryUi.ROW_PLAIN, null);
        quick.view.setOnClickListener(v -> quickSettings(m, quick));
        m.row(Icons.I.PAD, "Players & controllers", null, true, LibraryUi.ROW_PLAIN, host::players);
        m.head("More");
        m.row(Icons.I.GEAR, "Yosemite Arcade settings", null, true, LibraryUi.ROW_PLAIN, host::settings);
        m.hints("OK", "Choose", "Back", "Close");
        m.onClose = () -> { if (menu == m) menu = null; host.closed(); };
        host.opening();
        m.show(root);
        if (quickSettings) quickSettings(m, quick);
    }

    /** "Large · Performance on": what Quick settings holds now. */
    private String quickWord() {
        String size = Store.layoutNames(a)[Store.indexOf(Store.LAYOUTS, store.layoutWidth(), 2)];
        return size + " · Performance " + (store.perf() ? "on" : "off");
    }

    /** The few settings you change while browsing, in a panel beside the menu. Everything else is in Settings. */
    private void quickSettings(final PlayMenu m, final PlayMenu.Row quick) {
        if (menu != m) return;
        PlayMenu.Panel p = m.panel("Quick settings", "Page size and lighter effects apply when this menu closes"
                + (host.inGame() ? " and the game ends." : "."));
        final String[] names = Store.layoutNames(a);
        final int[] at = {Store.indexOf(Store.LAYOUTS, store.layoutWidth(), 2)};
        final PlayMenu.Row size = p.row(Icons.I.GRID, "Page size", names[at[0]], false, LibraryUi.ROW_PLAIN, null);
        size.view.setOnClickListener(v -> { // OK goes to the next size
            at[0] = (at[0] + 1) % names.length;
            store.setLayoutWidth(Store.LAYOUTS[at[0]]);
            size.value.setText(names[at[0]]);
            if (quick.value != null) quick.value.setText(quickWord());
            host.settingChanged();
        });
        final PlayMenu.Row[] perf = new PlayMenu.Row[1];
        perf[0] = p.switchRow(Icons.I.GAUGE, "Lighter effects", "On", "Off", store.perf(), () -> {
            boolean on = !store.perf();
            store.setPerf(on);
            if (perf[0].sw != null) perf[0].sw.show(on, true);
            if (quick.value != null) quick.value.setText(quickWord());
            host.settingChanged();
        });
        p.row(Icons.I.GEAR, "All settings", null, true, LibraryUi.ROW_PLAIN, host::settings);
        m.push(p);
    }
}
