package com.yosemite.arcade;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * The stream server's own session API (Webstation, on the stream address, with the session's token as
 * sign-in): the session context, invite links, the emulator menu. RomM's API is {@link RommApi}.
 * Never on the main thread.
 */
final class StationApi {

    private StationApi() { }

    /** A connection to one of the station's addresses: its method and time limits set, not yet connected. */
    private static java.net.HttpURLConnection open(String url, String method, int connectMs, int readMs) throws java.io.IOException {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setRequestMethod(method);
        return c;
    }

    /** A path with the session's token as sign-in. */
    private static String signed(String streamOrigin, String path, String token) throws java.io.UnsupportedEncodingException {
        return streamOrigin + path + "?token=" + java.net.URLEncoder.encode(token, "UTF-8");
    }

    /** A call; the body text of a 2xx answer, else null. */
    static String call(String streamOrigin, String token, String method, String path, String json) {
        RommApi.Reply r = reply(streamOrigin, token, method, path, json);
        return r.ok() ? r.body : null;
    }

    /**
     * A call's whole answer: its HTTP status, and the body text of a 2xx. Code 0 when there was no answer at all (no
     * network, a timeout, the body not read), so a refusal and no answer are told apart.
     */
    static RommApi.Reply reply(String streamOrigin, String token, String method, String path, String json) {
        java.net.HttpURLConnection c = null;
        try {
            c = open(signed(streamOrigin, path, token), method, 5000, 8000);
            if (json != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (java.io.OutputStream o = c.getOutputStream()) { o.write(json.getBytes(StandardCharsets.UTF_8)); }
            }
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) return new RommApi.Reply(code, null);
            return new RommApi.Reply(code, Romm.read(c.getInputStream()));
        } catch (Exception e) {
            return new RommApi.Reply(0, null);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** A call's HTTP status only; 0 when there was no answer at all (no network, a timeout). */
    static int status(String streamOrigin, String token, String method, String path) {
        java.net.HttpURLConnection c = null;
        try {
            c = open(signed(streamOrigin, path, token), method, 5000, 8000);
            return c.getResponseCode();
        } catch (Exception e) {
            return 0;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** A seat the stream server gave for an invite. code: the HTTP status, 0 when there was no answer (no network). */
    static final class Seat {
        final int code;
        final String userToken, userPublicId, gameName, controllerName, userPermission, emulator;

        Seat(int code, String userToken, String userPublicId, String gameName, String controllerName, String userPermission, String emulator) {
            this.code = code;
            this.userToken = userToken;
            this.userPublicId = userPublicId;
            this.gameName = gameName;
            this.controllerName = controllerName;
            this.userPermission = userPermission;
            this.emulator = emulator;
        }
    }

    /**
     * A seat of its own with an invite (GET <station>/api/session/context?invite=, no sign-in): its token and who it is.
     * 401 a dead invite, 409 the game is over, 429 full, 0 no answer. The one place this is asked (extra seats, a friend's link, pads).
     */
    static Seat seat(String streamOrigin, String station, String invite) {
        int code = 0;
        String body = null;
        java.net.HttpURLConnection c = null;
        try {
            c = open(streamOrigin + station + "/api/session/context?invite=" + java.net.URLEncoder.encode(invite, "UTF-8"), "GET", 8000, 15000);
            code = c.getResponseCode();
            if (code == 200) body = Romm.read(c.getInputStream());
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.disconnect();
        }
        JSONObject o = new JSONObject();
        try { if (body != null) o = new JSONObject(body); } catch (Exception ignored) { }
        return new Seat(code, RommApi.str(o, "userToken"), RommApi.str(o, "userPublicId"), RommApi.str(o, "gameName"),
                RommApi.str(o, "controllerName"), RommApi.str(o, "userPermission"), RommApi.str(o, "emulator"));
    }

    /**
     * The gamepad slots a connection may drive, 0-based, from the stream socket's AUTH_SUCCESS / ROLE_UPDATE JSON
     * ({"slot": N} or {"slot": [N, ...]}, 1-based); empty for none. The one place that message's slot is read.
     */
    static int[] slots(JSONObject o) {
        Object sl = o == null ? null : o.opt("slot");
        if (sl instanceof Number) return new int[]{((Number) sl).intValue() - 1};
        if (!(sl instanceof JSONArray)) return new int[0];
        JSONArray a = (JSONArray) sl;
        int[] out = new int[a.length()];
        for (int i = 0; i < out.length; i++) out[i] = a.optInt(i) - 1;
        return out;
    }

    /** A seat of its own drives one gamepad: the first slot that message's JSON text gives, or -1. */
    static int slot(String json) {
        try {
            int[] s = slots(new JSONObject(json));
            return s.length > 0 ? s[0] : -1;
        } catch (Exception notJson) {
            return -1;
        }
    }

    /**
     * A link that lets someone join: permission "participant" (plays) or "readonly" (watches). Null when refused.
     * code, when given: code[0] is the answer's HTTP status (0: no answer at all), for the event log.
     */
    static String invite(String streamOrigin, String station, String token, String permission, int[] code) {
        RommApi.Reply a = reply(streamOrigin, token, "POST", station + "/api/session/invite", "{\"permission\":\"" + permission + "\"}");
        if (code != null) code[0] = a.code;
        if (!a.ok()) return null;
        try {
            String u = RommApi.str(new JSONObject(a.body), "url");
            if (u.isEmpty()) return null;
            if (u.startsWith("http")) return u;
            return streamOrigin + (u.startsWith("/") ? u : station + "/" + u);
        } catch (Exception e) {
            return null;
        }
    }
}
