package com.yosemite.arcade;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A phone's chat screen: every conversation kept on the phone (ChatStore), one per person and one per party, with
 * the unread ones marked, and the conversation itself with a field typed with the phone's own keyboard.
 * Upright on a phone it is the list, then a conversation (Back goes back to the list); sideways and on an open Fold
 * the list is on the left and the conversation beside it. A turn moves the same views: the list, where it was
 * scrolled and what is typed all stay.
 *
 * Sending is the same as from anywhere else: to a person through the hangout when their Yosemite Arcade is open, kept
 * until both are on when it isn't (Outbox); to the party through Party.say. While a conversation is open its new
 * messages show here and no corner card or notification comes for them.
 *
 * Hand-held only: a TV keeps the message dialogs (Messages) and never opens this screen (architecture rule 16).
 */
public class ChatActivity extends TvActivity {
    @Override protected boolean showsLibrary() { return true; } // (a refused sign-in takes it to Home: TvActivity.signInRefused)


    /** The conversation to open (ChatLog.personKey / partyKey), or none: the list. */
    static final String EXTRA_KEY = "key";
    /** A person's name as it is written (their conversation may not exist yet). */
    static final String EXTRA_NAME = "name";

    /** The chat screen on one person's conversation. */
    static void open(Context c, String name) {
        if (c == null || name == null || name.isEmpty() || Device.tv(c)) return;
        start(c, new Intent(c, ChatActivity.class).putExtra(EXTRA_KEY, ChatLog.personKey(name)).putExtra(EXTRA_NAME, name));
    }

    /** The chat screen on a party's conversation. */
    static void openParty(Context c, String pid) {
        if (c == null || pid == null || pid.isEmpty() || Device.tv(c)) return;
        start(c, new Intent(c, ChatActivity.class).putExtra(EXTRA_KEY, ChatLog.partyKey(pid)));
    }

    /** The chat screen's list. */
    static void openList(Context c) {
        if (c == null || Device.tv(c)) return;
        start(c, new Intent(c, ChatActivity.class));
    }

    private static void start(Context c, Intent i) {
        // one chat screen: an existing one comes forward and switches conversation (onNewIntent), even when another
        // screen (a notification's tap, Together) is on top of it; singleTop alone only reuses one already in front
        i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    // sizes in design px
    private static final int LIST_W = 640, GAP = 48, AVA = 72, BAR = 120, QUICK = 88, CHIP = 72;

    private LibraryUi ui;
    private int in;
    private FrameLayout root;
    private LinearLayout body, listPane, listHead, listCol, talkPane, talkCol, talkHead, bar, quickRow;
    private ScrollView listScroll, talkScroll;
    private HorizontalScrollView quick;
    private View quickLine;
    private TextView offLine, webLine, title, sub, endLine, newMsg, invite;
    private FrameLayout backKey;
    private TextView listEyebrow, listName; // the list's own name: upright the Back bar says it
    private FrameLayout face;
    private EditText field;
    private int keyboard;   // how high the keyboard stands, in this screen's own px (0: down)
    private boolean resumed, partyHook;

    /** The open conversation: its key (null: none, the list), and the person's name or the party's id. */
    private String key, name;

    private final Runnable refresh = this::refresh;

    @Override
    public boolean turns() { return true; }

    @Override
    String backTitle() { return ui != null && key != null && Look.narrow(this) ? null : "Messages"; } // (a conversation upright has its own Back, to the list)

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Device.tv(this)) { finish(); return; } // (never opened on a TV: it keeps its dialogs)
        ui = new LibraryUi(this);
        in = ui.inset();
        Device.edges(getWindow()); // (in the hand the navigation bar stays)
        // the field rides on the keyboard itself (keyboardMoved): the window must not move for it
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        root = new FrameLayout(this);
        root.setBackgroundColor(Look.PAGE);
        body = new LinearLayout(this);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        root.addView(body, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        makeList();
        makeTalk();
        setContentView(root);
        root.getViewTreeObserver().addOnGlobalLayoutListener(this::keyboardMoved);
        pick(getIntent());
        arrange();
        Notify.ask(this); // Android 13+: asked once in total (here or on entering a party)
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (ui == null) return;
        pick(i);
        arrange();
        if (resumed) { hooks(); takeWaiting(); refresh(); }
    }

    private void pick(Intent i) {
        String k = i == null ? null : i.getStringExtra(EXTRA_KEY);
        if (k == null || k.isEmpty()) { key = null; name = null; return; }
        String n = i.getStringExtra(EXTRA_NAME);
        show(k, n);
    }

    /** Opens a conversation (key: ChatLog's; n: the person's name as written, or null to take it from the list). */
    private void show(String k, String n) {
        key = k;
        if (k.startsWith("party:")) name = k.substring("party:".length());
        else name = n != null && !n.isEmpty() ? n : titleOf(k, k.substring(2));
        if (field != null) field.setText("");
    }

    private boolean party() { return key != null && key.startsWith("party:"); }

    /** The party is the one this phone is in now (its chat can be written in). */
    private boolean livePartyOpen() { return party() && Party.in() && name.equals(Party.id); }

    /** One person's conversations on one server: closed, the screen under it shows the new person's. */
    @Override
    protected void whoChanged() { finish(); }

    @Override
    protected void onResume() {
        super.onResume(); // (PlayingWatch listens first; ours is put before it)
        if (ui == null || isFinishing()) return;
        resumed = true;
        ChatStore.changed.add(refresh);
        Hangout.listen(hear);
        Hangout.watch(refresh);
        hooks();
        takeWaiting();
        refresh();
    }

