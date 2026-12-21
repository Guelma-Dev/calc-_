package dz.guelma.hanout;

/** Pure scan-resolution decision: shop product -> embedded catalog ->
 *  positive OFF cache -> unknown. Unknown is only ever declared after all
 *  three miss. JVM-testable; ScannerActivity feeds it real lookups. */
public final class ScanLogic {
    private ScanLogic() {}

    public static final int SHOP = 1, CATALOG = 2, CACHE = 3, UNKNOWN = 4;

    /** Negative OFF-cache entries suppress the online lookup for 3 days. */
    public static final long NEGATIVE_TTL_MS = 3L * 86400000L;

    public static int resolve(boolean shopHit, boolean catalogHit,
                              boolean cachePositiveHit) {
        if (shopHit) return SHOP;
        if (catalogHit) return CATALOG;
        if (cachePositiveHit) return CACHE;
        return UNKNOWN;
    }

    public static boolean negativeCacheFresh(long ts, long now) {
        return ts > 0 && now - ts < NEGATIVE_TTL_MS;
    }

    /** Unknown from camera needs the same code in 2 consecutive accepted
     *  frames (a single misread frame must never open the unknown dialog).
     *  Manual entry is deliberate: 1 is enough. */
    public static boolean unknownConfirmed(String prevCode, String code,
                                           int consecutive, boolean manual) {
        if (manual) return true;
        return consecutive >= 2 && code != null && code.equals(prevCode);
    }

    /** Duplicate-merge keeper choice (pure): prefer a row with a price,
     *  then with stock, then the oldest id. Returns index into arrays. */
    public static int keeperIndex(long[] ids, long[] prices, long[] stocks) {
        int best = 0;
        for (int i = 1; i < ids.length; i++) {
            boolean iPriced = prices[i] > 0, bPriced = prices[best] > 0;
            if (iPriced != bPriced) { if (iPriced) best = i; continue; }
            boolean iStock = stocks[i] > 0, bStock = stocks[best] > 0;
            if (iStock != bStock) { if (iStock) best = i; continue; }
            if (ids[i] < ids[best]) best = i;
        }
        return best;
    }
}
