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
        long total = 0, cash = 0, debtSales = 0, profit = 0;
        for (Db.Sale s : sales) {
            total += s.total;
            profit += s.profit;
            if ("cash".equals(s.paymentType)) cash += s.total; else debtSales += s.total;
        }
        long totalDebt = a.db.totalDebt();

        // hero
        LinearLayout hero = Ui.col(a);
        hero.setBackground(Ui.bg(Ui.INK, 20, a));
        hero.setPadding(Ui.dp(a, 20), Ui.dp(a, 20), Ui.dp(a, 20), Ui.dp(a, 20));
        hero.addView(Ui.text(a, "مبيعات اليوم", 13.5f, Ui.semi(), Ui.ON_DARK_MUTED));
        hero.addView(Ui.text(a, Money.fmt(total), 38, Ui.bold(), Ui.PAPER));
        hero.addView(Ui.text(a, sales.isEmpty() ? "—"
                : "نقدي " + Money.fmt(cash) + "   ·   على الدين " + Money.fmt(debtSales),
                13.5f, Ui.reg(), Ui.ON_DARK_MUTED));
        page.addView(hero, Ui.lpW());

        // stats row
        LinearLayout stats = Ui.row(a);
        LinearLayout.LayoutParams stp = Ui.lpW();
        stp.topMargin = Ui.dp(a, 12);
        stats.addView(statBox(String.valueOf(sales.size()), "عدد البيعات"), weightLp(true));
        stats.addView(statBox(Money.fmt(profit), "ربح اليوم"), weightLp(true));
        stats.addView(statBox(Money.fmt(totalDebt), "الدين الكلي"), weightLp(false));
        page.addView(stats, stp);

        // day close
        TextView closeBtn = Ui.button(a, "إغلاق اليوم", false);
        LinearLayout.LayoutParams cbp = Ui.lpW();
        cbp.topMargin = Ui.dp(a, 16);
        final long fCash = cash, fDebtSales = debtSales, fTotal = total, fProfit = profit;
        final int fCount = sales.size();
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showDayClose(fTotal, fCash, fDebtSales, fProfit, fCount, totalDebt);
            }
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
                LinearLayout rank = Ui.col(a);
                rank.setGravity(Gravity.CENTER);
                rank.setBackground(Ui.bg(i == 0 ? Ui.INK : Ui.WASH, 10, a));
                rank.setLayoutParams(Ui.lp(Ui.dp(a, 34), Ui.dp(a, 34)));
                rank.addView(Ui.text(a, String.valueOf(i + 1), 15, Ui.bold(),
                        i == 0 ? Ui.PAPER : Ui.INK));
                rowL.addView(rank);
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
                qtyBox.addView(Ui.text(a, w ? Money.weightLabel((Long) t[1]) : "×" + t[1],
                        15, Ui.bold(), Ui.INK));
                qtyBox.addView(Ui.text(a, Money.fmt((Long) t[2]), 12.5f, Ui.reg(), Ui.MUTED));
                rowL.addView(qtyBox);
                page.addView(rowL, Ui.lpW());
                if (i < top.size() - 1) page.addView(Ui.hairline(a));
            }
        }

        // low stock
        List<Db.Product> low = a.db.lowStock();
        page.addView(section("المخزون"));
        if (low.isEmpty()) {
            page.addView(Ui.emptyState(a, "المخزون مليح", ""));
        } else {
            for (Db.Product p : low) {
                LinearLayout rowL = Ui.row(a);
                rowL.setPadding(Ui.dp(a, 2), Ui.dp(a, 11), Ui.dp(a, 2), Ui.dp(a, 11));
                LinearLayout info = Ui.col(a);
                LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                ilp.weight = 1;
                info.addView(Ui.text(a, p.name, 15, Ui.semi(), Ui.INK));
                info.addView(Ui.text(a, p.category, 13, Ui.reg(), Ui.MUTED));
                rowL.addView(info, ilp);
                rowL.addView(Ui.badge(a, p.stock <= 0 ? "خلص"
                        : "بقى " + (p.weightBased ? Money.weightLabel(p.stock) : p.stock + ""), p.stock <= 0));
                page.addView(rowL, Ui.lpW());
                page.addView(Ui.hairline(a));
            }
        }

        // today's sales
        page.addView(section("بيعات اليوم"));
        if (sales.isEmpty()) {
            page.addView(Ui.emptyState(a, "ما كاش بيعات", ""));
        } else {
            for (final Db.Sale s : sales) {
                LinearLayout rowL = Ui.row(a);
                rowL.setClickable(true);
                Ui.pressable(rowL);
                rowL.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { Receipt.show(a, s.id); }
                });
                rowL.setPadding(Ui.dp(a, 2), Ui.dp(a, 13), Ui.dp(a, 2), Ui.dp(a, 13));
                LinearLayout info = Ui.col(a);
                LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                ilp.weight = 1; ilp.setMarginEnd(Ui.dp(a, 12));
                TextView items = Ui.text(a, s.itemsSummary, 15, Ui.semi(), Ui.INK);
                items.setMaxLines(2);
                info.addView(items);
                String when = DebtUi.fmtDay(s.ts)
                        + ("cash".equals(s.paymentType) ? " · نقدي"
                           : " · على دين " + (s.customerName == null ? "" : s.customerName));
                info.addView(Ui.text(a, when, 13, Ui.reg(), Ui.MUTED));
                rowL.addView(info, ilp);
                rowL.addView(Ui.text(a, Money.fmt(s.total), 16, Ui.bold(), Ui.INK));
                page.addView(rowL, Ui.lpW());
                page.addView(Ui.hairline(a));
            }
        }

        // settings / reset
        page.addView(section("الإعدادات"));
        TextView reseedBtn = Ui.softButton(a, "رجّع منتجات البداية");
        reseedBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.confirmDialog("ترجّع منتجات البداية؟",
                        "كلش يتمسح.", "رجّع", new Runnable() {
                            @Override public void run() {
                                a.db.reseed();
                                a.cart.clear(); a.cartProducts.clear();
                                a.refreshAll();
                                Ui.toast(a, "تم");
                            }
                        });
            }
        });
        page.addView(reseedBtn, Ui.lpW());
        TextView wipeBtn = Ui.text(a, "امسح كلش", 15, Ui.semi(), Ui.DANGER);
        wipeBtn.setGravity(Gravity.CENTER);
        wipeBtn.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE_STRONG, 1.5f, 16, a));
        wipeBtn.setMinHeight(Ui.dp(a, 54));
        wipeBtn.setPadding(Ui.dp(a, 18), Ui.dp(a, 14), Ui.dp(a, 18), Ui.dp(a, 14));
        wipeBtn.setClickable(true);
        Ui.pressable(wipeBtn);
        LinearLayout.LayoutParams wbp = Ui.lpW();
        wbp.topMargin = Ui.dp(a, 10);
        wipeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.confirmDialog("تمسح كلش؟", null, "امسح", new Runnable() {
                            @Override public void run() {
                                a.db.wipeAll();
                                a.cart.clear(); a.cartProducts.clear();
                                a.refreshAll();
                                Ui.toast(a, "تمسح كلش");
                            }
                        });
            }
        });
        page.addView(wipeBtn, wbp);
        page.addView(section("حول"));
        TextView attrib = Ui.text(a,
                "بيانات وصور المنتجات من Open Food Facts، متاحة برخصة قاعدة البيانات المفتوحة ODbL.\n"
                + "Contains information from Open Food Facts (https://world.openfoodfacts.org), "
                + "which is made available under the Open Database License (ODbL) v1.0 "
                + "(https://opendatacommons.org/licenses/odbl/1-0/). "
                + "Product images are © their contributors under CC-BY-SA. "
                + "Product names/brands remain trademarks of their owners.",
                12, Ui.reg(), Ui.MUTED);
        attrib.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ap = Ui.lpW();
        ap.topMargin = Ui.dp(a, 14);
        page.addView(attrib, ap);
        TextView offLink = Ui.text(a, "openfoodfacts.org", 13.5f, Ui.semi(), Ui.INK);
        offLink.setGravity(Gravity.CENTER);
        offLink.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 4));
        offLink.setClickable(true);
        offLink.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    a.startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://world.openfoodfacts.org")));
                } catch (Exception e) { Ui.toast(a, "ما كاش متصفح"); }
            }
        });
        page.addView(offLink, Ui.lpW());
        TextView ver = Ui.text(a, "Comptoir 1.3.1", 12, Ui.reg(), Ui.MUTED);
        ver.setGravity(Gravity.CENTER);
        page.addView(ver, Ui.lpW());
    }

    private LinearLayout.LayoutParams weightLp(boolean marginEnd) {
        LinearLayout.LayoutParams p = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1;
        if (marginEnd) p.setMarginEnd(Ui.dp(a, 10));
        return p;
    }

    private LinearLayout statBox(String value, String label) {
        LinearLayout box = Ui.col(a);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE, 1, 18, a));
        box.setPadding(Ui.dp(a, 8), Ui.dp(a, 14), Ui.dp(a, 8), Ui.dp(a, 14));
        TextView v = Ui.text(a, value, 18, Ui.bold(), Ui.INK);
        v.setGravity(Gravity.CENTER);
        v.setMaxLines(1);
        box.addView(v);
        box.addView(Ui.text(a, label, 12.5f, Ui.semi(), Ui.MUTED));
        return box;
    }

    private TextView section(String title) {
        TextView t = Ui.text(a, title, 16, Ui.bold(), Ui.INK);
        LinearLayout.LayoutParams p = Ui.lpW();
        p.topMargin = Ui.dp(a, 24); p.bottomMargin = Ui.dp(a, 10);
        t.setLayoutParams(p);
        return t;
    }

    private void showDayClose(long total, long cash, long debtSales, long profit,
                              int count, long totalDebt) {
        LinearLayout body = Ui.sheetBody(a, "إغلاق اليوم", null);
        LinearLayout hero = Ui.col(a);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setBackground(Ui.bg(Ui.INK, 20, a));
        hero.setPadding(Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18));
        hero.addView(Ui.text(a, "الكاش المتوقع", 13.5f, Ui.semi(), Ui.ON_DARK_MUTED));
        hero.addView(Ui.text(a, Money.fmt(cash), 34, Ui.bold(), Ui.PAPER));
        body.addView(hero, Ui.lpW());
        body.addView(Ui.spacer(a, 14));
        body.addView(closeRow("المبيعات", Money.fmt(total)));
        body.addView(closeRow("منها نقدي", Money.fmt(cash)));
        body.addView(closeRow("منها على الدين", Money.fmt(debtSales)));
        body.addView(closeRow("ربح اليوم", Money.fmt(profit)));
        body.addView(closeRow("عدد البيعات", String.valueOf(count)));
        body.addView(closeRow("الدين الكلي", Money.fmt(totalDebt)));
        TextView ok = Ui.button(a, "تم", true);
        LinearLayout.LayoutParams okp = Ui.lpW();
        okp.topMargin = Ui.dp(a, 18);
        body.addView(ok, okp);
        final AlertDialog d = Ui.sheet(a, Ui.scroll(a, body));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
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
