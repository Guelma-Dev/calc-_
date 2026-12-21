package dz.guelma.hanout;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Embedded Open Food Facts catalog (assets/catalog-off.json.gz, ~29k Maghrebi
 * products, ODbL). Pure Java — no Android deps — so it is JVM-testable.
 * Loaded once (background preload at app start, sync ensure on demand).
 */
public final class Catalog {
    private Catalog() {}

    public static class Entry {
        public String barcode = "", name = "", brand = "", category = "",
                quantity = "", source = "", photo = "";
        String norm; // normalized name+brand+category+barcode for search

        void finishNorm() {
            norm = normalizeText(name + " " + brand + " " + category + " " + barcode);
        }
        public String metaLine() {
            StringBuilder sb = new StringBuilder();
            if (!brand.isEmpty()) sb.append(brand);
            if (!category.isEmpty()) { if (sb.length() > 0) sb.append(" · "); sb.append(category); }
            if (!quantity.isEmpty()) { if (sb.length() > 0) sb.append(" · "); sb.append(quantity); }
            return sb.toString();
        }
    }

    private static volatile List<Entry> entries;
    private static volatile Map<String, Entry> byCode;

    public static boolean isLoaded() { return entries != null; }
    public static int size() { List<Entry> e = entries; return e == null ? 0 : e.size(); }

    /** Parse the gzipped catalog stream and install it as the singleton. */
    public static synchronized int loadGzip(InputStream in) throws Exception {
        GZIPInputStream gz = new GZIPInputStream(in);
        ByteArrayOutputStream bos = new ByteArrayOutputStream(1 << 20);
        byte[] buf = new byte[16384];
        int r;
        while ((r = gz.read(buf)) > 0) bos.write(buf, 0, r);
        gz.close();
        List<Entry> list = parseCatalogJson(bos.toString("UTF-8"));
        install(list);
        return list.size();
    }

    static synchronized void install(List<Entry> list) {
        Map<String, Entry> map = new HashMap<String, Entry>(list.size() * 2);
        for (Entry e : list) { // exact barcodes first — they always win
            if (!map.containsKey(e.barcode)) map.put(e.barcode, e);
        }
        for (Entry e : list) { // then zero-padding variants, only if free
            for (String v : barcodeVariants(e.barcode)) {
                if (!map.containsKey(v)) map.put(v, e);
            }
        }
        byCode = map;
        entries = list;
    }

    public static List<Entry> parseCatalogJson(String json) {
        List<Entry> out = new ArrayList<Entry>();
        Map<String, Object> root = JsonMini.asMap(JsonMini.parse(json));
        List<Object> arr = root == null ? null : JsonMini.asList(root.get("products"));
        if (arr == null) return out;
        for (Object o : arr) {
            Map<String, Object> m = JsonMini.asMap(o);
            if (m == null) continue;
            Entry e = new Entry();
            e.barcode = JsonMini.str(m, "barcode");
            e.name = JsonMini.str(m, "name");
            e.brand = JsonMini.str(m, "brand");
            e.category = JsonMini.str(m, "category");
            e.quantity = JsonMini.str(m, "quantity");
            e.source = JsonMini.str(m, "source");
            e.photo = JsonMini.str(m, "image_url");
            e.barcode = Barcodes.canonical(e.barcode);
            if (e.barcode.isEmpty() || e.name.isEmpty()) continue;
            e.finishNorm();
            out.add(e);
        }
        return out;
    }

    /** Lookup by scanned code, tolerant of EAN-13/UPC-12/EAN-8 zero padding. */
    public static Entry lookup(String code) {
        Map<String, Entry> map = byCode;
        if (map == null || code == null) return null;
        for (String v : barcodeVariants(code)) {
            Entry e = map.get(v);
            if (e != null) return e;
        }
        return null;
    }

    /** Variants of a barcode for matching — see Barcodes.variants. */
    public static List<String> barcodeVariants(String code) {
        return Barcodes.variants(code);
    }

    /**
     * Arabic/Latin-insensitive normalization: ة/ه, ي/ى, همزات (إ أ آ → ا,
     * ؤ → و, ئ → ي), diacritics and tatweel removed, Latin accents folded,
     * lowercased.
     */
    public static String normalizeText(String s) {
        if (s == null) return "";
        String t = s.replace('ة', 'ه').replace('ى', 'ي')
                .replace('إ', 'ا').replace('أ', 'ا').replace('آ', 'ا')
                .replace('ؤ', 'و').replace('ئ', 'ي').replace('ـ', ' ');
        t = Normalizer.normalize(t, Normalizer.Form.NFD);
        t = t.replaceAll("\\p{M}+", "");
        return t.toLowerCase(Locale.ROOT).trim().replaceAll("\\s+", " ");
    }

    public static List<Entry> search(String query) { return search(query, 50); }

    public static List<Entry> search(String query, int limit) {
        List<Entry> all = entries;
        if (all == null) return new ArrayList<Entry>();
        return searchIn(all, query, limit);
    }

    /** Pure search over a list: every query token must appear (normalized). */
    public static List<Entry> searchIn(List<Entry> all, String query, int limit) {
        final String q = normalizeText(query);
        List<Entry> out = new ArrayList<Entry>();
        if (q.isEmpty() || all == null) return out;
        String[] tokens = q.split(" ");
        final Map<Entry, Integer> score = new HashMap<Entry, Integer>();
        for (Entry e : all) {
            if (e.norm == null) e.finishNorm();
            boolean ok = true;
            for (String tok : tokens) if (!e.norm.contains(tok)) { ok = false; break; }
            if (!ok) continue;
            String nName = normalizeText(e.name);
            int sc = 0;
            if (nName.startsWith(q)) sc += 4;
            else if (nName.contains(q)) sc += 2;
            if (e.barcode.startsWith(q)) sc += 3;
            score.put(e, sc);
            out.add(e);
        }
        Collections.sort(out, new Comparator<Entry>() {
            @Override public int compare(Entry x, Entry y) {
                int d = score.get(y) - score.get(x);
                return d != 0 ? d : x.name.compareTo(y.name);
            }
        });
        if (out.size() > limit) return new ArrayList<Entry>(out.subList(0, limit));
        return out;
    }
}
