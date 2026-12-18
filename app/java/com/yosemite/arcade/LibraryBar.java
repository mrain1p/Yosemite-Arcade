package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/**
 * The library's top bar: the logo, the tabs, Play together, Players & controllers, Settings, who is playing and the
 * clock; and upright on a phone its short top row and the tabs along the bottom. Built from the shared kit
 * (LibraryUi), which knows nothing of it: this is the piece that names parties, profiles and Settings, so it lives
 * with the library and not in the kit (tests/areas.txt). One per screen, made beside the screen's LibraryUi.
 */
final class LibraryBar {
    final LibraryUi ui;
    final Activity a;

    LibraryBar(LibraryUi ui) {
        this.ui = ui;
        this.a = ui.a;
    }

    interface TabPick { void pick(int i); }

    /** What the top bar shows and does. open: -1 none (Party), 0..2 the tabs, 3 Search, 4 Play together. */
    static final class Bar {
        String[] tabs;
        int open = -1;
        TabPick pick;
        Runnable search, together, settings;
    }

    /** Set before topBar(): "Update 0.16.0" shows a chip that opens Settings > Updates (null: none). */
    String updateLabel;
    Runnable updateClick;
    /** Set before topBar(): how many other people are playing on the server right now (shown on the chip). */
    int togetherCount;
    LinearLayout togetherChip;
    private TextView togetherText, togetherBubble, togetherYou;
    private static final Icons.Icon[] TAB_ICONS = {Icons.I.HOME, Icons.I.PAD, Icons.I.BOOKMARKS};

