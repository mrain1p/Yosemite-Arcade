package android.view.animation;

/** Test stand-in: Look's EASE is made as Look loads; a test reading Look's runtime values (the safe line) needs it to load. */
public class PathInterpolator implements android.animation.TimeInterpolator {
    public PathInterpolator(float x1, float y1, float x2, float y2) { }
    @Override public float getInterpolation(float t) { return t; }
}
