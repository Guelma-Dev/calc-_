package dz.guelma.hanout;

import java.util.Calendar;
import java.util.List;

/** Phase B pure logic: kg conversion, exact weight, GTIN validation,
 *  scanner re-arm gate, like-for-like periods, A4 pagination.
 *  Run: javac -d /tmp/pb src/dz/guelma/hanout/{Money,Barcodes,ScanLogic,Periods,PdfPages}.java tests/PhaseBLogicTest.java
 *       java -cp /tmp/pb dz.guelma.hanout.PhaseBLogicTest */
public class PhaseBLogicTest {
    static int passed = 0, failed = 0;
    static void ok(String n, boolean c) {
        if (c) passed++; else { failed++; System.out.println("FAIL " + n); }
    }
    static void eq(String n, long got, long want) {
        if (got == want) passed++;
        else { failed++; System.out.println("FAIL " + n + ": got " + got + " want " + want); }
    }
    static void eqs(String n, String got, String want) {
        if (want.equals(got)) passed++;
        else { failed++; System.out.println("FAIL " + n + ": got [" + got + "] want [" + want + "]"); }
    }
    static long ts(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(y, mo - 1, d, h, mi, 0);
        return c.getTimeInMillis();
    }

    public static void main(String[] args) {
        // --- weight form conversion: 10 in a kg field is 10 kg, never 10 g
        eq("10kg", Money.kgTextToGrams("10"), 10000);
        eq("1.5kg", Money.kgTextToGrams("1.5"), 1500);
        eq("1,5kg comma", Money.kgTextToGrams("1,5"), 1500);
        eq("0.25kg", Money.kgTextToGrams("0.25"), 250);
        eq("1.234kg", Money.kgTextToGrams("1.234"), 1234);
        eq("arabic digits kg", Money.kgTextToGrams("١٠"), 10000);
        eq("negative kg", Money.kgTextToGrams("-1.5"), -1500);
        ok("kg garbage null", Money.kgTextToGrams("abc") == null);
        ok("kg empty null", Money.kgTextToGrams("") == null);
        ok("kg absurd null", Money.kgTextToGrams("9999999") == null);
        eqs("grams->10", Money.gramsToKgText(10000), "10");
        eqs("grams->1.234", Money.gramsToKgText(1234), "1.234");
        eqs("grams->0.5", Money.gramsToKgText(500), "0.5");
        eqs("grams->-1.5", Money.gramsToKgText(-1500), "-1.5");
        eq("roundtrip", Money.kgTextToGrams(Money.gramsToKgText(1234)), 1234);
        // exact weight label (no nearest-10g rounding)
        eqs("label 1234 exact", Money.weightLabel(1234), "⁨1.234كغ⁩");
        eqs("label 1001 exact", Money.weightLabel(1001), "⁨1.001كغ⁩");
        eqs("label negative", Money.weightLabel(-1500), "⁨-1.5كغ⁩");
        // untracked never alerts
        ok("untracked no low", !Money.isLowStock(0, false, false));
        ok("tracked low", Money.isLowStock(0, false, true));
        ok("untracked weight no low", !Money.isLowStock(0, true, false));
        // bidi isolation + per-kg
        eqs("fmtPerKg", Money.fmtPerKg(90), "⁨90 دج/كغ⁩");
        ok("iso wraps", Money.iso("x").startsWith("⁨") && Money.iso("x").endsWith("⁩"));

        // --- GTIN check digit (6130433000200 is a real seed barcode)
        ok("ean13 valid", Barcodes.isValidGtin("6130433000200"));
        ok("ean13 one digit wrong", !Barcodes.isValidGtin("6130433000201"));
        ok("ean13 typo middle", !Barcodes.isValidGtin("6130433001200"));
        ok("ean8 valid", Barcodes.isValidGtin("96385074"));
        ok("ean8 invalid", !Barcodes.isValidGtin("96385075"));
        ok("upc-a valid", Barcodes.isValidGtin("012345678905"));
        ok("upc-e valid", Barcodes.isValidGtin("01234565"));
        ok("gtin14 valid", Barcodes.isValidGtin("06130433000200"));
        ok("short not gtin", !Barcodes.isValidGtin("123"));
        ok("manual bad gtin rejected", !Barcodes.manualCodeAcceptable("6130433000201", false));
        ok("manual good gtin ok", Barcodes.manualCodeAcceptable("6130433000200", false));
        ok("manual internal existing ok", Barcodes.manualCodeAcceptable("123", true));
        ok("manual internal unknown rejected", !Barcodes.manualCodeAcceptable("123", false));
        ok("manual empty rejected", !Barcodes.manualCodeAcceptable("", true));

        // --- scanner gate: held product added once, re-arm after leaving
        ScanLogic.Gate g = new ScanLogic.Gate();
        ok("gate fresh accepts", g.mayAccept("A"));
        g.block("A");
        ok("gate held blocked", !g.mayAccept("A"));
        g.noteSeen("A"); g.noteSeen("A");
        ok("gate still held after sightings", !g.mayAccept("A"));
        g.noteAbsent(); g.noteAbsent();
        ok("gate 2 absent not enough", !g.mayAccept("A"));
        g.noteSeen("A"); // flicker back into frame resets absence
        g.noteAbsent(); g.noteAbsent();
        ok("gate flicker resets", !g.mayAccept("A"));
        g.noteAbsent();
        ok("gate re-armed after leaving", g.mayAccept("A"));
        ok("gate other code always", g.mayAccept("B"));
        g.block("B");
        g.noteSeen("A"); g.noteSeen("A"); g.noteSeen("A");
        ok("gate different code counts as absent", g.mayAccept("B"));

        // --- periods: like-for-like, calendar-aligned
        long now = ts(2026, 12, 2, 12, 0); // Dec 2 noon
        long[] r = Periods.range(Periods.MONTH, now);
        eq("month from Dec1", r[0], ts(2026, 12, 1, 0, 0));
        eq("month to Jan1", r[1], ts(2027, 1, 1, 0, 0));
        long[] prev = Periods.previousLikeForLike(Periods.MONTH, r[0], r[1], now);
        eq("prev month from Nov1", prev[0], ts(2026, 11, 1, 0, 0));
        eq("prev month same elapsed (1.5d)", prev[1], ts(2026, 11, 2, 12, 0));
        // Dec (31d) previous is November, not Oct31+November
        now = ts(2026, 12, 31, 23, 0);
        r = Periods.range(Periods.MONTH, now);
        prev = Periods.previousLikeForLike(Periods.MONTH, r[0], r[1], now);
        eq("dec prev from Nov1", prev[0], ts(2026, 11, 1, 0, 0));
        eq("dec prev capped at Dec1", prev[1], ts(2026, 12, 1, 0, 0));
        // Feb previous is January aligned
        now = ts(2026, 2, 10, 10, 0);
        r = Periods.range(Periods.MONTH, now);
        prev = Periods.previousLikeForLike(Periods.MONTH, r[0], r[1], now);
        eq("feb prev from Jan1", prev[0], ts(2026, 1, 1, 0, 0));
        eq("feb prev elapsed", prev[1], ts(2026, 1, 10, 10, 0));
        // day: noon vs yesterday morning only
        now = ts(2026, 12, 22, 12, 0);
        r = Periods.range(Periods.DAY, now);
        prev = Periods.previousLikeForLike(Periods.DAY, r[0], r[1], now);
        eq("day prev from", prev[0], ts(2026, 12, 21, 0, 0));
        eq("day prev to noon", prev[1], ts(2026, 12, 21, 12, 0));
        // week: rolling 7d, previous 7d same elapsed
        r = Periods.range(Periods.WEEK, now);
        eq("week from Dec16", r[0], ts(2026, 12, 16, 0, 0));
        prev = Periods.previousLikeForLike(Periods.WEEK, r[0], r[1], now);
        eq("week prev from Dec9", prev[0], ts(2026, 12, 9, 0, 0));
        eq("week prev elapsed", prev[1], ts(2026, 12, 15, 12, 0));
        // year: Jan 15 vs last Jan 1..15, not full last year
        now = ts(2027, 1, 15, 9, 0);
        r = Periods.range(Periods.YEAR, now);
        prev = Periods.previousLikeForLike(Periods.YEAR, r[0], r[1], now);
        eq("year prev from", prev[0], ts(2026, 1, 1, 0, 0));
        eq("year prev elapsed", prev[1], ts(2026, 1, 15, 9, 0));
        // elapsed end clamps future
        eq("elapsedEnd future", Periods.elapsedEnd(100, 200, 999), 200);
        eq("elapsedEnd now", Periods.elapsedEnd(100, 200, 150), 150);

        // --- PDF pagination
        List<int[]> one = PdfPages.pack(new int[]{50, 50, 50}, 100, 80, 842);
        ok("pdf one page", one.size() == 1 && one.get(0)[0] == 0 && one.get(0)[1] == 3);
        int[] many = new int[50];
        for (int i = 0; i < many.length; i++) many[i] = 54;
        List<int[]> pages = PdfPages.pack(many, 120, 100, 842);
        ok("pdf 50 items multi-page", pages.size() > 1);
        int covered = 0;
        boolean contiguous = true;
        for (int i = 0; i < pages.size(); i++) {
            if (pages.get(i)[0] != covered) contiguous = false;
            covered = pages.get(i)[1];
            int used = 0;
            for (int j = pages.get(i)[0]; j < pages.get(i)[1]; j++) used += many[j];
            ok("pdf page " + i + " fits", used + 120 <= 842
                    || pages.get(i)[1] - pages.get(i)[0] == 1);
        }
        ok("pdf contiguous full cover", contiguous && covered == 50);
        int[] last = pages.get(pages.size() - 1);
        int lastUsed = 0;
        for (int j = last[0]; j < last[1]; j++) lastUsed += many[j];
        ok("pdf footer fits last page", lastUsed + 100 + 120 <= 842);
        List<int[]> empty = PdfPages.pack(new int[0], 100, 80, 842);
        ok("pdf empty one page", empty.size() == 1);
        List<int[]> huge = PdfPages.pack(new int[]{2000, 50}, 100, 80, 842);
        ok("pdf huge row own page", huge.size() == 2 && huge.get(0)[1] == 1);

        System.out.println("PhaseBLogicTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
