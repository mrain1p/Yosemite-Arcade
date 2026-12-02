package com.yosemite.arcade;

import android.content.Intent;
import android.os.Bundle;

/**
 * Where Arcade TV starts (the TV's home screen launches this). It shows nothing itself: first-time setup
 * when there's no server yet, then straight to the screen picked in Settings (the library, unless changed).
 * The library is the app's one home; settings are a screen opened from it.
 */
public class HomeActivity extends TvActivity {

    private static final int REQ_SETUP = 1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (new Store(this).active() == null) {
            if (b == null) startActivityForResult(new Intent(this, ServersActivity.class), REQ_SETUP);
        } else {
            go();
        }
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req != REQ_SETUP) return;
        if (new Store(this).active() == null) finish(); // left setup without a server
        else go();
    }

    private void go() {
        int start = new Store(this).startScreen();
        if (start == 1) {
            // RomM's website on top of the library, so Back from it lands in the library
            startActivity(new Intent(this, LibraryActivity.class));
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } else {
            startActivity(new Intent(this, LibraryActivity.class));
            if (start == 2) startActivity(new Intent(this, SettingsActivity.class));
        }
        // For testing over adb, in debug mode only: `am start -n com.yosemite.arcade/.HomeActivity --ei rom 123`
        // opens that game's page (the other screens can't be started from outside the app).
        // test hook (debug mode only): --es playing "Name|Game|romId|platform|container" shows that entry in the
        // library's "Playing now on your server" row, as if another user had opened a game to others
        // test hook (debug mode only): --es token <RomM device token> signs this TV in as that token's user
        // (web sign-in cookies are dropped first), to try a second player without typing a password
        String token = getIntent().getStringExtra("token");
        if (token != null && !token.isEmpty() && new Store(this).debug() && new Store(this).active() != null) {
            Auth.signOut(this);
            new Store(this).setToken(new Store(this).active().id, token);
            Auth.load(this);
        }
        String playing = getIntent().getStringExtra("playing");
        if (playing != null && new Store(this).debug()) LibraryActivity.debugPlaying = playing;
        int rom = getIntent().getIntExtra("rom", 0);
        if (rom > 0 && new Store(this).debug()) Library.openPage(this, rom);
        finish();
    }
}
