package com.yosemite.arcade;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Bundle;
import android.view.Display;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * "This TV": what decides how smooth RomM and its games run here, in plain words, with advice.
 * Works the same on Google TV / Android TV and Fire TV (Fire OS): the device, its processor and
 * memory, the screen, the system web view RomM runs in (version, and whether its graphics run on
 * the graphics chip or in software), a short speed test, and the app settings that cost speed.
 * One screenshot of this page is enough to tell why a TV is slow.
 */
public class DeviceCheckActivity extends TvActivity {

    private Store store;
    private LinearLayout col;
    private TextView webSection;
    private final List<String> advice = new ArrayList<>();
    private LinearLayout adviceBox;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        col = Ui.page(this);
        col.addView(Ui.title(this, "This TV"));
        col.addView(Ui.text(this, "What decides how smooth RomM and games run on this TV. A photo of this page "
                + "is all it takes to tell why a TV feels slow.", 16, Ui.MUTED));

        col.addView(Ui.heading(this, "Device"));
        col.addView(row("Model", Build.MANUFACTURER + " " + Build.MODEL + (isFireTv(this) ? "  (Fire TV)" : "")));
        col.addView(row("System", systemName()));
        col.addView(row("Processor", cpu()));
        col.addView(row("Memory", memory()));
        col.addView(row("Screen", screen()));

        col.addView(Ui.heading(this, "Web view (where RomM runs)"));
        col.addView(row("Version", webViewVersion()));
        webSection = Ui.text(this, "Testing graphics and speed…", 16, Ui.MUTED);
        col.addView(webSection);

        col.addView(Ui.heading(this, "Arcade TV settings that cost speed"));
        col.addView(row("Debug mode", store.debug() ? "On  (records every press: turn off when not needed)" : "Off"));
        col.addView(row("Performance mode", store.perf() ? "On" : "Off  (turn on: removes RomM's blur effects)"));
        col.addView(row("TV layout", Store.LAYOUT_NAMES[Store.indexOf(Store.LAYOUTS, store.layoutWidth(), 2)]
                + (store.layoutWidth() >= 1600 ? "  (Large draws fewer pixels)" : "")));
        if (store.debug()) advice.add("Turn Debug mode off (Updates & about): it records every press and page change.");
        if (!store.perf()) advice.add("Turn Performance mode on (Display): RomM's blurs and animations are heavy on TVs.");

        col.addView(Ui.heading(this, "What would help"));
        adviceBox = new LinearLayout(this);
        adviceBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(adviceBox);
        showAdvice();

