package com.yosemite.arcade;

/**
 * Who holds your own picture's texture from a TV's webcam (LocalMedia.SelfTexture): the camera, from its start until
 * it is closed, and at most one view at a time. It is let go once neither does, never while a view still shows it
 * (that view lets go of it later) nor while the camera still draws into it. Plain Java; any thread.
 */
final class SelfHold {
    private Object view;
    private boolean cameraDone, released;

    /** v shows it from now on; false when another view does, or it is gone. */
    synchronized boolean take(Object v) {
        if (released || view != null && view != v) return false;
        view = v;
        return true;
    }

    /** v no longer shows it. True: let it go now. */
    synchronized boolean drop(Object v) {
        if (view == v) view = null;
        return releaseNow();
    }

    /** v let go of it itself (it shows a newer one now): nothing more to let go. */
    synchronized void gone(Object v) {
        if (view == v) view = null;
        released = true;
    }

    /** The camera is closed and draws into it no more. True: let it go now. */
    synchronized boolean cameraDone() {
        if (cameraDone) return false;
        cameraDone = true;
        return releaseNow();
    }

    private boolean releaseNow() {
        if (!cameraDone || view != null || released) return false;
        released = true;
        return true;
    }
}
