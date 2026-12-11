package com.yosemite.arcade;

/**
 * SaveStates.delete: one of your save states goes from RomM by its id and nothing else is asked; a state RomM no
 * longer has counts as gone; a refused sign-in, a state held by a save line of RomM's own player (409) and any
 * other answer each say so, and none of them counts as deleted.
 * Found 2026-12-11: the app had no way to delete a save state; states the in-browser player made answered 409
 * "belongs to a sync channel and can't be changed directly".
 */
public final class ASaveStateIsDeletedOnlyWhenRommSaysSo {

    private static int ask(final int code, StringBuilder asked) throws Exception {
        try (Web web = new Web(x -> Web.send(x, code, "application/json", "{}".getBytes("UTF-8")))) {
            int r = SaveStates.delete(web.base, 41);
            if (asked != null) asked.append(web.asked);
            return r;
        }
    }

    public static void testDeletedWhenRommSaysSo() throws Exception {
        StringBuilder asked = new StringBuilder();
        T.eq(SaveStates.GONE, ask(200, asked), "RomM removed it");
        T.eq("[POST /api/states/delete]", asked.toString(), "one ask, nothing else");
    }

    public static void testAStateAlreadyGoneCountsAsGone() throws Exception {
        T.eq(SaveStates.GONE, ask(404, null), "nothing left to remove");
    }

    public static void testARefusedSignInIsNotADelete() throws Exception {
        T.eq(SaveStates.SIGN_IN, ask(401, null), "signed out");
    }

    public static void testAStateInASaveLineIsLeftAlone() throws Exception {
        T.eq(SaveStates.HELD, ask(409, null), "RomM's own player keeps it");
    }

    public static void testAnyOtherAnswerIsAFailure() throws Exception {
        T.eq(SaveStates.FAILED, ask(500, null), "nothing was removed");
    }

    public static void testOnlyThatStatesIdIsSent() throws Exception {
        final String[] body = new String[1];
        try (Web web = new Web(x -> {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[512];
            for (int n; (n = x.getRequestBody().read(buf)) > 0; ) o.write(buf, 0, n);
            body[0] = o.toString("UTF-8");
            Web.send(x, 200, "application/json", "[41]".getBytes("UTF-8"));
        })) {
            SaveStates.delete(web.base, 41);
        }
        T.eq("{\"states\":[41]}", body[0], "this state and no other");
    }
}
