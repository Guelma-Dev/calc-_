package dz.guelma.hanout;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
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
import java.util.concurrent.atomic.AtomicBoolean;

/** In-app update check against the raw.githubusercontent.com channel
 *  (public repo Guelma-Dev/calc-_). The APK ships as ordered base64
 *  text parts (apkParts); legacy apkUrl still works. Phase C:
 *  mandatory is enforced (non-dismissible), optional can be deferred
 *  3 days per version, install-permission is guided before download,
 *  failures are recorded and announced when the channel stays broken,
 *  archive package/version/signer are verified before install, and
 *  check/download are single-flight. */
public final class Updater {
    private Updater() {}

    private static final AtomicBoolean BUSY = new AtomicBoolean(false);
    /** Update waiting for the install-permission grant. */
    private static volatile UpdateCheck.Info pendingInstall;
    private static volatile boolean awaitingPermission;

    // ---------- check ----------
    public static void checkOnLaunch(final MainActivity a) {
        if (!BUSY.compareAndSet(false, true)) return;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    int installed = installedCode(a);
                    if (installed <= 0) { recordFailure(a); return; }
                    String json = fetch(UpdateCheck.UPDATE_URL, 6000);
                    if (json == null) {
                        recordFailure(a);
                        maybeAnnounceFailure(a);
                        return;
                    }
                    recordSuccess(a);
                    final UpdateCheck.Info u =
                            UpdateCheck.parse(json, installed);
                    if (u == null) return;
                    if (!UpdateCheck.shouldPrompt(u,
                            a.db.metaLong("update_deferred_code"),
                            a.db.metaLong("update_deferred_until"),
                            System.currentTimeMillis())) return;
                    a.runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!a.isFinishing()) showUpdate(a, u);
                        }
                    });
                } catch (Throwable e) {
                    recordFailure(a);
                } finally {
                    BUSY.set(false);
                }
            }
        }, "update-check");
        t.setDaemon(true);
        t.start();
    }

    /** Manual check from Settings: honest, distinct result either way.
     *  Bypasses deferral. */
    public static void checkManual(final MainActivity a) {
        if (!BUSY.compareAndSet(false, true)) {
            Ui.toast(a, "يفحص التحديث…");
            return;
        }
        Ui.toast(a, "يفحص التحديث…");
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                final String json = fetch(UpdateCheck.UPDATE_URL, 8000);
                final int installed = installedCode(a);
                a.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        BUSY.set(false);
                        if (a.isFinishing()) return;
                        if (installed <= 0) {
                            Ui.toast(a, "ما قدرناش نقراو نسخة التطبيق");
                            return;
                        }
                        if (json == null) {
                            recordFailure(a);
                            Ui.toast(a, "ما كاش اتصال — فحص التحديث فشل");
                            return;
                        }
                        UpdateCheck.Info u = UpdateCheck.parse(json, 0);
                        if (u == null) {
                            recordFailure(a);
                            Ui.toast(a, "ملف التحديث خاسر — عاود من بعد");
                        } else if (u.versionCode <= installed) {
                            recordSuccess(a);
                            Ui.toast(a, "راك على آخر نسخة");
                        } else {
                            recordSuccess(a);
                            showUpdate(a, u);
                        }
                    }
                });
            }
        }, "update-check-manual");
        t.setDaemon(true);
        t.start();
    }

    private static void recordSuccess(MainActivity a) {
        try {
            a.db.setMeta("update_last_ok",
                    String.valueOf(System.currentTimeMillis()));
        } catch (Exception ignored) {}
    }

    private static void recordFailure(MainActivity a) {
        try {
            long now = System.currentTimeMillis();
            if (a.db.metaLong("update_first_attempt") <= 0)
                a.db.setMeta("update_first_attempt", String.valueOf(now));
            a.db.setMeta("update_last_fail", String.valueOf(now));
        } catch (Exception ignored) {}
    }

    private static void maybeAnnounceFailure(final MainActivity a) {
        try {
            long now = System.currentTimeMillis();
            if (!UpdateCheck.shouldAnnounceFailure(
                    a.db.metaLong("update_last_ok"),
                    a.db.metaLong("update_first_attempt"),
                    a.db.metaLong("update_fail_announced"), now)) return;
            a.db.setMeta("update_fail_announced", String.valueOf(now));
            a.runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (!a.isFinishing())
                        Ui.toast(a, "فحص التحديث ما يخدمش من مدة"
                                + " — تأكد من الإنترنت");
                }
            });
        } catch (Exception ignored) {}
    }

    /** Settings line: last successful check, or the failure state. */
    static String statusLine(MainActivity a) {
        long ok = a.db.metaLong("update_last_ok");
        long fail = a.db.metaLong("update_last_fail");
        if (ok <= 0 && fail <= 0) return "";
        if (fail > ok) return "آخر فحص تحديث فشل — تأكد من الإنترنت";
        String when = Ui.arabicDate("d MMMM — HH:mm", new java.util.Date(ok));
        return "آخر فحص تحديث: " + when;
    }

    static int installedCode(MainActivity a) {
        try {
            PackageInfo pi = a.getPackageManager()
                    .getPackageInfo(a.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28
                    ? (int) pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) { return 0; }
    }

    // ---------- prompt ----------
    private static void showUpdate(final MainActivity a,
                                   final UpdateCheck.Info u) {
        String desc = "Comptoir " + u.versionName
                + (u.mandatory ? "\nتحديث لازم." : "")
                + (u.notes.isEmpty() ? "" : "\n" + u.notes);
        LinearLayout body = Ui.sheetBody(a, "تحديث متوفر", desc);
        LinearLayout actions = Ui.row(a);
        final AlertDialog[] holder = new AlertDialog[1];
        if (!u.mandatory) {
            TextView later = Ui.softButton(a, "من بعد");
            LinearLayout.LayoutParams c1 = Ui.lp(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            c1.weight = 1; c1.setMarginEnd(Ui.dp(a, 10));
            actions.addView(later, c1);
            later.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    // Defer THIS version 3 days; a newer one re-prompts.
                    a.db.setMeta("update_deferred_code",
                            String.valueOf(u.versionCode));
                    a.db.setMeta("update_deferred_until", String.valueOf(
                            System.currentTimeMillis()
                                    + UpdateCheck.DEFER_MS));
                    holder[0].dismiss();
                }
            });
        }
        TextView go = Ui.button(a, "حدّث", true);
        LinearLayout.LayoutParams c2 = Ui.lp(0,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(go, c2);
        body.addView(actions, Ui.lpW());
        AlertDialog d = Ui.sheet(a, body);
        holder[0] = d;
        if (u.mandatory) {
            // Enforced: no dismiss, no back, no outside-tap escape.
            d.setCancelable(false);
            d.setCanceledOnTouchOutside(false);
        }
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                holder[0].dismiss();
                startInstall(a, u);
            }
        });
    }

    // ---------- install permission ----------
    private static boolean canInstall(MainActivity a) {
        return Build.VERSION.SDK_INT < 26
                || a.getPackageManager().canRequestPackageInstalls();
    }

    private static void startInstall(final MainActivity a,
                                     final UpdateCheck.Info u) {
        if (canInstall(a)) {
            downloadAndInstall(a, u);
            return;
        }
        // Guided flow BEFORE the download: explain, deep-link to the
        // per-app setting, resume on return (MainActivity.onResume).
        pendingInstall = u;
        LinearLayout body = Ui.sheetBody(a, "اسمح بتثبيت التحديث",
                "أندرويد يطلب إذن مرة وحدة باش Comptoir يثبّت تحديثو. "
                + "فعّل «السماح» وارجع — التحميل يكمل وحدو.");
        TextView go = Ui.button(a, "افتح الإعدادات", true);
        body.addView(go, Ui.lpW());
        final AlertDialog[] holder = new AlertDialog[1];
        if (!u.mandatory) {
            TextView later = Ui.softButton(a, "من بعد");
            LinearLayout.LayoutParams lp = Ui.lpW();
            lp.topMargin = Ui.dp(a, 10);
            body.addView(later, lp);
            later.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    pendingInstall = null;
                    holder[0].dismiss();
                }
            });
        }
        AlertDialog d = Ui.sheet(a, body);
        holder[0] = d;
        if (u.mandatory) {
            d.setCancelable(false);
            d.setCanceledOnTouchOutside(false);
        }
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                awaitingPermission = true;
                holder[0].dismiss();
                try {
                    Intent i = new Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + a.getPackageName()));
                    a.startActivity(i);
                } catch (Exception e) {
                    awaitingPermission = false;
                    Ui.toast(a, "ما قدرناش نفتحو الإعدادات");
                    if (u.mandatory) showUpdate(a, u);
                }
            }
        });
    }

    /** Called from MainActivity.onResume after the Settings trip. */
    public static void resumePending(MainActivity a) {
        if (!awaitingPermission) return;
        awaitingPermission = false;
        UpdateCheck.Info u = pendingInstall;
        pendingInstall = null;
        if (u == null || a.isFinishing()) return;
        if (canInstall(a)) {
            downloadAndInstall(a, u);
        } else if (u.mandatory) {
            showUpdate(a, u); // still enforced, explain again
        } else {
            Ui.toast(a, "التحديث يستنى إذن التثبيت");
        }
    }

    // ---------- download + verify + install ----------
    private static void downloadAndInstall(final MainActivity a,
                                           final UpdateCheck.Info u) {
        if (!BUSY.compareAndSet(false, true)) {
            Ui.toast(a, "التحديث يتحمّل…");
            return;
        }
        Ui.toast(a, "يتحمّل التحديث…");
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                File apk = null;
                String fail = "ما تحمّلش التحديث";
                try {
                    File dir = new File(a.getCacheDir(), "updates");
                    if (!dir.exists()) dir.mkdirs();
                    // Clean stale APKs from older versions/failures.
                    File[] old = dir.listFiles();
                    if (old != null) for (File f : old) f.delete();
                    apk = new File(dir, "comptoir-" + u.versionCode + ".apk");
                    boolean ok = false;
                    for (int attempt = 0; attempt < 2 && !ok; attempt++) {
                        ok = u.apkParts.isEmpty()
                                ? download(u.apkUrl, apk, u.size)
                                : downloadParts(u, apk);
                    }
                    if (!ok) { apk.delete(); apk = null; }
                    else if (apk.length() != u.size) {
                        apk.delete(); apk = null;
                        fail = "التحديث ناقص — عاود";
                    } else if (!u.sha256.equals(sha256(apk))) {
                        apk.delete(); apk = null;
                        fail = "التحديث خاسر — عاود";
                    } else if (!verifyArchive(a, apk, u)) {
                        apk.delete(); apk = null;
                        fail = "التحديث ما هوش Comptoir — ما تثبّتش";
                    }
                } catch (Throwable e) {
                    if (apk != null) apk.delete();
                    apk = null;
                }
                final File done = apk;
                final String failMsg = fail;
                a.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        BUSY.set(false);
                        if (a.isFinishing()) return;
                        if (done == null) {
                            recordFailure(a);
                            Ui.toast(a, failMsg);
                            if (u.mandatory) showUpdate(a, u);
                            return;
                        }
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
                            if (u.mandatory) showUpdate(a, u);
                        }
                    }
                });
            }
        }, "update-download");
        t.setDaemon(true);
        t.start();
    }

    /** Archive must be this package, this versionCode, same signer. */
    private static boolean verifyArchive(MainActivity a, File apk,
                                         UpdateCheck.Info u) {
        try {
            PackageManager pm = a.getPackageManager();
            int flags = Build.VERSION.SDK_INT >= 28
                    ? PackageManager.GET_SIGNING_CERTIFICATES
                    : PackageManager.GET_SIGNATURES;
            PackageInfo archive = pm.getPackageArchiveInfo(
                    apk.getAbsolutePath(), flags);
            if (archive == null) return false;
            if (!a.getPackageName().equals(archive.packageName)) return false;
            long code = Build.VERSION.SDK_INT >= 28
                    ? archive.getLongVersionCode() : archive.versionCode;
            if (code != u.versionCode) return false;
            PackageInfo installed = pm.getPackageInfo(a.getPackageName(), flags);
            String want = signerDigest(installed);
            String got = signerDigest(archive);
            return want != null && want.equals(got);
        } catch (Exception e) {
            return false;
        }
    }

    private static String signerDigest(PackageInfo pi) {
        try {
            Signature[] sigs;
            if (Build.VERSION.SDK_INT >= 28 && pi.signingInfo != null) {
                sigs = pi.signingInfo.getApkContentsSigners();
            } else {
                sigs = pi.signatures;
            }
            if (sigs == null || sigs.length == 0) return null;
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (Signature s : sigs) md.update(s.toByteArray());
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static String fetch(String url, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setInstanceFollowRedirects(false);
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

    private static boolean download(String url, File dst, long cap) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "Comptoir (Android POS)");
            if (conn.getResponseCode() != 200) return false;
            InputStream in = conn.getInputStream();
            FileOutputStream out = new FileOutputStream(dst);
            byte[] buf = new byte[16384]; int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > cap) { out.close(); in.close(); return false; }
                out.write(buf, 0, n);
            }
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
     *  is ignored. Aborts past the declared size. */
    private static boolean downloadParts(UpdateCheck.Info u, File dst) {
        long cap = u.size;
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
                    conn.setInstanceFollowRedirects(false);
                    conn.setRequestProperty("User-Agent",
                            "Comptoir (Android POS)");
                    if (conn.getResponseCode() != 200) return false;
                    InputStream in = conn.getInputStream();
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        for (int i = 0; i < n; i++) {
                            char c = (char) (buf[i] & 0xff);
                            if (c == ' ' || c == '\n' || c == '\r' || c == '\t')
                                continue;
                            carry.append(c);
                        }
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
