package com.yosemite.arcade;

import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * First run, step 4: Make it yours (design/first-run-build.md, Piece 4; boards Yours and PhoneYours). A few settings
 * the app already keeps, each showing what is stored now (Others can join is Closed until someone opens it):
 * <ul>
 * <li>Play together: Visibility, and Others can join (only when the server streams something).</li>
 * <li>Look and sound: the accent colour, Cover shape (a TV), Menu sounds, Vibration (a phone or tablet).</li>
 * </ul>
 * Every pick is saved the moment it is made, so Skip undoes nothing; Skip and Continue both go on to the Tour. A new
 * accent builds the page again (WelcomeActivity.rebuild), so it shows on everything, the focus kept on its circle.
 * Back goes to Check, which shows what it found without asking the server again.
 * <p>
 * Wide (a TV, a phone held sideways): the words on the left, the two groups on the right with the buttons under
 * them. Upright: one column, each choice under its words, the buttons pinned at the foot. A turn only re-arranges
 * the same views (rule 16).
 */
final class WelcomeYours implements WelcomePage {

    /** Where the page was scrolled when a new accent built it again (-1: nothing kept). */
    private static int keepScroll = -1;

    private static final int SEG = 0, SWATCHES = 1, SWITCH = 2;

    /** One setting's row: its words, its control, and what kind it is. */
    private static final class Row {
        final int kind;
        final LinearLayout v, words;
        final View control;

        Row(int kind, LinearLayout v, LinearLayout words, View control) {
            this.kind = kind;
            this.v = v;
            this.words = words;
            this.control = control;
        }
    }

    /** A text whose size differs by form: wide, then upright (design px). */
    private static final class Sized {
        final TextView t;
        final float wide, narrow, lineHeight;

        Sized(TextView t, float wide, float narrow, float lineHeight) {
            this.t = t;
            this.wide = wide;
            this.narrow = narrow;
            this.lineHeight = lineHeight;
        }
    }

    private WelcomeActivity a;
    private LibraryUi ui;
    private SettingsKit kit;
    private int in;

    private FrameLayout page;
    private SettingsKit.Scroll scroll;
    private LinearLayout body, two, left, right, info, wideButtons, accentRow;
    private View pinned;
    private TextView eyebrow, h1, lede, lookLabel, visSub, joinSub, go, skip;
    private final List<Row> rows = new ArrayList<>();
    private final List<Sized> sized = new ArrayList<>();
    private final List<LinearLayout> heads = new ArrayList<>();
    /** The line between the two Play together rows: upright only (the PhoneYours board). */
    private View togetherLine;
    private ViewTreeObserver.OnGlobalFocusChangeListener follow;

