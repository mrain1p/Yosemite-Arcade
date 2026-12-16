package com.yosemite.arcade;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;
import android.os.Bundle;
import android.view.Display;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "This TV" (board "ThisTv"): what decides how smooth RomM and its games run here, in plain words, with advice.
 * Works the same on Google TV / Android TV and Fire TV (Fire OS). Advice first, then six cards: Device, Processor,
 * Screen, Web view (version, graphics chip or software, hardware H.264), Speed (animation and a short script test)
 * and Network; then the Yosemite Arcade settings that cost speed. One photo of this page tells why a TV is slow.
 */
public class DeviceCheckActivity extends TvActivity {

    private Store store;
    private ToolsUi t;
    private FrameLayout content;
    private ToolsUi.Advice adviceCard;
    private ToolsUi.Fact device, cpu, screen, web, speed, network;
    private TextView details;
    private final List<String> advice = new ArrayList<>();
    private String webDetail = "";
    private int webMajor;

    /** Turns with the phone: upright the cards stack one per line. */
    @Override
    public boolean turns() { return true; }

    /** The phone turned: the same cards re-arranged; nothing is measured again. */
    @Override
    protected void onResize(int form, boolean newForm) {
        if (newForm) t.arrange();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        t = new ToolsUi(this);
        content = t.frame("Back", "Updates & about");
        // nothing here takes focus: the page itself scrolls with the D-pad when the advice runs long
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        sv.setFocusable(true);
        // no grey focus wash over the whole page (Android 8+ draws one on a focused view without a focus look)
        if (Build.VERSION.SDK_INT >= 26) sv.setDefaultFocusHighlightEnabled(false);
        sv.setOverScrollMode(ScrollView.OVER_SCROLL_NEVER);
        content.addView(sv, ToolsUi.fill());
        LinearLayout col = t.column(80);
        col.setPadding(col.getPaddingLeft(), col.getPaddingTop(), col.getPaddingRight(), t.px(40));
        sv.addView(col, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(t.header("Updates & about", Device.hereCap(this), Device.tv(this)
                ? "What Yosemite Arcade knows about the TV it runs on, and what costs speed."
                : "What Yosemite Arcade knows about " + Device.here(this) + ", and what costs speed.", 10));

        adviceCard = t.advice("Advice for " + Device.here(this));
        col.addView(adviceCard.view, ToolsUi.top(t.px(32)));

        device = t.fact(Icons.I.TV, "Device");
        cpu = t.fact(Icons.I.PAD, "Processor");
        screen = t.fact(Icons.I.PICTURE, "Screen");
        web = t.fact(Icons.I.WEB, "Web view");
        speed = t.fact(Icons.I.SPARKLE, "Speed");
        final ConnectionTestActivity.Net net = ConnectionTestActivity.network(this);
        network = t.fact(net.wifi || !"Ethernet".equals(net.label) ? Icons.I.WIFI : ToolsUi.ETHERNET, "Network");
        col.addView(t.row3(device, cpu, screen), ToolsUi.top(t.px(22)));
        col.addView(t.row3(web, speed, network), ToolsUi.top(t.px(18)));

        details = t.ui.text("", 17, Look.DIM, 400);
        Look.lineHeight(details, 1.5f);
        col.addView(details, ToolsUi.top(t.px(22)));

        t.set(device, deviceName(), Build.DEVICE + " · " + systemName(), ToolsUi.PLAIN);
        fillCpu();
        fillScreen();
        fillWebVersion();
        t.set(speed, "…", "Testing animation and script speed", ToolsUi.PLAIN);
        fillNetwork(net);
        settingsAdvice();
        showDetails();
        showAdvice();
        sv.requestFocus();
        runWebTest();
    }

    // ---- device facts ------------------------------------------------------------------------

    static boolean isFireTv(Context c) {
        return "Amazon".equalsIgnoreCase(Build.MANUFACTURER)
                || c.getPackageManager().hasSystemFeature("amazon.hardware.fire_tv");
    }

    private String deviceName() {
        String m = Build.MODEL == null ? "" : Build.MODEL.trim(), maker = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        String name = m.toLowerCase(Locale.US).startsWith(maker.toLowerCase(Locale.US)) ? m : maker + " " + m;
        return name.trim() + (isFireTv(this) ? " (Fire TV)" : "");
    }

    private String systemName() {
        String android = "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")";
        if (!isFireTv(this)) return android;
        String fire = Build.VERSION.SDK_INT >= 30 ? "Fire OS 8" : Build.VERSION.SDK_INT >= 28 ? "Fire OS 7"
                : Build.VERSION.SDK_INT >= 25 ? "Fire OS 6" : "Fire OS 5";
        return fire + " · " + android;
    }

