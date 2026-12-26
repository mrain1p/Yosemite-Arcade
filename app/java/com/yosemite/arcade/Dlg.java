package com.yosemite.arcade;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The app's dialogs, in the redesign's look (Popups board): a card on a dark scrim, rows with icon tiles, radio and
 * tick lists, Cancel and the action side by side. Still a real Dialog window (keyboard, Back, listeners, dismiss and
 * cancel work as before); the Builder has AlertDialog.Builder's method names, so callers didn't change.
 * A controller works like the remote: A presses (or opens the keyboard on a field), B is Back.
 */
final class Dlg extends Dialog {

    static final int DISC_NONE = 0, DISC_DANGER = 1, DISC_WARN = 2;

    /** Buttons whose label starts like this lose something: drawn red (buttons only, never list rows). */
    private static final Pattern DANGER = Pattern.compile("^(Reset|Remove|Sign out|Quit without saving|Forget|End the party)");

    private static final List<Dlg> SHOWING = new ArrayList<>();

    /**
     * The newest dialog on screen over this screen (null: over any of ours), or null. A dialog left open on a screen
     * further back doesn't count, and one whose screen was closed under it (Android removes its window without
     * telling it) is forgotten.
     */
    static Dlg topFor(Activity a) {
        for (int i = SHOWING.size() - 1; i >= 0; i--) {
            Dlg d = SHOWING.get(i);
            if (d.owner != null && !Ui.alive(d.owner)) { SHOWING.remove(i); continue; }
            if (d.isShowing() && (a == null || d.owner == null || d.owner == a)) return d;
        }
        return null;
    }

    private final FrameLayout root;
    private final Activity owner;
    private boolean cancelable = true;
    private View first, card;
    private boolean cornerCard, arrived;
    private boolean settle, outsideCloses = true; // Builder.setSettle / setOutsideCloses
    private long shownAt;
    private boolean held, saidHeld;
    private final TextView[] buttons = new TextView[3]; // positive, negative, neutral

    private Dlg(Context c) {
        super(c, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        owner = c instanceof Activity ? (Activity) c : null;
        Window w = getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
            w.setWindowAnimations(R.style.PopMotion); // (0 on a window: shown and gone at once, a pop-up put up again in place of itself)
        }
        root = Device.touch(c) ? new SheetRoot(c, w) : new FrameLayout(c);
        root.setBackgroundColor(Look.SCRIM);
        root.setOnClickListener(v -> { if (cancelable && outsideCloses) cancel(); }); // a tap on the dark around the card
        root.setFocusable(false);
        root.setClipChildren(false);
        if (owner != null) root.setSystemUiVisibility(owner.getWindow().getDecorView().getSystemUiVisibility());
        Device.edges(w); // on a phone or tablet: the whole display, like the screen under it
        setContentView(root);
    }

    /**
     * On a phone or tablet, the scrim the card sits on lays it out for the way the screen is held. Over a screen that
     * turns, held upright (narrow, Device.formFor), the card is a sheet along the bottom, full width, its top corners
     * round, a handle on it, at most 88% of the height (the middle scrolls), sliding up as it opens; otherwise the
     * centred card. Decided each time it is measured, so a dialog open while the phone turns changes by itself.
     * A sheet with a text field rides on the keyboard itself (Android's pan is off for it); a card pans as before.
     */
    static final class SheetRoot extends FrameLayout {
        private final Window win;
        private View card, handle;
        private Drawable cardBg, sheetBg;
        private int cardW, cardTop, cardBottom, cardEnd, cardGravity, pad = -1;
        private boolean sheet, laidOut, slide, field;
        private final android.view.ViewTreeObserver.OnGlobalLayoutListener keys = this::keyboard;

        SheetRoot(Context c, Window win) {
            super(c);
            this.win = win;
        }

        void card(View box, FrameLayout.LayoutParams lp, boolean field) {
            card = box;
            this.field = field;
            cardBg = box.getBackground();
            cardW = lp.width;
            cardTop = lp.topMargin;
            cardBottom = lp.bottomMargin;
            cardEnd = lp.rightMargin;
            cardGravity = lp.gravity;
            Context c = getContext();
            float r = Look.px(c, 28);
            GradientDrawable g = new GradientDrawable();
            g.setColor(Look.CARD);
            g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            sheetBg = g;
            handle = new View(c);
            handle.setBackground(Look.round(c, Look.DEEP, 4));
            handle.setVisibility(GONE);
            LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(Look.px(c, 72), Look.px(c, 8));
            hl.gravity = Gravity.CENTER_HORIZONTAL;
            hl.bottomMargin = Look.px(c, 16);
            hl.topMargin = -Look.px(c, 6);
            if (box instanceof LinearLayout) ((LinearLayout) box).addView(handle, 0, hl);
        }

