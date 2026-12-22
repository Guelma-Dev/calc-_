package dz.guelma.hanout;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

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

    public static final int VERSION = 7;

    /** Set when SQLite reports corruption: the file was quarantined
     *  (copied aside), never deleted/reseeded. UI must block and offer
     *  restore instead of opening an empty-looking shop. */
    public static volatile boolean corruptDetected = false;
    public static volatile String quarantinePath = "";

    public Db(Context c) {
        super(c, "hanout.db", null, VERSION, new DatabaseErrorHandler() {
            @Override public void onCorruption(SQLiteDatabase db) {
                // Default handler DELETES the file. A money ledger is
                // never auto-deleted: quarantine a copy, flag it, and
                // let the blocking screen offer backup restore.
                corruptDetected = true;
                try {
                    String path = db.getPath();
                    if (path != null) {
                        File src = new File(path);
                        File dir = new File(src.getParentFile(), "corrupt");
                        if (!dir.exists()) dir.mkdirs();
                        File dst = new File(dir, "hanout-corrupt-"
                                + System.currentTimeMillis() + ".db");
                        copyFileBytes(src, dst);
                        quarantinePath = dst.getAbsolutePath();
                    }
                } catch (Exception ignored) {
                    // Flag alone still blocks; file stays where it is.
                }
            }
        });
        ctx = c.getApplicationContext();
    }

    /** Quarantine the live DB file now. The error handler covers
     *  SQLITE_CORRUPT; a smashed header surfaces as NOTADB and never
     *  reaches the handler, so the startup probe calls this too.
     *  The original file is copied, never moved or deleted. */
    public static synchronized void quarantineNow(Context ctx) {
        corruptDetected = true;
        if (!quarantinePath.isEmpty()
                && new File(quarantinePath).exists()) return;
        try {
            File src = ctx.getDatabasePath("hanout.db");
            if (!src.exists()) return;
            File dir = new File(src.getParentFile(), "corrupt");
            if (!dir.exists()) dir.mkdirs();
            File dst = new File(dir, "hanout-corrupt-"
                    + System.currentTimeMillis() + ".db");
            copyFileBytes(src, dst);
            quarantinePath = dst.getAbsolutePath();
        } catch (Exception ignored) {}
    }

    private static void copyFileBytes(File src, File dst) throws Exception {
        FileInputStream in = new FileInputStream(src);
        FileOutputStream out = new FileOutputStream(dst);
        byte[] buf = new byte[8192]; int r;
        while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        out.getFD().sync();
        out.close(); in.close();
    }

    /** FK enforcement on every open. Enabled in onOpen, not
     *  onConfigure, so the v6 table rebuild inside onUpgrade's
     *  transaction runs with FK off (the documented rebuild order)
     *  and foreign_key_check verifies before commit. */
    @Override public void onOpen(SQLiteDatabase db) {
        super.onOpen(db);
        try {
            db.execSQL("PRAGMA foreign_keys=ON");
            db.execSQL("PRAGMA busy_timeout=5000");
        } catch (Exception ignored) {}
    }

    /** Never crash-loop or wipe on downgrade: schema changes are
     *  additive (extra columns/tables are ignored by older code), so
     *  opening a newer file with this build keeps the ledger usable.
     *  The helper records this version; a later upgrade re-runs the
     *  idempotent steps. */
    @Override public void onDowngrade(SQLiteDatabase db, int o, int n) {
        // Intentionally no-op: no delete, no reseed, no throw.
    }

    // ---------- models ----------
    public static class Product {
        public long id; public String name, barcode, category, unit, photo = "";
        public long price, cost, stock; public boolean weightBased;
        /** False = stock never counted: no low-stock alert, sales do
         *  not decrement. Cost 0 = purchase price unknown. */
        public boolean stockTracked;
        /** Expiry date (ms, start of day); 0 = none written. */
        public long expiryTs;
        /** Last non-cancelled sale ts (attention/stale queries); 0 = never. */
        public long lastSaleTs;
    }
    /** One stock movement: restock / sale / cancel / adjust. The
     *  product name is a snapshot — history survives product deletion. */
    public static class StockMovement {
        public long id, productId, ts, delta, stockAfter, unitCost;
        public String productName = "", reason = "";
        public boolean weightBased;
    }
    public static class Customer {
        public long id; public String name, phone; public long debtLimit, balance, lastTs;
        public boolean archived;
        /** Oldest still-unpaid charge (FIFO); 0 = nothing owed. */
        public long oldestDebtTs;
    }
    public static class Sale {
        public long id, ts, total, profit; public String paymentType, customerName;
        public long customerId; public String itemsSummary;
        public boolean cancelled; public long cancelledTs;
        /** Revenue from items whose purchase cost is known; profit is
         *  computed from those only. profitPartial = some cost unknown. */
        public long knownCostRevenue; public boolean profitPartial;
    }
    public static class DebtEntry {
        public long id, customerId, ts, amount, saleId; public String type, note;
        /** sale/payment/manual/opening/reversal/cancel_sale */
        public String kind = "";
        /** For a reversal/cancel entry: id of the entry it reverses, else 0. */
        public long reversedOf;
    }
    /** Row counts + debt totals: backup preview / destructive confirms. */
    public static class Counts {
        public long products, customers, archivedCustomers, sales, cancelledSales;
        public long debtEntries, totalDebt, totalCredit;
    }
    public static class DayClose {
        public long dayStart, ts, cashSales, debtPayments, cashRefunds;
        public long expenses, expected, counted, diff;
    }
    public static class CartLine {
        public Product product; public long qty; // pieces or grams
        public CartLine(Product p, long q) { product = p; qty = q; }
        public long total() { return Money.lineTotal(product.price, qty, product.weightBased); }
        public long profit() { return Money.lineProfit(product.price, product.cost, qty, product.weightBased); }
    }

    // v6 DDL: FK + CHECK. Sentinel 0 references became NULL
    // (sales.customer_id, sale_items.product_id, debt_entries.sale_id,
    // debt_entries.reversed_of) so FKs can actually bind.
    private static final String DDL_PRODUCTS =
        "CREATE TABLE %s(id INTEGER PRIMARY KEY AUTOINCREMENT,"
        + "name TEXT NOT NULL CHECK(length(trim(name))>0),"
        + "barcode TEXT DEFAULT '',"
        + "price INTEGER NOT NULL DEFAULT 0 CHECK(price>=0),"
        + "cost INTEGER NOT NULL DEFAULT 0 CHECK(cost>=0),"
        + "stock INTEGER NOT NULL DEFAULT 0,"
        + "category TEXT DEFAULT '',"
        + "weight_based INTEGER NOT NULL DEFAULT 0 CHECK(weight_based IN (0,1)),"
        + "unit TEXT DEFAULT 'حبة',photo TEXT DEFAULT '',"
        + "stock_tracked INTEGER NOT NULL DEFAULT 0 CHECK(stock_tracked IN (0,1)),"
        + "name_norm TEXT DEFAULT '',"
        + "expiry_ts INTEGER NOT NULL DEFAULT 0 CHECK(expiry_ts>=0))";
    private static final String DDL_CUSTOMERS =
        "CREATE TABLE %s(id INTEGER PRIMARY KEY AUTOINCREMENT,"
        + "name TEXT NOT NULL CHECK(length(trim(name))>0),"
        + "phone TEXT DEFAULT '',"
        + "debt_limit INTEGER NOT NULL DEFAULT 0 CHECK(debt_limit>=0),"
        + "archived INTEGER NOT NULL DEFAULT 0 CHECK(archived IN (0,1)),"
        + "name_norm TEXT DEFAULT '')";
    private static final String DDL_SALES =
        "CREATE TABLE %s(id INTEGER PRIMARY KEY AUTOINCREMENT,"
        + "ts INTEGER NOT NULL,total INTEGER NOT NULL CHECK(total>=0),"
        + "profit INTEGER NOT NULL DEFAULT 0,"
        + "payment_type TEXT NOT NULL CHECK(payment_type IN ('cash','debt')),"
        + "customer_id INTEGER REFERENCES customers(id) ON DELETE SET NULL,"
        + "customer_name TEXT DEFAULT '',"
        + "cancelled INTEGER NOT NULL DEFAULT 0 CHECK(cancelled IN (0,1)),"
        + "cancelled_ts INTEGER NOT NULL DEFAULT 0,"
        + "CHECK(payment_type='cash' OR customer_id IS NOT NULL))";
    private static final String DDL_SALE_ITEMS =
        "CREATE TABLE %s(id INTEGER PRIMARY KEY AUTOINCREMENT,"
        + "sale_id INTEGER NOT NULL REFERENCES sales(id) ON DELETE CASCADE,"
        + "product_id INTEGER REFERENCES products(id) ON DELETE SET NULL,"
        + "name TEXT,qty INTEGER NOT NULL CHECK(qty>0),"
        + "price INTEGER NOT NULL CHECK(price>=0),"
        + "cost INTEGER NOT NULL DEFAULT 0 CHECK(cost>=0),"
        + "weight_based INTEGER NOT NULL DEFAULT 0 CHECK(weight_based IN (0,1)),"
        + "stock_tracked INTEGER NOT NULL DEFAULT 1 CHECK(stock_tracked IN (0,1)))";
    private static final String DDL_DEBT =
        "CREATE TABLE %s(id INTEGER PRIMARY KEY AUTOINCREMENT,"
        + "customer_id INTEGER NOT NULL REFERENCES customers(id) ON DELETE RESTRICT,"
        + "ts INTEGER NOT NULL,"
        + "type TEXT NOT NULL CHECK(type IN ('charge','payment')),"
        + "amount INTEGER NOT NULL CHECK(amount>0),"
        + "note TEXT DEFAULT '',"
        + "sale_id INTEGER REFERENCES sales(id) ON DELETE SET NULL,"
        + "kind TEXT DEFAULT '' CHECK(kind IN ('','sale','payment','manual',"
        + "'opening','reversal','cancel_sale')),"
        + "reversed_of INTEGER REFERENCES debt_entries(id) ON DELETE SET NULL)";

    private static void createIndexes(SQLiteDatabase db) {
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_products_barcode_uq"
                + " ON products(barcode) WHERE barcode<>''");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_products_cat_name"
                + " ON products(category,name)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_products_name_norm"
                + " ON products(name_norm)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_customers_name_norm"
                + " ON customers(name_norm)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_debt_customer"
                + " ON debt_entries(customer_id,ts)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_debt_sale"
                + " ON debt_entries(sale_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_debt_ts"
                + " ON debt_entries(ts,type)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_debt_reversed"
                + " ON debt_entries(reversed_of)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sales_ts ON sales(ts)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sales_customer"
                + " ON sales(customer_id,ts)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sale_items_sale"
                + " ON sale_items(sale_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sale_items_product"
                + " ON sale_items(product_id)");
        try {
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_products_expiry"
                    + " ON products(expiry_ts) WHERE expiry_ts>0");
        } catch (Exception ignored) { /* pre-v7 table during upgrade */ }
    }

    private static void createStockMovements(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS stock_movements("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "product_id INTEGER REFERENCES products(id)"
                + " ON DELETE SET NULL,"
                + "product_name TEXT DEFAULT '',"
                + "ts INTEGER NOT NULL,delta INTEGER NOT NULL,"
                + "stock_after INTEGER NOT NULL DEFAULT 0,"
                + "reason TEXT NOT NULL DEFAULT 'adjust'"
                + " CHECK(reason IN ('restock','sale','cancel','adjust')),"
                + "unit_cost INTEGER NOT NULL DEFAULT 0 CHECK(unit_cost>=0),"
                + "weight_based INTEGER NOT NULL DEFAULT 0"
                + " CHECK(weight_based IN (0,1)))");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_movements_product"
                + " ON stock_movements(product_id,ts)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_movements_ts"
                + " ON stock_movements(ts)");
    }

    private static void createCartLines(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS cart_lines("
                + "product_id INTEGER PRIMARY KEY"
                + " REFERENCES products(id) ON DELETE CASCADE,"
                + "qty INTEGER NOT NULL CHECK(qty>0),"
                + "ts INTEGER NOT NULL DEFAULT 0)");
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL(String.format(DDL_PRODUCTS, "products"));
        db.execSQL(String.format(DDL_CUSTOMERS, "customers"));
        db.execSQL(String.format(DDL_SALES, "sales"));
        db.execSQL(String.format(DDL_SALE_ITEMS, "sale_items"));
        db.execSQL(String.format(DDL_DEBT, "debt_entries"));
        createIndexes(db);
        createCartLines(db);
        createStockMovements(db);
        createOffCache(db);
        createMetaAndDayClose(db);
        try {
            insertSeed(db, parseSeed());
        } catch (Exception e) {
            // Retry on next open (ensureSeeded) instead of an empty or
            // half-seeded catalog forever; never fake success.
            try { db.delete("products", null, null); } catch (Exception ignored) {}
            setMeta(db, "seed_pending", "1");
        }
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
        if (o < 4) upgradeToV4(db);
        if (o < 5) upgradeToV5(db);
        if (o < 6) upgradeToV6(db);
        if (o < 7) upgradeToV7(db);
    }

    /** v4 -> v5 (Phase B): honest stock. Existing rows keep tracked=1
     *  (the owner may have counted them) EXCEPT provably untouched
     *  seed rows — exact seed name/barcode/price/cost, invented stock
     *  24 / 10 kg, never sold — which become untracked with unknown
     *  cost: the invented 24/10kg/~88% must not alert or fake profit.
     *  sale_items.stock_tracked defaults 1 (old sales did decrement). */
    private void upgradeToV5(SQLiteDatabase db) {
        addColumnIfMissing(db, "products", "stock_tracked",
                "stock_tracked INTEGER NOT NULL DEFAULT 1");
        addColumnIfMissing(db, "sale_items", "stock_tracked",
                "stock_tracked INTEGER NOT NULL DEFAULT 1");
        try {
            JSONArray arr = new JSONObject(readAsset("seed-products.json"))
                    .getJSONArray("products");
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                boolean w = o.optBoolean("weightBased", false);
                db.execSQL("UPDATE products SET stock_tracked=0,stock=0,cost=0"
                        + " WHERE name=? AND barcode=? AND price=? AND cost=?"
                        + " AND stock=? AND weight_based=?"
                        + " AND id NOT IN (SELECT product_id FROM sale_items)",
                        new Object[]{o.optString("name"),
                                Barcodes.canonical(o.optString("barcode", "")),
                                o.optLong("price"), o.optLong("seedCost", o.optLong("cost")),
                                w ? 10000 : 24, w ? 1 : 0});
            }
        } catch (Exception e) {
            // Seed asset unreadable: keep every row tracked rather than
            // fail the migration; nothing is invented or deleted.
        }
    }

    /** Normalized search key: name + category + barcode (products) —
     *  ة/ه, همزات, ڨ/ق, accents and digit scripts all fold, so
     *  «زبده» finds «زبدة» and «حليب» finds it in any spelling. */
    static String productNorm(String name, String category, String barcode) {
        return Catalog.normalizeText(nz(name) + " " + nz(category)
                + " " + nz(barcode));
    }
    static String customerNorm(String name, String phone) {
        return Catalog.normalizeText(nz(name) + " "
                + Barcodes.foldDigits(nz(phone)));
    }

    /** v5 -> v6 (Phase C): normalized-search columns + indexes +
     *  persistent cart, then FK/CHECK table rebuild ONLY when the
     *  existing data already satisfies every constraint. Dirty legacy
     *  rows (orphans from pre-guard versions, a debt sale with no
     *  customer) keep the old schema untouched — migration never
     *  deletes or rewrites money to force a constraint; the app-layer
     *  validation stops new violations. Meta records which path ran. */
    private void upgradeToV6(SQLiteDatabase db) {
        addColumnIfMissing(db, "products", "name_norm",
                "name_norm TEXT DEFAULT ''");
        addColumnIfMissing(db, "customers", "name_norm",
                "name_norm TEXT DEFAULT ''");
        createMetaAndDayClose(db);
        backfillNorms(db);
        if (v6ConstraintsSatisfied(db)) {
            rebuildWithConstraints(db);
            setMeta(db, "fk_v6", "1");
        } else {
            setMeta(db, "fk_v6", "0");
        }
        createCartLines(db);
        createIndexes(db);
    }

    private void backfillNorms(SQLiteDatabase db) {
        Cursor c = db.rawQuery(
                "SELECT id,name,category,barcode FROM products", null);
        java.util.List<Object[]> rows = new java.util.ArrayList<Object[]>();
        while (c.moveToNext())
            rows.add(new Object[]{c.getLong(0), productNorm(
                    c.getString(1), c.getString(2), c.getString(3))});
        c.close();
        for (Object[] r : rows) {
            ContentValues v = new ContentValues();
            v.put("name_norm", (String) r[1]);
            db.update("products", v, "id=?",
                    new String[]{String.valueOf(r[0])});
        }
        c = db.rawQuery("SELECT id,name,phone FROM customers", null);
        rows.clear();
        while (c.moveToNext())
            rows.add(new Object[]{c.getLong(0), customerNorm(
                    c.getString(1), c.getString(2))});
        c.close();
        for (Object[] r : rows) {
            ContentValues v = new ContentValues();
            v.put("name_norm", (String) r[1]);
            db.update("customers", v, "id=?",
                    new String[]{String.valueOf(r[0])});
        }
    }

    /** True when every FK/CHECK of the v6 schema already holds. */
    private boolean v6ConstraintsSatisfied(SQLiteDatabase db) {
        String[] violations = {
            "SELECT COUNT(*) FROM products WHERE length(trim(name))=0"
                + " OR price<0 OR cost<0 OR weight_based NOT IN (0,1)"
                + " OR stock_tracked NOT IN (0,1)",
            "SELECT COUNT(*) FROM customers WHERE length(trim(name))=0"
                + " OR debt_limit<0 OR archived NOT IN (0,1)",
            "SELECT COUNT(*) FROM sales WHERE total<0"
                + " OR payment_type NOT IN ('cash','debt')"
                + " OR cancelled NOT IN (0,1)"
                + " OR (payment_type='debt' AND COALESCE(customer_id,0)=0)",
            "SELECT COUNT(*) FROM sales s WHERE COALESCE(s.customer_id,0)>0"
                + " AND s.customer_id NOT IN (SELECT id FROM customers)",
            "SELECT COUNT(*) FROM sale_items WHERE qty<=0 OR price<0 OR cost<0"
                + " OR weight_based NOT IN (0,1)"
                + " OR stock_tracked NOT IN (0,1)",
            "SELECT COUNT(*) FROM sale_items WHERE sale_id NOT IN"
                + " (SELECT id FROM sales)",
            "SELECT COUNT(*) FROM sale_items WHERE COALESCE(product_id,0)>0"
                + " AND product_id NOT IN (SELECT id FROM products)",
            "SELECT COUNT(*) FROM debt_entries WHERE amount<=0"
                + " OR type NOT IN ('charge','payment')"
                + " OR COALESCE(kind,'') NOT IN ('','sale','payment','manual',"
                + "'opening','reversal','cancel_sale')",
            "SELECT COUNT(*) FROM debt_entries WHERE customer_id NOT IN"
                + " (SELECT id FROM customers)",
            "SELECT COUNT(*) FROM debt_entries WHERE COALESCE(sale_id,0)>0"
                + " AND sale_id NOT IN (SELECT id FROM sales)",
            "SELECT COUNT(*) FROM debt_entries WHERE COALESCE(reversed_of,0)>0"
                + " AND reversed_of NOT IN (SELECT id FROM debt_entries)",
        };
        for (String q : violations) if (countOf(db, q) > 0) return false;
        return true;
    }

    /** Rebuild the five tables with FK/CHECK, sentinel 0 -> NULL.
     *  Runs inside onUpgrade's transaction with FK off; verified with
     *  foreign_key_check before the transaction can commit. Row ids
     *  and every value are copied verbatim. */
    private void rebuildWithConstraints(SQLiteDatabase db) {
        db.execSQL(String.format(DDL_PRODUCTS, "products_v6"));
        db.execSQL("INSERT INTO products_v6(id,name,barcode,price,cost,stock,"
                + "category,weight_based,unit,photo,stock_tracked,name_norm)"
                + " SELECT id,name,COALESCE(barcode,''),price,cost,stock,"
                + "COALESCE(category,''),weight_based,COALESCE(unit,'حبة'),"
                + "COALESCE(photo,''),stock_tracked,COALESCE(name_norm,'')"
                + " FROM products");
        db.execSQL(String.format(DDL_CUSTOMERS, "customers_v6"));
        db.execSQL("INSERT INTO customers_v6(id,name,phone,debt_limit,"
                + "archived,name_norm) SELECT id,name,COALESCE(phone,''),"
                + "debt_limit,archived,COALESCE(name_norm,'') FROM customers");
        db.execSQL(String.format(DDL_SALES, "sales_v6"));
        db.execSQL("INSERT INTO sales_v6(id,ts,total,profit,payment_type,"
                + "customer_id,customer_name,cancelled,cancelled_ts)"
                + " SELECT id,ts,total,profit,payment_type,"
                + "CASE WHEN COALESCE(customer_id,0)=0 THEN NULL"
                + " ELSE customer_id END,"
                + "COALESCE(customer_name,''),cancelled,cancelled_ts FROM sales");
        db.execSQL(String.format(DDL_SALE_ITEMS, "sale_items_v6"));
        db.execSQL("INSERT INTO sale_items_v6(id,sale_id,product_id,name,qty,"
                + "price,cost,weight_based,stock_tracked)"
                + " SELECT id,sale_id,"
                + "CASE WHEN COALESCE(product_id,0)=0 THEN NULL"
                + " ELSE product_id END,"
                + "name,qty,price,cost,weight_based,stock_tracked"
                + " FROM sale_items");
        db.execSQL(String.format(DDL_DEBT, "debt_entries_v6"));
        db.execSQL("INSERT INTO debt_entries_v6(id,customer_id,ts,type,amount,"
                + "note,sale_id,kind,reversed_of)"
                + " SELECT id,customer_id,ts,type,amount,COALESCE(note,''),"
                + "CASE WHEN COALESCE(sale_id,0)=0 THEN NULL ELSE sale_id END,"
                + "COALESCE(kind,''),"
                + "CASE WHEN COALESCE(reversed_of,0)=0 THEN NULL"
                + " ELSE reversed_of END FROM debt_entries");
        // children first, then parents (FK off, but keep it clean)
        db.execSQL("DROP TABLE sale_items");
        db.execSQL("DROP TABLE debt_entries");
        db.execSQL("DROP TABLE sales");
        db.execSQL("DROP TABLE products");
        db.execSQL("DROP TABLE customers");
        db.execSQL("ALTER TABLE products_v6 RENAME TO products");
        db.execSQL("ALTER TABLE customers_v6 RENAME TO customers");
        db.execSQL("ALTER TABLE sales_v6 RENAME TO sales");
        db.execSQL("ALTER TABLE sale_items_v6 RENAME TO sale_items");
        db.execSQL("ALTER TABLE debt_entries_v6 RENAME TO debt_entries");
        Cursor fk = db.rawQuery("PRAGMA foreign_key_check", null);
        boolean bad = fk.moveToFirst();
        fk.close();
        if (bad) throw new IllegalStateException("fk check failed in v6");
    }

    /** v6 -> v7 (Phase D): expiry date + stock-movement ledger.
     *  Additive only; existing stock numbers are untouched and no
     *  movement history is invented for the past. */
    private void upgradeToV7(SQLiteDatabase db) {
        addColumnIfMissing(db, "products", "expiry_ts",
                "expiry_ts INTEGER NOT NULL DEFAULT 0");
        createStockMovements(db);
        createIndexes(db);
    }

    private String readAsset(String name) throws Exception {
        InputStream in = ctx.getAssets().open(name);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int r;
        while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
        in.close();
        return bos.toString("UTF-8");
    }

    static boolean hasColumn(SQLiteDatabase db, String table, String col) {
        Cursor c = db.rawQuery("PRAGMA table_info(" + table + ")", null);
        boolean found = false;
        while (c.moveToNext()) if (col.equals(c.getString(1))) found = true;
        c.close();
        return found;
    }

    private static void addColumnIfMissing(SQLiteDatabase db, String table,
                                           String col, String ddl) {
        if (!hasColumn(db, table, col))
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + ddl);
    }

    private static void createMetaAndDayClose(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS meta(key TEXT PRIMARY KEY,value TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE IF NOT EXISTS day_closes(day_start INTEGER PRIMARY KEY,"
                + "ts INTEGER NOT NULL,cash_sales INTEGER NOT NULL DEFAULT 0,"
                + "debt_payments INTEGER NOT NULL DEFAULT 0,"
                + "cash_refunds INTEGER NOT NULL DEFAULT 0,"
                + "expenses INTEGER NOT NULL DEFAULT 0,expected INTEGER NOT NULL DEFAULT 0,"
                + "counted INTEGER NOT NULL DEFAULT 0,diff INTEGER NOT NULL DEFAULT 0)");
    }

    /** v3 -> v4 (Phase A): archive flag, sale cancel + customer-name
     *  snapshot, debt-entry kind/reversal link, day closes, meta.
     *  Additive only; backfills name/kind, deletes nothing. */
    private void upgradeToV4(SQLiteDatabase db) {
        addColumnIfMissing(db, "customers", "archived",
                "archived INTEGER NOT NULL DEFAULT 0");
        addColumnIfMissing(db, "sales", "customer_name", "customer_name TEXT DEFAULT ''");
        addColumnIfMissing(db, "sales", "cancelled",
                "cancelled INTEGER NOT NULL DEFAULT 0");
        addColumnIfMissing(db, "sales", "cancelled_ts",
                "cancelled_ts INTEGER NOT NULL DEFAULT 0");
        addColumnIfMissing(db, "debt_entries", "kind", "kind TEXT DEFAULT ''");
        addColumnIfMissing(db, "debt_entries", "reversed_of",
                "reversed_of INTEGER NOT NULL DEFAULT 0");
        createMetaAndDayClose(db);
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sale_items_sale ON sale_items(sale_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_debt_sale ON debt_entries(sale_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_debt_ts ON debt_entries(ts,type)");
        db.execSQL("UPDATE sales SET customer_name=COALESCE("
                + "(SELECT name FROM customers WHERE customers.id=sales.customer_id),'')"
                + " WHERE customer_name IS NULL OR customer_name=''");
        db.execSQL("UPDATE debt_entries SET kind='sale'"
                + " WHERE (kind IS NULL OR kind='') AND type='charge' AND sale_id>0");
        db.execSQL("UPDATE debt_entries SET kind='payment'"
                + " WHERE (kind IS NULL OR kind='') AND type='payment'");
        db.execSQL("UPDATE debt_entries SET kind='manual'"
                + " WHERE kind IS NULL OR kind=''");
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
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.insertWithOnConflict("off_cache", null, v,
                    SQLiteDatabase.CONFLICT_REPLACE);
            // Bounded cache: keep newest 2000 lookups, drop the rest.
            db.execSQL("DELETE FROM off_cache WHERE barcode IN"
                    + " (SELECT barcode FROM off_cache ORDER BY ts DESC"
                    + " LIMIT -1 OFFSET 2000)");
        } catch (Exception ignored) {
            // Cache write failure must never break a scan.
        }
    }

    /** Drop cached OFF rows (positive or negative) for a code + variants. */
    public void offCacheClear(String barcode) {
        if (barcode == null || barcode.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        for (String v : Barcodes.variants(barcode))
            db.delete("off_cache", "barcode=?", new String[]{v});
    }

    private static String nz(String s) { return s == null ? "" : s; }

    // ---------- meta / counts ----------
    static void setMeta(SQLiteDatabase db, String key, String value) {
        ContentValues v = new ContentValues();
        v.put("key", key); v.put("value", value);
        db.insertWithOnConflict("meta", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }
    public void setMeta(String key, String value) {
        try { setMeta(getWritableDatabase(), key, value); }
        catch (Exception ignored) {}
    }
    public String getMeta(String key) {
        try {
            Cursor c = getReadableDatabase().rawQuery(
                    "SELECT value FROM meta WHERE key=?", new String[]{key});
            String v = c.moveToFirst() ? nz(c.getString(0)) : "";
            c.close();
            return v;
        } catch (Exception e) { return ""; }
    }
    public long lastBackupTs() {
        try { return Long.parseLong(getMeta("last_backup_ts")); }
        catch (Exception e) { return 0; }
    }
    public void markBackupDone() {
        setMeta("last_backup_ts", String.valueOf(System.currentTimeMillis()));
    }

    private static long countOf(SQLiteDatabase db, String sql) {
        Cursor c = db.rawQuery(sql, null);
        long n = c.moveToFirst() ? c.getLong(0) : 0;
        c.close();
        return n;
    }

    /** Counts of any (possibly older-schema) database file: backup preview. */
    static Counts countsOf(SQLiteDatabase db) {
        Counts k = new Counts();
        k.products = countOf(db, "SELECT COUNT(*) FROM products");
        boolean arch = hasColumn(db, "customers", "archived");
        k.customers = countOf(db, arch
                ? "SELECT COUNT(*) FROM customers WHERE archived=0"
                : "SELECT COUNT(*) FROM customers");
        k.archivedCustomers = arch
                ? countOf(db, "SELECT COUNT(*) FROM customers WHERE archived=1") : 0;
        k.sales = countOf(db, "SELECT COUNT(*) FROM sales");
        k.cancelledSales = hasColumn(db, "sales", "cancelled")
                ? countOf(db, "SELECT COUNT(*) FROM sales WHERE cancelled=1") : 0;
        k.debtEntries = countOf(db, "SELECT COUNT(*) FROM debt_entries");
        Cursor c = db.rawQuery(
                "SELECT COALESCE(SUM(CASE WHEN bal>0 THEN bal ELSE 0 END),0),"
                + "COALESCE(SUM(CASE WHEN bal<0 THEN -bal ELSE 0 END),0) FROM ("
                + "SELECT COALESCE(SUM(CASE WHEN d.type='charge' THEN d.amount"
                + " ELSE -d.amount END),0) bal FROM customers c"
                + " LEFT JOIN debt_entries d ON d.customer_id=c.id GROUP BY c.id)", null);
        if (c.moveToFirst()) { k.totalDebt = c.getLong(0); k.totalCredit = c.getLong(1); }
        c.close();
        return k;
    }

    public Counts counts() { return countsOf(getReadableDatabase()); }

    // ---------- seed ----------
    /** Parse the starter catalog. Throws on unreadable asset — callers
     *  must report failure honestly, never toast a fake success. */
    private List<ContentValues> parseSeed() throws Exception {
        JSONArray arr = new JSONObject(readAsset("seed-products.json"))
                .getJSONArray("products");
        List<ContentValues> out = new ArrayList<ContentValues>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            boolean w = o.optBoolean("weightBased", false);
            ContentValues v = new ContentValues();
            v.put("name", o.optString("name"));
            v.put("barcode", Barcodes.canonical(o.optString("barcode", "")));
            v.put("price", o.optLong("price"));
            // Honest seed: purchase cost unknown (0), stock untracked.
            // No invented 24 pieces / 10 kg / ~88% cost — the owner
            // counts and prices his own shop; profit stays "unknown"
            // until he writes a real cost.
            v.put("cost", 0);
            v.put("stock", 0);
            v.put("stock_tracked", 0);
            v.put("category", o.optString("category", ""));
            v.put("name_norm", productNorm(o.optString("name"),
                    o.optString("category", ""),
                    Barcodes.canonical(o.optString("barcode", ""))));
            v.put("weight_based", w ? 1 : 0);
            v.put("unit", o.optString("unit", w ? "كغ" : "حبة"));
            out.add(v);
        }
        if (out.isEmpty()) throw new IllegalStateException("empty seed");
        return out;
    }

    /** Insert seed rows inside the caller's transaction (or its own when
     *  none is active). insertOrThrow: any failure aborts everything. */
    private void insertSeed(SQLiteDatabase db, List<ContentValues> rows) {
        boolean own = !db.inTransaction();
        if (own) db.beginTransaction();
        try {
            for (ContentValues v : rows) db.insertOrThrow("products", null, v);
            if (own) db.setTransactionSuccessful();
        } finally { if (own) db.endTransaction(); }
    }

    /** Retry a failed first-install seed. No-op after an intentional wipe
     *  (wipeAll clears the flag), so empty stays empty when chosen. */
    public boolean ensureSeeded() {
        if (!"1".equals(getMeta("seed_pending"))) return true;
        if (productCount() > 0) { setMeta("seed_pending", "0"); return true; }
        try {
            insertSeed(getWritableDatabase(), parseSeed());
            setMeta("seed_pending", "0");
            return productCount() > 0;
        } catch (Exception e) { return false; }
    }

    private long insertCustomer(SQLiteDatabase db, String name, String phone, long limit) {
        ContentValues v = new ContentValues();
        v.put("name", name); v.put("phone", phone); v.put("debt_limit", limit);
        v.put("name_norm", customerNorm(name, phone));
        return db.insertOrThrow("customers", null, v);
    }

    /** Append one debt entry. insertOrThrow: a failed charge must roll
     *  back the whole sale, never commit silently uncharged. */
    private long debt(SQLiteDatabase db, long cust, long ts, String type, long amount,
                      String note, long saleId, String kind, long reversedOf) {
        ContentValues v = new ContentValues();
        v.put("customer_id", cust); v.put("ts", ts); v.put("type", type);
        v.put("amount", amount); v.put("note", note);
        if (saleId > 0) v.put("sale_id", saleId); else v.putNull("sale_id");
        v.put("kind", kind);
        if (reversedOf > 0) v.put("reversed_of", reversedOf);
        else v.putNull("reversed_of");
        return db.insertOrThrow("debt_entries", null, v);
    }

    /** «رجّع منتجات البداية» — PRODUCTS ONLY. Sales, debt, customers and
     *  day closes are untouched. Atomic: parse first, then delete+seed in
     *  one transaction; on any failure the old products stay.
     *  @return seeded product count, or -1 on failure (nothing changed). */
    public int reseedProducts() {
        List<ContentValues> rows;
        try { rows = parseSeed(); } catch (Exception e) { return -1; }
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("products", null, null);
            insertSeed(db, rows);
            if (countOf(db, "SELECT COUNT(*) FROM products") != rows.size())
                throw new IllegalStateException("seed count mismatch");
            setMeta(db, "seed_pending", "0");
            db.setTransactionSuccessful();
            return rows.size();
        } catch (Exception e) {
            return -1;
        } finally { db.endTransaction(); }
    }

    /** «امسح كلش» — every shop row. Meta (backup timestamp) survives so
     *  the reminder does not nag an empty shop. Caller snapshots first. */
    public void wipeAll() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("cart_lines", null, null);
            try { db.delete("stock_movements", null, null); }
            catch (Exception ignored) {}
            db.delete("sale_items", null, null);
            db.delete("sales", null, null);
            db.delete("debt_entries", null, null);
            db.delete("customers", null, null);
            db.delete("products", null, null);
            db.delete("off_cache", null, null);
            db.delete("day_closes", null, null);
            setMeta(db, "seed_pending", "0");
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
        p.stockTracked = c.getColumnCount() > 10 && c.getInt(10) == 1;
        p.expiryTs = c.getColumnCount() > 11 ? c.getLong(11) : 0;
        return p;
    }
    private static final String PCOLS = "id,name,barcode,price,cost,stock,category,weight_based,unit,photo,stock_tracked,expiry_ts";

    /** Normalized Arabic search: every query token must match the
     *  folded name/category/barcode key (ة=ه, همزات, ڨ=ق, accents,
     *  Arabic-Indic digits). LIKE wildcards in the query are escaped. */
    public List<Product> products(String query, String category) {
        List<Product> out = new ArrayList<Product>();
        StringBuilder sql = new StringBuilder("SELECT " + PCOLS + " FROM products WHERE 1=1");
        List<String> args = new ArrayList<String>();
        String q = Catalog.normalizeText(query == null ? "" : query);
        if (!q.isEmpty()) {
            for (String tok : q.split(" ")) {
                sql.append(" AND name_norm LIKE ? ESCAPE '\\'");
                args.add("%" + escapeLike(tok) + "%");
            }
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

    static String escapeLike(String t) {
        return t.replace("\\", "\\\\").replace("%", "\\%")
                .replace("_", "\\_");
    }

    /** Batch exists-check for catalog results: one IN query instead of
     *  a byBarcode (variant loop) per row on the UI thread. */
    public java.util.Set<String> existingBarcodes(java.util.Collection<String> codes) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        if (codes == null || codes.isEmpty()) return out;
        List<String> all = new ArrayList<String>();
        for (String c : codes) all.addAll(Barcodes.variants(c));
        for (int i = 0; i < all.size(); i += 400) {
            List<String> chunk = all.subList(i, Math.min(all.size(), i + 400));
            StringBuilder marks = new StringBuilder();
            for (int j = 0; j < chunk.size(); j++)
                marks.append(j == 0 ? "?" : ",?");
            Cursor c = getReadableDatabase().rawQuery(
                    "SELECT barcode FROM products WHERE barcode IN ("
                    + marks + ")", chunk.toArray(new String[0]));
            while (c.moveToNext()) out.add(c.getString(0));
            c.close();
        }
        // Map variant hits back to the queried canonical codes.
        java.util.Set<String> hit = new java.util.HashSet<String>();
        for (String code : codes)
            for (String v : Barcodes.variants(code))
                if (out.contains(v)) { hit.add(code); break; }
        return hit;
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

    /** True when a catalog load could heal missing photos and has not
     *  already run for this catalog: gates the lazy preload so a shop
     *  with complete photos never pays the 29k parse at cold start. */
    public boolean photoBackfillPending() {
        if ("1".equals(getMeta("photo_backfill_done"))) return false;
        return countOf(getReadableDatabase(),
                "SELECT COUNT(*) FROM products"
                + " WHERE (photo IS NULL OR photo='') AND barcode<>''") > 0;
    }

    public void markPhotoBackfillDone() { setMeta("photo_backfill_done", "1"); }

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
        if (p == null || !Money.validName(p.name)
                || !Money.validPrice(p.price) || !Money.validCost(p.cost)
                || !Money.validStock(p.stock, p.weightBased)) return -1;
        p.name = p.name.trim();
        String canon = Barcodes.canonical(p.barcode);
        if (canon.length() > 32) return -1;
        SQLiteDatabase db = getWritableDatabase();
        Product existing = canon.isEmpty() ? null : byBarcode(canon);
        long targetId;
        if (existing != null && existing.id != p.id) {
            if (p.id > 0) return -1; // would steal another product's barcode
            targetId = existing.id;  // register-known-code: update, no duplicate
            if (!p.stockTracked && existing.stockTracked) {
                p.stock = existing.stock; p.stockTracked = true;
            }
            if (nz(p.photo).isEmpty()) p.photo = existing.photo;
            if (p.cost <= 0) p.cost = existing.cost;
        } else {
            targetId = p.id;
        }
        if (nz(p.photo).isEmpty() && !canon.isEmpty()) {
            Catalog.Entry e = Catalog.lookup(canon);
            if (e != null && !e.photo.isEmpty()) p.photo = e.photo;
        }
        Product before = targetId > 0 ? byId(targetId) : null;
        ContentValues v = new ContentValues();
        v.put("name", p.name); v.put("barcode", canon);
        v.put("price", p.price); v.put("cost", p.cost); v.put("stock", p.stock);
        v.put("category", p.category == null ? "" : p.category.trim());
        v.put("weight_based", p.weightBased ? 1 : 0);
        v.put("unit", p.weightBased ? "كغ" : (p.unit == null || p.unit.isEmpty() ? "حبة" : p.unit));
        v.put("photo", nz(p.photo));
        v.put("name_norm", productNorm(p.name, p.category, canon));
        v.put("stock_tracked", p.stockTracked ? 1 : 0);
        if (!p.stockTracked) v.put("stock", 0);
        v.put("expiry_ts", Math.max(0, p.expiryTs));
        long id;
        db.beginTransaction();
        try {
            if (targetId > 0) {
                int rows = db.update("products", v, "id=?",
                        new String[]{String.valueOf(targetId)});
                if (rows <= 0) return -1;
                id = targetId;
            } else {
                id = db.insertOrThrow("products", null, v);
                if (id <= 0) return -1;
            }
            // Absolute stock edit = stocktake correction, logged as
            // an 'adjust' movement whenever the counted number moves.
            long newStock = p.stockTracked ? p.stock : 0;
            long oldStock = before != null && before.stockTracked
                    ? before.stock : 0;
            if (newStock != oldStock && (p.stockTracked
                    || (before != null && before.stockTracked))) {
                logMovement(db, id, p.name, newStock - oldStock, newStock,
                        "adjust", p.cost, p.weightBased,
                        System.currentTimeMillis());
            }
            db.setTransactionSuccessful();
        } catch (Exception e) {
            return -1; // constraint/disk: caller keeps the form
        } finally { db.endTransaction(); }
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
            "SELECT " + PCOLS + " FROM products WHERE stock_tracked=1 AND ((weight_based=0 AND stock<=5) OR (weight_based=1 AND stock<=1000)) ORDER BY stock", null);
        while (c.moveToNext()) out.add(readProduct(c));
        c.close();
        return out;
    }

    private void logMovement(SQLiteDatabase db, long productId, String name,
                             long delta, long stockAfter, String reason,
                             long unitCost, boolean weightBased, long ts) {
        ContentValues v = new ContentValues();
        if (productId > 0) v.put("product_id", productId);
        else v.putNull("product_id");
        v.put("product_name", nz(name));
        v.put("ts", ts); v.put("delta", delta);
        v.put("stock_after", stockAfter);
        v.put("reason", reason);
        v.put("unit_cost", Math.max(0, unitCost));
        v.put("weight_based", weightBased ? 1 : 0);
        db.insertOrThrow("stock_movements", null, v);
    }

    /** «زيد مخزون +N»: increment (never overwrite), optional new
     *  purchase cost, optional expiry (expiryTs >= 0 sets it, -1 keeps).
     *  Untracked product becomes tracked from this count.
     *  @return new stock, or -1 when refused. */
    public long restock(long productId, long qty, long newCost,
                        long expiryTs) {
        Product p = byId(productId);
        if (p == null || qty <= 0
                || !Money.validQty(qty, p.weightBased)) return -1;
        if (newCost > 0 && !Money.validCost(newCost)) return -1;
        long base = p.stockTracked ? p.stock : 0;
        long next = base + qty;
        if (!Money.validStock(next, p.weightBased)) return -1;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("stock", next);
            v.put("stock_tracked", 1);
            if (newCost > 0) v.put("cost", newCost);
            if (expiryTs >= 0) v.put("expiry_ts", expiryTs);
            if (db.update("products", v, "id=?",
                    new String[]{String.valueOf(productId)}) <= 0)
                return -1;
            logMovement(db, productId, p.name, qty, next, "restock",
                    newCost > 0 ? newCost : p.cost, p.weightBased,
                    System.currentTimeMillis());
            db.setTransactionSuccessful();
            return next;
        } catch (Exception e) {
            return -1;
        } finally { db.endTransaction(); }
    }

    public List<StockMovement> stockMovements(long productId, int limit) {
        List<StockMovement> out = new ArrayList<StockMovement>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT id,product_id,product_name,ts,delta,stock_after,"
            + "reason,unit_cost,weight_based FROM stock_movements"
            + " WHERE product_id=? ORDER BY ts DESC,id DESC LIMIT ?",
            new String[]{String.valueOf(productId),
                    String.valueOf(Math.max(1, limit))});
        while (c.moveToNext()) out.add(readMovement(c));
        c.close();
        return out;
    }

    private StockMovement readMovement(Cursor c) {
        StockMovement m = new StockMovement();
        m.id = c.getLong(0); m.productId = c.getLong(1);
        m.productName = nz(c.getString(2)); m.ts = c.getLong(3);
        m.delta = c.getLong(4); m.stockAfter = c.getLong(5);
        m.reason = nz(c.getString(6)); m.unitCost = c.getLong(7);
        m.weightBased = c.getInt(8) == 1;
        return m;
    }

    /** Expired or expiring within 30 days, soonest first. */
    public List<Product> nearExpiry(long now) {
        List<Product> out = new ArrayList<Product>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT " + PCOLS + " FROM products WHERE expiry_ts>0"
            + " AND expiry_ts<=? ORDER BY expiry_ts,name",
            new String[]{String.valueOf(now + 30L * 86400000L)});
        while (c.moveToNext()) out.add(readProduct(c));
        c.close();
        return out;
    }

    /** Tracked, still on the shelf, no sale for 30+ days (or never). */
    public List<Product> staleProducts(long now) {
        List<Product> out = new ArrayList<Product>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT " + prefixCols("p") + ",COALESCE(ls.last_ts,0)"
            + " FROM products p LEFT JOIN ("
            + " SELECT si.product_id pid,MAX(s.ts) last_ts FROM sale_items si"
            + " JOIN sales s ON s.id=si.sale_id WHERE s.cancelled=0"
            + " GROUP BY si.product_id) ls ON ls.pid=p.id"
            + " WHERE p.stock_tracked=1 AND p.stock>0"
            + " AND COALESCE(ls.last_ts,0)<=?"
            + " ORDER BY COALESCE(ls.last_ts,0),p.name",
            new String[]{String.valueOf(now - 30L * 86400000L)});
        while (c.moveToNext()) {
            Product prod = readProduct(c);
            prod.lastSaleTs = c.getLong(12);
            out.add(prod);
        }
        c.close();
        return out;
    }

    private static String prefixCols(String alias) {
        StringBuilder sb = new StringBuilder();
        for (String col : PCOLS.split(",")) {
            if (sb.length() > 0) sb.append(',');
            sb.append(alias).append('.').append(col);
        }
        return sb.toString();
    }

    /** Needs attention: expired / out / near-expiry / low / stale,
     *  worst first, each product once, lastSaleTs filled. */
    public List<Product> needsAttention(long now) {
        java.util.Map<Long, Product> byIdMap =
                new java.util.LinkedHashMap<Long, Product>();
        java.util.Map<Long, Integer> rank =
                new java.util.HashMap<Long, Integer>();
        for (Product prod : nearExpiry(now)) {
            int r = prod.expiryTs < now ? 0 : 2;
            byIdMap.put(prod.id, prod); rank.put(prod.id, r);
        }
        for (Product prod : lowStock()) {
            int r = prod.stock <= 0 ? 1 : 3;
            if (!byIdMap.containsKey(prod.id)) byIdMap.put(prod.id, prod);
            Integer cur = rank.get(prod.id);
            if (cur == null || r < cur) rank.put(prod.id, r);
        }
        for (Product prod : staleProducts(now)) {
            Product cur = byIdMap.get(prod.id);
            if (cur == null) {
                byIdMap.put(prod.id, prod);
                rank.put(prod.id, 4);
            } else {
                cur.lastSaleTs = prod.lastSaleTs;
            }
        }
        List<Product> out = new ArrayList<Product>(byIdMap.values());
        final java.util.Map<Long, Integer> fr = rank;
        java.util.Collections.sort(out, new java.util.Comparator<Product>() {
            @Override public int compare(Product x, Product y) {
                int d = fr.get(x.id) - fr.get(y.id);
                return d != 0 ? d : x.name.compareTo(y.name);
            }
        });
        return out;
    }

    /** Supplier order list: tracked low/out products, emptiest first. */
    public List<Product> orderList() { return lowStock(); }

    // ---------- shop identity (invoice / statement header) ----------
    public String shopName() { return getMeta("shop_name"); }
    public String shopPhone() { return getMeta("shop_phone"); }
    public void setShopIdentity(String name, String phone) {
        setMeta("shop_name", name == null ? "" : name.trim());
        setMeta("shop_phone", phone == null ? "" : phone.trim());
    }

    public int trackedProductCount() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM products WHERE stock_tracked=1", null);
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    public int productCount() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM products", null);
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    // ---------- customers / debt ----------
    private List<Customer> customersWhere(String where) {
        return customersWhere(where, null);
    }

    private List<Customer> customersWhere(String where, String[] args) {
        List<Customer> out = new ArrayList<Customer>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT c.id,c.name,c.phone,c.debt_limit," +
            "COALESCE(SUM(CASE WHEN d.type='charge' THEN d.amount ELSE -d.amount END),0)," +
            "COALESCE(MAX(d.ts),0),c.archived FROM customers c " +
            "LEFT JOIN debt_entries d ON d.customer_id=c.id " +
            where + " GROUP BY c.id ORDER BY 5 DESC,c.name", args);
        while (c.moveToNext()) {
            Customer cu = new Customer();
            cu.id = c.getLong(0); cu.name = c.getString(1); cu.phone = c.getString(2);
            cu.debtLimit = c.getLong(3); cu.balance = c.getLong(4); cu.lastTs = c.getLong(5);
            cu.archived = c.getInt(6) == 1;
            if (cu.phone == null) cu.phone = "";
            out.add(cu);
        }
        c.close();
        fillOldestDebt(out);
        return out;
    }

    /** FIFO oldest-unpaid per customer, one indexed query per chunk. */
    private void fillOldestDebt(List<Customer> customers) {
        java.util.Map<Long, Customer> byIdMap =
                new java.util.HashMap<Long, Customer>();
        for (Customer cu : customers) if (cu.balance > 0) byIdMap.put(cu.id, cu);
        if (byIdMap.isEmpty()) return;
        List<Long> ids = new ArrayList<Long>(byIdMap.keySet());
        for (int i = 0; i < ids.size(); i += 400) {
            List<Long> chunk = ids.subList(i, Math.min(ids.size(), i + 400));
            StringBuilder marks = new StringBuilder();
            String[] args = new String[chunk.size()];
            for (int j = 0; j < chunk.size(); j++) {
                marks.append(j == 0 ? "?" : ",?");
                args[j] = String.valueOf(chunk.get(j));
            }
            Cursor c = getReadableDatabase().rawQuery(
                "SELECT customer_id,ts,type,amount FROM debt_entries"
                + " WHERE customer_id IN (" + marks + ")"
                + " ORDER BY customer_id,ts,id", args);
            long curId = -1;
            List<Long> ts = new ArrayList<Long>();
            List<Long> amt = new ArrayList<Long>();
            List<Boolean> ch = new ArrayList<Boolean>();
            while (c.moveToNext()) {
                long cid = c.getLong(0);
                if (cid != curId) {
                    applyOldest(byIdMap, curId, ts, amt, ch);
                    curId = cid;
                    ts.clear(); amt.clear(); ch.clear();
                }
                ts.add(c.getLong(1));
                ch.add("charge".equals(c.getString(2)));
                amt.add(c.getLong(3));
            }
            applyOldest(byIdMap, curId, ts, amt, ch);
            c.close();
        }
    }

    private void applyOldest(java.util.Map<Long, Customer> byIdMap, long id,
                             List<Long> ts, List<Long> amt,
                             List<Boolean> ch) {
        Customer cu = byIdMap.get(id);
        if (cu == null || ts.isEmpty()) return;
        long[] t = new long[ts.size()];
        long[] a2 = new long[ts.size()];
        boolean[] b = new boolean[ts.size()];
        for (int i = 0; i < ts.size(); i++) {
            t[i] = ts.get(i); a2[i] = amt.get(i); b[i] = ch.get(i);
        }
        cu.oldestDebtTs = Money.oldestUnpaidTs(t, a2, b);
    }

    /** Active customers only — archived keep history but leave every list,
     *  picker, badge and total. */
    public List<Customer> customers() { return customersWhere("WHERE c.archived=0"); }

    /** Normalized Arabic search over active customers (name + phone):
     *  «امين» finds «أمين», «زبده»-style ة/ه folding, phone digits in
     *  either script. Empty query = everyone. */
    public List<Customer> customers(String query) {
        String q = Catalog.normalizeText(query == null ? "" : query);
        if (q.isEmpty()) return customers();
        StringBuilder where = new StringBuilder("WHERE c.archived=0");
        List<String> args = new ArrayList<String>();
        for (String tok : q.split(" ")) {
            where.append(" AND c.name_norm LIKE ? ESCAPE '\\'");
            args.add("%" + escapeLike(tok) + "%");
        }
        return customersWhere(where.toString(), args.toArray(new String[0]));
    }

    /** Possible duplicates of a (name, phone): same normalized name or
     *  same phone digits, active or archived. The UI warns before a
     *  second ledger for the same person splits the debt. */
    public List<Customer> findCustomerDuplicates(String name, String phone,
                                                 long excludeId) {
        List<Customer> out = new ArrayList<Customer>();
        String nName = Catalog.normalizeText(name == null ? "" : name);
        String nPhone = Money.waNumber(phone == null ? "" : phone);
        if (nName.isEmpty() && nPhone.isEmpty()) return out;
        for (Customer cu : customersWhere("WHERE c.id<>" + excludeId)) {
            boolean sameName = !nName.isEmpty()
                    && nName.equals(Catalog.normalizeText(cu.name));
            boolean samePhone = !nPhone.isEmpty()
                    && nPhone.equals(Money.waNumber(cu.phone));
            if (sameName || samePhone) out.add(cu);
        }
        return out;
    }

    /** Customers who owe money — one aggregate, for the tab badge. */
    public int owingCount() {
        return (int) countOf(getReadableDatabase(),
            "SELECT COUNT(*) FROM (SELECT c.id,"
            + "COALESCE(SUM(CASE WHEN d.type='charge' THEN d.amount"
            + " ELSE -d.amount END),0) bal FROM customers c"
            + " LEFT JOIN debt_entries d ON d.customer_id=c.id"
            + " WHERE c.archived=0 GROUP BY c.id HAVING bal>0)");
    }

    public List<Customer> archivedCustomers() {
        return customersWhere("WHERE c.archived=1");
    }

    public Customer customer(long id) {
        List<Customer> r = customersWhere(
                "WHERE c.archived=0 AND c.id=" + id);
        return r.isEmpty() ? null : r.get(0);
    }

    /** Any customer incl. archived (history / guards). */
    public Customer customerAny(long id) {
        List<Customer> r = customersWhere("WHERE c.id=" + id);
        return r.isEmpty() ? null : r.get(0);
    }

    public long addCustomer(String name, String phone, long limit) {
        if (!Money.validName(name) || !Money.validLimit(limit)) return -1;
        try {
            return insertCustomer(getWritableDatabase(), name.trim(),
                    phone == null ? "" : phone.trim(), limit);
        } catch (Exception e) {
            return -1;
        }
    }

    public boolean updateCustomer(Customer cu) {
        if (cu == null || !Money.validName(cu.name)
                || !Money.validLimit(cu.debtLimit)) return false;
        ContentValues v = new ContentValues();
        v.put("name", cu.name.trim()); v.put("phone", nz(cu.phone));
        v.put("debt_limit", cu.debtLimit);
        v.put("name_norm", customerNorm(cu.name, cu.phone));
        try {
            return getWritableDatabase().update("customers", v, "id=?",
                    new String[]{String.valueOf(cu.id)}) > 0;
        } catch (Exception e) {
            return false;
        }
    }

    public static final int DELETE_BLOCKED = 0;
    public static final int DELETED = 1;
    public static final int ARCHIVED = 2;

    public long customerEntryCount(long id) {
        return countOf(getReadableDatabase(),
                "SELECT COUNT(*) FROM debt_entries WHERE customer_id=" + id);
    }

    /** Delete guard: a non-zero balance (owed either way) can never be
     *  deleted or archived away. Zero balance with history archives —
     *  ledger and sale names survive. Zero balance, no history deletes. */
    public int deleteCustomer(long id) {
        Customer cu = customerAny(id);
        if (cu == null) return DELETE_BLOCKED;
        if (cu.balance != 0) return DELETE_BLOCKED;
        long entries = customerEntryCount(id);
        long sales = countOf(getReadableDatabase(),
                "SELECT COUNT(*) FROM sales WHERE customer_id=" + id);
        SQLiteDatabase db = getWritableDatabase();
        if (entries > 0 || sales > 0) {
            ContentValues v = new ContentValues();
            v.put("archived", 1);
            return db.update("customers", v, "id=?",
                    new String[]{String.valueOf(id)}) > 0 ? ARCHIVED : DELETE_BLOCKED;
        }
        return db.delete("customers", "id=?",
                new String[]{String.valueOf(id)}) > 0 ? DELETED : DELETE_BLOCKED;
    }

    public boolean unarchiveCustomer(long id) {
        ContentValues v = new ContentValues();
        v.put("archived", 0);
        return getWritableDatabase().update("customers", v, "id=?",
                new String[]{String.valueOf(id)}) > 0;
    }

    public List<DebtEntry> ledger(long customerId) {
        List<DebtEntry> out = new ArrayList<DebtEntry>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT id,customer_id,ts,type,amount,note,sale_id,kind,reversed_of"
            + " FROM debt_entries WHERE customer_id=? ORDER BY ts,id",
            new String[]{String.valueOf(customerId)});
        while (c.moveToNext()) {
            DebtEntry e = new DebtEntry();
            e.id = c.getLong(0); e.customerId = c.getLong(1); e.ts = c.getLong(2);
            e.type = c.getString(3); e.amount = c.getLong(4); e.note = c.getString(5);
            e.saleId = c.getLong(6); e.kind = nz(c.getString(7));
            e.reversedOf = c.getLong(8);
            if (e.note == null) e.note = "";
            out.add(e);
        }
        c.close();
        return out;
    }

    private boolean activeCustomer(long id) {
        Customer cu = customerAny(id);
        return cu != null && !cu.archived;
    }

    /** Real cash repayment (counts in expected cash). @return entry id or -1. */
    public long addPayment(long customerId, long amount, String note) {
        if (!Money.validAmount(amount) || !activeCustomer(customerId)) return -1;
        try {
            return debt(getWritableDatabase(), customerId, System.currentTimeMillis(),
                    "payment", amount, note == null ? "" : note, 0, "payment", 0);
        } catch (Exception e) { return -1; }
    }

    /** Manual entry: charge = عليه بلا بيعة (سلف/قضية), payment = خلاص
     *  نقدي. Documented by its note; kind='manual'. */
    public long addManualEntry(long customerId, boolean charge, long amount, String note) {
        if (!Money.validAmount(amount) || !activeCustomer(customerId)) return -1;
        try {
            return debt(getWritableDatabase(), customerId, System.currentTimeMillis(),
                    charge ? "charge" : "payment", amount,
                    note == null || note.trim().isEmpty() ? "قيد يدوي" : note.trim(),
                    0, "manual", 0);
        } catch (Exception e) { return -1; }
    }

    /** Opening balance from the paper ledger. Not a sale, not cash. */
    public long addOpeningBalance(long customerId, long amount, String note) {
        if (!Money.validAmount(amount) || !activeCustomer(customerId)) return -1;
        try {
            return debt(getWritableDatabase(), customerId, System.currentTimeMillis(),
                    "charge", amount,
                    note == null || note.trim().isEmpty() ? "دين قديم" : note.trim(),
                    0, "opening", 0);
        } catch (Exception e) { return -1; }
    }

    public DebtEntry debtEntry(long entryId) {
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT id,customer_id,ts,type,amount,note,sale_id,kind,reversed_of"
            + " FROM debt_entries WHERE id=?", new String[]{String.valueOf(entryId)});
        DebtEntry e = null;
        if (c.moveToFirst()) {
            e = new DebtEntry();
            e.id = c.getLong(0); e.customerId = c.getLong(1); e.ts = c.getLong(2);
            e.type = c.getString(3); e.amount = c.getLong(4); e.note = nz(c.getString(5));
            e.saleId = c.getLong(6); e.kind = nz(c.getString(7));
            e.reversedOf = c.getLong(8);
        }
        c.close();
        return e;
    }

    public boolean isReversed(long entryId) {
        return countOf(getReadableDatabase(),
                "SELECT COUNT(*) FROM debt_entries WHERE reversed_of=" + entryId) > 0;
    }

    /** Reverse one entry with a linked opposite entry (append-only; the
     *  original stays). Blocked: already reversed, reversing a reversal,
     *  and sale charges — those go through cancelSale so stock/profit
     *  reverse too. No cash moves: kind='reversal' never counts as خلاص.
     *  @return new entry id, or -1 when refused. */
    public long reverseEntry(long entryId, String reason) {
        DebtEntry e = debtEntry(entryId);
        if (e == null || e.amount <= 0) return -1;
        if ("reversal".equals(e.kind) || "cancel_sale".equals(e.kind)) return -1;
        if (e.saleId > 0) return -1;
        if (isReversed(entryId)) return -1;
        if (!activeCustomer(e.customerId)) return -1;
        String note = "عكس: " + (e.note.isEmpty() ? Money.fmt(e.amount) : e.note)
                + (reason == null || reason.trim().isEmpty() ? "" : " — " + reason.trim());
        try {
            return debt(getWritableDatabase(), e.customerId, System.currentTimeMillis(),
                    "charge".equals(e.type) ? "payment" : "charge",
                    e.amount, note, 0, "reversal", e.id);
        } catch (Exception ex) { return -1; }
    }

    /** One aggregate query (was: load every customer + ledger sum). */
    public long totalDebt() {
        return countOf(getReadableDatabase(),
            "SELECT COALESCE(SUM(bal),0) FROM (SELECT "
            + "COALESCE(SUM(CASE WHEN d.type='charge' THEN d.amount"
            + " ELSE -d.amount END),0) bal FROM customers c"
            + " LEFT JOIN debt_entries d ON d.customer_id=c.id"
            + " WHERE c.archived=0 GROUP BY c.id HAVING bal>0)");
    }

    /** Cash debt repayments received in [from,to): real خلاص only —
     *  reversals, sale cancels and opening balances move no cash, and a
     *  payment that was later reversed (typo) never arrived. */
    public long debtPaymentsBetween(long from, long to) {
        return countOf(getReadableDatabase(),
            "SELECT COALESCE(SUM(amount),0) FROM debt_entries WHERE type='payment'"
            + " AND kind IN ('','payment','manual') AND ts>=" + from + " AND ts<" + to
            + " AND id NOT IN (SELECT reversed_of FROM debt_entries"
            + " WHERE kind='reversal' AND reversed_of>0)");
    }


    // ---------- sales ----------
    /** Records a sale, decrements stock, charges debt when paymentType=debt.
     *  One transaction, insertOrThrow throughout: any failure rolls back
     *  and returns -1 (caller keeps the cart). A debt sale without a real
     *  active customer is refused, never recorded uncharged. */
    public long recordSale(List<CartLine> lines, String paymentType, long customerId) {
        if (lines == null || lines.isEmpty()
                || lines.size() > Money.MAX_CART_LINES) return -1;
        boolean isDebt = "debt".equals(paymentType);
        if (!isDebt && !"cash".equals(paymentType)) return -1;
        String customerName = "";
        if (isDebt) {
            Customer cu = customerAny(customerId);
            if (cu == null || cu.archived) return -1;
            customerName = cu.name;
        }
        long total = 0, profit = 0;
        StringBuilder note = new StringBuilder();
        for (CartLine l : lines) {
            if (l == null || l.product == null
                    || !Money.validQty(l.qty, l.product.weightBased)
                    || !Money.validPrice(l.product.price)
                    || !Money.validCost(l.product.cost)
                    || !Money.validName(l.product.name)) return -1;
            try {
                total = Math.addExact(total, l.total());
                profit = Math.addExact(profit, l.profit());
            } catch (ArithmeticException e) {
                return -1;
            }
            if (total > Money.MAX_AMOUNT) return -1;
            if (note.length() > 0) note.append("، ");
            note.append("\u2068").append(l.product.name);
            if (l.product.weightBased) note.append(" ").append(Money.weightLabel(l.qty));
            else if (l.qty > 1) note.append(" ×").append(l.qty);
            note.append("\u2069");
        }
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();
        db.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("ts", now);
            v.put("total", total); v.put("profit", profit);
            v.put("payment_type", paymentType);
            if (isDebt) v.put("customer_id", customerId);
            else v.putNull("customer_id");
            v.put("customer_name", customerName);
            long saleId = db.insertOrThrow("sales", null, v);
            for (CartLine l : lines) {
                ContentValues iv = new ContentValues();
                iv.put("sale_id", saleId);
                if (l.product.id > 0) iv.put("product_id", l.product.id);
                else iv.putNull("product_id");
                iv.put("name", l.product.name); iv.put("qty", l.qty);
                iv.put("price", l.product.price); iv.put("cost", l.product.cost);
                iv.put("weight_based", l.product.weightBased ? 1 : 0);
                iv.put("stock_tracked", l.product.stockTracked ? 1 : 0);
                db.insertOrThrow("sale_items", null, iv);
                if (l.product.stockTracked && l.product.id > 0) {
                    long cur = countOf(db, "SELECT COALESCE(stock,0)"
                            + " FROM products WHERE id=" + l.product.id);
                    db.execSQL("UPDATE products SET stock=stock-? WHERE id=?",
                               new Object[]{l.qty, l.product.id});
                    logMovement(db, l.product.id, l.product.name, -l.qty,
                            cur - l.qty, "sale", l.product.cost,
                            l.product.weightBased, now);
                }
            }
            if (isDebt) {
                debt(db, customerId, now, "charge", total, note.toString(),
                     saleId, "sale", 0);
            }
            db.setTransactionSuccessful();
            return saleId;
        } catch (Exception e) {
            return -1;
        } finally { db.endTransaction(); }
    }

    /** Cancel a sale: stock returns, the debt charge is reversed with a
     *  linked entry (kind='cancel_sale', no cash counted), and the sale
     *  stays visible as ملغاة but leaves every total/profit/top list.
     *  If the customer already repaid part, the full reversal leaves him
     *  in credit («عندو عندنا») — the shop owes him that money back.
     *  @return true when this call cancelled it. */
    public boolean cancelSale(long saleId) {
        Sale s = saleById(saleId);
        if (s == null || s.cancelled) return false;
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();
        db.beginTransaction();
        try {
            // re-check inside the transaction (double-tap / stale screen)
            if (countOf(db, "SELECT COUNT(*) FROM sales WHERE id=" + saleId
                    + " AND cancelled=0") == 0) return false;
            Cursor c = db.rawQuery(
                    "SELECT product_id,qty,stock_tracked,name,weight_based,cost"
                    + " FROM sale_items WHERE sale_id=?",
                    new String[]{String.valueOf(saleId)});
            java.util.List<Object[]> restore =
                    new java.util.ArrayList<Object[]>();
            while (c.moveToNext()) {
                if (c.getInt(2) == 1 && c.getLong(0) > 0)
                    restore.add(new Object[]{c.getLong(0), c.getLong(1),
                            nz(c.getString(3)), c.getInt(4) == 1,
                            c.getLong(5)});
            }
            c.close();
            for (Object[] r : restore) {
                long pid = (Long) r[0], qty = (Long) r[1];
                long cur = countOf(db, "SELECT COALESCE(stock,0)"
                        + " FROM products WHERE id=" + pid);
                db.execSQL("UPDATE products SET stock=stock+? WHERE id=?",
                        new Object[]{qty, pid});
                logMovement(db, pid, (String) r[2], qty, cur + qty,
                        "cancel", (Long) r[4], (Boolean) r[3], now);
            }
            if ("debt".equals(s.paymentType) && s.customerId > 0) {
                Cursor dc = db.rawQuery(
                        "SELECT id,amount FROM debt_entries WHERE sale_id=?"
                        + " AND type='charge' ORDER BY id LIMIT 1",
                        new String[]{String.valueOf(saleId)});
                if (dc.moveToFirst()) {
                    long chargeId = dc.getLong(0), amount = dc.getLong(1);
                    dc.close();
                    if (countOf(db, "SELECT COUNT(*) FROM debt_entries"
                            + " WHERE reversed_of=" + chargeId) == 0) {
                        debt(db, s.customerId, now, "payment", amount,
                             "إلغاء بيعة #" + saleId, saleId, "cancel_sale", chargeId);
                    }
                } else {
                    dc.close();
                }
            }
            ContentValues v = new ContentValues();
            v.put("cancelled", 1); v.put("cancelled_ts", now);
            if (db.update("sales", v, "id=?",
                    new String[]{String.valueOf(saleId)}) <= 0)
                throw new IllegalStateException("cancel update failed");
            db.setTransactionSuccessful();
            return true;
        } catch (Exception e) {
            return false;
        } finally { db.endTransaction(); }
    }

    /** Cash handed back in [from,to) for cash sales made BEFORE the window
     *  and cancelled inside it. Same-window cancels already leave cash
     *  sales, so counting them again would subtract twice. */
    public long cashRefundsBetween(long from, long to) {
        return countOf(getReadableDatabase(),
            "SELECT COALESCE(SUM(total),0) FROM sales WHERE cancelled=1"
            + " AND payment_type='cash' AND ts<" + from
            + " AND cancelled_ts>=" + from + " AND cancelled_ts<" + to);
    }

    public long cashSalesBetween(long from, long to) {
        return countOf(getReadableDatabase(),
            "SELECT COALESCE(SUM(total),0) FROM sales WHERE cancelled=0"
            + " AND payment_type='cash' AND ts>=" + from + " AND ts<" + to);
    }

    // ---------- day close ----------
    public DayClose dayClose(long dayStart) {
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT day_start,ts,cash_sales,debt_payments,cash_refunds,expenses,"
            + "expected,counted,diff FROM day_closes WHERE day_start=?",
            new String[]{String.valueOf(dayStart)});
        DayClose d = null;
        if (c.moveToFirst()) {
            d = new DayClose();
            d.dayStart = c.getLong(0); d.ts = c.getLong(1); d.cashSales = c.getLong(2);
            d.debtPayments = c.getLong(3); d.cashRefunds = c.getLong(4);
            d.expenses = c.getLong(5); d.expected = c.getLong(6);
            d.counted = c.getLong(7); d.diff = c.getLong(8);
        }
        c.close();
        return d;
    }

    /** Close [dayStart, dayStart+1day): expected = cash sales + debt
     *  repayments received − cash refunds − expenses/withdrawal.
     *  Re-closing the same day updates the saved record. */
    public DayClose saveDayClose(long dayStart, long counted, long expenses) {
        if (counted < 0 || counted > Money.MAX_AMOUNT
                || expenses < 0 || expenses > Money.MAX_AMOUNT) return null;
        long to = dayStart + 86400000L;
        DayClose d = new DayClose();
        d.dayStart = dayStart;
        d.ts = System.currentTimeMillis();
        d.cashSales = cashSalesBetween(dayStart, to);
        d.debtPayments = debtPaymentsBetween(dayStart, to);
        d.cashRefunds = cashRefundsBetween(dayStart, to);
        d.expenses = Math.max(0, expenses);
        d.expected = Money.expectedCash(d.cashSales, d.debtPayments,
                d.cashRefunds, d.expenses);
        d.counted = counted;
        d.diff = counted - d.expected;
        ContentValues v = new ContentValues();
        v.put("day_start", d.dayStart); v.put("ts", d.ts);
        v.put("cash_sales", d.cashSales); v.put("debt_payments", d.debtPayments);
        v.put("cash_refunds", d.cashRefunds); v.put("expenses", d.expenses);
        v.put("expected", d.expected); v.put("counted", d.counted);
        v.put("diff", d.diff);
        try {
            long r = getWritableDatabase().insertWithOnConflict(
                    "day_closes", null, v, SQLiteDatabase.CONFLICT_REPLACE);
            return r > 0 ? d : null;
        } catch (Exception e) {
            return null;
        }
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

    /** SQL aggregate: non-cancelled sales total in [from,to). */
    public long salesTotalBetween(long from, long to) {
        return countOf(getReadableDatabase(),
            "SELECT COALESCE(SUM(total),0) FROM sales WHERE cancelled=0"
            + " AND ts>=" + from + " AND ts<" + to);
    }

    /** Newest sales in [from,to), SQL LIMIT (declared by the caller).
     *  Fetch limit+1 to know whether older sales were cut. */
    public List<Sale> salesBetweenLimit(long from, long to, int limit) {
        return salesBetween(from, to, limit);
    }

    /** Sales in [from, to), newest first, cancelled included (marked) so
     *  history shows them; aggregations must skip s.cancelled. Profit
     *  recomputed from items: only known-cost items count. */
    public List<Sale> salesBetween(long from, long to) {
        return salesBetween(from, to, -1);
    }

    private List<Sale> salesBetween(long from, long to, int limit) {
        List<Sale> out = new ArrayList<Sale>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT s.id,s.ts,s.total,s.payment_type,s.customer_id,"
            + "COALESCE(NULLIF(s.customer_name,''),cu.name,''),s.cancelled,s.cancelled_ts "
            + "FROM sales s LEFT JOIN customers cu ON cu.id=s.customer_id "
            + "WHERE s.ts>=? AND s.ts<? ORDER BY s.ts DESC"
            + (limit > 0 ? " LIMIT " + limit : ""),
            new String[]{String.valueOf(from), String.valueOf(to)});
        while (c.moveToNext()) {
            Sale s = new Sale();
            s.id = c.getLong(0); s.ts = c.getLong(1); s.total = c.getLong(2);
            s.paymentType = c.getString(3);
            s.customerId = c.getLong(4); s.customerName = c.getString(5);
            s.cancelled = c.getInt(6) == 1; s.cancelledTs = c.getLong(7);
            out.add(s);
        }
        c.close();
        fillItemsAggregates(out);
        return out;
    }

    /** Items summary + profit for a page of sales in ONE extra query
     *  (was 1 + 2N: summary and profit cursors per sale, each scanning
     *  sale_items). Rounding stays per-line in Java, identical math. */
    private void fillItemsAggregates(List<Sale> sales) {
        if (sales.isEmpty()) return;
        java.util.Map<Long, Sale> byId = new java.util.HashMap<Long, Sale>();
        java.util.Map<Long, StringBuilder> summaries =
                new java.util.HashMap<Long, StringBuilder>();
        for (Sale s : sales) {
            byId.put(s.id, s);
            summaries.put(s.id, new StringBuilder());
            s.profit = 0; s.knownCostRevenue = 0; s.profitPartial = false;
        }
        List<Long> ids = new ArrayList<Long>(byId.keySet());
        for (int i = 0; i < ids.size(); i += 400) {
            List<Long> chunk = ids.subList(i, Math.min(ids.size(), i + 400));
            StringBuilder marks = new StringBuilder();
            String[] args = new String[chunk.size()];
            for (int j = 0; j < chunk.size(); j++) {
                marks.append(j == 0 ? "?" : ",?");
                args[j] = String.valueOf(chunk.get(j));
            }
            Cursor c = getReadableDatabase().rawQuery(
                    "SELECT sale_id,name,qty,price,cost,weight_based"
                    + " FROM sale_items WHERE sale_id IN (" + marks + ")"
                    + " ORDER BY sale_id,id", args);
            while (c.moveToNext()) {
                Sale s = byId.get(c.getLong(0));
                if (s == null) continue;
                String name = nz(c.getString(1));
                long qty = c.getLong(2), price = c.getLong(3), cost = c.getLong(4);
                boolean w = c.getInt(5) == 1;
                StringBuilder sb = summaries.get(s.id);
                if (sb.length() > 0) sb.append("، ");
                sb.append("\u2068").append(name);
                if (w) sb.append(" ").append(Money.weightLabel(qty));
                else if (qty > 1) sb.append(" ×").append(qty);
                sb.append("\u2069");
                long lineTotal = Money.lineTotal(price, qty, w);
                if (Money.costKnown(cost)) {
                    s.profit += Money.lineProfit(price, cost, qty, w);
                    s.knownCostRevenue += lineTotal;
                } else if (lineTotal > 0) {
                    s.profitPartial = true;
                }
            }
            c.close();
        }
        for (Sale s : sales) s.itemsSummary = summaries.get(s.id).toString();
    }

    private void fillProfit(Sale s) {
        List<Sale> one = new ArrayList<Sale>();
        one.add(s);
        fillItemsAggregates(one);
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
            "SELECT s.id,s.ts,s.total,s.payment_type,s.customer_id,"
            + "COALESCE(NULLIF(s.customer_name,''),cu.name,''),s.cancelled,s.cancelled_ts "
            + "FROM sales s LEFT JOIN customers cu ON cu.id=s.customer_id WHERE s.id=?",
            new String[]{String.valueOf(saleId)});
        Sale s = null;
        if (c.moveToFirst()) {
            s = new Sale();
            s.id = c.getLong(0); s.ts = c.getLong(1); s.total = c.getLong(2);
            s.paymentType = c.getString(3);
            s.customerId = c.getLong(4); s.customerName = c.getString(5);
            s.cancelled = c.getInt(6) == 1; s.cancelledTs = c.getLong(7);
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

    // ---------- persistent cart ----------
    /** Save the in-progress cart so process death / Back / a flat
     *  battery mid-sale loses nothing. One transaction, insertOrThrow:
     *  a failed save keeps the previous cart, never a half cart. */
    public boolean saveCart(java.util.Map<Long, Long> cart) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("cart_lines", null, null);
            long now = System.currentTimeMillis();
            if (cart != null) {
                for (java.util.Map.Entry<Long, Long> e : cart.entrySet()) {
                    if (e.getKey() == null || e.getValue() == null
                            || e.getKey() <= 0 || e.getValue() <= 0) continue;
                    ContentValues v = new ContentValues();
                    v.put("product_id", e.getKey());
                    v.put("qty", e.getValue());
                    v.put("ts", now);
                    db.insertOrThrow("cart_lines", null, v);
                }
            }
            db.setTransactionSuccessful();
            return true;
        } catch (Exception e) {
            return false;
        } finally { db.endTransaction(); }
    }

    /** Restored cart lines with FRESH product rows (current price/name,
     *  not a stale snapshot). Lines whose product was deleted or whose
     *  qty is out of bounds are dropped and pruned from the table. */
    public List<CartLine> loadCart() {
        List<CartLine> out = new ArrayList<CartLine>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT product_id,qty FROM cart_lines ORDER BY ts,product_id",
                null);
        List<long[]> rows = new ArrayList<long[]>();
        while (c.moveToNext()) rows.add(new long[]{c.getLong(0), c.getLong(1)});
        c.close();
        boolean pruned = false;
        for (long[] r : rows) {
            Product prod = byId(r[0]);
            if (prod == null || !Money.validQty(r[1], prod.weightBased)) {
                pruned = true;
                continue;
            }
            out.add(new CartLine(prod, r[1]));
        }
        if (pruned) {
            java.util.Map<Long, Long> keep =
                    new java.util.LinkedHashMap<Long, Long>();
            for (CartLine l : out) keep.put(l.product.id, l.qty);
            saveCart(keep);
        }
        return out;
    }

    public void clearCartLines() {
        try { getWritableDatabase().delete("cart_lines", null, null); }
        catch (Exception ignored) {}
    }

    // ---------- update-channel state (meta) ----------
    public long metaLong(String key) {
        try { return Long.parseLong(getMeta(key)); }
        catch (Exception e) { return 0; }
    }

    /** Items for a page of sales in one query (Today list was 1+N). */
    public java.util.Map<Long, List<SaleItem>> saleItemsMap(List<Sale> sales) {
        java.util.Map<Long, List<SaleItem>> out =
                new java.util.HashMap<Long, List<SaleItem>>();
        if (sales == null || sales.isEmpty()) return out;
        List<Long> ids = new ArrayList<Long>();
        for (Sale s : sales) {
            ids.add(s.id);
            out.put(s.id, new ArrayList<SaleItem>());
        }
        for (int i = 0; i < ids.size(); i += 400) {
            List<Long> chunk = ids.subList(i, Math.min(ids.size(), i + 400));
            StringBuilder marks = new StringBuilder();
            String[] args = new String[chunk.size()];
            for (int j = 0; j < chunk.size(); j++) {
                marks.append(j == 0 ? "?" : ",?");
                args[j] = String.valueOf(chunk.get(j));
            }
            Cursor c = getReadableDatabase().rawQuery(
                    "SELECT si.sale_id,si.name,si.qty,si.price,si.cost,"
                    + "si.weight_based,si.product_id,COALESCE(p.photo,'')"
                    + " FROM sale_items si"
                    + " LEFT JOIN products p ON p.id=si.product_id"
                    + " WHERE si.sale_id IN (" + marks + ")"
                    + " ORDER BY si.sale_id,si.id", args);
            while (c.moveToNext()) {
                List<SaleItem> list = out.get(c.getLong(0));
                if (list == null) continue;
                SaleItem it = new SaleItem();
                it.name = nz(c.getString(1)); it.qty = c.getLong(2);
                it.price = c.getLong(3); it.cost = c.getLong(4);
                it.weightBased = c.getInt(5) == 1;
                it.productId = c.getLong(6); it.photo = nz(c.getString(7));
                list.add(it);
            }
            c.close();
        }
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
            "WHERE s.cancelled=0 AND s.ts>=? AND s.ts<? GROUP BY si.product_id,si.weight_based,si.name ORDER BY 3 DESC,si.name LIMIT ?",
            new String[]{String.valueOf(from), String.valueOf(to), String.valueOf(limit)});
        while (c.moveToNext()) {
            out.add(new Object[]{c.getString(0), c.getLong(1), c.getLong(2), c.getInt(3) == 1,
                    nz(c.getString(4))});
        }
        c.close();
        return out;
    }
}
