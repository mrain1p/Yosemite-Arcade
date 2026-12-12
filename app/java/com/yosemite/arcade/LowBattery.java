package com.yosemite.arcade;

import java.util.HashSet;
import java.util.Set;

/**
 * The low-battery note in a game (StreamActivity.batteryWatch): said once a game for each controller at
 * {@link #AT}% or less. Each controller is its own, never its model's name: two "Xbox Wireless Controller"s are two
 * players, and the second was never told when the first had been. Plain Java, main thread.
 */
final class LowBattery {

    /** At this charge (percent) or less the controller's player is told. */
    static final int AT = 15;

    private final Set<String> told = new HashSet<>();

    /** Which controller: its device's own descriptor (PadBridge.descriptor), else its slot with its name. */
    static String key(String descriptor, int slot, String name) {
        return descriptor != null && !descriptor.isEmpty() ? descriptor : slot + ":" + name;
    }

    /** Whether to tell this controller's player now. pct: its charge, -1 not known; name null: no controller there. */
    boolean tell(String descriptor, int slot, String name, int pct) {
        return pct >= 0 && pct <= AT && name != null && told.add(key(descriptor, slot, name));
    }
}