    /**
     * Logo, the tabs pill (LB, Home, Consoles, Collections, Search, RB), Play together, Controllers, Settings, clock.
     * 150 high, full width (its own 96 px sides). Tabs land in into[]; Search carries the tag "search".
     */
    View topBar(final Bar b, TextView[] into) {
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        // its items (60 high) sit in the middle of the 150, their top at 45: on a TV, down to the safe area's top line
        // if that is lower (it isn't at 32: the bar stays as designed)
        bar.setPadding(ui.px(96), Device.tv(a) ? ui.px(2 * Math.max(0, Look.SAFE_Y - 45)) : 0, ui.px(96), 0);
        int in = ui.inset();

        ImageView logo = new ImageView(a);
        logo.setImageResource(AppIcon.mark(a));   // the logo in the accent colour (the frame is built again when it changes)
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setFocusable(false);
        bar.addView(logo, new LinearLayout.LayoutParams(ui.px(52), ui.px(52)));

        // the tabs: one pill cut into sections by lines, the open one filled; LB / RB outside it, at its ends
        LinearLayout tabs = new LinearLayout(a);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.setClipChildren(false);
        tabs.setClipToPadding(false);
        tabs.setBackground(ui.sectionTrack(Look.CARD_85, true));
        TextView lb = ui.key("LB", 40, 17);
        ui.quietKey(lb);
        ((LinearLayout.LayoutParams) lb.getLayoutParams()).leftMargin = ui.px(16);
        if (Device.touch(a)) lb.setVisibility(View.GONE); // a finger taps the tabs: no shoulder buttons to tell
        bar.addView(lb);
        int count = b.tabs == null ? 0 : b.tabs.length;
        TextView[] secs = new TextView[count + (b.search != null ? 1 : 0)];
        for (int i = 0; i < count; i++) {
            final int idx = i;
            // A tab opens with OK or Down (and LB / RB), not by passing over it on the way to Search or Settings.
            secs[i] = ui.chipI(i < TAB_ICONS.length ? TAB_ICONS[i] : null, b.tabs[i], LibraryUi.C_TAB, () -> { if (b.pick != null) b.pick.pick(idx); });
            if (into != null && i < into.length) into[i] = secs[i];
        }
        if (b.search != null) {
            // Search sits with the tabs: Right from the last tab (or RB past it) reaches it
            secs[count] = ui.chipI(Icons.I.SEARCH, "Search", LibraryUi.C_TAB, b.search);
            secs[count].setTag("search");
        }
        for (int i = 0; i < secs.length; i++) {
            ui.lift(secs[i], 1f);
            secs[i].getLayoutParams().height = ui.px(60) + 2 * in; // as tall as the pill on the right
            ui.sectionEnds.put(secs[i], (i == 0 ? 1 : 0) | (i == secs.length - 1 ? 2 : 0));
            styleTab(secs[i], i < count ? i == b.open : b.open == 3);
        }
        ui.sections(tabs, secs, false);
        LinearLayout.LayoutParams tpl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tpl.leftMargin = ui.px(8) - in;
        bar.addView(tabs, tpl);
        TextView rb = ui.key("RB", 40, 17);
        ui.quietKey(rb);
        ((LinearLayout.LayoutParams) rb.getLayoutParams()).leftMargin = ui.px(8) - in;
        if (Device.touch(a)) rb.setVisibility(View.GONE);
        bar.addView(rb);

        bar.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));

        // the right side is one pill too (update, Play together, controllers, who's playing, settings), like the
        // tabs on the left; the clock sits outside it, as the logo does. Items are 52 high: 4 px of pill above/below.
        final LinearLayout bar0 = bar;
        LinearLayout group = new LinearLayout(a);
        group.setGravity(Gravity.CENTER_VERTICAL);
        group.setClipChildren(false);
        group.setClipToPadding(false);
        GradientDrawable gbg = ui.round(Look.CARD_85, 34);
        gbg.setStroke(Math.max(1, ui.px(1)), LibraryUi.KEY);
        LayerDrawable gl = new LayerDrawable(new Drawable[]{gbg});
        gl.setLayerInset(0, in - ui.px(6), in - ui.px(4), in - ui.px(6), in - ui.px(4));
        group.setBackground(gl);
        bar = group;
        // between items inside the pill: a line, as between the tabs (rings overlap, the focused one on top)
        final int gap = ui.px(4) - in - Math.max(1, ui.px(1));
        final LinearLayout group0 = group;
        final Runnable line = () -> {
            View v = new View(a);
            v.setBackgroundColor(LibraryUi.KEY);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(Math.max(1, ui.px(1)), ui.px(60));
            ll.leftMargin = ui.px(4) - in;
            group0.addView(v, ll);
        };

        boolean first = true;
        if (updateLabel != null) {
            TextView up = ui.text(updateLabel + " ready", 19, LibraryUi.TEXT, 700);
            up.setSingleLine(true);
            up.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable dot = Look.oval(Look.LAVENDER);
            dot.setSize(ui.px(10), ui.px(10));
            dot.setBounds(0, 0, ui.px(10), ui.px(10));
            up.setCompoundDrawables(dot, null, null, null);
            up.setCompoundDrawablePadding(ui.px(10));
            up.setPadding(ui.px(16) + in, 0, ui.px(20) + in, 0);
            up.setBackground(Look.control(a, ui.round(Look.RAISED, LibraryUi.PILL), LibraryUi.PILL));
            Look.noShadow(up);
            ui.clickable(up, updateClick);
            ui.lift(up);
            bar.addView(up, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(52) + 2 * in));
            first = false;
        }

        // everything about playing with other people: who's playing now, joining, what others see of yours
        // (in a party: the chip says so and takes you back to it)
        final Runnable together = b.together != null ? b.together
                : () -> a.startActivity(Party.in() ? Party.screen(a) : new android.content.Intent(a, TogetherActivity.class));
        togetherChip = new LinearLayout(a);
        togetherChip.setGravity(Gravity.CENTER_VERTICAL);
        togetherChip.setPadding(ui.px(18) + in, 0, ui.px(10) + in, 0);
        Look.noShadow(togetherChip);
        togetherText = ui.text("Play together", 19, LibraryUi.TEXT, 700);
        togetherText.setSingleLine(true);
        togetherChip.addView(togetherText);
        togetherBubble = ui.text("0", 17, LibraryUi.MUTED, 700);
        togetherBubble.setGravity(Gravity.CENTER);
        togetherBubble.setMinWidth(ui.px(30));
        togetherBubble.setPadding(ui.px(9), 0, ui.px(9), 0);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(30));
        bl.leftMargin = ui.px(10);
        togetherChip.addView(togetherBubble, bl);
        togetherYou = ui.text("", 17, LibraryUi.TEXT, 500);
        togetherYou.setSingleLine(true);
        togetherYou.setAlpha(.75f);
        togetherYou.setPadding(0, 0, ui.px(6), 0);
        LinearLayout.LayoutParams yl = ui.wrap();
        yl.leftMargin = ui.px(10);
        togetherChip.addView(togetherYou, yl);
        ui.clickable(togetherChip, together);
        ui.lift(togetherChip);
        LinearLayout.LayoutParams tgl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(52) + 2 * in);
        if (!first) { line.run(); tgl.leftMargin = gap; }
        bar.addView(togetherChip, tgl);
        setTogether(togetherCount);

        final Runnable players = () -> a.startActivity(SettingsActivity.players(a).putExtra(SettingsActivity.EXTRA_BACK, SettingsActivity.backFrom(a)));
        final FrameLayout pads = ui.iconButton(Icons.I.PAD, "", "Players & controllers", players); // (showPads adds how many)
        line.run();
        ((LinearLayout.LayoutParams) pads.getLayoutParams()).leftMargin = gap;
        plain(pads);
        bar.addView(pads);
        showPads(pads);
        // controllers coming and going while the bar is up
        final android.hardware.input.InputManager im = (android.hardware.input.InputManager) a.getSystemService(android.content.Context.INPUT_SERVICE);
        final android.hardware.input.InputManager.InputDeviceListener padsChanged = new android.hardware.input.InputManager.InputDeviceListener() {
            @Override public void onInputDeviceAdded(int id) { showPads(pads); }
            @Override public void onInputDeviceRemoved(int id) { showPads(pads); }
            @Override public void onInputDeviceChanged(int id) { showPads(pads); }
        };
        pads.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                if (im != null) im.registerInputDeviceListener(padsChanged, new android.os.Handler(android.os.Looper.getMainLooper()));
                showPads(pads);
            }
            @Override public void onViewDetachedFromWindow(View v) {
                if (im != null) im.unregisterInputDeviceListener(padsChanged);
                ((LibraryUi.IconButton) pads).dropTip();
            }
        });

        // who's playing: this person's face; opens the picker (switch, or "+" to add someone)
        boolean ready = updateLabel != null;
        FrameLayout gear = ui.iconButton(Icons.I.GEAR, ready ? "Settings · update ready" : "Settings", b.settings);
        line.run();
        ((LinearLayout.LayoutParams) gear.getLayoutParams()).leftMargin = gap;
        plain(gear);
        bar.addView(gear);
        ui.setDot(gear, ready);
        bar = bar0;
        bar.addView(group, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(52) + 2 * in));

        // you: your own chip at the far end, as RomM has it; opens Your profile (switch person, PIN, devices, sign out)
        View last = gear;
        Profiles.Profile who = Profiles.active(a);
        if (who != null) {
            LinearLayout user = userChip(who.name, Profiles.colour(a, who), () -> a.startActivity(SettingsActivity.profile(a)));
            LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(52) + 2 * in);
            ul.leftMargin = ui.px(12) - 2 * in;
            bar.addView(user, ul);
            last = user;
        }
        if (last.getId() == View.NO_ID) last.setId(View.generateViewId()); // Right past the last item stays (it dropped onto the page)
        last.setNextFocusRightId(last.getId());

        TextClock clock = new TextClock(a);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        clock.setTextColor(LibraryUi.SOFT);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(22));
        clock.setTypeface(Look.font(500));
        clock.setIncludeFontPadding(false);
        clock.setPadding(ui.px(10), 0, 0, 0);
        clock.setFocusable(false);
        LinearLayout.LayoutParams cl = ui.wrap();
        cl.leftMargin = ui.px(16) - in;
        bar.addView(clock, cl);
        return bar;
    }

    /**
     * The top bar of a screen that turns, in both its forms. wide: the bar above (on a TV the only one, built as
     * always). On a phone or tablet also compact (a short top row: the logo, Search, Settings
     * with the update dot, your face) and tabs (Home, Consoles, Collections, Together with its count along the bottom, in
     * reach of a thumb), shown instead of wide while the screen is upright (setForm). The screen puts wide and
     * compact at its top and tabs at its bottom; none is built again on a turn, so the counts stay live.
     */
    final class TopBar {
        final View wide;
        final LinearLayout compact, tabs;
        private final TextView[] wideTabs;
        private final ImageView[] tabIcons;
        private final TextView[] tabLabels;
        private final Icons.Icon[] icons;
        private final int count;
        private int form = Device.WIDE, open = -1;
        /** Play together's tab: its cell, the count on its icon, and how many play or are in your party (0: quiet). */
        private TextView badge;
        private View cell;
        private int live;
        /** Search in the row along the top (upright), lavender while Search is the open screen. */
        private FrameLayout find;

        private TopBar(View wide, TextView[] wideTabs, LinearLayout compact, LinearLayout tabs, ImageView[] tabIcons,
                       TextView[] tabLabels, Icons.Icon[] icons, int count) {
            this.wide = wide;
            this.wideTabs = wideTabs;
            this.compact = compact;
            this.tabs = tabs;
            this.tabIcons = tabIcons;
            this.tabLabels = tabLabels;
            this.icons = icons;
            this.count = count;
        }

        /** Device.WIDE: the bar above; Device.NARROW: the short row and the bottom tabs. A TV is always wide. */
        void setForm(int f) {
            if (compact == null) return;
            form = f;
            boolean n = f == Device.NARROW;
            wide.setVisibility(n ? View.GONE : View.VISIBLE);
            compact.setVisibility(n ? View.VISIBLE : View.GONE);
            tabs.setVisibility(n ? View.VISIBLE : View.GONE);
        }

        /** The open tab in both sets: 0.. the tabs, 3 Search, 4 Play together (along the bottom only), -1 none. */
        void open(int i) {
            open = i;
            for (int t = 0; t < wideTabs.length; t++) if (wideTabs[t] != null) styleTab(wideTabs[t], t == i);
            if (tabIcons == null) return;
            for (int t = 0; t < tabIcons.length; t++) {
                boolean people = t == count;
                boolean on = t < count ? t == i : i == 4;
                // Play together is green while someone plays or you are in a party (the open tab stays lavender)
                int color = on ? Look.LAVENDER : people && live > 0 ? LibraryUi.GREEN : LibraryUi.MUTED;
                tabIcons[t].setImageDrawable(Icons.draw(icons[t], color, ui.px(40)));
                tabLabels[t].setTextColor(color);
                tabLabels[t].setTypeface(Look.font(on ? 700 : 500));
            }
            if (find != null && find.getChildAt(0) instanceof ImageView)
                ((ImageView) find.getChildAt(0)).setImageDrawable(Icons.draw(Icons.I.SEARCH, i == 3 ? Look.LAVENDER : LibraryUi.TEXT));
            if (badge != null) {
                badge.setText(String.valueOf(live));
                badge.setVisibility(live > 0 ? View.VISIBLE : View.GONE);
            }
        }

        /** How many play on the server, or are in your party: Play together's tab shows it. says: for a screen reader. */
        void live(int n, String says) {
            live = n;
            if (cell != null) cell.setContentDescription(says);
            open(open);
        }

        /** Room the bar takes at the top of the page, in px. */
        int topH() { return form == Device.NARROW ? ui.px(LibraryUi.TOP_N) : ui.px(150); }

        /** Room the tabs take at the bottom of the page, in px (0 wide). */
        int bottomH() { return form == Device.NARROW ? ui.px(LibraryUi.TABS_N) : 0; }
    }

    /** The top bar (topBar), and on a phone or tablet its upright pieces too: see TopBar. Tabs land in into[]. */
    TopBar bar(final Bar b, TextView[] into) {
        TextView[] wideTabs = into != null ? into : new TextView[b.tabs == null ? 0 : b.tabs.length];
        boolean was = ui.floors(false); // the wide bar is the same whichever way the phone was held when it was made
        View wide;
        try { wide = topBar(b, wideTabs); } finally { ui.floors(was); }
        if (Device.tv(a)) return new TopBar(wide, wideTabs, null, null, null, null, null, 0);
        int in = ui.inset();

        // upright: a short row along the top
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(ui.px(40), 0, ui.px(40) - in, 0);
        row.setBackgroundColor(Look.PAGE); // the page scrolls under it, not through it
        row.setClickable(true);
        ImageView logo = new ImageView(a);
        logo.setImageResource(AppIcon.mark(a));
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setFocusable(false);
        row.addView(logo, new LinearLayout.LayoutParams(ui.px(60), ui.px(60)));
        row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        // (Play together is a tab along the bottom, with its count: tabsFor)
        // Search up here beside Settings, as most apps hold it upright: the tabs along the bottom are places, not tools
        FrameLayout find = null;
        if (b.search != null) {
            find = ui.iconButton(Icons.I.SEARCH, "", "Search", b.search);
            big(find);
            find.setTag("search");
            row.addView(find);
        }
        FrameLayout gear = ui.iconButton(Icons.I.GEAR, "", updateLabel != null ? "Settings · update ready" : "Settings", b.settings);
        big(gear);
        ui.setDot(gear, updateLabel != null);
        if (find != null) ((LinearLayout.LayoutParams) gear.getLayoutParams()).leftMargin = ui.px(16) - 2 * in;
        row.addView(gear);
        Profiles.Profile who = Profiles.active(a);
        if (who != null) {
            TextView face = ui.avatar(who.name, Profiles.colour(a, who), Look.HAND_N, 32, 0);
            FrameLayout f = new FrameLayout(a);
            f.setBackground(Look.control(a, ui.round(0x00000000, LibraryUi.PILL), LibraryUi.PILL));
            Look.noShadow(f);
            f.addView(face, new FrameLayout.LayoutParams(ui.px(Look.HAND_N), ui.px(Look.HAND_N), Gravity.CENTER));
            ui.clickable(f, () -> a.startActivity(SettingsActivity.profile(a)));
            f.setContentDescription(whoSays(who.name));
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ui.px(Look.HAND_N) + 2 * in, ui.px(Look.HAND_N) + 2 * in);
            fl.leftMargin = ui.px(16) - 2 * in;
            row.addView(f, fl);
        }
        setTogether(togetherCount);

        TopBar t = tabsFor(b, wide, wideTabs, row);
        t.find = find;
        t.open(b.open);
        t.setForm(Look.form(a));
        return t;
    }

    /**
     * The library's tabs along the bottom for a screen below them (a console's page, a grid, a list of collections,
     * a game's page): the same five, `open` lit; a tap goes to that tab of the library (TvActivity.underTab).
     */
    LinearLayout tabsBelow(int open, TabPick pick, Runnable search) {
        Bar b = new Bar();
        b.tabs = LibraryActivity.TABS;
        b.pick = pick;
        b.search = search;
        TopBar t = tabsFor(b, null, new TextView[0], null);
        t.open(open);
        return t.tabs;
    }

    /** Play together from anywhere: the party you are in, else its screen. */
    static void toTogether(Activity a) {
        a.startActivity(Party.in() ? Party.screen(a) : new android.content.Intent(a, TogetherActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); // (the one already open, not a second)
    }

    /** How many play or are in your party, as any bar last heard it: a bar made later starts from it. */
    private static int liveSeen;

    /** The tabs along the bottom (upright on a phone): an icon over its name, in reach of the thumb. */
    private TopBar tabsFor(final Bar b, View wide, TextView[] wideTabs, LinearLayout row) {
        LinearLayout tabs = new LinearLayout(a);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.setPadding(ui.px(8), Math.max(1, ui.px(1)), ui.px(8), 0);
        GradientDrawable line = new GradientDrawable();
        line.setColor(Look.HBAR_LINE);
        GradientDrawable body = new GradientDrawable();
        body.setColor(Look.PAGE);
        LayerDrawable bg = new LayerDrawable(new Drawable[]{line, body});
        bg.setLayerInset(1, 0, Math.max(1, ui.px(1)), 0, 0);
        tabs.setBackground(bg);
        tabs.setClickable(true); // a tap between the tabs doesn't reach the page under them
        // the library's tabs, then Play together (its count on it); Search is in the row along the top
        final Runnable together = b.together != null ? b.together : () -> toTogether(a);
        int count = b.tabs == null ? 0 : b.tabs.length, n = count + 1;
        ImageView[] tabIcons = new ImageView[n];
        TextView[] tabLabels = new TextView[n];
        Icons.Icon[] icons = new Icons.Icon[n];
        TextView badge = null;
        for (int i = 0; i < n; i++) {
            final int idx = i;
            boolean people = i == count;
            icons[i] = people ? Icons.I.PEOPLE : i < TAB_ICONS.length ? TAB_ICONS[i] : Icons.I.HOME;
            LinearLayout cell = new LinearLayout(a);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setBackground(Look.control(a, ui.round(0x00000000, 20), 20));
            Look.noShadow(cell);
            ImageView iv = new ImageView(a);
            if (people) { // the count of who plays (or is in your party) sits on the icon's corner
                FrameLayout holder = new FrameLayout(a);
                holder.setClipChildren(false);
                holder.addView(iv, new FrameLayout.LayoutParams(ui.px(40), ui.px(40), Gravity.CENTER));
                int ring = ui.px(3);
                badge = ui.text("", 13, Look.GREEN_TEXT, 700);
                badge.setGravity(Gravity.CENTER);
                badge.setSingleLine(true);
                LayerDrawable bb = new LayerDrawable(new Drawable[]{ui.round(Look.PAGE, 16), ui.round(LibraryUi.GREEN, 13)});
                bb.setLayerInset(1, ring, ring, ring, ring);
                badge.setBackground(bb);
                badge.setPadding(ui.px(6) + ring, 0, ui.px(6) + ring, 0);
                badge.setMinWidth(ui.px(26) + 2 * ring);
                badge.setVisibility(View.GONE);
                FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(26) + 2 * ring, Gravity.TOP | Gravity.END);
                bl.topMargin = -ui.px(8);
                holder.addView(badge, bl);
                cell.setClipChildren(false);
                cell.addView(holder, new LinearLayout.LayoutParams(ui.px(84), ui.px(40)));
            } else cell.addView(iv, new LinearLayout.LayoutParams(ui.px(40), ui.px(40)));
            // (15: the smallest text there is in the hand, so five names fit a narrow phone)
            TextView label = ui.text(people ? "Together" : b.tabs[i], 15, LibraryUi.MUTED, 500);
            label.setSingleLine(true);
            LinearLayout.LayoutParams ll = ui.wrap();
            ll.topMargin = ui.px(6);
            cell.addView(label, ll);
            ui.clickable(cell, people ? together : () -> { if (b.pick != null) b.pick.pick(idx); });
            if (people) cell.setTag("together");
            tabs.addView(cell, new LinearLayout.LayoutParams(0, Math.max(ui.px(Look.TAP_N), ui.px(LibraryUi.TABS_N) - ui.px(8)), 1));
            tabIcons[i] = iv;
            tabLabels[i] = label;
        }
        TopBar t = new TopBar(wide, wideTabs, row, tabs, tabIcons, tabLabels, icons, count);
        t.badge = badge;
        t.cell = tabs.getChildAt(count);
        t.live = liveSeen;
        bottomTabs = t;
        return t;
    }

    /** The tabs along the bottom this was last asked for (upright on a phone), or null: Play together's count lands there. */
    private TopBar bottomTabs;

    /** An icon button at the upright row's size: Look.HAND_N showing (40 dp), the same as the face beside it. */
    private void big(FrameLayout f) {
        int in = ui.inset();
        f.setLayoutParams(new LinearLayout.LayoutParams(ui.px(Look.HAND_N) + 2 * in, ui.px(Look.HAND_N) + 2 * in));
        View icon = f.getChildAt(0);
        icon.setLayoutParams(new FrameLayout.LayoutParams(ui.px(32), ui.px(32), Gravity.CENTER));
    }

    /** A top-bar item inside the right-hand pill: no fill of its own (the pill is the surface), ring on focus. */
    private void plain(View v) { v.setBackground(Look.control(a, ui.round(0x00000000, LibraryUi.PILL), LibraryUi.PILL)); }

    /** Who's playing, as RomM shows the user: face, name, a small arrow. Opens the profile picker. */
    private LinearLayout userChip(String name, int colour, Runnable click) {
        LinearLayout c = new LinearLayout(a);
        c.setGravity(Gravity.CENTER_VERTICAL);
        int in = ui.inset();
        c.setPadding(ui.px(8) + in, 0, ui.px(14) + in, 0);
        GradientDrawable bg = ui.round(Look.CARD_85, LibraryUi.PILL);
        bg.setStroke(Math.max(1, ui.px(1)), LibraryUi.KEY);
        c.setBackground(Look.control(a, bg, LibraryUi.PILL));
        Look.noShadow(c);
        c.addView(ui.avatar(name, colour, 36, 19, 0), new LinearLayout.LayoutParams(ui.px(36), ui.px(36)));
        TextView n = ui.text(name, 19, LibraryUi.TEXT, 500);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setMaxWidth(ui.px(170));
        LinearLayout.LayoutParams nl = ui.wrap();
        nl.leftMargin = ui.px(10);
        c.addView(n, nl);
        ImageView chev = new ImageView(a);
        chev.setImageDrawable(Icons.draw(Icons.I.CHEV, LibraryUi.MUTED, ui.px(18)));
        chev.setRotation(90);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ui.px(18), ui.px(18));
        cl.leftMargin = ui.px(8);
        c.addView(chev, cl);
        c.setContentDescription(whoSays(name));
        ui.clickable(c, click);
        ui.lift(c);
        return c;
    }

    /** What a screen reader says for the face that opens "Who's playing?". */
    static String whoSays(String name) { return "Your profile: " + name; }

    private void showPads(FrameLayout pads) {
        int n = PadBridge.connectedControllers();
        ui.setBadge(pads, n);
        ui.setTooltip(pads, "Players & controllers · " + (n == 0 ? "none switched on" : n + " switched on"));
    }

    static String togetherLabel(int playing) {
        if (Party.in()) {
            int n = Party.members.size();
            return (Party.hosting ? "Your party" : "Party") + "  ·  " + (Party.game != null ? "playing" : n == 1 ? "just you" : n + " in it");
        }
        return "Play together" + (playing > 0 ? "  ·  " + playing + " playing" : "");
    }

    /** The count on the top bar's Play together chip, when the list changed while the bar is up (also re-reads Visible / Open). */
    void setTogether(int playing) {
        togetherCount = playing;
        boolean party = Party.in();
        boolean green = playing > 0 || party;
        liveSeen = green ? (party ? Party.members.size() : playing) : 0;
        if (bottomTabs != null) bottomTabs.live(liveSeen, togetherLabel(playing)); // upright: the tab along the bottom
        if (togetherChip == null) return;
        togetherText.setText(party ? (Party.hosting ? "Your party" : "Party") : "Play together");
        togetherBubble.setText(String.valueOf(party ? Party.members.size() : playing));
        int color = green ? LibraryUi.GREEN : LibraryUi.TEXT;
        togetherText.setTextColor(color);
        togetherText.setCompoundDrawables(Icons.draw(Icons.I.PEOPLE, color, ui.px(22)), null, null, null);
        togetherText.setCompoundDrawablePadding(ui.px(10));
        togetherBubble.setBackground(ui.round(green ? LibraryUi.GREEN : Look.DEEP, 15));
        togetherBubble.setTextColor(green ? Look.GREEN_TEXT : LibraryUi.MUTED);
        Store st = new Store(a);
        // the everyday state (visible, others can join) says nothing: only what differs from it is worth the room
        String you = st.hidden() ? "you: hidden" : st.playWithOthers() ? "" : "joining closed";
        togetherYou.setText(you);
        togetherYou.setVisibility(you.isEmpty() ? View.GONE : View.VISIBLE);
        togetherYou.setTextColor(color);
        togetherBubble.setVisibility(green ? View.VISIBLE : View.GONE);
        togetherChip.setPadding(ui.px(16) + ui.inset(), 0, ui.px(green || !you.isEmpty() ? 10 : 16) + ui.inset(), 0);
        togetherChip.setBackground(Look.control(a, ui.round(green ? Look.GREEN_BG : 0x00000000, LibraryUi.PILL), LibraryUi.PILL));
    }

    /** The open tab's section of the pill is filled; the others are plain words on it. */
    void styleTab(TextView t, boolean on) {
        ui.sectionLook(t, on, LibraryUi.SOFT, 500, Look.PAGE);
    }
}
