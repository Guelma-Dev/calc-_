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
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Product thumbnails: memory LRU + capped disk cache + async fetch.
 *  Offline / no photo = initial-letter tile. Never blocks the UI thread.
 *  Phase C: in-flight dedupe (one fetch per URL, many waiters),
 *  negative cache (a 404/offline URL is not retried on every list
 *  rebuild), 50 MB disk cap with oldest-first sweep, temp-file +
 *  rename writes, bounded queue, https + OFF-host allowlist, and
 *  pixel-capped RGB_565 decoding for thumbs. */
public final class ImageLoader {
    private ImageLoader() {}

    static final long DISK_CAP_BYTES = 50L * 1024 * 1024;
    static final long NEGATIVE_TTL_MS = 10L * 60 * 1000;
    private static final int MAX_DOWNLOAD = 2 * 1024 * 1024;

    private static final LruCache<String, Bitmap> MEM =
            new LruCache<String, Bitmap>(8 * 1024 * 1024) {
                @Override protected int sizeOf(String k, Bitmap b) {
                    return b.getByteCount();
                }
            };
    private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(
            4, 4, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(64),
            new ThreadPoolExecutor.DiscardOldestPolicy());
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** url -> views waiting for the single in-flight fetch. */
    private static final Map<String, List<WeakReference<ImageView>>> IN_FLIGHT =
            new HashMap<String, List<WeakReference<ImageView>>>();
    /** url -> retry-after timestamp for failed fetches. */
    private static final Map<String, Long> NEGATIVE =
            new HashMap<String, Long>();

    /** Only OFF-family image hosts over https are ever fetched: a
     *  poisoned catalog/OFF response cannot point thumbs at a tracker. */
    static boolean isAllowedImageUrl(String url) {
        if (url == null) return false;
        try {
            URL u = new URL(url.trim());
            if (!"https".equals(u.getProtocol())) return false;
            String host = u.getHost();
            return "images.openfoodfacts.org".equals(host)
                    || "images.openbeautyfacts.org".equals(host)
                    || "images.openproductsfacts.org".equals(host)
                    || "images.openpetfoodfacts.org".equals(host);
        } catch (Exception e) {
            return false;
        }
    }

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
        load(c.getApplicationContext(), url.trim(), iv);
        return frame;
    }

    private static void load(final Context app, final String url,
                             final ImageView iv) {
        iv.setTag(url);
        Bitmap mem = MEM.get(url);
        if (mem != null) { iv.setImageBitmap(mem); iv.setVisibility(View.VISIBLE); return; }
        synchronized (IN_FLIGHT) {
            Long retryAfter = NEGATIVE.get(url);
            if (retryAfter != null && System.currentTimeMillis() < retryAfter)
                return; // recently failed: letter tile, no retry storm
            List<WeakReference<ImageView>> waiters = IN_FLIGHT.get(url);
            if (waiters != null) {
                waiters.add(new WeakReference<ImageView>(iv));
                return; // dedupe: one fetch serves every waiter
            }
            waiters = new ArrayList<WeakReference<ImageView>>();
            waiters.add(new WeakReference<ImageView>(iv));
            IN_FLIGHT.put(url, waiters);
        }
        POOL.execute(new Runnable() {
            @Override public void run() {
                Bitmap bmp = null;
                try {
                    bmp = fromDisk(app, url);
                    if (bmp == null && isAllowedImageUrl(url)) bmp = fetch(app, url);
                } catch (Exception ignored) {}
                final Bitmap done = bmp;
                final List<WeakReference<ImageView>> waiters;
                synchronized (IN_FLIGHT) {
                    waiters = IN_FLIGHT.remove(url);
                    if (done == null) {
                        if (NEGATIVE.size() > 512) NEGATIVE.clear();
                        NEGATIVE.put(url,
                                System.currentTimeMillis() + NEGATIVE_TTL_MS);
                    } else {
                        NEGATIVE.remove(url);
                    }
                }
                if (done == null || waiters == null) return;
                MEM.put(url, done);
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        for (WeakReference<ImageView> ref : waiters) {
                            ImageView v = ref.get();
                            if (v != null && url.equals(v.getTag())) {
                                v.setImageBitmap(done);
                                v.setVisibility(View.VISIBLE);
                            }
                        }
                    }
                });
            }
        });
    }

    private static File cacheDir(Context app) {
        File dir = new File(app.getCacheDir(), "imgcache");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static File cacheFile(Context app, String url) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(url.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return new File(cacheDir(app), sb.toString() + ".jpg");
        } catch (Exception e) { return null; }
    }

    /** Oldest-first sweep until the directory is under the cap.
     *  Returns bytes remaining. Pure file logic — unit-testable. */
    static long pruneDiskCache(File dir, long capBytes) {
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return 0;
        long total = 0;
        for (File f : files) if (f.isFile()) total += f.length();
        if (total <= capBytes) return total;
        Arrays.sort(files, new Comparator<File>() {
            @Override public int compare(File x, File y) {
                return Long.compare(x.lastModified(), y.lastModified());
            }
        });
        for (File f : files) {
            if (total <= capBytes) break;
            long len = f.length();
            if (f.delete()) total -= len;
        }
        return total;
    }

    private static Bitmap decode(File f) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            // Cap by the LARGER dimension: an extreme-aspect image must
            // not decode at full size for a 44-56dp thumb.
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= 160)
                sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            o2.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
        } catch (Exception e) { return null; }
    }

    private static Bitmap fromDisk(Context app, String url) {
        File f = cacheFile(app, url);
        if (f == null || !f.exists() || f.length() == 0) return null;
        Bitmap b = decode(f);
        if (b == null) f.delete();
        else f.setLastModified(System.currentTimeMillis()); // LRU touch
        return b;
    }

    private static Bitmap fetch(Context app, String url) {
        HttpURLConnection conn = null;
        File tmp = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "Comptoir/1.4 (Android POS)");
            if (conn.getResponseCode() != 200) return null;
            File f = cacheFile(app, url);
            if (f == null) return null;
            tmp = new File(f.getParentFile(),
                    f.getName() + ".tmp-" + Thread.currentThread().getId());
            InputStream in = conn.getInputStream();
            FileOutputStream out = new FileOutputStream(tmp);
            byte[] buf = new byte[8192]; int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_DOWNLOAD) {
                    out.close(); in.close(); tmp.delete();
                    return null;
                }
                out.write(buf, 0, n);
            }
            out.close(); in.close();
            // Atomic publish: no reader ever sees a half-written file,
            // and concurrent fetches cannot interleave one file.
            if (!tmp.renameTo(f)) {
                f.delete();
                if (!tmp.renameTo(f)) { tmp.delete(); return null; }
            }
            tmp = null;
            pruneDiskCache(cacheDir(app), DISK_CAP_BYTES);
            Bitmap b = decode(f);
            if (b == null) f.delete();
            return b;
        } catch (Exception e) {
            return null;
        } finally {
            if (tmp != null) tmp.delete();
            if (conn != null) conn.disconnect();
        }
    }
}
