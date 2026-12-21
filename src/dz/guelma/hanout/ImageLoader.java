package dz.guelma.hanout;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Product thumbnails: memory LRU + disk cache + async fetch.
 *  Offline / no photo = initial-letter tile. Never blocks the UI thread. */
public final class ImageLoader {
    private ImageLoader() {}

    private static final LruCache<String, Bitmap> MEM =
            new LruCache<String, Bitmap>(8 * 1024 * 1024) {
                @Override protected int sizeOf(String k, Bitmap b) {
                    return b.getByteCount();
                }
            };
    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** Square thumb view (sizeDp). url may be empty -> letter tile. */
    public static View thumb(Context c, String url, String name, int sizeDp) {
        FrameLayout frame = new FrameLayout(c);
        frame.setLayoutParams(Ui.lp(Ui.dp(c, sizeDp), Ui.dp(c, sizeDp)));
        frame.setBackground(Ui.bg(Ui.WASH, 12, c));
        String letter = name == null || name.trim().isEmpty()
                ? "؟" : name.trim().substring(0, 1).toUpperCase(java.util.Locale.ROOT);
        TextView t = Ui.text(c, letter, sizeDp * 0.42f, Ui.bold(), Ui.MUTED);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, 1f);
        t.setMaxLines(1);
        frame.addView(t, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        if (url == null || url.trim().isEmpty()) return frame;
        final ImageView iv = new ImageView(c);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setVisibility(View.INVISIBLE);
        frame.addView(iv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        load(c.getApplicationContext(), url.trim(), iv, sizeDp);
        return frame;
    }

    private static void load(final Context app, final String url,
                             final ImageView iv, final int sizeDp) {
        iv.setTag(url);
        Bitmap mem = MEM.get(url);
        if (mem != null) { iv.setImageBitmap(mem); iv.setVisibility(View.VISIBLE); return; }
        POOL.execute(new Runnable() {
            @Override public void run() {
                Bitmap bmp = fromDisk(app, url);
                if (bmp == null) bmp = fetch(app, url);
                if (bmp == null) return;
                final Bitmap done = bmp;
                MEM.put(url, done);
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        if (url.equals(iv.getTag())) {
                            iv.setImageBitmap(done);
                            iv.setVisibility(View.VISIBLE);
                        }
                    }
                });
            }
        });
    }

    private static File cacheFile(Context app, String url) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(url.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            File dir = new File(app.getCacheDir(), "imgcache");
            if (!dir.exists()) dir.mkdirs();
            return new File(dir, sb.toString() + ".jpg");
        } catch (Exception e) { return null; }
    }

    private static Bitmap decode(File f) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 160 && o.outHeight / (sample * 2) >= 160)
                sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        } catch (Exception e) { return null; }
    }

    private static Bitmap fromDisk(Context app, String url) {
        File f = cacheFile(app, url);
        if (f == null || !f.exists() || f.length() == 0) return null;
        Bitmap b = decode(f);
        if (b == null) f.delete();
        return b;
    }

    private static Bitmap fetch(Context app, String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("User-Agent", "Comptoir/1.3 (Android POS)");
            if (conn.getResponseCode() != 200) return null;
            File f = cacheFile(app, url);
            if (f == null) return null;
            InputStream in = conn.getInputStream();
            FileOutputStream out = new FileOutputStream(f);
            byte[] buf = new byte[8192]; int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 2 * 1024 * 1024) { out.close(); in.close(); f.delete(); return null; }
                out.write(buf, 0, n);
            }
            out.close(); in.close();
            return decode(f);
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
