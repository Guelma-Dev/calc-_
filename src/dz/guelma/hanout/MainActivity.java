package dz.guelma.hanout;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Comptoir — POS shell: البيع / المنتجات / الدين / اليوم. */
public class MainActivity extends Activity {
    static final int REQ_CAMERA = 41;
    static final int REQ_SCAN_POS = 42;
    static final int REQ_SCAN_SINGLE = 43;
    static final int REQ_RESTORE = 44;

    Db db;
    final LinkedHashMap<Long, Long> cart = new LinkedHashMap<Long, Long>(); // productId -> qty/grams
    final Map<Long, Db.Product> cartProducts = new LinkedHashMap<Long, Db.Product>();

    private FrameLayout content;
    private LinearLayout[] tabBtns = new LinearLayout[5];
    private ImageView[] tabIcons = new ImageView[5];
    private TextView[] tabLabels = new TextView[5];
    private View[] tabBars = new View[5];
    private TextView debtDot;
    int currentTab = 0;

    // POS views (home) + quick-products section
    private LinearLayout posPage, txList, quickGrid, quickChips;
    private ScrollView txScroll;
    private View quickPage;
    private boolean quickOpen = false;
    private EditText quickSearch;
    private TextView quickTotalLbl;
    private boolean quickClosing = false;
    private final android.os.Handler uiHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private TextView cartTotalLbl, cartCountLbl, lastItemLbl, cashBtn, creditBtn;
    private TextView undoBtn, clearBtn;
    private String posCategory = "";
    private EditText pendingBarcodeField;
    private Runnable pendingScanFieldCallback;

