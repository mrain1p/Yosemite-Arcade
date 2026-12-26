package com.yosemite.arcade;

/**
 * A friend link (FriendLinks) adds two people to each other's friends list. It must never be read as a game's invite,
 * a server invite or a controller code, nor those as a friend link: each opens something else. And the link is found
 * inside the whole message it is shared in ("Add me as a friend ...: link, then the steps").
 */
public class AFriendLinkIsNeverTakenForAnotherKindOfLink {
    private static final String ROOM = "arcadefr-abc123", PASS = "passwordpassword", SECRET = "secretsecretsecret12";

    private static String link() { return FriendLinks.make("https://arcade.example.org", "sam", ROOM, PASS, SECRET, 1_800_000_000_000L); }

    public static void testALinkMadeIsReadBack() {
        String l = link();
        T.yes(l != null && l.startsWith("https://arcade.example.org/arcade-tv/friend.html#"), String.valueOf(l));
        FriendLinks.Link f = FriendLinks.find(l);
        T.yes(f != null, "found");
        T.eq("https://arcade.example.org", f.base, "the sender's server");
        T.eq("sam", f.name, "name");
        T.eq(ROOM, f.room, "room");
        T.eq(PASS, f.pass, "password");
        T.eq(SECRET, f.secret, "secret");
        T.eq((Object) 1_800_000_000_000L, (Object) f.expires, "when it ends");
        T.eq("arcade.example.org", f.host(), "host shown");
    }

    public static void testItIsFoundInsideTheMessageItWasSharedIn() {
        String message = Friends.shareText("sam", link());
        FriendLinks.Link f = FriendLinks.find(message);
        T.yes(f != null, "in the shared message");
        T.eq(SECRET, f.secret, "whole secret, not cut at the line's end");
        T.yes(FriendLinks.find("look: <" + link() + "> ok") != null, "in angle brackets");
        T.yes(FriendLinks.find("Here (" + link() + ").") != null, "before a bracket and a full stop");
    }

    public static void testTheSharedMessageSaysTheStepsWithTheButtonsNames() {
        String message = Friends.shareText("sam", link());
        T.yes(message.contains("In the TV app: open Play together --> Add friend --> Got a link"), message);
        T.yes(message.length() - link().length() < 220, "short enough for a text message");
    }

    public static void testOtherLinksAreNoFriendLink() {
        for (String s : new String[]{
                "https://arcade.example.org/streaming/?invite=abcdef123456",
                "https://arcade.example.org/arcade-tv/phone.html?v=3#i=abcdef&s=/station",
                "https://romm.example.com/register?token=abcdefabcdef",
                "https://arcade.example.org/arcade-tv/friend.html",
                "https://arcade.example.org/arcade-tv/friend.html#n=sam",
                "https://arcade.example.org/arcade-tv/friend.html?x=1#n=sam&r=" + ROOM + "&p=" + PASS + "&k=" + SECRET,
                "https://arcade.example.org/other/friend.html#n=sam&r=" + ROOM + "&p=" + PASS + "&k=" + SECRET,
                "https://evil@arcade.example.org/arcade-tv/friend.html#n=sam&r=" + ROOM + "&p=" + PASS + "&k=" + SECRET,
                "https://arcade.example.org/arcade-tv/friend.html#tv=1&n=sam&r=" + ROOM + "&p=" + PASS + "&k=" + SECRET,
                "https://arcade.example.org/arcade-tv/friend.html#i=1&n=sam&r=" + ROOM + "&p=" + PASS + "&k=" + SECRET,
                "https://arcade.example.org/arcade-tv/friend.html#n=sam&r=" + ROOM + "&p=" + PASS + "&k=short",
                "", "no link here"})
            T.eq(null, FriendLinks.find(s), s);
        T.eq(null, FriendLinks.find(null), "nothing");
    }

    public static void testAFriendLinkIsNoInviteServerInviteOrControllerCode() {
        String l = link();
        T.eq(null, InviteLinks.find(l), "not a game's invite");
        T.eq(null, ServerInvite.find(l), "not a server invite");
        T.eq(null, PadLink.controllerCode(l), "not a controller code");
        T.eq(null, InviteLinks.find(Friends.shareText("sam", l)), "nor the message around it");
    }

    public static void testOnlyHttpsOrAHomeAddress() {
        T.eq(null, FriendLinks.make("http://arcade.example.org", "sam", ROOM, PASS, SECRET, 0), "plain http away from home");
        T.yes(FriendLinks.make("http://192.168.0.20:8080", "sam", ROOM, PASS, SECRET, 0) != null, "plain http at home");
        T.eq(null, FriendLinks.find("http://arcade.example.org/arcade-tv/friend.html#n=sam&r=" + ROOM + "&p=" + PASS + "&k=" + SECRET), "read: the same");
        T.eq(null, FriendLinks.make("https://arcade.example.org", "sam@evil", ROOM, PASS, SECRET, 0), "a name with @ in it");
    }

    public static void testAFriendIsNamedWithTheirServerSoNeverTakenForSomeoneHere() {
        String h = FriendLinks.handle("sam", "https://arcade.example.org");
        T.eq("sam@arcade.example.org", h, "handle");
        T.yes(FriendLinks.isHandle(h), "a handle");
        T.no(FriendLinks.isHandle("sam"), "someone on this server");
        T.no(FriendLinks.isHandle(""), "nobody");
        T.eq("sam", FriendLinks.shown(h), "shown without the server");
        T.eq("Jo", FriendLinks.shown("Jo"), "someone here as they are");
        T.eq("arcade.example.org", FriendLinks.hostOf(h), "host");
        T.eq("sam@192.168.0.20:8080", FriendLinks.handle("sam", "http://192.168.0.20:8080"), "with a port");
    }
}
