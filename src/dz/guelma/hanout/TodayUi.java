package dz.guelma.hanout;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** اليوم: sales, profit, top products, low stock, day close, reset. */
public class TodayUi {
    private final MainActivity a;
    private LinearLayout page;

    TodayUi(MainActivity a) { this.a = a; }

    View build() {
        page = Ui.col(a);
        page.setPadding(Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 28));
        ScrollView scroll = Ui.scroll(a, page);
        scroll.setBackgroundColor(Ui.PAPER);
        return scroll;
    }

    void refresh() {
        if (page == null) return;
        page.removeAllViews();
        long since = Db.startOfToday();
        List<Db.Sale> sales = a.db.salesSince(since);
        long total = 0, cash = 0, debtSales = 0, profit = 0, knownRev = 0;
        int activeCount = 0;
        boolean profitPartial = false;
        for (Db.Sale s : sales) {
            if (s.cancelled) continue;
            activeCount++;
            total += s.total;
            profit += s.profit;
            knownRev += s.knownCostRevenue;
            if (s.profitPartial) profitPartial = true;
            if ("cash".equals(s.paymentType)) cash += s.total; else debtSales += s.total;
        }
        long totalDebt = a.db.totalDebt();
        long debtPayments = a.db.debtPaymentsBetween(since, since + 86400000L);

        // hero
        LinearLayout hero = Ui.hero(a);
        hero.addView(Ui.text(a, "مبيعات اليوم", 13.5f, Ui.semi(), Ui.ON_DARK_MUTED));
        hero.addView(Ui.heroValue(a, Money.fmt(total)));
        hero.addView(Ui.text(a, activeCount == 0 && debtPayments == 0 ? "—"
                : "نقدي " + Money.fmt(cash) + "   ·   على الدين " + Money.fmt(debtSales),
                13.5f, Ui.reg(), Ui.ON_DARK_MUTED));
        if (debtPayments > 0) {
            hero.addView(Ui.text(a, "خلاص ديون " + Money.fmt(debtPayments),
                    13.5f, Ui.reg(), Ui.ON_DARK_MUTED));
        }
        page.addView(hero, Ui.lpW());

        // stats row
        LinearLayout stats = Ui.row(a);
        LinearLayout.LayoutParams stp = Ui.lpW();
        stp.topMargin = Ui.dp(a, 12);
        stats.addView(statBox(String.valueOf(activeCount), "عدد البيعات"), weightLp(true));
        stats.addView(statBox(knownRev > 0 ? Money.fmt(profit) : "—",
                profitPartial ? "الربح المعروف" : "ربح اليوم"), weightLp(true));
        stats.addView(statBox(Money.fmt(totalDebt), "الدين الكلي"), weightLp(false));
        page.addView(stats, stp);

        // day close
        TextView closeBtn = Ui.button(a, "إغلاق اليوم", false);
        LinearLayout.LayoutParams cbp = Ui.lpW();
        cbp.topMargin = Ui.dp(a, 16);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showDayClose(); }
        });
        page.addView(closeBtn, cbp);

        // top products
        page.addView(section("الأكثر مبيعًا"));
        List<Object[]> top = a.db.topProducts(since, 5);
        if (top.isEmpty()) {
            page.addView(Ui.emptyState(a, "ما كاش بيعات", ""));
        } else {
            long maxRev = (Long) top.get(0)[2];
            for (int i = 0; i < top.size(); i++) {
                Object[] t = top.get(i);
                LinearLayout rowL = Ui.row(a);
                rowL.setPadding(Ui.dp(a, 2), Ui.dp(a, 10), Ui.dp(a, 2), Ui.dp(a, 10));
                TextView rank = Ui.text(a, String.valueOf(i + 1), 15, Ui.bold(),
                        i == 0 ? Ui.PAPER : Ui.INK);
                rank.setGravity(Gravity.CENTER);
                rank.setIncludeFontPadding(true);
                rank.setBackground(Ui.bg(i == 0 ? Ui.INK : Ui.WASH, 10, a));
                rank.setLayoutParams(Ui.lp(Ui.dp(a, 34), Ui.dp(a, 34)));
                rowL.addView(rank);
                View thumb = ImageLoader.thumb(a, (String) t[4], (String) t[0], 44);
                LinearLayout.LayoutParams thp = Ui.lp(Ui.dp(a, 44), Ui.dp(a, 44));
                thp.setMarginStart(Ui.dp(a, 10));
                rowL.addView(thumb, thp);
                LinearLayout info = Ui.col(a);
                LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                ilp.weight = 1; ilp.setMarginStart(Ui.dp(a, 12)); ilp.setMarginEnd(Ui.dp(a, 12));
                TextView n = Ui.text(a, (String) t[0], 15, Ui.semi(), Ui.INK);
                n.setMaxLines(1);
                n.setEllipsize(android.text.TextUtils.TruncateAt.END);
                info.addView(n);
                LinearLayout track = Ui.row(a);
                track.setBackground(Ui.bg(Ui.WASH2, 99, a));
                View fill = new View(a);
                fill.setBackground(Ui.bg(Ui.INK, 99, a));
                float frac = maxRev > 0 ? (float) (Long) t[2] / maxRev : 0;
                LinearLayout.LayoutParams fp = Ui.lp(0, Ui.dp(a, 6));
                fp.weight = Math.max(0.03f, frac);
                track.addView(fill, fp);
                View rest = new View(a);
                LinearLayout.LayoutParams rsp = Ui.lp(0, Ui.dp(a, 6));
                rsp.weight = Math.max(0.001f, 1f - frac);
                track.addView(rest, rsp);
                LinearLayout.LayoutParams trp = Ui.lpW();
                trp.topMargin = Ui.dp(a, 6);
                info.addView(track, trp);
                rowL.addView(info, ilp);
                LinearLayout qtyBox = Ui.col(a);
                qtyBox.setGravity(Gravity.END);
                boolean w = (Boolean) t[3];
                qtyBox.addView(Ui.text(a, w ? Money.weightLabel((Long) t[1])
                        : "×" + Money.iso(String.valueOf(t[1])),
                        15, Ui.bold(), Ui.INK));
                qtyBox.addView(Ui.text(a, Money.fmt((Long) t[2]), 12.5f, Ui.reg(), Ui.MUTED));
                rowL.addView(qtyBox);
                page.addView(rowL, Ui.lpW());
                if (i < top.size() - 1) page.addView(Ui.hairline(a));
            }
        }

        // needs attention: expired / out / near-expiry / low / stale
        long nowMs = System.currentTimeMillis();
        List<Db.Product> attention = a.db.needsAttention(nowMs);
        page.addView(section("يحتاج انتباه"));
        if (attention.isEmpty()) {
            page.addView(Ui.emptyState(a, a.db.trackedProductCount() == 0
                    ? "المخزون غير متتبَّع" : "المخزون مليح", "",
                    "المنتجات", new View.OnClickListener() {
                        @Override public void onClick(View v) { a.showTab(1); }
                    }));
        } else {
            for (final Db.Product prod : attention) {
                LinearLayout rowL = Ui.row(a);
                rowL.setMinimumHeight(Ui.dp(a, 56));
                rowL.setPadding(Ui.dp(a, 2), Ui.dp(a, 8), Ui.dp(a, 2), Ui.dp(a, 8));
                LinearLayout info = Ui.col(a);
                LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                ilp.weight = 1;
                TextView nm = Ui.text(a, prod.name, 15, Ui.semi(), Ui.INK);
                nm.setMaxLines(1);
                nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
                info.addView(nm);
                info.addView(Ui.text(a, attentionReason(prod, nowMs),
                        13, Ui.semi(), Ui.DANGER));
                rowL.addView(info, ilp);
                rowL.addView(Ui.badge(a, "زيد مخزون", false));
                rowL.setClickable(true);
                Ui.label(rowL, prod.name + " — " + attentionReason(prod, nowMs)
                        + " — زيد مخزون");
                Ui.pressable(rowL);
                rowL.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        a.productsUi.showRestock(prod, new Runnable() {
                            @Override public void run() { refresh(); }
                        });
                    }
                });
                page.addView(rowL, Ui.lpW());
                page.addView(Ui.hairline(a));
            }
            final List<Db.Product> order = a.db.orderList();
            if (!order.isEmpty()) {
                TextView orderBtn = Ui.softButton(a, "قائمة الطلب للمورّد");
                LinearLayout.LayoutParams obp = Ui.lpW();
                obp.topMargin = Ui.dp(a, 12);
                orderBtn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        shareOrderList(order);
                    }
                });
                page.addView(orderBtn, obp);
            }
        }

        // today's sales
        page.addView(section("بيعات اليوم"));
        if (sales.isEmpty()) {
            page.addView(Ui.emptyState(a, "ما كاش بيعات", "",
                    "امسح الباركود", new View.OnClickListener() {
                        @Override public void onClick(View v) { a.showTab(0); }
                    }));
        } else {
            java.util.Map<Long, java.util.List<Db.SaleItem>> itemsBySale =
                    a.db.saleItemsMap(sales);
            for (final Db.Sale s : sales) {
                LinearLayout card = Ui.col(a);
                card.setClickable(true);
                Ui.pressable(card);
                card.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { Receipt.show(a, s.id); }
                });
                card.setPadding(Ui.dp(a, 2), Ui.dp(a, 12), Ui.dp(a, 2), Ui.dp(a, 12));
                // header: time + payment | total
                LinearLayout head = Ui.row(a);
                String when = DebtUi.fmtDay(s.ts)
                        + (s.cancelled ? " · ملغاة" : "")
                        + ("cash".equals(s.paymentType) ? " · نقدي"
                           : " · على دين " + (s.customerName == null ? "" : s.customerName));
                TextView whenLbl = Ui.text(a, when, 13, Ui.semi(), Ui.MUTED);
                LinearLayout.LayoutParams whp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                whp.weight = 1; whp.setMarginEnd(Ui.dp(a, 12));
                head.addView(whenLbl, whp);
                head.addView(Ui.text(a, Money.fmt(s.total), 17, Ui.bold(), Ui.INK));
                card.addView(head, Ui.lpW());
                // one line per item: thumb, name, qty, line total (no bidi garble)
                for (Db.SaleItem it : itemsBySale.get(s.id)) {
                    LinearLayout line = Ui.row(a);
                    LinearLayout.LayoutParams lnp = Ui.lpW();
                    lnp.topMargin = Ui.dp(a, 8);
                    line.addView(ImageLoader.thumb(a, it.photo, it.name, 36));
                    TextView n = Ui.text(a, it.name, 14.5f, Ui.semi(), Ui.INK);
                    n.setMaxLines(1);
                    n.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    LinearLayout.LayoutParams nlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                    nlp.weight = 1;
                    nlp.setMarginStart(Ui.dp(a, 10)); nlp.setMarginEnd(Ui.dp(a, 8));
                    line.addView(n, nlp);
                    line.addView(Ui.badge(a, it.weightBased
                            ? Money.weightLabel(it.qty) : "×" + it.qty, false));
                    TextView lt = Ui.text(a, Money.fmt(it.total()), 14, Ui.semi(), Ui.INK2);
                    LinearLayout.LayoutParams ltp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    ltp.setMarginStart(Ui.dp(a, 10));
                    line.addView(lt, ltp);
                    card.addView(line, lnp);
                }
                page.addView(card, Ui.lpW());
                page.addView(Ui.hairline(a));
            }
        }

    }

    static String attentionReason(Db.Product p, long now) {
        int ex = Money.expiryState(p.expiryTs, now);
        if (ex == -1) return "انتهت الصلاحية "
                + Ui.arabicDate("d MMMM", new java.util.Date(p.expiryTs));
        if (p.stockTracked && p.stock <= 0) return "خلص";
        if (ex == 1) return "تنتهي "
                + Ui.arabicDate("d MMMM", new java.util.Date(p.expiryTs));
        if (Money.isLowStock(p.stock, p.weightBased, p.stockTracked))
            return "بقى " + (p.weightBased
                    ? Money.weightLabel(p.stock) : String.valueOf(p.stock));
        if (p.lastSaleTs <= 0) return "راكد — ما تباعش";
        return "راكد — آخر بيعة " + DebtUi.fmtDay(p.lastSaleTs);
    }

    /** Supplier order list as shareable text (WhatsApp via chooser). */
    void shareOrderList(List<Db.Product> order) {
        StringBuilder sb = new StringBuilder("قائمة الطلب");
        String shop = a.db.shopName();
        if (!shop.isEmpty()) sb.append(" — ").append(shop);
        sb.append("\n");
        for (Db.Product p : order) {
            sb.append("- ").append(p.name).append(" (بقى ")
              .append(p.weightBased ? Money.weightLabel(p.stock)
                      : String.valueOf(p.stock)).append(")\n");
        }
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, sb.toString());
            a.startActivity(Intent.createChooser(i, "قائمة الطلب"));
        } catch (Exception e) {
            Ui.toast(a, "ما قدرناش نشاركو القائمة");
        }
    }

    private LinearLayout.LayoutParams weightLp(boolean marginEnd) {
        LinearLayout.LayoutParams p = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1;
        if (marginEnd) p.setMarginEnd(Ui.dp(a, 10));
        return p;
    }

    private LinearLayout statBox(String value, String label) {
        return Ui.statBox(a, value, label);
    }

    private TextView section(String title) { return Ui.section(a, title); }

    /** Real day close, recomputed on open: expected = cash sales + debt
     *  repayments received today − cash refunds − expenses/withdrawal.
     *  Counted cash + difference are saved (re-close updates). */
    private void showDayClose() {
        final long since = Db.startOfToday();
        final long to = since + 86400000L;
        long total = 0, cash = 0, debtSales = 0, profit = 0, knownRev = 0;
        int count = 0;
        boolean partial = false;
        for (Db.Sale s : a.db.salesSince(since)) {
            if (s.cancelled) continue;
            count++;
            total += s.total;
            profit += s.profit;
            knownRev += s.knownCostRevenue;
            if (s.profitPartial) partial = true;
            if ("cash".equals(s.paymentType)) cash += s.total;
            else debtSales += s.total;
        }
        final long fCash = cash;
        final long payments = a.db.debtPaymentsBetween(since, to);
        final long refunds = a.db.cashRefundsBetween(since, to);
        Db.DayClose saved = a.db.dayClose(since);

        LinearLayout body = Ui.sheetBody(a, "إغلاق اليوم",
                saved != null ? "تحفظ " + DebtUi.fmtDay(saved.ts) : null);
        LinearLayout hero = Ui.col(a);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setBackground(Ui.bg(Ui.INK, 20, a));
        hero.setPadding(Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18));
        hero.addView(Ui.text(a, "الكاش المتوقع", 13.5f, Ui.semi(), Ui.ON_DARK_MUTED));
        final TextView expectedLbl = Ui.text(a, "", 34, Ui.bold(), Ui.PAPER);
        hero.addView(expectedLbl);
        body.addView(hero, Ui.lpW());
        body.addView(Ui.spacer(a, 14));
        body.addView(closeRow("المبيعات", Money.fmt(total)));
        body.addView(closeRow("منها نقدي", Money.fmt(cash)));
        body.addView(closeRow("منها على الدين", Money.fmt(debtSales)));
        body.addView(closeRow("خلاص ديون اليوم", Money.fmt(payments)));
        if (refunds > 0) body.addView(closeRow("إرجاع نقدي",
                Money.iso("− " + Money.num(refunds) + " دج")));
        body.addView(closeRow(partial ? "الربح المعروف" : "ربح اليوم",
                knownRev > 0 ? Money.fmt(profit) : "—"));
        body.addView(closeRow("عدد البيعات", String.valueOf(count)));
        body.addView(closeRow("الدين الكلي", Money.fmt(a.db.totalDebt())));
        body.addView(Ui.spacer(a, 14));
        final android.widget.EditText expenses = Ui.input(a, "0", true, false);
        if (saved != null && saved.expenses > 0)
            expenses.setText(String.valueOf(saved.expenses));
        body.addView(Ui.field(a, "مصروف / سحب (دج)", expenses));
        final android.widget.EditText counted = Ui.input(a, "0", true, false);
        if (saved != null) counted.setText(String.valueOf(saved.counted));
        body.addView(Ui.field(a, "الكاش المعدود (دج)", counted));
        final TextView diffLbl = Ui.text(a, "", 16, Ui.bold(), Ui.INK);
        diffLbl.setGravity(Gravity.CENTER);
        body.addView(diffLbl, Ui.lpW());

        final Runnable recompute = new Runnable() {
            @Override public void run() {
                long exp = Money.expectedCash(fCash, payments, refunds,
                        Math.max(0, Ui.parseLong(expenses)));
                expectedLbl.setText(Money.fmt(exp));
                String txt = counted.getText().toString().trim();
                if (txt.isEmpty()) {
                    diffLbl.setText("");
                } else {
                    long diff = Ui.parseLong(counted) - exp;
                    diffLbl.setText(diff == 0 ? "الفرق: 0 دج"
                            : diff > 0 ? "الفرق: " + Money.iso("+ " + Money.num(diff) + " دج")
                            : "الفرق: " + Money.iso("− " + Money.num(-diff) + " دج"));
                    diffLbl.setTextColor(diff == 0 ? Ui.INK : Ui.DANGER);
                }
            }
        };
        android.text.TextWatcher watcher = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a2) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {
                recompute.run();
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        };
        expenses.addTextChangedListener(watcher);
        counted.addTextChangedListener(watcher);
        recompute.run();

        // terse backup reminder inside the close ritual
        Db.Counts k = a.db.counts();
        boolean stale = (k.sales > 0 || k.customers > 0 || k.totalDebt > 0)
                && Money.backupStale(a.db.lastBackupTs(), System.currentTimeMillis());
        final AlertDialog[] holder = new AlertDialog[1];
        if (stale) {
            TextView backupBtn = Ui.softButton(a, "احفظ نسخة");
            LinearLayout.LayoutParams bbp = Ui.lpW();
            bbp.topMargin = Ui.dp(a, 16);
            backupBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (!Backup.shareBackup(a)) Ui.toast(a, "ما تحفظتش النسخة");
                }
            });
            body.addView(backupBtn, bbp);
        }
        TextView save = Ui.button(a, "احفظ الإغلاق", true);
        LinearLayout.LayoutParams okp = Ui.lpW();
        okp.topMargin = Ui.dp(a, 16);
        body.addView(save, okp);
        holder[0] = Ui.sheet(a, Ui.scroll(a, body));
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (counted.getText().toString().trim().isEmpty()) {
                    Ui.toast(a, "اكتب الكاش المعدود");
                    return;
                }
                Db.DayClose d = a.db.saveDayClose(since, Ui.parseLong(counted),
                        Math.max(0, Ui.parseLong(expenses)));
                if (d == null) {
                    Ui.toast(a, "ما تحفظش الإغلاق — عاود");
                    return;
                }
                holder[0].dismiss();
                Ui.toast(a, d.diff == 0 ? "تحفظ — الفرق 0 دج"
                        : "تحفظ — الفرق " + (d.diff > 0 ? "+ " : "− ")
                                + Money.fmt(Math.abs(d.diff)));
                refresh();
            }
        });
    }


    private LinearLayout closeRow(String label, String value) {
        LinearLayout rowL = Ui.row(a);
        rowL.setPadding(Ui.dp(a, 2), Ui.dp(a, 11), Ui.dp(a, 2), Ui.dp(a, 11));
        TextView l = Ui.text(a, label, 15, Ui.reg(), Ui.INK2);
        LinearLayout.LayoutParams llp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.weight = 1;
        rowL.addView(l, llp);
        rowL.addView(Ui.text(a, value, 16, Ui.bold(), Ui.INK));
        LinearLayout wrap = Ui.col(a);
        wrap.addView(rowL, Ui.lpW());
        wrap.addView(Ui.hairline(a));
        return wrap;
    }
}
