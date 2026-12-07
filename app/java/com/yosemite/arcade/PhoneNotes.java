package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Messages and notices on a phone or tablet's game screen (StreamActivity) and controller screen (PadActivity): the one
 * place they show there, so none ever lies over the controller, its bar or the keyboard (a TV keeps its corner cards
 * and toasts). A see-through strip of a line, two for long words, in free room (where is the screen's:
 * {@link Host#slot}): upright just above the bar (under the picture), sideways at the top in the middle beside the bar.
 * One at a time, for about 4 s, messages before notices ({@link NoteQueue}). While the chat is open nothing shows:
 * lines of the conversation it lists go into its list, the rest wait for it to close. Unread lines of that
 * conversation are a count on the bar's Chat button; a tap on a message's strip opens the chat, or, for a line the chat
 * doesn't list (a private message in a party's game), where it is answered (the game menu's Party tab). A notice's
 * strip takes no touch (a finger goes through it to what is under it) unless it has something to open.
 *
 * Every way in leads here on such a screen: Overlays.notice and every toast (Toasts.place, for a screen that is an
 * {@link Owner}), the game's chat lines and its message and party cards (StreamActivity.card, lineIn), the controller
 * screen's own lines. Main thread.
 */
final class PhoneNotes {

    /** A screen that has the strip: its notes on a phone or tablet, null on a TV. */
    interface Owner {
        PhoneNotes notes();
    }

    /** The screen the strip lies on. Main thread. */
    interface Host {
        /**
         * Where the strip may go now, px in the layer: {left, width, y, BOTTOM or TOP} (y is where its bottom or top
         * edge goes); null while nothing should show (a dialog is up, the game is ending): what waits keeps waiting.
         */
        int[] slot();
        /** The chat is open: lines go into its list only. */
        boolean chatOpen();
        /** A tap on a message's strip: the chat opens (or the game menu's Party tab where there is no bar). */
        void openChat();
        /** The count of unread lines the chat lists changed: the bar's Chat button shows it. */
        void unread(int n);
        /** The conversation the chat lists now (NoteQueue.PARTY or GAME). */
        default int chatConv() { return NoteQueue.GAME; }
        /** A tap on the strip of a line the chat doesn't list: where it is answered. */
        default void openElsewhere() { openChat(); }
    }

    static final int TOP = 0, BOTTOM = 1;
    /** The strip's height for one line, its side padding and its padding above and below (dp; one line: as the bar's buttons are). */
    private static final int HEIGHT_DP = 36, PAD_DP = 16, PAD_V_DP = 8;
    /** The band a one-line strip takes just above the bar upright, with the gap under it (px): others' cameras leave it. */
    static int band(android.content.Context c) { return Ui.dp(c, HEIGHT_DP + 8); }
    /** Long words take a second line, never more. */
    private static final int MOST_LINES = 2;
    /** A strip that just came up takes no tap yet: a finger already on its way was going somewhere else (Hands). */
    private static final long FRESH_MS = 350;

    private final Activity a;
    private final FrameLayout layer;
    private final Host host;
    private final NoteQueue q = new NoteQueue();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable step = this::step;
    private final TextView strip;
    private NoteQueue.Note shown;
    private long shownAt;
    private int unreadSaid = -1;
    private boolean stopped;

    PhoneNotes(Activity a, FrameLayout layer, Host host) {
        this.a = a;
        this.layer = layer;
        this.host = host;
        strip = new TextView(a);
        strip.setTextColor(Look.TEXT);
        strip.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.dp(a, 14));
        strip.setTypeface(Look.font(400));
        strip.setIncludeFontPadding(false);
        strip.setMaxLines(MOST_LINES);
        strip.setEllipsize(TextUtils.TruncateAt.END);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setMinHeight(Ui.dp(a, HEIGHT_DP));
        Look.lineHeight(strip, 1.25f);
        int pad = Ui.dp(a, PAD_DP), padV = Ui.dp(a, PAD_V_DP);
        strip.setPadding(pad, padV, pad, padV);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Look.BADGE_BG);
        bg.setCornerRadius(Ui.dp(a, HEIGHT_DP) / 2f);
        bg.setStroke(Math.max(1, Ui.dp(a, 1)), Look.KEY);
        strip.setBackground(bg);
        strip.setFocusable(false);
        strip.setElevation(Ui.dp(a, 6));
        strip.setVisibility(View.GONE);
        strip.setOnClickListener(v -> tapped());
    }

    // ---- what comes in -------------------------------------------------------------------------------------

    /** A chat line from someone else in the game's own conversation (its room, a private message). */
    void message(String who, String text) { message(who, text, NoteQueue.GAME); }

    /** A chat line from someone else in conv (NoteQueue.PARTY or GAME): in the open chat's list only when it lists conv. */
    void message(String who, String text, int conv) {
        q.message(who, text, conv, SystemClock.uptimeMillis(), host.chatOpen() && host.chatConv() == conv);
        unreadChanged();
        step();
    }

    /** A notice ("Sam joined", "Your mic is on") for about ms. */
    void notice(CharSequence text, long ms) { notice(text, ms, false, null); }

    /** warn: something to know (amber words); tap: what a tap on it opens, or null (taps go through it). */
    void notice(CharSequence text, long ms, boolean warn, Runnable tap) { notice(text, ms, warn, tap, false); }

    /** A notice about something that changes (kind, e.g. "seat"): a newer one of that kind replaces it, waiting or up. */
    void notice(CharSequence text, long ms, String kind) {
        if (text == null) return;
        q.notice(text.toString(), ms, kind, SystemClock.uptimeMillis());
        step();
    }

    /** keep: it must be seen (said only once, or someone waits for an answer): it never grows old, nor is it lost to a line. */
    void notice(CharSequence text, long ms, boolean warn, Runnable tap, boolean keep) {
        if (text == null) return;
        q.notice(text.toString(), ms, warn, tap, SystemClock.uptimeMillis(), keep);
        step();
    }

    /** The chat opened or closed (the bar's Chat, Back): open, the lines it lists are read and the strip goes. */
    void chat(boolean open) {
        if (open) q.read(host.chatConv());
        unreadChanged();
        step();
    }

    /** The lines were read elsewhere (the game menu's Party tab shows them, and the asks to join it answers). */
    void read() {
        q.read();
        q.answered();
        unreadChanged();
        step();
    }

    /** The screen's layout changed (the phone turned, the bar, the menu, the keyboard): the strip goes where it fits. */
    void place() { step(); }

    /** The screen ends: nothing more shows. */
    void stop() {
        stopped = true;
        main.removeCallbacks(step);
        q.clear();
        hide();
    }

    // ---- showing --------------------------------------------------------------------------------------------

    private void step() {
        main.removeCallbacks(step);
        if (stopped) return;
        long now = SystemClock.uptimeMillis();
        int[] at = host.slot();
        NoteQueue.Note n = q.advance(now, host.chatOpen(), at != null);
        if (n == null) {
            hide();
            if (q.waits() || q.current() != null) main.postDelayed(step, 1000); // (a dialog or the chat is up: look again)
            return;
        }
        if (n != shown) show(n);
        put(at);
        main.postDelayed(step, Math.max(50, q.endsAt() - now));
    }

    private void show(NoteQueue.Note n) {
        shown = n;
        shownAt = SystemClock.uptimeMillis();
        DebugLog.add(a, DebugLog.EVENT, "Message strip: " + (n.message ? "a line from " + n.who : n.text)
                + (q.unread() > 0 ? " (" + q.unread() + " unread)" : ""));
        if (n.message) {
            SpannableStringBuilder s = new SpannableStringBuilder();
            if (!n.who.isEmpty()) {
                s.append(n.who);
                s.setSpan(new StyleSpan(Typeface.BOLD), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                s.setSpan(new ForegroundColorSpan(Look.LAVENDER), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                s.append("  ");
            }
            s.append(Messages.shown(n.text));
            strip.setText(s);
            strip.setTextColor(Look.TEXT);
        } else {
            strip.setText(n.text);
            strip.setTextColor(n.warn ? Look.AMBER : Look.TEXT);
        }
        // only a strip that opens something takes a touch; any other lets the finger through to what is under it
        strip.setClickable(n.tappable());
        if (strip.getParent() != layer) {
            if (strip.getParent() instanceof ViewGroup) ((ViewGroup) strip.getParent()).removeView(strip);
            layer.addView(strip, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));
        }
        strip.bringToFront(); // over the controller, the touch zone and the menu sheet (it sits beside them, never on them)
        strip.setAlpha(0f);
        strip.setVisibility(View.VISIBLE);
        strip.animate().alpha(1f).setDuration(150).start();
    }

    /** In the slot: across its middle, its bottom (or top) edge at its y. */
    private void put(int[] at) {
        if (at == null || shown == null) return;
        strip.setMaxWidth(Math.max(0, at[1]));
        strip.measure(View.MeasureSpec.makeMeasureSpec(Math.max(0, at[1]), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int sw = strip.getMeasuredWidth(), sh = strip.getMeasuredHeight();
        int left = at[0] + Math.max(0, (at[1] - sw) / 2), top = at[3] == BOTTOM ? at[2] - sh : at[2];
        ViewGroup.LayoutParams old = strip.getLayoutParams();
        if (old instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) old;
            if (lp.leftMargin == left && lp.topMargin == top) return;
            lp.leftMargin = left;
            lp.topMargin = top;
            strip.setLayoutParams(lp);
        }
    }

    private void hide() {
        shown = null;
        strip.animate().cancel();
        if (strip.getVisibility() != View.GONE) strip.setVisibility(View.GONE);
    }

    private void tapped() {
        NoteQueue.Note n = shown;
        if (n == null || SystemClock.uptimeMillis() - shownAt < FRESH_MS) return;
        boolean listed = n.message && n.conv == host.chatConv();
        DebugLog.add(a, DebugLog.EVENT, "Message strip: tapped, " + (listed ? "the chat opens" : n.message ? "the game menu opens" : "it opens what it offers"));
        if (listed) {
            q.read(n.conv);
            unreadChanged();
            step();
            host.openChat();
        } else if (n.message) { // a line the chat doesn't list: answered where it is (it reads them all)
            q.done();
            step();
            host.openElsewhere();
        } else if (n.tap != null) {
            q.done();
            step();
            n.tap.run();
        }
    }

    private void unreadChanged() {
        int n = q.unread(host.chatConv());
        if (n == unreadSaid) return;
        unreadSaid = n;
        host.unread(n);
    }

    /** The unread count of the conversation the chat lists, for a bar that came, or came back. */
    int unread() { return q.unread(host.chatConv()); }
}
