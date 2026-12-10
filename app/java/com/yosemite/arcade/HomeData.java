package com.yosemite.arcade;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

/**
 * Decoding a RomM picture through the picture cache (the library and the stream player share it). Which consoles RomM
 * plays in the browser is Consoles.inBrowser.
 */
final class HomeData {

    private HomeData() { }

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
        ImageCache pics = ImageCache.shared(c);
        ImageCache.Hit hit = pics.get(url, path, q);
        if (hit == null && pics.off()) { // nothing kept on the TV: straight from the server
            hit = pics.direct(url);
            return hit == null ? null : decode(hit, w, h);
        }
        Bitmap bm = hit == null ? null : decode(hit, w, h);
        if (hit != null && bm == null) {
            // a stored copy that isn't a picture (cut short by a power loss, say) would stay blank for good,
            // since versioned pictures are never asked for again: throw it away and fetch it once more
            pics.forget(path, q);
            hit = pics.get(url, path, q);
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