        @Override protected void onMeasure(int w, int h) {
            if (card != null) {
                float k = Device.sheetK(getContext()); // (over an upright game too)
                boolean narrow = k > 0 && Device.formFor(MeasureSpec.getSize(w) / k) == Device.NARROW;
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) card.getLayoutParams();
                if (narrow) {
                    lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                    lp.gravity = Gravity.BOTTOM;
                    lp.topMargin = MeasureSpec.getSize(h) * 12 / 100; // at most 88% of the height
                    lp.bottomMargin = 0;
                    lp.rightMargin = 0;
                } else {
                    lp.width = cardW;
                    lp.gravity = cardGravity;
                    lp.topMargin = cardTop;
                    lp.bottomMargin = cardBottom;
                    lp.rightMargin = cardEnd;
                }
                if (narrow != sheet) {
                    sheet = narrow;
                    card.setBackground(narrow ? sheetBg : cardBg);
                    handle.setVisibility(narrow ? VISIBLE : GONE);
                    // slides up as it opens, unless shown with no animation (a sheet put up again in place of itself)
                    if (narrow && !laidOut) slide = win == null || win.getAttributes().windowAnimations != 0;
                    if (field) post(this::softInput);
                }
            }
            super.onMeasure(w, h);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            laidOut = true;
            if (slide && card != null) {
                slide = false;
                card.setTranslationY(card.getHeight());
                card.animate().translationY(0).setDuration(200).setInterpolator(Look.EASE).start();
            }
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (field) getViewTreeObserver().addOnGlobalLayoutListener(keys);
        }

        @Override protected void onDetachedFromWindow() {
            getViewTreeObserver().removeOnGlobalLayoutListener(keys);
            super.onDetachedFromWindow();
        }

        /** A sheet lifts itself over the keyboard; a card leaves it to Android's pan. */
        private void softInput() {
            if (win != null) win.setSoftInputMode(sheet ? WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                    : WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
            keyboard();
        }

        private void keyboard() {
            int p = sheet ? Device.keyboardHeight(this) : 0;
            if (p == pad) return;
            pad = p;
            setPadding(0, 0, 0, p);
        }
    }

    /** The scrim the card sits on (a toast shown while the dialog is up goes here). */
    FrameLayout root() { return root; }

    @Override public void setCancelable(boolean b) {
        cancelable = b;
        super.setCancelable(b);
    }

    /** The button with id android.R.id.button1 / 2 / 3 for BUTTON_POSITIVE / NEGATIVE / NEUTRAL, or null. */
    View getButton(int which) {
        int i = index(which);
        return i < 0 ? null : buttons[i];
    }

    private static int index(int which) {
        return which == DialogInterface.BUTTON_POSITIVE ? 0 : which == DialogInterface.BUTTON_NEGATIVE ? 1 : which == DialogInterface.BUTTON_NEUTRAL ? 2 : -1;
    }

    @Override protected void onStart() {
        shownAt = android.os.SystemClock.uptimeMillis();
        super.onStart();
        SHOWING.remove(this);
        SHOWING.add(this);
        arrive();
        // the first focus now, so a caller's requestFocus() right after show() still wins
        if (first != null) first.requestFocus();
        root.post(() -> { if (first != null && root.findFocus() == null) first.requestFocus(); });
        // a toast that is up stays readable above the dialog (once show() has finished: until then it isn't "showing")
        root.post(() -> Toasts.reattach(owner));
    }

    /**
     * How it arrives (Motion): the dark fades in and the card grows the last bit; a corner card rises into its corner;
     * a phone's sheet slides up by itself (SheetRoot) and only fades. Once, and not for a window shown with no
     * animation (one put up again in place of itself).
     */
    private void arrive() {
        Window w = getWindow();
        if (arrived || card == null || w == null || w.getAttributes().windowAnimations == 0) return;
        arrived = true;
        boolean tv = !(root instanceof SheetRoot);
        Motion.dialogIn(root.getBackground(), card, tv && !cornerCard, tv && cornerCard);
    }

