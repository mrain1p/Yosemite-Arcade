package com.yosemite.arcade;

import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Getting around the library by remote: a name for each focusable so a redraw puts the selection back (key,
 * find), Up and Down from section to section (into a row: the item last used there), the billboard following Jump
 * back in, rows scrolled sideways and the page scrolled to keep the focused section in view. Main thread.
 */
final class LibraryFocus {

    private final LibraryActivity a;

    LibraryFocus(LibraryActivity a) { this.a = a; }

    View find(String key) {
        for (Map.Entry<View, String> e : a.keys.entrySet()) {
            if (key.equals(e.getValue()) && e.getKey().isAttachedToWindow()) return e.getKey();
        }
        return null;
    }

    /** Names a focusable (the first focusable in v) so a rebuild can put the selection back on it. Returns it. */
    View key(View v, String key) {
        View f = focusableOf(v);
        if (f != null) a.keys.put(f, key);
        return f;
    }

    private static View focusableOf(View v) {
        if (v == null) return null;
        if (v.isFocusable()) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = focusableOf(g.getChildAt(i));
                if (f != null) return f;
            }
        }
        return null;
    }

    boolean isTab(View v) {
        for (TextView t : a.tabViews) if (t == v) return true;
        return false;
    }

    boolean inBar(View v) {
        while (v != null) {
            if (v == a.topBar || (a.bar != null && a.bar.compact != null && (v == a.bar.compact || v == a.bar.tabs))) return true;
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return false;
    }

    /** The page section (a direct child of the column) a view sits in, or null. */
    View sectionOf(View v) {
        if (a.column == null) return null;
        while (v != null && v.getParent() != a.column) v = v.getParent() instanceof View ? (View) v.getParent() : null;
        return v;
    }

    static List<View> focusables(View section) {
        ArrayList<View> out = new ArrayList<>();
        section.addFocusables(out, View.FOCUS_DOWN);
        return out;
    }

    private static HorizontalScrollView hsvIn(View v, int depth) {
        if (v instanceof HorizontalScrollView) return (HorizontalScrollView) v;
        if (depth <= 0 || !(v instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            HorizontalScrollView h = hsvIn(g.getChildAt(i), depth - 1);
            if (h != null) return h;
        }
        return null;
    }

    /** A sideways-scrolling row of covers or tiles (as opposed to a grid or a line of buttons). */
    static boolean isRow(View section) { return hsvIn(section, 3) != null; }

    private static HorizontalScrollView hsvOf(View v) {
        while (v != null) {
            if (v instanceof HorizontalScrollView) return (HorizontalScrollView) v;
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return null;
    }

    /**
     * The focus moved: the billboard follows a Jump back in cover, a row scrolls sideways to keep the item 96 px from
     * the screen's edges, the page scrolls to keep the whole section between Look.SCROLL_TOP and Look.SCROLL_BOTTOM px from the top.
     */
    void focused(View now) {
        if (now == null || a.scroll == null || a.restoring) return;
        String k = a.keys.get(now);
        if (k != null && k.startsWith("jump:") && a.data != null) { // named by the game, so a refresh keeps the same one
            try {
                int id = Integer.parseInt(k.substring(5));
                int i = -1;
                for (int j = 0; j < Math.min(7, a.data.played.size()); j++) if (a.data.played.get(j).id == id) { i = j; break; }
                // (upright on a phone the billboard stays on the newest game: the row under it leaves that one out)
                if (i >= 0 && i != a.homePage.heroIndex && !a.homePage.heroNarrow && UiPrefs.homeBackdrop(a) != UiPrefs.BACKDROP_STILL) { a.homePage.heroIndex = i; a.homePage.fillHero(); }
            } catch (NumberFormatException ignored) { } // "jump:all"
        }
        HorizontalScrollView h = hsvOf(now);
        if (h != null) Look.scrollIntoView(h, now);
        View sec = sectionOf(now);
        if (sec == null) return;
        if (a.tab == 0 && a.homePage.heroSection != null && sec.getParent() == a.column && a.column.indexOfChild(sec) <= a.column.indexOfChild(a.homePage.jumpSection)) {
            scrollTo(0); // the billboard and its strip: always the top of the page
            return;
        }
        Look.scrollIntoView(a.scroll, sec.getHeight() <= a.ui.px(830) ? sec : now);
    }

    private void scrollTo(int y) {
        if (a.scroll == null || a.scroll.getScrollY() == y) return;
        android.animation.ObjectAnimator an = android.animation.ObjectAnimator.ofInt(a.scroll, "scrollY", y).setDuration(Look.SCROLL_MS);
        an.setInterpolator(Look.EASE);
        an.start();
    }

    /**
     * Up and Down between the page's sections. Into a row: the item last used there, else its first (Android's
     * own search picks whatever is nearest, which drifts sideways row after row). Up from the top: the open tab
     * (not whichever tab happens to be above). Down from a tab: that tab's first item.
     */
    boolean moveVertically(boolean down) {
        View f = a.getCurrentFocus();
        if (f == null) return false;
        if (inBar(f)) {
            if (!down) return true;
            for (int i = 0; i < a.tabViews.length; i++) if (a.tabViews[i] == f && i != a.tab) a.showTab(i);
            // the row under the top bar: Home's Resume, Consoles' Sort / Filter bar (the chosen sort), else the first item
            View to = a.homePage.heroPlay != null ? a.homePage.heroPlay : a.tab == 1 ? find("csort:" + UiPrefs.consoleSort(a)) : null;
            if (to == null) to = a.firstItem;
            if (to != null) { to.requestFocus(); return true; }
            return false;
        }
        View sec = sectionOf(f);
        if (sec == null) return false;
        if (isRow(sec) || sec == a.homePage.heroSection) a.lastIn.put(sec, f);
        int i = a.column.indexOfChild(sec);
        for (int j = i + (down ? 1 : -1); j >= 0 && j < a.column.getChildCount(); j += down ? 1 : -1) {
            View s = a.column.getChildAt(j);
            if (!s.hasFocusable()) continue;
            View t = a.entries.get(s);
            if (s == a.homePage.heroSection) { // the billboard's buttons: the one you last used there (Resume at first)
                View was = a.lastIn.get(s);
                if (was != null && was.isAttachedToWindow() && was.getVisibility() == View.VISIBLE && sectionOf(was) == s) t = was;
            }
            if (t == null || !t.isAttachedToWindow()) {
                if (!isRow(s)) return false; // a grid or buttons: the nearest one is right
                t = a.lastIn.get(s);
                if (t == null || !t.isAttachedToWindow() || sectionOf(t) != s) {
                    List<View> items = focusables(s);
                    t = items.isEmpty() ? null : items.get(0);
                }
            }
            if (t == null) return false;
            t.requestFocus();
            return true;
        }
        if (!down) { // nothing above: the tabs
            scrollTo(0);
            a.tabViews[a.tab].requestFocus();
            return true;
        }
        // past the last row: show what's left under it (Your library's numbers)
        if (a.scroll != null && a.scroll.getChildCount() > 0) scrollTo(Math.max(0, a.scroll.getChildAt(0).getHeight() - a.scroll.getHeight()));
        return true;
    }
}
