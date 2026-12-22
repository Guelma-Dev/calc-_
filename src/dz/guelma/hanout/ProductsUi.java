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
        search.setHintTextColor(Ui.MUTED);
        search.setTextColor(Ui.INK);
        search.setTextSize(16);
        search.setTypeface(Ui.med());
        search.setSingleLine(true);
        search.setBackgroundColor(0x00000000);
        search.setMinHeight(Ui.dp(a, 52));
        search.setContentDescription("ابحث في المنتجات");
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
            listBox.addView(Ui.emptyState(a, "ما كاش منتجات", "",
                    "+  منتج جديد", new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            showProductForm(null, true);
                        }
                    }));
            return;
        }
        for (final Db.Product p : list) {
            LinearLayout rowL = Ui.row(a);
            boolean low = Money.isLowStock(p.stock, p.weightBased, p.stockTracked);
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
            String stockTxt = !p.stockTracked ? "غير متتبَّع"
                    : p.weightBased
                    ? "المخزون " + Money.weightLabel(p.stock)
                    : "المخزون " + p.stock;
            String meta = (p.category.isEmpty() ? "" : p.category + " · ")
                    + (p.cost > 0
                        ? "شراء " + (p.weightBased ? Money.fmtPerKg(p.cost)
                                                   : Money.fmt(p.cost))
                          + " · هامش " + Money.iso(Money.marginPct(p.price, p.cost) + "%")
                        : "الشراء غير معروف")
                    + " · " + stockTxt;
            TextView metaLbl = Ui.text(a, meta, 13, Ui.reg(), low ? Ui.DANGER : Ui.MUTED);
            metaLbl.setMaxLines(1); // description never breaks mid-number
            metaLbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.addView(metaLbl);
            int exState = Money.expiryState(p.expiryTs,
                    System.currentTimeMillis());
            if (exState != 0) {
                info.addView(Ui.text(a, (exState < 0
                        ? "انتهت الصلاحية " : "تنتهي ")
                        + Ui.arabicDate("d MMMM yyyy",
                                new java.util.Date(p.expiryTs)),
                        12.5f, Ui.semi(), Ui.DANGER));
            }
            if (!p.barcode.isEmpty()) {
                TextView bc = Ui.text(a, p.barcode, 12, Ui.reg(), Ui.MUTED);
                Ui.ltr(bc);
                info.addView(bc);
            } else {
                // lighter than a badge: absence, not an alert
                info.addView(Ui.text(a, "بلا باركود", 12, Ui.reg(), Ui.MUTED));
            }
            rowL.addView(info, ilp);
            LinearLayout priceBox = Ui.col(a);
            priceBox.setGravity(Gravity.END);
            priceBox.addView(Ui.text(a, p.weightBased ? Money.fmtPerKg(p.price)
                    : Money.fmt(p.price), 16, Ui.bold(), Ui.INK));
            if (low) {
                priceBox.addView(Ui.text(a, p.stock <= 0 ? "خلص" : "قريب يخلص",
                        12, Ui.semi(), Ui.DANGER));
            }
            TextView restockBtn = Ui.text(a, "زيد مخزون", 13, Ui.semi(), Ui.INK);
            restockBtn.setGravity(Gravity.CENTER);
            restockBtn.setMinHeight(Ui.dp(a, 48));
            restockBtn.setPadding(Ui.dp(a, 12), Ui.dp(a, 8),
                    Ui.dp(a, 12), Ui.dp(a, 8));
            restockBtn.setBackground(Ui.bg(Ui.WASH, 99, a));
            restockBtn.setClickable(true);
            Ui.label(restockBtn, "زيد مخزون " + p.name);
            Ui.pressable(restockBtn);
            restockBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    showRestock(p, null);
                }
            });
            LinearLayout.LayoutParams rbp = Ui.lpW();
            rbp.topMargin = Ui.dp(a, 6);
            priceBox.addView(restockBtn, rbp);
            rowL.addView(priceBox);
            rowL.setClickable(true);
            Ui.label(rowL, p.name + " — "
                    + (p.weightBased ? Money.fmtPerKg(p.price)
                            : Money.fmt(p.price)));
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
     *  isNew: true = insert on save, false = edit prefill in place.
     *  Weight form is unit-explicit: price/cost are DZD/kg and stock is
     *  typed in kg (10 = 10 kg = 10000 g, shown live) — the x1000 trap
     *  cannot happen. Empty stock = untracked; empty cost = unknown. */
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

        // weight toggle FIRST: units are chosen before numbers are typed
        LinearLayout toggleRow = Ui.row(a);
        toggleRow.setBackground(Ui.bg(Ui.WASH, 14, a));
        toggleRow.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10));
        LinearLayout toggleInfo = Ui.col(a);
        LinearLayout.LayoutParams tip = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tip.weight = 1;
        toggleInfo.addView(Ui.text(a, "بالوزن", 15, Ui.semi(), Ui.INK));
        toggleRow.addView(toggleInfo, tip);
        final Switch weightSwitch = new Switch(a);
        weightSwitch.setContentDescription("بالوزن");
        weightSwitch.setChecked(existing != null && existing.weightBased);
        toggleRow.addView(weightSwitch);
        LinearLayout.LayoutParams trp = Ui.lpW();
        trp.bottomMargin = Ui.dp(a, 12);
        body.addView(toggleRow, trp);

        LinearLayout row1 = Ui.row(a);
        final EditText price = Ui.input(a, "0", true, false);
        if (existing != null && existing.price > 0) price.setText(String.valueOf(existing.price));
        final LinearLayout f1 = Ui.field(a, "سعر البيع (دج)", price);
        LinearLayout.LayoutParams f1p = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        f1p.weight = 1; f1p.setMarginEnd(Ui.dp(a, 10));
        row1.addView(f1, f1p);
        final EditText cost = Ui.input(a, "غير معروف", true, false);
        if (existing != null && existing.cost > 0) cost.setText(String.valueOf(existing.cost));
        final LinearLayout f2 = Ui.field(a, "سعر الشراء (دج)", cost);
        LinearLayout.LayoutParams f2p = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        f2p.weight = 1;
        row1.addView(f2, f2p);
        body.addView(row1, Ui.lpW());

        LinearLayout row2 = Ui.row(a);
        final EditText stock = Ui.input(a, "غير متتبَّع", true, true);
        stock.setInputType(stock.getInputType()
                | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        if (existing != null && existing.stockTracked) {
            stock.setText(existing.weightBased
                    ? Money.gramsToKgText(existing.stock)
                    : String.valueOf(existing.stock));
        }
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
        final TextView stockPreview = Ui.text(a, "", 13, Ui.semi(), Ui.MUTED);
        LinearLayout.LayoutParams spp = Ui.lpW();
        spp.bottomMargin = Ui.dp(a, 12);
        body.addView(stockPreview, spp);

        final Runnable relabel = new Runnable() {
            @Override public void run() {
                boolean w = weightSwitch.isChecked();
                ((TextView) f1.getChildAt(0)).setText(
                        w ? "سعر البيع (دج/كغ)" : "سعر البيع (دج)");
                ((TextView) f2.getChildAt(0)).setText(
                        w ? "سعر الشراء (دج/كغ)" : "سعر الشراء (دج)");
                ((TextView) f3.getChildAt(0)).setText(
                        w ? "المخزون (كغ)" : "المخزون (حبة)");
                String t = stock.getText().toString().trim();
                if (!w || t.isEmpty()) {
                    stockPreview.setText("");
                } else {
                    Long g = Money.kgTextToGrams(t);
                    stockPreview.setText(g == null ? "المخزون بالكيلو — مثال 10 ولا 1.5"
                            : "= " + Money.num(g) + "غ");
                }
            }
        };
        stock.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int x, int y, int z) {}
            @Override public void onTextChanged(CharSequence s, int x, int y, int z) { relabel.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        weightSwitch.setOnCheckedChangeListener(
                new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(
                    android.widget.CompoundButton b, boolean w) {
                // Convert the typed stock between units, preserving the
                // stored amount: 24 (حبة field) -> 0.024 كغ, 10 كغ ->
                // 10000. Toggling alone never multiplies stock by 1000.
                String t = stock.getText().toString().trim();
                if (!t.isEmpty()) {
                    if (w) {
                        try {
                            long pieces = Long.parseLong(
                                    Barcodes.foldDigits(t).replace(" ", ""));
                            stock.setText(Money.gramsToKgText(pieces));
                        } catch (Exception ignored) { stock.setText(""); }
                    } else {
                        Long g = Money.kgTextToGrams(t);
                        stock.setText(g == null ? "" : String.valueOf(g));
                    }
                }
                relabel.run();
            }
        });
        relabel.run();

        // expiry date (optional): dd/MM/yyyy, empty = none
        final EditText expiry = Ui.input(a, "31/12/2026", false, false);
        expiry.setInputType(android.text.InputType.TYPE_CLASS_DATETIME
                | android.text.InputType.TYPE_DATETIME_VARIATION_DATE);
        if (existing != null && existing.expiryTs > 0) {
            expiry.setText(new java.text.SimpleDateFormat("dd/MM/yyyy",
                    java.util.Locale.US).format(
                            new java.util.Date(existing.expiryTs)));
        }
        body.addView(Ui.field(a, "تاريخ الصلاحية", expiry));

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
        Ui.label(scanBtn, "امسح الباركود");
        Ui.pressable(scanBtn);
        final TextView srcLine = Ui.text(a, "", 12.5f, Ui.semi(), Ui.DANGER);
        final boolean[] barcodeTouched = {false};
        final Runnable barcodeWarn = new Runnable() {
            @Override public void run() {
                String code = barcode.getText().toString().trim();
                if (code.isEmpty()) {
                    // No warning before any action: a fresh form is not
                    // an error. Warn only once the owner touched it.
                    srcLine.setText(barcodeTouched[0]
                            ? "بلا باركود — ما يتعرفش بالمسح" : "");
                    return;
                }
                Db.Product owner = a.db.byBarcode(code);
                long selfId = existing == null ? 0 : existing.id;
                srcLine.setText(owner != null && owner.id != selfId
                        ? "الباركود مسجل لـ " + owner.name : "");
            }
        };
        barcode.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int x, int y, int z) {}
            @Override public void onTextChanged(CharSequence s, int x, int y, int z) {
                barcodeTouched[0] = true;
                barcodeWarn.run();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        barcodeWarn.run();
        scanBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.scanIntoField(barcode, new Runnable() {
                    @Override public void run() {
                        barcodeWarn.run();
                        a.ensureCatalogAsync(new Runnable() {
                            @Override public void run() {
                                Catalog.Entry e = Catalog.lookup(
                                        barcode.getText().toString());
                                if (e != null) {
                                    if (name.getText().toString().trim()
                                            .isEmpty()) name.setText(e.name);
                                    if (cat.getText().toString().trim()
                                            .isEmpty()
                                            && !e.category.isEmpty())
                                        cat.setText(e.category);
                                    photoHolder[0] = e.photo;
                                }
                            }
                        });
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
            LinearLayout stockActions = Ui.row(a);
            LinearLayout.LayoutParams sap = Ui.lpW();
            sap.topMargin = Ui.dp(a, 10);
            TextView restockBtn = Ui.softButton(a, "زيد مخزون");
            LinearLayout.LayoutParams rb1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            rb1.weight = 1; rb1.setMarginEnd(Ui.dp(a, 10));
            restockBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    showRestock(existing, null);
                }
            });
            stockActions.addView(restockBtn, rb1);
            TextView movesBtn = Ui.softButton(a, "حركات المخزون");
            LinearLayout.LayoutParams rb2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            rb2.weight = 1;
            movesBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    showMovements(existing);
                }
            });
            stockActions.addView(movesBtn, rb2);
            body.addView(stockActions, sap);
            TextView del = Ui.text(a, "احذف", 15, Ui.semi(), Ui.DANGER);
            del.setGravity(Gravity.CENTER);
            del.setMinHeight(Ui.dp(a, 48));
            del.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 4));
            del.setClickable(true);
            body.addView(del, Ui.lpW());
            del.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    a.confirmDialog("تحذف " + Money.iso(existing.name) + "؟", null, "احذف", new Runnable() {
                                @Override public void run() {
                                    a.db.deleteProduct(existing.id);
                                    a.cart.remove(existing.id);
                                    a.cartProducts.remove(existing.id);
                                    a.persistCart();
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
                final String n = name.getText().toString().trim();
                final long pr = Ui.parseLong(price);
                if (n.isEmpty() || pr <= 0) {
                    Ui.toast(a, "الاسم والسعر لازمين");
                    return;
                }
                if (!Money.validPrice(pr)
                        || !Money.validCost(Ui.parseLong(cost))) {
                    Ui.toast(a, "السعر كبير بزاف — تأكد");
                    return;
                }
                boolean w = weightSwitch.isChecked();
                String stockText = stock.getText().toString().trim();
                boolean tracked = !stockText.isEmpty();
                long stockVal = 0;
                if (tracked && w) {
                    Long g = Money.kgTextToGrams(stockText);
                    if (g == null) {
                        Ui.toast(a, "المخزون بالكيلو — مثال 10 ولا 1.5");
                        return;
                    }
                    stockVal = g;
                } else if (tracked) {
                    try {
                        stockVal = Long.parseLong(
                                Barcodes.foldDigits(stockText).replace(" ", ""));
                    } catch (Exception e) {
                        Ui.toast(a, "المخزون بالحبة — رقم صحيح");
                        return;
                    }
                }
                String code = barcode.getText().toString().trim();
                if (!code.isEmpty() && Barcodes.isGtinShaped(code)
                        && !Barcodes.isValidGtin(code)) {
                    Ui.toast(a, "الباركود غلط — تأكد من الأرقام");
                    return;
                }
                if (tracked && !Money.validStock(stockVal, w)) {
                    Ui.toast(a, "المخزون كبير بزاف — تأكد");
                    return;
                }
                final long expiryFinal = parseExpiry(expiry.getText().toString());
                if (expiryFinal < 0) {
                    Ui.toast(a, "تاريخ الصلاحية — مثال 31/12/2026");
                    return;
                }
                final long stockFinal = stockVal;
                final boolean trackedFinal = tracked;
                final boolean wFinal = w;
                // Duplicate barcode: never silently overwrite the owner.
                Db.Product owner = code.isEmpty() ? null : a.db.byBarcode(code);
                long selfId = existing == null ? 0 : existing.id;
                if (owner != null && owner.id != selfId && !isNew) {
                    Ui.toast(a, "الباركود مسجل لـ " + owner.name);
                    return;
                }
                if (owner != null && owner.id != selfId && isNew) {
                    a.confirmDialog("الباركود مسجل",
                            "مسجل لـ " + Money.iso(owner.name)
                                    + " — الحفظ يبدّل بياناتو. تكمل؟",
                            "بدّل", new Runnable() {
                                @Override public void run() {
                                    doSaveProduct(existing, isNew, n, pr,
                                            cost, stockFinal, trackedFinal,
                                            cat, barcode, wFinal,
                                            photoHolder, expiryFinal, d);
                                }
                            });
                    return;
                }
                doSaveProduct(existing, isNew, n, pr, cost, stockFinal,
                        trackedFinal, cat, barcode, wFinal, photoHolder,
                        expiryFinal, d);
            }
        });
    }

    private void doSaveProduct(Db.Product existing, boolean isNew,
                               String n, long pr, EditText cost,
                               long stockVal, boolean tracked,
                               EditText cat, EditText barcode, boolean w,
                               String[] photoHolder, long expiryTs,
                               final AlertDialog d) {
                Db.Product p = isNew ? new Db.Product() : existing;
                p.photo = photoHolder[0];
                p.name = n;
                p.price = pr;
                p.cost = Ui.parseLong(cost); // empty = 0 = unknown
                p.stock = stockVal;
                p.stockTracked = tracked;
                p.category = cat.getText().toString().trim();
                p.barcode = Barcodes.canonical(barcode.getText().toString().trim());
                p.weightBased = w;
                p.expiryTs = expiryTs;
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

    private void renderHits(LinearLayout results,
                            java.util.List<Catalog.Entry> hits,
                            java.util.Set<String> existing,
                            final AlertDialog d) {
        results.removeAllViews();
        if (hits.isEmpty()) {
            results.addView(Ui.emptyState(a, "ما كاش نتيجة", "",
                    "منتج جديد", new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            d.dismiss();
                            showProductForm(null, true);
                        }
                    }));
            return;
        }
        for (final Catalog.Entry e : hits) {

        final boolean exists = existing.contains(e.barcode);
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
        TextView metaLbl = Ui.text(a, (meta.isEmpty() ? "" : meta + " · ") + e.barcode,
                12.5f, Ui.reg(), Ui.MUTED);
        metaLbl.setMaxLines(1);
        metaLbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(metaLbl);
        rowL.addView(info, ilp);
        if (e.groupCount > 1)
            rowL.addView(Ui.badge(a, "×" + e.groupCount, false));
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
                    p.stock = 0; p.stockTracked = false;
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

    /** dd/MM/yyyy -> start-of-day ms; empty = 0; invalid = -1. */
    static long parseExpiry(String text) {
        String t = text == null ? "" : Barcodes.foldDigits(text).trim();
        if (t.isEmpty()) return 0;
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(
                    "dd/MM/yyyy", java.util.Locale.US);
            f.setLenient(false);
            java.util.Date d = f.parse(t);
            if (d == null) return -1;
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTime(d);
            c.set(java.util.Calendar.HOUR_OF_DAY, 0);
            c.set(java.util.Calendar.MINUTE, 0);
            c.set(java.util.Calendar.SECOND, 0);
            c.set(java.util.Calendar.MILLISECOND, 0);
            return c.getTimeInMillis();
        } catch (Exception e) {
            return -1;
        }
    }

    /** «زيد مخزون +N» with optional new cost / expiry. */
    void showRestock(final Db.Product p, final Runnable onDone) {
        Db.Product cur = a.db.byId(p.id);
        final Db.Product prod = cur != null ? cur : p;
        String stockLine = !prod.stockTracked ? "المخزون غير متتبَّع"
                : "المخزون " + (prod.weightBased
                        ? Money.weightLabel(prod.stock)
                        : String.valueOf(prod.stock));
        LinearLayout body = Ui.sheetBody(a, "زيد مخزون — " + prod.name,
                stockLine);
        final EditText qty = Ui.input(a, prod.weightBased ? "0" : "24",
                true, prod.weightBased);
        body.addView(Ui.field(a, prod.weightBased
                ? "الكمية (كغ)" : "الكمية (حبة)", qty));
        final EditText cost = Ui.input(a, "غير معروف", true, false);
        if (prod.cost > 0) cost.setText(String.valueOf(prod.cost));
        body.addView(Ui.field(a, prod.weightBased
                ? "سعر الشراء الجديد (دج/كغ)" : "سعر الشراء الجديد (دج)",
                cost));
        final EditText expiry = Ui.input(a, "31/12/2026", false, false);
        expiry.setInputType(android.text.InputType.TYPE_CLASS_DATETIME
                | android.text.InputType.TYPE_DATETIME_VARIATION_DATE);
        if (prod.expiryTs > 0) {
            expiry.setText(new java.text.SimpleDateFormat("dd/MM/yyyy",
                    java.util.Locale.US).format(
                            new java.util.Date(prod.expiryTs)));
        }
        body.addView(Ui.field(a, "تاريخ الصلاحية", expiry));
        LinearLayout actions = Ui.row(a);
        TextView cancel = Ui.softButton(a, "إلغاء");
        LinearLayout.LayoutParams c1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1.weight = 1; c1.setMarginEnd(Ui.dp(a, 10));
        actions.addView(cancel, c1);
        TextView ok = Ui.button(a, "زيد", true);
        LinearLayout.LayoutParams c2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(ok, c2);
        body.addView(actions, Ui.lpW());
        final AlertDialog d = Ui.sheetWithKeyboard(a, Ui.scroll(a, body), qty);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                long q;
                if (prod.weightBased) {
                    Long g = Money.kgTextToGrams(qty.getText().toString());
                    if (g == null || g <= 0) {
                        Ui.toast(a, "الكمية بالكيلو — مثال 10 ولا 1.5");
                        return;
                    }
                    q = g;
                } else {
                    q = Ui.parseLong(qty);
                    if (q <= 0) { Ui.toast(a, "اكتب الكمية"); return; }
                }
                long expiryTs = parseExpiry(expiry.getText().toString());
                if (expiryTs < 0) {
                    Ui.toast(a, "تاريخ الصلاحية — مثال 31/12/2026");
                    return;
                }
                long next = a.db.restock(prod.id, q, Ui.parseLong(cost),
                        expiryTs);
                if (next < 0) { Ui.toast(a, "ما تزادش — عاود"); return; }
                d.dismiss();
                refresh();
                a.refreshPos();
                if (onDone != null) onDone.run();
                Ui.toast(a, "المخزون " + (prod.weightBased
                        ? Money.weightLabel(next) : String.valueOf(next)));
            }
        });
    }

    /** Stock movement log for one product, newest first. */
    void showMovements(final Db.Product p) {
        LinearLayout body = Ui.sheetBody(a, "حركات المخزون — " + p.name, null);
        List<Db.StockMovement> moves = a.db.stockMovements(p.id, 50);
        if (moves.isEmpty()) {
            body.addView(Ui.emptyState(a, "ما كاش حركات", "",
                    "زيد مخزون", new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            showRestock(p, null);
                        }
                    }));
        } else {
            for (Db.StockMovement m : moves) {
                LinearLayout rowL = Ui.row(a);
                rowL.setPadding(Ui.dp(a, 2), Ui.dp(a, 11), Ui.dp(a, 2), Ui.dp(a, 11));
                LinearLayout info = Ui.col(a);
                LinearLayout.LayoutParams ilp = Ui.lp(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                ilp.weight = 1;
                info.addView(Ui.text(a, movementLabel(m.reason),
                        15, Ui.semi(), Ui.INK));
                info.addView(Ui.text(a, DebtUi.fmtDay(m.ts)
                        + (m.unitCost > 0 && "restock".equals(m.reason)
                                ? " · شراء " + (m.weightBased
                                        ? Money.fmtPerKg(m.unitCost)
                                        : Money.fmt(m.unitCost))
                                : ""),
                        13, Ui.reg(), Ui.MUTED));
                rowL.addView(info, ilp);
                LinearLayout amt = Ui.col(a);
                amt.setGravity(Gravity.END);
                String delta = (m.delta > 0 ? "+ " : "− ")
                        + (m.weightBased
                                ? Money.weightLabel(Math.abs(m.delta))
                                : String.valueOf(Math.abs(m.delta)));
                amt.addView(Ui.text(a, Money.iso(delta), 15, Ui.bold(), Ui.INK));
                amt.addView(Ui.text(a, "بقى " + (m.weightBased
                        ? Money.weightLabel(m.stockAfter)
                        : String.valueOf(m.stockAfter)),
                        12.5f, Ui.reg(), Ui.MUTED));
                rowL.addView(amt);
                body.addView(rowL, Ui.lpW());
                body.addView(Ui.hairline(a));
            }
        }
        Ui.sheet(a, Ui.scroll(a, body));
    }

    private static String movementLabel(String reason) {
        if ("restock".equals(reason)) return "توريد";
        if ("sale".equals(reason)) return "بيعة";
        if ("cancel".equals(reason)) return "إلغاء بيعة";
        return "تصحيح مخزون";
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

        // Debounced background search: typing never scans 29k entries
        // or runs 50 byBarcode queries on the UI thread. A generation
        // counter drops stale results.
        final int[] generation = {0};
        final android.os.Handler handler =
                new android.os.Handler(android.os.Looper.getMainLooper());
        final Runnable render = new Runnable() {
            @Override public void run() {
                final int gen = ++generation[0];
                final String query = q.getText().toString().trim();
                if (!Catalog.isLoaded()) {
                    results.removeAllViews();
                    results.addView(Ui.emptyState(a, "…", ""));
                    return;
                }
                if (query.length() < 2) {
                    results.removeAllViews();
                    results.addView(Ui.emptyState(a,
                            Catalog.size() + " منتج", ""));
                    return;
                }
                Thread t = new Thread(new Runnable() {
                    @Override public void run() {
                        final java.util.List<Catalog.Entry> hits =
                                Catalog.search(query, 50);
                        java.util.List<String> codes =
                                new java.util.ArrayList<String>();
                        for (Catalog.Entry e : hits) codes.add(e.barcode);
                        final java.util.Set<String> existing =
                                a.db.existingBarcodes(codes);
                        a.runOnUiThread(new Runnable() {
                            @Override public void run() {
                                if (gen != generation[0]
                                        || !query.equals(q.getText()
                                                .toString().trim())) return;
                                renderHits(results, hits, existing, d);
                            }
                        });
                    }
                }, "catalog-search");
                t.setDaemon(true);
                t.start();
            }
        };
        final Runnable[] pending = new Runnable[1];
        final Runnable scheduleRender = new Runnable() {
            @Override public void run() {
                if (pending[0] != null) handler.removeCallbacks(pending[0]);
                pending[0] = render;
                handler.postDelayed(render, 120);
            }
        };
        q.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int x, int y, int z) {}
            @Override public void onTextChanged(CharSequence s, int x, int y, int z) {
                scheduleRender.run();
            }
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
