package com.yosemite.arcade;

/**
 * A console's page's hint bar names where Back really goes: the library tab it was opened from. 0.27.19: opened from
 * Home it said "Back: Consoles" while Back went to Home.
 */
public final class AConsolesPageSaysWhereBackGoes {

    private static String method(String file, String head) throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + file);
        String src = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
        int at = src.indexOf(head);
        T.yes(at > 0, head + " found");
        return src.substring(at, src.indexOf("\n    }\n", at));
    }

    public static void testTheLibraryNamesTheTabItOpenedFrom() throws Exception {
        String open = method("LibraryConsoles.java", "void openConsole(");
        T.yes(open.contains("tab == 1 ? LibraryActivity.TABS[1] : LibraryActivity.TABS[0]"), "Consoles from the Consoles tab, Home from Home");
        T.eq("Home", LibraryActivity.TABS[0], "the tab's own name");
        T.eq("Consoles", LibraryActivity.TABS[1], "the tab's own name");
    }

    public static void testThePageSaysThatName() throws Exception {
        String build = method("GamesActivity.java", "private void buildConsole(");
        T.no(build.contains("\"Back\", \"Consoles\""), "not always Consoles");
        T.yes(build.contains("getStringExtra(X_BACK)"), "the name it was given");
    }
}
