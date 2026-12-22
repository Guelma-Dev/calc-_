package dz.guelma.hanout;

/** JVM tests: update.json parsing, apkParts channel + legacy apkUrl.
 *  Run from ~/workspace/shop-pos:
 *  javac -encoding UTF-8 -d /tmp/ut src/dz/guelma/hanout/JsonMini.java \
 *    src/dz/guelma/hanout/UpdateCheck.java tests/UpdateCheckTest.java
 *  java -cp /tmp/ut dz.guelma.hanout.UpdateCheckTest */
public class UpdateCheckTest {
    static int passed = 0, failed = 0;
    static void ok(String n, boolean c) {
        if (c) passed++; else { failed++; System.out.println("FAIL " + n); }
    }
    static final String SHA =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    public static void main(String[] args) {
        ok("url is raw github calc-_",
                UpdateCheck.UPDATE_URL.equals(
                "https://raw.githubusercontent.com/Guelma-Dev/calc-_/main/update.json"));

        String parts = "{\"versionCode\":5,\"versionName\":\"1.3.1\","
                + "\"apkParts\":[\"https://raw.githubusercontent.com/Guelma-Dev/calc-_/main/releases/comptoir-v1.3.1.apk.b64.001\","
                + "\"https://raw.githubusercontent.com/Guelma-Dev/calc-_/main/releases/comptoir-v1.3.1.apk.b64.002\"],"
                + "\"notes\":[\"إصلاحات\"],\"mandatory\":false,\"size\":12345,"
                + "\"sha256\":\"" + SHA + "\"}";
        UpdateCheck.Info u = UpdateCheck.parse(parts, 4);
        ok("apkParts parses", u != null);
        if (u != null) {
            ok("apkParts count", u.apkParts.size() == 2);
            ok("apkParts order", u.apkParts.get(0).endsWith(".001")
                    && u.apkParts.get(1).endsWith(".002"));
            ok("version", u.versionCode == 5 && "1.3.1".equals(u.versionName));
            ok("size+sha", u.size == 12345 && SHA.equals(u.sha256));
            ok("not mandatory", !u.mandatory);
        }
        ok("not newer rejected", UpdateCheck.parse(parts, 5) == null);
        ok("http part rejected", UpdateCheck.parse(
                parts.replace("https://raw", "http://raw"), 4) == null);
        ok("empty parts rejected", UpdateCheck.parse(
                "{\"versionCode\":5,\"apkParts\":[]}", 4) == null);
        ok("non-string part rejected", UpdateCheck.parse(
                "{\"versionCode\":5,\"apkParts\":[42]}", 4) == null);
        ok("parts not a list rejected", UpdateCheck.parse(
                "{\"versionCode\":5,\"apkParts\":\"https://x/y\"}", 4) == null);
        ok("bad sha rejected", UpdateCheck.parse(
                parts.replace(SHA, "xyz"), 4) == null);

        // Phase C: sha256+size required, host pinned to this repo.
        String legacy = "{\"versionCode\":6,\"versionName\":\"1.4\","
                + "\"apkUrl\":\"https://raw.githubusercontent.com/Guelma-Dev/calc-_/main/a.apk\","
                + "\"mandatory\":true,\"size\":999,\"sha256\":\"" + SHA + "\"}";
        UpdateCheck.Info l = UpdateCheck.parse(legacy, 5);
        ok("legacy apkUrl still parses", l != null && l.apkParts.isEmpty()
                && l.mandatory);
        ok("foreign apkUrl host rejected", UpdateCheck.parse(
                legacy.replace("raw.githubusercontent.com/Guelma-Dev/calc-_",
                        "example.com"), 5) == null);
        ok("http apkUrl rejected", UpdateCheck.parse(
                legacy.replace("https://", "http://"), 5) == null);
        ok("no url at all rejected", UpdateCheck.parse(
                "{\"versionCode\":6}", 5) == null);
        ok("garbage rejected", UpdateCheck.parse("not json", 1) == null);
        ok("null rejected", UpdateCheck.parse(null, 1) == null);

        System.out.println("UpdateCheckTest: " + passed + " passed, "
                + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