    @Override
    public View build(WelcomeActivity a) {
        this.a = a;
        ui = a.ui;
        kit = new SettingsKit(a, a::key);
        in = ui.inset();

        page = new FrameLayout(a);
        page.setClipChildren(false);
        scroll = new SettingsKit.Scroll(a);
        body = a.column();
        body.addView(a.steps.bar(SetupSteps.YOURS, a.serverName, a.person));

        two = kit.vcol();
        two.setGravity(Gravity.TOP);
        left = kit.vcol();
        eyebrow = ui.eyebrow("Make it yours");
        left.addView(eyebrow);
        h1 = sized(ui.text("", 72, Look.TEXT, 700), 72, 60, 1.04f);
        left.addView(h1, LibraryUi.wrap());
        lede = sized(ui.text("", 24, Look.MUTED, 400), 24, 30, 1.42f);
        left.addView(lede, LibraryUi.wrap());
        info = infoCard();
        left.addView(info, ToolsUi.top(ui.px(36)));
        two.addView(left);

        right = kit.vcol();
        right.addView(together());
        right.addView(lookAndSound(), ToolsUi.top(ui.px(20)));
        two.addView(right);
        body.addView(two);

        scroll.addView(body, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        follow = (old, now) -> { if (now != null && scroll != null && SettingsKit.inside(now, scroll)) Look.scrollIntoView(scroll, now); };
        scroll.getViewTreeObserver().addOnGlobalFocusChangeListener(follow);

        // Continue (the one purple button, focused first) and Skip: both on to the Tour
        go = sized(ui.button(LibraryUi.PRIMARY, "Continue", null, LibraryUi.S_76, () -> a.step(FirstRun.TOUR)), 26, 32, 0);
        skip = sized(ui.button(LibraryUi.TERTIARY, "Skip", null, LibraryUi.S_76, () -> a.step(FirstRun.TOUR)), 22, 30, 0);
        skip.setTypeface(Look.font(700));
        a.primary(go);
        wideButtons = kit.hrow();
        wideButtons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        pinned = SetupSteps.pinned(a, ui, go, skip);
        ((ViewGroup) pinned).removeAllViews(); // arrange() places them for the form

        arrange(Look.form(a), true);
        if (keepScroll >= 0) {
            final int y = keepScroll;
            keepScroll = -1;
            scroll.post(() -> scroll.scrollTo(0, y));
        }
        return page;
    }

    // ---- the left column ---------------------------------------------------------------------------------------------

    private LinearLayout infoCard() {
        LinearLayout c = kit.hrow();
        c.setBackground(ui.round(Look.CARD, 20));
        c.setPadding(ui.px(26), ui.px(22), ui.px(26), ui.px(22));
        c.addView(ui.iconView(Icons.I.GEAR, Look.LAVENDER, 30));
        LinearLayout words = kit.vcol();
        words.addView(sized(ui.text("Change your mind any time", 22, Look.TEXT, 700), 22, 30, 0));
        TextView s = sized(ui.text("All of these are in Settings. Visibility and Others can join are also on your card in Play together.",
                19, Look.MUTED, 400), 19, 28, 1.4f);
        words.addView(s, ToolsUi.top(ui.px(4)));
        LinearLayout.LayoutParams wl = SettingsKit.weight();
        wl.leftMargin = ui.px(18);
        c.addView(words, wl);
        return c;
    }

    // ---- the two groups ----------------------------------------------------------------------------------------------

    /** A group's panel and its heading (icon, then the name in capitals). */
    private LinearLayout panel(Icons.Icon icon, int iconColor, TextView label) {
        LinearLayout p = kit.vcol();
        p.setBackground(ui.round(Look.CARD, 22));
        p.setPadding(0, ui.px(8), 0, ui.px(8));
        LinearLayout head = kit.hrow();
        head.addView(ui.iconView(icon, iconColor, 22));
        Look.caps(label, .12f);
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.leftMargin = ui.px(12);
        head.addView(label, ll);
        p.addView(head);
        heads.add(head);
        return p;
    }

    private TextView groupLabel(String s) { return sized(ui.text(s, 17, Look.MUTED, 700), 17, 26, 0); }

    private View together() {
        LinearLayout p = panel(Icons.I.PEOPLE, Look.GREEN, groupLabel("Play together"));
        Store store = a.store;
        LinearLayout vis = ui.seg(new String[]{"Visible", "Hidden"}, store.hidden() ? 1 : 0, i -> {
            store.setHidden(i == 1);
            Hangout.visibilityChanged(); // the others hear it now
        });
        kit.keySeg("vis", vis);
        Row v = row(SEG, "Visibility", vis);
        visSub = (TextView) v.words.getChildAt(1);
        p.addView(v.v);
        // Others can join only means something where games stream: it is the stream's own "others may join"
        if (!Library.streamsNothing()) {
            togetherLine = line();
            p.addView(togetherLine);
            LinearLayout join = ui.seg(new String[]{"Open", "Closed"}, store.playWithOthers() ? 0 : 1,
                    i -> store.setPlayWithOthers(i == 0));
            kit.keySeg("join", join);
            Row j = row(SEG, "Others can join", join);
            joinSub = (TextView) j.words.getChildAt(1);
            p.addView(j.v);
        }
        return p;
    }

    private View lookAndSound() {
        lookLabel = groupLabel("");
        LinearLayout p = panel(Icons.I.PALETTE, Look.LAVENDER, lookLabel);
        Store store = a.store;

        accentRow = kit.swatches("acc", 46, i -> {
            UiPrefs.setAccent(a, i);
            Ui.applyDisplayMode(a); // the accent family (Look.applyAccent), then the page again in its colours
            keepScroll = scroll != null ? scroll.getScrollY() : -1;
            a.rebuild("acc_" + i);
        });
        p.addView(row(SWATCHES, "Accent colour", accentRow).v);
        ((TextView) rows.get(rows.size() - 1).words.getChildAt(1))
                .setText("Buttons and highlights everywhere · " + UiPrefs.ACCENT_NAMES[UiPrefs.accent(a)]);

        if (Device.tv(a)) {
            p.addView(line());
            LinearLayout shape = ui.seg(UiPrefs.SHAPE_NAMES, UiPrefs.coverShape(a), i -> {
                UiPrefs.setCoverShape(a, i);
                Library.trimMemory();
            });
            kit.keySeg("shape", shape);
            Row s = row(SEG, "Cover shape", shape);
            ((TextView) s.words.getChildAt(1)).setText("How game boxes line up");
            p.addView(s.v);
        }

        p.addView(line());
        Row sounds = switchRow("Menu sounds", Device.say(a, "A soft tick as you move, a click when you press", "A click when you tap"),
                store.sounds(), on -> {
                    store.setSounds(on);
                    if (on) UiSounds.warm(a); // or the first tick would be silent
                });
        p.addView(kit.key("sounds", sounds.v));

        if (Device.touch(a)) {
            p.addView(line());
            // three levels kept as one switch: off is Off, on brings back Light only from Off (Strong stays Strong)
            Row buzz = switchRow("Vibration", "When you press the touch controls", store.padBuzz() != 0, on -> {
                if (!on) store.setPadBuzz(0);
                else if (store.padBuzz() == 0) store.setPadBuzz(1);
            });
            p.addView(kit.key("buzz", buzz.v));
        }
        return p;
    }

    /** A thin line between two rows of a group, 28 in from its sides. */
    private View line() {
        View l = new View(a);
        l.setBackgroundColor(Look.HBAR_LINE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.px(1)));
        p.leftMargin = p.rightMargin = ui.px(28);
        l.setLayoutParams(p);
        return l;
    }

