package com.yosemite.arcade;

import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * "Profile picture": a person makes the picture RomM keeps for their account, from Settings > Your profile. They
 * choose their initial, one of the app's drawings or an emoji, and a colour (FaceArt); Save sends it to RomM as a
 * small image (PUT /api/users/{id}, field "avatar": anyone may change their own). From then on it is their face in
 * this app for everyone on the server (Faces) and on RomM's website.
 *
 * RomM can replace a picture but not take one away: going back to the letter is saving the letter. RomM keeps the
 * image, not what it was made of: this device remembers the choice last saved here (a person's own setting,
 * "faceChoice") and opens on it, and on the letter where none was.
 */
public class FaceActivity extends TvActivity {
    private LibraryUi ui;
    private FrameLayout root;
    private Store.Server server;
    private Profiles.Profile me;

    private String pick = FaceArt.INITIAL;
    private int colour;
    private String initial = "?";
    private boolean saving;

    private final List<View> tiles = new ArrayList<>(), swatches = new ArrayList<>(), previews = new ArrayList<>();
    /** What each of those draws: a control has two (its face without and with the focus ring, Look.control). */
    private final java.util.Map<View, FaceArt.Pic[]> pics = new java.util.HashMap<>();
    private TextView save;
    private final Random dice = new Random();
    private static final String CHOICE = "faceChoice";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new LibraryUi(this);
        server = new Store(this).active();
        me = server == null ? null : Profiles.active(this);
        if (me == null) { finish(); return; }
        initial = FaceArt.initial(me.name);
        int[] all = FaceArt.colours();
        colour = all[0];
        int mine = Profiles.colour(this, me);
        for (int c : all) if (c == mine) colour = c;
        // the one last saved on this device: "<colour>|<choice>", taken only while both are still offered
        String kept = Prefs.file(this, Prefs.MAIN).getString(CHOICE, "");
        int bar = kept.indexOf('|');
        if (bar > 0) {
            String p = kept.substring(bar + 1);
            if (pictures().contains(p) || FaceArt.emoji().contains(p)) {
                for (int c : all) if (String.valueOf(c).equals(kept.substring(0, bar))) { colour = c; pick = p; }
            }
        }
        if (b != null) {
            pick = b.getString("pick", pick);
            colour = b.getInt("colour", colour);
        }
        root = new FrameLayout(this);
        root.setBackgroundColor(LibraryUi.BG);
        setContentView(root);
        build(null);
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putString("pick", pick);
        b.putInt("colour", colour);
    }

    /** Turns with the phone: upright, the picture is on top and the pictures six to a line. */
    @Override
    public boolean turns() { return true; }

    @Override
    protected void onResize(int form, boolean newForm) {
        if (root != null) build(focused());
    }

    /** What has the focus, as build() takes it: a tile's or a swatch's tag, or null. */
    private Object focused() {
        View f = getCurrentFocus();
        return f == null ? null : f.getTag();
    }

    // ---- the page ------------------------------------------------------------------------------------------

    /** focus: the tag of what gets the focus (a choice, a colour); null: the choice made. */
    private void build(Object focus) {
        root.removeAllViews();
        tiles.clear();
        swatches.clear();
        previews.clear();
        pics.clear();
        boolean narrow = Look.narrow(this), tv = Device.tv(this);
        int edge = ui.px(Look.edge(this));
        float page = Look.dw(this) - 2 * Look.edge(this); // design px

        LinearLayout head = col();
        head.addView(ui.eyebrow("Your profile"), LibraryUi.wrap());
        head.addView(ui.line("Profile picture", narrow ? 44 : 52, LibraryUi.TEXT, true), top(LibraryUi.wrap(), 10));
        TextView sub = ui.text("Shown to everyone on " + server.displayName() + ", in this app and on its website.", 22, LibraryUi.MUTED, 400);
        head.addView(sub, top(LibraryUi.wrap(), 10));

        save = ui.button(LibraryUi.PRIMARY, saving ? "Saving" : "Save", null, LibraryUi.S_64, this::save);
        TextView lucky = ui.button(LibraryUi.SECONDARY, "Surprise me", null, LibraryUi.S_64, this::surprise);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setClipChildren(false);
        int in = ui.inset();
        buttons.addView(lucky, new LinearLayout.LayoutParams(0, lucky.getLayoutParams().height, 1));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, save.getLayoutParams().height, 1);
        sl.leftMargin = ui.px(20) - 2 * in;
        buttons.addView(save, sl);

        View content;
        if (narrow) {
            // upright: one page that scrolls (the picture, the choices, the colours), Save where the thumb is
            float tile = (page - 5 * 22) / 6f;
            LinearLayout body = col();
            body.setPadding(edge, ui.px(56), edge, ui.px(24));
            body.addView(head);
            body.addView(preview(200, page, false), top(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 28));
            body.addView(label("Colour"), top(LibraryUi.wrap(), 32));
            body.addView(colours((page - 7 * 16) / 8f, 16, page), top(LibraryUi.wrap(), 16, -in));
            body.addView(label("Pictures"), top(LibraryUi.wrap(), 32));
            body.addView(placed(grid(pictures(), tile, 6), 16));
            body.addView(label("Emoji"), top(LibraryUi.wrap(), 32));
            body.addView(placed(grid(FaceArt.emoji(), tile, 6), 16));
            ScrollView sv = scroll(body, false);
            LinearLayout all = col();
            all.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bl.leftMargin = bl.rightMargin = edge - in;
            bl.topMargin = ui.px(12);
            bl.bottomMargin = ui.px(28);
            all.addView(buttons, bl);
            content = all;
        } else {
            // sideways and on a TV: the choices on the left (they scroll), the picture, colours and Save on the right
            float right = Math.min(764, page * .42f), gap = 68;
            float left = page - right - gap;
            int cols = Math.max(4, Math.min(9, (int) ((left + 22) / (76 + 22))));
            LinearLayout choices = col();
            choices.setPadding(0, 0, 0, ui.px(48));
            choices.addView(label("Pictures"));
            choices.addView(placed(grid(pictures(), 76, cols), 18));
            choices.addView(label("Emoji"), top(LibraryUi.wrap(), 36));
            choices.addView(placed(grid(FaceArt.emoji(), 76, cols), 18));

            boolean low = !tv; // a phone or tablet held sideways has less height: a smaller picture, and the side scrolls
            LinearLayout side = col();
            side.addView(preview(low ? 140 : 240, right, !low), new LinearLayout.LayoutParams(ui.px(right), ViewGroup.LayoutParams.WRAP_CONTENT));
            side.addView(label("Colour"), top(LibraryUi.wrap(), low ? 24 : 32));
            float sw = Math.min(68, (right - 7 * 24) / 8f);
            side.addView(colours(sw, (right - 8 * sw) / 7f, right), top(LibraryUi.wrap(), 16, -in));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ui.px(right) + 2 * in, ViewGroup.LayoutParams.WRAP_CONTENT);
            bl.topMargin = ui.px(low ? 20 : 34) - in;
            bl.leftMargin = -in;
            side.addView(buttons, bl);

            LinearLayout row = new LinearLayout(this);
            row.setClipChildren(false);
            row.setClipToPadding(false);
            int room = room();
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            cl.leftMargin = cl.topMargin = -room;
            row.addView(scroll(choices, true), cl);
            LinearLayout.LayoutParams sdl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            sdl.leftMargin = ui.px(gap) - room - (low ? room : 0);
            if (low) sdl.topMargin = sdl.rightMargin = -room;
            row.addView(low ? scroll(side, true) : side, sdl);

            LinearLayout all = col();
            all.setPadding(edge, ui.px(tv ? Math.max(72, Look.SAFE_Y + 24) : 40), edge, 0);
            all.addView(head);
            all.addView(row, top(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1), tv ? 36 : 24));
            content = all;
        }
        ui.mountHints(root, content, "OK", "Choose", "Y", "Surprise me", "Back", "Keep the old one");
        mark();
        View first = null;
        Object want = focus == null ? pick : focus;
        for (View v : tiles) if (want.equals(v.getTag())) first = v;
        for (View v : swatches) if (want.equals(v.getTag())) first = v;
        if (first == null && !tiles.isEmpty()) first = tiles.get(0);
        if (first != null) { final View f = first; f.post(f::requestFocus); }
    }

    private LinearLayout col() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        return l;
    }

    /**
     * A column that scrolls. room: the column gets ROOM px of padding at its left, top and right, where a focused
     * tile's ring and growth are drawn (a scroller cuts at its own edge): whoever places the scroller moves it that
     * much up and to the left, so the column's content stays where it was.
     */
    private ScrollView scroll(LinearLayout inside, boolean room) {
        final int air = ui.px(44);
        ScrollView sv = new ScrollView(this) {
            // the focused tile keeps some of the list above and below it, so there is always a line to move to in view
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) {
                return super.computeScrollDeltaToGetChildRectOnScreen(new android.graphics.Rect(r.left, r.top - air, r.right, r.bottom + air));
            }
            // cut at its own edge whatever is around it (the rows around it don't cut: their rings need the room)
            @Override protected void dispatchDraw(android.graphics.Canvas c) {
                c.save();
                c.clipRect(getScrollX(), getScrollY(), getScrollX() + getWidth(), getScrollY() + getHeight());
                super.dispatchDraw(c);
                c.restore();
            }
        };
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        if (room) inside.setPadding(room(), room(), room(), inside.getPaddingBottom());
        sv.addView(inside, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    /** The room a scrolling column keeps around its content: the ring, and a tile grown to 1.08. */
    private int room() { return ui.inset() + ui.px(5); }

    private static LinearLayout.LayoutParams top(LinearLayout.LayoutParams p, float designPx, int extraLeftPx, LibraryUi ui) {
        p.topMargin = ui.px(designPx);
        p.leftMargin += extraLeftPx;
        return p;
    }

    private LinearLayout.LayoutParams top(LinearLayout.LayoutParams p, float designPx) { return top(p, designPx, 0, ui); }

    /** With left: px added to the left margin (a grid's ring room is taken back, so its tiles line up with the labels). */
    private LinearLayout.LayoutParams top(LinearLayout.LayoutParams p, float designPx, int left) {
        top(p, designPx, left, ui);
        p.topMargin -= ui.inset();
        return p;
    }

    /** A grid under its label: it keeps the width grid() gave it; its ring room is taken back at the left and top. */
    private View placed(View grid, float designPx) {
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) grid.getLayoutParams();
        p.topMargin = ui.px(designPx) - ui.inset();
        p.leftMargin = -ui.inset();
        return grid;
    }

    private TextView label(String s) { return ui.text(s, 21, LibraryUi.TEXT, 700); }

    /** The choices of the first group: the letter, then the drawings. */
    private static List<String> pictures() {
        List<String> out = new ArrayList<>();
        out.add(FaceArt.INITIAL);
        out.addAll(FaceArt.drawn());
        return out;
    }

    /** Choices, cols to a line; size: a tile's circle in design px (22 between them). */
    private View grid(List<String> choices, float size, int cols) {
        int in = ui.inset(), gap = ui.px(22) - 2 * in, box = ui.px(size) + 2 * in;
        FlowRow g = new FlowRow(this, gap, gap);
        for (final String c : choices) {
            View t = round(c, colour, size, () -> choose(c));
            t.setTag(c);
            t.setContentDescription(FaceArt.INITIAL.equals(c) ? "Your letter" : c);
            tiles.add(t);
            g.addView(t, new ViewGroup.LayoutParams(box, box));
        }
        g.setLayoutParams(new LinearLayout.LayoutParams(cols * box + (cols - 1) * gap, ViewGroup.LayoutParams.WRAP_CONTENT));
        return g;
    }

    /** The colours on one line; size and gap in design px. */
    private View colours(float size, float gap, float room) {
        int in = ui.inset(), box = ui.px(size) + 2 * in;
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        int[] all = FaceArt.colours();
        for (int i = 0; i < all.length; i++) {
            final int c = all[i];
            View t = round(null, c, size, () -> colour(c));
            t.setTag(c);
            t.setContentDescription("Colour " + (i + 1));
            swatches.add(t);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(box, box);
            if (i > 0) lp.leftMargin = Math.round(gap * Look.k(this)) - 2 * in;
            row.addView(t, lp);
        }
        return row;
    }

    /** A round control showing a choice on a colour: the white ring while focused, growing a little. */
    private View round(String choice, int on, float size, Runnable click) {
        View v = new View(this);
        FaceArt.Pic[] two = {new FaceArt.Pic(choice, on, initial), new FaceArt.Pic(choice, on, initial)};
        v.setBackground(Look.control(this, two[0], two[1], size / 2f, Look.PAGE, ui.px(3), ui.px(4)));
        pics.put(v, two);
        Look.noShadow(v);
        ui.clickable(v, click);
        ui.lift(v, 1.08f);
        return v;
    }

    /** The picture big, the name, and how it looks small next to it (chip: on a TV and wide pages). */
    private View preview(float circle, float width, boolean chip) {
        LinearLayout card = col();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackground(ui.round(Look.CARD, 32));
        card.setPadding(ui.px(24), ui.px(chip ? 36 : 24), ui.px(24), ui.px(chip ? 36 : 24));
        card.addView(shown(circle), new LinearLayout.LayoutParams(ui.px(circle), ui.px(circle)));
        TextView n = ui.line(me.name, 32, LibraryUi.TEXT, true);
        card.addView(n, top(LibraryUi.wrap(), 16));
        if (chip) {
            LinearLayout line = new LinearLayout(this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.addView(ui.text("How others see you", 18, LibraryUi.MUTED, 400), LibraryUi.wrap());
            LinearLayout pill = new LinearLayout(this);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            pill.setBackground(ui.round(Look.RAISED, 26));
            pill.setPadding(ui.px(8), ui.px(8), ui.px(18), ui.px(8));
            pill.addView(shown(36), new LinearLayout.LayoutParams(ui.px(36), ui.px(36)));
            LinearLayout.LayoutParams nl = LibraryUi.wrap();
            nl.leftMargin = ui.px(10);
            pill.addView(ui.line(me.name, 18, LibraryUi.TEXT, false), nl);
            LinearLayout.LayoutParams pl = LibraryUi.wrap();
            pl.leftMargin = ui.px(16);
            line.addView(pill, pl);
            card.addView(line, top(LibraryUi.wrap(), 22));
        }
        return card;
    }

    /** The choice as it stands, at one size (not a control). */
    private View shown(float size) {
        View v = new View(this);
        FaceArt.Pic p = new FaceArt.Pic(pick, colour, initial);
        v.setBackground(p);
        pics.put(v, new FaceArt.Pic[]{p});
        previews.add(v);
        return v;
    }

    // ---- choosing ------------------------------------------------------------------------------------------

    private void choose(String c) { pick = c; mark(); }

    private void colour(int c) { colour = c; mark(); }

    /** Any picture on any colour (never the letter: that is no surprise); the focus goes to it. */
    private void surprise() {
        List<String> all = new ArrayList<>(FaceArt.drawn());
        all.addAll(FaceArt.emoji());
        all.remove(pick);
        pick = all.get(dice.nextInt(all.size()));
        int[] cs = FaceArt.colours();
        int was = colour;
        while (colour == was) colour = cs[dice.nextInt(cs.length)];
        mark();
        for (View v : tiles) if (pick.equals(v.getTag())) v.requestFocus();
    }

    /** Every tile, swatch and preview as the choice stands now. */
    private void mark() {
        for (View v : tiles) {
            for (FaceArt.Pic p : pics.get(v)) { p.colour = colour; p.chosen = pick.equals(p.pick); }
            v.invalidate();
        }
        for (View v : swatches) {
            for (FaceArt.Pic p : pics.get(v)) p.chosen = p.colour == colour;
            v.invalidate();
        }
        for (View v : previews) {
            for (FaceArt.Pic p : pics.get(v)) { p.pick = pick; p.colour = colour; }
            v.invalidate();
        }
    }

    @Override
    protected boolean keys(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_Y) {
            if (e.getAction() == KeyEvent.ACTION_UP && !saving) surprise();
            return true;
        }
        return super.keys(e);
    }

    // ---- saving --------------------------------------------------------------------------------------------

    private void save() {
        if (saving) return;
        saving = true;
        save.setText("Saving");
        final String base = Library.base(server), name = me.name, choice = colour + "|" + pick;
        final byte[] png = FaceArt.png(pick, colour, initial);
        final android.content.Context app = getApplicationContext();
        Work.NET.execute(() -> {
            Presence.me(base);
            final int id = Presence.myId();
            final RommApi.Reply r = id <= 0 ? null
                    : RommApi.putBytes(base + "/api/users/" + id, "avatar", "avatar.png", "image/png", png, 30_000);
            DebugLog.add(app, DebugLog.EVENT, "profile picture: " + (r == null ? "not sent (who you are isn't known)" : r.ok() ? "saved" : "not saved (" + r.code + ")"));
            if (r != null && r.ok()) {
                Prefs.file(app, Prefs.MAIN).edit().putString(CHOICE, choice).apply();
                Faces.learn(base, name, id, true, System.currentTimeMillis());
                Hangout.pictureChanged();
            }
            runOnUiThread(() -> {
                saving = false;
                if (r != null && r.ok()) {
                    Toasts.show(app, "Picture saved  ·  It shows on RomM too", Toasts.OK);
                    if (Ui.alive(this)) finish();
                    return;
                }
                if (!Ui.alive(this)) return;
                save.setText("Save");
                Toasts.show(this, said(r), Toasts.WARN);
            });
        });
    }

    /** Why the picture was not saved, and that the old one stays. */
    static String said(RommApi.Reply r) {
        String why = r == null || r.code == 0 ? "RomM didn't answer"
                : r.signedOut() ? "RomM wants you to sign in again"
                : r.forbidden() ? "This sign-in may not change your account"
                : "RomM didn't take the picture (" + r.code + ")";
        return why + "  ·  Your picture stays as it was";
    }
}
