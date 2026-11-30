package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * A RomM stream session through RomM's own API (what RomM's stream page does, without the page):
 * claim a container, wait for its room, keep it alive with heartbeats, then save-and-exit or release.
 * Signed in with the app's RomM web sign-in (cookies + CSRF header). All calls block: never on the
 * main thread.
 */
final class StreamSession {

    /** Result of an HTTP call. */
    static final class Reply {
        final int code;
        final String body;
        Reply(int code, String body) { this.code = code; this.body = body == null ? "" : body; }
        boolean ok() { return code >= 200 && code < 300; }
        JSONObject json() { try { return new JSONObject(body); } catch (Exception e) { return new JSONObject(); } }
    }

    final String api;        // RomM origin for API calls (home or away)
    final int romId;
    String platform, container, claimedAt, label, romName;
    int autosaveSlot = 0;    // the emulator's autosave slot (RomM's own save-and-exit uses it)
    boolean liveStates;      // save/load state while playing
    boolean savePicker;      // the game can boot from a chosen in-game save (claim with save_id)
    boolean discSwap, manualDiscSwap; // swap disc through RomM / only from the emulator's own menu
    int maxSlots;            // save-state slots besides the autosave slot (capabilities.max_slots)
    String emulator = "";    // "retroarch", "dolphin", ... (RetroArch has a menu the stream server can open)

    StreamSession(String apiOrigin, int romId) {
        this.api = apiOrigin;
        this.romId = romId;
    }

    // ---- before the claim -------------------------------------------------------------------

    JSONObject rom() { Reply r = call("GET", "/api/roms/" + romId, null); return r.ok() ? r.json() : null; }

    /** The system's stream options before claiming (label, states, save picker), from RomM's stream config. */
    void loadConfig(String platformSlug) {
        platform = platformSlug;
        loadCapabilities();
    }

    /** The game's save states (with screenshots), any order. */
    JSONArray statesList() { return list("/api/states?rom_id=" + romId); }

    /** The game's in-game saves (battery saves, memory card), any order. */
    JSONArray savesList() { return list("/api/saves?rom_id=" + romId); }

    private JSONArray list(String path) {
        Reply r = call("GET", path, null);
        if (!r.ok()) return new JSONArray();
        try {
            Object v = new org.json.JSONTokener(r.body).nextValue();
            if (v instanceof JSONArray) return (JSONArray) v;
            if (v instanceof JSONObject && ((JSONObject) v).optJSONArray("items") != null) return ((JSONObject) v).optJSONArray("items");
        } catch (Exception ignored) { }
        return new JSONArray();
    }

    /** Running games of this rom that others host with "play with others" on (RomM's Join). */
    JSONArray joinable() {
        Reply r = call("GET", "/api/streaming/sessions/joinable?rom_id=" + romId, null);
        JSONArray a = r.ok() ? r.json().optJSONArray("sessions") : null;
        return a == null ? new JSONArray() : a;
    }

    /** Join someone's session as an extra player: {platform, host, label, rom_id, rom_name}. No claim of our own. */
    Reply join(String platformSlug, String containerName) {
        return call("POST", "/api/streaming/sessions/" + platformSlug + "/join"
                + (containerName == null || containerName.isEmpty() ? "" : "?container=" + enc(containerName)), "{}");
    }

    /** States RomM offers to resume a stream from (ids), newest first by id. */
    int[] resumableStates() {
        Reply r = call("GET", "/api/streaming/states/" + romId, null);
        if (!r.ok()) return new int[0];
        JSONObject o = r.json();
        JSONArray a = o.optJSONArray("pickable");
        if (a == null || a.length() == 0) return new int[0];
        int[] ids = new int[a.length()];
        for (int i = 0; i < ids.length; i++) ids[i] = a.optInt(i);
        java.util.Arrays.sort(ids);
        for (int i = 0; i < ids.length / 2; i++) { int t = ids[i]; ids[i] = ids[ids.length - 1 - i]; ids[ids.length - 1 - i] = t; }
        return ids;
    }

    JSONObject state(int id) { Reply r = call("GET", "/api/states/" + id, null); return r.ok() ? r.json() : null; }

    /**
     * Claims a container. 202 = claimed; 409 = every container busy; 428 = a GameCube memory-card
     * choice is needed (retry with cardImport "adopt" or "discard").
     */
    Reply claim(Integer stateId, Integer saveId, String cardImport, boolean multiplayer) {
        try {
            JSONObject b = new JSONObject().put("rom_id", romId).put("multiplayer", multiplayer);
            if (stateId != null) b.put("state_id", stateId);
            if (saveId != null) b.put("save_id", saveId);
            if (cardImport != null) b.put("card_import", cardImport);
            Reply r = call("POST", "/api/streaming/sessions", b.toString());
            if (r.ok()) {
                JSONObject o = r.json();
                platform = o.optString("platform");
                container = o.optString("container");
                claimedAt = o.optString("claimed_at");
                label = o.optString("label");
                romName = o.optString("rom_name");
                loadCapabilities();
            }
            return r;
        } catch (Exception e) {
            return new Reply(0, e.getMessage());
        }
    }

