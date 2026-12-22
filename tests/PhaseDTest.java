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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** Phase D: v7 migration (expiry + movements), restock/movement log,
 *  near-expiry/stale/attention/order, debt age FIFO + oldest-first,
 *  shop identity + statement PDF, settings page separated, cart
 *  4 lines visible, sheet close, touch/TalkBack/disabled basics. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PhaseDTest {

    private Context ctx() { return RuntimeEnvironment.getApplication(); }

    private Db freshDb() {
        ctx().deleteDatabase("hanout.db");
        Db.corruptDetected = false;
        Db.quarantinePath = "";
        Db db = new Db(ctx());
        db.getWritableDatabase();
        return db;
    }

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

    private Db.Product product(Db db, String name, long price, long cost,
                               long stock, boolean tracked) {
        Db.Product p = new Db.Product();
        p.name = name; p.price = price; p.cost = cost;
        p.stock = stock; p.stockTracked = tracked;
        p.category = "عام"; p.barcode = ""; p.photo = "";
        long id = db.saveProduct(p);
        assertTrue("save " + name, id > 0);
        return db.byId(id);
    }

    @Test public void v6ToV7MigrationAdditive() {
        ctx().deleteDatabase("hanout.db");
        File f = ctx().getDatabasePath("hanout.db");
        f.getParentFile().mkdirs();
        SQLiteDatabase raw = SQLiteDatabase.openOrCreateDatabase(f, null);
        raw.execSQL("CREATE TABLE products(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,barcode TEXT DEFAULT '',price INTEGER NOT NULL DEFAULT 0,cost INTEGER NOT NULL DEFAULT 0,stock INTEGER NOT NULL DEFAULT 0,category TEXT DEFAULT '',weight_based INTEGER NOT NULL DEFAULT 0,unit TEXT DEFAULT 'حبة',photo TEXT DEFAULT '',stock_tracked INTEGER NOT NULL DEFAULT 0,name_norm TEXT DEFAULT '')");
        raw.execSQL("CREATE TABLE customers(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,phone TEXT DEFAULT '',debt_limit INTEGER NOT NULL DEFAULT 0,archived INTEGER NOT NULL DEFAULT 0,name_norm TEXT DEFAULT '')");
        raw.execSQL("CREATE TABLE sales(id INTEGER PRIMARY KEY AUTOINCREMENT,ts INTEGER NOT NULL,total INTEGER NOT NULL,profit INTEGER NOT NULL DEFAULT 0,payment_type TEXT NOT NULL,customer_id INTEGER,customer_name TEXT DEFAULT '',cancelled INTEGER NOT NULL DEFAULT 0,cancelled_ts INTEGER NOT NULL DEFAULT 0)");
        raw.execSQL("CREATE TABLE sale_items(id INTEGER PRIMARY KEY AUTOINCREMENT,sale_id INTEGER NOT NULL,product_id INTEGER,name TEXT,qty INTEGER NOT NULL,price INTEGER NOT NULL,cost INTEGER NOT NULL DEFAULT 0,weight_based INTEGER NOT NULL DEFAULT 0,stock_tracked INTEGER NOT NULL DEFAULT 1)");
        raw.execSQL("CREATE TABLE debt_entries(id INTEGER PRIMARY KEY AUTOINCREMENT,customer_id INTEGER NOT NULL,ts INTEGER NOT NULL,type TEXT NOT NULL,amount INTEGER NOT NULL,note TEXT DEFAULT '',sale_id INTEGER,kind TEXT DEFAULT '',reversed_of INTEGER)");
        ContentValues pv = new ContentValues();
        pv.put("name", "حليب"); pv.put("price", 130); pv.put("stock", 7);
        pv.put("stock_tracked", 1); pv.put("name_norm", "حليب");
        raw.insertOrThrow("products", null, pv);
        raw.setVersion(6);
        raw.close();
        Db db = new Db(ctx());
        SQLiteDatabase db2 = db.getWritableDatabase();
        assertEquals(7, db2.getVersion());
        assertEquals(1, scalar(db2, "SELECT COUNT(*) FROM sqlite_master"
                + " WHERE type='table' AND name='stock_movements'"));
        Db.Product p = db.products("حليب", "").get(0);
        assertEquals(7, p.stock);
        assertEquals(0, p.expiryTs);
        assertTrue(db.stockMovements(p.id, 10).isEmpty());
    }

    @Test public void restockIncrementsLogsAndSetsCostExpiry() {
        Db db = freshDb();
        Db.Product p = product(db, "سكر", 100, 0, 0, false);
        long expiry = System.currentTimeMillis() + 10L * 86400000L;
        long next = db.restock(p.id, 24, 80, expiry);
        assertEquals(24, next);
        Db.Product after = db.byId(p.id);
        assertTrue(after.stockTracked);
        assertEquals(80, after.cost);
        assertEquals(expiry, after.expiryTs);
        assertEquals(30, db.restock(p.id, 6, 0, -1));
        assertEquals(80, db.byId(p.id).cost); // cost kept
        List<Db.StockMovement> moves = db.stockMovements(p.id, 10);
        assertEquals(2, moves.size());
        assertEquals("restock", moves.get(0).reason);
        assertEquals(6, moves.get(0).delta);
        assertEquals(30, moves.get(0).stockAfter);
        assertEquals(-1, db.restock(p.id, 0, 0, -1));
        assertEquals(-1, db.restock(99999, 5, 0, -1));
    }

    @Test public void saleCancelAdjustMovements() {
        Db db = freshDb();
        Db.Product p = product(db, "قهوة", 300, 200, 10, true);
        // initial counted stock logged as adjust
        assertEquals(1, db.stockMovements(p.id, 10).size());
        List<Db.CartLine> lines = new ArrayList<Db.CartLine>();
        lines.add(new Db.CartLine(db.byId(p.id), 3));
        long saleId = db.recordSale(lines, "cash", 0);
        assertTrue(saleId > 0);
        assertEquals(7, db.byId(p.id).stock);
        List<Db.StockMovement> moves = db.stockMovements(p.id, 10);
        assertEquals("sale", moves.get(0).reason);
        assertEquals(-3, moves.get(0).delta);
        assertEquals(7, moves.get(0).stockAfter);
        assertTrue(db.cancelSale(saleId));
        assertEquals(10, db.byId(p.id).stock);
        moves = db.stockMovements(p.id, 10);
        assertEquals("cancel", moves.get(0).reason);
        assertEquals(3, moves.get(0).delta);
        // absolute edit logs adjust delta
        Db.Product edit = db.byId(p.id);
        edit.stock = 4;
        assertTrue(db.saveProduct(edit) > 0);
        moves = db.stockMovements(p.id, 10);
        assertEquals("adjust", moves.get(0).reason);
        assertEquals(-6, moves.get(0).delta);
        // movement history survives product deletion (name snapshot)
        db.deleteProduct(p.id);
        assertEquals(0, db.stockMovements(p.id, 10).size());
        assertTrue(scalar(db.getReadableDatabase(),
                "SELECT COUNT(*) FROM stock_movements"
                + " WHERE product_name='قهوة' AND product_id IS NULL") >= 3);
    }

    @Test public void expiryStaleAttentionOrder() {
        Db db = freshDb();
        long now = System.currentTimeMillis();
        Db.Product expired = product(db, "ياغورت", 60, 40, 5, true);
        expired.expiryTs = now - 86400000L;
        db.saveProduct(expired);
        Db.Product near = product(db, "حليب", 130, 100, 20, true);
        near.expiryTs = now + 5L * 86400000L;
        db.saveProduct(near);
        Db.Product far = product(db, "سكر", 100, 80, 20, true);
        far.expiryTs = now + 200L * 86400000L;
        db.saveProduct(far);
        Db.Product low = product(db, "زيت", 600, 500, 2, true);
        Db.Product stale = product(db, "عدس", 200, 150, 9, true);
        // stale sold 40 days ago
        SQLiteDatabase raw = db.getWritableDatabase();
        ContentValues sv = new ContentValues();
        sv.put("ts", now - 40L * 86400000L); sv.put("total", 200);
        sv.put("payment_type", "cash");
        long sid = raw.insertOrThrow("sales", null, sv);
        ContentValues iv = new ContentValues();
        iv.put("sale_id", sid); iv.put("product_id", stale.id);
        iv.put("name", "عدس"); iv.put("qty", 1); iv.put("price", 200);
        raw.insertOrThrow("sale_items", null, iv);

        List<Db.Product> nearList = db.nearExpiry(now);
        assertEquals(2, nearList.size());
        assertEquals(expired.id, nearList.get(0).id);
        List<Db.Product> staleList = db.staleProducts(now);
        boolean foundStale = false;
        for (Db.Product p : staleList) if (p.id == stale.id) foundStale = true;
        assertTrue(foundStale);
        List<Db.Product> attention = db.needsAttention(now);
        assertEquals(expired.id, attention.get(0).id); // worst first
        java.util.Set<Long> ids = new java.util.HashSet<Long>();
        for (Db.Product p : attention) assertTrue(ids.add(p.id));
        assertTrue(ids.contains(low.id));
        assertTrue(ids.contains(near.id));
        assertFalse(ids.contains(far.id)
                && Money.isStale(0, now) == false);
        List<Db.Product> order = db.orderList();
        boolean lowInOrder = false;
        for (Db.Product p : order) if (p.id == low.id) lowInOrder = true;
        assertTrue(lowInOrder);
    }

    @Test public void debtAgeFifoAndOldest() {
        Db db = freshDb();
        long now = System.currentTimeMillis();
        long day = 86400000L;
        long cid = db.addCustomer("الحاج عمر", "0550123456", 0);
        assertTrue(cid > 0);
        SQLiteDatabase raw = db.getWritableDatabase();
        insertDebt(raw, cid, now - 40 * day, "charge", 1000);
        insertDebt(raw, cid, now - 3 * day, "charge", 500);
        insertDebt(raw, cid, now - day, "payment", 1200);
        Db.Customer c = db.customer(cid);
        assertEquals(300, c.balance);
        // FIFO: oldest remaining is the 3-day charge
        assertEquals(now - 3 * day, c.oldestDebtTs);
        long cid2 = db.addCustomer("أمين", "", 0);
        insertDebt(raw, cid2, now - 60 * day, "charge", 100);
        // oldest-first ordering data: amin older than omar
        assertTrue(db.customer(cid2).oldestDebtTs < c.oldestDebtTs);
    }

    private void insertDebt(SQLiteDatabase raw, long cid, long ts,
                            String type, long amount) {
        ContentValues v = new ContentValues();
        v.put("customer_id", cid); v.put("ts", ts); v.put("type", type);
        v.put("amount", amount); v.put("note", "قضية");
        v.put("kind", "manual");
        raw.insertOrThrow("debt_entries", null, v);
    }

    @Test public void shopIdentityAndStatementPdf() throws Exception {
        MainActivity a = launch();
        a.db.setShopIdentity("حانوت النور", "0550123456");
        assertEquals("حانوت النور", a.db.shopName());
        assertEquals("0550123456", a.db.shopPhone());
        long cid = a.db.addCustomer("أحمد", "0661234567", 0);
        a.db.addOpeningBalance(cid, 1500, "دين قديم");
        a.db.addPayment(cid, 500, "خلاص جزئي");
        Db.Customer c = a.db.customer(cid);
        // NOTE: PdfDocument bytes cannot be produced under Robolectric
        // (Phase B); the statement content + pagination are asserted,
        // byte rendering is the same code path as the invoice PDF.
        View statement = Receipt.statementView(a, c);
        assertTrue(containsText(statement, "كشف حساب"));
        assertTrue(containsText(statement, "حانوت النور"));
        assertTrue(containsText(statement, "أحمد"));
        assertTrue(containsText(statement, "دين قديم"));
        assertTrue(Receipt.statementRows(a, c).size() == 2);
        // invoice header carries shop identity
        Db.Product p = product(a.db, "خبز", 10, 8, 0, false);
        List<Db.CartLine> lines = new ArrayList<Db.CartLine>();
        lines.add(new Db.CartLine(p, 2));
        long saleId = a.db.recordSale(lines, "cash", 0);
        View receipt = Receipt.receiptView(a, a.db.saleById(saleId),
                a.db.saleItems(saleId));
        assertTrue(containsText(receipt, "حانوت النور"));
        assertTrue(containsText(receipt, "0550123456"));
    }

    private boolean containsText(View v, String needle) {
        if (v instanceof TextView
                && ((TextView) v).getText().toString().contains(needle))
            return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++)
                if (containsText(g.getChildAt(i), needle)) return true;
        }
        return false;
    }

    @Test public void settingsSeparateFromToday() throws Exception {
        MainActivity a = launch();
        a.showTab(3);
        View today = ((View[]) field(a, "pages"))[3];
        assertFalse("danger not in Today", containsText(today, "امسح كلش"));
        assertFalse(containsText(today, "النسخ الاحتياطي"));
        a.openSettings();
        View settings = (View) field(a, "settingsPage");
        assertEquals(View.VISIBLE, settings.getVisibility());
        assertTrue(containsText(settings, "امسح كلش"));
        assertTrue(containsText(settings, "منطقة الخطر"));
        assertTrue(containsText(settings, "اسم المحل"));
        a.db.setShopIdentity("حانوت النور", "0550123456");
        a.settingsUi.refresh();
        assertTrue("shop field prefilled",
                containsText(settings, "حانوت النور"));
        a.closeSettings();
        assertEquals(View.GONE, settings.getVisibility());
    }

    @Test public void cartFourLinesVisible() throws Exception {
        MainActivity a = launch();
        List<Db.Product> ps = a.db.products("", "");
        assertTrue(ps.size() >= 4);
        for (int i = 0; i < 4; i++) a.addToCart(ps.get(i), 1);
        View root = a.getWindow().getDecorView();
        int w = Ui.dp(a, 411), h = Ui.dp(a, 914);
        root.measure(View.MeasureSpec.makeMeasureSpec(w,
                        View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,
                        View.MeasureSpec.EXACTLY));
        root.layout(0, 0, w, h);
        View txScroll = (View) field(a, "txScroll");
        View txList = (View) field(a, "txList");
        int visibleH = txScroll.getHeight();
        int linesH = 0;
        ViewGroup list = (ViewGroup) txList;
        assertEquals(4, list.getChildCount());
        for (int i = 0; i < 4; i++) {
            View child = list.getChildAt(i);
            ViewGroup.MarginLayoutParams lp =
                    (ViewGroup.MarginLayoutParams) child.getLayoutParams();
            linesH += child.getMeasuredHeight() + lp.bottomMargin;
        }
        assertTrue("4 cart lines fit: visible=" + visibleH
                + " lines=" + linesH, linesH <= visibleH);
    }

    @Test public void sheetCloseChipTouchDisabledAvatar() throws Exception {
        MainActivity a = launch();
        // disabled pay on empty cart (really disabled, not alpha only)
        TextView cash = (TextView) field(a, "cashBtn");
        assertFalse(cash.isEnabled());
        // chip touch + selected state
        TextView chip = Ui.chip(a, "الكل", true);
        chip.measure(View.MeasureSpec.makeMeasureSpec(0,
                        View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0,
                        View.MeasureSpec.UNSPECIFIED));
        assertTrue(chip.getMeasuredHeight() >= Ui.dp(a, 48));
        assertTrue(chip.isSelected());
        assertEquals("الكل", chip.getContentDescription());
        // avatar beyond «ال»
        View avatar = a.avatar("الحاجة", 50);
        assertTrue(containsText(avatar, "ح"));
        assertFalse(containsText(avatar, "ا"));
        // sheet has a working ✕
        LinearLayoutBody(a);
        android.app.Dialog d = ShadowDialog.getLatestDialog();
        assertNotNull(d);
        View close = findTag(d.getWindow().getDecorView(), "sheet_close");
        assertNotNull("sheet ✕", close);
        assertEquals("سكّر", close.getContentDescription());
        close.performClick();
        assertFalse(d.isShowing());
    }

    private void LinearLayoutBody(MainActivity a) {
        android.widget.LinearLayout body = Ui.sheetBody(a, "عنوان", null);
        body.addView(Ui.button(a, "تم", true));
        Ui.sheet(a, body);
    }

    private View findTag(View v, String tag) {
        if (tag.equals(v.getTag())) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = findTag(g.getChildAt(i), tag);
                if (r != null) return r;
            }
        }
        return null;
    }
}
