// Ear: records what a TV or phone is playing, through adb (app_process, as the shell user), so press to sound can be
// timed for any app. The sound goes to this recorder INSTEAD of the speakers while it runs: the device is silent.
//   Ear <seconds> <out.pcm> <out.txt>     48 kHz mono 16-bit samples, and the wall clock (ms) of the first sample
// Android 11 or newer (REMOTE_SUBMIX needs the shell user's CAPTURE_AUDIO_OUTPUT). Run by sound.sh.
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTimestamp;
import android.os.Build;
import android.os.Looper;

import java.io.BufferedOutputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.lang.reflect.Method;

public class Ear {
    /** The shell's own identity: AudioRecord asks its context who is recording. */
    static class Shell extends ContextWrapper {
        Shell(Context base) { super(base); }
        @Override public String getPackageName() { return "com.android.shell"; }
        @Override public String getOpPackageName() { return "com.android.shell"; }
        @Override public AttributionSource getAttributionSource() {
            return new AttributionSource.Builder(2000).setPackageName("com.android.shell").build();
        }
        @Override public Context getApplicationContext() { return this; }
    }

    public static void main(String[] a) throws Exception {
        Looper.prepareMainLooper();
        Class<?> at = Class.forName("android.app.ActivityThread");
        Object thread = at.getMethod("systemMain").invoke(null);
        Method sys = at.getMethod("getSystemContext");
        Context shell = new Shell((Context) sys.invoke(thread));
        int rate = 48000;
        AudioRecord.Builder b = new AudioRecord.Builder().setAudioSource(8 /* REMOTE_SUBMIX */)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build())
                .setBufferSizeInBytes(rate / 5 * 4);
        if (Build.VERSION.SDK_INT >= 31) b.setContext(shell);
        AudioRecord r = b.build();
        r.startRecording();
        BufferedOutputStream pcm = new BufferedOutputStream(new FileOutputStream(a[1]));
        long end = System.nanoTime() + Long.parseLong(a[0]) * 1000000000L, frames = 0;
        double byRead = Double.MAX_VALUE, byStamp = Double.NaN;
        byte[] in = new byte[480 * 4], mono = new byte[480 * 2];
        AudioTimestamp ts = new AudioTimestamp();
        while (System.nanoTime() < end) {
            int n = r.read(in, 0, in.length);
            if (n <= 0) throw new IllegalStateException("read " + n);
            double wall = System.currentTimeMillis(); long nano = System.nanoTime();
            frames += n / 4;
            byRead = Math.min(byRead, wall - frames * 1000.0 / rate); // the least-late read is the closest to true
            if (r.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS)
                byStamp = wall - (nano - ts.nanoTime) / 1e6 - ts.framePosition * 1000.0 / rate;
            for (int i = 0; i < n / 4; i++) {
                int l = (short) ((in[4 * i] & 255) | in[4 * i + 1] << 8), q = (short) ((in[4 * i + 2] & 255) | in[4 * i + 3] << 8);
                int m = (l + q) / 2; mono[2 * i] = (byte) m; mono[2 * i + 1] = (byte) (m >> 8);
            }
            pcm.write(mono, 0, n / 2);
        }
        r.stop(); r.release(); pcm.close();
        FileWriter w = new FileWriter(a[2]);
        w.write(String.format(java.util.Locale.US, "first sample by read %.1f\nfirst sample by stamp %.1f\nframes %d\n", byRead, byStamp, frames));
        w.close();
        System.out.println("recorded " + frames + " frames");
        System.exit(0);
    }
}
