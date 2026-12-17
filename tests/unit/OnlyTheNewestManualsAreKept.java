package com.yosemite.arcade;

import java.io.File;

/** Review L19: manuals downloaded were never cleaned up. */
public final class OnlyTheNewestManualsAreKept {
    public static void testOldOnesGo() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("manuals").toFile();
        File keep = null;
        for (int i = 0; i < 12; i++) {
            File f = new File(dir, "manual-" + i + ".pdf");
            java.nio.file.Files.write(f.toPath(), new byte[]{1});
            f.setLastModified(1_000_000L + i * 1000L);
            if (i == 0) keep = f; // the oldest, but the one being read
        }
        java.nio.file.Files.write(new File(dir, "manual-x.pdf.part").toPath(), new byte[]{1});
        File other = new File(dir, "cover.jpg");
        java.nio.file.Files.write(other.toPath(), new byte[]{1});
        ManualActivity.trimKept(dir, keep, 8);
        int left = 0;
        for (File f : dir.listFiles()) if (f.getName().startsWith("manual-")) left++;
        T.eq(8, left, "eight manuals left");
        T.yes(keep.exists(), "the one being read stays");
        T.yes(new File(dir, "manual-11.pdf").exists(), "the newest stays");
        T.no(new File(dir, "manual-1.pdf").exists(), "an old one goes");
        T.no(new File(dir, "manual-x.pdf.part").exists(), "a leftover part goes");
        T.yes(other.exists(), "other files are not touched");
    }
}