    private void loadCapabilities() {
        Reply r = call("GET", "/api/streaming/config", null);
        JSONArray cs = r.json().optJSONArray("containers");
        if (cs == null) return;
        for (int i = 0; i < cs.length(); i++) {
            JSONObject c = cs.optJSONObject(i);
            if (c == null || !platform.equals(c.optString("platform"))) continue;
            JSONObject cap = c.optJSONObject("capabilities");
            if (cap != null) {
                autosaveSlot = cap.optInt("autosave_slot", 0);
                discSwap = cap.optBoolean("supports_disc_swap", false);
                manualDiscSwap = cap.optBoolean("has_manual_disc_swap", false);
                maxSlots = cap.optInt("max_slots", 0);
            }
            emulator = c.optString("emulator", "");
            liveStates = c.optBoolean("supports_live_states", false);
            savePicker = c.optBoolean("supports_save_picker", false);
            if (label == null || label.isEmpty()) label = c.optString("label", "");
            return;
        }
    }

    // ---- while it runs ------------------------------------------------------------------------

    /** status: "active" with host "/streaming/?token=…" when the room is ready; extraction_phase while it starts. */
    JSONObject status() {
        Reply r = call("GET", "/api/streaming/sessions/" + platform + "/status?claimed_at=" + enc(claimedAt), null);
        return r.ok() ? r.json() : null;
    }

    /** Keeps the claim alive. Returns the status RomM reports (null when the call failed). */
    JSONObject heartbeat() {
        Reply r = call("POST", "/api/streaming/sessions/" + platform + "/heartbeat?" + q(), null);
        return r.ok() ? r.json() : null;
    }

    Reply swapDisc(int fileId) { return post("/swap-disc", "{\"file_id\":" + fileId + "}"); }

    Reply saveState(int slot) { return post("/save-state", "{\"slot\":" + slot + "}"); }
    Reply loadState(int slot) { return post("/load-state", "{\"slot\":" + slot + "}"); }

    /** Saves (autosave slot) and frees the container. wait = until the emulator confirms the save. */
    Reply saveAndExit(boolean wait) {
        return post("/save-and-exit", "{\"slot\":" + autosaveSlot + ",\"wait\":" + wait + "}");
    }

    /** Frees the container without saving. */
    Reply release() {
        return call("DELETE", "/api/streaming/sessions/" + platform + "?" + q() + "&save=false", null);
    }

    private Reply post(String what, String body) {
        return call("POST", "/api/streaming/sessions/" + platform + what + "?" + q(), body);
    }

    private String q() { return "container=" + enc(container) + "&claimed_at=" + enc(claimedAt); }

    private static String enc(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, "UTF-8"); } catch (Exception e) { return ""; }
    }

    /** Stream room token from status.host ("/streaming/?token=T"). */
    static String token(String host) {
        if (host == null) return null;
        int i = host.indexOf("token=");
        if (i < 0) return null;
        String t = host.substring(i + 6);
        int amp = t.indexOf('&');
        return amp >= 0 ? t.substring(0, amp) : t;
    }

    // ---- HTTP ---------------------------------------------------------------------------------

    Reply call(String method, String path, String json) {
        HttpURLConnection c = null;
        try {
            String url = api + path;
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(method.equals("POST") && path.contains("save-and-exit") ? 30000 : 10000);
            c.setRequestMethod(method);
            c.setRequestProperty("Accept", "application/json");
            String ck = android.webkit.CookieManager.getInstance().getCookie(url);
            if (ck != null && !ck.isEmpty()) {
                c.setRequestProperty("Cookie", ck);
                String csrf = cookie(ck, "romm_csrftoken");
                if (csrf != null) c.setRequestProperty("x-csrftoken", csrf);
            }
            if (json != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream o = c.getOutputStream()) { o.write(json.getBytes(StandardCharsets.UTF_8)); }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            return new Reply(code, in == null ? "" : Romm.read(in));
        } catch (Exception e) {
            return new Reply(0, e.getMessage());
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static String cookie(String header, String name) {
        for (String part : header.split(";")) {
            String p = part.trim();
            if (p.startsWith(name + "=")) return p.substring(name.length() + 1);
        }
        return null;
    }
}