        TextView back = Ui.button(this, "Back", v -> finish());
        col.addView(back);
        back.requestFocus();
        runWebTest();
    }

    // ---- device facts ------------------------------------------------------------------------

    static boolean isFireTv(Context c) {
        return "Amazon".equalsIgnoreCase(Build.MANUFACTURER)
                || c.getPackageManager().hasSystemFeature("amazon.hardware.fire_tv");
    }

    private String systemName() {
        String android = "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")";
        if (!isFireTv(this)) return android;
        String fire = Build.VERSION.SDK_INT >= 30 ? "Fire OS 8" : Build.VERSION.SDK_INT >= 28 ? "Fire OS 7"
                : Build.VERSION.SDK_INT >= 25 ? "Fire OS 6" : "Fire OS 5";
        return fire + " · " + android;
    }

    private String cpu() {
        boolean is64 = Build.SUPPORTED_64_BIT_ABIS.length > 0;
        int cores = Runtime.getRuntime().availableProcessors();
        long maxKhz = 0;
        for (int i = 0; i < cores; i++) maxKhz = Math.max(maxKhz, readLong("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq"));
        String hw = Build.VERSION.SDK_INT >= 31 && !Build.SOC_MODEL.equals(Build.UNKNOWN) ? Build.SOC_MODEL + " · " : "";
        if (!is64) advice.add("This TV runs 32-bit apps only: in-browser games have less memory to work with. "
                + "Streaming games from the server is the smoother choice here.");
        if (cores <= 4 && maxKhz > 0 && maxKhz < 1_600_000) advice.add("The processor is on the slow side for in-browser "
                + "games: streaming them from the server will be smoother.");
        return hw + cores + " cores" + (maxKhz > 0 ? " up to " + String.format(java.util.Locale.US, "%.1f GHz", maxKhz / 1e6) : "")
                + " · " + (is64 ? "64-bit" : "32-bit only");
    }

    private String memory() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        double totalGb = mi.totalMem / 1073741824.0, freeGb = mi.availMem / 1073741824.0;
        if (totalGb < 1.6 || am.isLowRamDevice()) advice.add("This TV has little memory: close other apps, keep the "
                + "picture cache small (Display), and prefer streaming games.");
        return String.format(java.util.Locale.US, "%.1f GB, %.1f GB free", totalGb, freeGb)
                + (am.isLowRamDevice() ? " · low-memory device" : "");
    }

    private String screen() {
        Display d = getWindowManager().getDefaultDisplay();
        android.util.DisplayMetrics m = new android.util.DisplayMetrics();
        d.getRealMetrics(m);
        return m.widthPixels + " × " + m.heightPixels + " · " + Math.round(d.getRefreshRate()) + " Hz";
    }

    private String webViewVersion() {
        PackageInfo p = androidx.webkit.WebViewCompat.getCurrentWebViewPackage(this);
        if (p == null) return "Unknown";
        String v = p.versionName == null ? "?" : p.versionName;
        int major = 0;
        try { major = Integer.parseInt(v.split("\\.")[0]); } catch (Exception ignored) { }
        if (major > 0 && major < 120) {
            advice.add(isFireTv(this)
                    ? "The web view is old (" + major + "). Fire TV updates it with the system: Settings › My Fire TV › "
                    + "About › Check for updates."
                    : "The web view is old (" + major + "). Update \"Android System WebView\" in the Play Store on the TV.");
        }
        return v + "  (" + p.packageName + ")";
    }

    private static long readLong(String path) {
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(path))) {
            return Long.parseLong(r.readLine().trim());
        } catch (Exception e) {
            return 0;
        }
    }

    // ---- the web view itself: graphics and speed ------------------------------------------------

    private static final String TEST = "<!doctype html><html><body><canvas id=c width=64 height=64></canvas><script>"
            + "function run(){var o={};"
            + "var c=document.getElementById('c'),gl=c.getContext('webgl')||c.getContext('experimental-webgl');"
            + "o.webgl=!!gl;o.webgl2=!!document.createElement('canvas').getContext('webgl2');"
            + "if(gl){var x=gl.getExtension('WEBGL_debug_renderer_info');"
            + "o.renderer=x?gl.getParameter(x.UNMASKED_RENDERER_WEBGL):gl.getParameter(gl.RENDERER);}"
            + "o.wasm=typeof WebAssembly==='object';o.sab=typeof SharedArrayBuffer==='function';"
            + "var t=performance.now(),s=0;for(var i=0;i<3e7;i++){s+=i%7;}o.loopMs=Math.round(performance.now()-t);"
            + "var f=0,t0=performance.now();function tick(){f++;if(performance.now()-t0<1000)requestAnimationFrame(tick);"
            + "else{o.fps=f;o.s=s;document.title=JSON.stringify(o);}}requestAnimationFrame(tick);}"
            + "setTimeout(run,300);</script></body></html>";

    private void runWebTest() {
        final WebView w = new WebView(this);
        w.getSettings().setJavaScriptEnabled(true);
        w.getSettings().setAllowFileAccess(false);
        w.getSettings().setAllowContentAccess(false);
        // on screen (1 px) so the page draws and animates like RomM does
        ((ViewGroup) col.getParent().getParent()).addView(w, new FrameLayout.LayoutParams(1, 1));
        w.setWebViewClient(new WebViewClient());
        w.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override public void onReceivedTitle(WebView view, String title) {
                if (title == null || !title.startsWith("{")) return;
                showWebResult(title);
                view.post(() -> { ((ViewGroup) view.getParent()).removeView(view); view.destroy(); });
            }
        });
        w.loadDataWithBaseURL("https://arcade.invalid/", TEST, "text/html", "utf-8", null);
    }

    private void showWebResult(String json) {
        JSONObject o;
        try { o = new JSONObject(json); } catch (Exception e) { webSection.setText("The test didn't finish."); return; }
        String renderer = o.optString("renderer", "");
        boolean software = !o.optBoolean("webgl") || renderer.toLowerCase(java.util.Locale.US).contains("swiftshader")
                || renderer.toLowerCase(java.util.Locale.US).contains("llvmpipe") || renderer.toLowerCase(java.util.Locale.US).contains("software");
        int fps = o.optInt("fps"), loop = o.optInt("loopMs");
        StringBuilder sb = new StringBuilder();
        sb.append("Graphics:  ").append(!o.optBoolean("webgl") ? "no WebGL (3D graphics are off)"
                : software ? "software (" + renderer + ")" : "graphics chip (" + renderer + ")").append('\n');
        sb.append("WebGL 2:  ").append(o.optBoolean("webgl2") ? "yes" : "no").append('\n');
        sb.append("Animation:  ").append(fps).append(" frames per second").append('\n');
        sb.append("Speed test:  ").append(loop).append(" ms  (")
                .append(loop <= 60 ? "fast" : loop <= 150 ? "average" : "slow").append(")").append('\n');
        sb.append("Multi-threading for heavy in-browser cores (PSP, DOS, 3DS):  ")
                .append(o.optBoolean("sab") ? "available" : "not here (needs an https address)");
        webSection.setText(sb.toString());
        webSection.setTextColor(Ui.TEXT);

        if (!o.optBoolean("webgl")) advice.add(0, "The web view has no 3D graphics (WebGL), so RomM hides Play for "
                + "in-browser games and everything draws slowly. " + webViewUpdateHint());
        else if (software) advice.add(0, "The web view draws in software, not on the graphics chip: menus and "
                + "in-browser games will be sluggish. " + webViewUpdateHint() + " If that doesn't help, this TV's "
                + "graphics driver is blocked by the web view: stream games from the server instead.");
        if (fps > 0 && fps < 45) advice.add("The web view only manages " + fps + " frames per second here: choose the "
                + "Large layout (Display) and keep Performance mode on.");
        if (loop > 150) advice.add("The processor is slow for in-browser games: stream games from the server for "
                + "smooth play.");
        showAdvice();
    }

    private String webViewUpdateHint() {
        return isFireTv(this)
                ? "On Fire TV the web view updates with the system: Settings › My Fire TV › About › Check for updates."
                : "Update \"Android System WebView\" (and \"Google Chrome\" if it's installed) in the Play Store on the TV.";
    }

    private void showAdvice() {
        adviceBox.removeAllViews();
        if (advice.isEmpty()) {
            adviceBox.addView(Ui.text(this, "Nothing stands out on this TV.", 16, Ui.OK));
            return;
        }
        for (String a : advice) {
            TextView t = Ui.text(this, "•  " + a, 16, Ui.TEXT);
            t.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
            adviceBox.addView(t);
        }
    }

    private TextView row(String label, String value) {
        TextView t = Ui.text(this, label + ":  " + value, 16, Ui.TEXT);
        t.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
        return t;
    }
}
