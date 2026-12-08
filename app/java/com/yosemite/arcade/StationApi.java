package com.yosemite.arcade;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

/**
 * The stream server's own session API (Webstation, on the stream address, with the session's token as
 * sign-in): the session context, invite links, the emulator menu. RomM's API is {@link RommApi}.
 * Never on the main thread.
 */
final class StationApi {

    private StationApi() { }

    /** A call; the body text of a 2xx answer, else null. */
    static String call(String streamOrigin, String token, String method, String path, String json) {
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(streamOrigin + path + "?token="
                    + java.net.URLEncoder.encode(token, "UTF-8")).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(8000);
            c.setRequestMethod(method);
            if (json != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (java.io.OutputStream o = c.getOutputStream()) { o.write(json.getBytes(StandardCharsets.UTF_8)); }
            }
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) return null;
            return Romm.read(c.getInputStream());
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** A call's HTTP status only; 0 when there was no answer at all (no network, a timeout). */
    static int status(String streamOrigin, String token, String method, String path) {
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(streamOrigin + path + "?token="
                    + java.net.URLEncoder.encode(token, "UTF-8")).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(8000);
            c.setRequestMethod(method);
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
            c = (java.net.HttpURLConnection) new java.net.URL(streamOrigin + station + "/api/session/context?invite="
                    + java.net.URLEncoder.encode(invite, "UTF-8")).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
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

    /** A link that lets someone join: permission "participant" (plays) or "readonly" (watches). Null when refused. */
    static String invite(String streamOrigin, String station, String token, String permission) {
        String r = call(streamOrigin, token, "POST", station + "/api/session/invite", "{\"permission\":\"" + permission + "\"}");
        if (r == null) return null;
        try {
            String u = RommApi.str(new JSONObject(r), "url");
            if (u.isEmpty()) return null;
            if (u.startsWith("http")) return u;
            return streamOrigin + (u.startsWith("/") ? u : station + "/" + u);
        } catch (Exception e) {
            return null;
        }
    }
}
