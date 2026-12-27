package io.github.eugeniusz_gienek.kinopen;

import android.app.Instrumentation;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.InputStream;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class ProbeTest {
    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();

    private void shell(String c) throws Exception {
        try (InputStream in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(on.getUiAutomation().executeShellCommand(c))) {
            byte[] b = new byte[1024];
            while (in.read(b) > 0) Thread.yield();
        }
    }

    private void look(String when) {
        File d = new File("/storage/emulated/0/Movies/probe");
        String[] all = d.list();
        Log.e("KinopenNetwork", "PROBE " + Build.VERSION.SDK_INT + " " + when + " list: " + (all == null ? "null" : Arrays.toString(all)));
        StringBuilder s = new StringBuilder();
        for (String n : "movie.mp4 movie.srt movie.pl.srt movie.ass movie.ssa movie.vtt movie.sub movie.txt movie.smi movie.idx movie.ttml movie.lrc movie.sup".split(" ")) {
            File f = new File(d, n);
            String r;
            try (InputStream in = new java.io.FileInputStream(f)) { r = "opens(" + in.read() + ")"; } catch (Exception e) { r = "no"; }
            s.append(n.substring(5)).append(" exists=").append(f.exists()).append(" canRead=").append(f.canRead()).append(' ').append(r).append(" | ");
        }
        Log.e("KinopenNetwork", "PROBE " + Build.VERSION.SDK_INT + " " + when + ": " + s);
        try (Cursor c = app.getContentResolver().query(MediaStore.Files.getContentUri("external"), new String[]{"_display_name", "media_type", "mime_type"}, "_data like ?", new String[]{"%/Movies/probe/%"}, null)) {
            StringBuilder t = new StringBuilder();
            while (c != null && c.moveToNext()) t.append(c.getString(0)).append('=').append(c.getInt(1)).append('/').append(c.getString(2)).append(" | ");
            Log.e("KinopenNetwork", "PROBE " + Build.VERSION.SDK_INT + " " + when + " index: " + t);
        }
    }

    @Test
    public void whatOneSees() throws Exception {
        String d = "/storage/emulated/0/Movies/probe";
        if (Build.VERSION.SDK_INT >= 33) {
            shell("pm grant " + app.getPackageName() + " android.permission.READ_MEDIA_VIDEO");
            shell("pm revoke " + app.getPackageName() + " android.permission.READ_MEDIA_AUDIO");
        } else shell("pm grant " + app.getPackageName() + " android.permission.READ_EXTERNAL_STORAGE");
        shell("mkdir -p " + d);
        for (String n : "srt pl.srt ass ssa vtt sub txt smi idx ttml lrc sup".split(" ")) shell("cp /system/etc/hosts " + d + "/movie." + n);
        shell("cp /storage/emulated/0/Movies/Clips/wide.mp4 " + d + "/movie.mp4");
        Thread.sleep(2000);
        look("fresh");
        String[] p = "movie.mp4 movie.srt movie.pl.srt movie.ass movie.ssa movie.vtt movie.sub movie.txt movie.smi movie.idx".split(" ");
        for (int i = 0; i < p.length; i++) p[i] = d + "/" + p[i];
        CountDownLatch l = new CountDownLatch(p.length);
        MediaScannerConnection.scanFile(app, p, null, (path, uri) -> { Log.e("KinopenNetwork", "PROBE scanned " + path + " " + uri); l.countDown(); });
        l.await(10, TimeUnit.SECONDS);
        look("scanned");
        if (Build.VERSION.SDK_INT >= 33) {
            shell("pm grant " + app.getPackageName() + " android.permission.READ_MEDIA_AUDIO");
            Thread.sleep(500);
            look("with audio");
        }
    }
}
