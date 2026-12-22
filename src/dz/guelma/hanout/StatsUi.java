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

    /** [from, to) for current period; also fills buckets/labels.
     *  Boundaries come from Periods (calendar-aligned). */
    private long[] range(List<Long> buckets, List<String> labels, List<Boolean> showLabel) {
        long now = System.currentTimeMillis();
        long[] r = Periods.range(period, now);
        Calendar d = startOfDay(r[0]);
        if (period == 0) {
            for (int h = 0; h < 24; h++) {
                buckets.add(0L);
                labels.add(String.valueOf(h));
                showLabel.add(h % 4 == 0);
            }
        } else if (period == 1) {
            for (int i = 0; i < 7; i++) {
                buckets.add(0L);
                labels.add(Ui.arabicDate("EEE", d.getTime()));
                showLabel.add(true);
                d.add(Calendar.DAY_OF_MONTH, 1);
            }
        } else if (period == 2) {
            int days = d.getActualMaximum(Calendar.DAY_OF_MONTH);
            for (int i = 1; i <= days; i++) {
                buckets.add(0L);
                labels.add(String.valueOf(i));
                showLabel.add(i == 1 || i % 5 == 0 || i == days);
            }
        } else {
            Calendar m = (Calendar) d.clone();
            for (int i = 0; i < 12; i++) {
                buckets.add(0L);
                labels.add(Ui.arabicDate("MMM", m.getTime()));
                showLabel.add(true);
                m.add(Calendar.MONTH, 1);
            }
        }
        return r;
    }

    private int bucketIndex(long ts, long from) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        if (period == 0) return c.get(Calendar.HOUR_OF_DAY);
        if (period == 1) {
            Calendar f = startOfDay(from);
            for (int i = 0; i < 7; i++) {
                if (startOfDay(ts).getTimeInMillis() == f.getTimeInMillis()) return i;
                f.add(Calendar.DAY_OF_MONTH, 1);
            }
            return -1;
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
        int activeCount = 0;
        boolean partial = false;
        for (Db.Sale s : sales) {
            if (s.cancelled) continue;
            activeCount++;
            total += s.total;
            profit += s.profit;
            knownRev += s.knownCostRevenue;
            if (s.profitPartial) partial = true;
            if ("cash".equals(s.paymentType)) cash += s.total; else debt += s.total;
            int bi = bucketIndex(s.ts, r[0]);
            if (bi >= 0 && bi < buckets.size()) buckets.set(bi, buckets.get(bi) + s.total);
        }
        // Like-for-like comparison: previous calendar period truncated
        // to the same elapsed duration (never partial vs full).
        long now = System.currentTimeMillis();
        long[] prev = Periods.previousLikeForLike(period, r[0], r[1], now);
        long prevTotal = a.db.salesTotalBetween(prev[0], prev[1]);
        long elapsedTotal = a.db.salesTotalBetween(r[0],
                Periods.elapsedEnd(r[0], r[1], now));
        long collections = a.db.debtPaymentsBetween(r[0], r[1]);

        // hero
        LinearLayout hero = Ui.hero(a);
        LinearLayout.LayoutParams hp = Ui.lpW();
        hp.topMargin = Ui.dp(a, 14);
        hero.addView(Ui.text(a, "مبيعات " + PERIODS[period], 13.5f, Ui.semi(), Ui.ON_DARK_MUTED));
        hero.addView(Ui.heroValue(a, Money.fmt(total)));
        String sub;
        if (prevTotal > 0) {
            long diff = elapsedTotal - prevTotal;
            long pct = Math.round(diff * 100.0 / prevTotal);
            String arrow = diff > 0 ? "▲ " : diff < 0 ? "▼ " : "";
            sub = Money.iso(arrow + Math.abs(pct) + "%")
                    + " على نفس المدة من الفترة اللي قبلها";
        } else if (elapsedTotal > 0) {
            sub = "نفس المدة من الفترة اللي قبلها: " + Money.fmt(0);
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
        long avg = activeCount == 0 ? 0 : Math.round((double) total / activeCount);
        stats.addView(statBox(String.valueOf(activeCount), "عدد البيعات"), weightLp(true));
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

        // cash vs debt sales + debt collections (real cash received)
        page.addView(section("نقدي / على الدين"));
        if (total == 0 && collections == 0) {
            page.addView(Ui.emptyState(a, "ما كاش بيعات", ""));
        } else if (total == 0) {
            page.addView(Ui.emptyState(a, "خلاص ديون " + Money.fmt(collections), ""));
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
            TextView l1 = Ui.text(a, "■ بيعات نقدية " + Money.fmt(cash), 13.5f, Ui.semi(), Ui.INK);
            LinearLayout.LayoutParams l1p = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            l1p.weight = 1;
            legend.addView(l1, l1p);
            legend.addView(Ui.text(a, "□ بيعات على الدين " + Money.fmt(debt), 13.5f, Ui.semi(), Ui.MUTED));
            page.addView(legend, lgp);
            LinearLayout coll = Ui.row(a);
            LinearLayout.LayoutParams clp = Ui.lpW();
            clp.topMargin = Ui.dp(a, 10);
            TextView collLbl = Ui.text(a, "خلاص ديون في الفترة", 13.5f, Ui.semi(), Ui.INK2);
            LinearLayout.LayoutParams cllp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            cllp.weight = 1;
            coll.addView(collLbl, cllp);
            coll.addView(Ui.text(a, Money.fmt(collections), 13.5f, Ui.bold(), Ui.INK));
            page.addView(coll, clp);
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
                info.addView(Ui.text(a, w ? Money.weightLabel((Long) t[1])
                        : "×" + Money.iso(String.valueOf(t[1])),
                        13, Ui.reg(), Ui.MUTED));
                rowL.addView(info, ilp);
                rowL.addView(Ui.text(a, Money.fmt((Long) t[2]), 15, Ui.bold(), Ui.INK));
                page.addView(rowL, Ui.lpW());
                if (i < top.size() - 1) page.addView(Ui.hairline(a));
            }
        }

        // Daily sales record, grouped by day, newest first. The SQL
        // limit is declared on screen when older sales are cut, and
        // each day header is the true SQL day total, never the sum of
        // only the shown rows.
        page.addView(section("سجل البيعات اليومية"));
        final int HISTORY_LIMIT = 300;
        List<Db.Sale> fetched = a.db.salesBetweenLimit(0, Long.MAX_VALUE,
                HISTORY_LIMIT + 1);
        boolean truncated = fetched.size() > HISTORY_LIMIT;
        List<Db.Sale> all = truncated
                ? fetched.subList(0, HISTORY_LIMIT) : fetched;
        if (all.isEmpty()) {
            page.addView(Ui.emptyState(a, "ما كاش بيعات", ""));
        } else {
            if (truncated) {
                TextView note = Ui.text(a,
                        "آخر " + Money.iso(String.valueOf(HISTORY_LIMIT)) + " بيعة برك",
                        12.5f, Ui.semi(), Ui.MUTED);
                LinearLayout.LayoutParams nlp = Ui.lpW();
                nlp.bottomMargin = Ui.dp(a, 4);
                page.addView(note, nlp);
            }
            Map<Long, List<Db.Sale>> byDay = new LinkedHashMap<Long, List<Db.Sale>>();
            for (Db.Sale s : all) {
                long day = startOfDay(s.ts).getTimeInMillis();
                List<Db.Sale> list = byDay.get(day);
                if (list == null) { list = new ArrayList<Db.Sale>(); byDay.put(day, list); }
                list.add(s);
            }
            SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.US);
            for (Map.Entry<Long, List<Db.Sale>> e : byDay.entrySet()) {
                Calendar nextDay = startOfDay(e.getKey());
                nextDay.add(Calendar.DAY_OF_MONTH, 1);
                long dayTotal = a.db.salesTotalBetween(e.getKey(),
                        nextDay.getTimeInMillis());
                LinearLayout dayHead = Ui.row(a);
                dayHead.setBackground(Ui.bg(Ui.WASH, 12, a));
                dayHead.setPadding(Ui.dp(a, 14), Ui.dp(a, 10), Ui.dp(a, 14), Ui.dp(a, 10));
                LinearLayout.LayoutParams dhp = Ui.lpW();
                dhp.topMargin = Ui.dp(a, 14); dhp.bottomMargin = Ui.dp(a, 4);
                TextView dl = Ui.text(a, Ui.arabicDate("EEEE d MMMM yyyy",
                        new java.util.Date(e.getKey())), 14, Ui.bold(), Ui.INK);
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
                    String when = Money.iso(timeFmt.format(new java.util.Date(s.ts)))
                            + (s.cancelled ? " · ملغاة" : "")
                            + ("cash".equals(s.paymentType) ? " · نقدي"
                               : " · على دين " + Money.iso(
                                       s.customerName == null ? "" : s.customerName));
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
        return Ui.statBox(a, value, label);
    }

    private TextView section(String title) { return Ui.section(a, title); }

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
            barDim.setColor(0xFF8F8F89); // >=3:1, bars read as bars
            txt.setColor(Ui.MUTED);
            txt.setTextSize(android.util.TypedValue.applyDimension(
                    android.util.TypedValue.COMPLEX_UNIT_SP, 11,
                    c.getResources().getDisplayMetrics()));
            txt.setTypeface(Ui.med());
            txt.setTextAlign(Paint.Align.CENTER);
            val.setColor(Ui.INK);
            val.setTextSize(android.util.TypedValue.applyDimension(
                    android.util.TypedValue.COMPLEX_UNIT_SP, 11,
                    c.getResources().getDisplayMetrics()));
            val.setTypeface(Ui.bold());
            val.setTextAlign(Paint.Align.CENTER);
            axis.setColor(Ui.INK2);
            axis.setStrokeWidth(Math.max(1, Ui.dp(c, 1.5f)));
            long sum = 0, mx = 0;
            for (Long v : values) { sum += v; if (v > mx) mx = v; }
            setContentDescription("رسم المبيعات: المجموع " + Money.fmt(sum)
                    + "، الأعلى " + Money.fmt(mx));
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
                if (values.get(i) > 0) {
                    // value on every bar; compact when slots are narrow
                    String v = slot < Ui.dp(getContext(), 34)
                            && values.get(i) >= 1000
                            ? Money.num(Math.round(values.get(i) / 1000.0)) + "k"
                            : Money.num(values.get(i));
                    val.setColor(i == maxIdx ? Ui.INK : Ui.INK2);
                    canvas.drawText(v, cx, bottom - bh - Ui.dp(getContext(), 5), val);
                }
                if (showLabel.get(i)) {
                    canvas.drawText(labels.get(i), cx, h - Ui.dp(getContext(), 4), txt);
                }
            }
            canvas.drawLine(0, topPad + chartH, w, topPad + chartH, axis);
            // max gridline so bar heights have a reference
            Paint grid = new Paint(axis);
            grid.setColor(Ui.LINE_STRONG);
            grid.setStrokeWidth(Math.max(1, Ui.dp(getContext(), 1)));
            canvas.drawLine(0, topPad, w, topPad, grid);
        }
    }
}
