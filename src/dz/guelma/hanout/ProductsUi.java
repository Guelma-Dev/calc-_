package dz.guelma.hanout;

import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** المنتجات: search, category filter, margin/stock, add/edit/delete. */
public class ProductsUi {
    private final MainActivity a;
    private LinearLayout listBox, chipsBox;
    private EditText search;
    private TextView countLbl;
    private String category = "";

    ProductsUi(MainActivity a) { this.a = a; }

    View build() {
        LinearLayout page = Ui.col(a);
        page.setPadding(Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 28));

        LinearLayout addRow = Ui.row(a);
        TextView addBtn = Ui.button(a, "+  منتج جديد", true);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showProductForm(null, true); }
        });
        LinearLayout.LayoutParams abp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        abp.weight = 1; abp.setMarginEnd(Ui.dp(a, 10));
        addRow.addView(addBtn, abp);
        TextView catBtn = Ui.softButton(a, "الكتالوج");
        catBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showCatalogSheet(); }
        });
        LinearLayout.LayoutParams cbp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbp.weight = 1;
        addRow.addView(catBtn, cbp);
        page.addView(addRow, Ui.lpW());

        LinearLayout secRow = Ui.row(a);
        LinearLayout.LayoutParams srp = Ui.lpW();
        srp.topMargin = Ui.dp(a, 22); srp.bottomMargin = Ui.dp(a, 10);
        secRow.addView(Ui.text(a, "كل المنتجات", 16, Ui.bold(), Ui.INK));
        countLbl = Ui.text(a, "", 13, Ui.reg(), Ui.MUTED);
        secRow.addView(countLbl);
        page.addView(secRow, srp);

        LinearLayout searchBox = Ui.row(a);
        searchBox.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE_STRONG, 1.5f, 14, a));
        searchBox.setPadding(Ui.dp(a, 14), 0, Ui.dp(a, 6), 0);
        searchBox.addView(Ui.icon(a, R.drawable.ic_search, Ui.MUTED, 21));
        search = new EditText(a);
        search.setHint("ابحث في المنتجات…");
        search.setHintTextColor(0xFFA8A8A4);
        search.setTextColor(Ui.INK);
        search.setTextSize(16);
        search.setTypeface(Ui.med());
        search.setSingleLine(true);
        search.setBackgroundColor(0x00000000);
        search.setMinHeight(Ui.dp(a, 52));
        search.setPadding(Ui.dp(a, 10), Ui.dp(a, 10), Ui.dp(a, 10), Ui.dp(a, 10));
        LinearLayout.LayoutParams slp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.weight = 1;
        searchBox.addView(search, slp);
        page.addView(searchBox, Ui.lpW());
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int x, int y, int z) {}
            @Override public void onTextChanged(CharSequence s, int x, int y, int z) { refreshList(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        HorizontalScrollView chipsScroll = new HorizontalScrollView(a);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        chipsBox = Ui.row(a);
        chipsBox.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 4));
        chipsScroll.addView(chipsBox);
        page.addView(chipsScroll, Ui.lpW());

        listBox = Ui.col(a);
        LinearLayout.LayoutParams lbp = Ui.lpW();
        lbp.topMargin = Ui.dp(a, 10);
        page.addView(listBox, lbp);

        ScrollView scroll = Ui.scroll(a, page);
        scroll.setBackgroundColor(Ui.PAPER);
        return scroll;
    }

    void refresh() {
        if (listBox == null) return;
        refreshChips();
        refreshList();
    }

    private void refreshChips() {
        chipsBox.removeAllViews();
        List<String> cats = new ArrayList<String>();
        cats.add("");
        cats.addAll(a.db.categories());
        for (final String cat : cats) {
            TextView chip = Ui.chip(a, cat.isEmpty() ? "الكل" : cat, cat.equals(category));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    category = cat;
                    refreshChips();
                    refreshList();
                }
            });
            chipsBox.addView(chip);
        }
    }

    private void refreshList() {
        listBox.removeAllViews();
        String q = search == null ? "" : search.getText().toString();
        List<Db.Product> list = a.db.products(q, category);
        countLbl.setText("  " + a.db.productCount() + " منتج");
        if (list.isEmpty()) {
            listBox.addView(Ui.emptyState(a, "ما كاش منتجات", ""));
            return;
        }
        for (final Db.Product p : list) {
            LinearLayout rowL = Ui.row(a);
            boolean low = Money.isLowStock(p.stock, p.weightBased);
            rowL.setBackground(Ui.bgStroke(Ui.PAPER, low ? Ui.DANGER : Ui.LINE, low ? 1.2f : 1, 18, a));
            rowL.setPadding(Ui.dp(a, 14), Ui.dp(a, 12), Ui.dp(a, 14), Ui.dp(a, 12));
            View thumb = ImageLoader.thumb(a, p.photo, p.name, 52);
            LinearLayout.LayoutParams thp = Ui.lp(Ui.dp(a, 52), Ui.dp(a, 52));
            thp.setMarginEnd(Ui.dp(a, 12));
            rowL.addView(thumb, thp);
            LinearLayout info = Ui.col(a);
            LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            ilp.weight = 1;
            TextView name = Ui.text(a, p.name, 16, Ui.semi(), Ui.INK);
            name.setMaxLines(1);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.addView(name);
            String stockTxt = p.weightBased
                    ? "المخزون " + Money.weightLabel(Math.max(0, p.stock))
                    : "المخزون " + Math.max(0, p.stock);
            String meta = (p.category.isEmpty() ? "" : p.category + " · ")
                    + (p.cost > 0
                        ? "شراء " + Money.fmt(p.cost)
                          + " · هامش " + Money.marginPct(p.price, p.cost) + "%"
                        : "سعر الشراء غير معروف")
                    + " · " + stockTxt;
            TextView metaLbl = Ui.text(a, meta, 13, Ui.reg(), low ? Ui.DANGER : Ui.MUTED);
            metaLbl.setMaxLines(2);
            info.addView(metaLbl);
            if (!p.barcode.isEmpty()) {
                info.addView(Ui.text(a, p.barcode, 12, Ui.reg(), Ui.MUTED));
            } else {
                LinearLayout badgeRow = Ui.row(a);
                LinearLayout.LayoutParams brp = Ui.lpW();
                brp.topMargin = Ui.dp(a, 4);
                badgeRow.addView(Ui.badge(a, "بلا باركود", false));
                info.addView(badgeRow, brp);
            }
            rowL.addView(info, ilp);
            LinearLayout priceBox = Ui.col(a);
            priceBox.setGravity(Gravity.END);
            priceBox.addView(Ui.text(a, Money.fmt(p.price) + (p.weightBased ? "/كغ" : ""),
                    16, Ui.bold(), Ui.INK));
            if (low) {
                priceBox.addView(Ui.text(a, p.stock <= 0 ? "خلص" : "قريب يخلص",
                        12, Ui.semi(), Ui.DANGER));
            }
            rowL.addView(priceBox);
            rowL.setClickable(true);
            Ui.pressable(rowL);
            rowL.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showProductForm(p, false); }
            });
            LinearLayout.LayoutParams rp = Ui.lpW();
            rp.bottomMargin = Ui.dp(a, 10);
            listBox.addView(rowL, rp);
        }
    }

    /** prefill: values to show (may be a catalog entry as a Product with id=0);
     *  isNew: true = insert on save, false = edit prefill in place. */
    void showProductForm(final Db.Product prefill, final boolean isNew) {
        final Db.Product existing = prefill;
        LinearLayout body = Ui.sheetBody(a, isNew ? "منتج جديد" : "المنتج", null);
        if (existing != null && existing.photo != null && !existing.photo.isEmpty()) {
            View thumb = ImageLoader.thumb(a, existing.photo, existing.name, 84);
            LinearLayout.LayoutParams tp = Ui.lp(Ui.dp(a, 84), Ui.dp(a, 84));
            tp.gravity = Gravity.CENTER_HORIZONTAL;
            tp.bottomMargin = Ui.dp(a, 12);
            body.addView(thumb, tp);
        }
        final String[] photoHolder = {existing != null && existing.photo != null
                ? existing.photo : ""};
        final EditText name = Ui.input(a, "الاسم", false, false);
        if (existing != null) name.setText(existing.name);
        body.addView(Ui.field(a, "اسم المنتج", name));

        LinearLayout row1 = Ui.row(a);
        final EditText price = Ui.input(a, "0", true, false);
        if (existing != null && existing.price > 0) price.setText(String.valueOf(existing.price));
        LinearLayout f1 = Ui.field(a, "سعر البيع (دج)", price);
        LinearLayout.LayoutParams f1p = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        f1p.weight = 1; f1p.setMarginEnd(Ui.dp(a, 10));
        row1.addView(f1, f1p);
        final EditText cost = Ui.input(a, "0", true, false);
        if (existing != null && existing.cost > 0) cost.setText(String.valueOf(existing.cost));
        LinearLayout f2 = Ui.field(a, "سعر الشراء (دج)", cost);
        LinearLayout.LayoutParams f2p = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        f2p.weight = 1;
        row1.addView(f2, f2p);
        body.addView(row1, Ui.lpW());

        LinearLayout row2 = Ui.row(a);
        final EditText stock = Ui.input(a, "0", true, false);
        if (existing != null && existing.stock > 0) stock.setText(String.valueOf(existing.stock));
        final LinearLayout f3 = Ui.field(a, "المخزون (حبة)", stock);
        LinearLayout.LayoutParams f3p = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        f3p.weight = 1; f3p.setMarginEnd(Ui.dp(a, 10));
        row2.addView(f3, f3p);
        final EditText cat = Ui.input(a, "الفئة", false, false);
        if (existing != null) cat.setText(existing.category);
        LinearLayout f4 = Ui.field(a, "الفئة", cat);
        LinearLayout.LayoutParams f4p = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        f4p.weight = 1;
        row2.addView(f4, f4p);
        body.addView(row2, Ui.lpW());

        // weight toggle
        LinearLayout toggleRow = Ui.row(a);
        toggleRow.setBackground(Ui.bg(Ui.WASH, 14, a));
        toggleRow.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10));
        LinearLayout toggleInfo = Ui.col(a);
        LinearLayout.LayoutParams tip = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tip.weight = 1;
        toggleInfo.addView(Ui.text(a, "بالوزن", 15, Ui.semi(), Ui.INK));
        toggleRow.addView(toggleInfo, tip);
        final Switch weightSwitch = new Switch(a);
        weightSwitch.setChecked(existing != null && existing.weightBased);
        toggleRow.addView(weightSwitch);
        LinearLayout.LayoutParams trp = Ui.lpW();
        trp.bottomMargin = Ui.dp(a, 12);
        body.addView(toggleRow, trp);

        // barcode + scan
        LinearLayout barcodeRow = Ui.row(a);
        barcodeRow.setGravity(Gravity.BOTTOM);
        final EditText barcode = Ui.input(a, "613…", true, false);
        if (existing != null) barcode.setText(existing.barcode);
        LinearLayout bf = Ui.field(a, "الباركود", barcode);
        LinearLayout.LayoutParams bfp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        bfp.weight = 1; bfp.setMarginEnd(Ui.dp(a, 10));
        barcodeRow.addView(bf, bfp);
        LinearLayout scanBtn = Ui.col(a);
        scanBtn.setGravity(Gravity.CENTER);
        scanBtn.setBackground(Ui.bg(Ui.INK, 14, a));
        LinearLayout.LayoutParams sbp = Ui.lp(Ui.dp(a, 54), Ui.dp(a, 54));
        sbp.bottomMargin = Ui.dp(a, 12);
        scanBtn.setLayoutParams(sbp);
        scanBtn.addView(Ui.icon(a, R.drawable.ic_barcode, Ui.PAPER, 26));
        scanBtn.setClickable(true);
        Ui.pressable(scanBtn);
        final TextView srcLine = Ui.text(a, "", 12.5f, Ui.semi(), Ui.DANGER);
        final Runnable barcodeWarn = new Runnable() {
            @Override public void run() {
                srcLine.setText(barcode.getText().toString().trim().isEmpty()
                        ? "بلا باركود — ما يتعرفش بالمسح" : "");
            }
        };
        barcode.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int x, int y, int z) {}
            @Override public void onTextChanged(CharSequence s, int x, int y, int z) { barcodeWarn.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        barcodeWarn.run();
        scanBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.scanIntoField(barcode, new Runnable() {
                    @Override public void run() {
                        a.ensureCatalog();
                        Catalog.Entry e = Catalog.lookup(barcode.getText().toString());
                        if (e != null) {
                            if (name.getText().toString().trim().isEmpty()) name.setText(e.name);
                            if (cat.getText().toString().trim().isEmpty()
                                    && !e.category.isEmpty()) cat.setText(e.category);
                            photoHolder[0] = e.photo;
                            barcodeWarn.run();
                        }
                    }
                });
            }
        });
        barcodeRow.addView(scanBtn);
        body.addView(barcodeRow, Ui.lpW());
        LinearLayout.LayoutParams slp2 = Ui.lpW();
        slp2.bottomMargin = Ui.dp(a, 12);
        body.addView(srcLine, slp2);

        LinearLayout actions = Ui.row(a);
        TextView cancel = Ui.softButton(a, "إلغاء");
        LinearLayout.LayoutParams c1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1.weight = 1; c1.setMarginEnd(Ui.dp(a, 10));
        actions.addView(cancel, c1);
        TextView save = Ui.button(a, isNew ? "زيد المنتج" : "احفظ", true);
        LinearLayout.LayoutParams c2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(save, c2);
        body.addView(actions, Ui.lpW());

        if (!isNew) {
            TextView del = Ui.text(a, "احذف", 15, Ui.semi(), Ui.DANGER);
            del.setGravity(Gravity.CENTER);
            del.setPadding(0, Ui.dp(a, 16), 0, Ui.dp(a, 4));
            del.setClickable(true);
            body.addView(del, Ui.lpW());
            del.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    a.confirmDialog("تحذف " + existing.name + "؟", null, "احذف", new Runnable() {
                                @Override public void run() {
                                    a.db.deleteProduct(existing.id);
                                    a.cart.remove(existing.id);
                                    a.cartProducts.remove(existing.id);
                                    refresh();
                                    a.refreshPos();
                                    Ui.toast(a, "تحذف");
                                }
                            });
                }
            });
        }

        final AlertDialog d = Ui.sheet(a, Ui.scroll(a, body));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String n = name.getText().toString().trim();
                long pr = Ui.parseLong(price);
                if (n.isEmpty() || pr <= 0) {
                    Ui.toast(a, "الاسم والسعر لازمين");
                    return;
                }
                Db.Product p = isNew ? new Db.Product() : existing;
                p.photo = photoHolder[0];
                p.name = n;
                p.price = pr;
                p.cost = Ui.parseLong(cost);
                p.stock = Ui.parseLong(stock);
                p.category = cat.getText().toString().trim();
                p.barcode = Barcodes.canonical(barcode.getText().toString());
                p.weightBased = weightSwitch.isChecked();
                long id = a.db.saveProduct(p);
                if (id <= 0) {
                    Ui.toast(a, p.barcode.isEmpty() ? "ما تسجّلش — عاود"
                            : "الباركود مسجل لمنتج آخر");
                    return;
                }
                if (!p.barcode.isEmpty() && a.db.byBarcode(p.barcode) == null) {
                    Ui.toast(a, "ما تسجّلش — عاود");
                    return;
                }
                d.dismiss();
                refresh();
                a.refreshPos();
                Ui.toast(a, "تسجّل");
            }
        });
    }

    // ---------- embedded catalog search ----------
    void showCatalogSheet() {
        LinearLayout body = Ui.sheetBody(a, "الكتالوج", null);
        final EditText q = Ui.input(a, "الاسم / العلامة / الباركود", false, false);
        body.addView(Ui.field(a, "البحث", q));
        final LinearLayout results = Ui.col(a);
        body.addView(results, Ui.lpW());
        TextView src = Ui.text(a, "Open Food Facts (ODbL)", 12, Ui.reg(), Ui.MUTED);
        LinearLayout.LayoutParams sp = Ui.lpW();
        sp.topMargin = Ui.dp(a, 6);
        body.addView(src, sp);
        final AlertDialog d = Ui.sheet(a, Ui.scroll(a, body));

        final Runnable render = new Runnable() {
            @Override public void run() {
                results.removeAllViews();
                String query = q.getText().toString().trim();
                if (!Catalog.isLoaded()) {
                    results.addView(Ui.emptyState(a, "…", ""));
                    return;
                }
                if (query.length() < 2) {
                    results.addView(Ui.emptyState(a, Catalog.size() + " منتج", ""));
                    return;
                }
                java.util.List<Catalog.Entry> hits = Catalog.search(query, 50);
                if (hits.isEmpty()) {
                    results.addView(Ui.emptyState(a, "ما كاش نتيجة", ""));
                    return;
                }
                for (final Catalog.Entry e : hits) {
                    final boolean exists = a.db.byBarcode(e.barcode) != null;
                    LinearLayout rowL = Ui.row(a);
                    rowL.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE, 1, 16, a));
                    rowL.setPadding(Ui.dp(a, 14), Ui.dp(a, 11), Ui.dp(a, 14), Ui.dp(a, 11));
                    View thumb = ImageLoader.thumb(a, e.photo, e.name, 52);
                    LinearLayout.LayoutParams thp = Ui.lp(Ui.dp(a, 52), Ui.dp(a, 52));
                    thp.setMarginEnd(Ui.dp(a, 12));
                    rowL.addView(thumb, thp);
                    LinearLayout info = Ui.col(a);
                    LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                    ilp.weight = 1; ilp.setMarginEnd(Ui.dp(a, 10));
                    TextView n = Ui.text(a, e.name, 15.5f, Ui.semi(),
                            exists ? Ui.MUTED : Ui.INK);
                    n.setMaxLines(2);
                    info.addView(n);
                    String meta = e.metaLine();
                    info.addView(Ui.text(a, (meta.isEmpty() ? "" : meta + " · ") + e.barcode,
                            12.5f, Ui.reg(), Ui.MUTED));
                    rowL.addView(info, ilp);
                    if (exists) rowL.addView(Ui.badge(a, "موجود", false));
                    else {
                        rowL.setClickable(true);
                        Ui.pressable(rowL);
                        rowL.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                d.dismiss();
                                Db.Product p = new Db.Product();
                                p.id = 0;
                                p.name = e.name;
                                p.barcode = e.barcode;
                                p.category = e.category;
                                p.stock = 24;
                                p.price = 0; p.cost = 0;
                                p.photo = e.photo;
                                showProductForm(p, true);
                            }
                        });
                    }
                    LinearLayout.LayoutParams rp = Ui.lpW();
                    rp.bottomMargin = Ui.dp(a, 8);
                    results.addView(rowL, rp);
                }
            }
        };
        q.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int x, int y, int z) {}
            @Override public void onTextChanged(CharSequence s, int x, int y, int z) { render.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        render.run();
        if (!Catalog.isLoaded()) {
            Thread t = new Thread(new Runnable() {
                @Override public void run() {
                    a.ensureCatalog();
                    a.runOnUiThread(render);
                }
            }, "catalog-sheet-load");
            t.setDaemon(true);
            t.start();
        }
        q.requestFocus();
    }
}
