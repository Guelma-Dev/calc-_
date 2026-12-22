package dz.guelma.hanout;

import java.io.FileInputStream;
import java.util.List;

/** Phase D pure logic: catalog Arabic aliases / 613 boost / quantity
 *  indexing / identical-row grouping, avatar letter, debt-age FIFO,
 *  expiry/stale labels. Run:
 *  javac -encoding UTF-8 -d /tmp/pd src/dz/guelma/hanout/{Money,Barcodes,
 *    Catalog,JsonMini,UpdateCheck}.java tests/PhaseDLogicTest.java
 *  java -cp /tmp/pd dz.guelma.hanout.PhaseDLogicTest assets/catalog-off.json.gz */
public class PhaseDLogicTest {
    static int passed = 0, failed = 0;
    static void ok(String n, boolean c) {
        if (c) passed++; else { failed++; System.out.println("FAIL " + n); }
    }

    static Catalog.Entry entry(String barcode, String name, String brand,
                               String cat, String qty, String photo) {
        Catalog.Entry e = new Catalog.Entry();
        e.barcode = barcode; e.name = name; e.brand = brand;
        e.category = cat; e.quantity = qty; e.photo = photo;
        e.finishNorm();
        return e;
    }

    public static void main(String[] args) throws Exception {
        // ---- aliases both directions ----
        List<Catalog.Entry> all = new java.util.ArrayList<Catalog.Entry>();
        all.add(entry("6130000000017", "Lait Candia", "Candia", "حليب", "1 L", "x"));
        all.add(entry("6110000000024", "Lait", "Autre", "حليب", "1 L", ""));
        all.add(entry("6130000000031", "حليب صومام", "Soummam", "حليب", "500 g", "x"));
        all.add(entry("6190000000048", "Sucre", "", "سكر", "1 kg", ""));
        all.add(entry("6130000000055", "Yaourt nature", "Soummam", "زبادي", "125 g", "x"));
        ok("arabic brand finds latin", !Catalog.searchIn(all, "كانديا", 50).isEmpty()
                && Catalog.searchIn(all, "كانديا", 50).get(0).barcode
                        .equals("6130000000017"));
        ok("latin finds arabic name", !Catalog.searchIn(all, "soummam", 50).isEmpty());
        ok("arabic soummam", Catalog.searchIn(all, "صومام", 50).size() >= 2);
        ok("mixed حليب كانديا", Catalog.searchIn(all, "حليب كانديا", 50).size() == 1);
        ok("فرماج alias", Catalog.searchIn(
                java.util.Collections.singletonList(
                        entry("6130000000062", "Fromage fondu", "", "أجبان", "200 g", "")),
                "فرماج", 50).size() == 1);

        // ---- quantity indexing ----
        ok("qty 1l", Catalog.searchIn(all, "candia 1l", 50).size() == 1);
        ok("qty 1 لتر", Catalog.searchIn(all, "كانديا 1 لتر", 50).size() == 1);
        ok("qty 1000ml equiv", Catalog.searchIn(all, "candia 1000ml", 50).size() == 1);
        ok("qty sucre 1kg", Catalog.searchIn(all, "sucre 1kg", 50).size() == 1);
        ok("qty سكر 1kg", Catalog.searchIn(all, "سكر 1kg", 50).size() == 1);
        ok("qty 0.5kg equiv", Catalog.searchIn(all, "صومام 0.5kg", 50).size() == 1);
        ok("qty forms multipack", Catalog.quantityForms("6 x 320 ml")
                .contains("320ml"));
        ok("qty forms comma", Catalog.quantityForms("1,36 kg").contains("1.36kg"));
        ok("qty forms junk", Catalog.quantityForms("Unknown").isEmpty());

        // ---- 613 boost + completeness ----
        List<Catalog.Entry> lait = Catalog.searchIn(all, "lait", 50);
        ok("613 first for lait", lait.get(0).barcode.startsWith("613"));
        ok("digit query barcode first",
                Catalog.searchIn(all, "613", 50).get(0).barcode.startsWith("613"));

        // ---- grouping identical rows ----
        List<Catalog.Entry> dup = new java.util.ArrayList<Catalog.Entry>();
        for (int i = 0; i < 5; i++)
            dup.add(entry("61100000001" + i + "0", "Pepsi", "Pepsi",
                    "مشروبات غازية", "", ""));
        dup.add(entry("6130000000093", "Pepsi", "Pepsi", "مشروبات غازية", "", "x"));
        dup.add(entry("6130000000109", "Pepsi Max", "Pepsi", "مشروبات غازية", "", ""));
        List<Catalog.Entry> grouped = Catalog.searchIn(dup, "pepsi", 50);
        ok("identical grouped to one", grouped.size() == 2);
        ok("group representative is 613",
                grouped.get(0).barcode.equals("6130000000093"));
        ok("groupCount counts all", grouped.get(0).groupCount == 6);

        // ---- avatar letter beyond «ال» ----
        ok("avatar الحاجة", Money.avatarLetter("الحاجة").equals("ح"));
        ok("avatar الأمين", Money.avatarLetter("الأمين").equals("أ"));
        ok("avatar plain", Money.avatarLetter("محمد").equals("م"));
        ok("avatar latin upper", Money.avatarLetter("amine").equals("A"));
        ok("avatar ال alone kept", Money.avatarLetter("ال").equals("ا"));
        ok("avatar empty", Money.avatarLetter("  ").equals("؟"));
        ok("avatar emoji codepoint",
                Money.avatarLetter("😀محمد").equals("😀"));

        // ---- debt age FIFO ----
        long day = 86400000L;
        long now = 100 * day;
        // charge 1000 @10d ago, charge 500 @2d ago, pay 1200 -> oldest
        // remaining is the 2d charge (300 left)
        long[] ts = {now - 10 * day, now - 2 * day, now - day};
        long[] amt = {1000, 500, 1200};
        boolean[] charge = {true, true, false};
        ok("fifo oldest remaining",
                Money.oldestUnpaidTs(ts, amt, charge) == now - 2 * day);
        ok("age days", Money.debtAgeDays(now - 2 * day, now) == 2);
        // partial pay leaves oldest alive
        amt[2] = 400;
        ok("fifo partial", Money.oldestUnpaidTs(ts, amt, charge) == now - 10 * day);
        // fully paid / credit
        amt[2] = 2000;
        ok("fifo settled", Money.oldestUnpaidTs(ts, amt, charge) == 0);
        ok("age label today", Money.debtAgeLabel(now, now).equals("اليوم"));
        ok("age label days", Money.debtAgeLabel(now - 5 * day, now).contains("5"));

        // ---- expiry / stale helpers ----
        ok("expiry past", Money.expiryState(now - day, now) == -1);
        ok("expiry near", Money.expiryState(now + 10 * day, now) == 1);
        ok("expiry far", Money.expiryState(now + 90 * day, now) == 0);
        ok("expiry none", Money.expiryState(0, now) == 0);
        ok("stale 31d", Money.isStale(now - 31 * day, now));
        ok("stale never", Money.isStale(0, now));
        ok("not stale 5d", !Money.isStale(now - 5 * day, now));

        // ---- real catalog asset ----
        if (args.length > 0) {
            int n = Catalog.loadGzip(new FileInputStream(args[0]));
            ok("real catalog count", n == 29171);
            List<Catalog.Entry> k = Catalog.search("كانديا", 50);
            ok("real كانديا many", k.size() > 5);
            List<Catalog.Entry> h = Catalog.search("حليب", 50);
            long dz = 0;
            for (Catalog.Entry e : h) if (e.barcode.startsWith("613")) dz++;
            ok("real حليب mostly 613 in top50", dz >= 30);
            ok("real candia 1l", !Catalog.search("candia 1l", 50).isEmpty());
            List<Catalog.Entry> pepsi = Catalog.search("pepsi", 50);
            ok("real pepsi identical rows grouped x41",
                    Catalog.search("pepsi", 50).stream().anyMatch(e -> e.groupCount >= 41));
            ok("real pepsi top is 613", pepsi.get(0).barcode.startsWith("613"));
            java.util.Set<String> keys = new java.util.HashSet<String>();
            boolean dupKey = false;
            for (Catalog.Entry e : pepsi) if (!keys.add(e.groupKey)) dupKey = true;
            ok("real pepsi no dup groupKey", !dupKey);
        }

        System.out.println("PhaseDLogicTest: " + passed + " passed, "
                + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
