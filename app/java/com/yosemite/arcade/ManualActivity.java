package com.yosemite.arcade;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * A game's manual (RomM keeps it as a PDF): fetched once into the app's cache and shown a page at a
 * time with Android's own PDF renderer. Left / right (or LB / RB) turn pages, Back closes.
 */
public class ManualActivity extends TvActivity {

    static final String EXTRA_URL = "url", EXTRA_TITLE = "title";

    private LibraryUi ui;
    private ImageView page;
    private TextView status;
    private PdfRenderer pdf;
    private ParcelFileDescriptor fd;
    private int at;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new LibraryUi(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        page = new ImageView(this);
        page.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        status = ui.text("Loading the manual…", 20, Color.WHITE, false);
        status.setBackground(ui.round(0xCC0B0612, 22));
        status.setPadding(ui.px(22), ui.px(10), ui.px(22), ui.px(10));
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        sl.bottomMargin = ui.px(28);
        root.addView(status, sl);
        setContentView(root);
        final String url = getIntent().getStringExtra(EXTRA_URL);
        Library.WORK.execute(() -> {
            File f = fetch(url);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (f == null) { status.setText("Couldn't get the manual from your server"); return; }
                try {
                    fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
                    pdf = new PdfRenderer(fd);
                    show(0);
                } catch (Exception e) {
                    status.setText("This manual can't be shown on the TV");
                }
            });
        });
    }

    private File fetch(String url) {
        File out = new File(getCacheDir(), "manual-" + Integer.toHexString(url.hashCode()) + ".pdf");
        if (out.isFile() && out.length() > 0) return out;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(30000);
            String ck = android.webkit.CookieManager.getInstance().getCookie(url);
            if (ck != null && !ck.isEmpty()) c.setRequestProperty("Cookie", ck);
            if (c.getResponseCode() != 200) return null;
            File tmp = new File(getCacheDir(), out.getName() + ".part");
            try (InputStream in = c.getInputStream(); FileOutputStream o = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            }
            return tmp.renameTo(out) ? out : null;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void show(int i) {
        if (pdf == null) return;
        at = Math.max(0, Math.min(i, pdf.getPageCount() - 1));
        try (PdfRenderer.Page p = pdf.openPage(at)) {
            int h = getResources().getDisplayMetrics().heightPixels;
            int w = Math.round(h * p.getWidth() / (float) p.getHeight());
            Bitmap bm = Bitmap.createBitmap(Math.max(1, w), h, Bitmap.Config.ARGB_8888);
            bm.eraseColor(Color.WHITE);
            p.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            page.setImageBitmap(bm);
        }
        status.setText(getIntent().getStringExtra(EXTRA_TITLE) + " manual  ·  page " + (at + 1) + " of " + pdf.getPageCount()
                + "  ·  ◀ ▶ to turn");
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && pdf != null) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_BUTTON_R1 || k == KeyEvent.KEYCODE_DPAD_DOWN) { show(at + 1); return true; }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_BUTTON_L1 || k == KeyEvent.KEYCODE_DPAD_UP) { show(at - 1); return true; }
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    protected void onDestroy() {
        try { if (pdf != null) pdf.close(); } catch (Exception ignored) { }
        try { if (fd != null) fd.close(); } catch (Exception ignored) { }
        super.onDestroy();
    }
}