    private void fillCpu() {
        boolean is64 = Build.SUPPORTED_64_BIT_ABIS.length > 0;
        int cores = Runtime.getRuntime().availableProcessors();
        long maxKhz = 0;
        for (int i = 0; i < cores; i++) maxKhz = Math.max(maxKhz, readLong("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq"));
        String hw = Build.VERSION.SDK_INT >= 31 && !Build.SOC_MODEL.equals(Build.UNKNOWN) ? Build.SOC_MODEL + " · " : "";
        if (!is64) advice.add(only32Bit(this));
        if (cores <= 4 && maxKhz > 0 && maxKhz < 1_600_000) advice.add("The processor is on the slow side for in-browser "
                + "games: streaming them from the server will be smoother.");
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        double totalGb = mi.totalMem / 1073741824.0, freeGb = mi.availMem / 1073741824.0;
        if (totalGb < 1.6 || am.isLowRamDevice()) advice.add(Device.hereCap(this) + " has little memory: close other apps, keep the "
                + "picture cache small (Settings › Updates & about), and prefer streaming games.");
        String sub = hw + cores + " cores" + (maxKhz > 0 ? " up to " + String.format(Locale.US, "%.1f GHz", maxKhz / 1e6) : "")
                + " · " + String.format(Locale.US, "%.0f GB RAM, %.1f GB free", Math.ceil(totalGb), freeGb)
                + (am.isLowRamDevice() ? " · low-memory device" : "");
        t.set(cpu, is64 ? "64-bit" : "32-bit", sub, ToolsUi.PLAIN);
    }

    /** A device that runs 32-bit apps only, in the player's words (the advice here, first run's Check). */
    static String only32Bit(Context c) {
        return Device.hereCap(c) + " runs 32-bit apps only: in-browser games have less memory to work with, and the bigger "
                + "consoles can't run in its browser. Yosemite Arcade streams those from your server instead.";
    }

    /**
     * The screen in a few words: the widest picture it takes and its refresh rate now ("4K · 60 Hz"). The Screen card
     * here and first run's Check. Main thread, one call to the display service.
     */
    static String screenLine(Activity a) {
        Display d = a.getWindowManager().getDefaultDisplay();
        android.util.DisplayMetrics m = new android.util.DisplayMetrics();
        d.getRealMetrics(m);
        int[] most = widestMode(d);
        int widest = most[0], tallest = most[1];
        String kind = widest >= 3840 ? "4K" : widest >= 2560 ? "1440p" : widest >= 1920 ? "1080p" : widest >= 1280 ? "720p"
                : widest > 0 ? widest + " × " + tallest : m.widthPixels + " × " + m.heightPixels;
        return kind + " · " + Math.round(d.getRefreshRate()) + " Hz";
    }

    /** The widest mode the display takes: {width, height} (0, 0 when it lists none). */
    private static int[] widestMode(Display d) {
        int widest = 0, tallest = 0;
        for (Display.Mode mode : d.getSupportedModes()) {
            if (mode.getPhysicalWidth() > widest) { widest = mode.getPhysicalWidth(); tallest = mode.getPhysicalHeight(); }
        }
        return new int[]{widest, tallest};
    }

    private void fillScreen() {
        Display d = getWindowManager().getDefaultDisplay();
        android.util.DisplayMetrics m = new android.util.DisplayMetrics();
        d.getRealMetrics(m);
        int widest = widestMode(d)[0];
        String value = screenLine(this);
        String sub;
        boolean tv = Device.tv(this); // the 1080p picture setting is a TV's (Ui.applyDisplayMode, Settings)
        if (tv && widest > 1920 && store.hd1080()) sub = "Yosemite Arcade shows 1080p for quicker menus";
        else if (tv && widest > 1920) sub = "Showing " + m.widthPixels + " × " + m.heightPixels + " · 1080p picture is off";
        else sub = "Showing " + m.widthPixels + " × " + m.heightPixels;
        t.set(screen, value, sub, ToolsUi.PLAIN);
    }

    private void fillWebVersion() {
        PackageInfo p = androidx.webkit.WebViewCompat.getCurrentWebViewPackage(this);
        if (p == null) {
            t.set(web, "Unknown", "No system web view found", ToolsUi.BAD);
            return;
        }
        String v = p.versionName == null ? "?" : p.versionName;
        try { webMajor = Integer.parseInt(v.split("\\.")[0]); } catch (Exception ignored) { }
        if (webMajor > 0 && webMajor < 120) {
            advice.add(isFireTv(this)
                    ? "The web view is old (" + webMajor + "). Fire TV updates it with the system: Settings › My Fire TV › "
                    + "About › Check for updates."
                    : "The web view is old (" + webMajor + "). Update \"Android System WebView\" in the Play Store"
                    + (Device.tv(this) ? " on the TV." : "."));
        }
        webDetail = "Web view " + v + " (" + p.packageName + ")";
        webLabel = webMajor > 0 ? "Chrome " + webMajor : v;
        webTone = webMajor > 0 && webMajor < 120 ? ToolsUi.WARN : ToolsUi.PLAIN;
        showWeb();
        // the decoder list takes a moment on TVs: looked up off the main thread, the card fills in when it's known
        if (h264 == null) Work.NET.execute(() -> {
            hardwareH264();
            runOnUiThread(() -> { if (alive()) showWeb(); });
        });
    }

