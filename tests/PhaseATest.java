package dz.guelma.hanout;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;

import static org.junit.Assert.*;

/** Phase A (v1.5 audit criticals): backup/restore, destructive scopes,
 *  customer delete guard, correction paths, expected cash + day close,
 *  v3 -> v4 migration over v1.4.1 data. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PhaseATest {

    private Context ctx() { return RuntimeEnvironment.getApplication(); }

    private MainActivity launch() {
        ctx().deleteDatabase("hanout.db");
        ActivityController<MainActivity> c =
                Robolectric.buildActivity(MainActivity.class).create().start().resume();
        return c.get();
    }

    private Db.Product product(MainActivity a, String name, long price, long cost, long stock) {
        Db.Product p = new Db.Product();
        p.name = name; p.barcode = ""; p.price = price; p.cost = cost;
        p.stock = stock; p.stockTracked = true; p.category = "test";
        long id = a.db.saveProduct(p);
        assertTrue(id > 0);
        return a.db.byId(id);
    }

    @Test public void upgradeV3toV4KeepsData() {
        ctx().deleteDatabase("hanout.db");
        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(
                ctx().getDatabasePath("hanout.db"), null);
        db.execSQL("CREATE TABLE products(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,barcode TEXT DEFAULT '',price INTEGER NOT NULL DEFAULT 0,cost INTEGER NOT NULL DEFAULT 0,stock INTEGER NOT NULL DEFAULT 0,category TEXT DEFAULT '',weight_based INTEGER NOT NULL DEFAULT 0,unit TEXT DEFAULT 'حبة',photo TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE customers(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,phone TEXT DEFAULT '',debt_limit INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE sales(id INTEGER PRIMARY KEY AUTOINCREMENT,ts INTEGER NOT NULL,total INTEGER NOT NULL,profit INTEGER NOT NULL DEFAULT 0,payment_type TEXT NOT NULL,customer_id INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE sale_items(id INTEGER PRIMARY KEY AUTOINCREMENT,sale_id INTEGER NOT NULL,product_id INTEGER DEFAULT 0,name TEXT,qty INTEGER NOT NULL,price INTEGER NOT NULL,cost INTEGER NOT NULL DEFAULT 0,weight_based INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE debt_entries(id INTEGER PRIMARY KEY AUTOINCREMENT,customer_id INTEGER NOT NULL,ts INTEGER NOT NULL,type TEXT NOT NULL,amount INTEGER NOT NULL,note TEXT DEFAULT '',sale_id INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE off_cache(barcode TEXT PRIMARY KEY,name TEXT DEFAULT '',brand TEXT DEFAULT '',category TEXT DEFAULT '',quantity TEXT DEFAULT '',photo TEXT DEFAULT '',ts INTEGER NOT NULL DEFAULT 0)");
        ContentValues pv = new ContentValues();
        pv.put("name", "زيت"); pv.put("price", 650); pv.put("stock", 9);
        long pid = db.insert("products", null, pv);
        ContentValues cv = new ContentValues();
        cv.put("name", "زبون قديم"); cv.put("phone", "0555000000");
        long cid = db.insert("customers", null, cv);
        ContentValues sv = new ContentValues();
        sv.put("ts", System.currentTimeMillis()); sv.put("total", 1300);
        sv.put("payment_type", "debt"); sv.put("customer_id", cid);
        long sid = db.insert("sales", null, sv);
        ContentValues iv = new ContentValues();
        iv.put("sale_id", sid); iv.put("product_id", pid); iv.put("name", "زيت");
        iv.put("qty", 2); iv.put("price", 650); iv.put("cost", 500);
        db.insert("sale_items", null, iv);
        ContentValues dv = new ContentValues();
        dv.put("customer_id", cid); dv.put("ts", System.currentTimeMillis());
        dv.put("type", "charge"); dv.put("amount", 1300);
        dv.put("note", "زيت ×2"); dv.put("sale_id", sid);
        db.insert("debt_entries", null, dv);
        ContentValues pay = new ContentValues();
        pay.put("customer_id", cid); pay.put("ts", System.currentTimeMillis());
        pay.put("type", "payment"); pay.put("amount", 300);
        pay.put("note", "خلاص جزئي"); pay.put("sale_id", 0);
        db.insert("debt_entries", null, pay);
        db.setVersion(3);
        db.close();

        File preMigration = Backup.snapshotBeforeMigration(ctx());
        assertNotNull(preMigration);
        Backup.Preview pre = Backup.preview(ctx(), preMigration);
        assertNull(pre.error);
        assertEquals(3, pre.dbVersion);
        assertEquals(1000, pre.counts.totalDebt);

        Db fresh = new Db(ctx());
        fresh.getWritableDatabase();
        assertEquals(1000, fresh.customer(cid).balance);
        assertEquals("زبون قديم", fresh.saleById(sid).customerName);
        assertFalse(fresh.saleById(sid).cancelled);
        assertEquals("sale", fresh.ledger(cid).get(0).kind);
        assertEquals("payment", fresh.ledger(cid).get(1).kind);
        assertEquals(1, fresh.counts().customers);
        assertEquals(1000, fresh.counts().totalDebt);
        fresh.close();
    }

    @Test public void backupRoundTripAndPreview() throws Exception {
        MainActivity a = launch();
        long cid = a.db.addCustomer("أحمد", "0555111222", 0);
        assertTrue(a.db.addOpeningBalance(cid, 4000, "دفتر ورقي") > 0);
        assertTrue(a.db.addPayment(cid, 1500, "خلاص جزئي") > 0);
        Db.Product p = product(a, "سكر", 100, 80, 20);
        long saleId = a.db.recordSale(
                Collections.singletonList(new Db.CartLine(p, 3)), "debt", cid);
        assertTrue(saleId > 0);
        assertEquals(2800, a.db.customer(cid).balance);
        Db.Counts before = a.db.counts();

        File dir = new File(ctx().getCacheDir(), "test-backup");
        File zip = Backup.createBackupFile(ctx(), a.db, dir, "comptoir-backup-");
        assertNotNull(zip);
        Backup.Preview pv = Backup.preview(ctx(), zip);
        assertNull(pv.error);
        assertEquals(before.products, pv.counts.products);
        assertEquals(before.customers, pv.counts.customers);
        assertEquals(before.sales, pv.counts.sales);
        assertEquals(2800, pv.counts.totalDebt);

        a.db.wipeAll();
        assertEquals(0, a.db.counts().customers);
        assertEquals(0, a.db.totalDebt());

        Backup.RestoreResult res = Backup.applyRestore(ctx(), a.db, pv);
        assertTrue(res.ok);
        a.db = res.db;
        assertEquals(2800, a.db.customer(cid).balance);
        assertEquals(before.products, a.db.counts().products);
        assertEquals(17, a.db.byId(p.id).stock);
        assertEquals(3, a.db.ledger(cid).size());

        // corrupt / wrong file refused, live data untouched
        File junk = new File(dir, "junk.zip");
        FileOutputStream out = new FileOutputStream(junk);
        out.write("not a backup".getBytes("UTF-8"));
        out.close();
        Backup.Preview bad = Backup.preview(ctx(), junk);
        assertNotNull(bad.error);
        assertEquals(2800, a.db.customer(cid).balance);
    }

    @Test public void snapshotRotationKeepsSeven() throws Exception {
        MainActivity a = launch();
        for (int i = 0; i < 9; i++) {
            assertNotNull(Backup.snapshot(ctx(), a.db, "before-wipe"));
            Thread.sleep(5);
        }
        assertEquals(7, Backup.listSnapshots(ctx()).size());
    }

    @Test public void reseedProductsOnlyKeepsDebtAndSales() {
        MainActivity a = launch();
        long cid = a.db.addCustomer("خديجة", "", 0);
        a.db.addOpeningBalance(cid, 2000, "دين قديم");
        Db.Product p = product(a, "منتج خاص", 50, 30, 5);
        assertTrue(a.db.recordSale(
                Collections.singletonList(new Db.CartLine(p, 2)), "cash", 0) > 0);
        int n = a.db.reseedProducts();
        assertTrue(n > 50);
        assertNull(a.db.byId(p.id));
        assertEquals(2000, a.db.customer(cid).balance);
        assertEquals(1, a.db.counts().sales);
        assertEquals(1, a.db.counts().customers);
    }

    @Test public void customerDeleteGuardAndArchive() {
        MainActivity a = launch();
        long owing = a.db.addCustomer("مديون", "", 0);
        a.db.addOpeningBalance(owing, 900, "دين قديم");
        assertEquals(Db.DELETE_BLOCKED, a.db.deleteCustomer(owing));
        assertNotNull(a.db.customer(owing));
        assertEquals(900, a.db.customer(owing).balance);

        long credit = a.db.addCustomer("عندو عندنا", "", 0);
        a.db.addPayment(credit, 200, "دفع مسبق");
        assertEquals(Db.DELETE_BLOCKED, a.db.deleteCustomer(credit));

        // zero balance with history -> archive, history kept, list hides him
        a.db.addPayment(owing, 900, "خلّص كلش");
        assertEquals(Db.ARCHIVED, a.db.deleteCustomer(owing));
        assertNull(a.db.customer(owing));
        assertEquals(1, a.db.archivedCustomers().size());
        assertEquals(2, a.db.ledger(owing).size());
        assertTrue(a.db.unarchiveCustomer(owing));
        assertNotNull(a.db.customer(owing));

        long empty = a.db.addCustomer("فارغ", "", 0);
        assertEquals(Db.DELETED, a.db.deleteCustomer(empty));
        assertNull(a.db.customerAny(empty));
    }

    @Test public void correctionPathsReverseManualOpening() {
        MainActivity a = launch();
        long cid = a.db.addCustomer("يوسف", "", 0);
        assertTrue(a.db.addOpeningBalance(cid, 3000, "دفتر") > 0);
        long payId = a.db.addPayment(cid, 50000, "خلاص جزئي"); // extra zero typo
        assertEquals(-47000, a.db.customer(cid).balance);
        long revId = a.db.reverseEntry(payId, "صفر زايد");
        assertTrue(revId > 0);
        assertEquals(3000, a.db.customer(cid).balance);
        assertTrue(a.db.isReversed(payId));
        assertEquals(payId, a.db.debtEntry(revId).reversedOf);
        assertEquals(-1, a.db.reverseEntry(payId, "again"));   // double reverse
        assertEquals(-1, a.db.reverseEntry(revId, "again"));   // reverse a reversal

        assertTrue(a.db.addManualEntry(cid, true, 700, "سلف") > 0);
        assertEquals(3700, a.db.customer(cid).balance);
        assertTrue(a.db.addManualEntry(cid, false, 700, "رجّع السلف") > 0);
        assertEquals(3000, a.db.customer(cid).balance);

        // sale charge cannot be reversed directly — cancel the sale instead
        Db.Product p = product(a, "قهوة", 300, 200, 10);
        long saleId = a.db.recordSale(
                Collections.singletonList(new Db.CartLine(p, 1)), "debt", cid);
        long chargeId = -1;
        for (Db.DebtEntry e : a.db.ledger(cid)) if (e.saleId == saleId) chargeId = e.id;
        assertTrue(chargeId > 0);
        assertEquals(-1, a.db.reverseEntry(chargeId, "wrong"));
        assertEquals(3300, a.db.customer(cid).balance);
    }

    @Test public void cancelSaleReversesStockDebtProfit() {
        MainActivity a = launch();
        long cid = a.db.addCustomer("مريم", "", 0);
        Db.Product p = product(a, "حليب", 130, 100, 10);
        long saleId = a.db.recordSale(
                Collections.singletonList(new Db.CartLine(p, 4)), "debt", cid);
        assertEquals(6, a.db.byId(p.id).stock);
        assertEquals(520, a.db.customer(cid).balance);
        a.db.addPayment(cid, 200, "خلاص جزئي");
        assertEquals(320, a.db.customer(cid).balance);

        assertTrue(a.db.cancelSale(saleId));
        assertFalse(a.db.cancelSale(saleId)); // already cancelled
        assertEquals(10, a.db.byId(p.id).stock);
        // full charge reversed; the 200 already paid is now credit
        assertEquals(-200, a.db.customer(cid).balance);
        assertTrue(a.db.saleById(saleId).cancelled);
        // leaves totals / top products
        long since = Db.startOfToday();
        assertEquals(0, a.db.cashSalesBetween(since, since + 86400000L));
        assertTrue(a.db.topProducts(since, 5).isEmpty()
                || ((Long) a.db.topProducts(since, 5).get(0)[2]) == 0);
        // cancel reversal is not cash خلاص; the real 200 payment is
        assertEquals(200, a.db.debtPaymentsBetween(since, since + 86400000L));
    }

    @Test public void expectedCashAndDayCloseSaved() {
        MainActivity a = launch();
        long cid = a.db.addCustomer("عمر", "", 0);
        a.db.addOpeningBalance(cid, 5000, "دين قديم"); // not cash, not a sale
        Db.Product p = product(a, "خبز", 50, 30, 100);
        assertTrue(a.db.recordSale(
                Collections.singletonList(new Db.CartLine(p, 10)), "cash", 0) > 0);
        assertTrue(a.db.recordSale(
                Collections.singletonList(new Db.CartLine(p, 4)), "debt", cid) > 0);
        a.db.addPayment(cid, 1200, "خلاص جزئي");       // cash in today
        long manualPay = a.db.addManualEntry(cid, false, 300, "خلاص");
        assertTrue(manualPay > 0);                      // cash in today
        long typo = a.db.addPayment(cid, 9999, "خلاص جزئي");
        assertTrue(a.db.reverseEntry(typo, "غلطة") > 0); // no cash moves

        long since = Db.startOfToday();
        assertEquals(500, a.db.cashSalesBetween(since, since + 86400000L));
        assertEquals(1500, a.db.debtPaymentsBetween(since, since + 86400000L));

        Db.DayClose d = a.db.saveDayClose(since, 1900, 100);
        assertNotNull(d);
        assertEquals(500, d.cashSales);
        assertEquals(1500, d.debtPayments);
        assertEquals(1900, d.expected); // 500 + 1500 - 0 - 100
        assertEquals(0, d.diff);
        Db.DayClose saved = a.db.dayClose(since);
        assertNotNull(saved);
        assertEquals(1900, saved.counted);
        assertEquals(100, saved.expenses);

        // re-close updates, difference recorded
        Db.DayClose d2 = a.db.saveDayClose(since, 1850, 100);
        assertEquals(-50, d2.diff);
        assertEquals(1850, a.db.dayClose(since).counted);
    }

    @Test public void phaseAUiSheetsRender() {
        MainActivity a = launch();
        long cid = a.db.addCustomer("سارة", "0555000111", 0);
        a.db.addOpeningBalance(cid, 1000, "دين قديم");
        Db.Product p = product(a, "سكر", 100, 80, 20);
        long saleId = a.db.recordSale(
                Collections.singletonList(new Db.CartLine(p, 2)), "debt", cid);
        for (int i = 0; i < 5; i++) a.showTab(i);
        a.todayUi.refresh();
        Receipt.show(a, saleId);
        Receipt.confirmCancelSale(a, saleId);
        File zip = Backup.createBackupFile(ctx(), a.db,
                new File(ctx().getCacheDir(), "ui-backup"), "comptoir-backup-");
        assertNotNull(zip);
        a.showRestorePreview(Backup.preview(ctx(), zip));
        a.confirmDestructive("متأكد؟", "test", "امسح", new Runnable() {
            @Override public void run() {}
        });
        assertFalse(a.isFinishing());
    }

    @Test public void cashRefundFromYesterdaySaleCancelledToday() {
        MainActivity a = launch();
        Db.Product p = product(a, "زيت", 650, 500, 5);
        long saleId = a.db.recordSale(
                Collections.singletonList(new Db.CartLine(p, 1)), "cash", 0);
        long since = Db.startOfToday();
        // pretend the sale happened yesterday
        ContentValues v = new ContentValues();
        v.put("ts", since - 3600000L);
        a.db.getWritableDatabase().update("sales", v, "id=?",
                new String[]{String.valueOf(saleId)});
        assertTrue(a.db.cancelSale(saleId));
        assertEquals(650, a.db.cashRefundsBetween(since, since + 86400000L));
        assertEquals(0, a.db.cashSalesBetween(since, since + 86400000L));
        Db.DayClose d = a.db.saveDayClose(since, 0, 0);
        assertEquals(-650, d.expected);
        assertEquals(650, d.diff);
    }
}
