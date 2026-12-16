package com.yosemite.arcade;

/** Review S20: the event log cuts every secret it is handed, in an address, in JSON and in a header. */
public final class TheLogNeverKeepsASecret {

    public static void testInAnAddress() {
        T.eq("GET /pair/device?user_code=…", DebugLog.scrub("GET /pair/device?user_code=MOCK-0001"), "user_code");
        T.eq("device_code=… sent", DebugLog.scrub("device_code=abc123 sent"), "device_code");
        T.eq("/stream?token=…&x=1", DebugLog.scrub("/stream?token=T0K3N&x=1"), "token, the rest kept");
        T.eq("Cookie romm_session=…; romm_csrftoken=…", DebugLog.scrub("Cookie romm_session=s3cr3t; romm_csrftoken=c5rf"), "cookies");
        T.eq("?invite=…#top", DebugLog.scrub("?invite=abc#top"), "invite");
    }

    public static void testInJsonAndAHeader() {
        T.eq("{\"access_token\":\"…\",\"token_type\":\"bearer\"}", DebugLog.scrub("{\"access_token\":\"abc.def\",\"token_type\":\"bearer\"}"), "JSON");
        T.eq("{\"device_code\": \"…\"}", DebugLog.scrub("{\"device_code\": \"d-1\"}"), "JSON with a space");
        T.eq("Authorization: Bearer …", DebugLog.scrub("Authorization: Bearer abc.def-ghi"), "bearer");
    }

    public static void testOrdinaryWordsStay() {
        T.eq("Library: 42 games on 4 consoles", DebugLog.scrub("Library: 42 games on 4 consoles"), "nothing secret");
        T.eq("barcode scanned", DebugLog.scrub("barcode scanned"), "a word that ends in code, without =");
        T.eq("token_type was bearer", DebugLog.scrub("token_type was bearer"), "bearer as a plain word at the end");
    }
}
