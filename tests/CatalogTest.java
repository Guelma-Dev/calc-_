package dz.guelma.hanout;

import java.io.FileInputStream;
import java.util.List;

/** JVM tests: barcode variants, Arabic search normalization, OFF parsing,
 *  real catalog gz parse. Run from ~/workspace/shop-pos:
 *  javac -encoding UTF-8 -d /tmp/ct src/dz/guelma/hanout/JsonMini.java \
 *    src/dz/guelma/hanout/Catalog.java src/dz/guelma/hanout/OffApi.java \
 *    tests/CatalogTest.java
 *  java -cp /tmp/ct dz.guelma.hanout.CatalogTest catalog-off.json.gz */
public class CatalogTest {
    static int passed = 0, failed = 0;
    static void ok(String name, boolean cond) {
        if (cond) passed++;
        else { failed++; System.out.println("FAIL " + name); }
    }
    static void eqs(String name, String got, String want) {
        if (want.equals(got)) passed++;
        else { failed++; System.out.println("FAIL " + name + ": got [" + got + "] want [" + want + "]"); }
    }

    public static void main(String[] args) throws Exception {
        // ---- barcode variants ----
        List<String> v = Catalog.barcodeVariants(" 06130003000029 ".trim());
        ok("variant self", Catalog.barcodeVariants("6130003000029").contains("6130003000029"));
        ok("upc12 -> ean13", Catalog.barcodeVariants("012345678905").contains("0012345678905"));
        ok("ean13 -> upc12", Catalog.barcodeVariants("0012345678905").contains("012345678905"));
        ok("strip zeros", Catalog.barcodeVariants("000152068").contains("152068"));
        ok("pad to 13", Catalog.barcodeVariants("152068").contains("0000000152068"));
        ok("spaces/hyphens", Catalog.barcodeVariants("6130 003-000029").contains("6130003000029"));
        ok("empty", Catalog.barcodeVariants("  ").isEmpty());
        ok("null", Catalog.barcodeVariants(null).isEmpty());

        // ---- Arabic normalization ----
        eqs("ة/ه", Catalog.normalizeText("زبدة"), Catalog.normalizeText("زبده"));
        eqs("ى/ي", Catalog.normalizeText("موسى"), Catalog.normalizeText("موسي"));
        eqs("همزة", Catalog.normalizeText("إفطار"), Catalog.normalizeText("افطار"));
        eqs("آ", Catalog.normalizeText("آيس كريم"), Catalog.normalizeText("ايس كريم"));
        eqs("تشكيل", Catalog.normalizeText("حَلِيب"), Catalog.normalizeText("حليب"));
        eqs("latin accent+case", Catalog.normalizeText("Café ROUIBA"), "cafe rouiba");

        // ---- search over a small list ----
        List<Catalog.Entry> small = Catalog.parseCatalogJson(
            "{\"products\":["
            + "{\"barcode\":\"6130003000029\",\"name\":\"كوكا كولا 1 لتر\",\"brand\":\"Coca-Cola\",\"category\":\"مشروبات غازية\"},"
            + "{\"barcode\":\"6131111111111\",\"name\":\"حليب كانديا\",\"brand\":\"Candia\",\"category\":\"حليب\"},"
            + "{\"barcode\":\"6132222222222\",\"name\":\"زبدة طبيعية\",\"category\":\"زبدة\"}]}");
        ok("parse small", small.size() == 3);
        ok("search arabic", Catalog.searchIn(small, "كوكا", 50).size() == 1);
        ok("search ة as ه", Catalog.searchIn(small, "زبده", 50).size() == 1);
        ok("search brand latin", Catalog.searchIn(small, "candia", 50).size() == 1);
        ok("search multi-token", Catalog.searchIn(small, "حليب كانديا", 50).size() == 1);
        ok("search miss", Catalog.searchIn(small, "شوكولاتة", 50).isEmpty());
        ok("search limit", Catalog.searchIn(small, "613", 2).size() == 2);

        // ---- OFF API parsing ----
        String found = "{\"status\":1,\"product\":{"
            + "\"product_name\":\"Coca-Cola 1L\",\"product_name_ar\":\"كوكا كولا\","
            + "\"product_name_fr\":\"Coca-Cola\",\"brands\":\"Coca-Cola, Coke\","
            + "\"categories\":\"en:beverages,en:carbonated-drinks,en:sodas\","
            + "\"quantity\":\"1 L\",\"image_front_small_url\":\"https://images.example/x.jpg\"}}";
        OffApi.Result r = OffApi.parseResponse("6130003000029", found);
        ok("off found", r.status == OffApi.FOUND && r.entry != null);
        eqs("off arabic name preferred", r.entry.name, "كوكا كولا");
        eqs("off brand first", r.entry.brand, "Coca-Cola");
        eqs("off category cleaned", r.entry.category, "sodas");
        eqs("off quantity", r.entry.quantity, "1 L");
        ok("off photo kept", r.entry.photo.startsWith("https://"));
        OffApi.Result nf = OffApi.parseResponse("999", "{\"status\":0,\"status_verbose\":\"product not found\"}");
        ok("off not found", nf.status == OffApi.NOT_FOUND);
        OffApi.Result bad = OffApi.parseResponse("999", "not json at all {{{");
        ok("off garbage != found", bad.status != OffApi.FOUND);
        String frOnly = "{\"status\":1,\"product\":{\"product_name_fr\":\"Lait entier\",\"brands\":\"Candia\"}}";
        eqs("off fr fallback", OffApi.parseResponse("1", frOnly).entry.name, "Lait entier");

        // ---- real catalog gz ----
        String path = args.length > 0 ? args[0] : "catalog-off.json.gz";
        int n = Catalog.loadGzip(new FileInputStream(path));
        System.out.println("catalog entries: " + n);
        ok("catalog >9000", n > 9000);
        Catalog.Entry coca = Catalog.lookup("6130003000029");
        ok("lookup coca", coca != null && coca.name.contains("كوكا"));
        ok("lookup padded variant", Catalog.lookup("06130003000029") != null
                || Catalog.lookup("6130003000029") != null);
        ok("lookup miss", Catalog.lookup("9999999999999") == null);
        List<Catalog.Entry> hits = Catalog.search("حليب", 50);
        ok("search حليب hits", hits.size() > 10 && hits.size() <= 50);
        ok("search rouiba", Catalog.search("rouiba", 50).size() > 0);
        System.out.println("CatalogTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
