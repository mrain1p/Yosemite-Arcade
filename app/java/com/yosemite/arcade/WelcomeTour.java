package com.yosemite.arcade;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Outline;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * First run, the Tour: what you can do (design/first-run-build.md, Piece 5; boards Tour and PhoneTour). Four slides on a
 * strip that slides sideways, a glow behind them in each slide's colour, dots for where you are. No step header.
 * <ul>
 * <li>A TV: the picture on the left, the words on the right; Back · Skip · Next along the foot (focus moves among them
 *     as anywhere; the dots take no focus). OK presses the focused one (Next first), the Back key turns back, L1 / R1
 *     turn too. Its second slide carries a code to install the app on a phone, on the GitHub copy only.</li>
 * <li>A phone or tablet: its own four slides; upright the picture over the words, Skip at the top, Next across the foot;
 *     a finger drags the slides, a tap on a dot goes to its slide. Held sideways it is laid out as a TV's. A turn only
 *     re-arranges what is built and keeps the slide (rule 16).</li>
 * </ul>
 * When the server streams nothing, the slides about streamed games are left out and the dots follow. The pictures are
 * small WebP copies of the README's (tests/device/tourimg.py), decoded off the main thread for the slide showing and its
 * neighbours only. Skip and Start playing end the first run; Back on the first slide goes to Make it yours.
 */
final class WelcomeTour implements WelcomePage {

    /** A picture's kind: a screen in a frame (party, a game), the phone held upright, the phone as a controller. */
    private static final int FRAMED = 0, MODE = 1, PAD = 2;
    /** The boards' frame round a picture and the bullets' icon tiles (#1D1826 there). */
    private static final int FRAME = Look.OROW_SEG;
    /** A dot that is not the slide showing (#3A3346 on the boards). */
    private static final int DOT_OFF = Look.KEY;
    /** The glow's outside: the page's colour, clear. */
    private static final int CLEAR = Look.PAGE & 0x00FFFFFF;

    private WelcomeActivity a;
    private LibraryUi ui;
    private boolean tv, built, gone;

    private FrameLayout page, track;
    private Strip strip;
    private View glow;
    private GradientDrawable glowFace;
    private int glowNow = CLEAR;
    private ValueAnimator glowMove, dotMove;
    private LinearLayout top, foot, dotsBox;
    private TextView hello, count, back, skip, next;
    private View[] dots = new View[0];
    private GradientDrawable[] dotFaces = new GradientDrawable[0];
    private int[] dotColors = new int[0];

    private final List<Slide> slides = new ArrayList<>();
    /** The slide showing. */
    private int at;
    /** The strip is sliding or following a finger: a layout pass leaves it where it is. */
    private boolean moving;
    /** The first three streamed consoles ("GameCube, PS2 and Switch"); null until known, or when none has a name. */
    private String consoles;

    @Override
    public View build(WelcomeActivity a) {
        this.a = a;
        ui = a.ui;
        tv = Device.tv(a);
        page = new FrameLayout(a);
        page.setClipChildren(false);
        page.setClipToPadding(false);

        glowFace = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{CLEAR, CLEAR});
        glowFace.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow = new View(a);
        glow.setBackground(glowFace);
        glow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        page.addView(glow);

