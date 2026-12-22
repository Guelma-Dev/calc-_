package dz.guelma.hanout;

/** JVM logic test for money/weight/debt arithmetic. Run:
 *  javac -d /tmp/mt src/dz/guelma/hanout/Money.java tests/MoneyTest.java
 *  java -cp /tmp/mt dz.guelma.hanout.MoneyTest */
public class MoneyTest {
    static int passed = 0, failed = 0;
    static void eq(String name, long got, long want) {
        if (got == want) { passed++; }
        else { failed++; System.out.println("FAIL " + name + ": got " + got + " want " + want); }
    }
    static void eqs(String name, String got, String want) {
        if (got.equals(want)) { passed++; }
        else { failed++; System.out.println("FAIL " + name + ": got " + got + " want " + want); }
    }
    static void eqb(String name, boolean got, boolean want) {
        if (got == want) { passed++; }
        else { failed++; System.out.println("FAIL " + name + ": got " + got + " want " + want); }
    }
    public static void main(String[] args) {
        // piece items
        eq("piece total", Money.lineTotal(130, 3, false), 390);
        eq("piece profit", Money.lineProfit(130, 115, 3, false), 45);
        // weight items: price per kg, qty grams, rounded
        eq("500g of 40/kg", Money.lineTotal(40, 500, true), 20);
        eq("250g of 90/kg", Money.lineTotal(90, 250, true), 23); // 22.5 -> 23
        eq("750g of 240/kg", Money.lineTotal(240, 750, true), 180);
        eq("333g of 100/kg", Money.lineTotal(100, 333, true), 33);
        eq("weight profit", Money.lineProfit(240, 200, 500, true), 20);
        // margin
        eq("margin 130/115", Money.marginPct(130, 115), 12);
        eq("margin zero price", Money.marginPct(0, 10), 0);
        // unknown purchase cost is NOT 100% profit
        eq("profit unknown cost", Money.lineProfit(700, 0, 10, false), 0);
        eq("profit unknown cost weight", Money.lineProfit(240, 0, 500, true), 0);
        eq("margin unknown cost", Money.marginPct(700, 0), 0);
        eq("margin loss", Money.marginPct(100, 120), -20);
        // change
        eq("change", Money.change(1000, 640), 360);
        eq("change short", Money.change(500, 640), -140);
        // debt limit
        eqb("exceeds", Money.exceedsLimit(2800, 300, 3000), true);
        eqb("within", Money.exceedsLimit(2000, 300, 3000), false);
        eqb("no limit", Money.exceedsLimit(99999, 300, 0), false);
        eqb("exact limit ok", Money.exceedsLimit(2700, 300, 3000), false);
        // low stock
        eqb("low pieces", Money.isLowStock(5, false), true);
        eqb("ok pieces", Money.isLowStock(6, false), false);
        eqb("low grams", Money.isLowStock(1000, true), true);
        eqb("ok grams", Money.isLowStock(1001, true), false);
        // formatting
        eqs("fmt", Money.fmt(1250), "\u20681,250 دج\u2069");
        eqs("weight 250", Money.weightLabel(250), "\u2068250غ\u2069");
        eqs("weight 1000", Money.weightLabel(1000), "\u20681كغ\u2069");
        eqs("weight 1500", Money.weightLabel(1500), "\u20681.5كغ\u2069");
        eqs("weight 1250", Money.weightLabel(1250), "\u20681.25كغ\u2069");
        // whatsapp number normalization
        eqs("wa local", Money.waNumber("0550 12 34 56"), "213550123456");
        eqs("wa intl", Money.waNumber("+213 661 98 76 54"), "213661987654");
        eqs("wa 00", Money.waNumber("00213661987654"), "213661987654");
        // day-close expected cash: cash sales + debt repayments - refunds - expenses
        eq("expected cash", Money.expectedCash(10000, 2500, 0, 500), 12000);
        eq("expected cash refund", Money.expectedCash(10000, 2500, 1000, 500), 11000);
        eq("expected cash empty", Money.expectedCash(0, 0, 0, 0), 0);
        // backup reminder
        eqb("backup never", Money.backupStale(0, 100000000L), true);
        eqb("backup fresh", Money.backupStale(100000000L, 100000000L + 86400000L), false);
        eqb("backup 7d", Money.backupStale(100000000L, 100000000L + 7L * 86400000L), true);
        System.out.println("MoneyTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