    private String webLabel, gfx;
    private int webTone = ToolsUi.PLAIN;

    /** The Web view card: version, then hardware H.264 (once known) and the graphics (once the test ran). */
    private void showWeb() {
        if (webLabel == null) return;
        t.set(web, webLabel, (Boolean.TRUE.equals(h264) ? "Hardware H.264 · " : "") + (gfx == null ? "testing graphics…" : gfx), webTone);
    }

    /** A hardware H.264 decoder (streams need it for a smooth picture). Looked up once per app run. */
    private static volatile Boolean h264;

    private static synchronized boolean hardwareH264() {
        if (h264 == null) h264 = findHardwareH264();
        return h264;
    }

    private static boolean findHardwareH264() {
        try {
            for (MediaCodecInfo ci : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (ci.isEncoder()) continue;
                boolean avc = false;
                for (String type : ci.getSupportedTypes()) if ("video/avc".equalsIgnoreCase(type)) avc = true;
                if (!avc) continue;
                if (Build.VERSION.SDK_INT >= 29) { if (ci.isHardwareAccelerated()) return true; continue; }
                String n = ci.getName().toLowerCase(Locale.US);
                if (!n.startsWith("omx.google.") && !n.startsWith("c2.android.")) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }

    /** The network card: how the TV is connected and the delay to the server (a few quick requests). */
    private void fillNetwork(final ConnectionTestActivity.Net net) {
        t.set(network, net.label, net.detail, net.tone == ToolsUi.PLAIN ? ToolsUi.PLAIN : net.tone);
        final Store.Server s = store.active();
        if (s == null) return;
        t.set(network, net.label, "Measuring the delay to your server…", net.tone);
        Work.NET.execute(() -> {
            String base = Library.base(s);
            final double ms = ConnectionTestActivity.quickDelay(base);
            runOnUiThread(() -> {
                if (!alive()) return;
                int tone = net.tone;
                String sub;
                if (ms < 0) sub = net.detail + " · your server didn't answer";
                else {
                    sub = Math.round(ms) + " ms to your server · " + net.detail;
                    if (tone == ToolsUi.PLAIN && ms < 30) tone = ToolsUi.GOOD;
                    if (ms > 80 && tone != ToolsUi.BAD) tone = ToolsUi.WARN;
                }
                t.set(network, net.label, sub, tone);
            });
        });
    }

    private static long readLong(String path) {
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(path))) {
            return Long.parseLong(r.readLine().trim());
        } catch (Exception e) {
            return 0;
        }
    }

    // ---- Yosemite Arcade settings that cost speed ---------------------------------------------------------

    private String pageSize() {
        return Store.layoutNames(this)[Store.indexOf(Store.LAYOUTS, store.layoutWidth(), 2)];
    }

    private void settingsAdvice() {
        if (store.debug()) advice.add("Turn Debug mode off (Settings › Updates & about): it records every press and page change.");
        if (!store.perf()) advice.add("Turn on Lighter effects (Settings › RomM website): RomM's blurs and animations are heavy"
                + (Device.tv(this) ? " on TVs." : "."));
    }

    private String multiThreading = "";

