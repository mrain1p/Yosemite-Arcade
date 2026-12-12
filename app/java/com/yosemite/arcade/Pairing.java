package com.yosemite.arcade;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * Pairing a Bluetooth controller without leaving the app: the TV looks for devices in pairing mode, the player
 * picks one, Android pairs it and connects it as a controller by itself. Nothing here leaves the screen, so a
 * running game keeps running (the system's own Bluetooth settings would close it).
 *
 * Android 12 and later only: there the app may ask for "Nearby devices". Before that, looking for Bluetooth
 * devices needs the location permission, which this app does not ask for; those TVs get {@code fallback}
 * (the TV's own Bluetooth settings). Main thread.
 */
final class Pairing {

    private Pairing() { }

    static final int REQUEST = 45;
    private static final String SCAN = "android.permission.BLUETOOTH_SCAN", CONNECT = "android.permission.BLUETOOTH_CONNECT";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** How long one look lasts when nothing ends it sooner (Android's own inquiry takes about 12 s). */
    private static final long LOOK_MS = 14_000;
    /** After the first find: a little longer, so two controllers in pairing mode both make the list. */
    private static final long SETTLE_MS = 2_500;

    private static Runnable waitingFallback;   // while the permission question is up
    private static Activity owner;
    private static Dlg dlg;
    private static BroadcastReceiver receiver;
    private static final List<BluetoothDevice> found = new ArrayList<>();
    private static BluetoothDevice pairing;
    /** True only while the "Looking" dialog is up: once the list shows, later finds and the search ending must not redraw it. */
    private static boolean looking;
    private static long startedAt;
    private static final Runnable LIST = Pairing::list;
    /** Low-energy controllers (Xbox, newer 8BitDo...) say what they are only in their advert: "I am an input device". */
    private static final android.os.ParcelUuid HID = android.os.ParcelUuid.fromString("00001812-0000-1000-8000-00805f9b34fb");
    private static android.bluetooth.le.ScanCallback leScan;

    /** In-app pairing works on this device (else the caller's fallback is the only way). */
    static boolean here(Context c) {
        if (Build.VERSION.SDK_INT < 31 || !c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)) return false;
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        return ad != null;
    }

    /**
     * The device's own screen for pairing a controller, for where in-app pairing isn't possible. Leaves the app.
     * A Google TV has no Bluetooth settings screen to open by that name (seen on the Google TV Streamer, Android 14):
     * its "pair accessory" screen answers to Android TV's own action. False: this device opened neither.
     */
    static boolean systemScreen(Activity a) {
        String[] actions = {android.provider.Settings.ACTION_BLUETOOTH_SETTINGS, "com.google.android.intent.action.CONNECT_INPUT"};
        for (String action : actions) {
            try { a.startActivity(new Intent(action)); return true; } catch (Exception ignored) { }
        }
        return false;
    }

    /** fallback: what to do where in-app pairing isn't possible (old Android, Bluetooth off, permission refused). */
    static void start(Activity a, Runnable fallback) {
        if (!here(a)) { fallback.run(); return; }
        if (!LocalMedia.allowed(a, SCAN) || !LocalMedia.allowed(a, CONNECT)) {
            waitingFallback = fallback;
            a.requestPermissions(new String[]{SCAN, CONNECT}, REQUEST);
            return;
        }
        look(a, fallback);
    }

    /** From the Activity's onRequestPermissionsResult. */
    static void onPermission(Activity a, int code, int[] results) {
        if (code != REQUEST) return;
        Runnable fb = waitingFallback;
        waitingFallback = null;
        if (fb == null) return;
        boolean ok = results.length > 0;
        for (int r : results) ok &= r == PackageManager.PERMISSION_GRANTED;
        if (ok) look(a, fb);
        else Toasts.show(a, "Without “Nearby devices” the app can't look for controllers. Pair it in "
                + (Device.tv(a) ? "the TV's own settings instead." : Device.here(a) + "'s Bluetooth settings instead."), Toasts.WARN, 4500);
    }

    private static void look(final Activity a, final Runnable fallback) {
        final BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        try {
            if (ad == null || !ad.isEnabled()) { fallback.run(); return; }
            end();
            owner = a;
            looking = true;
            startedAt = android.os.SystemClock.uptimeMillis();
            found.clear();
            receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) { Pairing.onReceive(i); }
            };
            IntentFilter f = new IntentFilter(BluetoothDevice.ACTION_FOUND);
            f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
            f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
            a.registerReceiver(receiver, f);
            ad.cancelDiscovery();
            if (!ad.startDiscovery()) { end(); fallback.run(); return; }
            android.bluetooth.le.BluetoothLeScanner le = ad.getBluetoothLeScanner();
            if (le != null) {
                leScan = new android.bluetooth.le.ScanCallback() {
                    @Override public void onScanResult(int type, android.bluetooth.le.ScanResult r) {
                        try { if (r != null && r.getDevice() != null && named(r.getDevice())) add(r.getDevice()); } catch (SecurityException ignored) { }
                    }
                };
                le.startScan(java.util.Collections.singletonList(new android.bluetooth.le.ScanFilter.Builder().setServiceUuid(HID).build()),
                        new android.bluetooth.le.ScanSettings.Builder().setScanMode(android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_LATENCY).build(), leScan);
            }
        } catch (SecurityException e) {
            end();
            fallback.run();
            return;
        }
        DebugLog.add(a, DebugLog.EVENT, "Pairing: looking for controllers");
        dlg = Ui.dialog(a, "Pair a controller")
                .setMessage("Put the controller in pairing mode: hold its pair button until the light blinks fast. "
                        + "Looking for it…")
                .setBusy(true)
                .setNegativeButton("Cancel", null)
                .setOnDismissListener(d -> { if (d == dlg) end(); })
                .show();
        MAIN.postDelayed(LIST, LOOK_MS);
    }

    private static void onReceive(Intent i) {
        final Activity a = owner;
        if (a == null) return;
        String act = i.getAction();
        BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        try {
            if (BluetoothDevice.ACTION_FOUND.equals(act)) {
                if (d != null && candidate(d)) add(d);
            } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(act)) {
                // (a search that was cut short to start this one also reports its end: not ours)
                if (looking && android.os.SystemClock.uptimeMillis() - startedAt > 3000) { MAIN.removeCallbacks(LIST); MAIN.post(LIST); }
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(act)) {
                if (d == null || pairing == null || !d.getAddress().equals(pairing.getAddress())) return;
                int st = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE);
                if (st == BluetoothDevice.BOND_BONDED) {
                    String n = name(d);
                    DebugLog.add(a, DebugLog.EVENT, "Pairing: paired a controller");
                    end();
                    Toasts.show(a, n + " is paired. Press a button on it to take a seat.", Toasts.OK, 4500);
                } else if (st == BluetoothDevice.BOND_NONE) {
                    DebugLog.add(a, DebugLog.EVENT, "Pairing: the controller did not pair");
                    final Runnable again = () -> start(a, () -> { });
                    end();
                    Dlg.confirm(a, "That didn't pair", "Put the controller in pairing mode again (the light blinks fast) and keep it close to "
                            + (Device.tv(a) ? "the TV." : Device.here(a) + "."),
                            "Cancel", "Look again", false, again);
                }
            }
        } catch (SecurityException ignored) { }
    }

    private static void add(BluetoothDevice d) {
        if (owner == null || !looking) return;
        for (BluetoothDevice o : found) if (o.getAddress().equals(d.getAddress())) return;
        found.add(d);
        MAIN.removeCallbacks(LIST);
        MAIN.postDelayed(LIST, SETTLE_MS);
    }

    /** Not paired yet and it has a name to show. */
    private static boolean named(BluetoothDevice d) {
        if (d.getBondState() != BluetoothDevice.BOND_NONE) return false;
        String n = d.getName();
        return n != null && !n.trim().isEmpty();
    }

    /** From the classic search: only what calls itself an input device (controllers, keyboards). The room's TVs,
     *  speakers and headsets are found too and would bury the controller. */
    private static boolean candidate(BluetoothDevice d) {
        if (!named(d)) return false;
        BluetoothClass c = d.getBluetoothClass();
        return c != null && c.getMajorDeviceClass() == BluetoothClass.Device.Major.PERIPHERAL;
    }

    private static String name(BluetoothDevice d) {
        try {
            String n = d.getName();
            return n == null || n.trim().isEmpty() ? "The controller" : n.trim();
        } catch (SecurityException e) {
            return "The controller";
        }
    }

    /** The look is over (or settled): what was found, to pick from. */
    private static void list() {
        final Activity a = owner;
        if (a == null || !looking) return;
        looking = false;
        MAIN.removeCallbacks(LIST);
        final List<BluetoothDevice> got = new ArrayList<>(found);
        Dlg old = dlg;
        dlg = null;
        if (old != null) old.dismiss();
        try { BluetoothAdapter.getDefaultAdapter().cancelDiscovery(); } catch (Exception ignored) { }
        stopLeScan(); // (the low-latency scan ran on through the picker and the bonding, CL-D6)
        if (!Ui.alive(a)) { end(); return; }
        if (got.isEmpty()) {
            end();
            Dlg.confirm(a, "No controller found", "Put it in pairing mode first: hold its pair button until the light blinks fast. "
                    + "A controller that is already paired just needs a button press.", "Cancel", "Look again", false, () -> start(a, () -> { }));
            return;
        }
        CharSequence[] names = new CharSequence[got.size()];
        for (int i = 0; i < names.length; i++) names[i] = name(got.get(i));
        Icons.Icon[] pads = new Icons.Icon[names.length];
        java.util.Arrays.fill(pads, Icons.I.PAD);
        dlg = Ui.dialog(a, "Pair which one?")
                .setItems(names, pads, (d, w) -> pair(a, got.get(w)))
                .setNeutralButton("Look again", (d, w) -> MAIN.post(() -> start(a, () -> { })))
                .setNegativeButton("Cancel", null)
                .setOnDismissListener(d -> { if (d == dlg) end(); })
                .show();
    }

    private static void pair(Activity a, BluetoothDevice d) {
        try {
            pairing = d;
            if (!d.createBond()) throw new SecurityException("refused");
        } catch (SecurityException e) {
            end();
            Toasts.show(a, Device.tv(a) ? "The TV didn't start pairing. Try again, or pair it in the TV's own settings."
                    : Device.hereCap(a) + " didn't start pairing. Try again, or pair it in its own Bluetooth settings.", Toasts.WARN, 4500);
            return;
        }
        DebugLog.add(a, DebugLog.EVENT, "Pairing: asked the TV to pair a controller");
        dlg = Ui.dialog(a, "Pairing " + name(d) + "…")
                .setMessage("Keep it close to " + (Device.tv(a) ? "the TV" : Device.here(a)) + ". This takes a few seconds.")
                .setBusy(true)
                .setNegativeButton("Cancel", null)
                .setOnDismissListener(x -> { if (x == dlg) end(); })
                .show();
    }

    private static void stopLeScan() {
        android.bluetooth.le.ScanCallback ls = leScan;
        leScan = null;
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad != null && ls != null && ad.getBluetoothLeScanner() != null) ad.getBluetoothLeScanner().stopScan(ls);
        } catch (Exception ignored) { }
    }

    /**
     * The screen a pairing was started from is going (a game ended under its "Pairing…"): Android drops the dialog
     * without its dismiss listener, so the search and the scan would run on (CL-D6). Each owner calls this.
     */
    static void endFor(Activity a) {
        if (a != null && owner == a) end();
    }

    /** Stops looking and lets go of everything; the dialog that is up closes. */
    private static void end() {
        MAIN.removeCallbacks(LIST);
        Activity a = owner;
        BroadcastReceiver r = receiver;
        Dlg d = dlg;
        android.bluetooth.le.ScanCallback ls = leScan;
        leScan = null;
        owner = null;
        receiver = null;
        dlg = null;
        pairing = null;
        looking = false;
        found.clear();
        if (a != null && r != null) { try { a.unregisterReceiver(r); } catch (Exception ignored) { } }
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad != null) ad.cancelDiscovery();
            if (ad != null && ls != null && ad.getBluetoothLeScanner() != null) ad.getBluetoothLeScanner().stopScan(ls);
        } catch (Exception ignored) { }
        if (d != null) { try { d.dismiss(); } catch (Exception ignored) { } }
    }
}
