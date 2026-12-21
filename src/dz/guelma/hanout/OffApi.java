package dz.guelma.hanout;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.List;
import java.util.Map;

/**
 * Optional online lookup on Open Food Facts for barcodes missing from the
 * embedded catalog. Pure Java (HttpURLConnection), ~4s timeouts, background
 * thread. Offline / error = caller falls back to manual entry.
 */
public final class OffApi {
    private OffApi() {}

    public static final int FOUND = 1, NOT_FOUND = 0, ERROR = -1;

    public static class Result {
        public int status = ERROR;
        public Catalog.Entry entry; // set when FOUND
    }

    public interface Callback { void onResult(Result r); }

    private static final String UA =
            "Comptoir/1.4 (Android POS, Guelma DZ; contact: via app)";

    /** Fire-and-forget background lookup; callback runs on the worker thread. */
    public static void lookupAsync(final String barcode, final Callback cb) {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                Result r;
                try { r = lookup(barcode); }
                catch (Exception e) { r = new Result(); }
                if (cb != null) cb.onResult(r);
            }
        }, "off-lookup");
        t.setDaemon(true);
        t.start();
    }

    public static Result lookup(String barcode) {
        Result r = new Result();
        HttpURLConnection conn = null;
        try {
            String code = URLEncoder.encode(Barcodes.canonical(barcode), "UTF-8");
            URL url = new URL("https://world.openfoodfacts.org/api/v2/product/" + code
                    + ".json?fields=product_name,product_name_ar,product_name_fr,"
                    + "brands,categories,quantity,image_front_small_url");
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Accept", "application/json");
            int http = conn.getResponseCode();
            if (http == 404) { r.status = NOT_FOUND; return r; }
            if (http != 200) { r.status = ERROR; return r; }
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            return parseResponse(Barcodes.canonical(barcode), bos.toString("UTF-8"));
        } catch (Exception e) {
            r.status = ERROR;
            return r;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Pure parser for the OFF API v2 product response (JVM-testable). */
    public static Result parseResponse(String barcode, String json) {
        Result r = new Result();
        try {
            Map<String, Object> root = JsonMini.asMap(JsonMini.parse(json));
            if (root == null) { r.status = ERROR; return r; }
            Object st = root.get("status");
            Map<String, Object> p = JsonMini.asMap(root.get("product"));
            boolean found = (st instanceof Double && ((Double) st).doubleValue() == 1.0)
                    || "1".equals(String.valueOf(st));
            if (!found || p == null) { r.status = NOT_FOUND; return r; }
            Catalog.Entry e = new Catalog.Entry();
            e.barcode = Barcodes.canonical(barcode);
            e.name = firstNonEmpty(JsonMini.str(p, "product_name_ar"),
                    JsonMini.str(p, "product_name"),
                    JsonMini.str(p, "product_name_fr"));
            e.brand = firstPart(JsonMini.str(p, "brands"));
            e.category = cleanCategory(JsonMini.str(p, "categories"));
            e.quantity = JsonMini.str(p, "quantity");
            e.photo = JsonMini.str(p, "image_front_small_url");
            e.source = "off";
            if (e.name.isEmpty()) { r.status = NOT_FOUND; return r; }
            e.finishNorm();
            r.entry = e;
            r.status = FOUND;
            return r;
        } catch (Exception ex) {
            r.status = ERROR;
            return r;
        }
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals) if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }

    private static String firstPart(String brands) {
        if (brands == null) return "";
        String[] parts = brands.split(",");
        return parts.length == 0 ? "" : parts[0].trim();
    }

    /** "en:beverages,en:sodas" -> "sodas" (most specific, language prefix dropped). */
    static String cleanCategory(String categories) {
        if (categories == null || categories.trim().isEmpty()) return "";
        String[] parts = categories.split(",");
        String last = parts[parts.length - 1].trim();
        int colon = last.indexOf(':');
        if (colon >= 0 && colon < 4) last = last.substring(colon + 1);
        return last.replace('-', ' ').trim();
    }
}
