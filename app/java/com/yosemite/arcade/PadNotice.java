package com.yosemite.arcade;

import android.view.InputDevice;

/**
 * "A controller connected": said once per controller as it turns on (one pad can show up as several input
 * devices at once), so it's clear the TV has it and what it does next. Each screen says it its own way.
 */
final class PadNotice {
    private PadNotice() { }

    private static String lastDescriptor;
    private static long lastAt;

    /** The controller's name when this new input device is a controller not just announced, else null. */
    static String connected(int deviceId) {
        InputDevice d = InputDevice.getDevice(deviceId);
        if (!PadBridge.isController(d)) return null;
        long now = System.currentTimeMillis();
        if (d.getDescriptor().equals(lastDescriptor) && now - lastAt < 5000) return null;
        lastDescriptor = d.getDescriptor();
        lastAt = now;
        String n = d.getName();
        return n == null || n.trim().isEmpty() ? "A controller" : n.trim();
    }

    /** For Yosemite Arcade's own screens (TvActivity): a toast while one of them is in front. */
    static android.hardware.input.InputManager.InputDeviceListener forScreen(final android.app.Activity a) {
        return new android.hardware.input.InputManager.InputDeviceListener() {
            @Override public void onInputDeviceAdded(int id) {
                String n = connected(id);
                if (n != null) Toasts.show(a, n + (Device.tv(a) ? " connected · it works like the remote here, and plays in games"
                        : " connected · it works the menus here, and plays in games"), Toasts.OK, 3500);
            }
            @Override public void onInputDeviceChanged(int id) { }
            @Override public void onInputDeviceRemoved(int id) { }
        };
    }
}
