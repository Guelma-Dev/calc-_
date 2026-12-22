package dz.guelma.hanout;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/** Phase C: v6 migration (FK/CHECK/norm/cart/indexes), dirty-legacy
 *  skip, downgrade, corruption quarantine, persistent cart,
 *  normalized search, duplicate warning data, bounds, aggregates,
 *  visible-tab refresh, image cache rules, mandatory update sheet,
 *  privacy disclosure. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PhaseCTest {

    private Context ctx() { return RuntimeEnvironment.getApplication(); }

    private MainActivity launch() {
        ctx().deleteDatabase("hanout.db");
        Db.corruptDetected = false;
        Db.quarantinePath = "";
        ActivityController<MainActivity> c =
                Robolectric.buildActivity(MainActivity.class)
                        .create().start().resume();
        return c.get();
    }

    private static Object field(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static long scalar(SQLiteDatabase db, String sql) {
        Cursor c = db.rawQuery(sql, null);
        long v = c.moveToFirst() ? c.getLong(0) : -1;
        c.close();
        return v;
    }

    private static boolean indexExists(SQLiteDatabase db, String name) {
        return scalar(db, "SELECT COUNT(*) FROM sqlite_master"
                + " WHERE type='index' AND name='" + name + "'") > 0;
    }

    /** Build a v5 database file with clean data, then open via Db. */
    private Db openV5(boolean dirty) {
        ctx().deleteDatabase("hanout.db");
        File f = ctx().getDatabasePath("hanout.db");
        f.getParentFile().mkdirs();
        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(f, null);
        db.execSQL("CREATE TABLE products(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,barcode TEXT DEFAULT '',price INTEGER NOT NULL DEFAULT 0,cost INTEGER NOT NULL DEFAULT 0,stock INTEGER NOT NULL DEFAULT 0,category TEXT DEFAULT '',weight_based INTEGER NOT NULL DEFAULT 0,unit TEXT DEFAULT 'حبة',photo TEXT DEFAULT '',stock_tracked INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE customers(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,phone TEXT DEFAULT '',debt_limit INTEGER NOT NULL DEFAULT 0,archived INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE sales(id INTEGER PRIMARY KEY AUTOINCREMENT,ts INTEGER NOT NULL,total INTEGER NOT NULL,profit INTEGER NOT NULL DEFAULT 0,payment_type TEXT NOT NULL,customer_id INTEGER DEFAULT 0,customer_name TEXT DEFAULT '',cancelled INTEGER NOT NULL DEFAULT 0,cancelled_ts INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE sale_items(id INTEGER PRIMARY KEY AUTOINCREMENT,sale_id INTEGER NOT NULL,product_id INTEGER DEFAULT 0,name TEXT,qty INTEGER NOT NULL,price INTEGER NOT NULL,cost INTEGER NOT NULL DEFAULT 0,weight_based INTEGER NOT NULL DEFAULT 0,stock_tracked INTEGER NOT NULL DEFAULT 1)");
        db.execSQL("CREATE TABLE debt_entries(id INTEGER PRIMARY KEY AUTOINCREMENT,customer_id INTEGER NOT NULL,ts INTEGER NOT NULL,type TEXT NOT NULL,amount INTEGER NOT NULL,note TEXT DEFAULT '',sale_id INTEGER DEFAULT 0,kind TEXT DEFAULT '',reversed_of INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE UNIQUE INDEX idx_products_barcode_uq ON products(barcode) WHERE barcode<>''");
        ContentValues pv = new ContentValues();
        pv.put("name", "زبدة"); pv.put("barcode", "6130003000029");
        pv.put("price", 250); pv.put("cost", 200); pv.put("stock", 10);
        pv.put("category", "ألبان"); pv.put("stock_tracked", 1);
        long pid = db.insertOrThrow("products", null, pv);
        ContentValues cv = new ContentValues();
        cv.put("name", "أمين"); cv.put("phone", "0550123456");
        long cid = db.insertOrThrow("customers", null, cv);
        ContentValues sv = new ContentValues();
        sv.put("ts", System.currentTimeMillis()); sv.put("total", 500);
        sv.put("payment_type", "cash"); sv.put("customer_id", 0);
        long sid = db.insertOrThrow("sales", null, sv);
        ContentValues iv = new ContentValues();
        iv.put("sale_id", sid); iv.put("product_id", pid);
        iv.put("name", "زبدة"); iv.put("qty", 2); iv.put("price", 250);
        iv.put("cost", 200);
        db.insertOrThrow("sale_items", null, iv);
        ContentValues dv = new ContentValues();
        dv.put("customer_id", cid); dv.put("ts", System.currentTimeMillis());
        dv.put("type", "charge"); dv.put("amount", 500);
        dv.put("note", "قضية"); dv.put("sale_id", 0); dv.put("kind", "manual");
        dv.put("reversed_of", 0);
        db.insertOrThrow("debt_entries", null, dv);
        if (dirty) {
            // Orphan debt entry: customer deleted by a pre-guard version.
            ContentValues ov = new ContentValues();
            ov.put("customer_id", 9999);
            ov.put("ts", System.currentTimeMillis());
            ov.put("type", "charge"); ov.put("amount", 777);
            ov.put("note", "يتيم"); ov.put("sale_id", 0);
            ov.put("kind", "manual"); ov.put("reversed_of", 0);
            db.insertOrThrow("debt_entries", null, ov);
        }
        db.setVersion(5);
        db.close();
        Db helper = new Db(ctx());
        helper.getWritableDatabase();
        return helper;
    }

    @Test public void v6MigrationCleanGetsFkCheckNormIndexes() {
        Db db = openV5(false);
        SQLiteDatabase raw = db.getWritableDatabase();
        assertEquals(7, raw.getVersion()); // Phase D v7
        assertEquals("1", db.getMeta("fk_v6"));
        // sentinel 0 became NULL
        assertEquals(1, scalar(raw,
                "SELECT COUNT(*) FROM sales WHERE customer_id IS NULL"));
        assertEquals(1, scalar(raw,
                "SELECT COUNT(*) FROM debt_entries WHERE sale_id IS NULL"
                + " AND reversed_of IS NULL"));
        // norm backfilled + normalized search works on migrated data
        assertEquals(1, db.products("زبده", "").size());
        assertEquals(1, db.customers("امين").size());
        assertEquals(1, db.customers("0550").size());
        // indexes
        for (String idx : new String[]{"idx_sale_items_sale",
                "idx_sale_items_product", "idx_sales_customer",
                "idx_products_cat_name", "idx_products_name_norm",
                "idx_customers_name_norm", "idx_debt_reversed"}) {
            assertTrue(idx, indexExists(raw, idx));
        }
        // cart table exists
        assertEquals(1, scalar(raw, "SELECT COUNT(*) FROM sqlite_master"
                + " WHERE type='table' AND name='cart_lines'"));
        // FK enforced: orphan debt entry refused
        boolean threw = false;
        try {
            ContentValues v = new ContentValues();
            v.put("customer_id", 4242); v.put("ts", 1);
            v.put("type", "charge"); v.put("amount", 10);
            raw.insertOrThrow("debt_entries", null, v);
        } catch (Exception e) { threw = true; }
        assertTrue("FK blocks orphan", threw);
        // CHECK enforced: negative price / bad type refused
        threw = false;
        try {
            raw.execSQL("INSERT INTO products(name,price) VALUES('x',-5)");
        } catch (Exception e) { threw = true; }
        assertTrue("CHECK blocks negative price", threw);
        threw = false;
        try {
            raw.execSQL("INSERT INTO sales(ts,total,payment_type)"
                    + " VALUES(1,10,'card')");
        } catch (Exception e) { threw = true; }
        assertTrue("CHECK blocks bad payment_type", threw);
        // data intact
        assertEquals(500, db.totalDebt());
        assertEquals(1, db.owingCount());
        db.close();
    }

    @Test public void v6MigrationDirtyKeepsDataSkipsFk() {
        Db db = openV5(true);
        SQLiteDatabase raw = db.getWritableDatabase();
        assertEquals(7, raw.getVersion()); // Phase D v7
        assertEquals("0", db.getMeta("fk_v6"));
        // orphan row NOT deleted or rewritten
        assertEquals(1, scalar(raw, "SELECT COUNT(*) FROM debt_entries"
                + " WHERE customer_id=9999 AND amount=777"));
        assertEquals(2, scalar(raw, "SELECT COUNT(*) FROM debt_entries"));
        // norm + indexes + cart still applied
        assertEquals(1, db.products("زبده", "").size());
        assertTrue(indexExists(raw, "idx_sale_items_product"));
        assertEquals(500, db.totalDebt());
        db.close();
    }

    @Test public void downgradeDoesNotCrashOrWipe() {
        Db db = openV5(false);
        SQLiteDatabase raw = db.getWritableDatabase();
        raw.setVersion(99);
        db.close();
        Db again = new Db(ctx());
        SQLiteDatabase raw2 = again.getWritableDatabase(); // onDowngrade
        assertEquals(1, scalar(raw2, "SELECT COUNT(*) FROM products"));
        assertEquals(500, again.totalDebt());
        again.close();
    }

    @Test public void corruptDbQuarantinedNotDeleted() throws Exception {
        MainActivity a = launch();
        assertTrue(a.db.productCount() > 100);
        a.db.close();
        File f = ctx().getDatabasePath("hanout.db");
        // Smash the header + first pages: real corruption (NOTADB —
        // the error handler alone does not cover this path).
        FileOutputStream out = new FileOutputStream(f);
        byte[] junk = new byte[8192];
        Arrays.fill(junk, (byte) 0x5A);
        out.write(junk);
        out.close();
        Db.corruptDetected = false;
        Db.quarantinePath = "";
        ActivityController<MainActivity> c =
                Robolectric.buildActivity(MainActivity.class)
                        .create().start().resume();
        MainActivity blocked = c.get();
        assertTrue("flagged", Db.corruptDetected);
        assertTrue("original file not deleted", f.exists());
        assertFalse("quarantine copy saved", Db.quarantinePath.isEmpty());
        assertTrue(new File(Db.quarantinePath).exists());
        List<String> texts = new ArrayList<String>();
        collectTexts(blocked.getWindow().getDecorView(), texts);
        assertTrue("blocking screen with restore",
                texts.toString().contains("استرجع نسخة احتياطية"));
        Db.corruptDetected = false;
        Db.quarantinePath = "";
        ctx().deleteDatabase("hanout.db");
    }

    @Test public void persistentCartSurvivesRelaunch() {
        MainActivity a = launch();
        Db.Product p = a.db.products("", "").get(0);
        a.addToCart(p, 3);
        // Simulate process death: brand-new activity, same DB file.
        ActivityController<MainActivity> c2 =
                Robolectric.buildActivity(MainActivity.class)
                        .create().start().resume();
        MainActivity b = c2.get();
        assertEquals(1, b.cartLines().size());
        assertEquals(3, b.cartLines().get(0).qty);
        assertEquals(p.id, b.cartLines().get(0).product.id);
        // Completing the sale clears the persisted cart.
        b.completeSale("cash", 0, null, null);
        assertTrue(b.db.loadCart().isEmpty());
    }

    @Test public void normalizedSearchAndDuplicates() {
        MainActivity a = launch();
        Db.Product p = new Db.Product();
        p.name = "زبدة ڨاطو"; p.price = 100; p.category = "حلويات";
        assertTrue(a.db.saveProduct(p) > 0);
        assertEquals(1, a.db.products("زبده قاطو", "").size());
        assertTrue(a.db.products("حلويات", "").size() >= 1);
        long cid = a.db.addCustomer("أمين بن عمر", "0550123456", 0);
        assertTrue(cid > 0);
        assertEquals(1, a.db.customers("امين").size());
        assertEquals(1, a.db.customers("0550123").size());
        // duplicates by folded name and by phone
        assertEquals(1, a.db.findCustomerDuplicates(
                "امين بن عمر", "", 0).size());
        assertEquals(1, a.db.findCustomerDuplicates(
                "شخص آخر", "+213550123456", 0).size());
        assertEquals(0, a.db.findCustomerDuplicates(
                "أمين بن عمر", "0550123456", cid).size());
        // existingBarcodes batch
        Db.Product q = new Db.Product();
        q.name = "حليب"; q.price = 130; q.barcode = "6130003000029";
        assertTrue(a.db.saveProduct(q) > 0);
        assertTrue(a.db.existingBarcodes(
                Arrays.asList("6130003000029", "6139999999999"))
                .contains("6130003000029"));
        assertEquals(1, a.db.existingBarcodes(
                Arrays.asList("6130003000029", "6139999999999")).size());
    }

    @Test public void boundsAndInsertOrThrow() {
        MainActivity a = launch();
        Db.Product p = new Db.Product();
        p.name = "زيت"; p.price = 999999999L;
        assertEquals(-1, a.db.saveProduct(p));
        p.price = 650; p.cost = -1;
        assertEquals(-1, a.db.saveProduct(p));
        p.cost = 500;
        assertTrue(a.db.saveProduct(p) > 0);
        // absurd qty / total refused, cart-sale not recorded
        long before = a.db.counts().sales;
        assertEquals(-1, a.db.recordSale(Collections.singletonList(
                new Db.CartLine(p, 100001)), "cash", 0));
        assertEquals(before, a.db.counts().sales);
        long cid = a.db.addCustomer("زبون", "", 0);
        assertEquals(-1, a.db.addPayment(cid, 999999999L, "x"));
        assertEquals(-1, a.db.addCustomer("زبون2", "", 999999999L));
        // duplicate barcode insert path updates, never duplicates row
        Db.Product d1 = new Db.Product();
        d1.name = "أ"; d1.price = 10; d1.barcode = "6131111111111";
        long id1 = a.db.saveProduct(d1);
        Db.Product d2 = new Db.Product();
        d2.name = "ب"; d2.price = 20; d2.barcode = "6131111111111";
        long id2 = a.db.saveProduct(d2);
        assertEquals(id1, id2);
        assertEquals("ب", a.db.byBarcode("6131111111111").name);
    }

    @Test public void salesAggregatesCorrect() {
        MainActivity a = launch();
        Db.Product p = new Db.Product();
        p.name = "سكر"; p.price = 100; p.cost = 80; p.category = "t";
        a.db.saveProduct(p);
        Db.Product u = new Db.Product();
        u.name = "قهوة"; u.price = 200; u.cost = 0; u.category = "t";
        a.db.saveProduct(u);
        for (int i = 0; i < 5; i++) {
            assertTrue(a.db.recordSale(Arrays.asList(
                    new Db.CartLine(p, 2), new Db.CartLine(u, 1)),
                    "cash", 0) > 0);
        }
        List<Db.Sale> sales = a.db.salesBetween(0, Long.MAX_VALUE);
        assertEquals(5, sales.size());
        for (Db.Sale s : sales) {
            assertEquals(400, s.total);
            assertEquals(40, s.profit); // known-cost line only
            assertEquals(200, s.knownCostRevenue);
            assertTrue(s.profitPartial);
            assertTrue(s.itemsSummary.contains("سكر"));
            assertTrue(s.itemsSummary.contains("قهوة"));
        }
    }

    @Test public void refreshVisibleTabOnly() throws Exception {
        MainActivity a = launch();
        a.showTab(1);
        Object listBox = field(a.productsUi, "listBox");
        View firstRow = ((ViewGroup) listBox).getChildAt(0);
        a.showTab(0);
        a.refreshAll(); // POS visible: products page must not rebuild
        assertSame(firstRow, ((ViewGroup) listBox).getChildAt(0));
        // quick grid stays unbuilt while hidden
        Object quickGrid = field(a, "quickGrid");
        assertEquals(0, ((ViewGroup) quickGrid).getChildCount());
        a.openQuick(false);
        assertTrue(((ViewGroup) quickGrid).getChildCount() > 0);
    }

    @Test public void imageCacheRules() throws Exception {
        assertTrue(ImageLoader.isAllowedImageUrl(
                "https://images.openfoodfacts.org/images/products/x.jpg"));
        assertFalse(ImageLoader.isAllowedImageUrl(
                "http://images.openfoodfacts.org/x.jpg"));
        assertFalse(ImageLoader.isAllowedImageUrl(
                "https://tracker.example.com/x.jpg"));
        assertFalse(ImageLoader.isAllowedImageUrl(""));
        File dir = new File(ctx().getCacheDir(), "prune-test");
        dir.mkdirs();
        for (int i = 0; i < 5; i++) {
            File f = new File(dir, i + ".jpg");
            FileOutputStream o = new FileOutputStream(f);
            o.write(new byte[1000]);
            o.close();
            f.setLastModified(1000000L + i * 1000);
        }
        long left = ImageLoader.pruneDiskCache(dir, 2500);
        assertTrue(left <= 2500);
        assertFalse(new File(dir, "0.jpg").exists()); // oldest first
        assertTrue(new File(dir, "4.jpg").exists());
    }

    @Test public void mandatorySheetNotCancelableOptionalDefers()
            throws Exception {
        MainActivity a = launch();
        UpdateCheck.Info u = new UpdateCheck.Info();
        u.versionCode = 99; u.versionName = "9.9"; u.mandatory = true;
        u.size = 10; u.sha256 = "00";
        Method show = Updater.class.getDeclaredMethod(
                "showUpdate", MainActivity.class, UpdateCheck.Info.class);
        show.setAccessible(true);
        show.invoke(null, a, u);
        android.app.Dialog d = ShadowDialog.getLatestDialog();
        assertNotNull(d);
        Field cancelable = android.app.Dialog.class
                .getDeclaredField("mCancelable");
        cancelable.setAccessible(true);
        assertFalse("mandatory not cancelable",
                cancelable.getBoolean(d));
        d.dismiss();

        u.mandatory = false;
        show.invoke(null, a, u);
        d = ShadowDialog.getLatestDialog();
        assertTrue(cancelable.getBoolean(d));
        View later = findByText(d.getWindow().getDecorView(), "من بعد");
        assertNotNull(later);
        later.performClick();
        assertEquals(99, a.db.metaLong("update_deferred_code"));
        assertTrue(a.db.metaLong("update_deferred_until")
                > System.currentTimeMillis());
    }

    @Test public void privacyDisclosesBackupWhatsAppMlKit() {
        MainActivity a = launch();
        PrivacyUi.show(a);
        android.app.Dialog d = ShadowDialog.getLatestDialog();
        assertNotNull(d);
        List<String> texts = new ArrayList<String>();
        collectTexts(d.getWindow().getDecorView(), texts);
        String all = texts.toString();
        assertTrue(all.contains("Google"));
        assertTrue(all.contains("واتساب"));
        assertTrue(all.contains("ML Kit"));
        // explicit backup rules resources ship
        assertTrue(a.getResources().getIdentifier(
                "backup_rules", "xml", a.getPackageName()) != 0);
        assertTrue(a.getResources().getIdentifier(
                "data_extraction_rules", "xml", a.getPackageName()) != 0);
    }

    private static View findByText(View v, String exact) {
        if (v instanceof TextView
                && exact.equals(String.valueOf(((TextView) v).getText())))
            return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View hit = findByText(g.getChildAt(i), exact);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    private static void collectTexts(View v, List<String> out) {
        if (v instanceof TextView)
            out.add(String.valueOf(((TextView) v).getText()));
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++)
                collectTexts(g.getChildAt(i), out);
        }
    }
}
