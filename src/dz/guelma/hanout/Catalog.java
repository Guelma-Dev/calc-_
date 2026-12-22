package dz.guelma.hanout;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Embedded Open Food Facts catalog (assets/catalog-off.json.gz, ~29k Maghrebi
 * products, ODbL). Pure Java — no Android deps — so it is JVM-testable.
 * Loaded lazily (first scan / catalog open / photo backfill), released
 * under memory pressure; never parsed unconditionally at cold start.
 * Parsing is streaming: no whole-JSON String, no Map/List tree for 29k
 * objects — one Entry at a time, repeated brand/category strings interned.
 */
public final class Catalog {
    private Catalog() {}

    public static class Entry {
        public String barcode = "", name = "", brand = "", category = "",
                quantity = "", source = "", photo = "";
        String norm; // normalized name+brand+category+barcode for search
        int normNameLen; // length of the normalized-name prefix of norm
        String groupKey; // identical-row identity for result grouping
        /** Rows identical to this one in the last search (1 = unique). */
        public int groupCount = 1;

        void finishNorm() {
            String nName = normalizeText(name);
            normNameLen = nName.length();
            String base = normalizeText(name + " " + brand + " " + category
                    + " " + barcode);
            // Arabic<->Latin aliases + quantity forms join the index, so
            // «كانديا» finds Candia and «حليب 1l» / «سكر 1kg» find sizes.
            StringBuilder extra = new StringBuilder();
            for (String tok : base.split(" ")) {
                String[] al = ALIASES.get(tok);
                if (al != null) for (String a : al) extra.append(' ').append(a);
            }
            String qf = quantityForms(quantity);
            if (!qf.isEmpty()) extra.append(' ').append(qf);
            norm = extra.length() == 0 ? base : base + extra.toString();
            groupKey = nName + "|" + normalizeText(brand) + "|"
                    + normalizeText(category) + "|"
                    + normalizeText(quantity).replace(" ", "");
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

    /** Drop the retained catalog (memory pressure). Reloads on demand. */
    public static synchronized void release() {
        entries = null;
        byCode = null;
    }

    /** Stream-parse the gzipped catalog and install it as the singleton. */
    public static synchronized int loadGzip(InputStream in) throws Exception {
        Reader r = new BufferedReader(
                new InputStreamReader(new GZIPInputStream(in), "UTF-8"), 16384);
        try {
            List<Entry> list = parseCatalog(r);
            install(list);
            return list.size();
        } finally {
            r.close();
        }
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
        try {
            return parseCatalog(new StringReader(json == null ? "" : json));
        } catch (IOException e) {
            return new ArrayList<Entry>();
        }
    }

    /** Streaming parse of {"products":[{...},...]}: string fields only,
     *  other values skipped structurally. Brand/category/quantity/source
     *  strings are interned through a pool (they repeat thousands of
     *  times); the retained heap is the entries, not a JSON tree. */
    static List<Entry> parseCatalog(Reader reader) throws IOException {
        Pull p = new Pull(reader);
        List<Entry> out = new ArrayList<Entry>();
        Map<String, String> pool = new HashMap<String, String>();
        if (!p.seekProductsArray()) return out;
        while (true) {
            p.skipWs();
            int c = p.peek();
            if (c == ']') { p.next(); break; }
            if (c == ',') { p.next(); continue; }
            if (c != '{') break;
            p.next();
            Entry e = new Entry();
            while (true) {
                p.skipWs();
                int k = p.peek();
                if (k == '}') { p.next(); break; }
                if (k == ',') { p.next(); continue; }
                if (k != '"') { p.skipValue(); continue; }
                String key = p.readString();
                p.skipWs();
                if (p.peek() == ':') p.next();
                p.skipWs();
                if (p.peek() == '"') {
                    String v = p.readString();
                    if ("barcode".equals(key)) e.barcode = v;
                    else if ("name".equals(key)) e.name = v;
                    else if ("brand".equals(key)) e.brand = intern(pool, v);
                    else if ("category".equals(key)) e.category = intern(pool, v);
                    else if ("quantity".equals(key)) e.quantity = intern(pool, v);
                    else if ("source".equals(key)) e.source = intern(pool, v);
                    else if ("image_url".equals(key)) e.photo = v;
                } else {
                    p.skipValue();
                }
            }
            e.barcode = Barcodes.canonical(e.barcode);
            if (e.barcode.isEmpty() || e.name.isEmpty()) continue;
            e.finishNorm();
            out.add(e);
        }
        return out;
    }

    private static String intern(Map<String, String> pool, String s) {
        if (s.isEmpty()) return "";
        String hit = pool.get(s);
        if (hit != null) return hit;
        pool.put(s, s);
        return s;
    }

    /** Minimal JSON pull reader: strings with escapes, structural skips. */
    private static final class Pull {
        private final Reader in;
        private int pushed = -2;

        Pull(Reader in) { this.in = in; }

        int next() throws IOException {
            if (pushed != -2) { int c = pushed; pushed = -2; return c; }
            return in.read();
        }
        int peek() throws IOException {
            if (pushed == -2) pushed = in.read();
            return pushed;
        }
        void skipWs() throws IOException {
            int c;
            while ((c = peek()) == ' ' || c == '\n' || c == '\r' || c == '\t') next();
        }
        /** Advance past the '[' of the top-level "products" array. */
        boolean seekProductsArray() throws IOException {
            while (true) {
                int c = next();
                if (c < 0) return false;
                if (c == '"') {
                    pushed = c;
                    String s = readString();
                    if ("products".equals(s)) {
                        skipWs();
                        if (peek() == ':') next();
                        skipWs();
                        if (peek() == '[') { next(); return true; }
                        return false;
                    }
                }
            }
        }
        String readString() throws IOException {
            StringBuilder sb = new StringBuilder();
            next(); // opening quote
            while (true) {
                int c = next();
                if (c < 0 || c == '"') break;
                if (c == '\\') {
                    int e = next();
                    switch (e) {
                        case 'n': sb.append('\n'); break;
                        case 't': sb.append('\t'); break;
                        case 'r': sb.append('\r'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'u': {
                            int v = 0;
                            for (int i = 0; i < 4; i++) {
                                int h = next();
                                v = v * 16 + Character.digit((char) h, 16);
                            }
                            sb.append((char) v);
                            break;
                        }
                        default: sb.append((char) e); break; // \" \\ \/ ...
                    }
                } else {
                    sb.append((char) c);
                }
            }
            return sb.toString();
        }
        void skipValue() throws IOException {
            skipWs();
            int c = peek();
            if (c == '"') { readString(); return; }
            if (c == '{' || c == '[') {
                int depth = 0;
                while (true) {
                    int ch = next();
                    if (ch < 0) return;
                    if (ch == '"') { pushed = ch; readString(); }
                    else if (ch == '{' || ch == '[') depth++;
                    else if (ch == '}' || ch == ']') { if (--depth == 0) return; }
                }
            }
            while (true) { // number / true / false / null
                int ch = peek();
                if (ch < 0 || ch == ',' || ch == '}' || ch == ']'
                        || ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t') return;
                next();
            }
        }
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

    /** Arabic<->Latin search aliases (DZ brands + shelf vocabulary).
     *  Keys/values are already normalized (ة->ه, همزات folded, accents
     *  folded). Both directions are indexed: the entry gains the other
     *  script's word, so either typing finds it. */
    private static final Map<String, String[]> ALIASES = buildAliases();

    private static Map<String, String[]> buildAliases() {
        String[][] pairs = {
            // DZ brands
            {"candia", "كانديا"}, {"soummam", "صومام"}, {"rouiba", "رويبه"},
            {"bimo", "بيمو"}, {"cevital", "سفيتال"}, {"ifri", "ايفري"},
            {"hamoud", "حمود"}, {"boualem", "بوعلام"}, {"facto", "فاكتو"},
            {"amor", "عمور"}, {"afia", "عافيه"}, {"elio", "ايليو"},
            {"sim", "سيم"}, {"labelle", "لابال"}, {"benamor", "بنعمر"},
            {"numidia", "نوميديا"}, {"hodna", "حضنه"}, {"trefle", "تريفل"},
            {"president", "بريزيدون"}, {"nestle", "نستله"},
            {"nescafe", "نسكافيه"}, {"nutella", "نوتيلا"},
            {"pepsi", "بيبسي"}, {"coca", "كوكا"}, {"fanta", "فانتا"},
            {"sprite", "سبرايت"}, {"mirinda", "ميريندا"},
            {"orangina", "اورانجينا"}, {"vache", "بقره"},
            {"kiri", "كيري"}, {"cheddar", "شيدار"}, {"gouda", "غودا"},
            {"mozzarella", "موزاريلا"}, {"camembert", "كاممبير"},
            {"edam", "ايدام"}, {"parmesan", "بارميزان"},
            // shelf vocabulary
            {"fromage", "فرماج جبن"}, {"thon", "طون تونه"},
            {"yaourt", "ياغورت زبادي"}, {"yagourt", "yaourt ياغورت"},
            {"lait", "حليب"}, {"huile", "زيت"}, {"sucre", "سكر"},
            {"cafe", "قهوه"}, {"chocolat", "شوكولاته"},
            {"biscuit", "بسكويت"}, {"jus", "عصير"}, {"eau", "ماء"},
            {"farine", "فرينه دقيق"}, {"semoule", "سميد"},
            {"riz", "ارز روز"}, {"pates", "معكرونه"},
            {"tomate", "طماطم"}, {"beurre", "زبده"},
            {"margarine", "مارغرين"}, {"confiture", "مربي"},
            {"miel", "عسل"}, {"dattes", "تمر"}, {"olive", "زيتون"},
            {"couscous", "كسكس"}, {"harissa", "هريسه"},
            {"sardine", "سردين"}, {"chips", "شيبس"},
            {"cacahuete", "كاوكاو"}, {"amande", "لوز"},
            {"noisette", "بندق"}, {"pistache", "فستق"},
            {"raisin", "زبيب"}, {"figue", "تين"}, {"abricot", "مشمش"},
            {"peche", "خوخ"}, {"pomme", "تفاح"}, {"banane", "موز"},
            {"orange", "برتقال"}, {"citron", "ليمون"},
            {"fraise", "فراوله"}, {"vanille", "فانيليا"},
            {"caramel", "كراميل"}, {"menthe", "نعناع"},
            {"the", "شاي اتاي"}, {"poudre", "بودره"},
            {"savon", "صابون"}, {"shampoing", "شامبو"},
            {"dentifrice", "معجون"}, {"couche", "حفاضات"},
            {"papier", "ورق"}, {"mouchoir", "مناديل"},
            {"lessive", "غسيل"}, {"javel", "جافيل"},
            {"vinaigre", "خل"}, {"sel", "ملح"}, {"poivre", "فلفل"},
            {"cumin", "كمون"}, {"curcuma", "كركم"},
            {"gingembre", "زنجبيل"}, {"cannelle", "قرفه"},
            {"ail", "ثوم"}, {"oignon", "بصل"}, {"carotte", "جزر"},
            {"courgette", "كوسه"}, {"aubergine", "باذنجان"},
            {"concombre", "خيار"}, {"salade", "سلطه"},
            {"poulet", "دجاج"}, {"viande", "لحم"}, {"boeuf", "بقري"},
            {"agneau", "خروف"}, {"poisson", "سمك"}, {"oeuf", "بيض"},
            {"pain", "خبز"}, {"gateau", "قاطو كعك"},
            {"croissant", "كرواسون"}, {"brioche", "بريوش"},
            {"pizza", "بيتزا"}, {"soupe", "شوربه حساء"},
            {"mayonnaise", "مايونيز"}, {"ketchup", "كاتشب"},
            {"moutarde", "خردل"}, {"sauce", "صلصه"},
            {"gateaux", "قاطو"}, {"bonbon", "حلوي"}, {"bonbons", "حلويات"},
            {"boisson", "مشروب"}, {"gazeuse", "غازيه"},
            {"minerale", "معدنيه"}, {"creme", "كريمه"},
            {"glace", "مثلجات"}, {"farci", "محشي"},
        };
        Map<String, String[]> m = new HashMap<String, String[]>();
        for (String[] pr : pairs) {
            String latin = pr[0];
            String[] arabic = pr[1].split(" ");
            m.put(latin, arabic);
            for (String a : arabic) {
                String[] cur = m.get(a);
                if (cur == null) {
                    m.put(a, new String[]{latin});
                } else {
                    String[] grown = Arrays.copyOf(cur, cur.length + 1);
                    grown[cur.length] = latin;
                    m.put(a, grown);
                }
            }
        }
        return m;
    }

    private static final java.util.regex.Pattern QTY_RE =
            java.util.regex.Pattern.compile(
                "(\\d+(?:[.,]\\d+)?)\\s*(kg|كغ|كيلو|g|gr|grammes?|غرام|غ|mg|"
                + "l|litres?|لتر|cl|ml|مل|oz|lb)(?![a-z])",
                java.util.regex.Pattern.CASE_INSENSITIVE);

    /** Searchable quantity forms: "1 L" -> "1l 1 l 1 لتر 1000ml";
     *  "500 g" -> "500g 500 g 500 غ 0.5kg"; multipack "6 x 320 ml"
     *  keeps the pack and the unit. Empty when unparseable. */
    static String quantityForms(String quantity) {
        if (quantity == null || quantity.trim().isEmpty()) return "";
        String q = normalizeText(quantity);
        java.util.regex.Matcher m = QTY_RE.matcher(q);
        StringBuilder out = new StringBuilder();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        while (m.find()) {
            String num = m.group(1).replace(',', '.');
            if (num.endsWith(".0")) num = num.substring(0, num.length() - 2);
            String unit = m.group(2).toLowerCase(Locale.ROOT);
            String canon, arabic;
            if (unit.equals("kg") || unit.equals("كغ") || unit.equals("كيلو")) {
                canon = "kg"; arabic = "كغ";
            } else if (unit.equals("l") || unit.startsWith("litre")
                    || unit.equals("لتر")) {
                canon = "l"; arabic = "لتر";
            } else if (unit.equals("ml") || unit.equals("مل")) {
                canon = "ml"; arabic = "مل";
            } else if (unit.equals("cl")) {
                canon = "cl"; arabic = "سل";
            } else if (unit.equals("mg")) {
                canon = "mg"; arabic = "مغ";
            } else if (unit.equals("oz") || unit.equals("lb")) {
                canon = unit; arabic = unit;
            } else {
                canon = "g"; arabic = "غ";
            }
            addForm(out, seen, num + canon);
            addForm(out, seen, num + " " + canon);
            addForm(out, seen, num + " " + arabic);
            // metric equivalence, the way a shopkeeper types it
            try {
                double v = Double.parseDouble(num);
                if (canon.equals("l")) addForm(out, seen, trimNum(v * 1000) + "ml");
                if (canon.equals("ml") && v >= 100)
                    addForm(out, seen, trimNum(v / 1000) + "l");
                if (canon.equals("kg")) addForm(out, seen, trimNum(v * 1000) + "g");
                if (canon.equals("g") && v >= 100)
                    addForm(out, seen, trimNum(v / 1000) + "kg");
                if (canon.equals("cl")) addForm(out, seen, trimNum(v * 10) + "ml");
            } catch (NumberFormatException ignored) {}
        }
        return out.toString().trim();
    }

    private static void addForm(StringBuilder out,
                                java.util.Set<String> seen, String f) {
        if (seen.add(f)) {
            if (out.length() > 0) out.append(' ');
            out.append(f);
        }
    }

    private static String trimNum(double v) {
        if (v == Math.floor(v)) return String.valueOf((long) v);
        String s = String.format(Locale.ROOT, "%.3f", v);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    /**
     * Arabic/Latin-insensitive normalization: ة/ه, ي/ى, ڨ/ق, همزات
     * (إ أ آ → ا, ؤ → و, ئ → ي), diacritics and tatweel removed,
     * Arabic-Indic digits folded, apostrophes unified, Latin accents
     * folded, lowercased, whitespace collapsed. Single pass, no regex
     * (the old version compiled two Patterns per catalog entry).
     */
    public static String normalizeText(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        boolean needNfd = false;
        boolean lastSpace = true; // trims leading space too
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case 'ة': c = 'ه'; break;
                case 'ى': c = 'ي'; break;
                case 'إ': case 'أ': case 'آ': c = 'ا'; break;
                case 'ؤ': c = 'و'; break;
                case 'ئ': c = 'ي'; break;
                case 'ڨ': c = 'ق'; break;
                case 'ـ': c = ' '; break;
                case '’': case '‘': case '`': c = '\''; break;
                default:
                    if (c >= '٠' && c <= '٩') c = (char) ('0' + (c - '٠'));
                    else if (c >= '۰' && c <= '۹') c = (char) ('0' + (c - '۰'));
                    else if (c >= 0x064B && c <= 0x0652) continue; // diacritics
                    else if (c == 0x0670) continue;
                    else if (c >= 0x00C0 && c <= 0x024F) needNfd = true;
                    else if (c >= 0x0300 && c <= 0x036F) continue; // combining
                    break;
            }
            if (Character.isWhitespace(c)) {
                if (!lastSpace) { sb.append(' '); lastSpace = true; }
                continue;
            }
            sb.append(c);
            lastSpace = false;
        }
        String t = sb.toString();
        if (t.endsWith(" ")) t = t.substring(0, t.length() - 1);
        if (needNfd) {
            String nfd = Normalizer.normalize(t, Normalizer.Form.NFD);
            StringBuilder clean = new StringBuilder(nfd.length());
            for (int i = 0; i < nfd.length(); i++) {
                char c = nfd.charAt(i);
                if (Character.getType(c) != Character.NON_SPACING_MARK)
                    clean.append(c);
            }
            t = clean.toString();
        }
        return t.toLowerCase(Locale.ROOT);
    }

    public static List<Entry> search(String query) { return search(query, 50); }

    public static List<Entry> search(String query, int limit) {
        List<Entry> all = entries;
        if (all == null) return new ArrayList<Entry>();
        return searchIn(all, query, limit);
    }

    /** Pure search over a list: every query token must appear (normalized).
     *  Scores live in a parallel int[] — no HashMap/boxing per keystroke,
     *  and the normalized name is never recomputed per match. */
    public static List<Entry> searchIn(List<Entry> all, String query, int limit) {
        final String q = normalizeText(query);
        List<Entry> out = new ArrayList<Entry>();
        if (q.isEmpty() || all == null || limit <= 0) return out;
        String[] tokens = q.split(" ");
        Entry[] hits = new Entry[64];
        int[] scores = new int[64];
        int n = 0;
        for (Entry e : all) {
            if (e.norm == null) e.finishNorm();
            boolean ok = true;
            for (String tok : tokens) if (!e.norm.contains(tok)) { ok = false; break; }
            if (!ok) continue;
            int sc = 0;
            boolean digitQuery = q.matches("[0-9]+");
            if (digitQuery && e.barcode.startsWith(q)) sc += 100;
            if (e.norm.startsWith(q)) sc += 40;
            else {
                int at = e.norm.indexOf(q);
                if (at >= 0 && at < e.normNameLen) sc += 20;
                else if (at > 0 && e.norm.charAt(at - 1) == ' ') sc += 10;
            }
            if (!digitQuery && e.barcode.startsWith(q)) sc += 30;
            // Algerian shelf first, then the most identifiable row.
            if (e.barcode.startsWith("613")) sc += 35;
            if (!e.photo.isEmpty()) sc += 2;
            if (!e.brand.isEmpty()) sc += 2;
            if (!e.quantity.isEmpty()) sc += 2;
            if (n == hits.length) {
                hits = Arrays.copyOf(hits, n * 2);
                scores = Arrays.copyOf(scores, n * 2);
            }
            hits[n] = e;
            scores[n] = sc;
            n++;
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        final Entry[] fh = hits;
        final int[] fs = scores;
        Arrays.sort(order, new Comparator<Integer>() {
            @Override public int compare(Integer x, Integer y) {
                int d = fs[y] - fs[x];
                return d != 0 ? d : fh[x].name.compareTo(fh[y].name);
            }
        });
        // Group identical rows (same name+brand+category+quantity):
        // distinct barcodes stay for scan-matching, but name search
        // shows one representative (best-ranked: 613/complete first)
        // with groupCount = how many rows it stands for.
        Map<String, Integer> groupSizes = new HashMap<String, Integer>();
        for (int i = 0; i < n; i++) {
            String k = hits[i].groupKey;
            Integer c = groupSizes.get(k);
            groupSizes.put(k, c == null ? 1 : c + 1);
        }
        java.util.Set<String> seenGroups = new java.util.HashSet<String>();
        for (int i = 0; i < n && out.size() < limit; i++) {
            Entry e = hits[order[i]];
            if (!seenGroups.add(e.groupKey)) continue;
            Integer c = groupSizes.get(e.groupKey);
            e.groupCount = c == null ? 1 : c;
            out.add(e);
        }
        return out;
    }
}
