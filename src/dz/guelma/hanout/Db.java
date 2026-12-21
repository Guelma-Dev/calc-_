package dz.guelma.hanout;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Offline-first SQLite store. Money = integer DZD.
 *  Weight items: stock/qty in grams, price/cost per kg. */
public class Db extends SQLiteOpenHelper {
    private final Context ctx;

    public Db(Context c) {
        super(c, "hanout.db", null, 3);
        ctx = c.getApplicationContext();
    }

    // ---------- models ----------
    public static class Product {
        public long id; public String name, barcode, category, unit, photo = "";
        public long price, cost, stock; public boolean weightBased;
    }
    public static class Customer {
        public long id; public String name, phone; public long debtLimit, balance, lastTs;
    }
    public static class Sale {
        public long id, ts, total, profit; public String paymentType, customerName;
        public long customerId; public String itemsSummary;
        /** Revenue from items whose purchase cost is known; profit is
         *  computed from those only. profitPartial = some cost unknown. */
        public long knownCostRevenue; public boolean profitPartial;
    }
    public static class DebtEntry {
        public long id, customerId, ts, amount, saleId; public String type, note;
    }
    public static class CartLine {
        public Product product; public long qty; // pieces or grams
        public CartLine(Product p, long q) { product = p; qty = q; }
        public long total() { return Money.lineTotal(product.price, qty, product.weightBased); }
        public long profit() { return Money.lineProfit(product.price, product.cost, qty, product.weightBased); }
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE products(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,barcode TEXT DEFAULT '',price INTEGER NOT NULL DEFAULT 0,cost INTEGER NOT NULL DEFAULT 0,stock INTEGER NOT NULL DEFAULT 0,category TEXT DEFAULT '',weight_based INTEGER NOT NULL DEFAULT 0,unit TEXT DEFAULT 'حبة',photo TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE customers(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,phone TEXT DEFAULT '',debt_limit INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE sales(id INTEGER PRIMARY KEY AUTOINCREMENT,ts INTEGER NOT NULL,total INTEGER NOT NULL,profit INTEGER NOT NULL DEFAULT 0,payment_type TEXT NOT NULL,customer_id INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE sale_items(id INTEGER PRIMARY KEY AUTOINCREMENT,sale_id INTEGER NOT NULL,product_id INTEGER DEFAULT 0,name TEXT,qty INTEGER NOT NULL,price INTEGER NOT NULL,cost INTEGER NOT NULL DEFAULT 0,weight_based INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE debt_entries(id INTEGER PRIMARY KEY AUTOINCREMENT,customer_id INTEGER NOT NULL,ts INTEGER NOT NULL,type TEXT NOT NULL,amount INTEGER NOT NULL,note TEXT DEFAULT '',sale_id INTEGER DEFAULT 0)");
        db.execSQL("CREATE UNIQUE INDEX idx_products_barcode_uq ON products(barcode) WHERE barcode<>''");
        db.execSQL("CREATE INDEX idx_debt_customer ON debt_entries(customer_id,ts)");
        db.execSQL("CREATE INDEX idx_sales_ts ON sales(ts)");
        createOffCache(db);
        seed(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int o, int n) {
        if (o < 2) createOffCache(db);
        if (o < 3) {
            try { db.execSQL("ALTER TABLE products ADD COLUMN photo TEXT DEFAULT ''"); }
            catch (Exception e) { /* column may already exist */ }
            canonicalizeAndMerge(db);
            removeUntouchedDemoCustomers(db);
            try {
                db.execSQL("DROP INDEX IF EXISTS idx_products_barcode");
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_products_barcode_uq "
                        + "ON products(barcode) WHERE barcode<>''");
            } catch (Exception e) { /* merge above should prevent this */ }
        }
    }

    /** v3 migration: canonicalize every barcode; merge rows that collide
     *  (keeper = priced/stocked/oldest, stock summed, sale_items repointed).
     *  No row with a distinct barcode is ever deleted. */
    private void canonicalizeAndMerge(SQLiteDatabase db) {
        java.util.Map<String, java.util.List<long[]>> groups =
                new java.util.LinkedHashMap<String, java.util.List<long[]>>();
        Cursor c = db.rawQuery("SELECT id,barcode,price,stock FROM products", null);
        while (c.moveToNext()) {
            String canon = Barcodes.canonical(nz(c.getString(1)));
            if (canon.isEmpty()) continue;
            java.util.List<long[]> g = groups.get(canon);
            if (g == null) { g = new java.util.ArrayList<long[]>(); groups.put(canon, g); }
            g.add(new long[]{c.getLong(0), c.getLong(2), c.getLong(3)});
        }
        c.close();
        db.beginTransaction();
        try {
            for (java.util.Map.Entry<String, java.util.List<long[]>> e : groups.entrySet()) {
                java.util.List<long[]> rows = e.getValue();
                long[] ids = new long[rows.size()], prices = new long[rows.size()],
                       stocks = new long[rows.size()];
                long totalStock = 0;
                for (int i = 0; i < rows.size(); i++) {
                    ids[i] = rows.get(i)[0]; prices[i] = rows.get(i)[1];
                    stocks[i] = rows.get(i)[2]; totalStock += stocks[i];
                }
                long keeper = ids[ScanLogic.keeperIndex(ids, prices, stocks)];
                for (long id : ids) {
                    if (id == keeper) continue;
                    db.execSQL("UPDATE sale_items SET product_id=? WHERE product_id=?",
                            new Object[]{keeper, id});
                    db.delete("products", "id=?", new String[]{String.valueOf(id)});
                }
                ContentValues v = new ContentValues();
                v.put("barcode", e.getKey());
                if (rows.size() > 1) v.put("stock", totalStock);
                db.update("products", v, "id=?", new String[]{String.valueOf(keeper)});
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    /** Delete a seeded demo customer ONLY when it is provably untouched:
     *  exact seed name+phone+limit, exact seed ledger (type/amount/note,
     *  sale_id=0), and no sale references it. Anything else is kept. */
    private void removeUntouchedDemoCustomers(SQLiteDatabase db) {
        Object[][] demo = {
            {"عمي الحاج محمد", "0550123456", 3000L, new Object[][]{
                {"charge", 1250L, "زيت 5ل + سكر + قهوة"},
                {"payment", 500L, "خلاص جزئي"},
                {"charge", 640L, "سميد + عدس + طماطم مصبرة"}}},
            {"أم أمين", "0661987654", 2000L, new Object[][]{
                {"charge", 860L, "بيض + جبن + خبز"},
                {"payment", 860L, "خلّصت كلش"},
                {"charge", 475L, "قهوة فاكتو + سكر"}}},
            {"خديجة بن عمر", "", 5000L, new Object[][]{
                {"charge", 2100L, "قضية الأسبوع"},
                {"payment", 1000L, "خلاص جزئي"}}},
        };
        for (Object[] d : demo) {
            Cursor c = db.rawQuery("SELECT id FROM customers WHERE name=? AND phone=? AND debt_limit=?",
                    new String[]{(String) d[0], (String) d[1], String.valueOf(d[2])});
            java.util.List<Long> ids = new java.util.ArrayList<Long>();
            while (c.moveToNext()) ids.add(c.getLong(0));
            c.close();
            if (ids.size() != 1) continue; // ambiguous: keep
            long id = ids.get(0);
            Object[][] want = (Object[][]) d[3];
            Cursor lc = db.rawQuery("SELECT type,amount,note,sale_id FROM debt_entries "
                    + "WHERE customer_id=? ORDER BY ts,id", new String[]{String.valueOf(id)});
            boolean exact = lc.getCount() == want.length;
            int i = 0;
            while (exact && lc.moveToNext()) {
                exact = want[i][0].equals(lc.getString(0))
                        && (Long) want[i][1] == lc.getLong(1)
                        && want[i][2].equals(nz(lc.getString(2)))
                        && lc.getLong(3) == 0;
                i++;
            }
            lc.close();
            if (!exact) continue;
            Cursor sc = db.rawQuery("SELECT COUNT(*) FROM sales WHERE customer_id=?",
                    new String[]{String.valueOf(id)});
            long sales = sc.moveToFirst() ? sc.getLong(0) : 1;
            sc.close();
            if (sales > 0) continue;
            db.delete("debt_entries", "customer_id=?", new String[]{String.valueOf(id)});
            db.delete("customers", "id=?", new String[]{String.valueOf(id)});
        }
    }

    private static void createOffCache(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS off_cache(barcode TEXT PRIMARY KEY,"
                + "name TEXT DEFAULT '',brand TEXT DEFAULT '',category TEXT DEFAULT '',"
                + "quantity TEXT DEFAULT '',photo TEXT DEFAULT '',ts INTEGER NOT NULL DEFAULT 0)");
    }

    // ---------- Open Food Facts online-lookup cache ----------
    /** Cached OFF result; name='' = negative cache (not found). Null = no row. */
    public static class OffCacheRow {
        public Catalog.Entry entry; public long ts; public boolean negative;
    }

    public OffCacheRow offCacheGet(String barcode) {
        if (barcode == null) return null;
        for (String v : Catalog.barcodeVariants(barcode)) {
            Cursor c = getReadableDatabase().rawQuery(
                "SELECT barcode,name,brand,category,quantity,photo,ts FROM off_cache WHERE barcode=?",
                new String[]{v});
            OffCacheRow row = null;
            if (c.moveToFirst()) {
                row = new OffCacheRow();
                Catalog.Entry e = new Catalog.Entry();
                e.barcode = c.getString(0); e.name = nz(c.getString(1));
                e.brand = nz(c.getString(2)); e.category = nz(c.getString(3));
                e.quantity = nz(c.getString(4)); e.photo = nz(c.getString(5));
                e.source = "off";
                row.entry = e; row.ts = c.getLong(6);
                row.negative = e.name.isEmpty();
            }
            c.close();
            if (row != null) return row;
        }
        return null;
    }

    public void offCachePut(Catalog.Entry e, boolean negative) {
        if (e == null || e.barcode == null || e.barcode.isEmpty()) return;
        ContentValues v = new ContentValues();
        v.put("barcode", Barcodes.canonical(e.barcode));
        v.put("name", negative ? "" : nz(e.name));
        v.put("brand", nz(e.brand)); v.put("category", nz(e.category));
        v.put("quantity", nz(e.quantity)); v.put("photo", nz(e.photo));
        v.put("ts", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("off_cache", null, v,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Drop cached OFF rows (positive or negative) for a code + variants. */
    public void offCacheClear(String barcode) {
        if (barcode == null || barcode.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        for (String v : Barcodes.variants(barcode))
            db.delete("off_cache", "barcode=?", new String[]{v});
    }

    private static String nz(String s) { return s == null ? "" : s; }

    // ---------- seed ----------
    private void seed(SQLiteDatabase db) {
        try {
            InputStream in = ctx.getAssets().open("seed-products.json");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int r;
            while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
            in.close();
            JSONObject root = new JSONObject(bos.toString("UTF-8"));
            JSONArray arr = root.getJSONArray("products");
            db.beginTransaction();
            try {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject p = arr.getJSONObject(i);
                    boolean w = p.optBoolean("weightBased", false);
                    ContentValues v = new ContentValues();
                    v.put("name", p.optString("name"));
                    v.put("barcode", Barcodes.canonical(p.optString("barcode", "")));
                    v.put("price", p.optLong("price"));
                    v.put("cost", p.optLong("cost"));
                    v.put("stock", w ? 10000 : 24);
                    v.put("category", p.optString("category", ""));
                    v.put("weight_based", w ? 1 : 0);
                    v.put("unit", p.optString("unit", w ? "كغ" : "حبة"));
                    db.insert("products", null, v);
                }
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        } catch (Exception e) {
            // Catalog asset unreadable: app still opens with empty catalog.
        }
    }


    private long insertCustomer(SQLiteDatabase db, String name, String phone, long limit) {
        ContentValues v = new ContentValues();
        v.put("name", name); v.put("phone", phone); v.put("debt_limit", limit);
        return db.insert("customers", null, v);
    }
    private void debt(SQLiteDatabase db, long cust, long ts, String type, long amount, String note, long saleId) {
        ContentValues v = new ContentValues();
        v.put("customer_id", cust); v.put("ts", ts); v.put("type", type);
        v.put("amount", amount); v.put("note", note); v.put("sale_id", saleId);
        db.insert("debt_entries", null, v);
    }

    /** Wipe everything and reseed the starter catalog (no customers). */
    public void reseed() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("sale_items", null, null);
            db.delete("sales", null, null);
            db.delete("debt_entries", null, null);
            db.delete("customers", null, null);
            db.delete("products", null, null);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        seed(db);
    }

    /** Wipe everything, stay empty. */
    public void wipeAll() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("sale_items", null, null);
            db.delete("sales", null, null);
            db.delete("debt_entries", null, null);
            db.delete("customers", null, null);
            db.delete("products", null, null);
            db.delete("off_cache", null, null);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    // ---------- products ----------
    private Product readProduct(Cursor c) {
        Product p = new Product();
        p.id = c.getLong(0); p.name = c.getString(1); p.barcode = c.getString(2);
        p.price = c.getLong(3); p.cost = c.getLong(4); p.stock = c.getLong(5);
        p.category = c.getString(6); p.weightBased = c.getInt(7) == 1; p.unit = c.getString(8);
        if (p.barcode == null) p.barcode = "";
        if (p.category == null) p.category = "";
        if (p.unit == null) p.unit = "حبة";
        p.photo = c.getColumnCount() > 9 ? nz(c.getString(9)) : "";
        return p;
    }
    private static final String PCOLS = "id,name,barcode,price,cost,stock,category,weight_based,unit,photo";

    public List<Product> products(String query, String category) {
        List<Product> out = new ArrayList<Product>();
        StringBuilder sql = new StringBuilder("SELECT " + PCOLS + " FROM products WHERE 1=1");
        List<String> args = new ArrayList<String>();
        if (query != null && !query.trim().isEmpty()) {
            sql.append(" AND name LIKE ?"); args.add("%" + query.trim() + "%");
        }
        if (category != null && !category.isEmpty()) {
            sql.append(" AND category=?"); args.add(category);
        }
        sql.append(" ORDER BY category,name");
        Cursor c = getReadableDatabase().rawQuery(sql.toString(), args.toArray(new String[0]));
        while (c.moveToNext()) out.add(readProduct(c));
        c.close();
        return out;
    }

    public List<String> categories() {
        List<String> out = new ArrayList<String>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT category,COUNT(*) n FROM products WHERE category<>'' GROUP BY category ORDER BY n DESC", null);
        while (c.moveToNext()) out.add(c.getString(0));
        c.close();
        return out;
    }

    /** Exact match first, then EAN-13/UPC-12 zero-padding variants — a product
     *  saved once is recognised forever however the scanner reports the code. */
    public Product byBarcode(String code) {
        if (code == null || code.trim().isEmpty()) return null;
        for (String v : Barcodes.variants(code)) {
            Cursor c = getReadableDatabase().rawQuery(
                "SELECT " + PCOLS + " FROM products WHERE barcode=? LIMIT 1",
                new String[]{v});
            Product p = c.moveToFirst() ? readProduct(c) : null;
            c.close();
            if (p != null) return p;
        }
        return null;
    }

    public Product byId(long id) {
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT " + PCOLS + " FROM products WHERE id=?", new String[]{String.valueOf(id)});
        Product p = c.moveToFirst() ? readProduct(c) : null;
        c.close();
        return p;
    }

    /** Fill missing product photos from the embedded catalog by barcode.
     *  Products registered before catalog images existed (and seed
     *  products) have photo='' — this heals them. Returns rows updated. */
    public int backfillPhotos() {
        if (!Catalog.isLoaded()) return 0;
        SQLiteDatabase db = getWritableDatabase();
        Cursor c = db.rawQuery(
            "SELECT id,barcode FROM products WHERE (photo IS NULL OR photo='') AND barcode<>''",
            null);
        java.util.List<long[]> ids = new java.util.ArrayList<long[]>();
        java.util.List<String> photos = new java.util.ArrayList<String>();
        while (c.moveToNext()) {
            Catalog.Entry e = Catalog.lookup(c.getString(1));
            if (e != null && !e.photo.isEmpty()) {
                ids.add(new long[]{c.getLong(0)});
                photos.add(e.photo);
            }
        }
        c.close();
        int n = 0;
        db.beginTransaction();
        try {
            for (int i = 0; i < ids.size(); i++) {
                ContentValues v = new ContentValues();
                v.put("photo", photos.get(i));
                n += db.update("products", v, "id=?",
                        new String[]{String.valueOf(ids.get(i)[0])});
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        return n;
    }

    /** Canonicalizes the barcode, never creates a duplicate row for a code
     *  that already exists (insert path updates that row), clears the OFF
     *  cache for the code, and verifies by read-back.
     *  @return product id, or -1 on failure/conflict (editing a row onto
     *          another product's barcode). */
    public long saveProduct(Product p) {
        String canon = Barcodes.canonical(p.barcode);
        SQLiteDatabase db = getWritableDatabase();
        Product existing = canon.isEmpty() ? null : byBarcode(canon);
        long targetId;
        if (existing != null && existing.id != p.id) {
            if (p.id > 0) return -1; // would steal another product's barcode
            targetId = existing.id;  // register-known-code: update, no duplicate
            if (p.stock <= 0) p.stock = existing.stock;
            if (nz(p.photo).isEmpty()) p.photo = existing.photo;
            if (p.cost <= 0) p.cost = existing.cost;
        } else {
            targetId = p.id;
        }
        if (nz(p.photo).isEmpty() && !canon.isEmpty()) {
            Catalog.Entry e = Catalog.lookup(canon);
            if (e != null && !e.photo.isEmpty()) p.photo = e.photo;
        }
        ContentValues v = new ContentValues();
        v.put("name", p.name); v.put("barcode", canon);
        v.put("price", p.price); v.put("cost", p.cost); v.put("stock", p.stock);
        v.put("category", p.category == null ? "" : p.category.trim());
        v.put("weight_based", p.weightBased ? 1 : 0);
        v.put("unit", p.weightBased ? "كغ" : (p.unit == null || p.unit.isEmpty() ? "حبة" : p.unit));
        v.put("photo", nz(p.photo));
        long id;
        if (targetId > 0) {
            int rows = db.update("products", v, "id=?", new String[]{String.valueOf(targetId)});
            if (rows <= 0) return -1;
            id = targetId;
        } else {
            id = db.insert("products", null, v);
            if (id <= 0) return -1;
        }
        p.id = id; p.barcode = canon;
        if (!canon.isEmpty()) {
            offCacheClear(canon);
            Product back = byBarcode(canon);
            if (back == null || back.id != id) return -1;
        } else if (byId(id) == null) {
            return -1;
        }
        return id;
    }

    /** Attach a scanned barcode to an existing product (no duplicate row). */
    public boolean attachBarcode(long productId, String code) {
        String canon = Barcodes.canonical(code);
        if (canon.isEmpty() || productId <= 0) return false;
        Product other = byBarcode(canon);
        if (other != null && other.id != productId) return false;
        ContentValues v = new ContentValues();
        v.put("barcode", canon);
        Product self = byId(productId);
        if (self != null && nz(self.photo).isEmpty()) {
            Catalog.Entry e = Catalog.lookup(canon);
            if (e != null && !e.photo.isEmpty()) v.put("photo", e.photo);
        }
        int rows = getWritableDatabase().update("products", v, "id=?",
                new String[]{String.valueOf(productId)});
        if (rows <= 0) return false;
        offCacheClear(canon);
        Product back = byBarcode(canon);
        return back != null && back.id == productId;
    }

    public void deleteProduct(long id) {
        getWritableDatabase().delete("products", "id=?", new String[]{String.valueOf(id)});
    }

    public List<Product> lowStock() {
        List<Product> out = new ArrayList<Product>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT " + PCOLS + " FROM products WHERE (weight_based=0 AND stock<=5) OR (weight_based=1 AND stock<=1000) ORDER BY stock", null);
        while (c.moveToNext()) out.add(readProduct(c));
        c.close();
        return out;
    }

    public int productCount() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM products", null);
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    // ---------- customers / debt ----------
    public List<Customer> customers() {
        List<Customer> out = new ArrayList<Customer>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT c.id,c.name,c.phone,c.debt_limit," +
            "COALESCE(SUM(CASE WHEN d.type='charge' THEN d.amount ELSE -d.amount END),0)," +
            "COALESCE(MAX(d.ts),0) FROM customers c LEFT JOIN debt_entries d ON d.customer_id=c.id " +
            "GROUP BY c.id ORDER BY 5 DESC,c.name", null);
        while (c.moveToNext()) {
            Customer cu = new Customer();
            cu.id = c.getLong(0); cu.name = c.getString(1); cu.phone = c.getString(2);
            cu.debtLimit = c.getLong(3); cu.balance = c.getLong(4); cu.lastTs = c.getLong(5);
            if (cu.phone == null) cu.phone = "";
            out.add(cu);
        }
        c.close();
        return out;
    }

    public Customer customer(long id) {
        for (Customer cu : customers()) if (cu.id == id) return cu;
        return null;
    }

    public long addCustomer(String name, String phone, long limit) {
        return insertCustomer(getWritableDatabase(), name, phone == null ? "" : phone.trim(), limit);
    }

    public void updateCustomer(Customer cu) {
        ContentValues v = new ContentValues();
        v.put("name", cu.name); v.put("phone", cu.phone); v.put("debt_limit", cu.debtLimit);
        getWritableDatabase().update("customers", v, "id=?", new String[]{String.valueOf(cu.id)});
    }

    public void deleteCustomer(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("debt_entries", "customer_id=?", new String[]{String.valueOf(id)});
            db.delete("customers", "id=?", new String[]{String.valueOf(id)});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    public List<DebtEntry> ledger(long customerId) {
        List<DebtEntry> out = new ArrayList<DebtEntry>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT id,customer_id,ts,type,amount,note,sale_id FROM debt_entries WHERE customer_id=? ORDER BY ts,id",
            new String[]{String.valueOf(customerId)});
        while (c.moveToNext()) {
            DebtEntry e = new DebtEntry();
            e.id = c.getLong(0); e.customerId = c.getLong(1); e.ts = c.getLong(2);
            e.type = c.getString(3); e.amount = c.getLong(4); e.note = c.getString(5);
            e.saleId = c.getLong(6);
            if (e.note == null) e.note = "";
            out.add(e);
        }
        c.close();
        return out;
    }

    public void addPayment(long customerId, long amount, String note) {
        debt(getWritableDatabase(), customerId, System.currentTimeMillis(), "payment", amount,
             note == null ? "" : note, 0);
    }

    public long totalDebt() {
        long t = 0;
        for (Customer cu : customers()) if (cu.balance > 0) t += cu.balance;
        return t;
    }

    // ---------- sales ----------
    /** Records a sale, decrements stock, and charges debt when paymentType=debt. Returns sale id. */
    public long recordSale(List<CartLine> lines, String paymentType, long customerId) {
        SQLiteDatabase db = getWritableDatabase();
        long total = 0, profit = 0;
        StringBuilder note = new StringBuilder();
        for (CartLine l : lines) {
            total += l.total(); profit += l.profit();
            if (note.length() > 0) note.append("، ");
            note.append("\u2068").append(l.product.name);
            if (l.product.weightBased) note.append(" ").append(Money.weightLabel(l.qty));
            else if (l.qty > 1) note.append(" ×").append(l.qty);
            note.append("\u2069");
        }
        db.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("ts", System.currentTimeMillis());
            v.put("total", total); v.put("profit", profit);
            v.put("payment_type", paymentType); v.put("customer_id", customerId);
            long saleId = db.insert("sales", null, v);
            for (CartLine l : lines) {
                ContentValues iv = new ContentValues();
                iv.put("sale_id", saleId); iv.put("product_id", l.product.id);
                iv.put("name", l.product.name); iv.put("qty", l.qty);
                iv.put("price", l.product.price); iv.put("cost", l.product.cost);
                iv.put("weight_based", l.product.weightBased ? 1 : 0);
                db.insert("sale_items", null, iv);
                db.execSQL("UPDATE products SET stock=stock-? WHERE id=?",
                           new Object[]{l.qty, l.product.id});
            }
            if ("debt".equals(paymentType) && customerId > 0) {
                debt(db, customerId, System.currentTimeMillis(), "charge", total,
                     note.toString(), saleId);
            }
            db.setTransactionSuccessful();
            return saleId;
        } finally { db.endTransaction(); }
    }

    public static long startOfToday() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    public List<Sale> salesSince(long since) {
        return salesBetween(since, Long.MAX_VALUE);
    }

    /** Sales in [from, to), newest first. Profit recomputed from items:
     *  only known-cost items count (fixes historical 100%-profit rows). */
    public List<Sale> salesBetween(long from, long to) {
        List<Sale> out = new ArrayList<Sale>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT s.id,s.ts,s.total,s.payment_type,s.customer_id,COALESCE(cu.name,'') " +
            "FROM sales s LEFT JOIN customers cu ON cu.id=s.customer_id " +
            "WHERE s.ts>=? AND s.ts<? ORDER BY s.ts DESC",
            new String[]{String.valueOf(from), String.valueOf(to)});
        while (c.moveToNext()) {
            Sale s = new Sale();
            s.id = c.getLong(0); s.ts = c.getLong(1); s.total = c.getLong(2);
            s.paymentType = c.getString(3);
            s.customerId = c.getLong(4); s.customerName = c.getString(5);
            out.add(s);
        }
        c.close();
        for (Sale s : out) {
            s.itemsSummary = saleItemsSummary(s.id);
            fillProfit(s);
        }
        return out;
    }

    private void fillProfit(Sale s) {
        long profit = 0, knownRev = 0;
        boolean partial = false;
        for (SaleItem it : saleItems(s.id)) {
            if (Money.costKnown(it.cost)) {
                profit += Money.lineProfit(it.price, it.cost, it.qty, it.weightBased);
                knownRev += it.total();
            } else if (it.total() > 0) {
                partial = true;
            }
        }
        s.profit = profit;
        s.knownCostRevenue = knownRev;
        s.profitPartial = partial;
    }

    public String saleItemsSummary(long saleId) {
        StringBuilder sb = new StringBuilder();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT name,qty,weight_based FROM sale_items WHERE sale_id=? ORDER BY id",
            new String[]{String.valueOf(saleId)});
        while (c.moveToNext()) {
            if (sb.length() > 0) sb.append("، ");
            sb.append("\u2068").append(c.getString(0));
            if (c.getInt(2) == 1) sb.append(" ").append(Money.weightLabel(c.getLong(1)));
            else if (c.getLong(1) > 1) sb.append(" ×").append(c.getLong(1));
            sb.append("\u2069");
        }
        c.close();
        return sb.toString();
    }

    public static class SaleItem {
        public String name; public long qty, price, cost; public boolean weightBased;
        public long productId; public String photo = "";
        public long total() { return Money.lineTotal(price, qty, weightBased); }
    }

    public Sale saleById(long saleId) {
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT s.id,s.ts,s.total,s.payment_type,s.customer_id,COALESCE(cu.name,'') "
            + "FROM sales s LEFT JOIN customers cu ON cu.id=s.customer_id WHERE s.id=?",
            new String[]{String.valueOf(saleId)});
        Sale s = null;
        if (c.moveToFirst()) {
            s = new Sale();
            s.id = c.getLong(0); s.ts = c.getLong(1); s.total = c.getLong(2);
            s.paymentType = c.getString(3);
            s.customerId = c.getLong(4); s.customerName = c.getString(5);
        }
        c.close();
        if (s != null) fillProfit(s);
        return s;
    }

    public List<SaleItem> saleItems(long saleId) {
        List<SaleItem> out = new ArrayList<SaleItem>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT si.name,si.qty,si.price,si.cost,si.weight_based,si.product_id,"
            + "COALESCE(p.photo,'') FROM sale_items si "
            + "LEFT JOIN products p ON p.id=si.product_id WHERE si.sale_id=? ORDER BY si.id",
            new String[]{String.valueOf(saleId)});
        while (c.moveToNext()) {
            SaleItem it = new SaleItem();
            it.name = nz(c.getString(0)); it.qty = c.getLong(1);
            it.price = c.getLong(2); it.cost = c.getLong(3);
            it.weightBased = c.getInt(4) == 1;
            it.productId = c.getLong(5); it.photo = nz(c.getString(6));
            out.add(it);
        }
        c.close();
        return out;
    }

    /** Top products since timestamp: rows of [name, qty, revenue, weightBased, photo] */
    public List<Object[]> topProducts(long since, int limit) {
        return topProductsBetween(since, Long.MAX_VALUE, limit);
    }

    public List<Object[]> topProductsBetween(long from, long to, int limit) {
        List<Object[]> out = new ArrayList<Object[]>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT si.name,SUM(si.qty),SUM(CASE WHEN si.weight_based=1 THEN (si.price*si.qty+500)/1000 ELSE si.price*si.qty END),MAX(si.weight_based),COALESCE(MAX(p.photo),'') " +
            "FROM sale_items si JOIN sales s ON s.id=si.sale_id " +
            "LEFT JOIN products p ON p.id=si.product_id " +
            "WHERE s.ts>=? AND s.ts<? GROUP BY si.name ORDER BY 3 DESC LIMIT ?",
            new String[]{String.valueOf(from), String.valueOf(to), String.valueOf(limit)});
        while (c.moveToNext()) {
            out.add(new Object[]{c.getString(0), c.getLong(1), c.getLong(2), c.getInt(3) == 1,
                    nz(c.getString(4))});
        }
        c.close();
        return out;
    }
}
