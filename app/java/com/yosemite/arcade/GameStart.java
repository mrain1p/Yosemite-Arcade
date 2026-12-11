package com.yosemite.arcade;

import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * The game page's start: what Play / Resume says and starts (the newest save state, the start screen when an
 * in-game save is newer), said again once the in-game saves are read, and the line under the buttons: who can join,
 * the Others can join switch, Join / Ask someone playing it now. Main thread.
 */
final class GameStart {

    private final GameActivity a;

    GameStart(GameActivity a) { this.a = a; }

    /** "Resume · from tonight, 8:40 PM": straight into the newest save state (the start screen only when there's a choice). */
    TextView playButton() {
        boolean st = a.streamed(), tv = a.onTv();
        String label, sub;
        Runnable go;
        int role = LibraryUi.PRIMARY;
        if (a.rom.optBoolean("missing_from_fs")) {
            // RomM lists the game but its file is gone from the library folder: neither a stream nor the browser
            // player could start it, so the page says why instead of offering Play
            return a.ui.button(LibraryUi.SECONDARY, "File missing on the server", Icons.I.INFO, LibraryUi.S_76,
                    () -> Toasts.show(a, missingLine(), Toasts.WARN, 5000));
        }
        if (st) {
            String[] w = streamWords();
            label = w[0];
            sub = w[1];
            // (as the words say when pressed; during a refresh the stream picks: the newest state here may be the
            // one from before the game just played)
            // (nor right after a game ended on this console: its state may not be in the list yet, so the stream picks)
            go = () -> Library.playStream(a, a.store, a.romId,
                    a.refreshing || Lockout.justEnded(a.slug(), System.currentTimeMillis(), 10_000) ? 0 : resumeState());
        } else if (tv) {
            label = How.HERE.action(Device.here(a));
            sub = Device.tv(a) ? "runs on this TV" : "in RomM's browser player";
            go = () -> Library.playOnTv(a, a.romId);
        } else {
            label = "Can't play here";
            sub = null;
            role = LibraryUi.SECONDARY;
            go = () -> Toasts.show(a, a.howLine(), Toasts.INFO, Library.streamsNothing() ? 8000 : 3500); // (the no-streams hint is longer)
        }
        TextView b = a.ui.button(role, label, st || tv ? Icons.I.PLAY : Icons.I.LOCK, LibraryUi.S_76, go);
        playWords(b, label, sub);
        return b;
    }

    /** Play's words: what it starts from beside the word, or (upright on a phone) under it. */
    private void playWords(TextView b, String label, String sub) {
        if (Look.narrow(a)) { a.ui.buttonUnder(b, label, sub); return; }
        b.setText(label);
        if (sub != null) a.ui.buttonSuffix(b, "· " + sub);
    }

    /** Why a game whose file is gone can't start (the stream's own words for it, StreamActivity.missingText). */
    private String missingLine() {
        return "Its file isn't in the library folder on " + Store.Server.inSentence(a.store.active())
                + " any more. Put the file back, or rescan the library in RomM.";
    }

    /** A streamed game with no save state to start from: "Resume" with an in-game save, else "Play" (GameData.resumes). */
    private String startWord() {
        JSONArray saves = a.rom.optJSONArray("user_saves");
        return GameData.resumes(false, SaveArchives.anyChangedBare(saves), SaveArchives.anyArchive(saves) || SaveArchives.anyBare(saves),
                a.saveRows.saveInfo) ? "Resume" : "Play";
    }

    /**
     * A streamed game's play button words {label, the part after the dot}: "Resume · from <the newest state>" goes
     * straight into it; "Resume · pick where to start" when the start screen offers an in-game save newer than it
     * (consoles without a save picker, like GameCube, load their memory card by themselves); with no save state,
     * Resume only with an in-game save to continue (playing before is not enough).
     */
    private String[] streamWords() {
        JSONObject newest = a.pickableStates.isEmpty() ? null : a.pickableStates.get(0);
        if (newest == null) return new String[]{startWord(), "streams from " + Store.Server.inSentence(a.store.active())};
        // (a console whose in-game saves the page can't read: the stream nearly always goes straight in)
        return resumeState() != 0 || !a.store.resumeAsks() && !pageReadsSaves()
                ? new String[]{"Resume", "from " + GameFacts.friendly(GameData.when(newest), false)}
                : new String[]{"Resume", "pick where to start"};
    }

    /** Whether the page itself can tell that an in-game save is newer than the save state (else only the stream can). */
    private boolean pageReadsSaves() { return a.data != null && a.data.savePicker; }

