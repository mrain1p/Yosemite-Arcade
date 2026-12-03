package com.yosemite.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import java.io.FileOutputStream;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class Shots {
    static final String OUT = System.getProperty("shots.dir", "/tmp/shots");
    static final String SERVER = System.getProperty("romm.url", "http://romm.home:8080");
    static final String[] USERS = {"sam", "riley", "casey", "alex"};
    /** RomM web sign-in cookies for a user: {romm_session, romm_csrftoken}. */
    static org.json.JSONObject login(String user) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(SERVER + "/api/heartbeat").openConnection();
        String csrf = null;
        for (String h : c.getHeaderFields().getOrDefault("set-cookie", java.util.Collections.emptyList())) if (h.startsWith("romm_csrftoken=")) csrf = h.split(";")[0].substring(15);
        if (csrf == null) for (String h : c.getHeaderFields().getOrDefault("Set-Cookie", java.util.Collections.emptyList())) if (h.startsWith("romm_csrftoken=")) csrf = h.split(";")[0].substring(15);
        c.getInputStream().close();
        c = (java.net.HttpURLConnection) new java.net.URL(SERVER + "/api/login").openConnection();
        c.setRequestMethod("POST"); c.setDoOutput(true);
        c.setRequestProperty("Authorization", "Basic " + java.util.Base64.getEncoder().encodeToString((user + ":arcade1234").getBytes("UTF-8")));
        c.setRequestProperty("Cookie", "romm_csrftoken=" + csrf); c.setRequestProperty("x-csrftoken", csrf);
        c.getOutputStream().write(new byte[0]);
        c.getResponseCode();
        String session = null;
        for (java.util.Map.Entry<String, java.util.List<String>> e : c.getHeaderFields().entrySet())
            if (e.getKey() != null && e.getKey().equalsIgnoreCase("set-cookie")) for (String h : e.getValue()) if (h.startsWith("romm_session=")) session = h.split(";")[0].substring(13);
        return new org.json.JSONObject().put("romm_session", session).put("romm_csrftoken", csrf);
    }

    static String token(String user) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(SERVER + "/api/token").openConnection();
        c.setRequestMethod("POST"); c.setDoOutput(true);
        String scopes = "me.read me.write roms.read roms.write platforms.read platforms.write assets.read assets.write collections.read collections.write users.read users.write devices.read devices.write roms.user.read roms.user.write firmware.read";
        String body = "grant_type=password&username=" + user + "&password=arcade1234&scope=" + java.net.URLEncoder.encode(scopes, "UTF-8");
        c.getOutputStream().write(body.getBytes("UTF-8"));
        String r = new String(c.getInputStream().readAllBytes(), "UTF-8");
        return new org.json.JSONObject(r).getString("access_token");
    }

    static void seed(Context c) throws Exception {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
        android.os.SystemClock.setCurrentTimeMillis(java.time.Instant.parse(System.getProperty("now", "2026-12-03T20:42:00Z")).toEpochMilli());
        org.robolectric.shadows.ShadowBuild.setModel("Living room TV"); org.robolectric.shadows.ShadowBuild.setManufacturer("");
        android.provider.Settings.Global.putString(c.getContentResolver(), "device_name", "Living room TV");
        SharedPreferences p = c.getSharedPreferences("arcade", Context.MODE_PRIVATE);
        org.json.JSONArray servers = new org.json.JSONArray().put(new org.json.JSONObject()
                .put("id", "srv1").put("name", "Game room").put("local", SERVER).put("remote", org.json.JSONObject.NULL).put("fp", "").put("used", 1));
        org.json.JSONArray list = new org.json.JSONArray();
        String[] names = {"Sam", "Riley", "Casey", "Alex"};
        String[] tok = new String[4];
        String origin = Romm.origin(SERVER);
        org.json.JSONObject[] ck = new org.json.JSONObject[4];
        for (int i = 0; i < names.length; i++) { tok[i] = token(USERS[i]); ck[i] = login(USERS[i]); list.put(new org.json.JSONObject().put("id", "p" + i).put("name", names[i]).put("userId", i + 1)
                .put("token", tok[i]).put("cookies", new org.json.JSONObject().put(origin, ck[i])).put("used", 100 - i)); }
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        cm.setCookie(origin, "romm_session=" + ck[0].getString("romm_session") + "; Path=/");
        cm.setCookie(origin, "romm_csrftoken=" + ck[0].getString("romm_csrftoken") + "; Path=/");
        p.edit().putString("servers", servers.toString()).putString("active", "srv1")
                .putString("profiles_srv1", new org.json.JSONObject().put("list", list).put("active", "p0").toString())
                .putString("token_srv1", tok[0]).putBoolean("playWithOthers", true).commit();
        if (Boolean.getBoolean("demo.pads")) {
            String[] pads = {"Wireless controller", "Bluetooth gamepad", "Wireless controller", "Bluetooth gamepad"};
            org.json.JSONObject pl = new org.json.JSONObject();
            for (int i = 0; i < 4; i++) pl.put("pad" + i, new org.json.JSONObject().put("slot", i).put("name", pads[i]));
            p.edit().putString("players", pl.toString()).commit();
        }
        if (Boolean.getBoolean("demo.party")) {
            Library.streamed(SERVER); Party.id = "demo"; Party.host = "Sam"; Party.hosting = true; Party.open = false;
            Party.members.clear(); for (String u : new String[]{"Sam", "Riley", "Casey", "Alex"}) Party.members.add(u);
            Party.ready.clear(); Party.ready.add("riley"); Party.ready.add("casey");
            Party.next = new org.json.JSONObject().put("rom_id", 8).put("rom_name", "Turbo Tanuki: Double Drift").put("platform", "ngc");
            Party.chat.clear();
            Party.chat.add(new String[]{"Riley", "rematch?? 🏁"});
            Party.chat.add(new String[]{"Casey", "I call the blue kart"});
            Party.chat.add(new String[]{"Alex", "joining from my place, 2 min"});
        }
        Auth.load(c);
    }

    static void settle(long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50); }
    }

    static void snap(Activity a, String name) throws Exception {
        View v = a.getWindow().getDecorView();
        int w = 1920, h = Integer.parseInt(System.getProperty("h", "1080"));
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        new java.io.File(OUT).mkdirs();
        try (FileOutputStream o = new FileOutputStream(OUT + "/" + name + ".png")) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        System.out.println("SHOT " + name);
    }

    static Activity open(Class<? extends Activity> k, long ms) throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        seed(c);
        android.content.Intent in = new android.content.Intent(c, k);
        for (String e : System.getProperty("extras", "").split(",")) {
            if (e.isEmpty()) continue;
            String[] kv = e.split("=", 2);
            if (kv[1].matches("-?\\d+")) in.putExtra(kv[0], Integer.parseInt(kv[1]));
            else if (kv[1].equals("true") || kv[1].equals("false")) in.putExtra(kv[0], Boolean.parseBoolean(kv[1]));
            else in.putExtra(kv[0], kv[1]);
        }
        try { androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false); } catch (Throwable t) { System.out.println("touch " + t); }
        Activity a = Robolectric.buildActivity(k, in).setup().get();
        settle(ms);
        return a;
    }

    @Test public void home() throws Exception {
        String which = System.getProperty("shot", "home");
        @SuppressWarnings("unchecked") Class<? extends Activity> k = (Class<? extends Activity>) Class.forName("com.yosemite.arcade." + System.getProperty("act", "LibraryActivity"));
        Activity a = open(k, Long.parseLong(System.getProperty("wait", "12000")));
        // keys: space separated; a key name (KEYCODE_ suffix), "hold:NAME" (long press), "wait:ms", or "snap:name"
        for (String tok : System.getProperty("keys", "").trim().split("\\s+")) {
            if (tok.isEmpty()) continue;
            if (tok.startsWith("snap:")) { snap(top(a), tok.substring(5)); continue; }
            if (tok.startsWith("wait:")) { settle(Long.parseLong(tok.substring(5))); continue; }
            boolean hold = tok.startsWith("hold:");
            int code = android.view.KeyEvent.keyCodeFromString("KEYCODE_" + (hold ? tok.substring(5) : tok));
            Activity t = top(a);
            t.dispatchKeyEvent(new android.view.KeyEvent(0, 0, android.view.KeyEvent.ACTION_DOWN, code, 0));
            if (hold) { settle(900); t.dispatchKeyEvent(new android.view.KeyEvent(0, 900, android.view.KeyEvent.ACTION_DOWN, code, 1)); }
            settle(150);
            t.dispatchKeyEvent(new android.view.KeyEvent(0, 0, android.view.KeyEvent.ACTION_UP, code, 0));
            settle(Long.parseLong(System.getProperty("step", "900")));
        }
        snap(top(a), which);
    }

    /** The activity on top: follows startActivity() into the next screen (launched for real). */
    static Activity current;
    static Activity top(Activity a) throws Exception {
        if (current == null) current = a;
        android.content.Intent next = shadowOf(current).getNextStartedActivity();
        while (next != null) {
            @SuppressWarnings("unchecked") Class<? extends Activity> k = (Class<? extends Activity>) Class.forName(next.getComponent().getClassName());
            current = Robolectric.buildActivity(k, next).setup().get();
            settle(Long.parseLong(System.getProperty("nextwait", "6000")));
            next = shadowOf(current).getNextStartedActivity();
        }
        return current;
    }

    @Test public void profiles() throws Exception {
        Context c = RuntimeEnvironment.getApplication();
        seed(c);
        Activity a = Robolectric.buildActivity(ProfilesActivity.class).setup().get();
        settle(1500);
        snap(a, "profiles");
    }
}
