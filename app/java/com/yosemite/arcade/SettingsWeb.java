package com.yosemite.arcade;

import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;

/** Settings › RomM website (board SettingsWebsite): open the website view, and what shapes it. */
final class SettingsWeb extends SettingsPage {

    SettingsWeb(SettingsActivity a) { super(a); }

    @Override
    String build(SettingsKit.Col col) {
        Store.Server sv = store.active();
        LinearLayout open = kit.opensCard(Icons.I.WEB, "Open the " + (sv == null ? "RomM" : sv.displayName()) + " website", 26,
                "Admin, uploads, metadata editing. " + (Device.tv(a) ? "Games on the TV itself also run in this view. " : "In-browser games also run in this view. ")
                        + Device.say(a, "Hold Back there (Hold Select on a controller) for the Yosemite Arcade menu.",
                        "Back opens a game's menu there; Hold Select on a controller opens the Yosemite Arcade menu."), 18, 6,
                () -> a.startActivity(new Intent(a, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)));
        kit.add(col, key("open", open), true);

        kit.add(col, kit.choice("size", "Page size", "Standard fits 8 covers a row", new String[]{"Extra large", "Large", "Standard", "Small"},
                Store.indexOf(Store.LAYOUTS, store.layoutWidth(), 2), i -> store.setLayoutWidth(Store.LAYOUTS[i])), false);

        String music = store.musicUrl();
        // the sub-line names the stream only when one is set (the board has none)
        View musicRow = kit.switchLink(null, "Background music", music.isEmpty() ? null : Romm.shortForm(music), !music.isEmpty(), 80,
                this::editMusic);
        // (review S16: it rides on the bridge; with Controllers in the website off it is off too, and says so)
        boolean bridge = store.bridge();
        View gameSound = PageAudio.supported() ? key("gamesound", kit.tog("Game sound through Yosemite Arcade",
                !bridge ? "Off while Controllers in the website is off" : Device.tv(a) ? "Lower delay on the TV, no crackle" : "Lower delay, no crackle",
                bridge && store.nativeGameSound(), 80, on -> { store.setNativeGameSound(on); if (!store.bridge()) a.renderBody("gamesound", false); })) : null;
        kit.add(col, kit.grid(12, 3,
                key("effects", kit.tog("Lighter effects", "Fewer blurs and animations", store.perf(), 80, store::setPerf)),
                key("sounds", kit.tog("Menu sounds", "Moving, pressing and pop-ups, on every screen", store.sounds(), 80, store::setSounds)),
                key("music", musicRow),
                gameSound,
                key("pads", kit.tog("Controllers in the website", "Also carries game sound, rumble and save warnings there", store.bridge(), 80,
                        on -> { store.setBridge(on); a.renderBody("pads", false); }))), true);
        return "open";
    }

    private void editMusic() {
        final android.widget.EditText in = Ui.input(a, "https://… (leave empty for off)", store.musicUrl());
        LinearLayout box = Ui.dialogBox(a);
        box.addView(Ui.note(a, "An internet radio or audio stream address. Plays quietly while you browse the website, never during a game. "
                + "Leave empty to turn music off."));
        box.addView(in);
        Ui.dialog(a, "Background music").setView(box)
                .setPositiveButton("Save", (d, w) -> { store.setMusicUrl(in.getText().toString()); a.renderBody("music", false); })
                .setNegativeButton("Cancel", null).show();
        in.requestFocus();
    }
}