    @Override
    protected void onPause() {
        resumed = false;
        if (ui != null) {
            ChatStore.changed.remove(refresh);
            Hangout.unlisten(hear);
            Hangout.unwatch(refresh);
            if (partyHook) { Party.changed.remove(refresh); partyHook = false; }
        }
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (ui != null && key != null && Look.narrow(this)) { // upright: from a conversation back to the list
            hideKeyboard();
            key = null;
            name = null;
            arrange();
            hooks();
            refresh();
            return;
        }
        super.onBackPressed();
    }

    /** The phone turned, or a Fold opened or closed: the same views placed for the form (what is typed stays). */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (ui == null) return;
        arrange();
        hooks();
        refresh();
    }

    /** Upright, notices keep above the field. */
    @Override
    int tabsHeight() { return key != null && bar != null && bar.getVisibility() == View.VISIBLE ? BAR : 0; }

    /** Upright, the list's New message sits at the right end of the Back bar (sideways it is beside the list's name). */
    @Override
    View backEnd() {
        return ui == null ? null : ui.button(LibraryUi.SECONDARY, "New message", Icons.I.PLUS, LibraryUi.S_64, this::pickPerson);
    }

    // ---- the parts (made once) -----------------------------------------------------------------------

    private void makeList() {
        listPane = new LinearLayout(this);
        listPane.setOrientation(LinearLayout.VERTICAL);
        listPane.setClipChildren(false);
        listPane.setClipToPadding(false);
        listEyebrow = ui.eyebrow("Play together");
        listPane.addView(listEyebrow);
        listHead = new LinearLayout(this); // sideways: the list's name and New message (upright the Back bar has both)
        listHead.setGravity(Gravity.CENTER_VERTICAL);
        listHead.setClipChildren(false);
        listName = ui.text("Messages", 48, Look.TEXT, 700);
        listHead.addView(listName, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        newMsg = ui.button(LibraryUi.SECONDARY, "New message", Icons.I.PLUS, LibraryUi.S_64, this::pickPerson);
        listHead.addView(newMsg);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = ui.px(8) - in;
        listPane.addView(listHead, rl);

        // Android's notifications are off for us: say so once, with the way to turn them on
        offLine = note("Notifications are off: new messages don't show while Yosemite Arcade is closed. Tap to turn them on.", this::notificationSettings);
        listPane.addView(offLine, noteParams());
        // a code sign-in can't reach the other devices: RomM's website sign-in turns messages on
        webLine = note("Messages need RomM's website sign-in. Sign in once with your username and password.", this::signIn);
        listPane.addView(webLine, noteParams());

        listScroll = new ScrollView(this);
        listScroll.setVerticalScrollBarEnabled(false);
        listScroll.setClipToPadding(false);
        listCol = new LinearLayout(this);
        listCol.setOrientation(LinearLayout.VERTICAL);
        listCol.setClipChildren(false);
        listCol.setClipToPadding(false);
        listCol.setPadding(in, ui.px(8), in, ui.px(40));
        listScroll.addView(listCol);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        sl.topMargin = ui.px(20);
        sl.leftMargin = sl.rightMargin = -in;
        listPane.addView(listScroll, sl);
    }

    /** An amber line that does something when tapped (notifications off, the website sign-in). */
    private TextView note(String text, Runnable click) {
        TextView t = ui.text(text, 20, Look.AMBER, 500);
        Look.lineHeight(t, 1.35f);
        t.setPadding(ui.px(20) + in, ui.px(14) + in, ui.px(20) + in, ui.px(14) + in);
        android.graphics.drawable.LayerDrawable face = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                ui.round(Look.AMBER, 18), ui.round(Look.AMBER_BG, 18)});
        face.setLayerInset(1, ui.px(5), 0, 0, 0);
        t.setBackground(Look.control(this, face, 18));
        Look.noShadow(t);
        ui.clickable(t, click);
        t.setVisibility(View.GONE);
        return t;
    }

    private LinearLayout.LayoutParams noteParams() {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = ui.px(16) - in;
        l.leftMargin = l.rightMargin = -in;
        return l;
    }

    private void makeTalk() {
        talkPane = new LinearLayout(this);
        talkPane.setOrientation(LinearLayout.VERTICAL);
        talkPane.setClipChildren(false);
        talkPane.setClipToPadding(false);

        // the head: Back (upright), who it is with, and whether they are on
        talkHead = new LinearLayout(this);
        talkHead.setGravity(Gravity.CENTER_VERTICAL);
        talkHead.setClipChildren(false);
        ImageView chev = new ImageView(this);
        chev.setImageDrawable(Icons.draw(Icons.I.ARROW, Look.TEXT, ui.px(44)));
        chev.setRotation(180); // (the same arrow as every screen's Back bar)
        backKey = new FrameLayout(this);
        backKey.addView(chev, new FrameLayout.LayoutParams(ui.px(44), ui.px(44), Gravity.CENTER));
        backKey.setBackground(Look.control(this, ui.round(Look.RAISED, LibraryUi.PILL), LibraryUi.PILL));
        backKey.setContentDescription("Back to messages");
        Look.noShadow(backKey);
        ui.clickable(backKey, this::onBackPressed);
        LinearLayout.LayoutParams bkl = new LinearLayout.LayoutParams(ui.px(Look.TAP_N) + 2 * in, ui.px(Look.TAP_N) + 2 * in);
        bkl.leftMargin = -in;
        bkl.rightMargin = ui.px(16) - in;
        talkHead.addView(backKey, bkl);
        face = new FrameLayout(this);
        talkHead.addView(face, new LinearLayout.LayoutParams(ui.px(AVA), ui.px(AVA)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        title = ui.line("", 30, Look.TEXT, true);
        title.setTypeface(Look.font(700));
        words.addView(title, LibraryUi.wrap());
        sub = ui.line("", 20, Look.MUTED, false);
        LinearLayout.LayoutParams subl = LibraryUi.wrap();
        subl.topMargin = ui.px(4);
        words.addView(sub, subl);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        wl.leftMargin = ui.px(18);
        talkHead.addView(words, wl);
        talkPane.addView(talkHead, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // under the name: Invite to a party (someone on now) and the quick reactions, one tap sends one
        quick = new HorizontalScrollView(this);
        quick.setHorizontalScrollBarEnabled(false);
        quick.setFadingEdgeLength(0);
        quick.setClipToPadding(false);
        quickRow = new LinearLayout(this);
        quickRow.setGravity(Gravity.CENTER_VERTICAL);
        quickRow.setPadding(in, 0, in, 0);
        int chipH = ui.px(ui.hand(CHIP)) + 2 * in;
        invite = ui.button(LibraryUi.SECONDARY, "Invite to a party", Icons.I.PEOPLE, LibraryUi.S_56, this::inviteToParty);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, chipH);
        il.rightMargin = ui.px(10) - 2 * in; // (the gap after it goes with it when it is hidden)
        quickRow.addView(invite, il);
        for (final String r : Messages.REACTIONS) {
            TextView chip = ui.text(r, "GG".equals(r) ? 22 : 30, Look.TEXT, 700);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(Look.control(this, ui.round(Look.RAISED, LibraryUi.PILL), LibraryUi.PILL));
            chip.setContentDescription("Send " + r);
            Look.noShadow(chip);
            ui.clickable(chip, () -> send(r));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ui.px(88) + 2 * in, chipH);
            if (quickRow.getChildCount() > 1) cl.leftMargin = ui.px(10) - 2 * in;
            quickRow.addView(chip, cl);
        }
        quick.addView(quickRow);
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(ui.px(QUICK) + 2 * in, chipH));
        ql.leftMargin = ql.rightMargin = -in;
        ql.topMargin = ui.px(16) - in;
        talkPane.addView(quick, ql);
        quickLine = new View(this);
        quickLine.setBackgroundColor(Look.OROW_SEG);
        LinearLayout.LayoutParams qll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.px(2)));
        qll.topMargin = ui.px(12) - in;
        talkPane.addView(quickLine, qll);

        // the lines
        talkScroll = new ScrollView(this);
        talkScroll.setVerticalScrollBarEnabled(false);
        talkScroll.setClipToPadding(false);
        talkScroll.setFillViewport(true); // (the lines can sit at its foot)
        talkCol = new LinearLayout(this);
        talkCol.setOrientation(LinearLayout.VERTICAL);
        talkCol.setPadding(0, ui.px(16), 0, ui.px(16));
        talkScroll.addView(talkCol);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        talkPane.addView(talkScroll, tl);

        // the field and Send (the one primary action here)
        bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false);
        field = Ui.input(this, "Write a message", "");
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(ChatLog.MAX_CHARS)});
        field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(Look.BODY_N));
        field.setTypeface(Look.font(400));
        field.setBackgroundTintList(null);
        field.setBackground(Look.control(this, ui.round(Look.RAISED, 40), 40));
        field.setPadding(in + ui.px(24), 0, in + ui.px(24), 0);
        field.setGravity(Gravity.CENTER_VERTICAL);
        Look.noShadow(field);
        field.setOnEditorActionListener((v, action, ev) -> { sendTyped(); return true; });
        bar.addView(field, new LinearLayout.LayoutParams(0, ui.px(Look.TAP_N) + 2 * in, 1));
        TextView send = ui.button(LibraryUi.PRIMARY, "Send", null, LibraryUi.S_64, this::sendTyped);
        LinearLayout.LayoutParams sl = (LinearLayout.LayoutParams) send.getLayoutParams();
        if (sl == null) sl = LibraryUi.wrap();
        sl.leftMargin = ui.px(12) - 2 * in;
        bar.addView(send, sl);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(BAR));
        bl.leftMargin = bl.rightMargin = -in;
        talkPane.addView(bar, bl);

        // in place of the field when nothing can be sent ("The party is over")
        endLine = ui.text("", 22, Look.MUTED, 500);
        endLine.setGravity(Gravity.CENTER);
        endLine.setVisibility(View.GONE);
        talkPane.addView(endLine, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(BAR)));
    }

    // ---- placing them for the form -------------------------------------------------------------------

    /** Upright: the list, or the open conversation, across the page. Wide: the list on the left, the conversation beside. */
    private void arrange() {
        boolean narrow = Look.narrow(this);
        int e = ui.px(ui.edge());
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setPadding(e, ui.px(!narrow ? 56 : key == null ? 8 : 40), e, ui.px(narrow ? 12 : Look.safeY(this, 24)) + keyboard);
        listEyebrow.setVisibility(narrow ? View.GONE : View.VISIBLE);
        listHead.setVisibility(narrow ? View.GONE : View.VISIBLE);
        // the list runs to the page's edges upright (its rows are lines across the page); sideways it keeps its column
        int bleed = bleed();
        LinearLayout.LayoutParams sl = (LinearLayout.LayoutParams) listScroll.getLayoutParams();
        sl.leftMargin = sl.rightMargin = -bleed;
        listScroll.setLayoutParams(sl);
        listCol.setPadding(bleed, ui.px(8), bleed, ui.px(40));
        backBar();
        if (narrow) {
            listPane.setVisibility(key == null ? View.VISIBLE : View.GONE);
            talkPane.setVisibility(key == null ? View.GONE : View.VISIBLE);
            setParams(listPane, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            setParams(talkPane, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            listPane.setVisibility(View.VISIBLE);
            talkPane.setVisibility(View.VISIBLE);
            setParams(listPane, new LinearLayout.LayoutParams(ui.px(LIST_W), ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            tl.leftMargin = ui.px(GAP);
            setParams(talkPane, tl);
        }
        backKey.setVisibility(narrow ? View.VISIBLE : View.GONE);
        if (!narrow || key == null) hideKeyboardIfNoTalk();
    }

    /** How far the list's scroll reaches past its column on each side, in px: to the page's edge upright, the focus ring's room sideways. */
    private int bleed() { return Look.narrow(this) ? ui.px(ui.edge()) : in; }

    private void setParams(View v, LinearLayout.LayoutParams l) {
        if (v.getParent() == null) body.addView(v, l);
        else v.setLayoutParams(l);
    }

    /** The conversation's width in this screen's px (bubbles are at most most of it). */
    private int talkWidth() {
        if (Look.narrow(this)) return ui.px(Look.dw(this) - 2 * ui.edge());
        return ui.px(1920 - 2 * ui.edge() - LIST_W - GAP);
    }

    private void hideKeyboardIfNoTalk() {
        if (key == null && field != null && field.hasFocus()) hideKeyboard();
    }

    private void hideKeyboard() {
        android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null && field != null) im.hideSoftInputFromWindow(field.getWindowToken(), 0);
        if (field != null) field.clearFocus();
    }

    /** The keyboard came up or went down (the window doesn't move for it): the page ends on top of it. */
    private void keyboardMoved() {
        if (!resumed || !alive()) return;
        int k = Math.round(Device.keyboardHeight(getWindow().getDecorView()) / Device.scale(this));
        if (k == keyboard) return;
        boolean up = k > keyboard;
        keyboard = k;
        body.setPadding(body.getPaddingLeft(), body.getPaddingTop(), body.getPaddingRight(), ui.px(Look.narrow(this) ? 12 : Look.safeY(this, 24)) + keyboard);
        if (up) toEnd();
    }

    // ---- what shows -----------------------------------------------------------------------------------

    /** Everything again from the store: the list, the open conversation and its head. Main thread. */
    private void refresh() {
        if (ui == null || !alive()) return;
        if (resumed && key != null) {
            ChatStore.read(this, key); // (a line that came while it is open is read)
            Notify.cancel(this, party() ? "party:" + name : "msg:" + name.toLowerCase(Locale.ROOT), party() ? Notify.ID_PARTY : Notify.ID_MSG);
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        offLine.setVisibility(nm != null && !nm.areNotificationsEnabled() ? View.VISIBLE : View.GONE);
        webLine.setVisibility(Hangout.needsWebSignIn() ? View.VISIBLE : View.GONE);
        renderList();
        renderTalk();
    }

    private List<ChatLog.Brief> briefs = new ArrayList<>();

    private String titleOf(String k, String fallback) {
        for (ChatLog.Brief b : briefs) if (b.key.equals(k)) return b.title;
        return fallback;
    }

    /** The other people on Yosemite Arcade now (not the Hidden, not this account on another device). */
    private static List<String> onNow() {
        List<String> out = new ArrayList<>();
        String me = Hangout.me();
        for (String n : Hangout.names()) if (n != null && !n.isEmpty() && !n.equalsIgnoreCase(me)) out.add(n);
        return out;
    }

    /**
     * The list: who is on Yosemite Arcade now (a circle each; a tap opens their conversation), then the conversations,
     * the most recent first: face, name, last line, when, and how many are unread. With none yet, a card says who is
     * on and offers to write to them.
     */
    private void renderList() {
        briefs = ChatStore.briefs(this);
        listCol.removeAllViews();
        boolean narrow = Look.narrow(this);
        List<String> on = onNow();
        if (!on.isEmpty()) {
            listCol.addView(sectionName("On Yosemite Arcade now", true));
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setFadingEdgeLength(0);
            hs.setClipToPadding(false);
            LinearLayout people = new LinearLayout(this);
            people.setPadding(bleed() - in, 0, bleed() - in, 0);
            for (final String n : on) {
                LinearLayout p = new LinearLayout(this);
                p.setOrientation(LinearLayout.VERTICAL);
                p.setGravity(Gravity.CENTER_HORIZONTAL);
                p.setPadding(in, in + ui.px(4), in, in + ui.px(4));
                p.setBackground(Look.control(this, ui.round(0, 20), 20));
                Look.noShadow(p);
                View f = faceFor(false, n, n, 96);
                LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ui.px(96), ui.px(96));
                p.addView(f, fl);
                TextView nm = ui.line(n, 20, Look.SOFT, false);
                nm.setTypeface(Look.font(500));
                nm.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ui.px(112), ViewGroup.LayoutParams.WRAP_CONTENT);
                nl.topMargin = ui.px(10);
                p.addView(nm, nl);
                p.setContentDescription("Message " + n + ", on Yosemite Arcade now");
                ui.clickable(p, () -> open(ChatLog.personKey(n), n));
                LinearLayout.LayoutParams pl = LibraryUi.wrap();
                if (people.getChildCount() > 0) pl.leftMargin = ui.px(16) - 2 * in;
                people.addView(p, pl);
            }
            hs.addView(people);
            LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hl.leftMargin = hl.rightMargin = -bleed();
            hl.topMargin = ui.px(12) - in;
            listCol.addView(hs, hl);
        }
        if (briefs.isEmpty()) {
            listCol.addView(emptyCard(on));
            return;
        }
        listCol.addView(sectionName("Conversations", on.isEmpty()));
        java.util.TimeZone tz = java.util.TimeZone.getDefault();
        Locale loc = Locale.getDefault();
        long now = System.currentTimeMillis();
        int b0 = bleed();
        for (final ChatLog.Brief b : briefs) {
            if (narrow) listCol.addView(divider(b0));
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            if (narrow) r.setPadding(b0, ui.px(26), b0, ui.px(26));
            else r.setPadding(ui.px(16) + in, ui.px(14) + in, ui.px(16) + in, ui.px(14) + in);
            boolean chosen = !narrow && b.key.equals(key);
            int radius = narrow ? 0 : 22;
            r.setBackground(Look.control(this, ui.round(chosen ? LibraryUi.onFill() : 0, radius), radius));
            Look.noShadow(r);
            final String person = b.party ? null : b.title;
            int ava = narrow ? 84 : 64;
            r.addView(faceFor(b.party, b.title, person, ava));
            boolean unread = b.unread > 0;
            LinearLayout words = new LinearLayout(this);
            words.setOrientation(LinearLayout.VERTICAL);
            LinearLayout top = new LinearLayout(this);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView n = ui.line(b.party ? b.title : Hangout.shown(b.title), narrow ? 30 : 24, Look.TEXT, false);
            n.setTypeface(Look.font(700));
            top.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            TextView when = ui.text(ChatLog.listTime(b.at, now, tz, loc), 17, unread ? Look.LAVENDER : Look.DIM, unread ? 700 : 400);
            LinearLayout.LayoutParams whl = LibraryUi.wrap();
            whl.leftMargin = ui.px(12);
            top.addView(when, whl);
            words.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout low = new LinearLayout(this);
            low.setGravity(Gravity.CENTER_VERTICAL);
            TextView l = ui.line(b.last, narrow ? 24 : 20, unread ? Look.TEXT : Look.MUTED, false);
            l.setTypeface(Look.font(unread ? 500 : 400));
            low.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (unread) {
                TextView pill = ui.text(b.unread > 99 ? "99+" : String.valueOf(b.unread), 17, Look.WHITE, 700);
                pill.setGravity(Gravity.CENTER);
                pill.setMinWidth(ui.px(34));
                pill.setPadding(ui.px(10), ui.px(4), ui.px(10), ui.px(4));
                pill.setBackground(ui.round(Look.ACCENT, LibraryUi.PILL));
                LinearLayout.LayoutParams pl = LibraryUi.wrap();
                pl.leftMargin = ui.px(12);
                low.addView(pill, pl);
            }
            LinearLayout.LayoutParams lowl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lowl.topMargin = ui.px(6);
            words.addView(low, lowl);
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            wl.leftMargin = ui.px(narrow ? 22 : 18);
            r.addView(words, wl);
            ui.clickable(r, () -> open(b.key, person));
            r.setContentDescription(b.title + (unread ? ", " + b.unread + " new" : ""));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.leftMargin = rl.rightMargin = -b0;
            if (!narrow && listCol.getChildCount() > 0) rl.topMargin = ui.px(6) - 2 * in;
            listCol.addView(r, rl);
        }
        if (narrow) listCol.addView(divider(b0));
    }

    /** A section's name in the list ("On Yosemite Arcade now", "Conversations"). */
    private TextView sectionName(String words, boolean first) {
        TextView t = ui.eyebrow(words);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = ui.px(first ? 8 : 36);
        l.bottomMargin = ui.px(first ? 0 : 16);
        t.setLayoutParams(l);
        return t;
    }

    /** The thin line between two conversations upright, across the page. */
    private View divider(int bleed) {
        View v = new View(this);
        v.setBackgroundColor(Look.OROW_SEG);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.px(2)));
        l.leftMargin = l.rightMargin = -bleed;
        v.setLayoutParams(l);
        return v;
    }

    /** No conversations yet: who is on now and a way to write to them, or plainly that nobody is. */
    private View emptyCard(List<String> on) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setClipChildren(false);
        c.setClipToPadding(false);
        c.setPadding(ui.px(40), ui.px(40), ui.px(40), ui.px(40));
        c.setBackground(ui.round(Look.CARD, 30));
        ImageView i = new ImageView(this);
        i.setImageDrawable(Icons.draw(Icons.I.CHAT, Look.LAVENDER, ui.px(60)));
        c.addView(i, new LinearLayout.LayoutParams(ui.px(60), ui.px(60)));
        TextView h = ui.text("No messages yet", 34, Look.TEXT, 700);
        LinearLayout.LayoutParams hl = LibraryUi.wrap();
        hl.topMargin = ui.px(20);
        c.addView(h, hl);
        String say = on.isEmpty() ? "Nobody else is on Yosemite Arcade right now. When someone opens it, they show up here."
                : PlayedWith.names(on) + (on.size() == 1 ? " is" : " are") + " on Yosemite Arcade now. Say hi, or ask them to play.";
        TextView s = ui.text(say, 22, Look.MUTED, 400);
        Look.lineHeight(s, 1.4f);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = ui.px(10);
        c.addView(s, sl);
        if (!on.isEmpty()) {
            final String first = on.get(0);
            TextView go = on.size() == 1
                    ? ui.button(LibraryUi.PRIMARY, "Message " + first, null, LibraryUi.S_76, () -> open(ChatLog.personKey(first), first))
                    : ui.button(LibraryUi.PRIMARY, "New message", Icons.I.PLUS, LibraryUi.S_76, this::pickPerson);
            LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, go.getLayoutParams().height);
            gl.topMargin = ui.px(32) - in;
            gl.leftMargin = gl.rightMargin = -in;
            c.addView(go, gl);
        }
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.topMargin = ui.px(on.isEmpty() ? 12 : 36);
        c.setLayoutParams(cl);
        return c;
    }

    /** Opens a conversation from the list (key: ChatLog's; n: the person's name, null for a party). */
    private void open(String k, String n) {
        show(k, n);
        arrange();
        hooks();
        takeWaiting();
        refresh();
    }

    /** A person's initial in their colour with a green dot while they are on, or the party's people sign. */
    private View faceFor(boolean party, String title, String person, float size) {
        FrameLayout f = new FrameLayout(this);
        if (party) {
            FrameLayout c = new FrameLayout(this);
            c.setBackground(Look.oval(Look.RAISED));
            ImageView i = new ImageView(this);
            i.setImageDrawable(Icons.draw(Icons.I.PEOPLE, Look.LAVENDER, ui.px(size * .5f)));
            c.addView(i, new FrameLayout.LayoutParams(ui.px(size * .5f), ui.px(size * .5f), Gravity.CENTER));
            f.addView(c, new FrameLayout.LayoutParams(ui.px(size), ui.px(size)));
        } else {
            TextView a = ui.avatar(title, Look.face(title), size, size * .44f, 0);
            f.addView(a, new FrameLayout.LayoutParams(ui.px(size), ui.px(size)));
            if (person != null && Hangout.online(person) && !Hangout.hidden(person)) {
                View dot = new View(this);
                android.graphics.drawable.GradientDrawable g = Look.oval(Look.GREEN);
                g.setStroke(Math.max(ui.px(3), ui.px(size * .05f)), Look.PAGE);
                dot.setBackground(g);
                int d = ui.px(Math.max(20, size * .26f));
                f.addView(dot, new FrameLayout.LayoutParams(d, d, Gravity.BOTTOM | Gravity.END));
            }
        }
        f.setLayoutParams(new LinearLayout.LayoutParams(ui.px(size), ui.px(size)));
        return f;
    }

    private void renderTalk() {
        if (key == null) {
            talkHead.setVisibility(View.INVISIBLE);
            quick.setVisibility(View.GONE);
            quickLine.setVisibility(View.GONE);
            bar.setVisibility(View.GONE);
            endLine.setVisibility(View.GONE);
            talkCol.removeAllViews();
            talkCol.setGravity(Gravity.TOP);
            TextView t = ui.text(briefs.isEmpty() ? "Pick New message to write to someone." : "Pick a conversation, or write a new message.", 22, Look.MUTED, 400);
            t.setGravity(Gravity.CENTER);
            talkCol.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return;
        }
        boolean party = party();
        talkHead.setVisibility(View.VISIBLE);
        String head = party ? (livePartyOpen() ? (Party.hosting ? "Your party" : Party.host + "’s party") : titleOf(key, "The party")) : Hangout.shown(name);
        title.setText(head);
        face.removeAllViews();
        View f = faceFor(party, head, party ? null : name, AVA);
        f.setLayoutParams(new FrameLayout.LayoutParams(ui.px(AVA), ui.px(AVA)));
        face.addView(f);
        headLine();
        boolean canWrite = !party || livePartyOpen();
        quick.setVisibility(canWrite ? View.VISIBLE : View.GONE);
        quickLine.setVisibility(canWrite ? View.VISIBLE : View.GONE);
        // Invite to a party: someone on now (an invite goes through the hangout, so never to someone away or Hidden)
        boolean canInvite = !party && Hangout.on() && Hangout.online(name) && !Hangout.hidden(name) && !Hangout.tooOld(name)
                && !Friends.is(name); // (a party is a room on my server: a friend on another server can't be in it yet)
        invite.setVisibility(canInvite ? View.VISIBLE : View.GONE);
        invite.setText(Party.in() ? "Invite to the party" : "Invite to a party");
        bar.setVisibility(canWrite ? View.VISIBLE : View.GONE);
        endLine.setVisibility(canWrite ? View.GONE : View.VISIBLE);
        endLine.setText("The party is over");
        if (!canWrite && field.hasFocus()) hideKeyboard();

        // the lines, oldest first; kept at the end when it was there (a new line comes into sight)
        boolean atEnd = talkCol.getChildCount() == 0 || talkScroll.getScrollY() + talkScroll.getHeight() >= talkCol.getHeight() - ui.px(24);
        talkCol.removeAllViews();
        List<ChatLog.Line> ls = ChatStore.lines(this, key, ChatLog.MAX_LINES);
        if (ls.isEmpty()) {
            TextView t = ui.text(party ? "Nothing said yet. Say hi!" : "Say hi to " + name + ".", 22, Look.MUTED, 400);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, ui.px(24), 0, 0);
            talkCol.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        talkCol.setGravity(ls.isEmpty() ? Gravity.TOP : Gravity.BOTTOM); // (a short conversation sits over the field, as it grows)
        int maxW = Math.round(talkWidth() * .78f);
        java.util.TimeZone tz = java.util.TimeZone.getDefault();
        Locale loc = Locale.getDefault();
        boolean h24 = android.text.format.DateFormat.is24HourFormat(this);
        long now = System.currentTimeMillis();
        long lastAt = 0;
        String lastFrom = null;
        for (ChatLog.Line l : ls) {
            if (ChatLog.newDay(lastAt, l.at, tz)) { // the first line of a day: which day ("Yesterday", "Today", a date)
                TextView day = ui.text(ChatLog.dayLabel(l.at, now, tz, loc), 17, Look.MUTED, 500);
                day.setPadding(ui.px(20), ui.px(6), ui.px(20), ui.px(6));
                day.setBackground(ui.round(Look.CARD, LibraryUi.PILL));
                LinearLayout.LayoutParams dl = LibraryUi.wrap();
                dl.gravity = Gravity.CENTER_HORIZONTAL;
                dl.topMargin = ui.px(talkCol.getChildCount() == 0 ? 0 : 24);
                dl.bottomMargin = ui.px(4);
                talkCol.addView(day, dl);
                lastFrom = null;
            }
            lastAt = l.at;
            if (!l.mine && l.from.isEmpty()) { // the party's own news: plain, in the middle
                TextView n = ui.text(l.text, 18, Look.DIM, 400);
                n.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                nl.topMargin = ui.px(12);
                talkCol.addView(n, nl);
                lastFrom = null;
                continue;
            }
            String from = l.mine ? "" : l.from;
            boolean same = from.equalsIgnoreCase(lastFrom == null ? "\u0000" : lastFrom);
            if (party && !l.mine && !same) { // who wrote it, over the first of their lines
                TextView who = ui.text(l.from, 17, Look.MUTED, 700);
                LinearLayout.LayoutParams wl = LibraryUi.wrap();
                wl.topMargin = ui.px(16);
                wl.leftMargin = ui.px(6);
                talkCol.addView(who, wl);
            }
            // a bubble: yours purple on the right, theirs the card's colour on the left, its corner by the side it is on
            TextView bubble = ui.text(l.text, 24, l.mine ? Look.WHITE : Look.TEXT, 400);
            Look.lineHeight(bubble, 1.3f);
            bubble.setMaxWidth(maxW);
            bubble.setPadding(ui.px(24), ui.px(16), ui.px(24), ui.px(16));
            float r = ui.px(28), tail = ui.px(8);
            android.graphics.drawable.GradientDrawable g = l.mine
                    ? new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, new int[]{Look.PRIMARY_A, Look.PRIMARY_B})
                    : new android.graphics.drawable.GradientDrawable();
            if (!l.mine) {
                g.setColor(Look.CARD);
                g.setStroke(Math.max(1, ui.px(2)), Look.HBAR_LINE);
            }
            g.setCornerRadii(l.mine ? new float[]{r, r, r, r, tail, tail, r, r} : new float[]{r, r, r, r, r, r, tail, tail});
            bubble.setBackground(g);
            bubble.setTextIsSelectable(true);
            LinearLayout.LayoutParams bl = LibraryUi.wrap();
            bl.gravity = l.mine ? Gravity.END : Gravity.START;
            bl.topMargin = ui.px(same ? 8 : party && !l.mine ? 6 : 16);
            talkCol.addView(bubble, bl);
            // under it: its time, and for one of yours to a person, whether it went ("Waiting for Sam"; Hidden: nothing about being on)
            String state = l.mine && !party ? ChatLog.stateWord(l.state, name, Hangout.hidden(name)) : "";
            String time = ChatLog.clock(l.at, h24, tz, loc);
            TextView s = ui.text(state.isEmpty() ? time : time + "  ·  " + state, 17, "failed".equals(l.state) && l.mine ? Look.AMBER : Look.DIM, 400);
            LinearLayout.LayoutParams sl = LibraryUi.wrap();
            sl.gravity = l.mine ? Gravity.END : Gravity.START;
            sl.topMargin = ui.px(4);
            sl.leftMargin = sl.rightMargin = ui.px(6);
            talkCol.addView(s, sl);
            lastFrom = from;
        }
        if (atEnd) toEnd();
    }

    /** Under the name: whether they are on, and what that means for what you write. */
    private void headLine() {
        sub.setOnClickListener(null);
        sub.setClickable(false);
        if (party()) {
            boolean live = livePartyOpen();
            sub.setText(live ? "Party chat  ·  " + Party.members.size() + (Party.members.size() == 1 ? " person" : " people") : "The party is over");
            sub.setTextColor(Look.MUTED);
            return;
        }
        String n = name;
        if (Hangout.needsWebSignIn()) {
            sub.setText("Needs RomM's website sign-in  ·  Sign in");
            sub.setTextColor(Look.AMBER);
            ui.clickable(sub, this::signIn);
        } else if (Hangout.full()) {
            sub.setText(Hangout.FULL_SHORT + "  ·  what you write waits until one leaves");
            sub.setTextColor(Look.AMBER);
        } else if (!Hangout.on()) {
            sub.setText("Connecting…  ·  what you write waits until then");
            sub.setTextColor(Look.MUTED);
        } else if (Hangout.online(n) && Hangout.tooOld(n)) {
            List<String> one = new ArrayList<>();
            one.add(n);
            sub.setText(Messages.needsUpdate(one));
            sub.setTextColor(Look.AMBER);
        } else if (Hangout.online(n) && !Hangout.hidden(n)) {
            sub.setText(Hangout.shown(n).equals(n) ? "On Yosemite Arcade now" : FriendBook.OTHER + "  ·  Online");
            sub.setTextColor(Look.GREEN);
        } else {
            sub.setText((Hangout.shown(n).equals(n) ? "" : FriendBook.OTHER + "  ·  ") + "Not on now  ·  what you write waits for them");
            sub.setTextColor(Look.MUTED);
        }
    }

    private void toEnd() {
        talkScroll.post(() -> talkScroll.scrollTo(0, talkCol.getHeight())); // (scrollTo stops at the end; fullScroll would take the field's focus)
    }

    // ---- sending --------------------------------------------------------------------------------------

    private void sendTyped() {
        String t = field.getText().toString().trim();
        if (t.isEmpty()) return;
        if (key != null && party() && livePartyOpen() && !Party.say(ChatLog.cut(t))) return; // (not sent between connections: the words stay)
        field.setText(""); // (the keyboard stays for the next line)
        if (key != null && party() && livePartyOpen()) return;
        send(ChatLog.cut(t));
    }

    /**
     * One line to the open conversation. A person: through the hangout when their Yosemite Arcade is open, else kept
     * until both are on (Outbox; its line says "Waiting for Sam"). The party: Party.say. The line shows here from the
     * chat history as it is kept.
     */
    private void send(String text) {
        if (key == null || text == null || text.isEmpty()) return;
        if (party()) {
            if (livePartyOpen()) Party.say(text);
            else refresh();
            return;
        }
        String n = name;
        if (Hangout.online(n) && Hangout.tooOld(n)) { // their Yosemite Arcade can't get it: kept here as not delivered
            ChatStore.said(this, n, text, "failed");
            List<String> one = new ArrayList<>();
            one.add(n);
            Toasts.show(this, Messages.needsUpdate(one), Toasts.INFO, 3500);
            return;
        }
        boolean sent = Outbox.sendNow(this, n, text); // (else it waits, and goes by itself when they are on)
        DebugLog.add(this, DebugLog.EVENT, sent ? "Chat: a message sent" : "Chat: a message kept until they are on");
        toEnd();
    }

    /**
     * Invite to a party: the person this conversation is with, into the party this phone is in, or a new one it starts
     * (as Play together's On Yosemite Arcade now does); then the party's screen.
     */
    private void inviteToParty() {
        if (key == null || party() || name == null) return;
        final String who = name;
        if (!Party.in()) {
            if (!Hangout.on()) { Toasts.show(this, "Not sent  ·  still reconnecting to the others, try again in a moment", Toasts.WARN, 3000); return; }
            Party.create(this);
        }
        if (Party.invite(java.util.Collections.singletonList(who))) Toasts.person(this, "Invited " + who + " to the party", who, Look.face(who));
        startActivity(Party.screen(this));
    }

    /** New message: someone on Yosemite Arcade now, someone written with before, or (an administrator) anyone on RomM. */
    private void pickPerson() {
        Store.Server s = new Store(this).active();
        final String base = s == null ? null : Library.known(s);
        Work.NET.execute(() -> {
            final List<String> names = new ArrayList<>(), labels = new ArrayList<>();
            String me = Hangout.me();
            for (String n : Hangout.names()) add(names, labels, n, me, "on Yosemite Arcade now");
            for (String n : ChatStore.people(this)) add(names, labels, n, me, "away, it waits for them");
            if (base != null && Presence.canSend(base)) for (String[] u : Presence.users(base)) add(names, labels, u[1], me, "away, it waits for them");
            runOnUiThread(() -> {
                if (!alive()) return;
                if (names.isEmpty()) {
                    Toasts.show(this, "Nobody else has Yosemite Arcade open on your server right now.", Toasts.INFO, 3500);
                    return;
                }
                Ui.dialog(this, "Message who?")
                        .setItems(labels.toArray(new String[0]), (d, w) -> open(ChatLog.personKey(names.get(w)), names.get(w)))
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        });
    }

    private static void add(List<String> names, List<String> labels, String n, String me, String how) {
        if (n == null || n.isEmpty() || n.equalsIgnoreCase(me)) return;
        for (String o : names) if (o.equalsIgnoreCase(n)) return;
        names.add(n);
        labels.add(n + "   ·  " + how);
    }

    // ---- what comes in --------------------------------------------------------------------------------

    /**
     * A message while this screen is up: the open conversation's shows here (read at once), and with the list in
     * sight the list's count says it; neither gets a corner card. A message from someone else while one conversation
     * fills the page upright gets the usual card (its Hold OK opens their conversation).
     */
    private final Hangout.Listener hear = (type, from, m) -> {
        if (!"msg".equals(type) || !resumed || from == null || from.isEmpty()) return false;
        boolean open = key != null && key.equals(ChatLog.personKey(from));
        if (!open && key != null && Look.narrow(this)) return false;
        if (!open) TogetherData.record(this, Notify.entry("msg", from, m)); // (Play together's inbox has it, as from a card)
        return true; // (ChatStore has it already: Hangout.deliver keeps it first, and its change redraws the screen)
    };

    /** What waited for a screen of ours and is shown here now: no corner card for it later, no notification. */
    private void takeWaiting() {
        if (key != null && !party()) {
            for (JSONObject x : Hangout.takeFrom("msg", name)) TogetherData.record(this, Notify.entry("msg", name, x));
        }
        if (key == null || !Look.narrow(this)) { // the list is in sight: every message that waited is in it
            List<String> from = new ArrayList<>();
            for (Object[] w : Hangout.waitingNow()) if ("msg".equals(w[0]) && !from.contains((String) w[1])) from.add((String) w[1]);
            for (String f : from) {
                for (JSONObject x : Hangout.takeFrom("msg", f)) TogetherData.record(this, Notify.entry("msg", f, x));
                Notify.cancel(this, "msg:" + f.toLowerCase(Locale.ROOT), Notify.ID_MSG);
            }
        }
    }

    /** The party's lines show here (no corner card) while its conversation or the list is in sight. */
    private void hooks() {
        boolean want = resumed && Party.in() && (key == null || !Look.narrow(this) || livePartyOpen());
        if (want == partyHook) return;
        partyHook = want;
        if (want) Party.changed.add(refresh); else Party.changed.remove(refresh);
    }

    /** The sign-in screen (a party is asked about first: a sign-in can be someone else's, architecture rule 12). */
    private void signIn() {
        Party.askFirst(this, "Signing in as someone else", "sign in",
                () -> startActivity(new Intent(this, SignInActivity.class).putExtra(SignInActivity.EXTRA_BACK, "Messages")));
    }

    /** Android's notification settings for this app (its own page on Android 8+, the app's details before). */
    private void notificationSettings() {
        Intent i;
        if (Build.VERSION.SDK_INT >= 26) {
            i = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
        } else {
            i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", getPackageName(), null));
        }
        try { startActivity(i); } catch (Exception e) { Toasts.show(this, "Android's settings didn't open here", Toasts.WARN); }
    }

    @Override
    protected void onDestroy() {
        ChatStore.changed.remove(refresh);
        super.onDestroy();
    }
}
