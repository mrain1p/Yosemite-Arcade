package com.yosemite.arcade;

/**
 * SettingsPlayers' "Change seat" dialog lists the seats as they were when it opened, while the page rebuilds under it
 * (a controller or a phone comes or goes). A pick moves someone only when the mover and the picked seat are still what
 * the dialog listed. Review 2026-12-08 (ST-C13): a seat listed "free" that a controller took meanwhile was given away
 * and that controller bumped, and the toast named the wrong mover.
 */
public final class AMovedSeatIsStillTheOneTheDialogListed {

    private static Object seat(String descriptor, String name, boolean phone) throws Exception {
        Class<?> c = Class.forName("com.yosemite.arcade.SettingsPlayers$Seat");
        java.lang.reflect.Constructor<?> k = c.getDeclaredConstructor();
        k.setAccessible(true);
        Object s = k.newInstance();
        set(s, "descriptor", descriptor);
        set(s, "name", name);
        set(s, "phone", phone);
        return s;
    }

    private static void set(Object o, String field, Object v) throws Exception {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(o, v);
    }

    private static Object seats(Object... in) throws Exception {
        Object a = java.lang.reflect.Array.newInstance(Class.forName("com.yosemite.arcade.SettingsPlayers$Seat"), 4);
        for (int i = 0; i < in.length; i++) java.lang.reflect.Array.set(a, i, in[i]);
        return a;
    }

    private static boolean still(Object listed, Object now, int from, int to) {
        return (Boolean) T.priv(SettingsPlayers.class, "stillAsListed", listed, now, from, to);
    }

    public static void testNothingChangedMoves() throws Exception {
        Object pad = seat("pad-1", "8BitDo", false);
        T.yes(still(seats(pad, null), seats(seat("pad-1", "8BitDo", false), null), 0, 1), "to a seat still free");
        T.yes(still(seats(pad, seat("phone:1", "Sam", true)), seats(pad, seat("phone:1", "Sam", true)), 0, 1), "to the same phone");
    }

    public static void testASeatTakenMeanwhileIsLeftAlone() throws Exception {
        Object pad = seat("pad-1", "8BitDo", false);
        T.no(still(seats(pad, null), seats(pad, seat("pad-2", "Xbox", false)), 0, 1), "listed free, now a controller's");
    }

    public static void testASeatThatChangedHandsIsLeftAlone() throws Exception {
        Object pad = seat("pad-1", "8BitDo", false);
        T.no(still(seats(pad, seat("pad-2", "Xbox", false)), seats(pad, seat("pad-3", "Pro", false)), 0, 1), "another controller");
        T.no(still(seats(pad, seat("phone:1", "Sam", true)), seats(pad, seat("phone:1", "Alex", true)), 0, 1), "another phone in it");
    }

    public static void testAMoverThatLeftMovesNobody() throws Exception {
        T.no(still(seats(seat("pad-1", "8BitDo", false), null), seats(null, null), 0, 1), "its controller switched off");
        T.no(still(seats(seat("phone:0", "Sam", true), null), seats(seat("pad-9", "Xbox", false), null), 0, 1), "a controller took the phone's seat");
    }
}
