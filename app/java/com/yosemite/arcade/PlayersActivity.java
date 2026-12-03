package com.yosemite.arcade;

/**
 * Who is Player 1-4: Settings opened on Players & controllers (board SettingsPlayers). Kept as its own entry point
 * for the top bar's controllers button, the website view's menus and Play together.
 */
public class PlayersActivity extends SettingsActivity {
    @Override
    protected String defaultSection() { return "controller"; }
}