        track = new FrameLayout(a); // its slides show only inside it
        strip = new Strip(a);
        track.addView(strip, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        page.addView(track);
        if (Device.touch(a)) swipes();

        top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setClipChildren(false);
        top.setClipToPadding(false);
        hello = ui.text(greeting(), 18, Look.GREEN, 700);
        Look.caps(hello, .14f);
        hello.setSingleLine(true);
        hello.setEllipsize(TextUtils.TruncateAt.END);
        count = ui.text("", 20, Look.MUTED, 400);
        page.addView(top);

        dotsBox = new LinearLayout(a);
        dotsBox.setGravity(Gravity.CENTER_VERTICAL);
        back = quiet("Back", this::backward);
        skip = quiet("Skip", a::finishRun);
        next = ui.button(LibraryUi.PRIMARY, "Next", null, LibraryUi.S_76, this::forward);
        next.setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(28));
        next.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol) next.post(this::padNext); });
        a.primary(next);
        foot = new LinearLayout(a);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setClipChildren(false);
        foot.setClipToPadding(false);
        page.addView(foot);

        fill();
        arrange(Look.form(a), true);
        go(0, false);
        built = true;
        names();
        return page;
    }

    private String greeting() { return a.person != null ? "You're all set, " + a.person : "You're all set"; }

    /** A text-only button (Back, Skip): 22 bold, muted. */
    private TextView quiet(String label, Runnable click) {
        TextView t = ui.button(LibraryUi.TERTIARY, label, null, LibraryUi.S_76, click);
        t.setTypeface(Look.font(700));
        return t;
    }

    // ---- the slides -------------------------------------------------------------------------------------------------

    /** The slides for this device, the ones about streamed games left out when the server streams nothing. */
    private void fill() {
        for (Slide s : slides) s.drop();
        slides.clear();
        strip.removeAllViews();
        boolean none = Library.streamsNothing();
        for (Slide s : tv ? tvSlides() : handSlides()) if (!(none && s.streams)) slides.add(s);
        boolean n = Look.narrow(a);
        for (Slide s : slides) {
            strip.addView(s.make());
            s.arrange(n);
        }
        at = Math.max(0, Math.min(at, slides.size() - 1));
        dots();
    }

    /** The TV's four (canvas-tv §5). */
    private List<Slide> tvSlides() {
        String server = Store.Server.inSentence(a.server);
        List<Slide> l = new ArrayList<>();
        l.add(new Slide(glowOf(Look.GREEN, .13f), "Parties", true, "Party up, then play together",
                "Talk, pick a game, and everyone lands in it together, each with their own seat.")
                .point(Icons.I.MIC, "Voice and cameras while you play")
                .point(Icons.I.ARROW, "The host picks the next game and the whole party moves")
                .point(Icons.I.CHAT, "Chat, reactions, and invites to anyone on " + server)
                .pic(R.drawable.tour_party, FRAMED));
        Slide phone = new Slide(glowOf(Look.ACCENT, .22f), "Play on your phone", false, "Your games, in your hand",
                "Every streamed game plays on your Android phone too, at home or far away.")
                .point(Icons.I.PAD, "Touch controls shaped like each console, or clip on a controller")
                .point(Icons.I.CAMERA, "Your party comes along: cameras, mic and chat")
                .point(Icons.I.BACK, "Stop on this TV, carry on from your phone")
                .pic(R.drawable.tour_phone_mode, MODE).streams();
        phone.qr = Updates.own(a); // a store copy doesn't send people to a file to install by hand
        l.add(phone);
        l.add(new Slide(glowOf(Look.P2, .16f), "Phones as controllers", false, "Any phone is a controller",
                "Anyone on the couch scans the code on this TV and plays. Nothing to install.")
                .point(Icons.I.PEOPLE, "Up to four players, controllers and phones mixed")
                .point(Icons.I.PAD, "Buttons laid out like each console's own controller")
                .point(Icons.I.MIC, "Mic and camera on the phone, so they're in the party too")
                .pic(R.drawable.tour_phone_controller, PAD));
        l.add(new Slide(glowOf(Look.AMBER, .12f), "Big consoles, streamed", false, "The big consoles, on this TV", null)
                .point(Icons.I.CHECK, "Nothing is downloaded to this TV")
                .point(Icons.I.CAMERA, "Your party's cameras and messages sit beside the game")
                .point(Icons.I.PLAY, "Resume takes you straight back in")
                .pic(R.drawable.tour_tv_game, FRAMED).streams().consoles());
        return l;
    }

    /** A phone's or tablet's four (canvas-phone §5). */
    private List<Slide> handSlides() {
        String server = Store.Server.inSentence(a.server), here = Device.here(a);
        List<Slide> l = new ArrayList<>();
        l.add(new Slide(glowOf(Look.ACCENT, .30f), "Play right here", false, "Every streamed game, in your hand", null)
                .point(Icons.I.PAD, "Touch controls shaped like each console")
                .point(Icons.I.PHONE, "Turn it sideways for a full-screen game")
                .point(Icons.I.BACK, "Stop on a TV, carry on here")
                .pic(R.drawable.tour_phone_mode, MODE).streams().consoles());
        l.add(new Slide(glowOf(Look.GREEN, .18f), "Parties", true, "Party up, then play together",
                "Talk, pick a game, and everyone lands in it together, each with a seat.")
                .point(Icons.I.MIC, "Voice and cameras while you play")
                .point(Icons.I.ARROW, "The host picks, the whole party moves")
                .point(Icons.I.CHAT, "Chat and invites, wherever you are")
                .pic(R.drawable.tour_party, FRAMED));
        l.add(new Slide(glowOf(Look.P2, .22f), "Controller for a TV", false, "Be the controller",
                "Scan the code on a TV and " + here + " is a controller for its game.")
                .point(Icons.I.PEOPLE, "Up to four players on one TV")
                .point(Icons.I.PAD, "Buttons laid out like each console")
                .point(Icons.I.MIC, "Mic and camera, so you're in the party")
                .pic(R.drawable.tour_phone_controller, PAD).streams());
        l.add(new Slide(glowOf(Look.AMBER, .16f), "On the big screen", false, "Same games, same saves, on a TV",
                "Put Yosemite Arcade on an Android TV, Google TV or Fire TV and pick up where you stopped.")
                .point(Icons.I.SERVER, "Saves live on " + server + ", not on one device")
                .point(Icons.I.CHECK, "Nothing to download, here or on the TV")
                .pic(R.drawable.tour_tv_game, FRAMED));
        return l;
    }

    /** The lead of the slide that names the streamed consoles; another slide's own. */
    private String lead(Slide s) {
        if (!s.consoles) return s.lead;
        String server = Store.Server.inSentence(a.server);
        if (tv) return (consoles != null ? consoles + " games run on " : "Games for the big consoles run on ") + server
                + " and stream here. Smaller consoles play right on this TV.";
        return (consoles != null ? consoles : "Games for the big consoles") + " run on " + server + " and stream to "
                + Device.here(a) + ", at home or far away.";
    }

    private static int glowOf(int color, float alpha) { return (Math.round(alpha * 255) << 24) | (color & 0x00FFFFFF); }

    /** The streamed consoles' names, asked in the background: the lead that names them, or no streamed slides at all. */
    private void names() {
        final Store.Server server = a.server;
        Work.SOON.execute(() -> {
            String base = server == null ? null : Library.base(server);
            final String got = base == null ? null : names(Library.streamed(base));
            a.runOnUiThread(() -> {
                if (gone || !a.alive()) return;
                a.afterHandsOff(this, () -> learned(got));
            });
        });
    }

    private void learned(String names) {
        if (gone) return;
        consoles = names;
        boolean drop = false;
        if (Library.streamsNothing()) for (Slide s : slides) drop |= s.streams;
        if (drop && at == 0) { // (only before the first turn: a slide never goes from under someone reading it)
            fill();
            go(0, false);
            return;
        }
        for (Slide s : slides) if (s.consoles && s.leadView != null) s.leadView.setText(lead(s));
    }

    /** "A", "A and B", "A, B and C": the first three streamed consoles by their short name (slugs when none has one). */
    static String names(Set<String> slugs) {
        if (slugs == null || slugs.isEmpty()) return null;
        List<String> three = Consoles.named(slugs); // (the best known first: "Switch, PS2 and GameCube")
        if (three.isEmpty()) return null;
        if (three.size() > 3) three = three.subList(0, 3);
        if (three.size() == 1) return three.get(0);
        return TextUtils.join(", ", three.subList(0, three.size() - 1)) + " and " + three.get(three.size() - 1);
    }

    // ---- moving between slides --------------------------------------------------------------------------------------

    private void forward() {
        if (at < slides.size() - 1) go(at + 1, true);
        else a.finishRun();
    }

    private void backward() {
        if (at > 0) go(at - 1, true);
        else a.step(FirstRun.YOURS);
    }

    /** Slide i shows: the strip slides to it (from wherever a finger left it), and everything that says where you are follows. */
    private void go(int i, boolean animate) {
        if (slides.isEmpty()) return;
        i = Math.max(0, Math.min(i, slides.size() - 1));
        boolean changed = i != at;
        at = i;
        float to = -strip.slideW * i;
        strip.animate().cancel();
        if (animate && strip.slideW > 0 && strip.getTranslationX() != to) {
            moving = true;
            strip.animate().translationX(to).setDuration(tv ? 500 : 450).setInterpolator(Look.EASE)
                    .withEndAction(() -> moving = false).start();
        } else {
            moving = false;
            strip.setTranslationX(to);
        }
        chrome();
        glowTo(slides.get(at).glow, animate && changed);
        dotsTo(animate && changed);
        for (int j = 0; j < slides.size(); j++)
            slides.get(j).root.setImportantForAccessibility(j == at ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        pictures();
        View f = a.getCurrentFocus();
        if ((f == back || f == skip) && f.getVisibility() != View.VISIBLE) next.requestFocus();
        if (built) a.hints();
    }

    /** The counter, Back, Skip and Next / Start playing for the slide showing and the form. */
    private void chrome() {
        int n = slides.size();
        boolean last = at == n - 1, narrow = Look.narrow(a);
        count.setText((at + 1) + " of " + n);
        back.setVisibility(narrow ? View.GONE : at > 0 ? View.VISIBLE : View.INVISIBLE); // (keeps its room on the first)
        skip.setVisibility(!last ? View.VISIBLE : narrow ? View.INVISIBLE : View.GONE);   // (upright the line keeps its height)
        next.setText(last ? "Start playing" : "Next");
        next.setCompoundDrawables(last ? Icons.draw(Icons.I.PLAY, Look.WHITE, ui.px(26)) : null, null, null, null);
        next.setCompoundDrawablePadding(ui.px(14));
        padNext();
    }

    /** Next's sides: its own padding in a row; across the foot upright, its word (and icon) in the middle. */
    private void padNext() {
        if (next == null || slides.isEmpty()) return;
        int in = ui.inset(), side;
        boolean last = at == slides.size() - 1;
        if (Look.narrow(a)) {
            if (next.getWidth() <= 0) return;
            float w = next.getPaint().measureText(next.getText().toString()) + (last ? ui.px(26) + ui.px(14) : 0);
            side = Math.max(in, (int) ((next.getWidth() - w) / 2) - 2);
        } else side = ui.px(last ? 56 : 60) + in;
        if (next.getPaddingLeft() != side || next.getPaddingRight() != side) next.setPadding(side, 0, side, 0);
    }

    private void glowTo(int color, boolean animate) {
        if (glowMove != null) glowMove.cancel();
        glowMove = null;
        if (!animate) {
            glowNow = color;
            glowFace.setColors(new int[]{color, CLEAR});
            return;
        }
        glowMove = ValueAnimator.ofArgb(glowNow, color);
        glowMove.setDuration(450);
        glowMove.addUpdateListener(v -> {
            glowNow = (int) v.getAnimatedValue();
            glowFace.setColors(new int[]{glowNow, CLEAR});
        });
        glowMove.start();
    }

    /** One dot per slide: a pill, long and light for the slide showing. Upright a tap on one goes to its slide. */
    private void dots() {
        if (dotMove != null) dotMove.cancel();
        dotsBox.removeAllViews();
        int n = slides.size();
        dots = new View[n];
        dotFaces = new GradientDrawable[n];
        dotColors = new int[n];
        for (int j = 0; j < n; j++) {
            FrameLayout cell = new FrameLayout(a);
            View d = new View(a);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(ui.px(tv ? 7 : 10));
            g.setColor(DOT_OFF);
            d.setBackground(g);
            cell.addView(d, new FrameLayout.LayoutParams(dotWidth(false), ui.px(tv ? 14 : 20), Gravity.CENTER));
            LinearLayout.LayoutParams cl;
            if (tv) {
                cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (j > 0) cl.leftMargin = ui.px(12);
            } else { // a finger's size round each one
                cell.setPadding(ui.px(8), 0, ui.px(8), 0);
                cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(Look.HAND_N));
                final int to = j;
                cell.setOnClickListener(v -> go(to, true));
                cell.setFocusable(false);
                cell.setContentDescription(slides.get(j).eyebrow);
            }
            dotsBox.addView(cell, cl);
            dots[j] = d;
            dotFaces[j] = g;
            dotColors[j] = DOT_OFF;
        }
    }

    private int dotWidth(boolean on) { return ui.px(tv ? (on ? 44 : 14) : (on ? 56 : 20)); }

    private void dotsTo(boolean animate) {
        if (dotMove != null) dotMove.cancel();
        dotMove = null;
        final int n = dots.length;
        final int[] fw = new int[n], tw = new int[n], fc = new int[n], tc = new int[n];
        for (int j = 0; j < n; j++) {
            fw[j] = dots[j].getLayoutParams().width;
            tw[j] = dotWidth(j == at);
            fc[j] = dotColors[j];
            tc[j] = j == at ? Look.TEXT : DOT_OFF;
        }
        final ArgbEvaluator mix = new ArgbEvaluator();
        ValueAnimator.AnimatorUpdateListener step = v -> {
            float f = v == null ? 1f : (float) v.getAnimatedValue();
            for (int j = 0; j < n; j++) {
                ViewGroup.LayoutParams l = dots[j].getLayoutParams();
                int w = Math.round(fw[j] + (tw[j] - fw[j]) * f);
                if (l.width != w) { l.width = w; dots[j].setLayoutParams(l); }
                int c = (int) mix.evaluate(f, fc[j], tc[j]);
                if (c != dotColors[j]) { dotColors[j] = c; dotFaces[j].setColor(c); }
            }
        };
        if (!animate) { step.onAnimationUpdate(null); return; }
        dotMove = ValueAnimator.ofFloat(0f, 1f);
        dotMove.setDuration(300);
        dotMove.setInterpolator(Look.EASE);
        dotMove.addUpdateListener(step);
        dotMove.start();
    }

    /** A finger drags the slides; let go, it turns one (Device.swipeStep, 48 dp at least) or slides back. */
    private void swipes() {
        final float min = 48 * a.getResources().getDisplayMetrics().density;
        final int slop = ViewConfiguration.get(a).getScaledTouchSlop();
        final float[] down = new float[2];
        final boolean[] drag = {false};
        track.setOnTouchListener((v, e) -> {
            int n = slides.size();
            float dx = e.getX() - down[0], dy = e.getY() - down[1];
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = e.getX();
                    down[1] = e.getY();
                    drag[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!drag[0] && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
                        drag[0] = true;
                        strip.animate().cancel();
                        moving = true;
                        if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    if (drag[0]) {
                        if ((at == 0 && dx > 0) || (at == n - 1 && dx < 0)) dx /= 3; // the ends give a little
                        strip.setTranslationX(-strip.slideW * at + dx);
                    }
                    return true;
                case MotionEvent.ACTION_UP: {
                    int turn = drag[0] ? Device.swipeStep(dx, dy, min) : 0;
                    boolean dragged = drag[0];
                    drag[0] = false;
                    if (dragged || turn != 0) go(at + turn, true);
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    if (drag[0]) go(at, true);
                    drag[0] = false;
                    return true;
                default:
                    return false;
            }
        });
    }

    /** The pictures of the slide showing and its neighbours, decoded in the background; the others let go. */
    private void pictures() {
        for (int j = 0; j < slides.size(); j++) {
            boolean near = Math.abs(j - at) <= 1;
            for (Pic p : slides.get(j).pics) {
                if (near && !p.asked) p.load();
                else if (!near && p.asked) p.drop();
            }
        }
    }

    // ---- WelcomePage -----------------------------------------------------------------------------------------------

    @Override
    public void arrange(int form, boolean newForm) {
        if (page == null) return;
        boolean n = Look.narrow(a);
        int in = ui.inset(), side = ui.px(Look.safeX(a, Look.edge(a)));

        // the glow: an oval of the board's size behind the top left (a circle drawn wider)
        float gw = n ? 1780 : 1700, gh = n ? 1520 : 1300, gx = n ? -500 : -300, gy = n ? -400 : -200;
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(ui.px(gh), ui.px(gh));
        gl.leftMargin = ui.px(gx + (gw - gh) / 2);
        gl.topMargin = ui.px(gy);
        glow.setLayoutParams(gl);
        glow.setScaleX(gw / gh);
        glowFace.setGradientRadius(ui.px(gh / 2));

        // everything that moves between forms comes off first
        for (View v : new View[]{hello, count, skip, back, next, dotsBox}) detach(v);

        // the top line: the greeting, and the counter (a row) or Skip (upright)
        size(hello, n ? 28 : 18, 0);
        top.addView(hello, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        size(skip, n ? 30 : 22, 0);
        size(back, 22, 0);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        tl.leftMargin = side;
        if (n) {
            skip.setPadding(ui.px(20) + in, 0, ui.px(20) + in, 0);
            top.addView(skip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(Look.HAND_N) + 2 * in));
            tl.rightMargin = side - in - ui.px(20); // Skip's word ends on the edge
            tl.topMargin = ui.px(88 + 14 - Look.HAND_N / 2f) - in; // the line's middle where the board has it
        } else {
            skip.setPadding(ui.px(30) + in, 0, ui.px(30) + in, 0);
            top.addView(count, LibraryUi.wrap());
            tl.rightMargin = side;
            tl.topMargin = ui.px(Look.safeY(a, 54));
        }
        top.setLayoutParams(tl);

        // the slides: between the top line and the foot
        int rowBottom = tv ? 0 : ui.px(40);
        FrameLayout.LayoutParams kl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        if (n) {
            kl.topMargin = ui.px(160);
            kl.bottomMargin = ui.px(56 + 96 + 16 + Look.HAND_N + 8);
        } else {
            kl.topMargin = ui.px(110);
            kl.bottomMargin = rowBottom + in + ui.px(84 + 30);
        }
        track.setLayoutParams(kl);
        strip.narrow = n;
        for (Slide s : slides) s.arrange(n);
        strip.requestLayout();

        // the foot
        if (n) {
            foot.setVisibility(View.GONE);
            FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            dl.bottomMargin = ui.px(56 + 96 + 16);
            page.addView(dotsBox, dl);
            FrameLayout.LayoutParams nl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(96) + 2 * in, Gravity.BOTTOM);
            nl.leftMargin = nl.rightMargin = ui.px(Look.edge(a)) - in;
            nl.bottomMargin = ui.px(56) - in;
            page.addView(next, nl);
        } else {
            foot.setVisibility(View.VISIBLE);
            foot.addView(dotsBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            int gap = Math.max(0, ui.px(20) - 2 * in);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(68) + 2 * in);
            bl.rightMargin = gap;
            foot.addView(back, bl);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(68) + 2 * in);
            sl.rightMargin = gap;
            foot.addView(skip, sl);
            foot.addView(next, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(84) + 2 * in));
            FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
            fl.leftMargin = ui.px(Look.safeX(a, 96));
            fl.rightMargin = ui.px(Look.safeX(a, 96)) - in;
            fl.bottomMargin = rowBottom; // (the focus ring stays above a TV's hints bar)
            foot.setLayoutParams(fl);
        }
        if (!slides.isEmpty()) chrome();
    }

    private static void detach(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    /** A text's size in design px for the form showing (upright floors: Look.text), and its line height (0: none). */
    private void size(TextView t, float s, float lineHeight) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, ui.px(Look.text(a, s)));
        if (lineHeight > 0) Look.lineHeight(t, lineHeight);
    }

    @Override
    public boolean key(KeyEvent e) {
        int k = e.getKeyCode();
        if (k != KeyEvent.KEYCODE_BUTTON_R1 && k != KeyEvent.KEYCODE_BUTTON_L1) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) go(at + (k == KeyEvent.KEYCODE_BUTTON_R1 ? 1 : -1), true);
        return true;
    }

    @Override
    public boolean back() {
        backward();
        return true;
    }

    @Override
    public String[] hints() { return new String[]{"OK", at >= slides.size() - 1 ? "Start playing" : "Next", "Back", at == 0 ? "Make it yours" : "Previous"}; }

    @Override
    public void changed() {
        if (hello != null) hello.setText(greeting());
    }

    @Override
    public void gone() {
        gone = true;
        if (strip != null) strip.animate().cancel();
        if (glowMove != null) glowMove.cancel();
        if (dotMove != null) dotMove.cancel();
        for (Slide s : slides) s.drop();
    }

    // ---- pieces -----------------------------------------------------------------------------------------------------

    /** One slide: what it says and shows, and its views once made. */
    private final class Slide {
        final int glow;
        final String eyebrow, heading, lead;
        final boolean green;
        final List<Icons.Icon> icons = new ArrayList<>();
        final List<String> points = new ArrayList<>();
        final List<Pic> pics = new ArrayList<>();
        /** About streamed games: left out when the server streams nothing. */
        boolean streams;
        /** Its lead names the streamed consoles (lead() makes it). */
        boolean consoles;
        /** The code to install the app beside its picture (a TV, the GitHub copy). */
        boolean qr;

        LinearLayout root, words, list;
        FrameLayout art;
        TextView eyebrowView, headingView, leadView;
        final List<FrameLayout> tiles = new ArrayList<>();
        final List<ImageView> tileIcons = new ArrayList<>();
        final List<TextView> pointViews = new ArrayList<>();

        Slide(int glow, String eyebrow, boolean green, String heading, String lead) {
            this.glow = glow;
            this.eyebrow = eyebrow;
            this.green = green;
            this.heading = heading;
            this.lead = lead;
        }

        Slide point(Icons.Icon icon, String text) { icons.add(icon); points.add(text); return this; }

        Slide pic(int res, int kind) { pics.add(new Pic(res, kind)); return this; }

        Slide streams() { streams = true; return this; }

        Slide consoles() { consoles = true; return this; }

        View make() {
            root = new LinearLayout(a);
            root.setClipChildren(false);
            root.setClipToPadding(false);
            art = new FrameLayout(a);
            art.setClipChildren(false);
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER);
            row.setClipChildren(false);
            for (Pic p : pics) row.addView(p.fit, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            if (qr) {
                LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(ui.px(400), ViewGroup.LayoutParams.WRAP_CONTENT);
                ql.leftMargin = ui.px(56);
                row.addView(qrCard(), ql);
            }
            art.addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            root.addView(art);

            words = new LinearLayout(a);
            words.setOrientation(LinearLayout.VERTICAL);
            int tint = green ? Look.GREEN : Look.LAVENDER;
            eyebrowView = ui.text(eyebrow, 18, tint, 700);
            Look.caps(eyebrowView, .14f);
            words.addView(eyebrowView);
            headingView = ui.text(heading, 60, Look.TEXT, 700);
            words.addView(headingView);
            leadView = ui.text(lead(this), 24, Look.MUTED, 400);
            words.addView(leadView);
            list = new LinearLayout(a);
            list.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < points.size(); i++) {
                LinearLayout line = new LinearLayout(a);
                line.setGravity(Gravity.TOP);
                FrameLayout tile = new FrameLayout(a);
                ImageView icon = ui.iconView(icons.get(i), tint, 20);
                tile.addView(icon, new FrameLayout.LayoutParams(ui.px(20), ui.px(20), Gravity.CENTER));
                line.addView(tile);
                TextView t = ui.text(points.get(i), 21, Look.TEXT, 400);
                line.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                list.addView(line);
                tiles.add(tile);
                tileIcons.add(icon);
                pointViews.add(t);
            }
            words.addView(list);
            root.addView(words);
            return root;
        }

        /** Wide (a TV, a phone held sideways): the picture left, the words right. Upright: the picture over the words. */
        void arrange(boolean n) {
            if (root == null) return;
            root.setOrientation(n ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            int side = n ? ui.px(Look.edge(a)) : 0;
            root.setPadding(side, 0, side, 0);
            LinearLayout.LayoutParams al;
            if (n) al = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1); // (gives way on a short phone)
            else {
                al = new LinearLayout.LayoutParams(ui.px(980), ViewGroup.LayoutParams.MATCH_PARENT);
                al.leftMargin = ui.px(Look.safeX(a, 96));
            }
            art.setLayoutParams(al);
            LinearLayout.LayoutParams wl;
            if (n) wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            else {
                wl = new LinearLayout.LayoutParams(ui.px(1920 - 96 - 1150), ViewGroup.LayoutParams.WRAP_CONTENT);
                wl.leftMargin = ui.px(1150 - 96 - 980);
                wl.gravity = Gravity.CENTER_VERTICAL;
            }
            words.setLayoutParams(wl);

            size(eyebrowView, n ? 26 : 18, 0);
            eyebrowView.setLayoutParams(topped(n ? 40 : 0));
            size(headingView, n ? 52 : 60, n ? 1.12f : 1.05f);
            headingView.setLayoutParams(topped(n ? 12 : 14));
            size(leadView, n ? 30 : 24, 1.45f);
            leadView.setLayoutParams(topped(n ? 16 : 20));
            list.setLayoutParams(topped(n ? 24 : 28));
            for (int i = 0; i < pointViews.size(); i++) {
                View line = (View) pointViews.get(i).getParent();
                line.setLayoutParams(topped(i == 0 ? 0 : 16));
                size(pointViews.get(i), n ? 30 : 21, n ? 1.35f : 1.4f);
                FrameLayout tile = tiles.get(i);
                tile.setBackground(n ? null : ui.round(FRAME, 10));
                LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(ui.px(36), ui.px(36));
                il.rightMargin = ui.px(n ? 20 : 14);
                il.topMargin = ui.px(n ? 2 : -3);
                tile.setLayoutParams(il);
                int is = ui.px(n ? 36 : 20);
                tileIcons.get(i).setLayoutParams(new FrameLayout.LayoutParams(is, is, Gravity.CENTER));
            }
            for (Pic p : pics) p.arrange(n);
        }

        private LinearLayout.LayoutParams topped(float px) {
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            l.topMargin = ui.px(px);
            return l;
        }

        void drop() { for (Pic p : pics) p.drop(); }
    }

    /** The card with the code that installs the app on a phone (the latest GitHub release's APK). */
    private View qrCard() {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = ui.px(34);
        card.setPadding(p, p, p, p);
        card.setBackground(ui.round(Look.CARD, 28));
        FrameLayout plate = new FrameLayout(a);
        plate.setBackground(ui.round(Look.WHITE, 16));
        int pp = ui.px(14);
        plate.setPadding(pp, pp, pp, pp);
        plate.setContentDescription("Code to get the app");
        ImageView code = new ImageView(a);
        BitmapDrawable bd = new BitmapDrawable(a.getResources(), Ui.qr(Updates.INSTALL_URL, ui.px(272)));
        bd.setFilterBitmap(false);
        code.setImageDrawable(bd);
        code.setScaleType(ImageView.ScaleType.FIT_CENTER);
        plate.addView(code, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(plate, new LinearLayout.LayoutParams(ui.px(300), ui.px(300)));
        TextView t = ui.text("Get it on your phone", 24, Look.TEXT, 700);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(24);
        card.addView(t, tl);
        TextView s = ui.text("Scan with an Android phone to install it", 18, Look.MUTED, 400);
        s.setGravity(Gravity.CENTER);
        Look.lineHeight(s, 1.4f);
        LinearLayout.LayoutParams sl = LibraryUi.wrap();
        sl.topMargin = ui.px(8);
        card.addView(s, sl);
        return card;
    }

    /** A picture: its box (largest size for the form, smaller when there is less room) and the decoded bitmap. */
    private final class Pic {
        final int res, kind;
        final Fit fit;
        final ImageView view;
        boolean asked;
        int gen;
        float radius;

        Pic(int res, int kind) {
            this.res = res;
            this.kind = kind;
            fit = new Fit(a);
            view = new ImageView(a);
            view.setScaleType(ImageView.ScaleType.FIT_CENTER);
            view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (kind == FRAMED) { // a screen: rounded, dark until its picture comes
                view.setBackgroundColor(Look.CARD);
                view.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius); }
                });
                view.setClipToOutline(true);
            }
            fit.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        /** Its largest size, design px: wide as on the TV board, upright as on the phone board (twice its px). */
        void arrange(boolean n) {
            float w, h;
            if (kind == FRAMED) { w = n ? 704 : 960; h = n ? 404 : 549; }
            else if (kind == MODE) { w = n ? 346 : 360; h = n ? 680 : 706; }
            else { w = n ? 684 : 960; h = n ? 348 : 490; }
            fit.w = ui.px(w);
            fit.h = ui.px(h);
            if (kind == FRAMED) {
                float r = n ? 28 : 18;
                radius = ui.px(r);
                int ring = ui.px(10);
                fit.setPadding(ring, ring, ring, ring);
                fit.setBackground(ui.round(FRAME, r + 10));
                view.invalidateOutline();
            }
            fit.requestLayout();
        }

        void load() {
            asked = true;
            final int g = ++gen;
            final android.content.res.Resources r = a.getResources();
            Work.SOON.execute(() -> {
                Bitmap bm = null;
                try { bm = BitmapFactory.decodeResource(r, res); } catch (OutOfMemoryError | RuntimeException e) { bm = null; }
                final Bitmap got = bm;
                if (got == null) return;
                a.runOnUiThread(() -> {
                    if (gone || !a.alive() || g != gen || !asked) return;
                    view.setImageBitmap(got);
                });
            });
        }

        void drop() {
            gen++;
            if (!asked) return;
            asked = false;
            view.setImageDrawable(null);
        }
    }

    /** A box of one shape: as large as w x h px, smaller to fit the room it is given. */
    private static final class Fit extends FrameLayout {
        int w = 1, h = 1;

        Fit(Context c) { super(c); }

        @Override
        protected void onMeasure(int ws, int hs) {
            int aw = MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED ? w : MeasureSpec.getSize(ws);
            int ah = MeasureSpec.getMode(hs) == MeasureSpec.UNSPECIFIED ? h : MeasureSpec.getSize(hs);
            float s = Math.min(1f, Math.min(aw / (float) Math.max(1, w), ah / (float) Math.max(1, h)));
            super.onMeasure(MeasureSpec.makeMeasureSpec(Math.round(w * s), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(Math.round(h * s), MeasureSpec.EXACTLY));
        }
    }

    /**
     * The slides side by side, each as wide as the track; the strip's translationX shows one. Upright a slide takes the
     * height it needs (its picture gives way on a short phone); wide it takes the track's height, its words centred.
     */
    private final class Strip extends ViewGroup {
        int slideW;
        boolean narrow;

        Strip(Context c) {
            super(c);
            setClipChildren(false);
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs), n = getChildCount();
            slideW = w;
            int cw = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY);
            int ch = MeasureSpec.makeMeasureSpec(h, narrow ? MeasureSpec.AT_MOST : MeasureSpec.EXACTLY);
            for (int i = 0; i < n; i++) getChildAt(i).measure(cw, ch);
            setMeasuredDimension(w * Math.max(1, n), h);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                c.layout(i * slideW, 0, (i + 1) * slideW, c.getMeasuredHeight());
            }
            if (!moving) setTranslationX(-slideW * at); // (a turn or a new size: the same slide, where it belongs)
        }
    }
}
