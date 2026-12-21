package dz.guelma.hanout;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.FileProvider;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/** In-app update check against the raw.githubusercontent.com channel
 *  (public repo Guelma-Dev/calc-_). The APK ships as ordered base64 text
 *  parts (apkParts) because the push channel is text-only; legacy apkUrl
 *  still works. Silent on any failure; never blocks the POS. */
public final class Updater {
    private Updater() {}

    public static void checkOnLaunch(final MainActivity a) {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String json = fetch(UpdateCheck.UPDATE_URL, 6000);
                    if (json == null) return;
                    final UpdateCheck.Info u = UpdateCheck.parse(json, installedCode(a));
                    if (u == null) return;
                    a.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!a.isFinishing()) showUpdate(a, u);
                        }
                    });
                } catch (Exception e) { /* silent */ }
            }
        }, "update-check");
        t.setDaemon(true);
        t.start();
    }

    /** Manual check from Settings: honest result either way. */
    public static void checkManual(final MainActivity a) {
        Ui.toast(a, "يفحص التحديث…");
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                final String json = fetch(UpdateCheck.UPDATE_URL, 8000);
                a.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (a.isFinishing()) return;
                        // parse with 0 so "not newer" is distinguishable
                        // from a failed/malformed fetch.
                        UpdateCheck.Info u = json == null
                                ? null : UpdateCheck.parse(json, 0);
                        if (u == null) {
                            Ui.toast(a, "ما قدرناش نفحصو التحديث");
                        } else if (u.versionCode <= installedCode(a)) {
                            Ui.toast(a, "راك على آخر نسخة");
                        } else {
                            showUpdate(a, u);
                        }
                    }
                });
            }
        }, "update-check-manual");
        t.setDaemon(true);
        t.start();
    }

    static int installedCode(MainActivity a) {
        try {
            PackageInfo pi = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28
                    ? (int) pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) { return 0; }
    }

    private static void showUpdate(final MainActivity a, final UpdateCheck.Info u) {
        String desc = "Comptoir " + u.versionName
                + (u.notes.isEmpty() ? "" : "\n" + u.notes);
        LinearLayout body = Ui.sheetBody(a, "تحديث متوفر", desc);
        LinearLayout actions = Ui.row(a);
        TextView later = Ui.softButton(a, "من بعد");
        LinearLayout.LayoutParams c1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1.weight = 1; c1.setMarginEnd(Ui.dp(a, 10));
        actions.addView(later, c1);
        TextView go = Ui.button(a, "حدّث", true);
        LinearLayout.LayoutParams c2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(go, c2);
        body.addView(actions, Ui.lpW());
        final AlertDialog d = Ui.sheet(a, body);
        later.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                d.dismiss();
                downloadAndInstall(a, u);
            }
        });
    }

    private static void downloadAndInstall(final MainActivity a,
                                           final UpdateCheck.Info u) {
        Ui.toast(a, "يتحمّل التحديث…");
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                File apk = null;
                try {
                    File dir = new File(a.getCacheDir(), "updates");
                    if (!dir.exists()) dir.mkdirs();
                    apk = new File(dir, "comptoir-" + u.versionCode + ".apk");
                    boolean ok = u.apkParts.isEmpty()
                            ? download(u.apkUrl, apk)
                            : downloadParts(u, apk);
                    if (!ok) apk = null;
                    if (apk != null && u.size > 0 && apk.length() != u.size) apk = null;
                    if (apk != null && !u.sha256.isEmpty()
                            && !u.sha256.equals(sha256(apk))) apk = null;
                } catch (Exception e) { apk = null; }
                final File done = apk;
                a.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (done == null) { Ui.toast(a, "ما تحمّلش التحديث"); return; }
                        try {
                            Uri uri = FileProvider.getUriForFile(a,
                                    a.getPackageName() + ".fileprovider", done);
                            Intent i = new Intent(Intent.ACTION_VIEW);
                            i.setDataAndType(uri,
                                    "application/vnd.android.package-archive");
                            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | Intent.FLAG_ACTIVITY_NEW_TASK);
                            a.startActivity(i);
                        } catch (Exception e) {
                            Ui.toast(a, "ما قدرناش نفتحو التثبيت");
                        }
                    }
                });
            }
        }, "update-download");
        t.setDaemon(true);
        t.start();
    }

    private static String fetch(String url, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestProperty("User-Agent", "Comptoir (Android POS)");
            if (conn.getResponseCode() != 200) return null;
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 256 * 1024) return null;
            }
            in.close();
            return bos.toString("UTF-8");
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static boolean download(String url, File dst) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", "Comptoir (Android POS)");
            if (conn.getResponseCode() != 200) return false;
            InputStream in = conn.getInputStream();
            FileOutputStream out = new FileOutputStream(dst);
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.close(); in.close();
            return dst.length() > 0;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Download base64 parts sequentially and decode the concatenated
     *  stream into dst. Chunk boundaries are handled by carrying leftover
     *  characters: only multiples of 4 are decoded, and the final quad
     *  (which may carry '=' padding) is held back until EOF. Whitespace
     *  (newlines from base64 wrapping / part splits) is ignored.
     *  Aborts if decoded bytes exceed the declared size (or a hard cap). */
    private static boolean downloadParts(UpdateCheck.Info u, File dst) {
        long cap = u.size > 0 ? u.size : 200L * 1024 * 1024;
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(dst);
            StringBuilder carry = new StringBuilder(16384);
            long written = 0;
            byte[] buf = new byte[16384];
            for (String partUrl : u.apkParts) {
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(partUrl).openConnection();
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(30000);
                    conn.setRequestProperty("User-Agent", "Comptoir (Android POS)");
                    if (conn.getResponseCode() != 200) return false;
                    InputStream in = conn.getInputStream();
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        for (int i = 0; i < n; i++) {
                            char c = (char) (buf[i] & 0xff);
                            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') continue;
                            carry.append(c);
                        }
                        // Decode full quads, holding back the last quad so
                        // '=' padding is only ever decoded at EOF.
                        while (carry.length() >= 8196) {
                            byte[] dec = Base64.decode(
                                    carry.substring(0, 8192), Base64.DEFAULT);
                            carry.delete(0, 8192);
                            written += dec.length;
                            if (written > cap) return false;
                            out.write(dec);
                        }
                    }
                    in.close();
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
            if (carry.length() == 0 || carry.length() % 4 != 0) return false;
            byte[] dec = Base64.decode(carry.toString(), Base64.DEFAULT);
            written += dec.length;
            if (written > cap) return false;
            out.write(dec);
            out.close(); out = null;
            return dst.length() > 0;
        } catch (Exception e) {
            return false;
        } finally {
            if (out != null) try { out.close(); } catch (Exception e) {}
        }
    }

    private static String sha256(File f) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            InputStream in = new java.io.FileInputStream(f);
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            in.close();
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }
}
