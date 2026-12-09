package com.yosemite.arcade;

import android.view.View;
import android.view.ViewGroup;

/**
 * Children left to right, a new line when the next one doesn't fit (upright on a phone: a game's facts, a
 * line of buttons). A turn re-wraps it by itself. hGap / vGap in px, between the children's boxes (which keep
 * their focus-ring room: a negative gap overlaps the rooms, as elsewhere).
 */
final class FlowRow extends ViewGroup {
    private final int hGap, vGap;

    FlowRow(android.content.Context c, int hGap, int vGap) {
        super(c);
        this.hGap = hGap;
        this.vGap = vGap;
        setClipChildren(false);
        setClipToPadding(false);
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int mode = MeasureSpec.getMode(wSpec);
        int most = mode == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
        int x = 0, y = 0, lineH = 0, used = 0;
        boolean any = false;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            measureChildWithMargins(v, wSpec, 0, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), 0);
            MarginLayoutParams lp = (MarginLayoutParams) v.getLayoutParams();
            int cw = v.getMeasuredWidth() + lp.leftMargin + lp.rightMargin, ch = v.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
            if (any && x + hGap + cw > most) { y += lineH + vGap; x = 0; lineH = 0; }
            else if (any) x += hGap;
            x += cw;
            lineH = Math.max(lineH, ch);
            used = Math.max(used, x);
            any = true;
        }
        int w = used + getPaddingLeft() + getPaddingRight(), h = (any ? y + lineH : 0) + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(resolveSize(w, wSpec), resolveSize(h, hSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int most = r - l - getPaddingLeft() - getPaddingRight();
        int x = 0, y = 0, lineH = 0;
        boolean any = false;
        // a line's children are centred on the line: its children are gathered, then placed
        java.util.ArrayList<View> line = new java.util.ArrayList<>();
        java.util.ArrayList<Integer> xs = new java.util.ArrayList<>();
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            MarginLayoutParams lp = (MarginLayoutParams) v.getLayoutParams();
            int cw = v.getMeasuredWidth() + lp.leftMargin + lp.rightMargin, ch = v.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
            if (any && x + hGap + cw > most) {
                place(line, xs, y, lineH);
                line.clear();
                xs.clear();
                y += lineH + vGap; x = 0; lineH = 0;
            } else if (any) x += hGap;
            xs.add(x);
            x += cw;
            lineH = Math.max(lineH, ch);
            line.add(v);
            any = true;
        }
        place(line, xs, y, lineH);
    }

    private void place(java.util.List<View> line, java.util.List<Integer> xs, int y, int lineH) {
        for (int i = 0; i < line.size(); i++) {
            View v = line.get(i);
            MarginLayoutParams lp = (MarginLayoutParams) v.getLayoutParams();
            int left = getPaddingLeft() + xs.get(i) + lp.leftMargin;
            int top = getPaddingTop() + y + (lineH - v.getMeasuredHeight() - lp.topMargin - lp.bottomMargin) / 2 + lp.topMargin;
            v.layout(left, top, left + v.getMeasuredWidth(), top + v.getMeasuredHeight());
        }
    }

    @Override protected boolean checkLayoutParams(ViewGroup.LayoutParams p) { return p instanceof MarginLayoutParams; }
    @Override protected ViewGroup.LayoutParams generateDefaultLayoutParams() { return new MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); }
    @Override public ViewGroup.LayoutParams generateLayoutParams(android.util.AttributeSet attrs) { return new MarginLayoutParams(getContext(), attrs); }
    @Override protected ViewGroup.LayoutParams generateLayoutParams(ViewGroup.LayoutParams p) { return new MarginLayoutParams(p); }
}