    private void showDetails() {
        StringBuilder sb = new StringBuilder("Yosemite Arcade settings that cost speed:  Debug mode ")
                .append(store.debug() ? "On (records every press)" : "Off")
                .append("  ·  Lighter effects ").append(store.perf() ? "On" : "Off (blurs and animations on)")
                .append("  ·  Page size ").append(pageSize()).append(store.layoutWidth() >= 1600 ? " (Large draws fewer pixels)" : "");
        if (!webDetail.isEmpty()) sb.append('\n').append(webDetail);
        if (!multiThreading.isEmpty()) sb.append('\n').append(multiThreading);
        details.setText(sb.toString());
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
        final WebView w;
        try { // no system web view (turned off, or being updated): the card says so, the screen stays
            if (androidx.webkit.WebViewCompat.getCurrentWebViewPackage(this) == null) throw new IllegalStateException("no web view");
            w = new WebView(this);
        } catch (Throwable e) {
            t.set(speed, "Unknown", "No system web view to test", ToolsUi.PLAIN);
            return;
        }
        w.getSettings().setJavaScriptEnabled(true);
        w.getSettings().setAllowFileAccess(false);
        w.getSettings().setAllowContentAccess(false);
        w.setFocusable(false);
        // on screen (1 px) so the page draws and animates like RomM does
        content.addView(w, new FrameLayout.LayoutParams(1, 1));
        w.setWebViewClient(new WebViewClient() {
            // the test page's process ended under it: without an answer Android closes the whole app
            @Override public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail d) {
                view.post(() -> {
                    if (view.getParent() != null) ((ViewGroup) view.getParent()).removeView(view);
                    try { view.destroy(); } catch (Exception ignored) { }
                    if (Ui.alive(DeviceCheckActivity.this)) t.set(speed, "Unknown", "The test didn't finish", ToolsUi.PLAIN);
                });
                return true;
            }
        });
        w.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override public void onReceivedTitle(WebView view, String title) {
                if (title == null || !title.startsWith("{")) return;
                showWebResult(title);
                view.post(() -> { if (view.getParent() != null) ((ViewGroup) view.getParent()).removeView(view); view.destroy(); });
            }
        });
        w.loadDataWithBaseURL("https://arcade.invalid/", TEST, "text/html", "utf-8", null);
    }

    private void showWebResult(String json) {
        JSONObject o;
        try { o = new JSONObject(json); } catch (Exception e) {
            t.set(speed, "Unknown", "The test didn't finish", ToolsUi.PLAIN);
            return;
        }
        String renderer = o.optString("renderer", "");
        String r = renderer.toLowerCase(Locale.US);
        boolean webgl = o.optBoolean("webgl");
        boolean software = !webgl || r.contains("swiftshader") || r.contains("llvmpipe") || r.contains("software");
        int fps = o.optInt("fps"), loop = o.optInt("loopMs");

        gfx = !webgl ? "no WebGL (3D off)" : software ? "WebGL in software" : (o.optBoolean("webgl2") ? "WebGL 2 on" : "WebGL on");
        webTone = !webgl ? ToolsUi.BAD : software || (webMajor > 0 && webMajor < 120) ? ToolsUi.WARN : ToolsUi.GOOD;
        if (webLabel == null) webLabel = web.value.getText().toString();
        showWeb();
        webDetail = webDetail + (renderer.isEmpty() ? "" : "  ·  drawing on " + (software ? "software (" + renderer + ")" : "the graphics chip (" + renderer + ")"));
        multiThreading = "Multi-threading for heavy in-browser cores (PSP, DOS, 3DS):  "
                + (o.optBoolean("sab") ? "available" : "not here (needs an https address)");

        String pace = loop <= 60 ? "fast" : loop <= 150 ? "average" : "slow";
        t.set(speed, fps + " fps menus", "Page script test " + loop + " ms (" + pace + ")",
                fps >= 55 && loop <= 150 ? ToolsUi.GOOD : fps > 0 && fps < 45 || loop > 150 ? ToolsUi.WARN : ToolsUi.PLAIN);

        if (!webgl) advice.add(0, "The web view has no 3D graphics (WebGL), so RomM hides Play for in-browser games and "
                + "everything draws slowly. " + webViewUpdateHint());
        else if (software) advice.add(0, "The web view draws in software, not on the graphics chip: menus and in-browser "
                + "games will be sluggish. " + webViewUpdateHint() + " If that doesn't help, " + Device.here(this) + "'s graphics driver is "
                + "blocked by the web view: stream games from the server instead.");
        if (fps > 0 && fps < 45) advice.add("The web view only manages " + fps + " frames per second here: set Page size to "
                + "Large (Settings › RomM website) and keep Lighter effects on.");
        if (loop > 150) advice.add("The processor is slow for in-browser games: stream games from the server for smooth play.");
        showDetails();
        showAdvice();
    }

    private String webViewUpdateHint() {
        return isFireTv(this)
                ? "On Fire TV the web view updates with the system: Settings › My Fire TV › About › Check for updates."
                : "Update \"Android System WebView\" (and \"Google Chrome\" if it's installed) in the Play Store"
                + (Device.tv(this) ? " on the TV." : ".");
    }

    private void showAdvice() {
        if (advice.isEmpty()) {
            t.tone(adviceCard, ToolsUi.GOOD);
            adviceCard.body.setText("Nothing stands out on " + Device.here(this) + ". Everything that plays here should run fine.");
            return;
        }
        t.tone(adviceCard, ToolsUi.WARN);
        StringBuilder sb = new StringBuilder();
        for (String x : advice) sb.append(sb.length() > 0 ? "\n" : "").append(x);
        adviceCard.body.setText(sb.toString());
    }
}
