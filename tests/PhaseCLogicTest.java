package dz.guelma.hanout;

import java.util.List;

/** Phase C pure logic: input bounds, strict integer parse, Arabic
 *  normalization additions, streaming catalog parse, update deferral
 *  + failure announcement, strict update.json. Run:
 *  javac -encoding UTF-8 -d /tmp/pc src/dz/guelma/hanout/{Money,Barcodes,
 *    Catalog,JsonMini,UpdateCheck}.java tests/PhaseCLogicTest.java
 *  java -cp /tmp/pc dz.guelma.hanout.PhaseCLogicTest */
public class PhaseCLogicTest {
    static int passed = 0, failed = 0;
    static void ok(String n, boolean c) {
        if (c) passed++; else { failed++; System.out.println("FAIL " + n); }
    }
    static final String SHA =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    static final String PART =
            "https://raw.githubusercontent.com/Guelma-Dev/calc-_/main/releases/x.001";

    public static void main(String[] args) {
        // ---- bounds ----
        ok("price ok", Money.validPrice(650));
        ok("price zero no", !Money.validPrice(0));
        ok("price extra-zero no", !Money.validPrice(650000000L));
        ok("cost unknown ok", Money.validCost(0));
        ok("cost negative no", !Money.validCost(-1));
        ok("amount ok", Money.validAmount(1250));
        ok("amount absurd no", !Money.validAmount(999999999L));
        ok("qty pieces", Money.validQty(24, false)
                && !Money.validQty(100001, false));
        ok("qty grams", Money.validQty(500, true)
                && !Money.validQty(2000000, true));
        ok("stock negative bounded", Money.validStock(-5, false)
                && !Money.validStock(-2000000, false));
        ok("name", Money.validName("حليب") && !Money.validName("  ")
                && !Money.validName(null));

        // ---- strict parse ----
        ok("parse plain", Money.parseLongText("1250") == 1250L);
        ok("parse arabic digits", Money.parseLongText("١٢٥٠") == 1250L);
        ok("parse spaces", Money.parseLongText("1 250") == 1250L);
        ok("parse negative", Money.parseLongText("-5") == -5L);
        ok("parse comma rejected", Money.parseLongText("1,5") == null);
        ok("parse decimal rejected", Money.parseLongText("1.5") == null);
        ok("parse exponent rejected", Money.parseLongText("1e9") == null);
        ok("parse huge rejected",
                Money.parseLongText("9999999999999999") == null);
        ok("parse empty", Money.parseLongText("") == null
                && Money.parseLongText(null) == null);

        // ---- normalization additions ----
        ok("gaf folds", Catalog.normalizeText("ڨاطو")
                .equals(Catalog.normalizeText("قاطو")));
        ok("apostrophe folds", Catalog.normalizeText("Huile d’olive")
                .equals(Catalog.normalizeText("huile d'olive")));
        ok("arabic digits fold", Catalog.normalizeText("حليب ١ل")
                .equals("حليب 1ل"));
        ok("diacritics", Catalog.normalizeText("حَلِيبٌ").equals("حليب"));
        ok("accent", Catalog.normalizeText("Café").equals("cafe"));
        ok("spaces collapse", Catalog.normalizeText("  حليب   كانديا ")
                .equals("حليب كانديا"));

        // ---- streaming catalog parse ----
        List<Catalog.Entry> es = Catalog.parseCatalogJson(
                "{\"count\":2,\"products\":["
                + "{\"barcode\":\"6130003000029\",\"name\":\"Coca \\\"Cola\\\"\","
                + "\"brand\":\"Coca\",\"category\":\"مشروبات\",\"quantity\":\"1L\","
                + "\"source\":\"off\",\"image_url\":\"https://images.openfoodfacts.org/x.jpg\","
                + "\"extra\":{\"nested\":[1,2,{\"a\":\"b\"}]}},"
                + "{\"barcode\":\"6130014350212\",\"name\":\"\\u0634\\u0648\\u0643\\u0648\","
                + "\"price\":42,\"ok\":true},"
                + "{\"barcode\":\"\",\"name\":\"skip me\"}]}");
        ok("stream count", es.size() == 2);
        ok("stream escape", es.size() == 2
                && es.get(0).name.equals("Coca \"Cola\""));
        ok("stream unicode", es.size() == 2 && es.get(1).name.equals("شوكو"));
        ok("stream fields", es.size() == 2
                && es.get(0).brand.equals("Coca")
                && es.get(0).photo.endsWith("x.jpg"));
        ok("stream garbage", Catalog.parseCatalogJson("nope").isEmpty());
        ok("search name prefix wins",
                Catalog.searchIn(es, "coca", 50).size() == 1);

        // release drops retained catalog
        Catalog.install(es);
        ok("installed", Catalog.isLoaded() && Catalog.size() == 2);
        Catalog.release();
        ok("released", !Catalog.isLoaded() && Catalog.size() == 0
                && Catalog.lookup("6130003000029") == null);

        // ---- strict update.json ----
        String good = "{\"versionCode\":8,\"versionName\":\"1.5\","
                + "\"apkParts\":[\"" + PART + "\"],\"mandatory\":true,"
                + "\"size\":12345,\"sha256\":\"" + SHA + "\"}";
        UpdateCheck.Info u = UpdateCheck.parse(good, 7);
        ok("strict good parses", u != null && u.mandatory && u.size == 12345);
        ok("missing sha rejected", UpdateCheck.parse(
                good.replace(",\"sha256\":\"" + SHA + "\"", ""), 7) == null);
        ok("missing size rejected", UpdateCheck.parse(
                good.replace("\"size\":12345,", ""), 7) == null);
        ok("zero size rejected", UpdateCheck.parse(
                good.replace("12345", "0"), 7) == null);
        ok("fractional code rejected", UpdateCheck.parse(
                good.replace("\"versionCode\":8", "\"versionCode\":8.5"), 7) == null);
        ok("foreign host rejected", UpdateCheck.parse(
                good.replace("raw.githubusercontent.com/Guelma-Dev/calc-_",
                        "evil.example.com/x"), 7) == null);
        ok("legacy apkUrl pinned+sha ok", UpdateCheck.parse(
                "{\"versionCode\":8,\"apkUrl\":\"" + PART + "\","
                + "\"size\":10,\"sha256\":\"" + SHA + "\"}", 7) != null);
        ok("legacy apkUrl without sha rejected", UpdateCheck.parse(
                "{\"versionCode\":8,\"apkUrl\":\"" + PART + "\"}", 7) == null);

        // ---- deferral ----
        UpdateCheck.Info opt = UpdateCheck.parse(
                good.replace("\"mandatory\":true", "\"mandatory\":false"), 7);
        long now = 1000000000L;
        ok("deferred quiet", !UpdateCheck.shouldPrompt(opt, 8,
                now + UpdateCheck.DEFER_MS, now));
        ok("defer expired prompts", UpdateCheck.shouldPrompt(opt, 8,
                now - 1, now));
        ok("newer than deferred prompts",
                UpdateCheck.shouldPrompt(opt, 7, now + 999999, now));
        ok("mandatory ignores defer",
                UpdateCheck.shouldPrompt(u, 8, now + 999999, now));

        // ---- failure announcement ----
        long day = 86400000L;
        ok("fresh failure quiet", !UpdateCheck.shouldAnnounceFailure(
                now - day, now - day, 0, now));
        ok("week broken announces", UpdateCheck.shouldAnnounceFailure(
                now - 8 * day, now - 30 * day, 0, now));
        ok("announce once a day", !UpdateCheck.shouldAnnounceFailure(
                now - 8 * day, now - 30 * day, now - 3600000, now));
        ok("never attempted quiet",
                !UpdateCheck.shouldAnnounceFailure(0, 0, 0, now));
        ok("never succeeded week announces",
                UpdateCheck.shouldAnnounceFailure(0, now - 8 * day, 0, now));

        System.out.println("PhaseCLogicTest: " + passed + " passed, "
                + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