    /** A setting's title and its line (the line's words may come later). */
    private LinearLayout words(String title, String sub) {
        LinearLayout w = kit.vcol();
        w.addView(sized(ui.text(title, 24, Look.TEXT, 700), 24, 34, 0));
        TextView s = sized(ui.text(sub == null ? "" : sub, 18, Look.MUTED, 400), 18, 28, 1.35f);
        w.addView(s, ToolsUi.top(ui.px(4)));
        return w;
    }

    /**
     * A row whose control takes the focus (a choice pill, the colours): the row itself isn't focusable, but turns the
     * raised colour while its control holds the focus (the control has the white ring).
     */
    private Row row(int kind, String title, View control) {
        LinearLayout r = kit.hrow();
        r.setAddStatesFromChildren(true);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, ui.round(Look.RAISED, 16));
        bg.addState(new int[]{}, new GradientDrawable());
        r.setBackground(bg);
        LinearLayout w = words(title, null);
        r.addView(w);
        // the focused option's state comes up through its pill (or the row of colours) to the row
        if (control instanceof ViewGroup) ((ViewGroup) control).setAddStatesFromChildren(true);
        r.addView(control);
        Row row = new Row(kind, r, w, control);
        rows.add(row);
        return row;
    }

    /** A row that is one switch: OK (a tap) anywhere on it flips it; the row takes the focus, raised and ringed. */
    private Row switchRow(String title, String sub, boolean on, final Ui.ToggleListener l) {
        LinearLayout r = kit.hrow();
        r.setBackground(Look.control(a, ui.round(0, 16), ui.round(Look.RAISED, 16), 16, Look.PAGE, ui.px(3), ui.px(4)));
        Look.noShadow(r);
        LinearLayout w = words(title, sub);
        r.addView(w);
        final LibraryUi.OnOff sw = (LibraryUi.OnOff) ui.onOff("On", "Off", on);
        sized(sw, 19, 28, 0);
        r.addView(sw);
        ui.clickable(r, () -> {
            boolean now = !sw.isOn();
            sw.show(now, true);
            if (l != null) l.onToggle(now);
        });
        ui.lift(r, 1.01f);
        Row row = new Row(SWITCH, r, w, sw);
        rows.add(row);
        return row;
    }

    private <T extends TextView> T sized(T t, float wide, float narrow, float lineHeight) {
        sized.add(new Sized(t, wide, narrow, lineHeight));
        return t;
    }

    // ---- the form: wide or upright -----------------------------------------------------------------------------------

    @Override
    public void arrange(int form, boolean newForm) {
        if (page == null) return;
        boolean n = Look.narrow(a);
        a.placeColumn(body);
        String server = Store.Server.inSentence(a.server);

        // words that differ by form, then every text's size for it (upright never under the hand's floor)
        eyebrow.setVisibility(n ? View.GONE : View.VISIBLE);
        info.setVisibility(n ? View.GONE : View.VISIBLE);
        h1.setText(n ? "Make it yours" : "A few choices,\nthen play");
        lede.setText(n ? "Already set to what most people want. Change any of it any time in Settings."
                : "Each one is already set to what most people want. Leave them, or change any of them now.");
        lookLabel.setText(n ? "Look and feel" : "Look and sound");
        visSub.setText(n ? "Others see what you play" : "People on " + server + " see you're online and what you play");
        if (joinSub != null) joinSub.setText(n ? "Your streamed games" : "People on " + server + " can hop into your streamed games");
        for (Sized s : sized) {
            s.t.setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(Look.text(a, n ? s.narrow : s.wide)));
            if (s.lineHeight > 0) Look.lineHeight(s.t, s.lineHeight);
        }
        if (togetherLine != null) togetherLine.setVisibility(n ? View.VISIBLE : View.GONE);

        // the two columns, or one
        two.setOrientation(n ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = ui.px(n ? 44 : 80); // wide: the columns at 190 from the top, under the header
        two.setLayoutParams(tl);
        left.setLayoutParams(new LinearLayout.LayoutParams(n ? ViewGroup.LayoutParams.MATCH_PARENT : ui.px(640), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams rl = n ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : SettingsKit.weight();
        if (n) rl.topMargin = ui.px(36);
        else rl.leftMargin = ui.px(94); // the groups start at 830
        right.setLayoutParams(rl);
        ((LinearLayout.LayoutParams) h1.getLayoutParams()).topMargin = n ? 0 : ui.px(14);
        ((LinearLayout.LayoutParams) lede.getLayoutParams()).topMargin = ui.px(n ? 12 : 20);
        ((LinearLayout.LayoutParams) right.getChildAt(1).getLayoutParams()).topMargin = ui.px(n ? 24 : 20);
        for (LinearLayout h : heads) h.setPadding(ui.px(n ? 24 + 12 : 28), ui.px(16), ui.px(28), ui.px(6));

        for (Row r : rows) arrangeRow(r, n);
        arrangeButtons(n);
        if (newForm) page.requestLayout();
    }

    private void arrangeRow(Row r, boolean n) {
        boolean stack = n && r.kind != SWITCH; // upright, a choice goes under its words, as wide as the card
        int padH = ui.px(n ? 24 : 28), padV = ui.px(n ? 22 : 18);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (r.kind == SWITCH) { // focusable itself: its ring's room around it
            r.v.setPadding(padH + in, padV + in, padH + in, padV + in);
            vl.leftMargin = vl.rightMargin = ui.px(12) - in;
            vl.topMargin = vl.bottomMargin = ui.px(4) - in;
            r.v.setMinimumHeight(ui.px(Look.HAND_N) + 2 * in);
        } else {
            r.v.setPadding(padH, padV, padH, padV);
            vl.leftMargin = vl.rightMargin = ui.px(12);
            vl.topMargin = vl.bottomMargin = ui.px(4);
        }
        r.v.setLayoutParams(vl);
        r.v.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        r.v.setGravity(stack ? Gravity.START : Gravity.CENTER_VERTICAL);
        r.words.setLayoutParams(stack ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : SettingsKit.weight());

        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (r.kind == SEG) segFor((LinearLayout) r.control, n);
        if (r.kind == SWATCHES) { // upright 88 across, smaller only where five of them wouldn't fit the card
            float room = Look.dw(a) - 2 * Look.edge(a) - 2 * 12 - 2 * (n ? 24 : 28);
            // (a colour with the focus: its row is raised, so the focus ring's gap is too)
            kit.swatchesAt((LinearLayout) r.control, n ? Math.min(88, room / 5 - 14) : 46, n, Look.RAISED);
        }
        if (r.kind == SWITCH) {
            cl.height = ui.px(34);
            cl.leftMargin = ui.px(24);
        } else if (stack) {
            boolean wide = r.kind == SWATCHES
                    || ui.fill(r.control, ui.px(Look.dw(a) - 2 * Look.edge(a) - 2 * 12) - 2 * padH + 2 * in);
            if (wide) cl.width = ViewGroup.LayoutParams.MATCH_PARENT;
            cl.leftMargin = cl.rightMargin = cl.bottomMargin = -in;
            cl.topMargin = ui.px(16) - in;
        } else {
            cl.leftMargin = ui.px(24) - in;
            cl.rightMargin = cl.topMargin = cl.bottomMargin = -in;
        }
        r.control.setLayoutParams(cl);
    }

    /** A choice pill's options for the form: their size (the hand's floor upright), and their own widths again wide. */
    private void segFor(LinearLayout seg, boolean n) {
        for (int i = 0; i < seg.getChildCount(); i++) {
            View o = seg.getChildAt(i);
            if (o instanceof TextView) ((TextView) o).setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(n ? 28 : 20));
            LinearLayout.LayoutParams ol = (LinearLayout.LayoutParams) o.getLayoutParams();
            ol.height = ui.px(n ? Look.HAND_N : 48) + 2 * in;
            ol.width = ViewGroup.LayoutParams.WRAP_CONTENT; // ui.fill shares the width out again upright
            ol.weight = 0;
            o.setLayoutParams(ol);
        }
    }

    /** Wide: Skip and Continue at the right under the groups. Upright: pinned across the foot (SetupSteps.pinned). */
    private void arrangeButtons(boolean n) {
        ((ViewGroup) pinned).removeAllViews();
        wideButtons.removeAllViews();
        if (pinned.getParent() != null) page.removeView(pinned);
        if (wideButtons.getParent() != null) right.removeView(wideButtons);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        if (n) {
            go.setPadding(in, 0, in, 0);
            skip.setPadding(in, 0, in, 0);
            SetupSteps.arrangePinned(a, ui, pinned);
            page.addView(pinned);
            // the page scrolls above the pinned buttons: Continue 96 and Skip 80, 56 from the bottom
            sl.bottomMargin = ui.px(56 + 96 + Look.HAND_N + 16) + 3 * in;
        } else {
            go.setPadding(ui.px(48) + in, 0, ui.px(48) + in, 0);
            skip.setPadding(ui.px(30) + in, 0, ui.px(30) + in, 0);
            LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(68) + 2 * in);
            kl.rightMargin = ui.px(16) - 2 * in;
            wideButtons.addView(skip, kl);
            wideButtons.addView(go, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(76) + 2 * in));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bl.topMargin = ui.px(20) - in;
            bl.rightMargin = -in;
            right.addView(wideButtons, bl);
        }
        scroll.setLayoutParams(sl);
    }

    // ---- keys, Back, the rest ----------------------------------------------------------------------------------------

    @Override
    public boolean key(KeyEvent e) { return false; }

    /** Back: to Check, which shows what it found without asking again. */
    @Override
    public boolean back() {
        a.step(FirstRun.CHECK);
        return true;
    }

    @Override
    public String[] hints() { return new String[]{"OK", "Change", "Back", "Check"}; }

    /** Nothing here hangs on the server's check; the header's name comes by itself (SetupSteps.answer). */
    @Override
    public void changed() { }

    @Override
    public void gone() {
        if (scroll != null && follow != null) scroll.getViewTreeObserver().removeOnGlobalFocusChangeListener(follow);
        follow = null;
    }
}
