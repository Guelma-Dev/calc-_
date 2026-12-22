package dz.guelma.hanout;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** User-held backup: one zip = consistent DB copy + manifest (counts,
 *  total debt, SHA-256). Shareable via WhatsApp, savable to Downloads,
 *  restorable with a counts preview. Local snapshots (keep 7) are taken
 *  automatically before wipe / reseed / restore. */
public final class Backup {
    private Backup() {}

    static final int DB_VERSION = Db.VERSION;
    static final int KEEP_SNAPSHOTS = 7;
    private static final long MAX_DB_BYTES = 256L * 1024 * 1024;

    public static class Preview {
        public File dbFile;
        public long createdTs;
        public int dbVersion;
        public Db.Counts counts;
        public String error; // null = valid
    }

    public static class RestoreResult {
        public Db db;       // always a usable helper (restored or rolled back)
        public boolean ok;
    }

    // ---------- create ----------
    static File snapshotDir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "backups");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static String stamp(long ts) {
        return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(ts));
    }

    /** Consistent DB copy: VACUUM INTO where SQLite supports it, else
     *  checkpoint + file copy. Verified by integrity_check by caller. */
    private static boolean copyDb(Context ctx, Db db, File dst) {
        try {
            if (dst.exists()) dst.delete();
            String path = dst.getAbsolutePath().replace("'", "''");
            db.getWritableDatabase().execSQL("VACUUM INTO '" + path + "'");
            if (dst.exists() && dst.length() > 0) return true;
        } catch (Exception e) {
            // older SQLite (API 26-28): fall through to checkpoint + copy
        }
        try {
            Cursor c = db.getWritableDatabase()
                    .rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null);
            if (c.moveToFirst()) { /* drain */ }
            c.close();
            File src = ctx.getDatabasePath("hanout.db");
            copyFile(src, dst);
            return dst.exists() && dst.length() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static void copyFile(File src, File dst) throws Exception {
        InputStream in = new FileInputStream(src);
        OutputStream out = new FileOutputStream(dst);
        byte[] buf = new byte[8192]; int r;
        while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        out.flush();
        if (out instanceof FileOutputStream)
            ((FileOutputStream) out).getFD().sync();
        out.close(); in.close();
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = new FileInputStream(f);
        byte[] buf = new byte[8192]; int r;
        while ((r = in.read(buf)) > 0) md.update(buf, 0, r);
        in.close();
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format(Locale.US, "%02x", b));
        return sb.toString();
    }

    /** Build a backup zip in dir. @return the zip, or null on failure. */
    public static File createBackupFile(Context ctx, Db db, File dir, String prefix) {
        long now = System.currentTimeMillis();
        File tmpDb = new File(ctx.getCacheDir(), "backup-tmp-" + now + ".db");
        try {
            if (!dir.exists()) dir.mkdirs();
            if (!copyDb(ctx, db, tmpDb)) return null;
            return zipDbFile(tmpDb, dir, prefix, now, db.counts());
        } finally {
            tmpDb.delete();
        }
    }

    private static File zipDbFile(File dbFile, File dir, String prefix,
                                  long now, Db.Counts k) {
        try {
            if (!dir.exists()) dir.mkdirs();
            Preview pv = inspectDb(dbFile);
            if (pv.error != null) return null;
            JSONObject m = new JSONObject();
            m.put("app", "Comptoir");
            m.put("dbVersion", pv.dbVersion);
            m.put("createdTs", now);
            m.put("products", k.products);
            m.put("customers", k.customers);
            m.put("sales", k.sales);
            m.put("totalDebt", k.totalDebt);
            m.put("sha256", sha256(dbFile));
            File zip = new File(dir, prefix + stamp(now) + "-" + (now % 1000) + ".zip");
            ZipOutputStream z = new ZipOutputStream(new FileOutputStream(zip));
            z.putNextEntry(new ZipEntry("hanout.db"));
            InputStream in = new FileInputStream(dbFile);
            byte[] buf = new byte[8192]; int r;
            while ((r = in.read(buf)) > 0) z.write(buf, 0, r);
            in.close(); z.closeEntry();
            z.putNextEntry(new ZipEntry("manifest.json"));
            z.write(m.toString().getBytes("UTF-8"));
            z.closeEntry();
            z.close();
            return zip.exists() && zip.length() > 0 ? zip : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Snapshot the on-disk DB before a schema migration opens it.
     *  Call before constructing Db. No-op when already current/fresh. */
    public static File snapshotBeforeMigration(Context ctx) {
        try {
            File dbFile = ctx.getDatabasePath("hanout.db");
            if (!dbFile.exists() || dbFile.length() == 0) return null;
            Preview pv = inspectDb(dbFile);
            if (pv.error != null || pv.dbVersion >= DB_VERSION) return null;
            File copy = new File(ctx.getCacheDir(),
                    "pre-migration-" + System.currentTimeMillis() + ".db");
            copyFile(dbFile, copy);
            File zip = zipDbFile(copy, snapshotDir(ctx),
                    "comptoir-snapshot-before-migration-",
                    System.currentTimeMillis(), pv.counts);
            copy.delete();
            if (zip != null) pruneSnapshots(snapshotDir(ctx), KEEP_SNAPSHOTS);
            return zip;
        } catch (Exception e) {
            return null;
        }
    }

    /** Automatic local snapshot before a destructive action. Keep newest 7. */
    public static File snapshot(Context ctx, Db db, String reason) {
        String safe = reason == null ? "auto" : reason.replaceAll("[^a-z-]", "");
        File dir = snapshotDir(ctx);
        File f = createBackupFile(ctx, db, dir,
                "comptoir-snapshot-" + safe + "-");
        if (f != null) pruneSnapshots(dir, KEEP_SNAPSHOTS);
        return f;
    }

    public static List<File> listSnapshots(Context ctx) {
        File[] files = snapshotDir(ctx).listFiles();
        List<File> out = new ArrayList<File>();
        if (files != null) {
            for (File f : files)
                if (f.getName().startsWith("comptoir-snapshot-")
                        && f.getName().endsWith(".zip")) out.add(f);
        }
        out.sort(new Comparator<File>() {
            @Override public int compare(File a, File b) {
                int c = Long.compare(b.lastModified(), a.lastModified());
                return c != 0 ? c : b.getName().compareTo(a.getName());
            }
        });
        return out;
    }

    /** Delete oldest snapshots beyond keep. Only our own prefix is touched. */
    static void pruneSnapshots(File dir, int keep) {
        File[] files = dir.listFiles();
        if (files == null) return;
        List<File> snaps = new ArrayList<File>();
        for (File f : files)
            if (f.getName().startsWith("comptoir-snapshot-")
                    && f.getName().endsWith(".zip")) snaps.add(f);
        snaps.sort(new Comparator<File>() {
            @Override public int compare(File a, File b) {
                int c = Long.compare(b.lastModified(), a.lastModified());
                return c != 0 ? c : b.getName().compareTo(a.getName());
            }
        });
        for (int i = keep; i < snaps.size(); i++) snaps.get(i).delete();
    }

    // ---------- share / save ----------
    /** Share sheet (WhatsApp to himself, Drive, Bluetooth…). */
    public static boolean shareBackup(MainActivity a) {
        File dir = new File(a.getCacheDir(), "backups");
        File zip = createBackupFile(a, a.db, dir, "comptoir-backup-");
        if (zip == null) return false;
        try {
            Uri uri = FileProvider.getUriForFile(a,
                    a.getPackageName() + ".fileprovider", zip);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("application/zip");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(Intent.createChooser(i, "نسخة Comptoir"));
            // The send itself is unobservable; opening the sheet with a
            // ready file is the closest honest signal for the reminder.
            a.db.markBackupDone();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Save to Downloads/Comptoir (survives uninstall on API 29+).
     *  @return label, or null on failure. */
    public static String saveToDownloads(MainActivity a) {
        File dir = new File(a.getCacheDir(), "backups");
        File zip = createBackupFile(a, a.db, dir, "comptoir-backup-");
        if (zip == null) return null;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, zip.getName());
                v.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
                v.put(MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/Comptoir");
                Uri uri = a.getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return null;
                OutputStream out = a.getContentResolver().openOutputStream(uri);
                if (out == null) return null;
                InputStream in = new FileInputStream(zip);
                byte[] buf = new byte[8192]; int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                in.close(); out.close();
                a.db.markBackupDone();
                return "Downloads/Comptoir";
            }
            File ext = new File(a.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
                    "Comptoir");
            if (!ext.exists()) ext.mkdirs();
            File dst = new File(ext, zip.getName());
            copyFile(zip, dst);
            a.db.markBackupDone();
            return dst.getAbsolutePath();
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- preview / restore ----------
    /** Validate a DB file and read its counts without touching live data. */
    static Preview inspectDb(File dbFile) {
        Preview pv = new Preview();
        pv.dbFile = dbFile;
        pv.createdTs = dbFile.lastModified();
        SQLiteDatabase ro = null;
        try {
            ro = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null,
                    SQLiteDatabase.OPEN_READONLY);
            Cursor ic = ro.rawQuery("PRAGMA integrity_check", null);
            String integrity = ic.moveToFirst() ? ic.getString(0) : "";
            ic.close();
            if (!"ok".equalsIgnoreCase(integrity)) {
                pv.error = "الملف خاسر";
                return pv;
            }
            Cursor v = ro.rawQuery("PRAGMA user_version", null);
            pv.dbVersion = v.moveToFirst() ? v.getInt(0) : 0;
            v.close();
            if (pv.dbVersion > DB_VERSION) {
                pv.error = "النسخة أجدد — حدّث التطبيق أولًا";
                return pv;
            }
            if (pv.dbVersion < 1) {
                pv.error = "ملف ما هوش نسخة Comptoir";
                return pv;
            }
            for (String t : new String[]{"products", "customers", "sales",
                    "sale_items", "debt_entries"}) {
                Cursor tc = ro.rawQuery(
                        "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name=?",
                        new String[]{t});
                long n = tc.moveToFirst() ? tc.getLong(0) : 0;
                tc.close();
                if (n == 0) {
                    pv.error = "ملف ما هوش نسخة Comptoir";
                    return pv;
                }
            }
            pv.counts = Db.countsOf(ro);
            return pv;
        } catch (Exception e) {
            pv.error = "ملف ما هوش نسخة Comptoir";
            return pv;
        } finally {
            if (ro != null) ro.close();
        }
    }

    private static boolean isSqlite(File f) {
        try {
            InputStream in = new FileInputStream(f);
            byte[] head = new byte[16];
            int n = in.read(head);
            in.close();
            return n == 16 && "SQLite format 3\u0000"
                    .equals(new String(head, "US-ASCII"));
        } catch (Exception e) { return false; }
    }

    /** Preview a backup zip (or raw .db) picked by the user / a snapshot. */
    public static Preview preview(Context ctx, File source) {
        Preview bad = new Preview();
        bad.error = "ملف ما هوش نسخة Comptoir";
        if (source == null || !source.exists() || source.length() == 0) return bad;
        try {
            if (isSqlite(source)) {
                File copy = new File(ctx.getCacheDir(),
                        "restore-preview-" + System.currentTimeMillis() + ".db");
                copyFile(source, copy);
                return inspectDb(copy);
            }
            File extracted = new File(ctx.getCacheDir(),
                    "restore-preview-" + System.currentTimeMillis() + ".db");
            String manifest = null;
            boolean foundDb = false;
            ZipInputStream z = new ZipInputStream(new FileInputStream(source));
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = z.getNextEntry()) != null) {
                String name = new File(e.getName()).getName();
                if ("hanout.db".equals(name)) {
                    OutputStream out = new FileOutputStream(extracted);
                    long total = 0; int r;
                    while ((r = z.read(buf)) > 0) {
                        total += r;
                        if (total > MAX_DB_BYTES) {
                            out.close(); z.close();
                            extracted.delete();
                            bad.error = "الملف كبير بزاف";
                            return bad;
                        }
                        out.write(buf, 0, r);
                    }
                    out.close();
                    foundDb = true;
                } else if ("manifest.json".equals(name)) {
                    java.io.ByteArrayOutputStream bos =
                            new java.io.ByteArrayOutputStream();
                    int r;
                    while ((r = z.read(buf)) > 0 && bos.size() < 65536)
                        bos.write(buf, 0, r);
                    manifest = bos.toString("UTF-8");
                }
                z.closeEntry();
            }
            z.close();
            if (!foundDb) { extracted.delete(); return bad; }
            Preview pv = inspectDb(extracted);
            if (pv.error != null) { extracted.delete(); return pv; }
            if (manifest != null) {
                try {
                    JSONObject m = new JSONObject(manifest);
                    pv.createdTs = m.optLong("createdTs", pv.createdTs);
                    String want = m.optString("sha256", "");
                    if (!want.isEmpty() && !want.equals(sha256(extracted))) {
                        extracted.delete();
                        pv.error = "الملف خاسر";
                        return pv;
                    }
                } catch (Exception ignored) {
                    // manifest is advisory; integrity + counts already verified
                }
            }
            return pv;
        } catch (Exception e) {
            return bad;
        }
    }

    /** Preview a document picked via ACTION_OPEN_DOCUMENT. */
    public static Preview previewUri(Context ctx, Uri uri) {
        Preview bad = new Preview();
        bad.error = "ملف ما هوش نسخة Comptoir";
        try {
            File tmp = new File(ctx.getCacheDir(),
                    "restore-pick-" + System.currentTimeMillis() + ".zip");
            InputStream in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) return bad;
            OutputStream out = new FileOutputStream(tmp);
            byte[] buf = new byte[8192]; int r; long total = 0;
            while ((r = in.read(buf)) > 0) {
                total += r;
                if (total > MAX_DB_BYTES) {
                    in.close(); out.close(); tmp.delete();
                    bad.error = "الملف كبير بزاف";
                    return bad;
                }
                out.write(buf, 0, r);
            }
            in.close(); out.close();
            Preview pv = preview(ctx, tmp);
            tmp.delete();
            return pv;
        } catch (Exception e) {
            return bad;
        }
    }

    private static boolean swapDbFile(Context ctx, File newDb) {
        try {
            File target = ctx.getDatabasePath("hanout.db");
            File dir = target.getParentFile();
            if (dir != null && !dir.exists()) dir.mkdirs();
            File tmp = new File(dir, "hanout.db.new");
            copyFile(newDb, tmp);
            for (String suffix : new String[]{"-wal", "-journal", "-shm"})
                new File(dir, "hanout.db" + suffix).delete();
            if (!tmp.renameTo(target)) {
                // rename over existing can fail on some filesystems
                target.delete();
                if (!tmp.renameTo(target)) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Apply a previewed restore: snapshot current data first, swap the
     *  file, reopen (migrations run), verify. Any failure rolls back to
     *  the pre-restore snapshot. Result.db is always usable. */
    public static RestoreResult applyRestore(Context ctx, Db current, Preview pv) {
        RestoreResult res = new RestoreResult();
        res.db = current;
        if (pv == null || pv.error != null || pv.dbFile == null) return res;
        File snap = snapshot(ctx, current, "before-restore");
        if (snap == null && !Db.corruptDetected)
            return res; // no snapshot, no destruction
        // Corrupt live DB: the quarantine copy is the snapshot; the
        // restore is the way out of the blocking screen.
        current.close();
        boolean swapped = swapDbFile(ctx, pv.dbFile);
        if (swapped) {
            try {
                Db fresh = new Db(ctx);
                fresh.getWritableDatabase(); // migrations run here
                fresh.counts();              // verify readable end to end
                Db.corruptDetected = false;
                Db.quarantinePath = "";
                res.db = fresh;
                res.ok = true;
                return res;
            } catch (Exception e) {
                // fall through to rollback
            }
        }
        // rollback to the pre-restore snapshot
        if (snap == null) return res;
        Preview back = preview(ctx, snap);
        if (back.error == null && swapDbFile(ctx, back.dbFile)) {
            try {
                Db restored = new Db(ctx);
                restored.getWritableDatabase();
                res.db = restored;
                return res;
            } catch (Exception ignored) {}
        }
        try {
            Db fallback = new Db(ctx);
            fallback.getWritableDatabase();
            res.db = fallback;
        } catch (Exception ignored) {}
        return res;
    }
}
