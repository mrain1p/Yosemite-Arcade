package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.view.Surface;

/**
 * A folding phone half folded on its side, like a laptop (never on a TV): the game screen then puts the picture above
 * the fold and the controller below it (StreamTouchPad). Android 11+ reports the hinge's angle (a hinge-angle sensor);
 * the phone's rotation says where the fold runs. On a book-style Fold (Galaxy Z Fold, Pixel Fold) the fold runs top to
 * bottom held the natural way, so turned on its side (90 or 270) and full screen, it runs across the middle. Plain
 * Android can't tell the fold's exact place (the phone maker's window library can): the middle is taken.
 *
 * Listens only while the game screen is in front (resume / pause), and tells its owner only when the answer flips.
 */
final class Hinge implements SensorEventListener {
    /** Sensor.TYPE_HINGE_ANGLE (Android 11, API 30), written out: the build's older Android reads it as a number. */
    static final int TYPE_HINGE_ANGLE = 36;
    /** Half folded: comes on between these angles (degrees open)... */
    static final float ON_FROM = 45, ON_TO = 135;
    /** ...and stays on between these, so a hand's wobble doesn't flick the layout back and forth. */
    static final float STAY_FROM = 30, STAY_TO = 150;

    private final Activity a;
    private final Runnable changed;
    private final SensorManager sensors;
    private final Sensor sensor;
    private float angle = 180; // flat open until a reading says otherwise
    private boolean on, listening;

    private Hinge(Activity a, Runnable changed, SensorManager sensors, Sensor sensor) {
        this.a = a;
        this.changed = changed;
        this.sensors = sensors;
        this.sensor = sensor;
    }

    /** A phone with a hinge sensor (Android 11+), or null: a TV, older Android, anything that doesn't fold. */
    static Hinge make(Activity a, Runnable changed) {
        if (Device.tv(a) || Build.VERSION.SDK_INT < 30) return null;
        try {
            SensorManager sm = (SensorManager) a.getSystemService(Context.SENSOR_SERVICE);
            Sensor s = sm == null ? null : sm.getDefaultSensor(TYPE_HINGE_ANGLE);
            return s == null ? null : new Hinge(a, changed, sm, s);
        } catch (Exception e) {
            return null;
        }
    }

    /** The game screen is in front: listen (readings come on the main thread). */
    void resume() {
        if (listening) return;
        listening = true;
        sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL);
    }

    /** The game screen went behind, or ends: stop listening. */
    void pause() {
        if (!listening) return;
        listening = false;
        sensors.unregisterListener(this);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e == null || e.values == null || e.values.length == 0) return;
        angle = e.values[0];
        boolean was = on;
        if (flat() != was) changed.run();
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) { }

    /** Main thread: half folded on its side now (the last angle read, the rotation and the window as they are now). */
    @SuppressWarnings("deprecation")
    boolean flat() {
        int rotation = a.getWindowManager().getDefaultDisplay().getRotation();
        on = tableTop(angle, on, rotation, Device.tablet(a), a.isInMultiWindowMode());
        return on;
    }

    /**
     * Half folded on its side: a tablet-sized window (the Fold open), full screen, turned 90 or 270 (Surface.ROTATION_90
     * / _270), the hinge between ON_FROM and ON_TO degrees, or between STAY_FROM and STAY_TO when it was already (was).
     */
    static boolean tableTop(float angle, boolean was, int rotation, boolean tablet, boolean multiWindow) {
        if (!tablet || multiWindow || rotation != Surface.ROTATION_90 && rotation != Surface.ROTATION_270) return false;
        return was ? angle >= STAY_FROM && angle <= STAY_TO : angle >= ON_FROM && angle <= ON_TO;
    }
}
