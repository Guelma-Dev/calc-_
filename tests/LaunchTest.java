package dz.guelma.hanout;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;

import static org.junit.Assert.*;

/** Launch regression: app must open fresh AND upgraded over v1.2 data
 *  (DB v2 -> v3 migration: photo column, barcode merge, demo cleanup). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LaunchTest {

    private Context ctx() { return RuntimeEnvironment.getApplication(); }

    @Test public void freshLaunchOpens() {
        ctx().deleteDatabase("hanout.db");
        ActivityController<MainActivity> c =
                Robolectric.buildActivity(MainActivity.class).create().start().resume();
        assertFalse(c.get().isFinishing());
        assertTrue("seeded products", c.get().db.productCount() > 50);
        c.pause().stop().destroy();
    }

    @Test public void upgradedLaunchOpensAndMigrates() {
        ctx().deleteDatabase("hanout.db");
        // --- build a v1.2-shaped DB (version 2, no photo column) ---
        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(
                ctx().getDatabasePath("hanout.db"), null);
        db.execSQL("CREATE TABLE products(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,barcode TEXT DEFAULT '',price INTEGER NOT NULL DEFAULT 0,cost INTEGER NOT NULL DEFAULT 0,stock INTEGER NOT NULL DEFAULT 0,category TEXT DEFAULT '',weight_based INTEGER NOT NULL DEFAULT 0,unit TEXT DEFAULT 'حبة')");
        db.execSQL("CREATE TABLE customers(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,phone TEXT DEFAULT '',debt_limit INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE sales(id INTEGER PRIMARY KEY AUTOINCREMENT,ts INTEGER NOT NULL,total INTEGER NOT NULL,profit INTEGER NOT NULL DEFAULT 0,payment_type TEXT NOT NULL,customer_id INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE sale_items(id INTEGER PRIMARY KEY AUTOINCREMENT,sale_id INTEGER NOT NULL,product_id INTEGER DEFAULT 0,name TEXT,qty INTEGER NOT NULL,price INTEGER NOT NULL,cost INTEGER NOT NULL DEFAULT 0,weight_based INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE debt_entries(id INTEGER PRIMARY KEY AUTOINCREMENT,customer_id INTEGER NOT NULL,ts INTEGER NOT NULL,type TEXT NOT NULL,amount INTEGER NOT NULL,note TEXT DEFAULT '',sale_id INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE off_cache(barcode TEXT PRIMARY KEY,name TEXT DEFAULT '',brand TEXT DEFAULT '',category TEXT DEFAULT '',quantity TEXT DEFAULT '',photo TEXT DEFAULT '',ts INTEGER NOT NULL DEFAULT 0)");
        // same product twice: UPC-12 spelling + EAN-13 spelling (owner's dup bug)
        insertProduct(db, "حليب كانديا", "012345678905", 130, 10);
        insertProduct(db, "حليب كانديا", "0012345678905", 130, 5);
        insertProduct(db, "منتج سجله أمس", "6130433000200", 250, 3);
        // untouched demo customer (exact seed) + a real customer
        long demo = insertCustomer(db, "أم أمين", "0661987654", 2000);
        debt(db, demo, "charge", 860, "بيض + جبن + خبز");
        debt(db, demo, "payment", 860, "خلّصت كلش");
        debt(db, demo, "charge", 475, "قهوة فاكتو + سكر");
        long real = insertCustomer(db, "زبون حقيقي", "0555000000", 5000);
        debt(db, real, "charge", 700, "قضية");
        db.setVersion(2);
        db.close();

        ActivityController<MainActivity> c =
                Robolectric.buildActivity(MainActivity.class).create().start().resume();
        MainActivity a = c.get();
        assertFalse(a.isFinishing());
        // migration ran: duplicates merged, stock summed, lookup works twice
        Db.Product p = a.db.byBarcode("012345678905");
        assertNotNull(p);
        assertEquals(15, p.stock);
        assertEquals(p.id, a.db.byBarcode("0012345678905").id);
        assertNotNull(a.db.byBarcode("6130433000200"));
        // demo removed, real customer + balance kept
        assertEquals(1, a.db.customers().size());
        assertEquals("زبون حقيقي", a.db.customers().get(0).name);
        assertEquals(700, a.db.customers().get(0).balance);
        Cursor v = a.db.getReadableDatabase().rawQuery("PRAGMA user_version", null);
        assertTrue(v.moveToFirst());
        assertEquals(Db.VERSION, v.getInt(0));
        v.close();
        c.pause().stop().destroy();
    }

    @Test public void statsTabsProfitHonestyAndPhotoBackfill() {
        ctx().deleteDatabase("hanout.db");
        ActivityController<MainActivity> c =
                Robolectric.buildActivity(MainActivity.class).create().start().resume();
        MainActivity a = c.get();
        // product registered before catalog images: photo empty
        Db.Product p = new Db.Product();
        p.name = "Fendjel"; p.barcode = "6135382000240";
        p.price = 40; p.cost = 0; p.stock = 10; p.stockTracked = true; p.category = "مشروبات";
        long pid = a.db.saveProduct(p);
        assertTrue(pid > 0);
        // catalog knows its image -> backfill heals it
        Catalog.Entry e = new Catalog.Entry();
        e.barcode = "6135382000240"; e.name = "Fendjel";
        e.photo = "https://images.openfoodfacts.org/x.jpg";
        e.finishNorm();
        Catalog.install(java.util.Collections.singletonList(e));
        a.db.backfillPhotos();
        assertFalse("photo healed from catalog", a.db.byId(pid).photo.isEmpty());
        // sale with unknown cost: profit 0, flagged partial (not 100%)
        Db.Product saved = a.db.byId(pid);
        long saleId = a.db.recordSale(
                java.util.Collections.singletonList(new Db.CartLine(saved, 2)), "cash", 0);
        assertTrue(saleId > 0);
        java.util.List<Db.Sale> sales = a.db.salesBetween(0, Long.MAX_VALUE);
        assertEquals(1, sales.size());
        assertEquals(80, sales.get(0).total);
        assertEquals(0, sales.get(0).profit);
        assertTrue(sales.get(0).profitPartial);
        assertEquals(0, sales.get(0).knownCostRevenue);
        // every tab opens, incl. new statistics
        for (int i = 0; i < 5; i++) a.showTab(i);
        assertFalse(a.isFinishing());
        c.pause().stop().destroy();
    }

    private void insertProduct(SQLiteDatabase db, String name, String barcode,
                               long price, long stock) {
        ContentValues v = new ContentValues();
        v.put("name", name); v.put("barcode", barcode);
        v.put("price", price); v.put("stock", stock);
        db.insert("products", null, v);
    }
    private long insertCustomer(SQLiteDatabase db, String name, String phone, long limit) {
        ContentValues v = new ContentValues();
        v.put("name", name); v.put("phone", phone); v.put("debt_limit", limit);
        return db.insert("customers", null, v);
    }
    private void debt(SQLiteDatabase db, long cust, String type, long amount, String note) {
        ContentValues v = new ContentValues();
        v.put("customer_id", cust); v.put("ts", System.currentTimeMillis());
        v.put("type", type); v.put("amount", amount); v.put("note", note);
        v.put("sale_id", 0);
        db.insert("debt_entries", null, v);
    }
}
