package com.yosemite.arcade;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * One of every kind of pop-up the app has, with made-up people and games, for looking at them side by side: the
 * "Every pop-up" screen (PopupsActivity, from Recent errors & events while Debug mode is on) lists them, and the
 * start hook {@code --es popup <key>} shows one over the library for a screenshot (tests/device/popups.sh takes them
 * all). Each sample is built by the same code as the real thing (Dlg, Toasts, PlayingWatch, PlayMenu, Overlays) with
 * the words of a real place in the app, so a change to how pop-ups look or move shows here first. A new kind of
 * pop-up gets a sample here. Nothing in it reaches the server. Main thread.
 */
final class Popups {

    interface Show { void on(Activity a); }

    static final class Sample {
        final String key, group, label;
        final Show show;

        Sample(String key, String group, String label, Show show) { this.key = key; this.group = group; this.label = label; this.show = show; }
    }

    static final String DIALOGS = "Questions and menus", NOTES = "Short notes", CARDS = "From other people", GAME = "Over a game";

    private Popups() { }

    static Sample find(String key) {
        for (Sample s : all()) if (s.key.equals(key)) return s;
        return null;
    }

    static List<Sample> all() {
        List<Sample> l = new ArrayList<>();
        // ---- the centre card (Dlg)
        l.add(new Sample("confirm", DIALOGS, "A question", a -> Dlg.confirm(a, "Leave Yosemite Arcade?",
                "You stay signed in to RomM.", "Stay", "Leave", false, null)));
        l.add(new Sample("danger", DIALOGS, "A question that loses something", a -> Dlg.confirm(a, "Reset Yosemite Arcade?",
                "Forgets your servers, players and settings on " + Device.here(a) + ". Nothing on your server changes.",
                "Cancel", "Reset", true, null)));
        l.add(new Sample("long-buttons", DIALOGS, "A question with long answers", a -> Dlg.confirm(a, "End the party for everyone?",
                "You're hosting a party. Signing out ends it for everyone in it: they go back to their own screens and the party is gone.",
                "Stay", "End party  ·  sign out", true, null)));
        l.add(new Sample("info", DIALOGS, "Something to know", a -> Ui.dialog(a, "Nobody was playing")
                .setMessage("Super Mario Sunshine was saved and closed after 20 minutes without a press, so the console is free for others. "
                        + "Your game continues from where it was saved.")
                .setPositiveButton("OK", null).show()));
        l.add(new Sample("wait", DIALOGS, "Working on it", a -> Ui.dialog(a, "Checking…").setMessage("romm.example.com").setBusy(true).show()));
        l.add(new Sample("more", DIALOGS, "A game's More menu", a -> Ui.dialog(a, "Super Mario Sunshine")
                .setCover(cover(a), "Orbit · 2002", "Streams from your server")
                .setItems(new CharSequence[]{"Play now", "Add to favorites", "Game page", "Add to a collection"},
                        new Icons.Icon[]{Icons.I.PLAY, Icons.I.HEART, Icons.I.INFO, Icons.I.BOOKMARKS}, null)
                .setItemNotes(new CharSequence[]{"from today 9:12 PM", null, null, "in 2 of yours"}).show()));
        l.add(new Sample("rows-icons", DIALOGS, "Choices with icons", a -> Ui.dialog(a, "Add player 2").setSubtitle("How do they play?")
                .setItems(new CharSequence[]{"With a controller", "With a phone", "Pair a new controller"},
                        new Icons.Icon[]{Icons.I.PAD, Icons.I.PHONE, Icons.I.PLUS}, null).show()));
        l.add(new Sample("rows-plain", DIALOGS, "Choices, words only", a -> Ui.dialog(a, "Leave?").setSubtitle("You're playing with Sam’s party.")
                .setItems(new String[]{"Stay", "Leave this game  ·  stay in the party", "Leave the party too"},
                        new Icons.Icon[]{Icons.I.PLAY, Icons.I.LEAVE, Icons.I.PEOPLE}, null)
                .setDangerItem(2).setFooter("Choose", "Stay").show()));
        l.add(new Sample("person", DIALOGS, "A person's menu", a -> Ui.dialog(a, "Sam  ·  Mario Kart: Double Dash")
                .setItems(new CharSequence[]{"Join as player 2", "Watch", "Message Sam", "Invite to a party"},
                        new Icons.Icon[]{Icons.I.PAD, Icons.I.PLAYCIRCLE, Icons.I.CHAT, Icons.I.PEOPLE}, null).show()));
        l.add(new Sample("radio", DIALOGS, "Pick one", a -> Ui.dialog(a, "Status").setSubtitle("Super Mario Sunshine · only you see this")
                .setSingleChoiceItems(new CharSequence[]{"Not set", "Now playing", "Backlog", "Finished", "100% done"}, 1, (d, w) -> d.dismiss())
                .setFooter("Pick", "Keep as it is").show()));
        // ---- friends on other servers (FriendsUi)
        l.add(new Sample("friends", DIALOGS, "The friends list", a -> {
            List<String> who = new ArrayList<>(java.util.Arrays.asList("sam@arcade.example.org", "Jo", "kim@games.example.net"));
            FriendsUi.listCard(a, who, new String[]{"sam", "Jo", "kim"}, new CharSequence[]{"Other server  ·  Playing Mario Kart: Double Dash",
                    "On Yosemite Arcade now", "Other server  ·  Not on now"}, java.util.Arrays.asList(true, true, false));
        }));
        l.add(new Sample("friends-none", DIALOGS, "The friends list, nobody yet", a -> FriendsUi.listCard(a, new ArrayList<String>(),
                new String[0], new CharSequence[0], new ArrayList<Boolean>())));
        l.add(new Sample("friend-menu", DIALOGS, "A friend on another server", a -> FriendsUi.friendMenu(a, "sam@arcade.example.org", "sam",
                "arcade.example.org", "Online")));
        l.add(new Sample("friend-add", DIALOGS, "Add friend: the link, counted down", a -> FriendsUi.addCard(a,
                "https://arcade.example.org/arcade-tv/friend.html#n=sam&r=arcadefr-example&p=examplepassword&k=examplesecret&x=0",
                System.currentTimeMillis() + 9 * 60_000L + 20_000L, null, -1)));
        l.add(new Sample("friend-add-signin", DIALOGS, "Add friend on a code sign-in", a -> FriendsUi.addCard(a, null, 0, "signin", -1)));
        l.add(new Sample("friend-expired", DIALOGS, "My friend link ran out", a -> FriendsUi.expired(a, null, true)));
        l.add(new Sample("friend-expired-theirs", DIALOGS, "A friend's link ran out", a -> FriendsUi.expired(a, "sam", false)));
        l.add(new Sample("friend-got-link", DIALOGS, "Got a link", a -> {
            if (Device.touch(a)) FriendsUi.gotLink(a); else FriendsUi.gotLinkCard(a, "http://192.168.0.20:8123/example", null);
        }));
        l.add(new Sample("friend-ask", DIALOGS, "Add Sam as a friend?", a -> FriendsUi.askSample(a)));
        l.add(new Sample("friend-adding", DIALOGS, "Adding a friend, waiting for their app", a -> FriendsUi.addingCard(a, "sam",
                "Waiting for sam’s Yosemite Arcade. It has to be open to finish.", null, null)));
        l.add(new Sample("friend-see", DIALOGS, "What friends see", a -> FriendsUi.see(a)));
        l.add(new Sample("people", DIALOGS, "Pick people (invite who?)", a -> Ui.dialog(a, "Invite who?")
                .setSubtitle("They join your party: the group that stays together between games.")
                .setPeople(new String[]{"Sam", "Alex", "Jo"}, new CharSequence[]{"Playing Mario Kart 64", "On Yosemite Arcade now", "On Yosemite Arcade now"},
                        new boolean[]{true, false, false}, null)
                .setPickedLabel((n, only) -> Dlg.pickedWords("Invite", n, only))
                .setPositiveButton("Invite", null).setNegativeButton("Cancel", null).show()));
        l.add(new Sample("ticks", DIALOGS, "Pick several (which collections?)", a -> Ui.dialog(a, "Add to collections")
                .setMultiChoiceItems(new CharSequence[]{"Favorites", "Couch co-op", "Finish this year"}, new boolean[]{true, false, false}, null)
                .setPositiveButton("Save", null).setNegativeButton("Cancel", null).show()));
        l.add(new Sample("form", DIALOGS, "A form", a -> Messages.write(a, t -> { })));
        l.add(new Sample("message", DIALOGS, "Writing to someone", a -> Messages.pickText(a, "Message to Sam", t -> { })));
        l.add(new Sample("qr", DIALOGS, "A code to scan", a -> PlayMenu.bigQr(a, "Play with a phone", "http://192.168.1.20:8123/k3v9x2/")));
        l.add(new Sample("lost", DIALOGS, "Connection lost", a -> Ui.dialog(a, "Connection lost")
                .setMessage("The picture stopped 3 s ago. Your game is still running on the server, so nothing is lost yet.")
                .setDisc(Dlg.DISC_WARN).setRetry("Trying again by itself", 0.66f, "2 of 3").setPrimaryFirst(true)
                .setPositiveButton("Reconnect", null).setNegativeButton("Save and quit", null).show()));
        l.add(new Sample("end", DIALOGS, "The end of a game with others", a -> Ui.dialog(a, "Played with Sam and Alex")
                .setSubtitle("Mario Kart: Double Dash · 42 minutes").setCorner(true)
                .setNegativeButton("Back", null).setPositiveButton("Stay together", null).setNeutralButton("Message", null).show()));

        // ---- the pill (Toasts)
        l.add(new Sample("toast", NOTES, "Plain", a -> Toasts.show(a, "Showing everything", Toasts.INFO, HOLD)));
        l.add(new Sample("toast-ok", NOTES, "It worked", a -> Toasts.show(a, "Added to favorites", Toasts.OK, HOLD)));
        l.add(new Sample("toast-warn", NOTES, "It didn't", a -> Toasts.show(a, "RomM didn't save that. Try again.", Toasts.WARN, HOLD)));
        l.add(new Sample("toast-person", NOTES, "About a person", a -> Toasts.person(a, layer(a), "Invited Sam to the party", "Sam", HOLD)));
        l.add(new Sample("toast-long", NOTES, "Two lines", a -> Toasts.show(a, "Inviting needs a sign-in with your password once: see "
                + "“Turn on messages and parties” on Play together.", Toasts.WARN, HOLD)));
        l.add(new Sample("toast-dialog", NOTES, "Over a question", a -> {
            Dlg.confirm(a, "Forget all controllers?", "Every controller loses its seat and its options. They take free seats again when used.",
                    "Cancel", "Forget all", true, null);
            Toasts.show(a, "The seats changed. Nothing was moved.", Toasts.WARN, HOLD);
        }));

        // ---- the corner card (PlayingWatch)
        l.add(new Sample("card-playing", CARDS, "Someone is playing", a -> PlayingWatch.sample(a, "PLAYING NOW", "Sam", cover(a),
                "Sam is playing", "Mario Kart: Double Dash · Orbit", "Hold OK to join as Player 2", "Jo is playing too")));
        l.add(new Sample("card-invite", CARDS, "An invite to a game", a -> PlayingWatch.sample(a, "INVITE", "Sam", cover(a),
                "Sam invites you to play", "Mario Kart: Double Dash · Orbit", "Hold OK to join  ·  or hold Select", null)));
        l.add(new Sample("card-party", CARDS, "An invite to a party", a -> PlayingWatch.sample(a, "PARTY", "Sam", null,
                "Sam invites you to a party", "Talk, pick a game, play together", "Hold OK to join the party  ·  or hold Select", null)));
        l.add(new Sample("card-message", CARDS, "A message", a -> PlayingWatch.sample(a, "MESSAGE", "Sam", null,
                "Sam", "Want to play? One more round?", "Hold OK to reply", null)));
        l.add(new Sample("card-answer", CARDS, "An answer to your ask", a -> PlayingWatch.sample(a, "ASK TO JOIN", "Sam", null,
                "Sam said yes", "You join by yourself when their game opens", null, null)));
        l.add(new Sample("card-two", CARDS, "Two at once", a -> {
            PlayingWatch.sample(a, "MESSAGE", "Alex", null, "Alex", "gg", "Hold OK to reply", null);
            a.getWindow().getDecorView().postDelayed(() -> { // a moment later, as it happens: the first one is pushed up
                if (Ui.alive(a)) PlayingWatch.sample(a, "PLAYING NOW", "Sam", cover(a), "Sam is playing", "Mario Kart: Double Dash · Orbit", "Hold OK to join as Player 2", null);
            }, 1200);
        }));
        l.add(new Sample("card-toast", CARDS, "A card and a note together", a -> {
            PlayingWatch.sample(a, "INVITE", "Sam", cover(a), "Sam invites you to play", "Mario Kart: Double Dash · Orbit",
                    "Hold OK to join  ·  or hold Select", null);
            Toasts.show(a, "Added to favorites", Toasts.OK, HOLD);
        }));

        l.add(new Sample("card-online", CARDS, "Someone came online (proposed, not in the app yet)", a -> PlayingWatch.sample(a, "ONLINE", "Sam", null,
                "Sam is online", null, "Hold OK to invite to a party", null)));

        // ---- proposed: designs only, nothing in the app shows these yet
        l.add(new Sample("new-party", CARDS, "A friend opened a party (proposed)", a -> PlayingWatch.sample(a, "PARTY", "Sam", null,
                "Sam opened a party", "1 other is in it", "Hold OK to join the party", null)));
        l.add(new Sample("new-update", CARDS, "An update is ready (proposed)", a -> PlayingWatch.sample(a, "UPDATE", null, null,
                "Version 0.27.84 is ready", "About a minute, then the app starts again", "Hold OK to get it", null)));
        l.add(new Sample("new-battery", NOTES, "Controller battery low (proposed)", a -> Toasts.show(a,
                "Player 2’s controller is at 10%  ·  8BitDo Lite 2, charge it soon", Toasts.PAD, HOLD)));
        l.add(new Sample("new-pad-lost", NOTES, "A controller dropped out in a game (proposed)", a -> Toasts.show(a,
                "Player 2’s controller disconnected  ·  press a button on it to come back", Toasts.PAD, HOLD)));
        l.add(new Sample("new-undo", NOTES, "Undo on a note that removes (proposed)", a -> Toasts.undoable(a,
                "Removed from favorites", () -> Toasts.show(a, "Added to favorites", Toasts.OK))));

        // ---- over a game (the same pill and card; the game has the keys)
        l.add(new Sample("game-joined", GAME, "A player joined", a -> Overlays.person(a, layer(a), "Sam", "Sam joined with a phone  ·  player 2")));
        l.add(new Sample("game-pad", GAME, "A controller connected", a -> Overlays.notice(a, layer(a),
                "8BitDo Lite 2 connected  ·  press a button on it to play", HOLD)));
        l.add(new Sample("game-ask", GAME, "Someone asks to join", a -> Overlays.person(a, layer(a), "Sam",
                "Sam asks to join  ·  this console can't open a game that is already running. To let people in, start it with Others can join on.")));
        l.add(new Sample("game-message", GAME, "A message in a game", a -> PlayingWatch.gameCard(a, "MESSAGE", "Sam", "Sam",
                "Want to play? One more round?", "Open the game menu to reply", HOLD)));
        l.add(new Sample("game-nobody", GAME, "Nobody is playing: scan to play", a -> Overlays.nobodyCard(a, layer(a), 99, null,
                "http://192.168.1.20:8123/k3v9x2/?g=Mario%20Kart%20Double%20Dash&s=orbit&n=4&v=2")));
        l.add(new Sample("game-badge", GAME, "Who has which controller", a -> Overlays.badge(a, layer(a), null, "P1 8BitDo 80%  ·  P2 Sam's phone")));
        return l;
    }

    /** How long a sample's note stays, so a screenshot catches it. */
    private static final long HOLD = 8000;

    private static FrameLayout layer(Activity a) { return (FrameLayout) a.getWindow().getDecorView(); }

    /** A made-up box: no real game's art in a picture that gets shared. */
    private static Drawable cover(Activity a) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF2B8FB8, 0xFF1B4E7A});
        g.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        return g;
    }

    /** The start hook: shows that sample on the first of our screens to be in front (a cold start takes a moment). */
    static void whenInFront(final String key, final android.os.Handler h, final int tries) {
        h.postDelayed(() -> {
            Activity f = PlayingWatch.front();
            Sample s = find(key);
            if (s == null) return;
            if (Ui.alive(f) && f.hasWindowFocus()) s.show.on(f);
            else if (tries < 20) whenInFront(key, h, tries + 1);
        }, tries == 0 ? 2500 : 1000);
    }
}