    @Override protected void onStop() {
        SHOWING.remove(this);
        super.onStop();
        Toasts.reattach(owner);
        PlayingWatch.dialogClosed();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (settle) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) held = !Hands.settled(e.getDownTime(), shownAt);
            if (held) { heldOnce(); return true; } // the whole touch: no press, no close
        }
        return super.dispatchTouchEvent(e);
    }

    private void heldOnce() {
        if (saidHeld) return;
        saidHeld = true;
        DebugLog.add(getContext(), DebugLog.EVENT, "Dialog: a press that began as it came up was let go");
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        // a press that began before it settled (a thumb or a controller's A still down as the game ended) is let go
        if (settle && !Hands.settled(e.getDownTime(), shownAt)) { heldOnce(); return true; }
        UiSounds.key(getContext(), getWindow(), e);
        // a controller works here like the remote: A presses (or types in a field), B is Back
        if (PadBridge.isFromController(e.getDevice(), e.getSource())) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_BUTTON_A || k == KeyEvent.KEYCODE_BUTTON_B) {
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    if (k == KeyEvent.KEYCODE_BUTTON_B) { if (cancelable) cancel(); }
                    else Ui.press(getCurrentFocus());
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    /** "Reset everything?": Cancel first and focused; danger: the action red, with the "!" disc. */
    static Dlg confirm(Context c, String title, String body, String cancel, String action, boolean danger, final Runnable onAction) {
        Builder b = new Builder(c, title).setMessage(body).setNegativeButton(cancel, null)
                .setPositiveButton(action, (d, w) -> { if (onAction != null) onAction.run(); });
        if (danger) b.setDanger(DialogInterface.BUTTON_POSITIVE);
        return b.show();
    }

    // ---- builder ----------------------------------------------------------------------------------------------

    /** The main button's words for a tick list: count = how many are ticked, only = the one ticked name (else null). */
    interface Picked { CharSequence label(int count, String only); }

    /** "Invite" · "Invite Sam" · "Invite 3 people" (a long name is counted, not written: the button is one line). */
    static String pickedWords(String verb, int count, String only) {
        if (count <= 0) return verb;
        if (count == 1) return verb + " " + (only != null && only.length() <= 12 ? only : "1 person");
        return verb + " " + count + " people";
    }

    static final class Builder {
        private final Context c;
        private CharSequence title, subtitle, message, coverSub, coverPill, retryText, retryCount;
        private View view;
        private boolean viewFirst;
        private CharSequence[] items, notes;
        private Icons.Icon[] icons;
        private DialogInterface.OnClickListener itemsListener;
        private int mode; // 0 plain, 1 radio, 2 tick
        private int checked = -1;
        private boolean[] ticks;
        private boolean people;        // tick rows that are people: setPeople
        private DialogInterface.OnClickListener personClick; // people rows that open instead: setPeopleMenu
        private CharSequence[] lines;  // the quieter line under each person's name
        private Picked picked;         // the main button's words follow the ticks
        private DialogInterface.OnMultiChoiceClickListener tickListener;
        private final CharSequence[] labels = new CharSequence[3];
        private final DialogInterface.OnClickListener[] clicks = new DialogInterface.OnClickListener[3];
        private final boolean[] danger = new boolean[3];
        private boolean cancelable = true, primaryFirst, corner, busy;
        private boolean settle, outsideCloses = true;
        private final java.util.Set<Integer> dangerItems = new java.util.HashSet<>();
        private int disc = -1;
        private float retryProgress;
        private Drawable cover;
        private String okWord, backWord;
        private DialogInterface.OnCancelListener onCancel;
        private DialogInterface.OnDismissListener onDismiss;
        private DialogInterface.OnKeyListener onKey;

        Builder(Context c, CharSequence title) { this.c = c; this.title = title; }

        Builder setTitle(CharSequence t) { title = t; return this; }
        Builder setMessage(CharSequence m) { message = m; return this; }
        Builder setView(View v) { view = v; return this; }

        /** A plain list: the listener, then the dialog closes. */
        Builder setItems(CharSequence[] items, DialogInterface.OnClickListener l) { return setItems(items, null, l); }

        /** Rows with icon tiles. */
        Builder setItems(CharSequence[] items, Icons.Icon[] icons, DialogInterface.OnClickListener l) {
            this.items = items; this.icons = icons; itemsListener = l; mode = 0; return this;
        }

        /** Plain rows: a quiet note at each row's right end ("in 2 of yours"); null entries have none. */
        Builder setItemNotes(CharSequence[] notes) { this.notes = notes; return this; }

        /** A radio list: the dialog stays open (the listener closes it if it wants). */
        Builder setSingleChoiceItems(CharSequence[] items, int checked, DialogInterface.OnClickListener l) {
            this.items = items; this.checked = checked; itemsListener = l; mode = 1; return this;
        }

        /** A tick list: checked[] is updated before the listener is told. */
        Builder setMultiChoiceItems(CharSequence[] items, boolean[] checked, DialogInterface.OnMultiChoiceClickListener l) {
            this.items = items; ticks = checked; tickListener = l; mode = 2; return this;
        }

        /**
         * People to pick from, several at once: each row a face, the name and a quieter line under it (what they are
         * doing; null entries have none), the tick at the row's end, a ticked row in the chosen fill. checked[] is
         * updated before the listener is told, as setMultiChoiceItems does.
         */
        Builder setPeople(String[] names, CharSequence[] lines, boolean[] checked, DialogInterface.OnMultiChoiceClickListener l) {
            items = names; this.lines = lines; ticks = checked; tickListener = l; mode = 2; people = true; return this;
        }

        /**
         * People to open, one at a time: the same rows without a tick; on[i] puts a green dot at the row's end (they
         * are on now). A press tells the listener which one; the dialog stays up until the listener closes it.
         */
        Builder setPeopleMenu(String[] names, CharSequence[] lines, boolean[] on, DialogInterface.OnClickListener l) {
            items = names; this.lines = lines; ticks = on; personClick = l; mode = 2; people = true; return this;
        }

        /** The main button's words follow the ticks ("Invite Sam", "Invite 2 people"); with nobody ticked it is dimmed. */
        Builder setPickedLabel(Picked p) { picked = p; return this; }

        Builder setPositiveButton(CharSequence label, DialogInterface.OnClickListener l) { labels[0] = label; clicks[0] = l; return this; }
        Builder setNegativeButton(CharSequence label, DialogInterface.OnClickListener l) { labels[1] = label; clicks[1] = l; return this; }
        Builder setNeutralButton(CharSequence label, DialogInterface.OnClickListener l) { labels[2] = label; clicks[2] = l; return this; }
        Builder setCancelable(boolean b) { cancelable = b; return this; }
        Builder setOnCancelListener(DialogInterface.OnCancelListener l) { onCancel = l; return this; }
        Builder setOnDismissListener(DialogInterface.OnDismissListener l) { onDismiss = l; return this; }
        /** Runs after the dialog's own controller handling. */
        Builder setOnKeyListener(DialogInterface.OnKeyListener l) { onKey = l; return this; }

        /** A quieter line under the title. */
        Builder setSubtitle(CharSequence s) { subtitle = s; return this; }
        /** That button loses something: red. */
        Builder setDanger(int which) { int i = index(which); if (i >= 0) danger[i] = true; return this; }
        /** That row loses something: red text and icon (more than one row may). */
        Builder setDangerItem(int index) { if (index >= 0) dangerItems.add(index); return this; }
        /** Recovery dialogs: the action first and focused (Reconnect | Save and quit). */
        Builder setPrimaryFirst(boolean b) { primaryFirst = b; return this; }
        Builder setDisc(int kind) { disc = kind; return this; }
        /** A cover header: the game's box art, a line under the title, a green pill. */
        Builder setCover(Drawable cover, CharSequence sub, CharSequence greenPill) { this.cover = cover; coverSub = sub; coverPill = greenPill; return this; }
        /** "Trying again by itself" with a progress track and "2 of 3". */
        Builder setRetry(CharSequence text, float progress, CharSequence count) { retryText = text; retryProgress = progress; retryCount = count; return this; }
        /** The words after OK and Back in the footer (shown when there are no buttons). */
        Builder setFooter(String okWord, String backWord) { this.okWord = okWord; this.backWord = backWord; return this; }
        /**
         * A corner card (bottom right, the design's corner-card place) instead of the centred one, with no scrim on a
         * TV: a decision about what comes next that leaves the screen under it in view. Upright on a phone it is the
         * usual sheet along the bottom.
         */
        Builder setCorner(boolean b) { corner = b; return this; }
        /** It is waiting for something ("Checking…", "Looking for it…"): a line that keeps moving says so. */
        Builder setBusy(boolean b) { busy = b; return this; }
        /** The view sits above the list rows instead of under them (a row of quick reactions). */
        Builder setViewFirst(boolean b) { viewFirst = b; return this; }
        /** Presses that began before it had stood ARRIVE_MS + GRACE_MS are let go (Hands.settled): touch and keys. */
        Builder setSettle(boolean b) { settle = b; return this; }
        /** False: a tap on the dark around it doesn't close it (Back and its buttons still do). */
        Builder setOutsideCloses(boolean b) { outsideCloses = b; return this; }

        Dlg show() {
            Dlg d = create();
            // (asked for from a background answer after the screen closed: a window can't be shown on it any more)
            if (c instanceof Activity && !Ui.alive((Activity) c)) return d;
            d.show();
            return d;
        }

        private int px(float v) { return Look.px(c, v); }

        private TextView text(CharSequence s, float size, int color, int weight) {
            TextView t = new TextView(c);
            t.setText(s);
            t.setTextColor(color);
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(Look.text(c, size)));
            t.setIncludeFontPadding(false);
            t.setTypeface(Look.font(weight));
            return t;
        }

        private GradientDrawable round(int color, float r) { return Look.round(c, color, r); }

        Dlg create() {
            final Dlg d = new Dlg(c);
            if (picked != null && labels[0] != null) labels[0] = pickedNow(); // before the buttons are measured
            d.setCancelable(cancelable);
            d.settle = settle;
            d.outsideCloses = outsideCloses;
            if (onCancel != null) d.setOnCancelListener(onCancel);
            if (onDismiss != null) d.setOnDismissListener(onDismiss);
            if (onKey != null) d.setOnKeyListener(onKey);
            for (int i = 0; i < 3; i++) if (labels[i] != null && DANGER.matcher(labels[i]).find()) danger[i] = true;
            boolean anyButton = labels[0] != null || labels[1] != null || labels[2] != null;
            boolean anyDanger = (labels[0] != null && danger[0]) || (labels[2] != null && danger[2]) || (labels[1] != null && danger[1]);
            int discKind = disc >= 0 ? disc : anyDanger && message != null && cover == null ? DISC_DANGER : DISC_NONE;
            int in = Look.insetDlg(c);

            LinearLayout box = new LinearLayout(c);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setClipChildren(false);
            box.setClipToPadding(false);
            box.setClickable(true); // taps on the card don't reach the scrim
            box.setFocusable(false);
            GradientDrawable bg = round(Look.CARD, 26);
            bg.setStroke(Math.max(1, px(1)), Look.KEY);
            box.setBackground(bg);
            box.setElevation(px(30));
            box.setPadding(px(24), px(mode == 1 ? 20 : 24), px(24), px(24));

            // ---- header
            if (cover != null) {
                LinearLayout head = new LinearLayout(c);
                head.setGravity(Gravity.CENTER_VERTICAL);
                head.setPadding(0, 0, 0, px(16));
                ImageView art = new ImageView(c);
                art.setImageDrawable(cover);
                art.setScaleType(ImageView.ScaleType.CENTER_CROP);
                art.setClipToOutline(true);
                art.setBackground(round(Look.RAISED, 12));
                art.setElevation(px(8));
                head.addView(art, new LinearLayout.LayoutParams(px(86), px(120)));
                LinearLayout lines = new LinearLayout(c);
                lines.setOrientation(LinearLayout.VERTICAL);
                TextView t = text(title, 28, Look.TEXT, 700);
                Look.lineHeight(t, 1.15f);
                lines.addView(t);
                if (coverSub != null) {
                    TextView s = text(coverSub, 17, Look.MUTED, 400);
                    s.setPadding(0, px(5), 0, 0);
                    lines.addView(s);
                }
                if (coverPill != null) {
                    TextView p = text(coverPill, 17, Look.GREEN, 700);
                    p.setGravity(Gravity.CENTER_VERTICAL);
                    p.setSingleLine(true);
                    p.setCompoundDrawables(Icons.draw(Icons.I.STREAM, Look.GREEN, px(16)), null, null, null);
                    p.setCompoundDrawablePadding(px(6));
                    p.setPadding(px(12), 0, px(12), 0);
                    p.setBackground(round(Look.GREEN_BG, 15));
                    LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(30));
                    pl.topMargin = px(10);
                    lines.addView(p, pl);
                }
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                ll.leftMargin = px(18);
                head.addView(lines, ll);
                box.addView(head);
            } else if (title != null && title.length() > 0) {
                LinearLayout head = new LinearLayout(c);
                head.setGravity(Gravity.CENTER_VERTICAL);
                if (discKind != DISC_NONE) {
                    View disc;
                    if (discKind == DISC_DANGER) {
                        TextView bang = text("!", 32, Look.RED, 800);
                        bang.setGravity(Gravity.CENTER);
                        disc = bang;
                        disc.setBackground(Look.oval(Look.RED_BG));
                    } else {
                        ImageView wifi = new ImageView(c);
                        wifi.setImageDrawable(Icons.draw(Icons.I.WIFI, Look.AMBER));
                        wifi.setPadding(px(16), px(16), px(16), px(16));
                        wifi.setBackground(Look.oval(Look.AMBER_BG));
                        disc = wifi;
                    }
                    LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(px(64), px(64));
                    dl.rightMargin = px(18);
                    head.addView(disc, dl);
                }
                LinearLayout lines = new LinearLayout(c);
                lines.setOrientation(LinearLayout.VERTICAL);
                TextView t = text(title, mode == 1 ? 26 : 28, Look.TEXT, 700);
                Look.lineHeight(t, 1.15f);
                if (mode == 1) t.setPadding(px(6), 0, px(6), 0);
                lines.addView(t);
                if (subtitle != null) {
                    TextView s = text(subtitle, 17, Look.MUTED, 400);
                    if (mode == 1) s.setPadding(px(6), px(4), px(6), px(12));
                    else s.setPadding(0, px(5), 0, 0);
                    lines.addView(s);
                }
                head.addView(lines, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                box.addView(head);
            }

            // ---- the scrolling middle: message, rows or the caller's view
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setClipChildren(false);
            col.setClipToPadding(false);
            if (message != null) {
                boolean confirm = items == null && view == null && anyButton;
                TextView m = text(message, confirm ? 19 : 21, Look.MUTED, 400);
                Look.lineHeight(m, 1.45f);
                m.setPadding(0, px(14), 0, items != null ? px(10) : 0);
                col.addView(m);
            }
            final List<View> rows = new ArrayList<>();
            if (view != null && viewFirst) {
                if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
                col.addView(view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            if (items != null) {
                if (title != null && message == null && mode != 1) col.setPadding(0, px(14) - in, 0, 0);
                if (mode == 1) col.setPadding(0, px(4), 0, 0);
                for (int i = 0; i < items.length; i++) {
                    View r = row(d, i, rows);
                    LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0) rl.topMargin = -2 * in; // rows touch: their rings overlap (the focused one on top)
                    col.addView(r, rl);
                    rows.add(r);
                }
            }
            if (view != null && !viewFirst) {
                if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
                col.addView(view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            if (retryText != null) col.addView(retryLine());
            if (busy) col.addView(busyLine());
            ScrollView sv = new ScrollView(c);
            sv.setVerticalScrollBarEnabled(false);
            sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            sv.setFadingEdgeLength(0);
            sv.setClipChildren(false);
            sv.setFillViewport(false);
            sv.setFocusable(false); // (a ScrollView takes focus itself when it holds nothing focusable: Up from Cancel went nowhere)
            sv.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            // weight: the middle shrinks (and scrolls) when the dialog would be taller than the screen
            LinearLayout.LayoutParams svl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
            box.addView(sv, svl);

            int width = view != null ? 800 : 560;

            // ---- buttons, or the footer
            View primary = null, firstButton = null;
            if (anyButton) {
                LinearLayout bar = new LinearLayout(c);
                bar.setClipChildren(false);
                bar.setClipToPadding(false);
                bar.setPadding(0, px(28) - in, 0, 0); // (the answers stand clear of the words above them)
                int[] order = primaryFirst ? new int[]{0, 2, 1} : new int[]{1, 2, 0};
                // side by side when every label fits its share of the width, else one under the other
                int n = 0;
                for (int i : order) if (labels[i] != null) n++;
                // (upright on a phone the sheet is the window's width, which may be less than the card's)
                int fitW = Look.narrow(c) ? Math.min(width, (int) Look.dw(c)) : width;
                float room = (px(fitW) - 2 * px(24) - (n - 1) * (px(14) - 2 * in)) / (float) n - 2 * (px(10) + in);
                android.graphics.Paint pt = new android.graphics.Paint();
                pt.setTypeface(Look.font(700));
                pt.setTextSize(px(20));
                boolean stack = false;
                for (int i : order) if (labels[i] != null && pt.measureText(labels[i].toString()) > room) stack = true;
                if (stack) bar.setOrientation(LinearLayout.VERTICAL);
                float bh = Look.narrow(c) ? Look.HAND_N : 60; // upright on a phone: buttons a thumb can hit
                for (int i : order) {
                    if (labels[i] == null) continue;
                    TextView b = button(d, i);
                    boolean alone = n == 1 && !Look.narrow(c); // one answer: a button in the middle, not a bar across the card
                    LinearLayout.LayoutParams bl = stack
                            ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(bh) + 2 * in)
                            : alone ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(bh) + 2 * in)
                            : new LinearLayout.LayoutParams(0, px(bh) + 2 * in, 1);
                    if (alone && !stack) { b.setMinimumWidth(px(200) + 2 * in); bar.setGravity(Gravity.CENTER_HORIZONTAL); }
                    if (bar.getChildCount() > 0) { if (stack) bl.topMargin = px(14) - 2 * in; else bl.leftMargin = px(14) - 2 * in; }
                    bar.addView(b, bl);
                    d.buttons[i] = b;
                    if (firstButton == null) firstButton = b;
                    if (i == 0) primary = b;
                }
                box.addView(bar);
                relabel(d);
            } else if (items != null && Device.tv(c)) { // by finger a row is tapped and Back is the phone's: no legend
                String ok = okWord != null ? okWord : mode == 1 ? "Pick" : mode == 2 ? "Tick" : "Choose";
                String back = backWord != null ? backWord : mode == 1 ? "Keep as it is" : mode == 2 ? "Save and close" : "Close";
                LinearLayout foot = new LinearLayout(c);
                foot.setGravity(Gravity.CENTER_VERTICAL);
                foot.setPadding(px(8), px(16), 0, 0);
                foot.addView(footItem("OK", ok));
                View second = footItem("Back", back);
                LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                sl.leftMargin = px(28);
                foot.addView(second, sl);
                box.addView(foot);
            }
            // Down from the last row goes to the action (not the nearer Cancel or New collection…)
            View down = primary != null ? primary : firstButton;
            if (down != null && !rows.isEmpty()) rows.get(rows.size() - 1).setNextFocusDownId(down.getId());

            // ---- the first focus: a form's first field, else the list (its checked row), else the first button
            View firstField = null;
            if (view != null) {
                ArrayList<View> fs = new ArrayList<>();
                view.addFocusables(fs, View.FOCUS_DOWN);
                if (!fs.isEmpty()) firstField = fs.get(0);
            }
            View firstRow = rows.isEmpty() ? null : rows.get(mode == 1 && checked >= 0 && checked < rows.size() ? checked : 0);
            d.first = firstField != null ? firstField : firstRow != null ? firstRow : firstButton;

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(width), ViewGroup.LayoutParams.WRAP_CONTENT,
                    corner ? Gravity.BOTTOM | Gravity.END : Gravity.CENTER);
            lp.topMargin = px(60);
            lp.bottomMargin = px(60);
            if (corner) { // where the corner cards sit (PlayingWatch): the same margin, on the notices' line
                lp.rightMargin = px(Look.safeX(c, 48));
                lp.bottomMargin = px(Look.noticeBottom(c));
                if (Device.tv(c)) d.root.setBackgroundColor(0);
            }
            d.root.addView(box, lp);
            d.card = box;
            d.cornerCard = corner;
            if (d.root instanceof SheetRoot) ((SheetRoot) d.root).card(box, lp, hasField(view));
            return d;
        }

        private static boolean hasField(View v) {
            if (v instanceof android.widget.EditText) return true;
            if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) if (hasField(((ViewGroup) v).getChildAt(i))) return true;
            return false;
        }

        private View footItem(String key, String word) {
            LinearLayout item = new LinearLayout(c);
            item.setGravity(Gravity.CENTER_VERTICAL);
            TextView k = text(key, 17, Look.TEXT, 700);
            k.setGravity(Gravity.CENTER);
            k.setPadding(px(13), 0, px(13), 0);
            k.setMinWidth(px(32));
            k.setBackground(round(Look.KEY, 12));
            LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(32));
            kl.rightMargin = px(8);
            item.addView(k, kl);
            item.addView(text(word, 17, Look.MUTED, 400));
            return item;
        }

        /** A track with a short piece of the accent sliding along it, over and over: something is being waited for. */
        private View busyLine() {
            final FrameLayout track = new FrameLayout(c);
            track.setBackground(round(Look.RAISED, 3));
            track.setClipToOutline(true);
            final View piece = new View(c);
            piece.setBackground(round(Look.ACCENT, 3));
            track.addView(piece, new FrameLayout.LayoutParams(px(140), ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(6));
            tl.topMargin = px(20);
            track.setLayoutParams(tl);
            track.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l == or - ol && piece.getTag() != null) return;
                if (piece.getTag() instanceof android.animation.Animator) ((android.animation.Animator) piece.getTag()).cancel(); // (a new width: one slide, not two)
                piece.setTag(Boolean.TRUE);
                if (!Motion.on(c)) { piece.setTranslationX((r - l - px(140)) / 2f); return; } // (no animations: it rests in the middle)
                android.animation.ObjectAnimator slide = android.animation.ObjectAnimator.ofFloat(piece, "translationX", -px(140), r - l);
                slide.setDuration(1200);
                slide.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                slide.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
                slide.start();
                piece.setTag(slide);
            });
            // the slide repeats for ever: it stops when the dialog goes, else it ran on, unseen, a frame at a time
            track.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) { }
                @Override public void onViewDetachedFromWindow(View v) {
                    if (piece.getTag() instanceof android.animation.Animator) ((android.animation.Animator) piece.getTag()).cancel();
                    piece.setTag(null);
                }
            });
            return track;
        }

        private View retryLine() {
            LinearLayout r = new LinearLayout(c);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, px(20), 0, 0);
            r.addView(text(retryText, 17, Look.AMBER, 400));
            View track = new View(c);
            GradientDrawable t = round(Look.RAISED, 3);
            GradientDrawable f = round(Look.AMBER, 3);
            android.graphics.drawable.ClipDrawable fill = new android.graphics.drawable.ClipDrawable(f, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL);
            fill.setLevel(Math.round(Math.max(0, Math.min(1, retryProgress)) * 10000));
            track.setBackground(new LayerDrawable(new Drawable[]{t, fill}));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, px(6), 1);
            tl.leftMargin = px(12);
            r.addView(track, tl);
            if (retryCount != null) {
                TextView n = text(retryCount, 17, Look.AMBER, 400);
                LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                nl.leftMargin = px(12);
                r.addView(n, nl);
            }
            return r;
        }

        private TextView button(final Dlg d, final int i) {
            final int which = i == 0 ? DialogInterface.BUTTON_POSITIVE : i == 1 ? DialogInterface.BUTTON_NEGATIVE : DialogInterface.BUTTON_NEUTRAL;
            int color;
            Drawable face;
            if (danger[i]) { color = Look.RED; face = Look.outline(c, Look.RED, LibraryUi.PILL, 2); }
            else if (i == 0) { color = Look.WHITE; face = new Look.PrimaryDrawable(c, px(LibraryUi.PILL)); }
            else { color = Look.TEXT; face = round(Look.RAISED, LibraryUi.PILL); }
            TextView b = text(labels[i], 20, color, 700);
            b.setId(i == 0 ? android.R.id.button1 : i == 1 ? android.R.id.button2 : android.R.id.button3);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setEllipsize(TextUtils.TruncateAt.END);
            int in = Look.insetDlg(c);
            b.setPadding(px(10) + in, 0, px(10) + in, 0);
            b.setBackground(Look.controlDlg(c, face, LibraryUi.PILL));
            b.setOutlineProvider(null);
            b.setFocusable(true);
            b.setClickable(true);
            Look.lift(b, 1f); // no scale in dialogs: the ring only (and on top of its neighbour)
            final DialogInterface.OnClickListener l = clicks[i];
            b.setOnClickListener(v -> {
                if (l != null) l.onClick(d, which);
                d.dismiss();
            });
            return b;
        }

        /** The main button's words for the ticks as they are. */
        private CharSequence pickedNow() {
            int n = 0;
            String only = null;
            for (int i = 0; ticks != null && i < ticks.length; i++) if (ticks[i]) { n++; only = String.valueOf(items[i]); }
            return picked.label(n, n == 1 ? only : null);
        }

        /** After a tick: the main button says who is picked, and is dimmed while nobody is. */
        private void relabel(Dlg d) {
            if (picked == null || d.buttons[0] == null) return;
            d.buttons[0].setText(pickedNow());
            boolean any = false;
            for (int i = 0; ticks != null && i < ticks.length; i++) any |= ticks[i];
            d.buttons[0].setAlpha(any ? 1f : .5f);
        }

        /** A person's row as it is ticked or not: the chosen fill and lavender name, the round tick at its end. */
        private void personLook(LinearLayout r, TextView name, ImageView mark, boolean on) {
            int fill = LibraryUi.onFill();
            r.setBackground(Look.control(c, round(on ? fill : 0, 16), round(on ? Look.blend(fill, Look.LAVENDER, .12f) : Look.RAISED, 16),
                    16, Look.CARD, px(3), px(3)));
            // a new background on the row that has the focus starts its fade before the view is its callback, and
            // then never ends it: the ring stayed away (seen on the TV emulator, 2026-12-26). So no fade here.
            // (Recolouring the old background's faces does nothing: a state list draws copies of them.)
            r.getBackground().jumpToCurrentState();
            name.setTextColor(on ? Look.LAVENDER : Look.TEXT);
            name.setTypeface(Look.font(on ? 700 : 500));
            mark.setImageDrawable(tickRound(on));
        }

        /** A person to tick: face, name over a quieter line, the tick at the end. */
        private View personRow(final Dlg d, final int i) {
            int in = Look.insetDlg(c);
            final LinearLayout r = new LinearLayout(c);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setFocusable(true);
            r.setClickable(true);
            r.setMinimumHeight(px(Look.narrow(c) ? Math.max(72, Look.HAND_N) : 72) + 2 * in);
            r.setPadding(px(14) + in, px(8) + in, px(18) + in, px(8) + in);
            r.setOutlineProvider(null);
            String n = String.valueOf(items[i]);
            TextView face = text(n.trim().isEmpty() ? "?" : n.trim().substring(0, 1).toUpperCase(java.util.Locale.ROOT), 20, Look.WHITE, 700);
            face.setGravity(Gravity.CENTER);
            face.setBackground(Look.oval(Look.face(n)));
            r.addView(face, new LinearLayout.LayoutParams(px(46), px(46)));
            LinearLayout words = new LinearLayout(c);
            words.setOrientation(LinearLayout.VERTICAL);
            final TextView name = text(n, 21, Look.TEXT, 500);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            words.addView(name);
            CharSequence line = lines != null && i < lines.length ? lines[i] : null;
            if (line != null && line.length() > 0) {
                TextView l = text(line, 17, Look.MUTED, 400);
                l.setSingleLine(true);
                l.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ll.topMargin = px(3);
                words.addView(l, ll);
            }
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            wl.leftMargin = px(16);
            r.addView(words, wl);
            final ImageView mark = new ImageView(c);
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(px(28), px(28));
            ml.leftMargin = px(16);
            r.addView(mark, ml);
            if (personClick != null) { // a row that opens: no tick, a green dot for someone who is on now
                boolean here = ticks != null && i < ticks.length && ticks[i];
                ml.width = ml.height = px(12);
                mark.setLayoutParams(ml);
                mark.setImageDrawable(here ? Look.oval(Look.GREEN) : null);
                r.setBackground(Look.control(c, Look.round(c, Look.CARD, 16), 16));
                Look.lift(r, 1f);
                r.setOnClickListener(v -> personClick.onClick(d, i));
                return r;
            }
            personLook(r, name, mark, ticks != null && i < ticks.length && ticks[i]);
            Look.lift(r, 1f);
            r.setOnClickListener(v -> {
                if (ticks == null || i >= ticks.length) return;
                ticks[i] = !ticks[i];
                personLook(r, name, mark, ticks[i]);
                if (tickListener != null) tickListener.onClick(d, i, ticks[i]);
                relabel(d);
            });
            return r;
        }

        /** 28 px round tick: not ticked, an outline (2 px DIM); ticked, a green disc with the dark check. */
        private Drawable tickRound(boolean on) {
            GradientDrawable g = Look.oval(on ? Look.GREEN : 0);
            if (!on) {
                g.setStroke(px(2), Look.DIM);
                return g;
            }
            LayerDrawable l = new LayerDrawable(new Drawable[]{g, Icons.draw(Icons.I.CHECK, Look.GREEN_TEXT)});
            l.setLayerInset(1, px(5), px(5), px(5), px(5));
            return l;
        }

        /** One list row: plain (icon tile, listener then close), radio or tick. */
        private View row(final Dlg d, final int i, final List<View> rows) {
            if (people) return personRow(d, i);
            int in = Look.insetDlg(c);
            final boolean red = dangerItems.contains(i);
            final LinearLayout r = new LinearLayout(c);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setFocusable(true);
            r.setClickable(true);
            float h = mode == 0 ? 62 : 54;
            if (Look.narrow(c)) h = Math.max(h, Look.HAND_N); // upright on a phone: a row a thumb can hit
            r.setMinimumHeight(px(h) + 2 * in);
            r.setPadding(px(18) + in, px(4) + in, px(18) + in, px(4) + in);
            r.setBackground(Look.control(c, new GradientDrawable(), round(Look.RAISED, 16), 16, Look.CARD, px(3), px(3)));
            r.setOutlineProvider(null);
            final ImageView mark;
            final ImageView tile;
            final Icons.Icon icon = mode == 0 && icons != null && i < icons.length ? icons[i] : null;
            if (mode == 1 || mode == 2) {
                mark = new ImageView(c);
                mark.setImageDrawable(mode == 1 ? radio(i == checked) : tick(ticks != null && i < ticks.length && ticks[i]));
                r.addView(mark, new LinearLayout.LayoutParams(px(26), px(26)));
                tile = null;
            } else if (icon != null) {
                tile = new ImageView(c);
                tile.setImageDrawable(Icons.draw(icon, red ? Look.RED : Look.LAVENDER));
                tile.setPadding(px(9), px(9), px(9), px(9));
                tile.setBackground(round(Look.RAISED, 12));
                r.addView(tile, new LinearLayout.LayoutParams(px(40), px(40)));
                mark = null;
            } else { mark = null; tile = null; }
            TextView t = text(items[i], mode == 0 ? 22 : 21, red ? Look.RED : Look.TEXT, 400);
            t.setMaxLines(2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (r.getChildCount() > 0) tl.leftMargin = px(16);
            r.addView(t, tl);
            if (mode == 0 && notes != null && i < notes.length && notes[i] != null && notes[i].length() > 0) {
                TextView note = text(notes[i], 17, Look.DIM, 400);
                note.setSingleLine(true);
                LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                nl.leftMargin = px(16);
                r.addView(note, nl);
            }
            // focused: raised fill, ring, no scale; the icon tile turns purple with a white icon
            r.setOnFocusChangeListener((v, has) -> {
                if (tile == null) return;
                tile.setBackground(round(has ? Look.ACCENT : Look.RAISED, 12));
                tile.setImageDrawable(Icons.draw(icon, has ? Look.WHITE : red ? Look.RED : Look.LAVENDER));
            });
            Look.lift(r, 1f);
            r.setOnClickListener(v -> {
                if (mode == 0) {
                    if (itemsListener != null) itemsListener.onClick(d, i);
                    d.dismiss();
                } else if (mode == 1) {
                    checked = i;
                    for (int j = 0; j < rows.size(); j++) {
                        ImageView m = (ImageView) ((LinearLayout) rows.get(j)).getChildAt(0);
                        m.setImageDrawable(radio(j == i));
                    }
                    if (itemsListener != null) itemsListener.onClick(d, i);
                } else {
                    if (ticks != null && i < ticks.length) {
                        ticks[i] = !ticks[i];
                        if (mark != null) mark.setImageDrawable(tick(ticks[i]));
                        if (tickListener != null) tickListener.onClick(d, i, ticks[i]);
                        relabel(d);
                    }
                }
            });
            return r;
        }

        /** 26 px radio: a 3 px ring; checked: green ring and a green dot inside a 5 px card gap. */
        private Drawable radio(boolean on) {
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setColor(0);
            ring.setStroke(px(3), on ? Look.GREEN : Look.RADIO_RING);
            if (!on) return ring;
            LayerDrawable l = new LayerDrawable(new Drawable[]{ring, Look.oval(Look.GREEN)});
            l.setLayerInset(1, px(8), px(8), px(8), px(8));
            return l;
        }

        /**
         * 26 px tick box: not ticked, an outline (2 px DIM); ticked, a green square with a dark check, the colour of the
         * dark words on the green Join button.
         */
        private Drawable tick(boolean on) {
            GradientDrawable g = round(on ? Look.GREEN : 0, 7);
            if (!on) {
                g.setStroke(px(2), Look.DIM);
                return g;
            }
            LayerDrawable l = new LayerDrawable(new Drawable[]{g, Icons.draw(Icons.I.CHECK, Look.GREEN_TEXT)});
            l.setLayerInset(1, px(4), px(4), px(4), px(4));
            return l;
        }
    }
}
