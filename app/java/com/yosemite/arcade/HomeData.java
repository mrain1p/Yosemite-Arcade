package com.yosemite.arcade;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Two small things the library and the stream player share: which consoles RomM plays in the browser,
 * and decoding a RomM picture through the picture cache. (It used to load the old settings dashboard.)
 */
final class HomeData {

    private HomeData() { }

    /**
     * Systems RomM 5.4.1 plays in the browser (EmulatorJS; frontend/src/utils _EJS_CORES_MAP).
     * Not served by its API. Left out: PSP and DOS, whose cores need multi-threading (https + a
     * proxy header), which a TV usually doesn't have.
     */
    static final Set<String> EJS = new HashSet<>(Arrays.asList(
            "3do", "acpc", "amiga", "amiga-cd32", "arcade", "neogeoaes", "neogeomvs", "atari2600", "atari-2600-plus",
            "atari5200", "atari7800", "c-plus-4", "c64", "cpet", "commodore-64c", "c128", "commmodore-128",
            "colecovision", "doom", "jaguar", "lynx", "atari-lynx-mkii", "neo-geo-pocket", "neo-geo-pocket-color",
            "nes", "famicom", "fds", "game-televisison", "new-style-nes", "n64", "ique-player", "nds",
            "nintendo-ds-lite", "nintendo-dsi", "nintendo-dsi-xl", "gb", "game-boy-pocket", "game-boy-light", "gba",
            "game-boy-adavance-sp", "game-boy-micro", "gbc", "pc-fx", "psx", "philips-cd-i", "segacd", "sega32",
            "gamegear", "sms", "sega-mark-iii", "sega-game-box-9", "sega-master-system-ii",
            "master-system-super-compact", "master-system-girl", "genesis", "sega-mega-drive-2-slash-genesis",
            "sega-mega-jet", "mega-pc", "tera-drive", "sega-nomad", "saturn", "snes", "sfam",
            "super-nintendo-original-european-version", "super-famicom-shvc-001", "super-famicom-jr-model-shvc-101",
            "new-style-super-nes-model-sns-101", "tg16", "turbografx-cd", "supergrafx", "vic-20", "virtualboy",
            "wonderswan", "swancrystal", "wonderswan-color", "zxs"));

    /**
     * A RomM picture (a cover path from the API, or a screenshot's download path) through the picture
     * cache, decoded for about w x h. Null when there's none or it can't be fetched. Not on the main thread.
     */
    static Bitmap image(Context c, String base, String apiPath, int w, int h) {
        if (apiPath == null || apiPath.isEmpty() || "null".equals(apiPath)) return null;
        String path = apiPath.startsWith("/api/") || apiPath.startsWith("/assets/") ? apiPath
                : ImageCache.RESOURCES + apiPath.replaceFirst("^/?(assets/romm/resources/)?", "");
        String q = null;
        int qi = path.indexOf('?');
        if (qi >= 0) { q = path.substring(qi + 1); path = path.substring(0, qi); }
        String url = base + path + (q == null ? "" : "?" + q);
        ImageCache.Hit hit = ImageCache.shared(c).get(url, path, q);
        if (hit == null && ImageCache.shared(c).off()) { // nothing kept on the TV: straight from the server
            hit = ImageCache.shared(c).direct(url);
            return hit == null ? null : decode(hit, w, h);
        }
        Bitmap bm = hit == null ? null : decode(hit, w, h);
        if (hit != null && bm == null) {
            // a stored copy that isn't a picture (cut short by a power loss, say) would stay blank for good,
            // since versioned pictures are never asked for again: throw it away and fetch it once more
            ImageCache.shared(c).forget(path, q);
            hit = ImageCache.shared(c).get(url, path, q);
            bm = hit == null ? null : decode(hit, w, h);
            android.util.Log.w("ArcadeTV", "picture: stored copy unreadable, fetched again (" + (bm != null ? "ok" : "still unreadable") + ") " + path);
        }
        return bm;
    }

    private static Bitmap decode(ImageCache.Hit hit, int w, int h) {
        try (java.io.InputStream in = hit.body) {
            byte[] bytes = readAll(in);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
        } catch (Exception | OutOfMemoryError e) {
            Library.trimMemory(); // out of memory for one picture: free the others rather than crash
            return null;
        }
    }

    private static byte[] readAll(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[32768];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
