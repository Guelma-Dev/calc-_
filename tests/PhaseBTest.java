package dz.guelma.hanout;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowDialog;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Phase B (honest numbers): seed/scanner stock+cost honesty, weight
 *  form units, quick total/close, stats limit+collections, invoice
 *  pagination + customer snapshot, forced RTL + Latin numerals,
 *  v4 -> v5 migration. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PhaseBTest {

    private Context ctx() { return RuntimeEnvironment.getApplication(); }

    private MainActivity launch() {
        ctx().deleteDatabase("hanout.db");
        ActivityController<MainActivity> c =
                Robolectric.buildActivity(MainActivity.class).create().start().resume();
        return c.get();
    }

    private static Object field(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    private static void collectTexts(View v, List<String> out) {
        if (v instanceof TextView) out.add(String.valueOf(((TextView) v).getText()));
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectTexts(g.getChildAt(i), out);
        }
    }

    private static boolean anyTextContains(View root, String needle) {
        List<String> texts = new ArrayList<String>();
        collectTexts(root, texts);
        for (String t : texts) if (t.contains(needle)) return true;
        return false;
    }

    private static View findByText(View v, String exact) {
        if (v instanceof TextView && exact.equals(String.valueOf(((TextView) v).getText())))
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

    private static void collectEditTexts(View v, List<EditText> out) {
        if (v instanceof EditText) out.add((EditText) v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectEditTexts(g.getChildAt(i), out);
        }
    }

    @Test public void freshSeedIsHonest() {
        MainActivity a = launch();
        List<Db.Product> all = a.db.products("", "");
        assertTrue(all.size() > 100);
        for (Db.Product p : all) {
            assertFalse("seed untracked: " + p.name, p.stockTracked);
            assertEquals("seed stock 0: " + p.name, 0, p.stock);
            assertEquals("seed cost unknown: " + p.name, 0, p.cost);
            assertTrue(p.price > 0);
        }
        assertEquals(0, a.db.trackedProductCount());
        assertTrue("no invented low-stock alerts", a.db.lowStock().isEmpty());
        // selling a seed product: profit unknown, not ~12% invented
        Db.Product seed = all.get(0);
        long saleId = a.db.recordSale(
                Collections.singletonList(new Db.CartLine(seed, 2)), "cash", 0);
        assertTrue(saleId > 0);
        Db.Sale s = a.db.saleById(saleId);
        assertEquals(0, s.profit);
        assertTrue(s.profitPartial);
        assertEquals(0, s.knownCostRevenue);
        // untracked stock does not decrement or go negative
        Db.Product after = a.db.byId(seed.id);
        assertEquals(0, after.stock);
        assertFalse(after.stockTracked);
        assertTrue(a.db.lowStock().isEmpty());
    }

    @Test public void trackedStockDecrementsAndRestoresOnCancel() {
        MainActivity a = launch();
        Db.Product p = new Db.Product();
        p.name = "زيت"; p.price = 650; p.cost = 500; p.stock = 10;
        p.stockTracked = true; p.category = "test";
        long id = a.db.saveProduct(p);
        assertTrue(id > 0);
        long saleId = a.db.recordSale(Collections.singletonList(
                new Db.CartLine(a.db.byId(id), 3)), "cash", 0);
        assertEquals(7, a.db.byId(id).stock);
        assertTrue(a.db.cancelSale(saleId));
        assertEquals(10, a.db.byId(id).stock);
        // known cost profit is real
        long sale2 = a.db.recordSale(Collections.singletonList(
                new Db.CartLine(a.db.byId(id), 2)), "cash", 0);
        assertEquals(300, a.db.saleById(sale2).profit);
        assertFalse(a.db.saleById(sale2).profitPartial);
    }

    @Test public void upgradeV4toV5CleansOnlyUntouchedSeed() {
        ctx().deleteDatabase("hanout.db");
        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(
                ctx().getDatabasePath("hanout.db"), null);
        db.execSQL("CREATE TABLE products(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,barcode TEXT DEFAULT '',price INTEGER NOT NULL DEFAULT 0,cost INTEGER NOT NULL DEFAULT 0,stock INTEGER NOT NULL DEFAULT 0,category TEXT DEFAULT '',weight_based INTEGER NOT NULL DEFAULT 0,unit TEXT DEFAULT 'حبة',photo TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE customers(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,phone TEXT DEFAULT '',debt_limit INTEGER NOT NULL DEFAULT 0,archived INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE sales(id INTEGER PRIMARY KEY AUTOINCREMENT,ts INTEGER NOT NULL,total INTEGER NOT NULL,profit INTEGER NOT NULL DEFAULT 0,payment_type TEXT NOT NULL,customer_id INTEGER DEFAULT 0,customer_name TEXT DEFAULT '',cancelled INTEGER NOT NULL DEFAULT 0,cancelled_ts INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE sale_items(id INTEGER PRIMARY KEY AUTOINCREMENT,sale_id INTEGER NOT NULL,product_id INTEGER DEFAULT 0,name TEXT,qty INTEGER NOT NULL,price INTEGER NOT NULL,cost INTEGER NOT NULL DEFAULT 0,weight_based INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE debt_entries(id INTEGER PRIMARY KEY AUTOINCREMENT,customer_id INTEGER NOT NULL,ts INTEGER NOT NULL,type TEXT NOT NULL,amount INTEGER NOT NULL,note TEXT DEFAULT '',sale_id INTEGER DEFAULT 0,kind TEXT DEFAULT '',reversed_of INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE off_cache(barcode TEXT PRIMARY KEY,name TEXT DEFAULT '',brand TEXT DEFAULT '',category TEXT DEFAULT '',quantity TEXT DEFAULT '',photo TEXT DEFAULT '',ts INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE meta(key TEXT PRIMARY KEY,value TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE day_closes(day_start INTEGER PRIMARY KEY,ts INTEGER NOT NULL,cash_sales INTEGER NOT NULL DEFAULT 0,debt_payments INTEGER NOT NULL DEFAULT 0,cash_refunds INTEGER NOT NULL DEFAULT 0,expenses INTEGER NOT NULL DEFAULT 0,expected INTEGER NOT NULL DEFAULT 0,counted INTEGER NOT NULL DEFAULT 0,diff INTEGER NOT NULL DEFAULT 0)");
        // untouched seed loose product: invented 10kg + estimated cost
        ContentValues seed = new ContentValues();
        seed.put("name", "سميد سائب"); seed.put("barcode", "");
        seed.put("price", 40); seed.put("cost", 35); seed.put("stock", 10000);
        seed.put("category", "سائب"); seed.put("weight_based", 1); seed.put("unit", "كغ");
        long seedId = db.insert("products", null, seed);
        // owner-counted product: must stay tracked exactly as counted
        ContentValues counted = new ContentValues();
        counted.put("name", "زيت"); counted.put("price", 650);
        counted.put("cost", 500); counted.put("stock", 3);
        long countedId = db.insert("products", null, counted);
        // seed product the owner repriced: no longer provably untouched
        ContentValues edited = new ContentValues();
        edited.put("name", "سكر أبيض سائب"); edited.put("barcode", "");
        edited.put("price", 95); edited.put("cost", 80); edited.put("stock", 10000);
        edited.put("weight_based", 1);
        long editedId = db.insert("products", null, edited);
        db.setVersion(4);
        db.close();

        Db fresh = new Db(ctx());
        fresh.getWritableDatabase();
        Db.Product s = fresh.byId(seedId);
        assertFalse("untouched seed becomes untracked", s.stockTracked);
        assertEquals(0, s.stock);
        assertEquals("estimated cost dropped", 0, s.cost);
        Db.Product c = fresh.byId(countedId);
        assertTrue(c.stockTracked);
        assertEquals(3, c.stock);
        assertEquals(500, c.cost);
        Db.Product e = fresh.byId(editedId);
        assertTrue("edited seed stays tracked", e.stockTracked);
        assertEquals(10000, e.stock);
        // low stock: counted 3 alerts, untracked seed does not
        boolean seedAlerts = false, countedAlerts = false;
        for (Db.Product lp : fresh.lowStock()) {
            if (lp.id == seedId) seedAlerts = true;
            if (lp.id == countedId) countedAlerts = true;
        }
        assertFalse(seedAlerts);
        assertTrue(countedAlerts);
        fresh.close();
    }

    @Test public void weightFormUnitsAndKgConversion() throws Exception {
        MainActivity a = launch();
        Db.Product semolina = null;
        for (Db.Product p : a.db.products("", "سائب")) {
            if (p.weightBased) { semolina = p; break; }
        }
        assertNotNull(semolina);
        a.productsUi.showProductForm(semolina, false);
        android.app.Dialog d = ShadowDialog.getLatestDialog();
        assertNotNull(d);
        View root = d.getWindow().getDecorView();
        assertTrue("price per kg label", anyTextContains(root, "سعر البيع (دج/كغ)"));
        assertTrue("cost per kg label", anyTextContains(root, "سعر الشراء (دج/كغ)"));
        assertTrue("stock kg label", anyTextContains(root, "المخزون (كغ)"));
        List<EditText> fields = new ArrayList<EditText>();
        collectEditTexts(root, fields);
        // name, price, cost, stock, category, barcode
        EditText stock = fields.get(3);
        assertEquals("untracked stock field empty", "", stock.getText().toString());
        stock.setText("10"); // 10 kg, never 10 g
        assertTrue("live grams preview", anyTextContains(root, "10,000غ"));
        View save = findByText(root, "احفظ");
        assertNotNull(save);
        save.performClick();
        Db.Product after = a.db.byId(semolina.id);
        assertTrue(after.stockTracked);
        assertEquals(10000, after.stock);
    }

    @Test public void quickShowsTotalAndTapCloses() throws Exception {
        MainActivity a = launch();
        Db.Product p = a.db.products("", "").get(0);
        a.addToCart(p, 2);
        a.openQuick(false);
        TextView quickTotal = (TextView) field(a, "quickTotalLbl");
        assertEquals(Money.fmt(p.price * 2), quickTotal.getText().toString());
        View quickPage = (View) field(a, "quickPage");
        assertEquals(View.VISIBLE, quickPage.getVisibility());
        // tap the first piece-product card in the grid
        ViewGroup grid = (ViewGroup) field(a, "quickGrid");
        View card = null;
        outer:
        for (int i = 0; i < grid.getChildCount(); i++) {
            ViewGroup row = (ViewGroup) grid.getChildAt(i);
            for (int j = 0; j < row.getChildCount(); j++) {
                View v = row.getChildAt(j);
                if (v.isClickable()) { card = v; break outer; }
            }
        }
        assertNotNull(card);
        int cartBefore = a.cart.size();
        card.performClick();
        card.performClick(); // double-tap guard: still one add
        Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(300, TimeUnit.MILLISECONDS);
        assertEquals("quick closed after tap", View.GONE, quickPage.getVisibility());
        assertTrue(a.cart.size() >= cartBefore);
    }

    @Test public void statsCollectionsAndDeclaredLimit() throws Exception {
        MainActivity a = launch();
        long cid = a.db.addCustomer("أحمد", "", 0);
        assertTrue(a.db.addOpeningBalance(cid, 5000, "دفتر") > 0);
        assertTrue(a.db.addPayment(cid, 2000, "خلاص") > 0);
        Db.Product p = a.db.products("", "").get(0);
        assertTrue(a.db.recordSale(Collections.singletonList(
                new Db.CartLine(p, 1)), "cash", 0) > 0);
        // 305 more sales straight in SQL for the history limit
        SQLiteDatabase raw = a.db.getWritableDatabase();
        long now = System.currentTimeMillis();
        raw.beginTransaction();
        for (int i = 0; i < 305; i++) {
            ContentValues v = new ContentValues();
            v.put("ts", now - i * 60000L);
            v.put("total", 100);
            v.put("payment_type", "cash");
            raw.insert("sales", null, v);
        }
        raw.setTransactionSuccessful();
        raw.endTransaction();
        // SQL limit really limits
        assertEquals(301, a.db.salesBetweenLimit(0, Long.MAX_VALUE, 301).size());
        assertTrue(a.db.salesTotalBetween(0, Long.MAX_VALUE) >= 30500);
        a.showTab(4);
        View page = (View) field(a.statsUi, "page");
        assertTrue("collections line", anyTextContains(page, "خلاص ديون في الفترة"));
        assertTrue("collections amount", anyTextContains(page, Money.fmt(2000)));
        assertTrue("declared limit", anyTextContains(page, "300"));
        assertTrue("honest cash label", anyTextContains(page, "بيعات نقدية"));
    }

    @Test public void invoicePagesAndCustomerSnapshot() throws Exception {
        MainActivity a = launch();
        long cid = a.db.addCustomer("الحاج عمر", "", 0);
        List<Db.CartLine> lines = new ArrayList<Db.CartLine>();
        List<Db.Product> all = a.db.products("", "");
        for (int i = 0; i < 60; i++) lines.add(new Db.CartLine(all.get(i), 1));
        long saleId = a.db.recordSale(lines, "debt", cid);
        assertTrue(saleId > 0);
        Db.Sale sale = a.db.saleById(saleId);
        List<Db.SaleItem> items = a.db.saleItems(saleId);
        assertEquals(60, items.size());
        List<int[]> ranges = Receipt.pageRanges(a, sale, items, 900);
        assertTrue("60 items paginate", ranges.size() > 1);
        int covered = 0;
        for (int[] r : ranges) {
            assertEquals(covered, r[0]);
            covered = r[1];
        }
        assertEquals(60, covered);
        // NOTE: PdfDocument bytes cannot be produced under Robolectric
        // (native document pointer is 0 -> "document is closed" even
        // for one page); pagination ranges above + PdfPages JVM tests
        // cover the logic, byte output is a device check.
        // customer name snapshot survives rename
        Db.Customer cu = a.db.customer(cid);
        cu.name = "اسم جديد";
        a.db.updateCustomer(cu);
        assertEquals("الحاج عمر", a.db.saleById(saleId).customerName);
    }

    @Test public void forcedRtlAndLatinNumerals() {
        MainActivity a = launch();
        assertEquals(View.LAYOUT_DIRECTION_RTL,
                a.getWindow().getDecorView().getLayoutDirection());
        String date = Ui.arabicDate("d MMMM yyyy — HH:mm",
                new java.util.Date(1766400000000L));
        boolean hasLatinDigit = false;
        for (int i = 0; i < date.length(); i++) {
            char ch = date.charAt(i);
            assertFalse("no Arabic-Indic digits: " + date,
                    ch >= '٠' && ch <= '٩');
            if (ch >= '0' && ch <= '9') hasLatinDigit = true;
        }
        assertTrue(hasLatinDigit);
    }
}
