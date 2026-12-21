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
    private TextView cartTotalLbl, cartCountLbl, lastItemLbl, cashBtn, creditBtn;
    private TextView undoBtn, clearBtn;
    private String posCategory = "";
    private EditText pendingBarcodeField;
    private Runnable pendingAfterScan;
    private Runnable pendingScanFieldCallback;

    ProductsUi productsUi;
    DebtUi debtUi;
    TodayUi todayUi;
    StatsUi statsUi;
    private View[] pages = new View[5];

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.initFonts(this);
        Ui.setStatusBarDark(this);
        db = new Db(this);
        productsUi = new ProductsUi(this);
        debtUi = new DebtUi(this);
        todayUi = new TodayUi(this);
        statsUi = new StatsUi(this);
        buildShell();
        showTab(0);
        preloadCatalog();
        Updater.checkOnLaunch(this);
    }

    // ================= shell =================
    private void buildShell() {
        LinearLayout root = Ui.col(this);
        root.setBackgroundColor(Ui.PAPER);

        // header
        LinearLayout header = Ui.row(this);
        header.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 14));
        LinearLayout mark = Ui.col(this);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(Ui.bg(Ui.INK, 14, this));
        mark.setLayoutParams(Ui.lp(Ui.dp(this, 48), Ui.dp(this, 48)));
        mark.addView(Ui.icon(this, R.drawable.ic_basket, Ui.PAPER, 26));
        header.addView(mark);
        LinearLayout titles = Ui.col(this);
        LinearLayout.LayoutParams tlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.weight = 1; tlp.setMarginStart(Ui.dp(this, 12));
        TextView brand = Ui.text(this, "Comptoir", 19, Ui.bold(), Ui.INK);
        brand.setGravity(Gravity.START);
        titles.addView(brand);
        String date = new SimpleDateFormat("EEEE d MMMM", new Locale("ar")).format(new Date());
        TextView dateLbl = Ui.text(this, date, 12.5f, Ui.med(), Ui.MUTED);
        dateLbl.setGravity(Gravity.START);
        LinearLayout.LayoutParams dlp = Ui.lpW();
        dlp.topMargin = Ui.dp(this, 2);
        titles.addView(dateLbl, dlp);
        header.addView(titles, tlp);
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
        }
        quickOpen = false;
        if (quickPage != null) quickPage.setVisibility(View.GONE);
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
        int owing = 0;
        for (Db.Customer c : db.customers()) if (c.balance > 0) owing++;
        debtDot.setVisibility(owing > 0 ? View.VISIBLE : View.GONE);
        debtDot.setText(String.valueOf(owing));
    }

    void refreshAll() {
        refreshPos();
        productsUi.refresh();
        debtUi.refresh();
        todayUi.refresh();
        statsUi.refresh();
        updateDebtDot();
    }

    // ================= POS page (home) =================
    // Home = total hero (biggest element) + scan + search/quick entry +
    // current transaction always visible + pay actions.
    // The quick-products grid lives in its own section (buildQuickPage).
    private View buildPosPage() {
        posPage = Ui.col(this);
        posPage.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 12));

        // ---- total hero: biggest, clearest element on screen ----
        LinearLayout hero = Ui.col(this);
        hero.setBackground(Ui.bg(Ui.INK, 24, this));
        hero.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 16));
        LinearLayout heroTop = Ui.row(this);
        TextView totalLblTitle = Ui.text(this, "المجموع", 14, Ui.semi(), Ui.ON_DARK_MUTED);
        LinearLayout.LayoutParams htt = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        htt.weight = 1;
        heroTop.addView(totalLblTitle, htt);
        cartCountLbl = Ui.text(this, "", 13, Ui.semi(), Ui.ON_DARK_MUTED);
        heroTop.addView(cartCountLbl);
        hero.addView(heroTop, Ui.lpW());
        cartTotalLbl = Ui.text(this, "0 دج", 64, Ui.bold(), Ui.PAPER);
        cartTotalLbl.setMaxLines(1);
        cartTotalLbl.setAutoSizeTextTypeUniformWithConfiguration(30, 72, 2,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams ctl = Ui.lpW();
        ctl.topMargin = Ui.dp(this, 2);
        hero.addView(cartTotalLbl, ctl);
        lastItemLbl = Ui.text(this, "", 13.5f, Ui.reg(), Ui.ON_DARK_MUTED);
        lastItemLbl.setMaxLines(1);
        lastItemLbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
        hero.addView(lastItemLbl, Ui.lpW());
        posPage.addView(hero, Ui.lpW());

        // ---- big scan button ----
        LinearLayout scan = Ui.row(this);
        scan.setBackground(Ui.bg(Ui.INK, 20, this));
        scan.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16));
        scan.setMinimumHeight(Ui.dp(this, 76));
        scan.addView(Ui.icon(this, R.drawable.ic_barcode, Ui.PAPER, 38));
        LinearLayout scanTitles = Ui.col(this);
        LinearLayout.LayoutParams stlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.weight = 1; stlp.setMarginStart(Ui.dp(this, 14));
        scanTitles.addView(Ui.text(this, "امسح الباركود", 18, Ui.bold(), Ui.PAPER));
        scan.addView(scanTitles, stlp);
        LinearLayout go = Ui.col(this);
        go.setGravity(Gravity.CENTER);
        go.setBackground(Ui.bg(0xFF262626, 12, this));
        go.setLayoutParams(Ui.lp(Ui.dp(this, 44), Ui.dp(this, 44)));
        go.addView(Ui.icon(this, R.drawable.ic_scan_frame, Ui.PAPER, 22));
        scan.addView(go);
        scan.setClickable(true);
        Ui.pressable(scan);
        scan.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launchScanner(false); }
        });
        LinearLayout.LayoutParams scanLp = Ui.lpW();
        scanLp.topMargin = Ui.dp(this, 12);
        posPage.addView(scan, scanLp);

        // ---- search entry + quick products entry ----
        LinearLayout entryRow = Ui.row(this);
        LinearLayout.LayoutParams erp = Ui.lpW();
        erp.topMargin = Ui.dp(this, 10);
        LinearLayout searchEntry = Ui.row(this);
        searchEntry.setBackground(Ui.bg(Ui.WASH, 16, this));
        searchEntry.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        searchEntry.setMinimumHeight(Ui.dp(this, 56));
        searchEntry.addView(Ui.icon(this, R.drawable.ic_search, Ui.MUTED, 21));
        TextView searchHint = Ui.text(this, "ابحث باسم المنتج…", 15, Ui.med(), Ui.MUTED);
        LinearLayout.LayoutParams shp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        shp.weight = 1; shp.setMarginStart(Ui.dp(this, 10));
        searchEntry.addView(searchHint, shp);
        searchEntry.setClickable(true);
        Ui.pressable(searchEntry);
        searchEntry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openQuick(true); }
        });
        LinearLayout.LayoutParams selp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        selp.weight = 1.15f; selp.setMarginEnd(Ui.dp(this, 10));
        entryRow.addView(searchEntry, selp);

        LinearLayout quickEntry = Ui.row(this);
        quickEntry.setBackground(Ui.bgStroke(Ui.PAPER, Ui.INK, 1.5f, 16, this));
        quickEntry.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        quickEntry.setMinimumHeight(Ui.dp(this, 56));
        quickEntry.setGravity(Gravity.CENTER);
        quickEntry.addView(Ui.icon(this, R.drawable.ic_box, Ui.INK, 21));
        TextView quickLbl = Ui.text(this, "منتجات سريعة", 15.5f, Ui.bold(), Ui.INK);
        LinearLayout.LayoutParams qlp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        qlp.setMarginStart(Ui.dp(this, 8));
        quickEntry.addView(quickLbl, qlp);
        quickEntry.setClickable(true);
        Ui.pressable(quickEntry);
        quickEntry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openQuick(false); }
        });
        LinearLayout.LayoutParams qelp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        qelp.weight = 1f;
        entryRow.addView(quickEntry, qelp);
        posPage.addView(entryRow, erp);

        // ---- current transaction header ----
        LinearLayout txHead = Ui.row(this);
        LinearLayout.LayoutParams thp = Ui.lpW();
        thp.topMargin = Ui.dp(this, 16); thp.bottomMargin = Ui.dp(this, 10);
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
        prp.topMargin = Ui.dp(this, 10);
        creditBtn = Ui.button(this, "على الدين", false);
        creditBtn.setTextSize(17);
        creditBtn.setMinHeight(Ui.dp(this, 64));
        LinearLayout.LayoutParams cbp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbp.weight = 1f; cbp.setMarginEnd(Ui.dp(this, 10));
        creditBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (!cart.isEmpty()) showCreditPicker(); }
        });
        payRow.addView(creditBtn, cbp);
        cashBtn = Ui.button(this, "خلّص", true);
        cashBtn.setTextSize(18);
        cashBtn.setMinHeight(Ui.dp(this, 64));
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
        b.setMinHeight(Ui.dp(this, 44));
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
        quickSearch.setHintTextColor(0xFFA8A8A4);
        quickSearch.setTextColor(Ui.INK);
        quickSearch.setTextSize(16);
        quickSearch.setTypeface(Ui.med());
        quickSearch.setSingleLine(true);
        quickSearch.setBackgroundColor(0x00000000);
        quickSearch.setMinHeight(Ui.dp(this, 52));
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
        return page;
    }

    void openQuick(final boolean focusSearch) {
        quickOpen = true;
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
        if (quickPage != null) quickPage.setVisibility(View.GONE);
        refreshCart();
    }

    @Override public void onBackPressed() {
        if (quickOpen) { closeQuick(); return; }
        super.onBackPressed();
    }

    void refreshPos() {
        refreshQuickChips();
        refreshQuickGrid();
        refreshCart();
    }

    private void refreshQuickChips() {
        if (quickChips == null) return;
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
        if (quickGrid == null) return;
        quickGrid.removeAllViews();
        String q = quickSearch == null ? "" : quickSearch.getText().toString();
        List<Db.Product> list = db.products(q, posCategory);
        if (list.isEmpty()) {
            quickGrid.addView(Ui.emptyState(this, "ما كاش منتجات", ""));
            return;
        }
        for (int i = 0; i < list.size(); i += 3) {
            LinearLayout rowL = Ui.row(this);
            rowL.setGravity(Gravity.TOP);
            LinearLayout.LayoutParams rp = Ui.lpW();
            rp.bottomMargin = Ui.dp(this, 10);
            for (int j = 0; j < 3; j++) {
                LinearLayout.LayoutParams cp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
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
        name.setMaxLines(2);
        card.addView(name);
        TextView price = Ui.text(this,
                Money.num(p.price) + (p.weightBased ? " دج/كغ" : " دج"), 15, Ui.bold(), Ui.INK);
        price.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams plp = Ui.lpW();
        plp.topMargin = Ui.dp(this, 6);
        card.addView(price, plp);
        if (Money.isLowStock(p.stock, p.weightBased)) {
            TextView low = Ui.text(this, p.stock <= 0 ? "خلص" : "قريب يخلص", 11.5f, Ui.semi(), Ui.DANGER);
            low.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams llp = Ui.lpW();
            llp.topMargin = Ui.dp(this, 3);
            card.addView(low, llp);
        }
        frame.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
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
            blp.setMargins(0, Ui.dp(this, 6), Ui.dp(this, 6), 0);
            frame.addView(badge, blp);
        }
        frame.setClickable(true);
        Ui.pressable(frame);
        frame.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(final View v) {
                if (p.weightBased) {
                    returnHomeAfterWeight = true;
                    showWeightDialog(p, null);
                } else {
                    addToCart(p, 1);
                    flashCard(v);
                    v.postDelayed(new Runnable() {
                        @Override public void run() { closeQuick(); }
                    }, 150);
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
    private boolean returnHomeAfterWeight = false;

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
        refreshCart();
        refreshQuickGrid();
    }

    void clearCart() {
        if (cart.isEmpty()) return;
        pushUndo();
        cart.clear();
        cartProducts.clear();
        lastAddedId = -1;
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

    void addToCart(Db.Product p, long qty) {
        pushUndo();
        cartProducts.put(p.id, p);
        Long cur = cart.get(p.id);
        cart.put(p.id, (cur == null ? 0 : cur) + qty);
        lastAddedId = p.id;
        refreshCart();
        refreshQuickGrid();
    }

    void setCartQty(Db.Product p, long qty) {
        pushUndo();
        if (qty <= 0) {
            cart.remove(p.id); cartProducts.remove(p.id);
            if (lastAddedId == p.id) lastAddedId = lastCartKey();
        } else {
            cartProducts.put(p.id, p); cart.put(p.id, qty);
            lastAddedId = p.id;
        }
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

        Db.CartLine lastLine = null;
        for (Db.CartLine l : lines) if (l.product.id == lastAddedId) lastLine = l;
        if (lastLine == null && !lines.isEmpty()) lastLine = lines.get(lines.size() - 1);
        lastItemLbl.setText(lastLine == null ? ""
                : lastLine.product.name + " — " + Money.fmt(lastLine.total()));

        boolean enabled = !lines.isEmpty();
        cashBtn.setAlpha(enabled ? 1f : 0.38f);
        creditBtn.setAlpha(enabled ? 1f : 0.38f);
        undoBtn.setAlpha(undoStack.isEmpty() ? 0.35f : 1f);
        clearBtn.setAlpha(enabled ? 1f : 0.35f);

        txList.removeAllViews();
        if (lines.isEmpty()) {
            txList.addView(Ui.emptyState(this, "العملية فارغة", ""));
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
        LinearLayout card = Ui.col(this);
        card.setBackground(isLast
                ? Ui.bgStroke(Ui.WASH, Ui.INK, 1.5f, 18, this)
                : Ui.bgStroke(Ui.PAPER, Ui.LINE, 1, 18, this));
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        LinearLayout.LayoutParams cardLp = Ui.lpW();
        cardLp.bottomMargin = Ui.dp(this, 10);
        card.setLayoutParams(cardLp);

        LinearLayout row1 = Ui.row(this);
        View thumb = ImageLoader.thumb(this, l.product.photo, l.product.name, 44);
        LinearLayout.LayoutParams thp = Ui.lp(Ui.dp(this, 44), Ui.dp(this, 44));
        thp.setMarginEnd(Ui.dp(this, 10));
        row1.addView(thumb, thp);
        TextView name = Ui.text(this, l.product.name, 16.5f, Ui.semi(), Ui.INK);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.weight = 1;
        row1.addView(name, nlp);
        if (isLast) {
            TextView tag = Ui.badge(this, "الأخير", true);
            LinearLayout.LayoutParams tlp2 = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp2.setMarginStart(Ui.dp(this, 8));
            row1.addView(tag, tlp2);
        }
        TextView sum = Ui.text(this, Money.fmt(l.total()), 18, Ui.bold(), Ui.INK);
        LinearLayout.LayoutParams slp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMarginStart(Ui.dp(this, 10));
        row1.addView(sum, slp);
        LinearLayout remove = Ui.col(this);
        remove.setGravity(Gravity.CENTER);
        remove.setLayoutParams(Ui.lp(Ui.dp(this, 44), Ui.dp(this, 44)));
        remove.addView(Ui.icon(this, R.drawable.ic_close, Ui.MUTED, 19));
        remove.setClickable(true);
        Ui.pressable(remove);
        remove.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setCartQty(l.product, 0); }
        });
        row1.addView(remove);
        card.addView(row1, Ui.lpW());

        LinearLayout row2 = Ui.row(this);
        String unit = l.product.weightBased
                ? Money.fmt(l.product.price) + "/كغ × " + Money.weightLabel(l.qty)
                : Money.fmt(l.product.price) + " للحبة × " + l.qty;
        TextView unitLbl = Ui.text(this, unit, 13.5f, Ui.reg(), Ui.MUTED);
        LinearLayout.LayoutParams ulp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.weight = 1;
        row2.addView(unitLbl, ulp);
        if (l.product.weightBased) {
            TextView w = Ui.text(this, Money.weightLabel(l.qty), 15, Ui.bold(), Ui.INK);
            w.setGravity(Gravity.CENTER);
            w.setBackground(Ui.bg(Ui.PAPER, 12, this));
            w.setMinHeight(Ui.dp(this, 48));
            w.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
            w.setClickable(true);
            Ui.pressable(w);
            w.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showWeightDialog(l.product, l.qty); }
            });
            row2.addView(w);
        } else {
            row2.addView(stepper(l));
        }
        card.addView(row2, Ui.lpW());
        return card;
    }

    private LinearLayout stepper(final Db.CartLine l) {
        LinearLayout s = Ui.row(this);
        s.addView(stepBtn(R.drawable.ic_minus, new View.OnClickListener() {
            @Override public void onClick(View v) { setCartQty(l.product, l.qty - 1); }
        }));
        TextView q = Ui.text(this, String.valueOf(l.qty), 16, Ui.bold(), Ui.INK);
        q.setGravity(Gravity.CENTER);
        q.setMinWidth(Ui.dp(this, 34));
        s.addView(q);
        s.addView(stepBtn(R.drawable.ic_plus, new View.OnClickListener() {
            @Override public void onClick(View v) { setCartQty(l.product, l.qty + 1); }
        }));
        return s;
    }

    private LinearLayout stepBtn(int iconRes, View.OnClickListener click) {
        LinearLayout b = Ui.col(this);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.bg(Ui.WASH, 12, this));
        b.setLayoutParams(Ui.lp(Ui.dp(this, 48), Ui.dp(this, 48)));
        b.addView(Ui.icon(this, iconRes, Ui.INK, 20));
        b.setClickable(true);
        Ui.pressable(b);
        b.setOnClickListener(click);
        return b;
    }


    // ================= weight dialog =================
    void showWeightDialog(final Db.Product p, Long currentGrams) {
        LinearLayout body = Ui.sheetBody(this, p.name, Money.fmt(p.price) + "/كغ");
        final EditText grams = Ui.input(this, "الوزن بالغرام", true, false);
        if (currentGrams != null && currentGrams > 0) grams.setText(String.valueOf(currentGrams));
        body.addView(Ui.field(this, "الوزن (غ)", grams));
        LinearLayout chips = Ui.row(this);
        final long[] quick = {250, 500, 750, 1000};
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
        grams.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                long g = Ui.parseLong(grams);
                preview.setText(g > 0 ? Money.weightLabel(g) + " = " + Money.fmt(
                        Money.lineTotal(p.price, g, true)) : "");
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        if (currentGrams != null && currentGrams > 0) {
            preview.setText(Money.weightLabel(currentGrams) + " = " + Money.fmt(
                    Money.lineTotal(p.price, currentGrams, true)));
        }
        LinearLayout actions = Ui.row(this);
        LinearLayout.LayoutParams ap = Ui.lpW();
        ap.topMargin = Ui.dp(this, 18);
        TextView cancel = Ui.softButton(this, "إلغاء");
        LinearLayout.LayoutParams c1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1.weight = 1; c1.setMarginEnd(Ui.dp(this, 10));
        actions.addView(cancel, c1);
        TextView ok = Ui.button(this, "زيد", true);
        LinearLayout.LayoutParams c2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(ok, c2);
        body.addView(actions, ap);
        final AlertDialog d = Ui.sheet(this, Ui.scroll(this, body));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                long g = Ui.parseLong(grams);
                if (g <= 0) { Ui.toast(MainActivity.this, "اكتب الوزن"); return; }
                if (currentGrams == null) addToCart(p, g);
                else setCartQty(p, g);
                d.dismiss();
                if (returnHomeAfterWeight) {
                    returnHomeAfterWeight = false;
                    closeQuick();
                }
            }
        });
    }

    // ================= checkout =================
    private void showCreditPicker() {
        final long total = cartTotal();
        LinearLayout body = Ui.sheetBody(this, "على الدين — " + Money.fmt(total), null);
        LinearLayout list = Ui.col(this);
        body.addView(list, Ui.lpW());
        final AlertDialog[] dHolder = new AlertDialog[1];
        for (final Db.Customer c : db.customers()) {
            LinearLayout rowL = Ui.row(this);
            rowL.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE, 1, 16, this));
            rowL.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
            rowL.setMinimumHeight(Ui.dp(this, 64));
            rowL.addView(avatar(c.name, 46));
            LinearLayout info = Ui.col(this);
            LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            ilp.weight = 1; ilp.setMarginStart(Ui.dp(this, 12));
            info.addView(Ui.text(this, c.name, 16, Ui.semi(), Ui.INK));
            info.addView(Ui.text(this, c.balance > 0 ? Money.fmt(c.balance) : "0 دج",
                    13, Ui.reg(), Ui.MUTED));
            rowL.addView(info, ilp);
            if (Money.exceedsLimit(c.balance, total, c.debtLimit)) {
                rowL.addView(Ui.badge(this, "يفوت الحد", true));
            }
            rowL.setClickable(true);
            Ui.pressable(rowL);
            rowL.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (Money.exceedsLimit(c.balance, total, c.debtLimit)) {
                        confirmDialog("يفوت حد الدين",
                                Money.fmt(c.balance) + " / " + Money.fmt(c.debtLimit)
                                        + " — +" + Money.fmt(total) + "؟",
                                "سجّل", new Runnable() {
                                    @Override public void run() {
                                        dHolder[0].dismiss();
                                        completeSale("debt", c.id, c.name, null);
                                    }
                                });
                    } else {
                        dHolder[0].dismiss();
                        completeSale("debt", c.id, c.name, null);
                    }
                }
            });
            LinearLayout.LayoutParams rp = Ui.lpW();
            rp.bottomMargin = Ui.dp(this, 10);
            list.addView(rowL, rp);
        }
        // new customer inline
        body.addView(Ui.spacer(this, 6));
        final EditText newName = Ui.input(this, "اسم زبون جديد", false, false);
        body.addView(Ui.field(this, "زبون جديد", newName));
        TextView addBtn = Ui.button(this, "زيد وسجّل", false);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String name = newName.getText().toString().trim();
                if (name.isEmpty()) { Ui.toast(MainActivity.this, "اكتب اسم الزبون"); return; }
                long id = db.addCustomer(name, "", 0);
                dHolder[0].dismiss();
                completeSale("debt", id, name, null);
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
        dHolder[0] = Ui.sheetWithKeyboard(this, Ui.scroll(this, body), newName);
    }

    void completeSale(String type, long customerId, String customerName, String extra) {
        List<Db.CartLine> lines = cartLines();
        if (lines.isEmpty()) return;
        long saleId = db.recordSale(lines, type, customerId);
        cart.clear();
        cartProducts.clear();
        undoStack.clear();
        lastAddedId = -1;
        refreshAll();
        if (saleId > 0) Receipt.show(this, saleId);
    }

    LinearLayout avatar(String name, int sizeDp) {
        LinearLayout a = Ui.col(this);
        a.setGravity(Gravity.CENTER);
        a.setBackground(Ui.bgStroke(Ui.WASH, Ui.LINE, 1, 99, this));
        a.setLayoutParams(Ui.lp(Ui.dp(this, sizeDp), Ui.dp(this, sizeDp)));
        a.setClipToOutline(true);
        String letter = name == null || name.trim().isEmpty()
                ? "؟" : name.trim().substring(0, 1);
        TextView t = Ui.text(this, letter, Math.min(sizeDp * 0.40f, 24), Ui.bold(), Ui.INK);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, 1f);
        t.setMaxLines(1);
        t.setPadding(0, 0, 0, 0);
        a.addView(t, Ui.lp(Ui.dp(this, sizeDp), Ui.dp(this, sizeDp)));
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

    // ================= embedded catalog (Open Food Facts, ODbL) =================
    private void preloadCatalog() {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                ensureCatalog();
                if (db.backfillPhotos() > 0) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() { refreshAll(); }
                    });
                }
            }
        }, "catalog-load");
        t.setDaemon(true);
        t.start();
    }

    /** Sync-load the embedded catalog if the preload has not finished yet. */
    synchronized void ensureCatalog() {
        if (Catalog.isLoaded()) return;
        try {
            java.io.InputStream in = getAssets().open("catalog-off.json.gz");
            Catalog.loadGzip(in);
            in.close();
        } catch (Exception e) {
            // Catalog asset unreadable: scanning still works, manual entry.
        }
    }

    // ================= scanning =================
    void launchScanner(final boolean single) {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            pendingAfterScan = new Runnable() {
                @Override public void run() { launchScanner(single); }
            };
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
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

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == REQ_CAMERA) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                if (pendingAfterScan != null) pendingAfterScan.run();
            } else {
                Ui.toast(this, "إذن الكاميرا لازم");
            }
            pendingAfterScan = null;
        }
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
            refreshQuickGrid();
            productsUi.refresh();
        }
    }

}