    /**
     * The save state Resume goes straight into, 0: the stream decides. 0 with no state, with an in-game save newer
     * than it, with "Always ask" (the start screen is the stream's), and on a console whose saves this page can't
     * compare (GameCube, Wii, PS2: only the stream sees a memory card written after the state).
     */
    private int resumeState() {
        JSONObject newest = a.pickableStates.isEmpty() ? null : a.pickableStates.get(0);
        if (newest == null || a.store.resumeAsks() || !pageReadsSaves()) return 0;
        return offeredSave(newest) <= GameData.when(newest) + 120_000L ? newest.optInt("id") : 0;
    }

    /**
     * When the in-game save the start screen offers beside this save state was written (0: none). Read: the saves
     * row's first in-game save, or a newer archive that couldn't be read (as the start screen's SaveArchives.newest),
     * none when it is the save filed with this state (the start screen's sameSave). Not read yet, or read from a list
     * of RomM's saves older than the page's (a refresh: RomM filed a save since; until it is read again): the newest
     * of RomM's saves, any (the words are told again once read, playWordsAgain).
     */
    private long offeredSave(JSONObject state) {
        JSONArray saves = a.rom.optJSONArray("user_saves");
        SaveArchives.Overview o = a.saveRows.saveInfo;
        if (o != null && !GameSaves.savesKey(saves).equals(a.saveRows.saveInfoOf)) o = null;
        long t = 0;
        if (o == null) {
            for (int i = 0; saves != null && i < saves.length(); i++) {
                JSONObject s = saves.optJSONObject(i);
                if (s != null) t = Math.max(t, GameData.when(s));
            }
            return t;
        }
        if (!o.versions.isEmpty()) {
            SaveArchives.Version v = o.versions.get(0);
            JSONObject paired = saves == null ? null : SaveArchives.pairedWith(state, saves);
            boolean withState = false;
            for (JSONObject c : v.all) withState |= paired != null && c != null && c.optInt("id") == paired.optInt("id");
            if (!withState) t = v.time;
        }
        return Math.max(t, o.unreadAt);
    }

    /**
     * The in-game saves were read: a play button drawn before that may say Play where a real game save makes it
     * Resume, or "pick where to start" where only old copies are newer than the save state. Only its words change,
     * in its place (what it starts is decided when pressed, resumeState).
     */
    void playWordsAgain() {
        View v = a.byKey.get("play");
        if (!(v instanceof TextView) || a.rom == null || !a.streamed() || a.rom.optBoolean("missing_from_fs")) return;
        TextView play = (TextView) v;
        String[] w = streamWords();
        String now = play.getText().toString();
        if (now.equals(w[0] + "  · " + w[1]) || now.equals(w[0] + '\n' + w[1])) return;
        playWords(play, w[0], w[1]); // (upright on a phone the second words sit under the first)
    }

