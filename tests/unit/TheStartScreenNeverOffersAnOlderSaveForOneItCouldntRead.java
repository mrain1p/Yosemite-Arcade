package com.yosemite.arcade;

import java.util.Arrays;
import java.util.List;

/**
 * Review of save-shots (2026-12-07): the start screen's in-game save card (SaveArchives.newest) read the newest
 * archive, and when that read failed (patchy Wi-Fi, a 15 s timeout) it went on to the next one and offered that older
 * save. With no save state that is the only choice, and the game then booted the older progress. Before the branch
 * the newest archive was offered unread. An archive that couldn't be read may hold the newest save: it is the one,
 * as the game page's overview keeps it (Plan.unread). SaveArchives.newest reads each archive's card into
 * SaveVersions.mayHoldSave, as below.
 */
public class TheStartScreenNeverOffersAnOlderSaveForOneItCouldntRead {

    /** An N64 archive filed at minute t with this card ("" a state's copy alone, null unreadable). */
    private static SaveVersions.Copy archive(int id, long t, String card) {
        SaveVersions.Copy c = new SaveVersions.Copy();
        c.id = id;
        c.created = c.updated = t * 60_000;
        c.emulator = "mupen64plus";
        c.content = card;
        return c;
    }

    private static final SaveVersions.Reads CARDS = x -> SaveVersions.mayHoldSave(x.content);

    public static void testTheNewestArchiveUnreadIsStillTheOne() {
        List<SaveVersions.Copy> all = Arrays.asList(archive(2, 1, "saves/Game.eep:1a;"), archive(3, 2, null));
        T.eq(3, SaveVersions.firstSave(all, 12, CARDS).id, "the newest archive, not the older save behind it");
    }

    public static void testANewestArchiveWithOnlyAStatesCopyIsPassedOver() {
        List<SaveVersions.Copy> all = Arrays.asList(archive(2, 1, "saves/Game.eep:1a;"), archive(3, 2, ""));
        T.eq(2, SaveVersions.firstSave(all, 12, CARDS).id, "read and holding no game save: the save before it");
    }

    /** The game page's Resume says "pick where to start" for it too: the plan dates the newest unreadable archive. */
    public static void testThePageKnowsWhenTheNewestUnreadableArchiveWasFiled() {
        SaveVersions.Plan p = SaveVersions.plan(Arrays.asList(archive(2, 1, "saves/Game.eep:1a;"), archive(3, 3, null),
                archive(4, 2, null), archive(5, 4, "")), 0, 5);
        T.eq(2, p.unread, "two unreadable");
        T.eq(3 * 60_000L, p.unreadAt, "the newer of them");
        T.eq(0L, SaveVersions.plan(Arrays.asList(archive(2, 1, "saves/Game.eep:1a;")), 0, 5).unreadAt, "none");
    }

    public static void testOnlyAnEmptyCardHoldsNoSave() {
        T.yes(SaveVersions.mayHoldSave(null), "unreadable");
        T.yes(SaveVersions.mayHoldSave("saves/Game.eep:1a;"), "a game save");
        T.no(SaveVersions.mayHoldSave(""), "a state's copy alone");
    }
}
