package com.yosemite.arcade;

import org.json.JSONObject;

import java.util.Arrays;
import java.util.List;

/**
 * Tidy up deletes old save copies in one request. When RomM carries that out but its answer is lost (a slow server),
 * the app asks again one by one and RomM says "not found" for each: those ARE removed, and were counted as failed
 * (0.27.81). A refused sign-in is told apart from that: nothing went.
 */
public final class ASaveTheServerAlreadyRemovedCountsAsRemoved {

    private static List<JSONObject> two() throws Exception {
        return Arrays.asList(new JSONObject().put("id", 1), new JSONObject().put("id", 2));
    }

    private static String body(com.sun.net.httpserver.HttpExchange x) throws Exception {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[4096];
        for (int n; (n = x.getRequestBody().read(b)) > 0; ) o.write(b, 0, n);
        return o.toString("UTF-8").replace(" ", "");
    }

    public static void testNotFoundOnTheSecondAskIsCounted() throws Exception {
        try (Web web = new Web(x -> Web.send(x, body(x).contains("[1,2]") ? 500 : 404, "application/json", "{}".getBytes("UTF-8")))) {
            T.eq(2, SaveArchives.delete(web.base, two()), "both went with the first request; its answer was lost");
            T.eq(3, web.asked.size(), "the batch, then each one once");
        }
    }

    public static void testARefusedSignInRemovesNothing() throws Exception {
        try (Web web = new Web(x -> Web.send(x, 403, "application/json", "{}".getBytes("UTF-8")))) {
            T.eq(-1, SaveArchives.delete(web.base, two()), "refused: said so, not counted");
            T.eq(1, web.asked.size(), "and not asked one by one");
        }
    }

    public static void testAFailureOnBothAsksCountsNothing() throws Exception {
        try (Web web = new Web(x -> Web.send(x, 500, "application/json", "{}".getBytes("UTF-8")))) {
            T.eq(0, SaveArchives.delete(web.base, two()), "nothing went");
        }
    }
}
