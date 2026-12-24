package com.yosemite.arcade;

/** An invite to someone's RomM server is found inside any message (ServerInvite), with what its token says about itself;
 *  look-alikes, game invites and controller codes are not, and the readers of those never take a server invite.
 *  Tokens here are made up (example.com only). */
public class AServerInviteIsFoundInAnyText {

    /** A made-up token whose middle part says sub and exp (the signature is junk: only RomM checks it). */
    private static String token(String json) {
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        byte[] b;
        try { b = json.getBytes("UTF-8"); } catch (Exception e) { throw new RuntimeException(e); }
        StringBuilder s = new StringBuilder();
        int buf = 0, bits = 0;
        for (byte x : b) {
            buf = (buf << 8) | (x & 0xFF);
            bits += 8;
            while (bits >= 6) { bits -= 6; s.append(abc.charAt((buf >> bits) & 63)); }
        }
        if (bits > 0) s.append(abc.charAt((buf << (6 - bits)) & 63));
        return "eyJhbGciOiJIUzI1NiJ9." + s + ".c2lnbmF0dXJl";
    }

    public static void testAnInviteInsideAMessage() {
        String tk = token("{\"sub\":\"michael\",\"exp\":1900000000,\"type\":\"invite\"}");
        ServerInvite i = ServerInvite.find("Come play! Open https://romm.example.com/register?token=" + tk + ". Get the app first.");
        T.yes(i != null, "found inside a sentence");
        T.eq("https://romm.example.com", i.base, "the server's address, the sentence's full stop left out");
        T.eq(tk, i.token, "RomM's invite");
        T.eq("michael", i.from, "who the token says sent it");
        T.eq(1900000000L, i.expires, "when it says it runs out");
        T.no(i.expired(1800000000L), "not run out yet");
        T.yes(i.expired(1900000001L), "run out after");
        T.eq("romm.example.com", i.host(), "the host as people read it");
    }

    public static void testAPortAndASubFolder() {
        ServerInvite i = ServerInvite.find("https://Games.Example.com:8443/romm/register?token=abcdefgh123");
        T.eq("https://games.example.com:8443/romm", i.base, "port and sub-folder kept, the host in small letters");
        T.eq("games.example.com:8443", i.host(), "port shown");
        T.eq("", i.from, "a token that says nothing: no sender");
        T.no(i.expired(Long.MAX_VALUE / 2), "and never runs out by itself");
    }

    public static void testHttpOnlyAtHome() {
        T.yes(ServerInvite.find("http://192.168.1.20:8080/register?token=abcdefgh123") != null, "plain http on a home address");
        T.eq(null, ServerInvite.find("http://romm.example.com/register?token=abcdefgh123"), "never plain http on the internet");
    }

    public static void testLookAlikesAreRefused() {
        T.eq(null, ServerInvite.find("https://romm.example.com/register"), "no token");
        T.eq(null, ServerInvite.find("https://romm.example.com/register?token=short"), "a token too short to be one");
        T.eq(null, ServerInvite.find("https://romm.example.com/register?token=<script>"), "a token with odd characters");
        T.eq(null, ServerInvite.find("https://user:pw@romm.example.com/register?token=abcdefgh123"), "a user name or password in the address");
        T.eq(null, ServerInvite.find("javascript:alert(1)//https"), "not a web address");
        T.eq(null, ServerInvite.find("https://romm.example.com/registers?token=abcdefgh123"), "another page");
        T.eq(null, ServerInvite.find("https://romm.example.com/a/../register?token=abcdefgh123"), "a sub-folder that climbs");
        T.eq(null, ServerInvite.find(null), "nothing");
    }

    public static void testWhatTheFragmentSaysIsNeverRead() {
        ServerInvite i = ServerInvite.find("https://romm.example.com/register?token=abcdefgh123#host=evil.example.net");
        T.eq("https://romm.example.com", i.base, "the address is the link's own");
    }

    public static void testAnAddressOnItsOwn() {
        ServerInvite a = ServerInvite.address("romm.example.com");
        T.eq("https://romm.example.com", a.base, "no scheme: https");
        T.eq(null, a.token, "no invite in it");
        T.eq("https://romm.example.com/romm", ServerInvite.address("https://romm.example.com/romm/").base, "a sub-folder, its slash left off");
        T.eq(null, ServerInvite.address("http://romm.example.com"), "never plain http on the internet");
        T.eq("http://192.168.1.20:8080", ServerInvite.address("192.168.1.20:8080").base, "a home address typed bare is plain http, as Type an address reads it");
        T.eq("http://romm.local", ServerInvite.address("romm.local").base, "a .local name too");
        T.eq("http://192.168.1.20:8080", ServerInvite.address("http://192.168.1.20:8080").base, "http at home");
        T.eq(null, ServerInvite.address("not an address at all"), "words");
        T.eq(null, ServerInvite.address("https://romm.example.com/?q=1"), "a page with a question");
        T.eq("https://romm.example.com", ServerInvite.address("see https://romm.example.com/register?token=abcdefgh123").base,
                "an invite pasted into the field is still read as one");
    }

    public static void testAGamesInviteAndAControllerCodeAreNotServerInvites() {
        T.eq(null, ServerInvite.find("https://romm.example.com/streaming/?invite=abc123"), "a game's invite");
        T.eq(null, ServerInvite.address("https://romm.example.com/streaming/?invite=abc123"), "not as an address either");
        T.eq(null, ServerInvite.address("http://192.168.1.20:8899/0123456789abcdef01234567/"), "a TV's Wi-Fi controller code");
    }

    public static void testTheOtherReadersNeverTakeAServerInvite() {
        String link = "https://romm.example.com/register?token=abcdefgh123";
        T.eq(null, InviteLinks.find(link), "not a game's invite");
        T.eq(null, PadLink.controllerCode(link), "not a controller code");
    }

    public static void testBase64urlIsOurOwn() throws Exception {
        T.eq("hi?", new String(ServerInvite.base64url("aGk_"), "UTF-8"), "the url-safe letters");
        T.eq("hi", new String(ServerInvite.base64url("aGk"), "UTF-8"), "no padding needed");
        T.eq("hi", new String(ServerInvite.base64url("aGk="), "UTF-8"), "padding ignored");
    }
}