    /** The line under the buttons: who can join, the Others can join switch, Join / Ask someone playing it now. */
    void fillJoin() {
        if (a.hero.joinLine == null || a.rom == null) return;
        a.hero.joinLine.removeAllViews();
        boolean st = a.streamed();
        boolean open = a.store.playWithOthers();
        String players = GameFacts.players(a.rom);
        boolean multi = GameFacts.maxPlayers(a.rom) > 1;
        String text;
        int dot;
        if (st) {
            String who = players.isEmpty() ? "" : players + ": ";
            // "closed" rather than the board's "hidden": Hidden is the separate Visibility setting in this app
            text = multi ? who + (open ? "people on your server can join when you start it" : "it's closed, so nobody can join")
                    : who + (open ? "people on your server can watch and talk while you play" : "it's closed, so nobody can watch");
            dot = open ? Look.GREEN : Look.DIM;
        } else if (a.onTv()) {
            text = "Runs on " + Device.here(a) + ": people elsewhere can't join this one. Phones in the room can play.";
            dot = Look.DIM;
        } else {
            text = a.howLine();
            dot = Look.RED;
        }
        final boolean canJoin = a.playing != null && a.playing.joinable, canAsk = a.playing != null && !canJoin && PlayingWatch.canAsk(a.playing);
        if (a.playing != null) {
            text = a.playing.host + " is playing this right now on your server." + (canJoin ? " There is a seat for you." : "");
            dot = Look.GREEN;
        }
        // upright the line is a column: the dot and the words (wrapping), then Join under them; your own setting is
        // one row, the words and its switch
        boolean narrow = a.hero.joinLine.getOrientation() == LinearLayout.VERTICAL;
        if (narrow && st && !canJoin && !canAsk && a.playing == null) {
            final String say = text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
            View r = a.ui.toggleRow("Others can join", say, open, on -> {
                a.store.setPlayWithOthers(on);
                Toasts.show(a, on ? "Others on your server can join the games you start" : "Closed: others can't join the games you start",
                        on ? Toasts.OK : Toasts.INFO);
                a.hero.joinLine.postDelayed(() -> { if (Ui.alive(a)) a.keepFocus(this::fillJoin); }, 260); // after the switch's slide
            });
            a.name(r, "others");
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.topMargin = a.ui.px(12); // a little air under the buttons
            a.hero.joinLine.addView(r, rl);
            return;
        }
        LinearLayout words = a.hero.joinLine;
        if (narrow) {
            words = new LinearLayout(a);
            words.setGravity(Gravity.CENTER_VERTICAL);
            a.hero.joinLine.addView(words, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        View d = new View(a);
        d.setBackground(Look.oval(dot));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(a.ui.px(12), a.ui.px(12));
        dl.leftMargin = a.in;
        words.addView(d, dl);
        TextView t = a.ui.text(text, 19, Look.SOFT, 400);
        if (narrow) t.setMaxLines(3);
        else {
            t.setSingleLine(true);
            t.setMaxWidth(a.ui.px(820));
        }
        t.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tl = narrow ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) : LibraryUi.wrap();
        tl.leftMargin = a.ui.px(12);
        words.addView(t, tl);
        if (st && !canJoin && !canAsk) { // the board: the switch makes way for Join when a friend is in it
            View sw = othersSwitch(open);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, a.ui.px(46) + 2 * a.in);
            sl.leftMargin = narrow ? 0 : a.ui.px(14) - a.in;
            if (narrow) sl.topMargin = a.ui.px(12) - a.in;
            a.hero.joinLine.addView(sw, sl);
        }
        if (canJoin) {
            final LibraryActivity.Playing p = a.playing;
            // the board's green chip (not the big JOIN button): 46 high, people icon 18
            TextView j = a.ui.chipI(null, "Join " + p.host, LibraryUi.C_46, () -> PlayingWatch.join(a, p, a.base));
            Hands.guard(j, "Join on a game's page", p::key);
            j.setCompoundDrawables(Icons.draw(Icons.I.PEOPLE, Look.GREEN, a.ui.px(18)), null, null, null);
            j.setCompoundDrawablePadding(a.ui.px(8));
            a.ui.chipGreen(j);
            j.setMaxWidth(a.ui.px(420));
            a.holdForMore(j);
            a.name(j, "join");
            LinearLayout.LayoutParams jl = (LinearLayout.LayoutParams) j.getLayoutParams();
            jl.leftMargin = narrow ? 0 : a.ui.px(14) - a.in;
            if (narrow) jl.topMargin = a.ui.px(12) - a.in;
            a.hero.joinLine.addView(j, jl);
        } else if (canAsk) {
            final LibraryActivity.Playing p = a.playing;
            TextView j = a.ui.button(LibraryUi.ASK, "Ask " + p.host + " to join", null, LibraryUi.S_46, () -> PlayingWatch.ask(a, p));
            a.name(j, "ask");
            if (narrow) {
                LinearLayout.LayoutParams al = (LinearLayout.LayoutParams) j.getLayoutParams();
                al.topMargin = a.ui.px(12) - a.in;
                a.hero.joinLine.addView(j, al);
            } else a.hero.addAction(a.hero.joinLine, j);
        }
    }

    /** "Others can join  [switch] Open": the setting for every game you start (Settings > Streaming has it too). */
    private View othersSwitch(boolean open) {
        final LinearLayout c = new LinearLayout(a);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(a.ui.px(16) + a.in, 0, a.ui.px(10) + a.in, 0);
        c.setBackground(Look.control(a, a.ui.round(Look.RAISED, LibraryUi.PILL), LibraryUi.PILL));
        Look.noShadow(c);
        c.addView(a.ui.iconView(Icons.I.PEOPLE, LibraryUi.TEXT, 18));
        TextView l = a.ui.text("Others can join", 18, LibraryUi.MUTED, 400); // the board's chip label (.chip i) is muted
        LinearLayout.LayoutParams ll = LibraryUi.wrap();
        ll.leftMargin = a.ui.px(10);
        c.addView(l, ll);
        final LibraryUi.OnOff sw = (LibraryUi.OnOff) a.ui.onOff("Open", "Closed", open);
        LinearLayout.LayoutParams sl = (LinearLayout.LayoutParams) sw.getLayoutParams();
        sl.leftMargin = a.ui.px(12);
        c.addView(sw, sl);
        a.ui.clickable(c, () -> {
            boolean on = !sw.isOn();
            a.store.setPlayWithOthers(on);
            sw.show(on, true);
            Toasts.show(a, on ? "Others on your server can join the games you start" : "Closed: others can't join the games you start",
                    on ? Toasts.OK : Toasts.INFO);
            c.postDelayed(() -> { if (Ui.alive(a)) a.keepFocus(this::fillJoin); }, 260); // after the switch's slide
        });
        a.ui.lift(c);
        a.holdForMore(c);
        a.name(c, "others");
        return c;
    }
}
