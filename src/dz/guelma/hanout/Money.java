package dz.guelma.hanout;

import java.text.NumberFormat;
import java.util.Locale;

/** Pure money/weight/debt arithmetic. All money is integer DZD.
 *  Weight items: qty is grams, price/cost are per kilogram. */
public final class Money {
    private Money() {}

    // ---------- input bounds (Phase C) ----------
    // Generous for a grocery, far below long overflow: an extra zero
    // typed by mistake is refused instead of recorded as real money.
    public static final long MAX_PRICE = 10000000L;      // DZD / piece or kg
    public static final long MAX_AMOUNT = 100000000L;    // payment / sale total
    public static final long MAX_QTY_PIECES = 100000L;   // per cart line
    public static final long MAX_QTY_GRAMS = 1000000L;   // 1 t per cart line
    public static final long MAX_STOCK_PIECES = 1000000L;
    public static final long MAX_STOCK_GRAMS = 100000000L; // 100 t
    public static final int MAX_CART_LINES = 200;
    public static final int MAX_NAME_LEN = 120;

    public static boolean validPrice(long v) { return v > 0 && v <= MAX_PRICE; }
    /** Cost 0 = unknown (allowed); negative / absurd is not. */
    public static boolean validCost(long v) { return v >= 0 && v <= MAX_PRICE; }
    public static boolean validAmount(long v) { return v > 0 && v <= MAX_AMOUNT; }
    public static boolean validLimit(long v) { return v >= 0 && v <= MAX_AMOUNT; }
    public static boolean validQty(long qty, boolean weightBased) {
        return qty > 0 && qty <= (weightBased ? MAX_QTY_GRAMS : MAX_QTY_PIECES);
    }
    /** Tracked stock may be negative (sold past the count) but bounded. */
    public static boolean validStock(long stock, boolean weightBased) {
        long cap = weightBased ? MAX_STOCK_GRAMS : MAX_STOCK_PIECES;
        return stock >= -cap && stock <= cap;
    }
    public static boolean validName(String s) {
        return s != null && !s.trim().isEmpty()
                && s.trim().length() <= MAX_NAME_LEN;
    }

    /** Strict integer text: Arabic-Indic digits folded, spaces ignored,
     *  optional leading '-'. Decimals / exponents / commas are NOT
     *  silently reinterpreted ("1,5" must not become 15, "1e9" not a
     *  price). Null when invalid or absurdly long. */
    public static Long parseLongText(String text) {
        if (text == null) return null;
        String t = Barcodes.foldDigits(text).trim().replace(" ", "");
        if (t.isEmpty()) return null;
        boolean neg = t.startsWith("-");
        if (neg || t.startsWith("+")) t = t.substring(1);
        if (t.isEmpty() || t.length() > 12 || !Barcodes.allDigits(t)) return null;
        long v = Long.parseLong(t);
        return neg ? -v : v;
    }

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

    /** Drawer cash expected at day close: cash sales + debt repayments
     *  received today − cash refunds − expenses/withdrawal. */
    public static long expectedCash(long cashSales, long debtPayments,
                                    long cashRefunds, long expenses) {
        return cashSales + debtPayments - cashRefunds - expenses;
    }

    /** Backup reminder: never backed up, or last manual backup >= 7 days. */
    public static boolean backupStale(long lastBackupTs, long now) {
        return lastBackupTs <= 0 || now - lastBackupTs >= 7L * 86400000L;
    }

    /** True when adding amount would push balance past a positive limit. */
    public static boolean exceedsLimit(long balance, long amount, long limit) {
        return limit > 0 && balance + amount > limit;
    }

    public static boolean isLowStock(long stock, boolean weightBased) {
        return weightBased ? stock <= 1000 : stock <= 5;
    }

    /** Low-stock alerts only for products whose stock is actually
     *  tracked. Untracked stock (never counted) must never alert. */
    public static boolean isLowStock(long stock, boolean weightBased, boolean tracked) {
        return tracked && isLowStock(stock, weightBased);
    }

    /** Bidi isolate (FSI..PDI): a mixed-direction run (amount, weight,
     *  Latin name) keeps its internal order inside Arabic text. */
    public static String iso(String s) {
        return "\u2068" + (s == null ? "" : s) + "\u2069";
    }

    /** Stock form conversion: stored grams shown as kg text.
     *  10000 -> "10", 1234 -> "1.234", 500 -> "0.5", -1500 -> "-1.5". */
    public static String gramsToKgText(long grams) {
        long a = Math.abs(grams);
        String whole = String.valueOf(a / 1000);
        long frac = a % 1000;
        String out = whole;
        if (frac != 0) {
            String f = String.format(Locale.US, "%03d", frac);
            while (f.endsWith("0")) f = f.substring(0, f.length() - 1);
            out = whole + "." + f;
        }
        return grams < 0 ? "-" + out : out;
    }

