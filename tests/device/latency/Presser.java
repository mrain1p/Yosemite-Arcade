// Presser: runs on a TV through adb (app_process, as the shell user) and makes the presses of a latency run,
// writing the wall-clock time of each to a file. Two kinds:
//   key <n> <gapMs> <out> <keyA> <keyB>          real key presses into whatever app is in front (as the TV remote
//                                                does: KeyEvent down, held 100 ms, up), alternating keyA / keyB
//   tap <n> <gapMs> <out> <x1> <y1> <x2> <y2>    finger taps on the screen (a phone's on-screen controller: down,
//                                                held 100 ms, up), alternating the two points
//   udp <n> <gapMs> <out> <host> <port>          "D" / "U" datagrams to a press listener beside the game (presslisten.ps1)
//   send <host> <port> <text>                    one datagram, e.g. "S" to pause
// The time written is taken just before the press goes out, in the same clock and format screenrecord --bugreport
// stamps on each frame (local time, HH:mm:ss.SSS). Built and run by lag.sh; no Android SDK needed on the TV.
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.io.FileWriter;
import java.lang.reflect.Method;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.text.SimpleDateFormat;
import java.util.Date;

public class Presser {
    public static void main(String[] a) throws Exception {
        if (a[0].equals("send")) { udp(a[1], Integer.parseInt(a[2]), a[3]); return; }
        int n = Integer.parseInt(a[1]); long gap = Long.parseLong(a[2]);
        SimpleDateFormat f = new SimpleDateFormat("HH:mm:ss.SSS");
        FileWriter out = new FileWriter(a[3]);
        Object im = null; Method inj = null;
        DatagramSocket sock = null; InetAddress host = null; int port = 0;
        if (a[0].equals("key") || a[0].equals("tap")) {
            try { im = Class.forName("android.hardware.input.InputManagerGlobal").getMethod("getInstance").invoke(null); }
            catch (ClassNotFoundException e) { im = Class.forName("android.hardware.input.InputManager").getMethod("getInstance").invoke(null); }
            inj = im.getClass().getMethod("injectInputEvent", InputEvent.class, int.class);
        } else {
            sock = new DatagramSocket(); host = InetAddress.getByName(a[4]); port = Integer.parseInt(a[5]);
        }
        for (int i = 0; i < n; i++) {
            boolean first = i % 2 == 0;
            String stamp = f.format(new Date());
            if (a[0].equals("tap")) {
                float x = Float.parseFloat(first ? a[4] : a[6]), y = Float.parseFloat(first ? a[5] : a[7]);
                long t = SystemClock.uptimeMillis();
                MotionEvent d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
                d.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                inj.invoke(im, d, 0);
                out.write(stamp + "\n"); out.flush();
                Thread.sleep(100);
                MotionEvent u = MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0);
                u.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                inj.invoke(im, u, 0);
                Thread.sleep(gap - 100);
            } else if (inj != null) {
                int code = Integer.parseInt(first ? a[4] : a[5]);
                long t = SystemClock.uptimeMillis();
                inj.invoke(im, new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0,
                        InputDevice.SOURCE_KEYBOARD), 0);
                out.write(stamp + "\n"); out.flush();
                Thread.sleep(100);
                long u = SystemClock.uptimeMillis();
                inj.invoke(im, new KeyEvent(t, u, KeyEvent.ACTION_UP, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0,
                        InputDevice.SOURCE_KEYBOARD), 0);
                Thread.sleep(gap - 100);
            } else {
                byte[] b = (first ? "D" : "U").getBytes();
                sock.send(new DatagramPacket(b, b.length, host, port));
                out.write(stamp + "\n"); out.flush();
                Thread.sleep(gap);
            }
        }
        out.close();
    }

    static void udp(String h, int p, String text) throws Exception {
        DatagramSocket s = new DatagramSocket(); byte[] b = text.getBytes();
        s.send(new DatagramPacket(b, b.length, InetAddress.getByName(h), p)); s.close();
    }
}
