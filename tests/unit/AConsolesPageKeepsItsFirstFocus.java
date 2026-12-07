package com.yosemite.arcade;

/**
 * A console's page decides its first focus once, when it is built: Resume when the opener knew your last game there,
 * else All games. 0.27.19 on a Fire TV: the page opened on All games and the focus moved by itself to Resume half a
 * second later, when the page's played games came in.
 */
public final class AConsolesPageKeepsItsFirstFocus {

    private static String method(String src, String head) {
        int at = src.indexOf(head);
        T.yes(at > 0, head + " found");
        return src.substring(at, src.indexOf("\n    }\n", at));
    }

    private static String read(String name) throws Exception {
        java.io.File f = new java.io.File(T.repo(), "app/java/com/yosemite/arcade/" + name);
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).replace("\r", "");
    }

    public static void testResumeArrivingLateNeverTakesTheFocus() throws Exception {
        String page = read("GamesActivity.java");
        T.no(method(page, "private void setResume(").contains("requestFocus"), "Resume doesn't pull the focus to itself");
    }

    public static void testTheFirstFocusIsDecidedWhenThePageIsBuilt() throws Exception {
        String build = method(read("GamesActivity.java"), "private void buildConsole(");
        int resume = build.indexOf("setResume(g)"), focus = build.indexOf("(resumeBtn != null ? resumeBtn : allBtn).requestFocus()");
        T.yes(resume > 0 && focus > resume, "Resume from what the opener knew, then the one first focus");
    }

    public static void testTheLibraryTellsThePageYourLastGameThere() throws Exception {
        T.yes(method(read("LibraryActivity.java"), "private void openConsole(").contains("lastOn(c.slug)"),
                "Home and the Consoles tab pass the game you played last on that console");
    }
}
