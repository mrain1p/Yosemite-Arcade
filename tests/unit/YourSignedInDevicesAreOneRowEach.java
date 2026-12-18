package com.yosemite.arcade;

import org.json.JSONArray;

/** Settings › Signed-in devices (SignedInDevices.group): RomM's tokens become one row per device, this device first,
 *  run-out tokens and devices with no sign-in left out, an access key a row of its own. */
public class YourSignedInDevicesAreOneRowEach {

    private static final long NOW = StreamScreens.isoTime("2026-12-18T12:00:00+00:00");

    private static final String DEVICES = "["
            + "{\"id\":\"tv\",\"name\":\"Yosemite Arcade (Living room)\",\"client_device_identifier\":\"yosemite-arcade-me\"},"
            + "{\"id\":\"fire\",\"name\":\"Yosemite Arcade (AFTMM)\",\"client_device_identifier\":\"yosemite-arcade-fire\"},"
            + "{\"id\":\"old\",\"name\":\"Arcade TV (old phone)\",\"client_device_identifier\":\"x\"},"
            + "{\"id\":\"web\",\"name\":\"Python-urllib\",\"client_device_identifier\":\"y\"}]";

    private static final String TOKENS = "["
            + "{\"id\":1,\"name\":\"t\",\"device_id\":\"fire\",\"last_used_at\":\"2026-12-11T07:04:20+00:00\",\"expires_at\":null},"
            + "{\"id\":2,\"name\":\"t\",\"device_id\":\"fire\",\"last_used_at\":\"2026-12-17T07:00:00+00:00\",\"expires_at\":null},"
            + "{\"id\":3,\"name\":\"t\",\"device_id\":\"tv\",\"last_used_at\":\"2026-12-01T00:00:00+00:00\",\"expires_at\":null},"
            + "{\"id\":4,\"name\":\"t\",\"device_id\":\"old\",\"last_used_at\":null,\"expires_at\":\"2026-12-01T00:00:00+00:00\"},"
            + "{\"id\":5,\"name\":\"Backup script\",\"device_id\":null,\"last_used_at\":null,\"expires_at\":null}]";

    public static void testOneRowPerDeviceThisOneFirst() throws Exception {
        java.util.List<SignedInDevices.Entry> l = SignedInDevices.group(new JSONArray(DEVICES), new JSONArray(TOKENS), "yosemite-arcade-me", NOW);
        T.eq(3, l.size(), "this TV, the Fire TV and the access key; the old phone's token ran out, the website device has none");
        T.yes(l.get(0).here, "this device first, though used longest ago");
        T.eq("Yosemite Arcade (AFTMM)", l.get(1).name, "then the most recently used");
        T.eq(2, l.get(1).tokens.size(), "both of the Fire TV's sign-ins in its one row");
        T.eq(StreamScreens.isoTime("2026-12-17T07:00:00+00:00"), l.get(1).lastUsed, "its latest use");
        T.yes(l.get(2).accessKey, "a token with no device is an access key");
        T.eq("Backup script", l.get(2).name, "named by its own name");
    }

    public static void testTheLineUnderTheName() throws Exception {
        java.util.List<SignedInDevices.Entry> l = SignedInDevices.group(new JSONArray(DEVICES), new JSONArray(TOKENS), "nobody", NOW);
        SignedInDevices.Entry key = null;
        for (SignedInDevices.Entry e : l) if (e.accessKey) key = e;
        T.eq("An access key made in RomM · not used yet", SignedInDevices.line(key), "an unused access key");
        T.yes(SignedInDevices.line(l.get(0)).endsWith(" · 2 sign-ins"), "a device with two sign-ins says so: " + SignedInDevices.line(l.get(0)));
        T.yes(SignedInDevices.line(l.get(0)).startsWith("Last used "), "starts with a capital: " + SignedInDevices.line(l.get(0)));
    }
}
