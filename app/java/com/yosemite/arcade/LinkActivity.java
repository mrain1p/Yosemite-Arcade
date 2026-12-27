package com.yosemite.arcade;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/**
 * A friend's invite link coming in from another app on a phone or tablet: shared to Yosemite Arcade (a chat app's
 * Share, as text), or tapped where Android offers the app for it (a /streaming link; Android 12 and later never
 * opens an unchecked web link in an app by itself, so there Share and JoinActivity's Paste are the ways in).
 * No screen of its own: it finds the link (InviteLinks) and hands it to JoinActivity, where Join stays one tap: a
 * link from a chat app never starts a stream by itself. A tapped /streaming link that isn't an invite goes back to
 * the browser. With a game of ours still on (Notify.game: one waiting 5 minutes for its player, or a controller
 * seat) it only brings that game back and says so, as a notification's tap does: never a second game over the first.
 * An invite to someone's server (ServerInvite) goes to InviteActivity instead.
 * On in the manifest, so Share works on a phone before the app was ever opened; switched off on a TV (ArcadeApp),
 * so a TV never offers it.
 */
public class LinkActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { handle(getIntent()); } catch (Exception e) { DebugLog.add(this, DebugLog.EVENT, "Invite link: " + e.getClass().getSimpleName()); }
        finish();
        overridePendingTransition(0, 0);
    }

    private void handle(Intent i) {
        if (i == null || Device.tv(this)) return;
        String text = null;
        boolean tapped = false;
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
            text = t == null ? null : t.toString();
        } else if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) {
            text = i.getDataString();
            tapped = true;
            if ("yosemitearcade".equals(i.getData().getScheme())) { // friend.html's button: the link itself rides in "l"
                String l = null;
                try { l = i.getData().getQueryParameter("l"); } catch (Exception ignored) { }
                if (FriendLinks.find(l) == null) return; // (only ever a friend's link; anything else does nothing)
                text = l;
            }
        }
        // a game of ours is on: no link opens a screen over it. A friend's link cleared the screens above Play
        // together, the game among them, and a guest's game closed without a question (review 2026-12-26, 5); a server
        // invite would change the server under it.
        boolean invite = !tapped && ServerInvite.find(text) != null, friend = FriendLinks.find(text) != null;
        if (staysInTheGame(Notify.game() != null, invite || friend)) { backToTheGame(invite ? "Server invite" : "Friend link"); return; }
        if (invite) { // an invite to someone's server: added and signed in there
            DebugLog.add(this, DebugLog.EVENT, "Server invite shared from another app: " + Romm.host(ServerInvite.find(text).base));
            startActivity(new Intent(this, InviteActivity.class).putExtra(InviteActivity.EXTRA_TEXT, text)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        if (friend) { // a friend's link (alone or in the message it was sent in): Play together asks
            DebugLog.add(this, DebugLog.EVENT, "Friend link " + (tapped ? "opened" : "shared") + " from another app: " + FriendLinks.find(text).host());
            startActivity(FriendsUi.intent(this, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        String link = InviteLinks.find(text);
        if (link == null && !tapped && PadLink.controllerCode(text) != null) link = text.trim(); // a TV's code: Join makes a controller
        if (link == null) {
            if (tapped) toBrowser(i.getData());
            else Toasts.show(getApplicationContext(), "There's no invite link in that", Toasts.INFO, 3500);
            return;
        }
        DebugLog.add(this, DebugLog.EVENT, "Invite link " + (tapped ? "opened" : "shared") + " from another app: " + Uri.parse(link).getHost());
        // a game of ours waits for its player (or a controller seat): back to it, never a second one over it
        if (staysInTheGame(Notify.game() != null, true)) { backToTheGame("Invite link"); return; }
        startActivity(new Intent(this, JoinActivity.class).putExtra(JoinActivity.EXTRA_LINK, link)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); // (into our own task, not the sharing app's)
    }

    /** Whether a link that would open one of our screens is held back: always while a game of ours is on. */
    static boolean staysInTheGame(boolean gameOn, boolean opensAScreen) { return gameOn && opensAScreen; }

    /** The game comes back to the front and says why the link did nothing. */
    private void backToTheGame(String what) {
        Activity g = Notify.game();
        if (g == null) return;
        DebugLog.add(this, DebugLog.EVENT, what + ": a game is still on, back to it");
        startActivity(new Intent(this, g.getClass()).putExtra(StreamActivity.EXTRA_KEEPER, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        Toasts.show(getApplicationContext(), "You're still in a game. Leave it first, then open the link again.", Toasts.INFO, 4500);
    }

    /** Not an invite: the page it is opens where it would have without us (a browser), never in a loop back here. */
    private void toBrowser(Uri u) {
        Intent view = new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE);
        Intent pick = Intent.createChooser(view, null);
        pick.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, new ComponentName[]{new ComponentName(this, LinkActivity.class)});
        try { startActivity(pick); } catch (Exception ignored) { }
    }
}
