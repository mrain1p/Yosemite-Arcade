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
