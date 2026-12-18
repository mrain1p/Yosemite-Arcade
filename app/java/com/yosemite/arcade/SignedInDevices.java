package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where the signed-in account is signed in with an app (Settings › Server & sign-in › Signed-in devices): RomM's
 * devices and the sign-in tokens it holds for them, one entry per device, and a way to end one that was lost or given
 * away. RomM lists only the caller's own devices and tokens, so each profile sees and ends only its own. Sign-ins
 * made on RomM's website are not tokens and are not listed. A token with no device (an access key made in RomM) is an
 * entry of its own. Network calls: never on the main thread.
 */
final class SignedInDevices {
    private SignedInDevices() { }

    static final class Entry {
        final String key;        // the device's id, or "key:<token id>" for an access key
        final String name;
        final boolean accessKey; // a token with no device
        final boolean here;      // this device
        long lastUsed;           // ms, 0 when never used
        final List<Long> tokens = new ArrayList<>();

        Entry(String key, String name, boolean accessKey, boolean here) {
            this.key = key;
            this.name = name;
            this.accessKey = accessKey;
            this.here = here;
        }
    }

    /** The entries for this account at base, this device first, then the most recently used; null when RomM didn't say. */
    static List<Entry> read(android.content.Context c, String base) {
        if (base == null) return null;
        String myDevice = PasswordSignIn.deviceIdentifier(c);
        RommApi.Reply d = RommApi.call("GET", base + "/api/devices", null);
        RommApi.Reply t = RommApi.call("GET", base + "/api/client-tokens", null);
        if (d.code != 200 || t.code != 200) return null;
        try {
            return group(new JSONArray(d.body), new JSONArray(t.body), myDevice, System.currentTimeMillis());
        } catch (Exception e) {
            return null;
        }
    }

    /** RomM's devices and tokens as entries: live tokens only, grouped by device; a device with none isn't listed. */
    static List<Entry> group(JSONArray devices, JSONArray tokens, String myDevice, long now) {
        Map<String, JSONObject> byId = new LinkedHashMap<>();
        for (int i = 0; i < devices.length(); i++) {
            JSONObject o = devices.optJSONObject(i);
            if (o != null && !o.optString("id").isEmpty()) byId.put(o.optString("id"), o);
        }
        Map<String, Entry> out = new LinkedHashMap<>();
        for (int i = 0; i < tokens.length(); i++) {
            JSONObject tk = tokens.optJSONObject(i);
            if (tk == null || !tk.has("id")) continue;
            long ends = StreamScreens.isoTime(tk.isNull("expires_at") ? null : tk.optString("expires_at"));
            if (ends > 0 && ends <= now) continue; // run out: it signs nothing in
            String dev = tk.isNull("device_id") ? "" : tk.optString("device_id");
            JSONObject d = dev.isEmpty() ? null : byId.get(dev);
            String key = d != null ? dev : "key:" + tk.optLong("id");
            Entry e = out.get(key);
            if (e == null) {
                String name = d != null ? d.optString("name") : tk.optString("name");
                if (name.trim().isEmpty()) name = d != null ? "A device" : "An access key";
                boolean here = d != null && myDevice != null && myDevice.equals(d.optString("client_device_identifier"));
                e = new Entry(key, name.trim(), d == null, here);
                out.put(key, e);
            }
            e.tokens.add(tk.optLong("id"));
            e.lastUsed = Math.max(e.lastUsed, StreamScreens.isoTime(tk.isNull("last_used_at") ? null : tk.optString("last_used_at")));
        }
        List<Entry> list = new ArrayList<>(out.values());
        Collections.sort(list, (x, y) -> x.here != y.here ? (x.here ? -1 : 1) : Long.compare(y.lastUsed, x.lastUsed));
        return list;
    }

    /** The line under an entry's name: "Last used yesterday", for an access key "An access key · last used ...". */
    static String line(Entry e) {
        String used = e.lastUsed > 0 ? "last used " + LibraryFeed.ago(e.lastUsed) : "not used yet";
        String s = e.accessKey ? "An access key made in RomM · " + used : Character.toUpperCase(used.charAt(0)) + used.substring(1);
        return e.tokens.size() > 1 ? s + " · " + e.tokens.size() + " sign-ins" : s;
    }

    /** Ends every sign-in of e at RomM; true when RomM took them all. */
    static boolean signOut(String base, Entry e) {
        if (base == null) return false;
        boolean all = true;
        for (long id : e.tokens) {
            int code = RommApi.call("DELETE", base + "/api/client-tokens/" + id, null).code;
            all &= code == 200 || code == 204 || code == 404; // (404: already gone)
        }
        return all;
    }
}
