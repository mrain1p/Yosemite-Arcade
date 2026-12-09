package com.yosemite.arcade;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * The frame of a list page (boards "Games grid" and "All collections of one kind"): a header that scrolls away with
 * the grid (eyebrow, title, the page's own controls), the grid under it, the letter slider down the right edge and
 * the note for an empty or failed list. GamesActivity's grid and CollectionsActivity each own one and keep their own
 * adapter, cells, controls and title words.
 * On a TV the header is HEAD_H tall. By finger the grid, the slider and the note start under the header however tall
 * it is (placeUnderHeader), and upright (arrange) the header wraps and the grid fills the width, with room for the
 * slider at the right.
 */
final class LetterGrid {

    /** The header's height on a TV and sideways: the first row's art starts there. */
    static final float HEAD_H = 300;

    /** A cell shows it is the selected one (its ring, a little larger) or not. */
    interface Marker { void mark(View cell, boolean on); }

    /** The slider's letter for a cell (-1: leave the slider as it is). */
    interface LetterOf { int at(int pos); }

    /** Before the grid jumps to a letter's first cell (a paged list loads that page). */
    interface Jumping { void to(int pos); }

    final TvActivity a;
    final LibraryUi ui;
    final LinearLayout head;
    final TextView eyebrow, title, empty;
    final GridView grid;
    final BrowseUi.Slider slider;
    /** The page's controls in the header (Sort, Filter, ...): swapped by arrange. */
    View controls;
    /** Null: a cell's letter is the latest letter that starts at or before it (a list sorted by name). */
    LetterOf letterOf;
    Jumping jumping;

    private final Marker marker;
    private final int[] firstAt = new int[BrowseUi.LETTERS.length()];

    /**
     * Builds the frame into content (the header, then the grid, the slider and the note). colW: a column's width in
     * px with the ring's room; cols: the TV's number of columns; rowGap: the vertical spacing in px.
     */
    LetterGrid(TvActivity a, LibraryUi ui, BrowseUi bu, FrameLayout content, String eyebrowText, View controls,
               int colW, int cols, int rowGap, Marker marker) {
        this.a = a;
        this.ui = ui;
        this.marker = marker;
        this.controls = controls;
        Arrays.fill(firstAt, -1);
        int in = ui.inset();

        head = new LinearLayout(a);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.BOTTOM);
        head.setBackgroundColor(LibraryUi.BG);
        head.setClipChildren(false);
        head.setClipToPadding(false);
        head.setPadding(ui.px(96), 0, ui.px(96), ui.px(30) - in);
        eyebrow = ui.eyebrow(eyebrowText);
        head.addView(eyebrow);
        title = ui.line("", 56, LibraryUi.TEXT, true);
        LinearLayout.LayoutParams tl = LibraryUi.wrap();
        tl.topMargin = ui.px(10);
        head.addView(title, tl);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.topMargin = ui.px(24) - in;
        head.addView(controls, cl);
        content.addView(head, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.px(HEAD_H), Gravity.TOP));

        // by finger the grid counts its columns from its width (a turn re-counts them); the TV's is fixed
        grid = Device.touch(a) ? new BrowseUi.AutoGrid(a, colW, 0) : new GridView(a);
        grid.setId(View.generateViewId());
        grid.setNumColumns(cols);
        grid.setColumnWidth(colW);
        grid.setStretchMode(GridView.STRETCH_SPACING);
        grid.setVerticalSpacing(rowGap);
        grid.setVerticalScrollBarEnabled(false);
        grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        grid.setClipToPadding(false);
        grid.setClipChildren(false);
        grid.setPadding(0, ui.px(HEAD_H) - in, 0, ui.px(40)); // the art's top at HEAD_H (cells carry the ring's room)
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        grid.setDrawSelectorOnTop(false);
        grid.setFocusable(true);
        grid.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            View last;
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (last != null) marker.mark(last, false);
                if (grid.hasFocus()) marker.mark(v, true);
                last = v;
                markLetter(pos);
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        grid.setOnFocusChangeListener((v, has) -> { View s = grid.getSelectedView(); if (s != null) marker.mark(s, has); });
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(ui.px(1728) + 2 * in, ViewGroup.LayoutParams.MATCH_PARENT);
        gl.leftMargin = ui.px(96) - in;
        content.addView(grid, gl);

        slider = bu.new Slider();
        FrameLayout.LayoutParams sl = slider.params();
        sl.topMargin = ui.px(HEAD_H) - in;
        slider.pick = this::jump;
        slider.done = () -> grid.requestFocus();
        slider.setVisibility(View.GONE);
        content.addView(slider, sl);

        empty = ui.text("", 22, LibraryUi.MUTED, 400);
        empty.setVisibility(View.GONE);
        FrameLayout.LayoutParams el = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        el.leftMargin = ui.px(96);
        el.topMargin = ui.px(HEAD_H + 30);
        content.addView(empty, el);

        BrowseUi.follow(grid, head, slider, Device.touch(a) ? 0 : ui.px(HEAD_H), null); // (by finger: the header's own height)
        if (Device.touch(a)) { // the header's height decides where the grid starts (upright it wraps)
            head.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (b - t != ob - ot) placeUnderHeader(b - t); });
        }
    }

    /** Down from these header controls lands in the grid (it lies under the header, so Android's own search misses it). */
    void downInto(View... vs) {
        for (View v : vs) {
            if (v == null) continue;
            if (v instanceof LinearLayout) {
                LinearLayout seg = (LinearLayout) v;
                for (int i = 0; i < seg.getChildCount(); i++) seg.getChildAt(i).setNextFocusDownId(grid.getId());
            } else {
                v.setNextFocusDownId(grid.getId());
            }
        }
    }

    /** An empty or failed list says so under the header (null: the note goes). */
    void note(String words) {
        if (words != null) empty.setText(words);
        empty.setVisibility(words == null ? View.GONE : View.VISIBLE);
    }

    // ---- the way the phone is held ----------------------------------------------------------------------------

    /**
     * The header and grid for the way the phone is held (touch only; the grid and what it loaded stay): upright, a
     * smaller muted title and the page's narrow controls, the header as tall as it needs, the grid across the page
     * with room for the slider at the right. Sideways, the TV's header and grid. The owner sizes its own cells.
     */
    void arrange(boolean narrow, View newControls) {
        int in = ui.inset(), e = ui.px(ui.edge());
        // upright the list's name is on the Back bar: the header keeps only how many there are; sideways the TV's title
        eyebrow.setVisibility(narrow ? View.GONE : View.VISIBLE);
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(narrow ? 26 : 56));
        title.setTextColor(narrow ? LibraryUi.MUTED : LibraryUi.TEXT);
        title.setTypeface(narrow ? Look.font(400) : android.graphics.Typeface.DEFAULT_BOLD);
        ((LinearLayout.LayoutParams) title.getLayoutParams()).topMargin = narrow ? 0 : ui.px(10);
        int at = head.indexOfChild(controls);
        ViewGroup.LayoutParams cl = controls.getLayoutParams();
        head.removeView(controls);
        controls = newControls;
        head.addView(controls, at, cl);
        head.setPadding(e, narrow ? ui.px(8) : 0, e, ui.px(30) - in);
        FrameLayout.LayoutParams hl = (FrameLayout.LayoutParams) head.getLayoutParams();
        hl.height = narrow ? ViewGroup.LayoutParams.WRAP_CONTENT : ui.px(HEAD_H);
        head.setLayoutParams(hl);
        FrameLayout.LayoutParams gl = (FrameLayout.LayoutParams) grid.getLayoutParams();
        gl.width = narrow ? ViewGroup.LayoutParams.MATCH_PARENT : ui.px(1728) + 2 * in;
        gl.leftMargin = e - in;
        gl.rightMargin = narrow ? ui.px(36 + 52 + 12) : 0; // upright: room for the letter slider at the right
        grid.setLayoutParams(gl);
        slider.hand(narrow);
    }

    /** The phone turned: arrange (for a new form) and keep the same cell in view; nothing is loaded again. */
    void turned(boolean newForm, Runnable arrange) {
        final int pos = grid.getFirstVisiblePosition();
        if (newForm) arrange.run();
        grid.post(() -> { if (pos > 0 && grid.getAdapter() != null && pos < grid.getAdapter().getCount()) grid.setSelection(pos); });
    }

    /** By finger: the grid's first row, the letter slider and the empty note start under the header, however tall it is. */
    private void placeUnderHeader(int headH) {
        int in = ui.inset();
        boolean moved = grid.getPaddingTop() != headH - in;
        grid.setPadding(0, headH - in, 0, ui.px(40));
        // a grid keeps its first row where it was drawn: at the top of the list it starts under the new header again
        // (a turn, a header that grew), or the header would sit shifted over it
        if (moved && grid.getFirstVisiblePosition() == 0 && grid.getChildCount() > 0) grid.post(() -> grid.setSelection(0));
        FrameLayout.LayoutParams sl = (FrameLayout.LayoutParams) slider.getLayoutParams();
        if (sl.topMargin != headH - in) { sl.topMargin = headH - in; slider.setLayoutParams(sl); }
        FrameLayout.LayoutParams el = (FrameLayout.LayoutParams) empty.getLayoutParams();
        if (el.topMargin != headH + ui.px(30)) { el.topMargin = headH + ui.px(30); el.leftMargin = ui.px(ui.edge()); empty.setLayoutParams(el); }
    }

    // ---- letters ----------------------------------------------------------------------------------------------

    /** Where each letter starts (firstOf / fromIndex; null: no letters, the slider goes). */
    void letters(int[] starts) {
        Arrays.fill(firstAt, -1);
        if (starts == null) { slider.setVisibility(View.GONE); return; }
        boolean[] have = new boolean[firstAt.length];
        boolean any = false;
        for (int i = 0; i < firstAt.length && i < starts.length; i++) { firstAt[i] = starts[i]; have[i] = starts[i] >= 0; any |= have[i]; }
        slider.setHave(have);
        slider.setVisibility(any ? View.VISIBLE : View.GONE);
        markLetter(Math.max(0, grid.getSelectedItemPosition()));
    }

    /** The slider shows the letter of the selected cell. */
    void markLetter(int pos) {
        if (slider.getVisibility() != View.VISIBLE || pos < 0) return;
        if (letterOf == null) { slider.show(letterAt(firstAt, pos)); return; }
        int l = letterOf.at(pos);
        if (l >= 0) slider.show(l);
    }

    /** The slider picked a letter: the grid goes to its first cell. */
    private void jump(int letter) {
        int pos = firstAt[letter];
        if (pos < 0) return;
        if (jumping != null) jumping.to(pos);
        grid.setSelection(pos);
    }

    /** The first position of each slider letter (BrowseUi.LETTERS; -1: none) in a list of names as it is shown. */
    static int[] firstOf(List<String> names) {
        int[] at = new int[BrowseUi.LETTERS.length()];
        Arrays.fill(at, -1);
        for (int i = 0; i < names.size(); i++) {
            int l = BrowseUi.letterOf(names.get(i));
            if (at[l] < 0) at[l] = i;
        }
        return at;
    }

    /**
     * The first position of each slider letter from RomM's char_index (a first character -> where it starts; a list
     * sorted by name): letters by their capital, anything else under "#", the earliest start of each kept.
     */
    static int[] fromIndex(Map<String, Integer> index) {
        int[] at = new int[BrowseUi.LETTERS.length()];
        Arrays.fill(at, -1);
        for (Map.Entry<String, Integer> e : index.entrySet()) {
            String k = e.getKey();
            int pos = e.getValue() == null ? -1 : e.getValue();
            if (pos < 0 || k == null || k.isEmpty()) continue;
            char c = Character.toUpperCase(k.charAt(0));
            int letter = c >= 'A' && c <= 'Z' ? c - 'A' + 1 : 0;
            if (at[letter] < 0 || pos < at[letter]) at[letter] = pos;
        }
        return at;
    }

    /** In a list sorted by name, a position's letter: the one starting latest at or before it (-1: none yet). */
    static int letterAt(int[] starts, int pos) {
        int cur = -1;
        for (int i = 0; i < starts.length; i++) if (starts[i] >= 0 && starts[i] <= pos && (cur < 0 || starts[i] >= starts[cur])) cur = i;
        return cur;
    }
}
