package com.yosemite.arcade;

import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * The full sign-in from a username and password, the one way the app signs in with them (typed on a phone through
 * the sign-in page PhoneLogin serves, from SignInActivity or the website view's login page, or typed on the device):
 * RomM's own web sign-in, the same one its website uses, so live updates, messages and parties work; then this
 * device approves its own device sign-in with it (RomM's device pairing), which outlasts the web one.
 * Nothing is stored but what RomM hands back. Never on the main thread.
 */
final class PasswordSignIn {
    private PasswordSignIn() { }

    static final String[] SCOPES = {"me.read", "me.write", "roms.read", "platforms.read", "assets.read", "roms.user.read",
            "roms.user.write", "collections.read", "collections.write", "devices.read",
            "assets.write"}; // in-game saves: give a save state its own memory card back, tidy old copies

    /** The device pairing request this TV sends (also for "Approve with a code"). */
    static JSONObject deviceRequest(Context c) throws Exception {
        JSONObject o = new JSONObject();
        String id = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
        o.put("client_device_identifier", "yosemite-arcade-" + (id == null ? "tv" : id));
        o.put("name", "Yosemite Arcade (" + Build.MODEL + ")");
        o.put("client", "yosemite-arcade");
        o.put("platform", "android-tv");
        o.put("client_version", BuildInfo.VERSION);
        JSONArray sc = new JSONArray();
        for (String x : SCOPES) sc.put(x);
        o.put("requested_scopes", sc);
        return o;
    }

    /** "ok", "denied" (wrong username or password) or "error:<why>". At the address the server answers on now. */
    static String signIn(Context c, Store.Server s, String user, String pass) {
        if (s == null) return "error:no server";
        String base = Library.base(s);
        if (base == null) return "error:can't reach " + s.displayName();
        return signIn(c, s, base, user, pass);
    }

    /** The same at one of the server's own addresses, base (the website view's page: its sign-in lands where it is). */
    static String signIn(Context c, Store.Server s, String base, String user, String pass) {
        if (s == null || base == null) return "error:no server";
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        // RomM's CSRF cookie first (any page sets it), then the sign-in itself
        if (csrf(cm, base) == null) exchange(cm, "GET", base + "/api/heartbeat", null);
        String token = csrf(cm, base);
        String basic = Base64.encodeToString((user + ":" + pass).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        int code = exchange(cm, "POST", base + "/api/login", "Basic " + basic);
        if (code == 401) return "denied";
        if (code == 403 && token == null) return "error:RomM refused the sign-in (no CSRF cookie)";
        if (code < 200 || code >= 300) return "error:" + (code == 0 ? "no answer" : String.valueOf(code));
        cm.flush();
        Auth.shareBoth(s, base); // from where it was just made (SI-D1)
        // a token kept from before may belong to someone else (or be revoked): the new sign-in replaces it
        Store st = new Store(c);
        if (s.id.equals(st.active() == null ? null : st.active().id)) Auth.replace(c, s, Auth.SignIn.token(null));
        DebugLog.add(c, DebugLog.EVENT, "Signed in with a password (RomM's web sign-in)");
        pairDevice(c, s, base);
        return "ok";
    }

    private static String csrf(android.webkit.CookieManager cm, String base) {
        String ck = cm.getCookie(base);
        return ck == null ? null : RommApi.cookie(ck, "romm_csrftoken");
    }

    /** One request with the TV's cookies; RomM's Set-Cookie answers go into the shared cookie store. The status, 0 = none. */
    private static int exchange(android.webkit.CookieManager cm, String method, String url, String authorization) {
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new java.net.URL(url).openConnection();
            h.setConnectTimeout(5000);
            h.setReadTimeout(15000);
            h.setInstanceFollowRedirects(false);
            h.setRequestMethod(method);
            h.setRequestProperty("Accept", "application/json");
            String ck = cm.getCookie(url);
            if (ck != null && !ck.isEmpty()) {
                h.setRequestProperty("Cookie", ck);
                String x = RommApi.cookie(ck, "romm_csrftoken");
                if (x != null) h.setRequestProperty("x-csrftoken", x);
            }
            if (authorization != null) h.setRequestProperty("Authorization", authorization);
            if ("POST".equals(method)) {
                h.setDoOutput(true);
                h.setFixedLengthStreamingMode(0);
                try (OutputStream o = h.getOutputStream()) { o.flush(); }
            }
            int code = h.getResponseCode();
            for (Map.Entry<String, List<String>> e : h.getHeaderFields().entrySet()) {
                if (e.getKey() == null || !e.getKey().equalsIgnoreCase("Set-Cookie")) continue;
                for (String v : e.getValue()) cm.setCookie(url, v);
            }
            InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
            if (in != null) { Romm.read(in); in.close(); }
            return code;
        } catch (Exception e) {
            return 0;
        } finally {
            if (h != null) h.disconnect();
        }
    }

    /**
     * Signed in on the web: approve this TV's own device sign-in with it, so the TV stays signed in when the web
     * sign-in runs out (and screens that use the token work as with "Approve with a code"). Best effort; a device
     * left without one gets another try from the library (Auth.ensureToken).
     */
    static void pairDevice(Context c, Store.Server s, String base) {
        String[] why = {null};
        String at = approveOwn(c, base, why);
        if (at == null) { note(c, why[0]); return; }
        Auth.replace(c, s, Auth.SignIn.token(at)); // (rule 2)
    }

    /**
     * Asks RomM at base for this device's own sign-in and approves it with the web sign-in this device holds there
     * (so it is the same person's). The token, or null with the reason in why[0]. Never on the main thread.
     */
    static String approveOwn(Context c, String base, String[] why) {
        try {
            RommApi.Reply init = RommApi.call("POST", base + "/api/auth/device/init", deviceRequest(c).toString());
            if (!init.ok()) { why[0] = "start " + init.code; return null; }
            JSONObject j = init.json();
            String uc = j.optString("user_code"), dc = j.optString("device_code");
            JSONObject ap = new JSONObject();
            ap.put("user_code", uc);
            // only what this person may grant (RomM refuses the approval when one asked scope is beyond their group,
            // e.g. assets.write for a read-only group): the pending request lists those
            JSONArray sc = null;
            RommApi.Reply pend = RommApi.call("GET", base + "/api/auth/device/pending/" + uc, null);
            if (pend.ok()) sc = pend.json().optJSONArray("allowed_scopes");
            if (sc == null || sc.length() == 0) { sc = new JSONArray(); for (String x : SCOPES) sc.put(x); }
            ap.put("approved_scopes", sc);
            RommApi.Reply ok = RommApi.call("POST", base + "/api/auth/device/approve", ap.toString());
            if (!ok.ok()) { why[0] = "approve " + ok.code; return null; }
            for (int i = 0; i < 4; i++) {
                RommApi.Reply t = RommApi.call("POST", base + "/api/auth/device/token", "{\"device_code\":\"" + dc + "\"}");
                String at = t.ok() ? t.json().optString("access_token") : "";
                if (!at.isEmpty()) return at;
                Thread.sleep(1500);
            }
            why[0] = "no token";
        } catch (Exception e) {
            why[0] = e.getClass().getSimpleName();
        }
        return null;
    }

    private static void note(Context c, String why) {
        DebugLog.add(c, DebugLog.EVENT, "Device sign-in after the password sign-in didn't complete (" + why + "); the web sign-in works");
    }
}
