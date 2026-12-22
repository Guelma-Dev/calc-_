package dz.guelma.hanout;

import android.app.AlertDialog;
import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.robolectric.Shadows.shadowOf;

/** Phase D screenshot check (not app code): seeds realistic shop data and
 *  renders every main screen + sheet to PNG via Robolectric native graphics.
 *  Output dir from -Dshot.out (absolute). Phone frame 822x1828 (411x914dp @ xhdpi)
 *  (411x914dp), Arabic locale => RTL as on an Arabic-configured phone. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "ar-rDZ-ldrtl-w411dp-h914dp-xhdpi")
public class PhaseDShotTest {
    static final int W = 822, H = 1828; // 411x914dp @ xhdpi (density 2.0)
    MainActivity a;
    long custAhmed, custFatima, custYacine, custKhadija, custOmar;
    long invoiceSaleId;
    boolean rtl;

    @Test public void captureAll() throws Exception {
        RuntimeEnvironment.getApplication().deleteDatabase("hanout.db");
        ActivityController<MainActivity> c =
                Robolectric.buildActivity(MainActivity.class).create().start().resume();
        a = c.get();
        rtl = true; // Arabic-locale phone: config layoutDirection=RTL (Robolectric ldrtl is a no-op here)
        a.getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        // phone-like metrics BEFORE building seeded views
        android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
        // density from xhdpi qualifier; do not mutate after views are built
        dm.widthPixels = W; dm.heightPixels = H;
        seed();
        a.db.setShopIdentity("حانوت النور", "0550123456");
        Db.Product lait = find("حليب كانديا كامل");
        a.db.restock(lait.id, 24, 100,
                System.currentTimeMillis() + 4L * 86400000L);
        Db.Product oil = find("زيت عافية");
        a.db.getWritableDatabase().execSQL(
                "UPDATE products SET stock_tracked=1 WHERE id=" + oil.id);
        a.refreshAll();

        // 01 sale/home with cart (4 lines incl. weighed)
        a.showTab(0);
        a.addToCart(find("حليب كانديا كامل"), 2);
        a.addToCart(find("خبز عادي"), 4);
        a.addToCart(find("عدس سائب"), 750);
        a.addToCart(find("قهوة فاكتو"), 1);
        shot("01-sale-home-cart");

        // 02 quick products overlay (cart badges visible)
        a.openQuick(false);
        shot("02-quick-products");
        a.closeQuick();

        // 03 debt sheet = credit picker over the cart
        callPrivate("showCreditPicker");
        shotDialog("03-debt-sheet-credit-picker");
        dismissDialog();

        // 04 products
        a.showTab(1);
        shot("04-products");

        // 05 add-product sheet (new, empty)
        a.productsUi.showProductForm(null, true);
        shotDialog("05-add-product");
        dismissDialog();

        // 06 debt list
        a.showTab(2);
        shot("06-debt-list");

        // 07 customer ledger (detail)
        setField(a.debtUi, "openCustomerId", custAhmed);
        a.debtUi.refresh();
        shot("07-customer-ledger");

        // 08 payment sheet (debt detail action)
        callPrivateOn(a.debtUi, "showPaymentDialog", a.db.customer(custAhmed));
        shotDialog("08-debt-payment-sheet");
        dismissDialog();
        setField(a.debtUi, "openCustomerId", 0L);

        // 09 today (top)
        a.showTab(3);
        shot("09-today");

        // 10 settings = its own page (gear), danger grouped
        a.openSettings();
        shot("10-settings");
        a.closeSettings();

        // 10b restock sheet
        a.productsUi.showRestock(find("زيت عافية"), null);
        shotDialog("10b-restock");
        dismissDialog();

        // 11 statistics (week period for a fuller chart)
        a.showTab(4);
        setField(a.statsUi, "period", 1);
        a.statsUi.refresh();
        shot("11-statistics-week");

        // 12 invoice sheet for a seeded debt sale
        Receipt.show(a, invoiceSaleId);
        shotDialog("12-invoice");
        dismissDialog();

        // 13 privacy sheet
        PrivacyUi.show(a);
        shotDialog("13-privacy");
        dismissDialog();

        c.pause().stop().destroy();
    }

    /** Same sale screen on a French-locale phone (layout direction check). */
    @Test
    @Config(sdk = 34, qualifiers = "fr-rFR-w411dp-h914dp-xhdpi")
    public void captureSaleFrenchLocale() throws Exception {
        RuntimeEnvironment.getApplication().deleteDatabase("hanout.db");
        ActivityController<MainActivity> c =
                Robolectric.buildActivity(MainActivity.class).create().start().resume();
        a = c.get();
        android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
        // density from xhdpi qualifier; do not mutate after views are built
        dm.widthPixels = W; dm.heightPixels = H;
        seed();
        a.refreshAll();
        a.showTab(0);
        a.addToCart(find("حليب كانديا كامل"), 2);
        a.addToCart(find("خبز عادي"), 4);
        shot("14-sale-home-fr-locale-rtl-forced");
        c.pause().stop().destroy();
    }

    // ---------------- seeding ----------------
    Db.Product find(String namePart) {
        for (Db.Product p : a.db.products("", ""))
            if (p.name.contains(namePart)) return p;
        throw new IllegalStateException("no product " + namePart);
    }

    long at(int daysAgo, int hour, int min) {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_MONTH, -daysAgo);
        cal.set(Calendar.HOUR_OF_DAY, hour);
        cal.set(Calendar.MINUTE, min);
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    /** Insert a past sale (+items, +debt charge) directly, bypassing recordSale's now-ts. */
    long sale(long ts, String type, long custId, Object[][] lines) {
        SQLiteDatabase db = a.db.getWritableDatabase();
        long total = 0, profit = 0;
        StringBuilder note = new StringBuilder();
        for (Object[] l : lines) {
            Db.Product p = (Db.Product) l[0]; long q = (Long) l[1];
            total += Money.lineTotal(p.price, q, p.weightBased);
            profit += Money.lineProfit(p.price, p.cost, q, p.weightBased);
            if (note.length() > 0) note.append("، ");
            note.append("⁨").append(p.name);
            if (p.weightBased) note.append(" ").append(Money.weightLabel(q));
            else if (q > 1) note.append(" ×").append(q);
            note.append("⁩");
        }
        ContentValues v = new ContentValues();
        v.put("ts", ts); v.put("total", total); v.put("profit", profit);
        v.put("payment_type", type); v.put("customer_id", custId);
        long id = db.insert("sales", null, v);
        for (Object[] l : lines) {
            Db.Product p = (Db.Product) l[0]; long q = (Long) l[1];
            ContentValues iv = new ContentValues();
            iv.put("sale_id", id); iv.put("product_id", p.id); iv.put("name", p.name);
            iv.put("qty", q); iv.put("price", p.price); iv.put("cost", p.cost);
            iv.put("weight_based", p.weightBased ? 1 : 0);
            db.insert("sale_items", null, iv);
        }
        if ("debt".equals(type) && custId > 0) debtEntry(custId, ts, "charge", total, note.toString(), id);
        return id;
    }

    void debtEntry(long cust, long ts, String type, long amount, String note, long saleId) {
        ContentValues v = new ContentValues();
        v.put("customer_id", cust); v.put("ts", ts); v.put("type", type);
        v.put("amount", amount); v.put("note", note); v.put("sale_id", saleId);
        a.db.getWritableDatabase().insert("debt_entries", null, v);
    }

    Object[] L(String name, long qty) { return new Object[]{find(name), qty}; }

    void seed() {
        // a couple of stock states for products/today low-stock section
        SQLiteDatabase db = a.db.getWritableDatabase();
        db.execSQL("UPDATE products SET stock=2 WHERE name LIKE 'زيت عافية 5ل%'");
        db.execSQL("UPDATE products SET stock=0 WHERE name LIKE 'سكر أبيض معبأ 1كغ%'");
        db.execSQL("UPDATE products SET stock=3 WHERE name LIKE 'بيض صفيحة%'");
        db.execSQL("UPDATE products SET stock=5 WHERE name LIKE 'قهوة فاكتو%'");

        custAhmed   = a.db.addCustomer("أحمد بن يوسف", "0550123456", 5000);
        custFatima  = a.db.addCustomer("الحاجة فاطمة", "0661987654", 3000);
        custYacine  = a.db.addCustomer("ياسين مرابط", "0770112233", 2000);
        custKhadija = a.db.addCustomer("خديجة عمراني", "", 0);
        custOmar    = a.db.addCustomer("عمر الشريف", "0555443322", 10000);

        // --- history for statistics (week) ---
        sale(at(6, 9, 15),  "cash", 0, new Object[][]{L("زيت عافية 5ل",1), L("سكر أبيض معبأ 1كغ",2), L("قهوة فاكتو",1)});
        sale(at(5, 11, 40), "cash", 0, new Object[][]{L("حليب كانديا كامل",3), L("خبز عادي",6), L("بيض صفيحة",1)});
        sale(at(5, 17, 5),  "debt", custFatima, new Object[][]{L("سميد ممتاز",1), L("طماطم مصبرة 800غ",2)});
        sale(at(4, 8, 30),  "cash", 0, new Object[][]{L("عدس سائب",1000), L("أرز معبأ",2), L("تون معلب",2)});
        sale(at(3, 12, 20), "cash", 0, new Object[][]{L("عصير رويبة",2), L("بسكويت بيمو دوبل",3), L("شيبس كيس كبير",2)});
        sale(at(3, 18, 45), "debt", custYacine, new Object[][]{L("حليب مجفف",1), L("سكر أبيض معبأ 5كغ",1)});
        sale(at(2, 10, 10), "cash", 0, new Object[][]{L("جبن مثلثات 16",2), L("زبدة",1), L("مربى فراولة",1)});
        sale(at(1, 9, 50),  "cash", 0, new Object[][]{L("زيت عافية 2ل",1), L("فرينة 5كغ",1), L("خميرة جافة",1)});
        sale(at(1, 16, 30), "debt", custOmar, new Object[][]{L("عسل طبيعي",1), L("تمر سائب",500)});

        // --- Ahmed ledger story (detail screen) ---
        sale(at(9, 10, 0), "debt", custAhmed, new Object[][]{L("زيت عافية 5ل",1), L("سكر أبيض معبأ 5كغ",1), L("قهوة فاكتو",2)});
        debtEntry(custAhmed, at(7, 12, 0), "payment", 1000, "خلّص جزء", 0);
        sale(at(4, 19, 15), "debt", custAhmed, new Object[][]{L("بيض صفيحة",1), L("جبن ذائب",1), L("حليب كانديا كامل",2)});
        debtEntry(custAhmed, at(2, 11, 0), "payment", 500, "", 0);
        invoiceSaleId = sale(at(0, 10, 25), "debt", custAhmed,
                new Object[][]{L("حليب كانديا كامل",2), L("خبز عادي",4), L("عدس سائب",750), L("قهوة فاكتو",1)});

        // --- other customers' balances ---
        sale(at(3, 9, 0), "debt", custKhadija, new Object[][]{L("حليب مبستر كيس",4), L("ياغورت صومام طبيعي",6), L("خبز محسن",2)});
        debtEntry(custKhadija, at(1, 13, 0), "payment", 200, "خلّصت كلش وزيادة", 0); // overpaid -> credit
        // fatima/yacine/omar already charged above; fatima partial payment
        debtEntry(custFatima, at(2, 15, 0), "payment", 400, "", 0);

        // --- today cash sales (today screen + stats) ---
        sale(at(0, 8, 5),  "cash", 0, new Object[][]{L("حليب مبستر كيس",2), L("خبز عادي",4)});
        sale(at(0, 9, 40), "cash", 0, new Object[][]{L("قهوة فاكتو",1), L("سكر أبيض معبأ 1كغ",1), L("شاي أخضر",1)});
        sale(at(0, 11, 15),"cash", 0, new Object[][]{L("زيت عافية 5ل",1), L("سميد سائب",2000), L("طماطم مصبرة 400غ",2)});
    }

    // ---------------- capture plumbing ----------------
    void settle() {
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    View layoutDecor() {
        settle();
        View decor = a.getWindow().getDecorView();
        decor.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
                      View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, W, H);
        return decor;
    }

    Bitmap renderActivity() {
        View decor = layoutDecor();
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(Color.WHITE);
        decor.draw(c);
        return bmp;
    }

    void shot(String name) throws Exception { save(renderActivity(), name); }

    void shotDialog(String name) throws Exception {
        settle();
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        if (d == null) throw new IllegalStateException("no dialog for " + name);
        Bitmap bmp = renderActivity(); // background screen
        Canvas c = new Canvas(bmp);
        Paint dim = new Paint(); dim.setColor(0x80000000);
        c.drawRect(0, 0, W, H, dim);
        View decor = d.getWindow().getDecorView();
        if (rtl) decor.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        decor.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
                      View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.AT_MOST));
        int dh = Math.min(decor.getMeasuredHeight(), H);
        decor.layout(0, H - dh, W, H);
        c.save(); c.translate(0, H - dh); decor.draw(c); c.restore();
        save(bmp, name);
    }

    void dismissDialog() {
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        if (d != null) d.dismiss();
        settle();
    }

    void save(Bitmap bmp, String name) throws Exception {
        String out = System.getProperty("shot.out", "/tmp/shots");
        File dir = new File(out); dir.mkdirs();
        File f = new File(dir, name + ".png");
        FileOutputStream fos = new FileOutputStream(f);
        bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
        fos.close();
        System.out.println("SHOT " + f.getAbsolutePath() + " " + f.length());
    }

    ScrollView visibleScroll(View v) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof ScrollView) return (ScrollView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                ScrollView s = visibleScroll(g.getChildAt(i));
                if (s != null) return s;
            }
        }
        return null;
    }

    void setField(Object o, String name, Object val) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true); f.set(o, val);
    }
    void callPrivate(String name) throws Exception { callPrivateOn(a, name); }
    void callPrivateOn(Object o, String name, Object... args) throws Exception {
        Class<?>[] types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) types[i] = args[i].getClass();
        // customer arg is Db.Customer exactly; fine
        Method m = o.getClass().getDeclaredMethod(name, types);
        m.setAccessible(true); m.invoke(o, args);
    }
}
