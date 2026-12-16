package com.yosemite.arcade;

/** Review L5: no minimum RomM version was checked anywhere. */
public final class ATooOldRomMIsRefusedPlainly {
    public static void testOldIsRefusedNewIsNot() {
        T.yes(Romm.tooOld("4.8.1") != null, "4.8 is too old");
        T.yes(Romm.tooOld("5.3.2").contains("5.4 or newer"), "5.3 says what it needs");
        T.eq(null, Romm.tooOld("5.4.1"), "5.4.1 is fine");
        T.eq(null, Romm.tooOld("5.5.0-beta.3"), "a 5.5 beta is fine");
        T.eq(null, Romm.tooOld("development"), "a development build is let through");
        T.eq(null, Romm.tooOld("0.0.0"), "no release number is let through");
        T.eq(null, Romm.tooOld(""), "none");
    }

    public static void testTheAddFormRefusesIt() {
        Romm.Probe p = new Romm.Probe();
        p.base = "http://x"; p.isRomm = true; p.version = "4.2.0";
        ServerForm.Result r = ServerForm.Result.of(p);
        T.no(r.ok(), "not saved");
        T.yes(r.error.contains("RomM 4.2"), "it says which RomM it found");
    }
}
