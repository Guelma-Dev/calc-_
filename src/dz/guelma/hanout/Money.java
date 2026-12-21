package dz.guelma.hanout;

import java.text.NumberFormat;
import java.util.Locale;

/** Pure money/weight/debt arithmetic. All money is integer DZD.
 *  Weight items: qty is grams, price/cost are per kilogram. */
public final class Money {
    private Money() {}

    /** Line total in DZD, rounded to nearest dinar. */
    public static long lineTotal(long price, long qty, boolean weightBased) {
        if (!weightBased) return price * qty;
        // price per kg * grams / 1000, rounded half-up
        return (price * qty + 500) / 1000;
    }

    public static long lineCost(long cost, long qty, boolean weightBased) {
        return lineTotal(cost, qty, weightBased);
    }

    /** Profit only when purchase cost is known. Unknown cost (0) is NOT
     *  100% profit — it contributes 0 and is reported as unknown. */
    public static long lineProfit(long price, long cost, long qty, boolean weightBased) {
        if (cost <= 0) return 0;
        return lineTotal(price, qty, weightBased) - lineCost(cost, qty, weightBased);
    }

    public static boolean costKnown(long cost) { return cost > 0; }

    /** Margin percent on selling price; 0 when price is 0. */
    public static int marginPct(long price, long cost) {
        if (price <= 0 || cost <= 0) return 0;
        return (int) Math.round((price - cost) * 100.0 / price);
    }

    /** Change to give back; negative means still owed. */
    public static long change(long tendered, long total) {
        return tendered - total;
    }

    /** True when adding amount would push balance past a positive limit. */
    public static boolean exceedsLimit(long balance, long amount, long limit) {
        return limit > 0 && balance + amount > limit;
    }

    public static boolean isLowStock(long stock, boolean weightBased) {
        return weightBased ? stock <= 1000 : stock <= 5;
    }

    private static final NumberFormat NF = NumberFormat.getIntegerInstance(Locale.US);

    /** "1,250" Latin numerals with thousands separators. */
    public static String num(long v) {
        return NF.format(v);
    }

    /** "1,250 دج" */
    public static String fmt(long v) {
        return NF.format(v) + " دج";
    }

    /** Weight label: 250غ / 1.5كغ / 2كغ */
    public static String weightLabel(long grams) {
        if (grams < 1000) return grams + "غ";
        if (grams % 1000 == 0) return (grams / 1000) + "كغ";
        double kg = grams / 1000.0;
        String s = String.format(Locale.US, "%.2f", kg);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s + "كغ";
    }

    /** Normalize an Algerian phone to international digits for wa.me. */
    public static String waNumber(String phone) {
        if (phone == null) return "";
        String d = phone.replaceAll("[^0-9+]", "");
        if (d.startsWith("+")) d = d.substring(1);
        if (d.startsWith("00")) d = d.substring(2);
        if (d.startsWith("0")) d = "213" + d.substring(1);
        return d;
    }
}
