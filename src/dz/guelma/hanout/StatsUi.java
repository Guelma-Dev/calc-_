package dz.guelma.hanout;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** الإحصائيات: مبيعات اليوم/الأسبوع/الشهر/السنة + سجل يومي. */
public class StatsUi {
    private final MainActivity a;
    private LinearLayout page;
    private int period = 0; // 0 اليوم 1 الأسبوع 2 الشهر 3 السنة
    private static final String[] PERIODS = {"اليوم", "الأسبوع", "الشهر", "السنة"};

    StatsUi(MainActivity a) { this.a = a; }

    View build() {
        page = Ui.col(a);
        page.setPadding(Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 28));
        ScrollView scroll = Ui.scroll(a, page);
        scroll.setBackgroundColor(Ui.PAPER);
        return scroll;
    }

    private static Calendar startOfDay(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c;
    }

    /** [from, to) for current period; also fills buckets/labels. */
    private long[] range(List<Long> buckets, List<String> labels, List<Boolean> showLabel) {
        Calendar now = Calendar.getInstance();
        long from, to;
        if (period == 0) {
            Calendar d = startOfDay(now.getTimeInMillis());
            from = d.getTimeInMillis();
            d.add(Calendar.DAY_OF_MONTH, 1);
            to = d.getTimeInMillis();
            for (int h = 0; h < 24; h++) {
                buckets.add(0L);
                labels.add(String.valueOf(h));
                showLabel.add(h % 4 == 0);
            }
        } else if (period == 1) {
            Calendar d = startOfDay(now.getTimeInMillis());
            d.add(Calendar.DAY_OF_MONTH, -6);
            from = d.getTimeInMillis();
            SimpleDateFormat f = new SimpleDateFormat("EEE", new Locale("ar"));
            for (int i = 0; i < 7; i++) {
                buckets.add(0L);
                labels.add(f.format(d.getTime()));
                showLabel.add(true);
                d.add(Calendar.DAY_OF_MONTH, 1);
            }
            to = d.getTimeInMillis();
        } else if (period == 2) {
            Calendar d = startOfDay(now.getTimeInMillis());
            d.set(Calendar.DAY_OF_MONTH, 1);
            from = d.getTimeInMillis();
            int days = d.getActualMaximum(Calendar.DAY_OF_MONTH);
            for (int i = 1; i <= days; i++) {
                buckets.add(0L);
                labels.add(String.valueOf(i));
                showLabel.add(i == 1 || i % 5 == 0 || i == days);
            }
            d.add(Calendar.MONTH, 1);
            to = d.getTimeInMillis();
        } else {
            Calendar d = startOfDay(now.getTimeInMillis());
            d.set(Calendar.DAY_OF_YEAR, 1);
            from = d.getTimeInMillis();
            SimpleDateFormat f = new SimpleDateFormat("MMM", new Locale("ar"));
            Calendar m = (Calendar) d.clone();
            for (int i = 0; i < 12; i++) {
                buckets.add(0L);
                labels.add(f.format(m.getTime()));
                showLabel.add(true);
                m.add(Calendar.MONTH, 1);
            }
            d.add(Calendar.YEAR, 1);
            to = d.getTimeInMillis();
        }
        return new long[]{from, to};
    }

    private int bucketIndex(long ts, long from) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        if (period == 0) return c.get(Calendar.HOUR_OF_DAY);
        if (period == 1) {
            long diff = startOfDay(ts).getTimeInMillis() - from;
            return (int) (diff / 86400000L);
        }
        if (period == 2) return c.get(Calendar.DAY_OF_MONTH) - 1;
        return c.get(Calendar.MONTH);
    }

    void refresh() {
        if (page == null) return;
        page.removeAllViews();

        // period chips
        LinearLayout chips = Ui.row(a);
        for (int i = 0; i < PERIODS.length; i++) {
            final int idx = i;
            TextView chip = Ui.chip(a, PERIODS[i], i == period);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { period = idx; refresh(); }
            });
            chips.addView(chip);
        }
        HorizontalScrollView hsv = new HorizontalScrollView(a);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.addView(chips);
        page.addView(hsv, Ui.lpW());

        List<Long> buckets = new ArrayList<Long>();
        List<String> labels = new ArrayList<String>();
        List<Boolean> showLabel = new ArrayList<Boolean>();
        long[] r = range(buckets, labels, showLabel);
        List<Db.Sale> sales = a.db.salesBetween(r[0], r[1]);

        long total = 0, cash = 0, debt = 0, profit = 0, knownRev = 0;
        boolean partial = false;
        for (Db.Sale s : sales) {
            total += s.total;
            profit += s.profit;
            knownRev += s.knownCostRevenue;
            if (s.profitPartial) partial = true;
            if ("cash".equals(s.paymentType)) cash += s.total; else debt += s.total;
            int bi = bucketIndex(s.ts, r[0]);
            if (bi >= 0 && bi < buckets.size()) buckets.set(bi, buckets.get(bi) + s.total);
        }
        // previous period total for comparison
        long span = r[1] - r[0];
        long prevTotal = 0;
        for (Db.Sale s : a.db.salesBetween(r[0] - span, r[0])) prevTotal += s.total;

        // hero
        LinearLayout hero = Ui.col(a);
        hero.setBackground(Ui.bg(Ui.INK, 20, a));
        hero.setPadding(Ui.dp(a, 20), Ui.dp(a, 20), Ui.dp(a, 20), Ui.dp(a, 20));
        LinearLayout.LayoutParams hp = Ui.lpW();
        hp.topMargin = Ui.dp(a, 14);
        hero.addView(Ui.text(a, "مبيعات " + PERIODS[period], 13.5f, Ui.semi(), Ui.ON_DARK_MUTED));
        hero.addView(Ui.text(a, Money.fmt(total), 38, Ui.bold(), Ui.PAPER));
        String sub;
        if (prevTotal > 0) {
            long pct = Math.round((total - prevTotal) * 100.0 / prevTotal);
            sub = (pct >= 0 ? "▲ " : "▼ ") + Math.abs(pct) + "% على الفترة اللي قبلها";
        } else if (total > 0) {
            sub = "الفترة اللي قبلها: 0 دج";
        } else {
            sub = "—";
        }
        hero.addView(Ui.text(a, sub, 13.5f, Ui.reg(), Ui.ON_DARK_MUTED));
        page.addView(hero, hp);

        // chart card
        LinearLayout card = Ui.col(a);
        card.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE, 1, 20, a));
        card.setPadding(Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 10));
        LinearLayout.LayoutParams cp = Ui.lpW();
        cp.topMargin = Ui.dp(a, 12);
        String chartTitle = period == 0 ? "بالساعة" : period == 1 ? "باليوم"
                : period == 2 ? "باليوم" : "بالشهر";
        card.addView(Ui.text(a, chartTitle, 14, Ui.bold(), Ui.INK));
        if (total == 0) {
            TextView e = Ui.text(a, "ما كاش بيعات في ذي الفترة", 14, Ui.reg(), Ui.MUTED);
            e.setGravity(Gravity.CENTER);
            e.setPadding(0, Ui.dp(a, 34), 0, Ui.dp(a, 34));
            card.addView(e, Ui.lpW());
        } else {
            BarChart chart = new BarChart(a, buckets, labels, showLabel);
            LinearLayout.LayoutParams chp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 190));
            chp.topMargin = Ui.dp(a, 10);
            card.addView(chart, chp);
        }
        page.addView(card, cp);

        // stat boxes
        LinearLayout stats = Ui.row(a);
        LinearLayout.LayoutParams stp = Ui.lpW();
        stp.topMargin = Ui.dp(a, 12);
        long avg = sales.isEmpty() ? 0 : total / sales.size();
        stats.addView(statBox(String.valueOf(sales.size()), "عدد البيعات"), weightLp(true));
        stats.addView(statBox(Money.fmt(avg), "متوسط البيعة"), weightLp(true));
        stats.addView(statBox(knownRev > 0 ? Money.fmt(profit) : "—",
                partial ? "الربح المعروف" : "الربح"), weightLp(false));
        page.addView(stats, stp);
        if (partial) {
            TextView note = Ui.text(a, "الربح محسوب غير من المنتجات اللي سعر شرائها معروف",
                    12, Ui.reg(), Ui.MUTED);
            LinearLayout.LayoutParams np = Ui.lpW();
            np.topMargin = Ui.dp(a, 6);
            page.addView(note, np);
        }

        // cash vs debt
        page.addView(section("نقدي / على الدين"));
        if (total == 0) {
            page.addView(Ui.emptyState(a, "ما كاش بيعات", ""));
        } else {
            LinearLayout split = Ui.row(a);
            split.setBackground(Ui.bg(Ui.WASH2, 99, a));
            View cashPart = new View(a);
            cashPart.setBackground(Ui.bg(Ui.INK, 99, a));
            LinearLayout.LayoutParams cpl = Ui.lp(0, Ui.dp(a, 14));
            cpl.weight = Math.max(0.001f, (float) cash / total);
            split.addView(cashPart, cpl);
            View debtPart = new View(a);
            LinearLayout.LayoutParams dpl = Ui.lp(0, Ui.dp(a, 14));
            dpl.weight = Math.max(0.001f, (float) debt / total);
            split.addView(debtPart, dpl);
            page.addView(split, Ui.lpW());
            LinearLayout legend = Ui.row(a);
            LinearLayout.LayoutParams lgp = Ui.lpW();
            lgp.topMargin = Ui.dp(a, 8);
            TextView l1 = Ui.text(a, "■ نقدي " + Money.fmt(cash), 13.5f, Ui.semi(), Ui.INK);
            LinearLayout.LayoutParams l1p = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            l1p.weight = 1;
            legend.addView(l1, l1p);
            legend.addView(Ui.text(a, "□ على الدين " + Money.fmt(debt), 13.5f, Ui.semi(), Ui.MUTED));
            page.addView(legend, lgp);
        }

        // top products in period
        page.addView(section("الأكثر مبيعًا — " + PERIODS[period]));
        List<Object[]> top = a.db.topProductsBetween(r[0], r[1], 5);
        if (top.isEmpty()) {
            page.addView(Ui.emptyState(a, "ما كاش بيعات", ""));
        } else {
            for (int i = 0; i < top.size(); i++) {
                Object[] t = top.get(i);
                LinearLayout rowL = Ui.row(a);
                rowL.setPadding(Ui.dp(a, 2), Ui.dp(a, 9), Ui.dp(a, 2), Ui.dp(a, 9));
                rowL.addView(ImageLoader.thumb(a, (String) t[4], (String) t[0], 44));
                LinearLayout info = Ui.col(a);
                LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                ilp.weight = 1; ilp.setMarginStart(Ui.dp(a, 12));
                TextView n = Ui.text(a, (String) t[0], 15, Ui.semi(), Ui.INK);
                n.setMaxLines(1);
                n.setEllipsize(android.text.TextUtils.TruncateAt.END);
                info.addView(n);
                boolean w = (Boolean) t[3];
                info.addView(Ui.text(a, w ? Money.weightLabel((Long) t[1]) : "×" + t[1],
                        13, Ui.reg(), Ui.MUTED));
                rowL.addView(info, ilp);
                rowL.addView(Ui.text(a, Money.fmt((Long) t[2]), 15, Ui.bold(), Ui.INK));
                page.addView(rowL, Ui.lpW());
                if (i < top.size() - 1) page.addView(Ui.hairline(a));
            }
        }

        // daily sales record, grouped by day, newest first
        page.addView(section("سجل البيعات اليومية"));
        List<Db.Sale> all = a.db.salesBetween(0, Long.MAX_VALUE);
        if (all.isEmpty()) {
            page.addView(Ui.emptyState(a, "ما كاش بيعات", ""));
        } else {
            Map<Long, List<Db.Sale>> byDay = new LinkedHashMap<Long, List<Db.Sale>>();
            int shown = 0;
            for (Db.Sale s : all) {
                if (shown >= 300) break;
                long day = startOfDay(s.ts).getTimeInMillis();
                List<Db.Sale> list = byDay.get(day);
                if (list == null) { list = new ArrayList<Db.Sale>(); byDay.put(day, list); }
                list.add(s);
                shown++;
            }
            SimpleDateFormat dayFmt = new SimpleDateFormat("EEEE d MMMM yyyy", new Locale("ar"));
            SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.US);
            for (Map.Entry<Long, List<Db.Sale>> e : byDay.entrySet()) {
                long dayTotal = 0;
                for (Db.Sale s : e.getValue()) dayTotal += s.total;
                LinearLayout dayHead = Ui.row(a);
                dayHead.setBackground(Ui.bg(Ui.WASH, 12, a));
                dayHead.setPadding(Ui.dp(a, 14), Ui.dp(a, 10), Ui.dp(a, 14), Ui.dp(a, 10));
                LinearLayout.LayoutParams dhp = Ui.lpW();
                dhp.topMargin = Ui.dp(a, 14); dhp.bottomMargin = Ui.dp(a, 4);
                TextView dl = Ui.text(a, dayFmt.format(new java.util.Date(e.getKey())),
                        14, Ui.bold(), Ui.INK);
                LinearLayout.LayoutParams dlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.weight = 1;
                dayHead.addView(dl, dlp);
                dayHead.addView(Ui.text(a, Money.fmt(dayTotal), 14, Ui.bold(), Ui.INK));
                page.addView(dayHead, dhp);
                for (final Db.Sale s : e.getValue()) {
                    LinearLayout rowL = Ui.row(a);
                    rowL.setClickable(true);
                    Ui.pressable(rowL);
                    rowL.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) { Receipt.show(a, s.id); }
                    });
                    rowL.setPadding(Ui.dp(a, 6), Ui.dp(a, 11), Ui.dp(a, 6), Ui.dp(a, 11));
                    LinearLayout info = Ui.col(a);
                    LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                    ilp.weight = 1; ilp.setMarginEnd(Ui.dp(a, 12));
                    TextView items = Ui.text(a, s.itemsSummary, 14.5f, Ui.semi(), Ui.INK);
                    items.setMaxLines(1);
                    items.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    info.addView(items);
                    String when = timeFmt.format(new java.util.Date(s.ts))
                            + ("cash".equals(s.paymentType) ? " · نقدي"
                               : " · على دين " + (s.customerName == null ? "" : s.customerName));
                    info.addView(Ui.text(a, when, 12.5f, Ui.reg(), Ui.MUTED));
                    rowL.addView(info, ilp);
                    rowL.addView(Ui.text(a, Money.fmt(s.total), 15, Ui.bold(), Ui.INK));
                    page.addView(rowL, Ui.lpW());
                    page.addView(Ui.hairline(a));
                }
            }
        }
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
        TextView v = Ui.text(a, value, 17, Ui.bold(), Ui.INK);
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

    /** Native mono bar chart: ink bars, max highlighted with value. */
    static class BarChart extends View {
        private final List<Long> values;
        private final List<String> labels;
        private final List<Boolean> showLabel;
        private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barDim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint val = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint axis = new Paint(Paint.ANTI_ALIAS_FLAG);

        BarChart(Context c, List<Long> values, List<String> labels, List<Boolean> showLabel) {
            super(c);
            this.values = values;
            this.labels = labels;
            this.showLabel = showLabel;
            bar.setColor(Ui.INK);
            barDim.setColor(0xFFD8D8D2);
            txt.setColor(Ui.MUTED);
            txt.setTextSize(Ui.dp(c, 10.5f));
            txt.setTypeface(Ui.med());
            txt.setTextAlign(Paint.Align.CENTER);
            val.setColor(Ui.INK);
            val.setTextSize(Ui.dp(c, 11.5f));
            val.setTypeface(Ui.bold());
            val.setTextAlign(Paint.Align.CENTER);
            axis.setColor(Ui.LINE_STRONG);
            axis.setStrokeWidth(Math.max(1, Ui.dp(c, 1)));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int n = values.size();
            if (n == 0) return;
            long max = 0;
            int maxIdx = -1;
            for (int i = 0; i < n; i++) {
                if (values.get(i) > max) { max = values.get(i); maxIdx = i; }
            }
            if (max <= 0) return;
            float w = getWidth(), h = getHeight();
            float labelH = Ui.dp(getContext(), 20);
            float topPad = Ui.dp(getContext(), 22);
            float chartH = h - labelH - topPad;
            float slot = w / n;
            float barW = Math.min(slot * 0.58f, Ui.dp(getContext(), 30));
            float radius = Math.min(barW / 2, Ui.dp(getContext(), 6));
            boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            for (int i = 0; i < n; i++) {
                int pos = rtl ? (n - 1 - i) : i; // time flows right -> left
                float cx = slot * pos + slot / 2;
                float bh = chartH * values.get(i) / (float) max;
                if (values.get(i) > 0) bh = Math.max(bh, Ui.dp(getContext(), 4));
                float bottom = topPad + chartH;
                canvas.drawRoundRect(cx - barW / 2, bottom - bh, cx + barW / 2, bottom,
                        radius, radius, i == maxIdx ? bar : barDim);
                if (i == maxIdx) {
                    canvas.drawText(Money.num(max), cx, bottom - bh - Ui.dp(getContext(), 6), val);
                }
                if (showLabel.get(i)) {
                    canvas.drawText(labels.get(i), cx, h - Ui.dp(getContext(), 4), txt);
                }
            }
            canvas.drawLine(0, topPad + chartH, w, topPad + chartH, axis);
        }
    }
}
