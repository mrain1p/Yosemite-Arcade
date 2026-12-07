package com.yosemite.arcade;

/**
 * A guest whose picture dropped: is the host's game still running? (plain Java)
 * Two places can say: RomM's list of games open to others (a joined player's game is always one of them; a guest from
 * a friend's invite link has no RomM here) and the stream seat itself, asked about our own place in it (its session
 * context with our token). Running by either: the reconnect path as before. Ended by one and running by neither: the
 * host ended it, so no retries and no Reconnect. Neither answered: nothing is known, the reconnect path again.
 */
final class HostCheck {

    private HostCheck() { }

    static final int UNKNOWN = 0, RUNS = 1, ENDED = 2;

    /** RomM's answer to its list of games open to others: listing the host's game, it runs; without it, it ended. */
    static int romm(int code, boolean listed) {
        if (code < 200 || code >= 300) return UNKNOWN; // no answer, or a server error: says nothing
        return listed ? RUNS : ENDED;
    }

    /** The seat's answer about our place in it: ours still (2xx), gone (a real refusal, PadSeat.gone), or nothing known. */
    static int seat(int code) {
        if (code >= 200 && code < 300) return RUNS;
        return PadSeat.gone(code) ? ENDED : UNKNOWN;
    }

    /** The host's game is over: one place says it ended and none says it runs. */
    static boolean over(int romm, int seat) {
        if (romm == RUNS || seat == RUNS) return false;
        return romm == ENDED || seat == ENDED;
    }

    /** Is this entry of RomM's list (host_username, platform, container, rom_id) the game we joined? */
    static boolean sameGame(String host, String platform, String container, int romId,
                            String theirHost, String theirPlatform, String theirContainer, int theirRom) {
        if (host == null || host.isEmpty() || !host.equalsIgnoreCase(theirHost)) return false;
        if (platform == null || !platform.equals(theirPlatform)) return false;
        if (romId > 0 && theirRom > 0 && romId != theirRom) return false;
        // the container when both know it (a join from a party message or the list names it; RomM's own Join may not)
        return container == null || container.isEmpty() || theirContainer == null || theirContainer.isEmpty() || container.equals(theirContainer);
    }
}