    ProductsUi productsUi;
    DebtUi debtUi;
    TodayUi todayUi;
    StatsUi statsUi;
    SettingsUi settingsUi;
    private View settingsPage;
    private boolean settingsOpen = false;
    private View[] pages = new View[5];

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.forceRtl(this);
        Ui.initFonts(this);
        Ui.setStatusBarDark(this);
        Backup.snapshotBeforeMigration(this);
        db = new Db(this);
        try {
            db.ensureSeeded();
            db.counts(); // probe: corruption surfaces here, not mid-sale
        } catch (Exception e) {
            // Corrupt/unreadable ledger: quarantine + block, never
            // reseed over it.
            Db.quarantineNow(this);
        }
        productsUi = new ProductsUi(this);
        debtUi = new DebtUi(this);
        todayUi = new TodayUi(this);
        statsUi = new StatsUi(this);
        settingsUi = new SettingsUi(this);
        if (Db.corruptDetected) {
            buildCorruptScreen();
            return;
        }
        buildShell();
        restoreCart();
        showTab(0);
        preloadCatalog();
        Updater.checkOnLaunch(this);
    }

    /** Blocking corruption screen: the ledger file was quarantined
     *  (copied aside), nothing was deleted or reseeded. The way out
     *  is restoring a backup. */
    private void buildCorruptScreen() {
        LinearLayout root = Ui.col(this);
        root.setBackgroundColor(Ui.PAPER);
        root.setPadding(Ui.dp(this, 24), Ui.dp(this, 48),
                Ui.dp(this, 24), Ui.dp(this, 24));
        root.addView(Ui.text(this, "قاعدة البيانات خاسرة", 22, Ui.bold(), Ui.DANGER));
        TextView desc = Ui.text(this,
                "ما مسحنا والو. الملف تحفظ نسخة منو في الجهاز، والبيع "
                + "موقوف حتى ترجّع نسخة احتياطية سليمة.",
                15, Ui.reg(), Ui.INK2);
        LinearLayout.LayoutParams dp = Ui.lpW();
        dp.topMargin = Ui.dp(this, 12); dp.bottomMargin = Ui.dp(this, 24);
        root.addView(desc, dp);
        TextView restore = Ui.button(this, "استرجع نسخة احتياطية", true);
        restore.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launchRestorePicker(); }
        });
        root.addView(restore, Ui.lpW());
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!Db.corruptDetected) Updater.resumePending(this);
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) Catalog.release();
    }

    /** Restore the persisted cart (process death mid-sale). Fresh
     *  product rows, so price/name are current, never stale. */
    private void restoreCart() {
        try {
            for (Db.CartLine l : db.loadCart()) {
                cart.put(l.product.id, l.qty);
                cartProducts.put(l.product.id, l.product);
                lastAddedId = l.product.id;
            }
        } catch (Exception ignored) {}
    }

    void persistCart() {
        try { db.saveCart(cart); } catch (Exception ignored) {}
    }

    // ================= shell =================
    private void buildShell() {
        LinearLayout root = Ui.col(this);
        root.setBackgroundColor(Ui.PAPER);

        // header
        LinearLayout header = Ui.row(this);
        header.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 10));
        LinearLayout mark = Ui.col(this);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(Ui.bg(Ui.INK, 14, this));
        mark.setLayoutParams(Ui.lp(Ui.dp(this, 44), Ui.dp(this, 44)));
        mark.addView(Ui.icon(this, R.drawable.ic_basket, Ui.PAPER, 26));
        header.addView(mark);
        LinearLayout titles = Ui.col(this);
        titles.setGravity(Gravity.START);
        LinearLayout.LayoutParams tlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.weight = 1; tlp.setMarginStart(Ui.dp(this, 12));
        TextView brand = Ui.text(this, "Comptoir", 19, Ui.bold(), Ui.INK);
        brand.setTextDirection(View.TEXT_DIRECTION_LOCALE);
        brand.setGravity(Gravity.START);
        titles.addView(brand, Ui.lpW());
        String date = Ui.arabicDate("EEEE d MMMM", new Date());
        TextView dateLbl = Ui.text(this, date, 12.5f, Ui.med(), Ui.MUTED);
        dateLbl.setGravity(Gravity.START);
        LinearLayout.LayoutParams dlp = Ui.lpW();
        dlp.topMargin = Ui.dp(this, 2);
        titles.addView(dateLbl, dlp);
        header.addView(titles, tlp);
        LinearLayout gear = Ui.col(this);
        gear.setGravity(Gravity.CENTER);
        gear.setBackground(Ui.bg(Ui.WASH, 99, this));
        gear.setLayoutParams(Ui.lp(Ui.dp(this, 48), Ui.dp(this, 48)));
        gear.addView(Ui.icon(this, R.drawable.ic_gear, Ui.INK, 24));
        gear.setClickable(true);
        Ui.label(gear, "الإعدادات");
        Ui.pressable(gear);
        gear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSettings(); }
        });
        header.addView(gear);
        root.addView(header, Ui.lpW());
        root.addView(Ui.hairline(this));

        content = new FrameLayout(this);
        LinearLayout.LayoutParams clp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0);
        clp.weight = 1;
        root.addView(content, clp);

        pages[0] = buildPosPage();
        pages[1] = productsUi.build();
        pages[2] = debtUi.build();
        pages[3] = todayUi.build();
        pages[4] = statsUi.build();
        for (View p : pages) {
            p.setVisibility(View.GONE);
            content.addView(p, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        // quick-products section (overlay above tabs' pages, opened from home)
        quickPage = buildQuickPage();
        quickPage.setVisibility(View.GONE);
        content.addView(quickPage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        settingsPage = settingsUi.build();
        settingsPage.setVisibility(View.GONE);
        content.addView(settingsPage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(Ui.hairline(this));
        root.addView(buildTabBar(), Ui.lpW());
        setContentView(root);
    }

    private LinearLayout buildTabBar() {
        LinearLayout bar = Ui.row(this);
        bar.setBackgroundColor(Ui.PAPER);
        String[] labels = {"البيع", "المنتجات", "الدين", "اليوم", "الإحصائيات"};
        int[] icons = {R.drawable.ic_basket, R.drawable.ic_box, R.drawable.ic_book,
                R.drawable.ic_cash, R.drawable.ic_chart};
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            FrameLayout cell = new FrameLayout(this);
            LinearLayout btn = Ui.col(this);
            btn.setGravity(Gravity.CENTER);
            btn.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 10));
            View topBar = new View(this);
            topBar.setBackground(Ui.bg(Ui.INK, 2, this));
            LinearLayout.LayoutParams blp = Ui.lp(Ui.dp(this, 34), Ui.dp(this, 3));
            blp.gravity = Gravity.CENTER_HORIZONTAL;
            blp.bottomMargin = Ui.dp(this, 5);
            btn.addView(topBar, blp);
            tabBars[i] = topBar;
            // Icon wrap reserves room around the icon so the debt badge
            // sits fully inside the tab bar (was clipped at the top edge).
            FrameLayout iconWrap = new FrameLayout(this);
            LinearLayout.LayoutParams iwp = Ui.lp(Ui.dp(this, 52), Ui.dp(this, 34));
            iwp.gravity = Gravity.CENTER_HORIZONTAL;
            ImageView iv = Ui.icon(this, icons[i], Ui.MUTED, 25);
            tabIcons[i] = iv;
            FrameLayout.LayoutParams ivp = new FrameLayout.LayoutParams(
                    Ui.dp(this, 25), Ui.dp(this, 25));
            ivp.gravity = Gravity.CENTER;
            iconWrap.addView(iv, ivp);
            if (i == 2) {
                debtDot = Ui.text(this, "", 11, Ui.bold(), Ui.PAPER);
                debtDot.setGravity(Gravity.CENTER);
                debtDot.setIncludeFontPadding(true);
                debtDot.setLineSpacing(0, 1f);
                debtDot.setBackground(Ui.bg(Ui.INK, 99, this));
                debtDot.setMinWidth(Ui.dp(this, 20));
                debtDot.setMinHeight(Ui.dp(this, 20));
                debtDot.setPadding(Ui.dp(this, 6), Ui.dp(this, 1),
                        Ui.dp(this, 6), Ui.dp(this, 1));
                FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.gravity = Gravity.TOP | Gravity.END;
                debtDot.setVisibility(View.GONE);
                iconWrap.addView(debtDot, dlp);
            }
            btn.addView(iconWrap, iwp);
            TextView lbl = Ui.text(this, labels[i], 12, Ui.semi(), Ui.MUTED);
            LinearLayout.LayoutParams llp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = Ui.dp(this, 3);
            btn.addView(lbl, llp);
            tabLabels[i] = lbl;
            tabBtns[i] = btn;
            btn.setClickable(true);
            Ui.label(btn, labels[i]);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showTab(idx); }
            });
            cell.addView(btn, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams cellLp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            cellLp.weight = 1;
            bar.addView(cell, cellLp);
        }
        return bar;
    }

    void showTab(int idx) {
        currentTab = idx;
        for (int i = 0; i < 5; i++) {
            boolean active = i == idx;
            pages[i].setVisibility(active ? View.VISIBLE : View.GONE);
            tabIcons[i].setColorFilter(active ? Ui.INK : Ui.MUTED);
            tabLabels[i].setTextColor(active ? Ui.INK : Ui.MUTED);
            tabBars[i].setVisibility(active ? View.VISIBLE : View.INVISIBLE);
            tabBtns[i].setSelected(active);
        }
        quickOpen = false;
        if (quickPage != null) quickPage.setVisibility(View.GONE);
        settingsOpen = false;
        if (settingsPage != null) settingsPage.setVisibility(View.GONE);
        if (idx == 0) refreshPos();
        else if (idx == 1) productsUi.refresh();
        else if (idx == 2) debtUi.refresh();
        else if (idx == 3) todayUi.refresh();
        else statsUi.refresh();
        pages[idx].setAlpha(0f);
        pages[idx].setTranslationY(Ui.dp(this, 8));
        pages[idx].animate().alpha(1f).translationY(0).setDuration(180).start();
        updateDebtDot();
    }

    void updateDebtDot() {
        int owing = db.owingCount();
        debtDot.setVisibility(owing > 0 ? View.VISIBLE : View.GONE);
        debtDot.setText(String.valueOf(owing));
        if (tabBtns[2] != null) tabBtns[2].setContentDescription(
                owing > 0 ? "الدين — " + owing + " عليهم دين" : "الدين");
    }

    void openSettings() {
        settingsOpen = true;
        settingsUi.refresh();
        settingsPage.setVisibility(View.VISIBLE);
        settingsPage.setAlpha(0f);
        settingsPage.setTranslationY(Ui.dp(this, 10));
        settingsPage.animate().alpha(1f).translationY(0).setDuration(180).start();
    }

    void closeSettings() {
        settingsOpen = false;
        if (settingsPage != null) settingsPage.setVisibility(View.GONE);
        refreshAll();
    }

    /** Refresh ONLY the visible tab (+ debt badge). Hidden tabs are
     *  rebuilt by showTab when opened — rebuilding all five after
     *  every sale (incl. all-time stats) was pure UI-thread waste. */
    void refreshAll() {
        if (settingsOpen) settingsUi.refresh();
        else if (quickOpen) { refreshQuickGrid(); refreshCart(); }
        else if (currentTab == 0) refreshPos();
        else if (currentTab == 1) productsUi.refresh();
        else if (currentTab == 2) debtUi.refresh();
        else if (currentTab == 3) todayUi.refresh();
        else statsUi.refresh();
        updateDebtDot();
    }

    // ================= POS page (home) =================
    // Home = total hero (biggest element) + scan + search/quick entry +
    // current transaction always visible + pay actions.
    // The quick-products grid lives in its own section (buildQuickPage).
    private View buildPosPage() {
        posPage = Ui.col(this);
        posPage.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 8));

        // ---- total hero: biggest, clearest element on screen ----
        // One row (total + count/last) so >=4 cart lines stay visible.
        LinearLayout hero = Ui.row(this);
        hero.setBackground(Ui.bg(Ui.INK, Ui.R_HERO, this));
        hero.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), Ui.dp(this, 10));
        LinearLayout heroMain = Ui.col(this);
        LinearLayout.LayoutParams hmp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        hmp.weight = 1;
        heroMain.addView(Ui.text(this, "المجموع", 13.5f, Ui.semi(),
                Ui.ON_DARK_MUTED));
        cartTotalLbl = Ui.text(this, "0 دج", 48, Ui.bold(), Ui.PAPER);
        cartTotalLbl.setMaxLines(1);
        cartTotalLbl.setAutoSizeTextTypeUniformWithConfiguration(26, 52, 2,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        heroMain.addView(cartTotalLbl, Ui.lpW());
        hero.addView(heroMain, hmp);
        LinearLayout heroSide = Ui.col(this);
        heroSide.setGravity(Gravity.END);
        cartCountLbl = Ui.text(this, "", 13, Ui.semi(), Ui.ON_DARK_MUTED);
        cartCountLbl.setGravity(Gravity.END);
        heroSide.addView(cartCountLbl);
        lastItemLbl = Ui.text(this, "", 12.5f, Ui.reg(), Ui.ON_DARK_MUTED);
        lastItemLbl.setGravity(Gravity.END);
        lastItemLbl.setMaxLines(2);
        lastItemLbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lilp = Ui.lp(Ui.dp(this, 150),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lilp.topMargin = Ui.dp(this, 4);
        heroSide.addView(lastItemLbl, lilp);
        hero.addView(heroSide);
        posPage.addView(hero, Ui.lpW());

        // ---- scan + search + quick: one row, cart keeps the space ----
        LinearLayout entryRow = Ui.row(this);
        LinearLayout.LayoutParams erp = Ui.lpW();
        erp.topMargin = Ui.dp(this, 10);

        LinearLayout scan = Ui.row(this);
        scan.setBackground(Ui.bg(Ui.INK, 18, this));
        scan.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));
        scan.setMinimumHeight(Ui.dp(this, 60));
        scan.setGravity(Gravity.CENTER);
        scan.addView(Ui.icon(this, R.drawable.ic_barcode, Ui.PAPER, 30));
        TextView scanLbl = Ui.text(this, "امسح الباركود", 17, Ui.bold(), Ui.PAPER);
        LinearLayout.LayoutParams sllp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        sllp.setMarginStart(Ui.dp(this, 10));
        scan.addView(scanLbl, sllp);
        scan.setClickable(true);
        Ui.label(scan, "امسح الباركود");
        Ui.pressable(scan);
        scan.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launchScanner(false); }
        });
        LinearLayout.LayoutParams scanLp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        scanLp.weight = 1.6f; scanLp.setMarginEnd(Ui.dp(this, 10));
        entryRow.addView(scan, scanLp);

        LinearLayout searchEntry = Ui.col(this);
        searchEntry.setGravity(Gravity.CENTER);
        searchEntry.setBackground(Ui.bg(Ui.WASH, 16, this));
        searchEntry.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        searchEntry.setMinimumHeight(Ui.dp(this, 60));
        searchEntry.addView(Ui.icon(this, R.drawable.ic_search, Ui.INK2, 22));
        TextView searchLbl = Ui.text(this, "بحث", 13.5f, Ui.semi(), Ui.INK2);
        searchLbl.setGravity(Gravity.CENTER);
        searchEntry.addView(searchLbl, Ui.lpW());
        searchEntry.setClickable(true);
        Ui.label(searchEntry, "ابحث باسم المنتج");
        Ui.pressable(searchEntry);
        searchEntry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openQuick(true); }
        });
        LinearLayout.LayoutParams selp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        selp.weight = 0.8f; selp.setMarginEnd(Ui.dp(this, 10));
        entryRow.addView(searchEntry, selp);

        LinearLayout quickEntry = Ui.col(this);
        quickEntry.setGravity(Gravity.CENTER);
        quickEntry.setBackground(Ui.bgStroke(Ui.PAPER, Ui.INK, 1.5f, 16, this));
        quickEntry.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        quickEntry.setMinimumHeight(Ui.dp(this, 60));
        quickEntry.addView(Ui.icon(this, R.drawable.ic_box, Ui.INK, 22));
        TextView quickLbl2 = Ui.text(this, "سريعة", 13.5f, Ui.bold(), Ui.INK);
        quickLbl2.setGravity(Gravity.CENTER);
        quickEntry.addView(quickLbl2, Ui.lpW());
        quickEntry.setClickable(true);
        Ui.label(quickEntry, "منتجات سريعة");
        Ui.pressable(quickEntry);
        quickEntry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openQuick(false); }
        });
        LinearLayout.LayoutParams qelp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        qelp.weight = 0.9f;
        entryRow.addView(quickEntry, qelp);
        posPage.addView(entryRow, erp);

        // ---- current transaction header ----
        LinearLayout txHead = Ui.row(this);
        LinearLayout.LayoutParams thp = Ui.lpW();
        thp.topMargin = Ui.dp(this, 10); thp.bottomMargin = Ui.dp(this, 6);
        TextView txTitle = Ui.text(this, "العملية الحالية", 17, Ui.bold(), Ui.INK);
        LinearLayout.LayoutParams ttp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        ttp.weight = 1;
        txHead.addView(txTitle, ttp);
        undoBtn = smallAction("تراجع", false);
        undoBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { undoLast(); }
        });
        txHead.addView(undoBtn);
        clearBtn = smallAction("فرّغ", true);
        LinearLayout.LayoutParams clbp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        clbp.setMarginStart(Ui.dp(this, 8));
        clearBtn.setLayoutParams(clbp);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { clearCart(); }
        });
        txHead.addView(clearBtn);
        posPage.addView(txHead, thp);

        // ---- transaction list (always visible, fills remaining space) ----
        txList = Ui.col(this);
        txList.setPadding(0, 0, 0, Ui.dp(this, 6));
        txScroll = new ScrollView(this);
        txScroll.setVerticalScrollBarEnabled(false);
        txScroll.addView(txList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams tslp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0);
        tslp.weight = 1;
        posPage.addView(txScroll, tslp);

        // ---- pay actions ----
        LinearLayout payRow = Ui.row(this);
        LinearLayout.LayoutParams prp = Ui.lpW();
        prp.topMargin = Ui.dp(this, 8);
        creditBtn = Ui.button(this, "على الدين", false);
        creditBtn.setTextSize(17);
        creditBtn.setMinHeight(Ui.dp(this, 60));
        LinearLayout.LayoutParams cbp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbp.weight = 1f; cbp.setMarginEnd(Ui.dp(this, 10));
        creditBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (!cart.isEmpty()) showCreditPicker(); }
        });
        payRow.addView(creditBtn, cbp);
        cashBtn = Ui.button(this, "خلّص", true);
        cashBtn.setTextSize(18);
        cashBtn.setMinHeight(Ui.dp(this, 60));
        LinearLayout.LayoutParams cap2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        cap2.weight = 1.25f;
        cashBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!cart.isEmpty()) completeSale("cash", 0, null, null);
            }
        });
        payRow.addView(cashBtn, cap2);
        posPage.addView(payRow, prp);
        return posPage;
    }

    private TextView smallAction(String label, boolean danger) {
        TextView b = Ui.text(this, label, 13.5f, Ui.semi(), danger ? Ui.DANGER : Ui.INK2);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Ui.dp(this, 48));
        b.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        b.setBackground(Ui.bg(Ui.WASH, 99, this));
        b.setClickable(true);
        Ui.pressable(b);
        return b;
    }

    // ================= quick products section =================
    private View buildQuickPage() {
        LinearLayout page = Ui.col(this);
        page.setBackgroundColor(Ui.PAPER);
        page.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 8));

        LinearLayout head = Ui.row(this);
        LinearLayout back = Ui.col(this);
        back.setGravity(Gravity.CENTER);
        back.setBackground(Ui.bg(Ui.WASH, 99, this));
        back.setLayoutParams(Ui.lp(Ui.dp(this, 48), Ui.dp(this, 48)));
        back.addView(Ui.icon(this, R.drawable.ic_back, Ui.INK, 22));
        back.setClickable(true);
        Ui.label(back, "ارجع");
        Ui.pressable(back);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeQuick(); }
        });
        head.addView(back);
        LinearLayout titles = Ui.col(this);
        LinearLayout.LayoutParams tlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.weight = 1; tlp.setMarginStart(Ui.dp(this, 12));
        titles.addView(Ui.text(this, "منتجات سريعة", 19, Ui.bold(), Ui.INK));
        
        head.addView(titles, tlp);
        page.addView(head, Ui.lpW());

        LinearLayout searchBox = Ui.row(this);
        searchBox.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE_STRONG, 1.5f, 14, this));
        searchBox.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 6), 0);
        LinearLayout.LayoutParams sbp = Ui.lpW();
        sbp.topMargin = Ui.dp(this, 14);
        searchBox.addView(Ui.icon(this, R.drawable.ic_search, Ui.MUTED, 21));
        quickSearch = new EditText(this);
        quickSearch.setHint("ابحث باسم المنتج…");
        quickSearch.setHintTextColor(Ui.MUTED);
        quickSearch.setTextColor(Ui.INK);
        quickSearch.setTextSize(16);
        quickSearch.setTypeface(Ui.med());
        quickSearch.setSingleLine(true);
        quickSearch.setBackgroundColor(0x00000000);
        quickSearch.setMinHeight(Ui.dp(this, 52));
        quickSearch.setContentDescription("ابحث باسم المنتج");
        quickSearch.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        LinearLayout.LayoutParams pslp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        pslp.weight = 1;
        searchBox.addView(quickSearch, pslp);
        page.addView(searchBox, sbp);
        quickSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { refreshQuickGrid(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        HorizontalScrollView chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        quickChips = Ui.row(this);
        quickChips.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 2));
        chipsScroll.addView(quickChips);
        page.addView(chipsScroll, Ui.lpW());

        quickGrid = Ui.col(this);
        quickGrid.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 24));
        ScrollView gridScroll = Ui.scroll(this, quickGrid);
        gridScroll.setBackgroundColor(Ui.PAPER);
        LinearLayout.LayoutParams gslp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0);
        gslp.weight = 1;
        page.addView(gridScroll, gslp);

        // current operation always visible inside Quick too
        LinearLayout totalBar = Ui.row(this);
        totalBar.setBackground(Ui.bg(Ui.INK, 18, this));
        totalBar.setPadding(Ui.dp(this, 18), Ui.dp(this, 14), Ui.dp(this, 18), Ui.dp(this, 14));
        TextView totalTitle = Ui.text(this, "المجموع", 15, Ui.semi(), Ui.ON_DARK_MUTED);
        LinearLayout.LayoutParams ttp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        ttp.weight = 1;
        totalBar.addView(totalTitle, ttp);
        quickTotalLbl = Ui.text(this, Money.fmt(0), 24, Ui.bold(), Ui.PAPER);
        totalBar.addView(quickTotalLbl);
        LinearLayout.LayoutParams tblp = Ui.lpW();
        tblp.topMargin = Ui.dp(this, 8);
        page.addView(totalBar, tblp);
        return page;
    }

    void openQuick(final boolean focusSearch) {
        quickOpen = true;
        quickClosing = false;
        refreshQuickChips();
        refreshQuickGrid();
        quickPage.setVisibility(View.VISIBLE);
        quickPage.setAlpha(0f);
        quickPage.setTranslationY(Ui.dp(this, 10));
        quickPage.animate().alpha(1f).translationY(0).setDuration(180).start();
        if (focusSearch && quickSearch != null) {
            quickSearch.requestFocus();
            quickSearch.postDelayed(new Runnable() {
                @Override public void run() {
                    android.view.inputmethod.InputMethodManager imm =
                            (android.view.inputmethod.InputMethodManager)
                                    getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(quickSearch,
                            android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                }
            }, 200);
        }
    }

    void closeQuick() {
        quickOpen = false;
        quickClosing = false;
        if (quickPage != null) quickPage.setVisibility(View.GONE);
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager)
                        getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if (imm != null && quickSearch != null)
            imm.hideSoftInputFromWindow(quickSearch.getWindowToken(), 0);
        refreshCart();
    }

    @Override public void onBackPressed() {
        if (settingsOpen) { closeSettings(); return; }
        if (quickOpen) { closeQuick(); return; }
        if (currentTab == 2 && debtUi.backToList()) return;
        super.onBackPressed();
    }

    void refreshPos() {
        // Hidden quick grid is NOT built/refreshed: openQuick does it.
        if (quickOpen) { refreshQuickChips(); refreshQuickGrid(); }
        refreshCart();
    }

    private void refreshQuickChips() {
        if (quickChips == null || !quickOpen) return;
        quickChips.removeAllViews();
        List<String> cats = new ArrayList<String>();
        cats.add("");
        cats.addAll(db.categories());
        for (final String cat : cats) {
            TextView chip = Ui.chip(this, cat.isEmpty() ? "الكل" : cat, cat.equals(posCategory));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    posCategory = cat;
                    refreshQuickChips();
                    refreshQuickGrid();
                }
            });
            quickChips.addView(chip);
        }
    }

    private void refreshQuickGrid() {
        if (quickGrid == null || !quickOpen) return;
        quickGrid.removeAllViews();
        String q = quickSearch == null ? "" : quickSearch.getText().toString();
        List<Db.Product> list = db.products(q, posCategory);
        if (list.isEmpty()) {
            quickGrid.addView(Ui.emptyState(this, "ما كاش منتجات", "",
                    "منتج جديد", new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            closeQuick();
                            showTab(1);
                            productsUi.showProductForm(null, true);
                        }
                    }));
            return;
        }
        for (int i = 0; i < list.size(); i += 3) {
            LinearLayout rowL = Ui.row(this);
            rowL.setGravity(Gravity.TOP);
            LinearLayout.LayoutParams rp = Ui.lpW();
            rp.bottomMargin = Ui.dp(this, 10);
            for (int j = 0; j < 3; j++) {
                LinearLayout.LayoutParams cp = Ui.lp(0, ViewGroup.LayoutParams.MATCH_PARENT);
                cp.weight = 1;
                if (j > 0) cp.setMarginStart(Ui.dp(this, 10));
                if (i + j < list.size()) {
                    rowL.addView(productCard(list.get(i + j)), cp);
                } else {
                    rowL.addView(new View(this), cp);
                }
            }
            quickGrid.addView(rowL, rp);
        }
    }

    private View productCard(final Db.Product p) {
        FrameLayout frame = new FrameLayout(this);
        LinearLayout card = Ui.col(this);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 12));
        card.setMinimumHeight(Ui.dp(this, 104));
        Long inCart = cart.get(p.id);
        card.setBackground(inCart != null && inCart > 0
                ? Ui.bgStroke(Ui.PAPER, Ui.INK, 1.5f, 18, this)
                : Ui.bgStroke(Ui.PAPER, Ui.LINE, 1, 18, this));
        View thumb = ImageLoader.thumb(this, p.photo, p.name, 56);
        LinearLayout.LayoutParams thp = Ui.lp(Ui.dp(this, 56), Ui.dp(this, 56));
        thp.gravity = Gravity.CENTER_HORIZONTAL;
        thp.bottomMargin = Ui.dp(this, 8);
        card.addView(thumb, thp);
        TextView name = Ui.text(this, p.name, 14, Ui.semi(), Ui.INK);
        name.setGravity(Gravity.CENTER);
        name.setMinLines(2); // equal card heights in a row
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        card.addView(name);
        TextView price = Ui.text(this,
                Money.num(p.price) + (p.weightBased ? " دج/كغ" : " دج"), 15, Ui.bold(), Ui.INK);
        price.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams plp = Ui.lpW();
        plp.topMargin = Ui.dp(this, 6);
        card.addView(price, plp);
        if (Money.isLowStock(p.stock, p.weightBased, p.stockTracked)) {
            TextView low = Ui.text(this, p.stock <= 0 ? "خلص" : "قريب يخلص", 11.5f, Ui.semi(), Ui.DANGER);
            low.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams llp = Ui.lpW();
            llp.topMargin = Ui.dp(this, 3);
            card.addView(low, llp);
        }
        frame.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (inCart != null && inCart > 0) {
            TextView badge = Ui.text(this,
                    p.weightBased ? Money.weightLabel(inCart) : String.valueOf(inCart),
                    13, Ui.bold(), Ui.PAPER);
            badge.setGravity(Gravity.CENTER);
            badge.setIncludeFontPadding(true);
            badge.setLineSpacing(0, 1f);
            badge.setBackground(Ui.bg(Ui.INK, 99, this));
            badge.setMinWidth(Ui.dp(this, 28));
            badge.setMinHeight(Ui.dp(this, 28));
            badge.setPadding(Ui.dp(this, 7), Ui.dp(this, 2), Ui.dp(this, 7), Ui.dp(this, 2));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.gravity = Gravity.TOP | Gravity.END;
            blp.setMargins(0, Ui.dp(this, 6), 0, 0);
            blp.setMarginEnd(Ui.dp(this, 6));
            frame.addView(badge, blp);
        }
        frame.setClickable(true);
        Ui.label(frame, p.name + " — "
                + (p.weightBased ? Money.fmtPerKg(p.price) : Money.fmt(p.price)));
        Ui.pressable(frame);
        frame.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(final View v) {
                if (quickClosing) return; // one tap, one add
                if (p.weightBased) {
                    showWeightDialog(p, null, true);
                } else {
                    quickClosing = true;
                    addToCart(p, 1, false); // keep v attached for the flash
                    flashCard(v);
                    // Schedule on the handler, never on a card view that
                    // a grid rebuild may detach (close must always fire).
                    uiHandler.postDelayed(new Runnable() {
                        @Override public void run() { closeQuick(); }
                    }, 180);
                }
            }
        });
        return frame;
    }

    private void flashCard(View v) {
        v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(150).start();
                    }
                }).start();
    }

    // ================= current transaction (cart) =================
    private static class Snapshot {
        final LinkedHashMap<Long, Long> cart;
        final Map<Long, Db.Product> products;
        final long lastAdded;
        Snapshot(LinkedHashMap<Long, Long> c, Map<Long, Db.Product> p, long last) {
            cart = new LinkedHashMap<Long, Long>(c);
            products = new LinkedHashMap<Long, Db.Product>(p);
            lastAdded = last;
        }
    }
    private final List<Snapshot> undoStack = new ArrayList<Snapshot>();
    private long lastAddedId = -1;
    private long displayedTotal = 0;
    private android.animation.ValueAnimator totalAnimator;

    private void pushUndo() {
        undoStack.add(new Snapshot(cart, cartProducts, lastAddedId));
        while (undoStack.size() > 30) undoStack.remove(0);
    }

    void undoLast() {
        if (undoStack.isEmpty()) return;
        Snapshot s = undoStack.remove(undoStack.size() - 1);
        cart.clear(); cart.putAll(s.cart);
        cartProducts.clear(); cartProducts.putAll(s.products);
        lastAddedId = s.lastAdded;
        persistCart();
        refreshCart();
        refreshQuickGrid();
    }

    void clearCart() {
        if (cart.isEmpty()) return;
        pushUndo();
        cart.clear();
        cartProducts.clear();
        lastAddedId = -1;
        persistCart();
        refreshCart();
        refreshQuickGrid();
    }

    List<Db.CartLine> cartLines() {
        List<Db.CartLine> out = new ArrayList<Db.CartLine>();
        for (Map.Entry<Long, Long> e : cart.entrySet()) {
            Db.Product p = cartProducts.get(e.getKey());
            if (p != null && e.getValue() > 0) out.add(new Db.CartLine(p, e.getValue()));
        }
        return out;
    }

    long cartTotal() {
        long t = 0;
        for (Db.CartLine l : cartLines()) t += l.total();
        return t;
    }

    void addToCart(Db.Product p, long qty) { addToCart(p, qty, true); }

    void addToCart(Db.Product p, long qty, boolean refreshGrid) {
        Long cur = cart.get(p.id);
        long next = (cur == null ? 0 : cur) + qty;
        if (!Money.validQty(next, p.weightBased)) {
            Ui.toast(this, "الكمية كبيرة بزاف — تأكد");
            return;
        }
        pushUndo();
        cartProducts.put(p.id, p);
        cart.put(p.id, next);
        lastAddedId = p.id;
        persistCart();
        refreshCart();
        if (refreshGrid) refreshQuickGrid();
    }

    void setCartQty(Db.Product p, long qty) {
        if (qty > 0 && !Money.validQty(qty, p.weightBased)) {
            Ui.toast(this, "الكمية كبيرة بزاف — تأكد");
            return;
        }
        pushUndo();
        if (qty <= 0) {
            cart.remove(p.id); cartProducts.remove(p.id);
            if (lastAddedId == p.id) lastAddedId = lastCartKey();
        } else {
            cartProducts.put(p.id, p); cart.put(p.id, qty);
            lastAddedId = p.id;
        }
        persistCart();
        refreshCart();
        refreshQuickGrid();
    }

    private long lastCartKey() {
        long last = -1;
        for (Long k : cart.keySet()) last = k;
        return last;
    }

    void refreshCart() {
        if (txList == null) return;
        final List<Db.CartLine> lines = cartLines();
        final long total = cartTotal();
        long count = 0;
        for (Db.CartLine l : lines) count += l.product.weightBased ? 1 : l.qty;

        // total: count-up + pulse when it grows (scan/add)
        if (totalAnimator != null) totalAnimator.cancel();
        if (total != displayedTotal) {
            final boolean grew = total > displayedTotal;
            totalAnimator = android.animation.ValueAnimator.ofInt(
                    (int) Math.min(displayedTotal, Integer.MAX_VALUE),
                    (int) Math.min(total, Integer.MAX_VALUE));
            totalAnimator.setDuration(300);
            totalAnimator.setInterpolator(new android.view.animation.DecelerateInterpolator());
            totalAnimator.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(android.animation.ValueAnimator a) {
                    cartTotalLbl.setText(Money.fmt((Integer) a.getAnimatedValue()));
                }
            });
            totalAnimator.start();
            displayedTotal = total;
            if (grew && !lines.isEmpty()) {
                cartTotalLbl.animate().scaleX(1.05f).scaleY(1.05f).setDuration(110)
                        .withEndAction(new Runnable() {
                            @Override public void run() {
                                cartTotalLbl.animate().scaleX(1f).scaleY(1f)
                                        .setDuration(180).start();
                            }
                        }).start();
            }
        } else {
            cartTotalLbl.setText(Money.fmt(total));
        }
        cartCountLbl.setText(lines.isEmpty() ? ""
                : count + (count == 1 ? " منتج" : " منتجات"));
        if (quickTotalLbl != null) quickTotalLbl.setText(Money.fmt(total));

        Db.CartLine lastLine = null;
        for (Db.CartLine l : lines) if (l.product.id == lastAddedId) lastLine = l;
        if (lastLine == null && !lines.isEmpty()) lastLine = lines.get(lines.size() - 1);
        lastItemLbl.setText(lastLine == null ? ""
                : Money.iso(lastLine.product.name) + " — " + Money.fmt(lastLine.total()));

        boolean enabled = !lines.isEmpty();
        cashBtn.setEnabled(enabled);
        creditBtn.setEnabled(enabled);
        undoBtn.setEnabled(!undoStack.isEmpty());
        clearBtn.setEnabled(enabled);
        cashBtn.setAlpha(enabled ? 1f : 0.38f);
        creditBtn.setAlpha(enabled ? 1f : 0.38f);
        undoBtn.setAlpha(undoStack.isEmpty() ? 0.35f : 1f);
        clearBtn.setAlpha(enabled ? 1f : 0.35f);
        cartTotalLbl.setContentDescription("المجموع " + Money.fmt(total));

        txList.removeAllViews();
        if (lines.isEmpty()) {
            txList.addView(Ui.emptyState(this, "العملية فارغة", "",
                    "منتجات سريعة", new View.OnClickListener() {
                        @Override public void onClick(View v) { openQuick(false); }
                    }));
            return;
        }
        for (final Db.CartLine l : lines) {
            txList.addView(txLine(l, l.product.id == lastAddedId), Ui.lpW());
        }
        if (txScroll != null) {
            txScroll.post(new Runnable() {
                @Override public void run() {
                    txScroll.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
    }

    private View txLine(final Db.CartLine l, boolean isLast) {
        // One row per line: >=4 lines visible without clipping.
        LinearLayout card = Ui.row(this);
        card.setBackground(isLast
                ? Ui.bgStroke(Ui.WASH, Ui.INK, 1.5f, 18, this)
                : Ui.bgStroke(Ui.PAPER, Ui.LINE, 1, 18, this));
        card.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8));
        card.setMinimumHeight(Ui.dp(this, 72));
        LinearLayout.LayoutParams cardLp = Ui.lpW();
        cardLp.bottomMargin = Ui.dp(this, 8);
        card.setLayoutParams(cardLp);

        View thumb = ImageLoader.thumb(this, l.product.photo, l.product.name, 36);
        LinearLayout.LayoutParams thp = Ui.lp(Ui.dp(this, 36), Ui.dp(this, 36));
        thp.setMarginEnd(Ui.dp(this, 8));
        card.addView(thumb, thp);

        LinearLayout info = Ui.col(this);
        LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.weight = 1; ilp.setMarginEnd(Ui.dp(this, 6));
        TextView name = Ui.text(this, l.product.name, 14.5f, Ui.semi(), Ui.INK);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(name);
        String unit = l.product.weightBased
                ? Money.fmtPerKg(l.product.price) + " × " + Money.weightLabel(l.qty)
                : Money.fmt(l.product.price) + " للحبة";
        TextView unitLbl = Ui.text(this, unit, 12.5f, Ui.reg(), Ui.MUTED);
        unitLbl.setMaxLines(1);
        unitLbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(unitLbl);
        card.addView(info, ilp);

        if (l.product.weightBased) {
            TextView w = Ui.text(this, Money.weightLabel(l.qty), 15, Ui.bold(), Ui.INK);
            w.setGravity(Gravity.CENTER);
            w.setBackground(Ui.bg(Ui.PAPER, 12, this));
            w.setMinHeight(Ui.dp(this, 48));
            w.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
            w.setClickable(true);
            Ui.label(w, "عدّل وزن " + l.product.name);
            Ui.pressable(w);
            w.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    showWeightDialog(l.product, l.qty, false);
                }
            });
            card.addView(w);
        } else {
            card.addView(stepper(l));
        }

        LinearLayout sumBox = Ui.col(this);
        sumBox.setGravity(Gravity.END);
        TextView sum = Ui.text(this, Money.fmt(l.total()), 16, Ui.bold(), Ui.INK);
        sum.setMaxLines(1);
        sumBox.addView(sum);
        if (isLast) {
            TextView tag = Ui.badge(this, "الأخير", true);
            LinearLayout.LayoutParams tlp2 = Ui.lp(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp2.topMargin = Ui.dp(this, 3);
            tlp2.gravity = Gravity.END;
            sumBox.addView(tag, tlp2);
        }
        LinearLayout.LayoutParams slp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMarginStart(Ui.dp(this, 8));
        card.addView(sumBox, slp);

        LinearLayout remove = Ui.col(this);
        remove.setGravity(Gravity.CENTER);
        remove.setLayoutParams(Ui.lp(Ui.dp(this, 48), Ui.dp(this, 48)));
        remove.addView(Ui.icon(this, R.drawable.ic_close, Ui.MUTED, 19));
        remove.setClickable(true);
        Ui.label(remove, "احذف " + l.product.name);
        Ui.pressable(remove);
        remove.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setCartQty(l.product, 0); }
        });
        card.addView(remove);
        return card;
    }

    private LinearLayout stepper(final Db.CartLine l) {
        LinearLayout s = Ui.row(this);
        s.addView(stepBtn(R.drawable.ic_minus, "نقص " + l.product.name,
                new View.OnClickListener() {
            @Override public void onClick(View v) { setCartQty(l.product, l.qty - 1); }
        }));
        TextView q = Ui.text(this, String.valueOf(l.qty), 16, Ui.bold(), Ui.INK);
        q.setGravity(Gravity.CENTER);
        q.setMinWidth(Ui.dp(this, 28));
        s.addView(q);
        s.addView(stepBtn(R.drawable.ic_plus, "زيد " + l.product.name,
                new View.OnClickListener() {
            @Override public void onClick(View v) { setCartQty(l.product, l.qty + 1); }
        }));
        return s;
    }

    private LinearLayout stepBtn(int iconRes, String desc,
                                 View.OnClickListener click) {
        LinearLayout b = Ui.col(this);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.bg(Ui.WASH, 12, this));
        b.setLayoutParams(Ui.lp(Ui.dp(this, 48), Ui.dp(this, 48)));
        b.addView(Ui.icon(this, iconRes, Ui.INK, 20));
        b.setClickable(true);
        Ui.label(b, desc);
        Ui.pressable(b);
        b.setOnClickListener(click);
        return b;
    }


    // ================= weight dialog =================
    /** Grams dialog with live price preview. From Quick it ADDS to any
     *  grams already in the cart (shown in the preview); from the cart
     *  line it REPLACES. A 0-DZD weight (kg typed as grams) is refused. */
    void showWeightDialog(final Db.Product p, final Long currentGrams,
                          final boolean fromQuick) {
        final Long inCart = cart.get(p.id);
        final long already = currentGrams == null && inCart != null ? inCart : 0;
        LinearLayout body = Ui.sheetBody(this, p.name, Money.fmtPerKg(p.price)
                + (already > 0 ? " · في العملية " + Money.weightLabel(already) : ""));
        final EditText grams = Ui.input(this, "الوزن بالغرام", true, false);
        if (currentGrams != null && currentGrams > 0) grams.setText(String.valueOf(currentGrams));
        body.addView(Ui.field(this, "الوزن (غ)", grams));
        LinearLayout chips = Ui.row(this);
        final long[] quick = {100, 250, 500, 750, 1000};
        for (final long g : quick) {
            TextView chip = Ui.chip(this, Money.weightLabel(g), false);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    grams.setText(String.valueOf(g));
                    grams.setSelection(grams.getText().length());
                }
            });
            chips.addView(chip);
        }
        body.addView(chips, Ui.lpW());
        final TextView preview = Ui.text(this, "", 17, Ui.bold(), Ui.INK);
        LinearLayout.LayoutParams pvp = Ui.lpW();
        pvp.topMargin = Ui.dp(this, 16);
        preview.setGravity(Gravity.CENTER);
        body.addView(preview, pvp);
        final Runnable updatePreview = new Runnable() {
            @Override public void run() {
                long g = Ui.parseLong(grams);
                if (g <= 0) { preview.setText(""); return; }
                long total = Money.lineTotal(p.price, g, true);
                String t = Money.weightLabel(g) + " = " + Money.fmt(total);
                if (already > 0) {
                    t += " · المجموع " + Money.weightLabel(already + g)
                            + " = " + Money.fmt(
                                    Money.lineTotal(p.price, already + g, true));
                }
                preview.setText(t);
                preview.setTextColor(total <= 0 ? Ui.DANGER : Ui.INK);
            }
        };
        grams.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                updatePreview.run();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        updatePreview.run();
        LinearLayout actions = Ui.row(this);
        LinearLayout.LayoutParams ap = Ui.lpW();
        ap.topMargin = Ui.dp(this, 18);
        TextView cancel = Ui.softButton(this, "إلغاء");
        LinearLayout.LayoutParams c1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1.weight = 1; c1.setMarginEnd(Ui.dp(this, 10));
        actions.addView(cancel, c1);
        TextView ok = Ui.button(this, currentGrams == null ? "زيد" : "احفظ", true);
        LinearLayout.LayoutParams c2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(ok, c2);
        body.addView(actions, ap);
        final AlertDialog d = Ui.sheetWithKeyboard(this, Ui.scroll(this, body), grams);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                long g = Ui.parseLong(grams);
                if (g <= 0) { Ui.toast(MainActivity.this, "اكتب الوزن"); return; }
                if (g > 200000) {
                    Ui.toast(MainActivity.this, "الوزن كبير بزاف — تأكد");
                    return;
                }
                if (Money.lineTotal(p.price, g, true) <= 0) {
                    Ui.toast(MainActivity.this, "الوزن بالغرام — ذا يسوى 0 دج");
                    return;
                }
                if (currentGrams == null) addToCart(p, g);
                else setCartQty(p, g);
                d.dismiss();
                if (fromQuick) closeQuick();
            }
        });
    }

    // ================= checkout =================
    /** Warn before creating a second ledger for the same person
     *  (same normalized name or phone). Proceed only on confirm. */
    void warnDuplicateCustomer(String name, String phone, long excludeId,
                               final Runnable proceed) {
        java.util.List<Db.Customer> dups =
                db.findCustomerDuplicates(name, phone, excludeId);
        if (dups.isEmpty()) { proceed.run(); return; }
        Db.Customer d = dups.get(0);
        String bal = d.balance > 0 ? "عليه " + Money.fmt(d.balance)
                : d.balance < 0 ? "عندو عندنا " + Money.fmt(-d.balance)
                : "الرصيد 0 دج";
        confirmDialog("زبون موجود بنفس الاسم؟",
                Money.iso(d.name) + (d.archived ? " (مؤرشف)" : "")
                        + " — " + bal + "\nتزيد واحد آخر؟",
                "زيد واحد آخر", proceed);
    }

    private void showCreditPicker() {
        final long total = cartTotal();
        LinearLayout body = Ui.sheetBody(this, "على الدين — " + Money.fmt(total), null);
        final EditText search = Ui.input(this, "ابحث باسم الزبون…", false, false);
        body.addView(Ui.field(this, "البحث", search));
        final LinearLayout list = Ui.col(this);
        body.addView(list, Ui.lpW());
        final AlertDialog[] dHolder = new AlertDialog[1];
        final Runnable render = new Runnable() {
            @Override public void run() {
                list.removeAllViews();
                java.util.List<Db.Customer> found =
                        db.customers(search.getText().toString());
                if (found.isEmpty()) {
                    list.addView(Ui.emptyState(MainActivity.this,
                            "ما كاش زبون بهذا الاسم", ""));
                }
                for (final Db.Customer c : found) {
                    LinearLayout rowL = Ui.row(MainActivity.this);
                    rowL.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE, 1, 16,
                            MainActivity.this));
                    rowL.setPadding(Ui.dp(MainActivity.this, 14),
                            Ui.dp(MainActivity.this, 10),
                            Ui.dp(MainActivity.this, 14),
                            Ui.dp(MainActivity.this, 10));
                    rowL.setMinimumHeight(Ui.dp(MainActivity.this, 64));
                    rowL.addView(avatar(c.name, 46));
                    LinearLayout info = Ui.col(MainActivity.this);
                    LinearLayout.LayoutParams ilp = Ui.lp(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    ilp.weight = 1;
                    ilp.setMarginStart(Ui.dp(MainActivity.this, 12));
                    info.addView(Ui.text(MainActivity.this, c.name, 16,
                            Ui.semi(), Ui.INK));
                    info.addView(Ui.text(MainActivity.this,
                            c.balance > 0 ? Money.fmt(c.balance)
                                    + (c.oldestDebtTs > 0 ? " · "
                                            + Money.debtAgeLabel(c.oldestDebtTs,
                                                    System.currentTimeMillis())
                                            : "")
                            : c.balance < 0 ? "عندو عندنا "
                                    + Money.fmt(-c.balance)
                            : "0 دج",
                            13, Ui.reg(), Ui.MUTED));
                    rowL.addView(info, ilp);
                    if (Money.exceedsLimit(c.balance, total, c.debtLimit)) {
                        rowL.addView(Ui.badge(MainActivity.this,
                                "يفوت الحد", true));
                    }
                    rowL.setClickable(true);
                    Ui.pressable(rowL);
                    rowL.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            if (Money.exceedsLimit(c.balance, total,
                                    c.debtLimit)) {
                                confirmDialog("يفوت حد الدين",
                                        Money.fmt(c.balance) + " / "
                                                + Money.fmt(c.debtLimit)
                                                + " — " + Money.iso("+"
                                                + Money.num(total) + " دج") + "؟",
                                        "سجّل", new Runnable() {
                                            @Override public void run() {
                                                dHolder[0].dismiss();
                                                completeSale("debt", c.id,
                                                        c.name, null);
                                            }
                                        });
                            } else {
                                dHolder[0].dismiss();
                                completeSale("debt", c.id, c.name, null);
                            }
                        }
                    });
                    LinearLayout.LayoutParams rp = Ui.lpW();
                    rp.bottomMargin = Ui.dp(MainActivity.this, 10);
                    list.addView(rowL, rp);
                }
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                render.run();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        render.run();
        // new customer inline
        body.addView(Ui.spacer(this, 6));
        final EditText newName = Ui.input(this, "اسم زبون جديد", false, false);
        body.addView(Ui.field(this, "زبون جديد", newName));
        TextView addBtn = Ui.button(this, "زيد وسجّل", false);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String name = newName.getText().toString().trim()
                        .replaceAll("\\s+", " ");
                if (name.length() < 2) {
                    Ui.toast(MainActivity.this, "اكتب اسم الزبون");
                    return;
                }
                warnDuplicateCustomer(name, "", 0, new Runnable() {
                    @Override public void run() {
                        long id = db.addCustomer(name, "", 0);
                        if (id <= 0) {
                            Ui.toast(MainActivity.this, "ما تزادش — عاود");
                            return;
                        }
                        dHolder[0].dismiss();
                        completeSale("debt", id, name, null);
                    }
                });
            }
        });
        body.addView(addBtn, Ui.lpW());
        TextView cancel = Ui.softButton(this, "إلغاء");
        LinearLayout.LayoutParams cap = Ui.lpW();
        cap.topMargin = Ui.dp(this, 10);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dHolder[0].dismiss(); }
        });
        body.addView(cancel, cap);
        dHolder[0] = Ui.sheet(this, Ui.scroll(this, body));
    }

    void completeSale(String type, long customerId, String customerName, String extra) {
        List<Db.CartLine> lines = cartLines();
        if (lines.isEmpty()) return;
        long saleId = db.recordSale(lines, type, customerId);
        if (saleId <= 0) {
            // Sale did not record: keep the cart, say so honestly.
            Ui.toast(this, "ما تسجلتش البيعة — عاود");
            return;
        }
        purgeCartAndUndo();
        refreshAll();
        Receipt.show(this, saleId);
    }

    /** Clear cart AND undo stack: after wipe/reseed/restore, undo must
     *  never resurrect deleted products. */
    void purgeCartAndUndo() {
        cart.clear();
        cartProducts.clear();
        undoStack.clear();
        lastAddedId = -1;
        persistCart();
        refreshCart();
        refreshQuickGrid();
    }

    LinearLayout avatar(String name, int sizeDp) {
        LinearLayout a = Ui.col(this);
        a.setGravity(Gravity.CENTER);
        a.setBackground(Ui.bgStroke(Ui.WASH, Ui.LINE, 1, 99, this));
        a.setLayoutParams(Ui.lp(Ui.dp(this, sizeDp), Ui.dp(this, sizeDp)));
        a.setClipToOutline(true);
        String letter = Money.avatarLetter(name);
        TextView t = Ui.text(this, letter, Math.min(sizeDp * 0.40f, 24), Ui.bold(), Ui.INK);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, 1f);
        t.setMaxLines(1);
        t.setPadding(0, 0, 0, 0);
        a.addView(t, Ui.lp(Ui.dp(this, sizeDp), Ui.dp(this, sizeDp)));
        a.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        return a;
    }

    void confirmDialog(String title, String desc, String yesLabel, final Runnable onYes) {
        LinearLayout body = Ui.sheetBody(this, title, desc);
        LinearLayout actions = Ui.row(this);
        TextView no = Ui.softButton(this, "لا، ارجع");
        LinearLayout.LayoutParams c1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1.weight = 1; c1.setMarginEnd(Ui.dp(this, 10));
        actions.addView(no, c1);
        TextView yes = Ui.button(this, yesLabel, true);
        LinearLayout.LayoutParams c2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(yes, c2);
        body.addView(actions, Ui.lpW());
        final AlertDialog d = Ui.sheet(this, body);
        no.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        yes.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); onYes.run(); }
        });
    }

    /** Second deliberate step for destructive actions: type the word. */
    void confirmDestructive(String title, String desc, final String word,
                            final Runnable onYes) {
        LinearLayout body = Ui.sheetBody(this, title, desc);
        final EditText input = Ui.input(this, word, false, false);
        body.addView(Ui.field(this, "اكتب: " + word, input));
        LinearLayout actions = Ui.row(this);
        TextView no = Ui.softButton(this, "لا، ارجع");
        LinearLayout.LayoutParams c1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1.weight = 1; c1.setMarginEnd(Ui.dp(this, 10));
        actions.addView(no, c1);
        TextView yes = Ui.button(this, word, true);
        LinearLayout.LayoutParams c2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(yes, c2);
        body.addView(actions, Ui.lpW());
        final AlertDialog d = Ui.sheetWithKeyboard(this, Ui.scroll(this, body), input);
        no.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        yes.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!word.equals(input.getText().toString().trim())) {
                    Ui.toast(MainActivity.this, "اكتب الكلمة بالضبط");
                    return;
                }
                d.dismiss();
                onYes.run();
            }
        });
    }

    // ================= backup restore =================
    void launchRestorePicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_RESTORE);
        } catch (Exception e) {
            Ui.toast(this, "ما قدرناش نفتحو الملفات");
        }
    }

    static String countsLine(Db.Counts k) {
        return k.products + " منتج · " + k.customers + " زبون · "
                + k.sales + " بيعة · الدين " + Money.fmt(k.totalDebt);
    }

    /** Preview counts first; apply only after confirm + typed word.
     *  A snapshot of current data is taken before anything is replaced. */
    void showRestorePreview(final Backup.Preview pv) {
        if (pv == null || pv.error != null) {
            Ui.toast(this, pv != null && pv.error != null ? pv.error
                    : "ملف ما هوش نسخة Comptoir");
            return;
        }
        String when = Ui.arabicDate("d MMMM yyyy — HH:mm", new Date(pv.createdTs));
        String nowLine;
        try { nowLine = countsLine(db.counts()); }
        catch (Exception e) { nowLine = "قاعدة خاسرة"; }
        String desc = "نسخة " + when + "\n" + countsLine(pv.counts)
                + "\nالآن: " + nowLine
                + "\nالاسترجاع يبدّل بيانات الآن.";
        confirmDialog("ترجّع هذي النسخة؟", desc, "رجّع", new Runnable() {
            @Override public void run() {
                confirmDestructive("متأكد؟", countsLine(pv.counts), "رجّع",
                        new Runnable() {
                            @Override public void run() {
                                boolean wasCorrupt = Db.corruptDetected;
                                Backup.RestoreResult res =
                                        Backup.applyRestore(MainActivity.this, db, pv);
                                db = res.db;
                                if (res.ok && wasCorrupt) {
                                    buildShell();
                                    restoreCart();
                                    showTab(0);
                                }
                                purgeCartAndUndo();
                                debtUi.resetOpen();
                                refreshAll();
                                Ui.toast(MainActivity.this, res.ok
                                        ? "ترجّعت النسخة"
                                        : "ما ترجّعتش — بياناتك كيما كانت");
                            }
                        });
            }
        });
    }

    // ================= embedded catalog (Open Food Facts, ODbL) =================
    /** Lazy catalog: parse the 29k catalog at startup ONLY when photo
     *  backfill can heal something and has not run yet. Otherwise it
     *  loads on first scan / catalog open — cold start pays nothing
     *  and ~17 MB stays unretained for sessions that never scan. */
    private void preloadCatalog() {
        if (!db.photoBackfillPending()) return;
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                ensureCatalog();
                int healed = db.backfillPhotos();
                db.markPhotoBackfillDone();
                if (healed > 0) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() { refreshAll(); }
                    });
                }
            }
        }, "catalog-load");
        t.setDaemon(true);
        t.start();
    }

    private final Object catalogLock = new Object();

    /** Sync-load the embedded catalog. Call OFF the UI thread. */
    void ensureCatalog() {
        if (Catalog.isLoaded()) return;
        synchronized (catalogLock) {
            if (Catalog.isLoaded()) return;
            try {
                java.io.InputStream in = getAssets().open("catalog-off.json.gz");
                Catalog.loadGzip(in);
                in.close();
            } catch (Exception e) {
                // Catalog asset unreadable: scanning still works.
            }
        }
    }

    /** Load catalog in background, then run on UI thread. */
    void ensureCatalogAsync(final Runnable done) {
        if (Catalog.isLoaded()) { done.run(); return; }
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                ensureCatalog();
                runOnUiThread(done);
            }
        }, "catalog-ensure");
        t.setDaemon(true);
        t.start();
    }

    // ================= scanning =================
    void launchScanner(final boolean single) {
        // Always open: ScannerActivity asks for the camera itself and
        // manual code entry works even when permission is denied.
        Intent i = new Intent(this, ScannerActivity.class);
        i.putExtra("mode", single ? "single" : "pos");
        startActivityForResult(i, single ? REQ_SCAN_SINGLE : REQ_SCAN_POS);
    }


    void scanIntoField(EditText field) { scanIntoField(field, null); }

    void scanIntoField(EditText field, Runnable after) {
        pendingBarcodeField = field;
        pendingScanFieldCallback = after;
        launchScanner(true);
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_SCAN_SINGLE && result == RESULT_OK && data != null) {
            String code = data.getStringExtra("barcode");
            if (pendingBarcodeField != null && code != null) {
                pendingBarcodeField.setText(code);
                if (pendingScanFieldCallback != null) pendingScanFieldCallback.run();
            }
            pendingBarcodeField = null;
            pendingScanFieldCallback = null;
        } else if (req == REQ_RESTORE && result == RESULT_OK && data != null
                && data.getData() != null) {
            showRestorePreview(Backup.previewUri(this, data.getData()));
        } else if (req == REQ_SCAN_POS) {
            if (result == RESULT_OK && data != null) {
                long[] ids = data.getLongArrayExtra("productIds");
                long[] qtys = data.getLongArrayExtra("qtys");
                if (ids != null && qtys != null) {
                    for (int i = 0; i < ids.length && i < qtys.length; i++) {
                        Db.Product p = db.byId(ids[i]);
                        if (p != null && qtys[i] > 0) addToCart(p, qtys[i]);
                    }
                }
            }
            refreshCart();
            if (currentTab == 1) productsUi.refresh();
        }
    }

}
