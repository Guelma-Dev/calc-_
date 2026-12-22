package dz.guelma.hanout;

import java.util.ArrayList;
import java.util.List;

/** Pure A4 pagination for the invoice: pack item rows between a
 *  repeated header and a last-page footer. Returns row ranges
 *  [start, end) per page. A single row taller than a page gets its
 *  own page (the renderer scales it to fit). */
public final class PdfPages {
    private PdfPages() {}

    public static final int A4_W = 595, A4_H = 842; // points

    public static List<int[]> pack(int[] rowHeights, int headerH,
                                   int footerH, int pageH) {
        List<int[]> pages = new ArrayList<int[]>();
        int capacity = Math.max(1, pageH - headerH);
        int n = rowHeights == null ? 0 : rowHeights.length;
        if (n == 0) {
            pages.add(new int[]{0, 0});
            return pages;
        }
        int start = 0, used = 0;
        for (int i = 0; i < n; i++) {
            int h = Math.max(0, rowHeights[i]);
            if (i > start && used + h > capacity) {
                pages.add(new int[]{start, i});
                start = i;
                used = 0;
            }
            used += h;
        }
        pages.add(new int[]{start, n});
        // The footer (total + payment) lives on the last page: shift
        // rows forward until it fits, unless one row alone fills it.
        while (pages.size() >= 1) {
            int[] last = pages.get(pages.size() - 1);
            int lastUsed = 0;
            for (int i = last[0]; i < last[1]; i++) lastUsed += Math.max(0, rowHeights[i]);
            if (lastUsed + footerH <= capacity || last[1] - last[0] <= 1) break;
            pages.set(pages.size() - 1, new int[]{last[0], last[1] - 1});
            pages.add(new int[]{last[1] - 1, last[1]});
        }
        return pages;
    }
}