    /** Kg text typed by the owner -> grams. Accepts "10", "1.5", "1,5"
     *  (comma decimal), Arabic-Indic digits. Null when invalid or absurd
     *  (>100 t) — typing 10 in a kg field can never become 10 g. */
    public static Long kgTextToGrams(String text) {
        if (text == null) return null;
        String t = Barcodes.foldDigits(text).trim().replace(" ", "");
        if (t.isEmpty()) return null;
        boolean neg = t.startsWith("-");
        if (neg || t.startsWith("+")) t = t.substring(1);
        t = t.replace(',', '.');
        int dot = t.indexOf('.');
        String whole = dot < 0 ? t : t.substring(0, dot);
        String frac = dot < 0 ? "" : t.substring(dot + 1);
        if (whole.isEmpty() && frac.isEmpty()) return null;
        if (!whole.isEmpty() && !Barcodes.allDigits(whole)) return null;
        if (!frac.isEmpty() && !Barcodes.allDigits(frac)) return null;
        if (whole.length() > 6) return null; // >999999 kg: typo, not stock
        long kg = whole.isEmpty() ? 0 : Long.parseLong(whole);
        long grams = kg * 1000;
        if (!frac.isEmpty()) {
            String f3 = (frac + "000").substring(0, 3);
            grams += Long.parseLong(f3);
            if (frac.length() > 3 && frac.charAt(3) >= '5') grams += 1;
        }
        if (grams > 100000000L) return null;
        return neg ? -grams : grams;
    }

    private static final NumberFormat NF = NumberFormat.getIntegerInstance(Locale.US);

    /** "1,250" Latin numerals with thousands separators. */
    public static String num(long v) {
        return NF.format(v);
    }

    /** "1,250 دج", bidi-isolated so the amount never flips inside
     *  an Arabic sentence. Latin numerals everywhere. */
    public static String fmt(long v) {
        return iso(NF.format(v) + " دج");
    }

    /** "90 دج/كغ" as one isolated run (the slash must not flip). */
    public static String fmtPerKg(long pricePerKg) {
        return iso(NF.format(pricePerKg) + " دج/كغ");
    }

    /** Exact weight label: 250غ / 1.5كغ / 1.234كغ / 2كغ. Never rounds
     *  to the nearest 10 g — the invoice must show the real grams. */
    public static String weightLabel(long grams) {
        long a = Math.abs(grams);
        String s = a < 1000 ? a + "غ" : gramsToKgText(a) + "كغ";
        return iso((grams < 0 ? "-" : "") + s);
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

    // ---------- Phase D: avatar / debt age / expiry / stale ----------
    /** Avatar letter: skips the definite article «ال» (الحاجة -> ح,
     *  not ا), codepoint-safe (emoji names), Latin upper-cased. */
    public static String avatarLetter(String name) {
        if (name == null) return "؟";
        String t = name.trim();
        if (t.isEmpty()) return "؟";
        if (t.startsWith("ال") && t.length() > 2
                && !Character.isWhitespace(t.charAt(2))) {
            t = t.substring(2);
        } else if (t.startsWith("ٱل") && t.length() > 2) {
            t = t.substring(2);
        }
        int cp = t.codePointAt(0);
        String letter = new String(Character.toChars(cp));
        return letter.toUpperCase(Locale.ROOT);
    }

    /** Oldest still-unpaid charge timestamp, FIFO: payments settle the
     *  oldest charges first. Entries must be oldest-first; amounts > 0.
     *  0 when nothing is owed (settled or in credit). Reversals are
     *  ordinary opposite entries here, so a reversed charge cancels. */
    public static long oldestUnpaidTs(long[] ts, long[] amounts,
                                      boolean[] isCharge) {
        if (ts == null || amounts == null || isCharge == null) return 0;
        java.util.ArrayDeque<long[]> open =
                new java.util.ArrayDeque<long[]>(); // [ts, remaining]
        long credit = 0;
        for (int i = 0; i < ts.length; i++) {
            if (amounts[i] <= 0) continue;
            if (isCharge[i]) {
                long amt = amounts[i];
                if (credit > 0) {
                    long use = Math.min(credit, amt);
                    credit -= use; amt -= use;
                }
                if (amt > 0) open.addLast(new long[]{ts[i], amt});
            } else {
                long pay = amounts[i];
                while (pay > 0 && !open.isEmpty()) {
                    long[] head = open.peekFirst();
                    long use = Math.min(pay, head[1]);
                    head[1] -= use; pay -= use;
                    if (head[1] <= 0) open.pollFirst();
                }
                credit += pay;
            }
        }
        return open.isEmpty() ? 0 : open.peekFirst()[0];
    }

    public static long debtAgeDays(long oldestTs, long now) {
        if (oldestTs <= 0 || now <= oldestTs) return 0;
        return (now - oldestTs) / 86400000L;
    }

    /** Terse age: اليوم / أمس / «منذ N يوم» / «منذ N شهر». */
    public static String debtAgeLabel(long oldestTs, long now) {
        long d = debtAgeDays(oldestTs, now);
        if (d <= 0) return "اليوم";
        if (d == 1) return "أمس";
        if (d < 30) return "منذ " + iso(String.valueOf(d)) + " يوم";
        long months = d / 30;
        return "منذ " + iso(String.valueOf(months))
                + (months == 1 ? " شهر" : " شهور");
    }

    /** -1 expired, 1 expires within 30 days, 0 none/far. */
    public static int expiryState(long expiryTs, long now) {
        if (expiryTs <= 0) return 0;
        if (expiryTs < now) return -1;
        return expiryTs - now <= 30L * 86400000L ? 1 : 0;
    }

    /** No sale for 30+ days (or never sold): stale on the shelf. */
    public static boolean isStale(long lastSaleTs, long now) {
        return lastSaleTs <= 0 || now - lastSaleTs >= 30L * 86400000L;
    }
}
