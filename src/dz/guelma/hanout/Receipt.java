package dz.guelma.hanout;

import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Invoice screen + PDF. The PDF is A4 pages, each a bitmap render of
 *  that page's receipt view (header repeated, total on the last page),
 *  so Arabic shaping/RTL is exactly what Android draws on screen and
 *  bitmap memory stays bounded however long the invoice is.
 *  Generation runs in the background; saving is atomic (MediaStore
 *  IS_PENDING, temp-file + rename elsewhere) so a failure never leaves
 *  a corrupt PDF behind. Customer name is the sale-time snapshot. */
public final class Receipt {
    private Receipt() {}

    public static void show(final MainActivity a, long saleId) {
        final Db.Sale sale = a.db.saleById(saleId);
        if (sale == null) return;
        final List<Db.SaleItem> items = a.db.saleItems(saleId);
        LinearLayout body = Ui.sheetBody(a, "فاتورة", null);
        body.addView(receiptView(a, sale, items), Ui.lpW());
        LinearLayout actions = Ui.row(a);
        LinearLayout.LayoutParams ap = Ui.lpW();
        ap.topMargin = Ui.dp(a, 18);
        final TextView pdf = Ui.softButton(a, "حفظ PDF");
        LinearLayout.LayoutParams p1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p1.weight = 1; p1.setMarginEnd(Ui.dp(a, 10));
        actions.addView(pdf, p1);
        final TextView share = Ui.softButton(a, "مشاركة");
        LinearLayout.LayoutParams p2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p2.weight = 1; p2.setMarginEnd(Ui.dp(a, 10));
        actions.addView(share, p2);
        TextView ok = Ui.button(a, "تم", true);
        LinearLayout.LayoutParams p3 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p3.weight = 1;
        actions.addView(ok, p3);
        body.addView(actions, ap);
        final AlertDialog d = Ui.sheet(a, Ui.scroll(a, body));
        if (!sale.cancelled) {
            TextView cancelSale = Ui.text(a, "الغي البيعة", 15, Ui.semi(), Ui.DANGER);
            cancelSale.setGravity(Gravity.CENTER);
            cancelSale.setMinHeight(Ui.dp(a, 48));
            cancelSale.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 4));
            cancelSale.setClickable(true);
            body.addView(cancelSale, Ui.lpW());
            cancelSale.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    d.dismiss();
                    confirmCancelSale(a, sale.id);
                }
            });
        }
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        pdf.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                setBusy(pdf, share, true);
                Thread t = new Thread(new Runnable() {
                    @Override public void run() {
                        final String where = savePdf(a, sale, items);
                        a.runOnUiThread(new Runnable() {
                            @Override public void run() {
                                setBusy(pdf, share, false);
                                Ui.toast(a, where != null
                                        ? "تحفظت: " + where
                                        : "ما تحفظتش الفاتورة");
                            }
                        });
                    }
                }, "receipt-pdf-save");
                t.setDaemon(true);
                t.start();
            }
        });
        share.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                setBusy(pdf, share, true);
                Thread t = new Thread(new Runnable() {
                    @Override public void run() {
                        final File f = writeShareFile(a, sale, items);
                        a.runOnUiThread(new Runnable() {
                            @Override public void run() {
                                setBusy(pdf, share, false);
                                if (f == null) {
                                    Ui.toast(a, "ما قدرناش نشاركو الفاتورة");
                                    return;
                                }
                                try {
                                    Uri uri = FileProvider.getUriForFile(a,
                                            a.getPackageName() + ".fileprovider", f);
                                    Intent i = new Intent(Intent.ACTION_SEND);
                                    i.setType("application/pdf");
                                    i.putExtra(Intent.EXTRA_STREAM, uri);
                                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                    a.startActivity(Intent.createChooser(i, "فاتورة"));
                                } catch (Exception e) {
                                    Ui.toast(a, "ما قدرناش نشاركو الفاتورة");
                                }
                            }
                        });
                    }
                }, "receipt-pdf-share");
                t.setDaemon(true);
                t.start();
            }
        });
    }

    private static void setBusy(TextView pdf, TextView share, boolean busy) {
        pdf.setClickable(!busy);
        share.setClickable(!busy);
        pdf.setAlpha(busy ? 0.4f : 1f);
        share.setAlpha(busy ? 0.4f : 1f);
    }

    /** Cancel-sale confirm: stock returns, debt charge reverses. */
    public static void confirmCancelSale(final MainActivity a, final long saleId) {
        Db.Sale sale = a.db.saleById(saleId);
        if (sale == null || sale.cancelled) return;
        String desc = Money.fmt(sale.total)
                + ("debt".equals(sale.paymentType)
                        ? " · على دين " + Money.iso(
                                sale.customerName == null ? "" : sale.customerName)
                        : " · نقدي")
                + "\nالمخزون يرجع" + ("debt".equals(sale.paymentType) ? " والدين يتعكس." : ".");
        a.confirmDialog("تلغي البيعة " + Money.iso("#" + saleId) + "؟", desc, "الغي", new Runnable() {
            @Override public void run() {
                if (a.db.cancelSale(saleId)) {
                    a.refreshAll();
                    Ui.toast(a, "تلغات البيعة");
                } else {
                    Ui.toast(a, "ما تلغاتش — عاود");
                }
            }
        });
    }

    /** Shop identity header: owner's shop name/phone when written in
     *  Settings, Comptoir otherwise. */
    private static LinearLayout shopHeader(MainActivity a, String docLine) {
        LinearLayout h = Ui.col(a);
        String shop = a.db.shopName();
        TextView brand = Ui.text(a, shop.isEmpty() ? "Comptoir" : shop,
                22, Ui.bold(), Ui.INK);
        brand.setGravity(Gravity.CENTER);
        h.addView(brand, Ui.lpW());
        String phone = a.db.shopPhone();
        if (!phone.isEmpty()) {
            TextView ph = Ui.text(a, Money.iso(phone), 13, Ui.reg(), Ui.MUTED);
            ph.setGravity(Gravity.CENTER);
            h.addView(ph, Ui.lpW());
        }
        TextView meta = Ui.text(a, docLine, 13, Ui.reg(), Ui.MUTED);
        meta.setGravity(Gravity.CENTER);
        h.addView(meta, Ui.lpW());
        h.addView(Ui.spacer(a, 12));
        h.addView(Ui.hairline(a));
        return h;
    }

    private static LinearLayout headerView(MainActivity a, Db.Sale sale) {
        String when = Ui.arabicDate("d MMMM yyyy — HH:mm", new Date(sale.ts));
        return shopHeader(a, "فاتورة " + Money.iso("#" + sale.id)
                + "  ·  " + when);
    }

    private static LinearLayout itemRow(MainActivity a, Db.SaleItem it) {
        LinearLayout row = Ui.row(a);
        row.setPadding(0, Ui.dp(a, 9), 0, Ui.dp(a, 9));
        LinearLayout info = Ui.col(a);
        LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.weight = 1; ilp.setMarginEnd(Ui.dp(a, 10));
        TextView n = Ui.text(a, it.name, 15, Ui.semi(), Ui.INK);
        info.addView(n); // full wrap: a financial document never clips a name
        String q = it.weightBased
                ? Money.weightLabel(it.qty) + " × " + Money.fmtPerKg(it.price)
                : Money.iso(String.valueOf(it.qty)) + " × " + Money.fmt(it.price);
        info.addView(Ui.text(a, q, 13, Ui.reg(), Ui.MUTED));
        row.addView(info, ilp);
        row.addView(Ui.text(a, Money.fmt(it.total()), 15, Ui.bold(), Ui.INK));
        return row;
    }

    private static LinearLayout footerView(MainActivity a, Db.Sale sale) {
        LinearLayout f = Ui.col(a);
        LinearLayout totalRow = Ui.row(a);
        totalRow.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 2));
        TextView tl = Ui.text(a, "المجموع", 16, Ui.bold(), Ui.INK);
        LinearLayout.LayoutParams tlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.weight = 1;
        totalRow.addView(tl, tlp);
        totalRow.addView(Ui.text(a, Money.fmt(sale.total), 20, Ui.bold(), Ui.INK));
        f.addView(totalRow, Ui.lpW());
        String pay = (sale.cancelled ? "ملغاة · " : "")
                + ("debt".equals(sale.paymentType)
                ? "على الدين" + (sale.customerName == null || sale.customerName.isEmpty()
                        ? "" : " — " + Money.iso(sale.customerName))
                : "نقدي");
        TextView payLbl = Ui.text(a, pay, 14, Ui.semi(),
                sale.cancelled ? Ui.DANGER : Ui.INK2);
        LinearLayout.LayoutParams plp = Ui.lpW();
        plp.topMargin = Ui.dp(a, 6);
        f.addView(payLbl, plp);
        return f;
    }

    static LinearLayout receiptView(MainActivity a, Db.Sale sale, List<Db.SaleItem> items) {
        LinearLayout r = Ui.col(a);
        r.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        r.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE_STRONG, 1, 16, a));
        r.setPadding(Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18));
        r.addView(headerView(a, sale), Ui.lpW());
        for (Db.SaleItem it : items) {
            r.addView(itemRow(a, it), Ui.lpW());
            r.addView(Ui.hairline(a));
        }
        r.addView(footerView(a, sale), Ui.lpW());
        return r;
    }

    /** One A4 page view: repeated header, this page's rows, footer on
     *  the last page, page number always. */
    private static LinearLayout pageView(MainActivity a, Db.Sale sale,
                                         List<Db.SaleItem> items, int from, int to,
                                         int page, int pages) {
        LinearLayout r = Ui.col(a);
        r.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        r.setBackgroundColor(Ui.PAPER);
        r.setPadding(Ui.dp(a, 28), Ui.dp(a, 28), Ui.dp(a, 28), Ui.dp(a, 28));
        r.addView(headerView(a, sale), Ui.lpW());
        for (int i = from; i < to; i++) {
            r.addView(itemRow(a, items.get(i)), Ui.lpW());
            r.addView(Ui.hairline(a));
        }
        if (page == pages) r.addView(footerView(a, sale), Ui.lpW());
        TextView pn = Ui.text(a, "صفحة " + Money.iso(page + "/" + pages),
                12, Ui.reg(), Ui.MUTED);
        pn.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pnp = Ui.lpW();
        pnp.topMargin = Ui.dp(a, 16);
        r.addView(pn, pnp);
        return r;
    }

    private static int measureHeight(View v, int width) {
        v.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return v.getMeasuredHeight();
    }

    /** Page ranges for this invoice at render width {@code widthPx}. */
    static List<int[]> pageRanges(MainActivity a, Db.Sale sale,
                                  List<Db.SaleItem> items, int widthPx) {
        int inner = widthPx - Ui.dp(a, 56); // page padding both sides
        int headerH = measureHeight(headerView(a, sale), inner) + Ui.dp(a, 56);
        int footerH = measureHeight(footerView(a, sale), inner) + Ui.dp(a, 40);
        int[] rowH = new int[items.size()];
        for (int i = 0; i < items.size(); i++)
            rowH[i] = measureHeight(itemRow(a, items.get(i)), inner) + 1;
        int pageH = widthPx * PdfPages.A4_H / PdfPages.A4_W;
        return PdfPages.pack(rowH, headerH, footerH, pageH);
    }

    /** Multi-page A4 PDF. Each page is rendered separately, so bitmap
     *  memory is one page however many items the invoice has. */
    static void writePdf(MainActivity a, Db.Sale sale, List<Db.SaleItem> items,
                         OutputStream out) throws Exception {
        int width = Math.max(Ui.dp(a, 420), 900);
        List<int[]> ranges = pageRanges(a, sale, items, width);
        PdfDocument doc = new PdfDocument();
        try {
            for (int pi = 0; pi < ranges.size(); pi++) {
                int[] range = ranges.get(pi);
                LinearLayout page = pageView(a, sale, items, range[0], range[1],
                        pi + 1, ranges.size());
                int height = measureHeight(page, width);
                page.layout(0, 0, width, height);
                Bitmap bmp = Bitmap.createBitmap(width, Math.max(1, height),
                        Bitmap.Config.ARGB_8888);
                try {
                    Canvas canvas = new Canvas(bmp);
                    canvas.drawColor(Ui.PAPER);
                    page.draw(canvas);
                    PdfDocument.Page pdfPage = doc.startPage(
                            new PdfDocument.PageInfo.Builder(
                                    PdfPages.A4_W, PdfPages.A4_H, pi + 1).create());
                    Canvas c = pdfPage.getCanvas();
                    c.drawColor(Ui.PAPER);
                    // Scale to fit the A4 page, preserving aspect.
                    float scale = Math.min((float) PdfPages.A4_W / width,
                            (float) PdfPages.A4_H / Math.max(1, height));
                    int dw = Math.round(width * scale);
                    int dh = Math.round(height * scale);
                    android.graphics.Rect dst = new android.graphics.Rect(
                            (PdfPages.A4_W - dw) / 2, 0,
                            (PdfPages.A4_W - dw) / 2 + dw, dh);
                    c.drawBitmap(bmp, null, dst, new android.graphics.Paint(
                            android.graphics.Paint.FILTER_BITMAP_FLAG));
                    doc.finishPage(pdfPage);
                } finally {
                    bmp.recycle();
                }
            }
            doc.writeTo(out);
        } finally {
            doc.close();
        }
    }

    static String fileName(Db.Sale sale) {
        return "comptoir-facture-" + sale.id + ".pdf";
    }

    /** Save to Downloads/Comptoir (MediaStore on API 29+), atomically:
     *  pending until fully written, deleted on any failure, and an
     *  existing file for the same sale is reused, not duplicated.
     *  Returns the real filename label. Runs off the UI thread. */
    static String savePdf(MainActivity a, Db.Sale sale, List<Db.SaleItem> items) {
        if (Build.VERSION.SDK_INT >= 29) {
            Uri uri = null;
            boolean created = false;
            try {
                uri = findExisting(a, sale);
                if (uri == null) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.DISPLAY_NAME, fileName(sale));
                    v.put(MediaStore.Downloads.MIME_TYPE, "application/pdf");
                    v.put(MediaStore.Downloads.RELATIVE_PATH,
                            Environment.DIRECTORY_DOWNLOADS + "/Comptoir");
                    v.put(MediaStore.Downloads.IS_PENDING, 1);
                    uri = a.getContentResolver().insert(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    created = uri != null;
                } else {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.IS_PENDING, 1);
                    a.getContentResolver().update(uri, v, null, null);
                }
                if (uri == null) return null;
                OutputStream out = a.getContentResolver().openOutputStream(uri, "wt");
                if (out == null) throw new IllegalStateException("no stream");
                try {
                    writePdf(a, sale, items, out);
                } finally {
                    out.close();
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.Downloads.IS_PENDING, 0);
                a.getContentResolver().update(uri, done, null, null);
                return "Downloads/Comptoir/" + fileName(sale);
            } catch (Exception e) {
                if (uri != null && created) {
                    try { a.getContentResolver().delete(uri, null, null); }
                    catch (Exception ignored) {}
                } else if (uri != null) {
                    try {
                        ContentValues done = new ContentValues();
                        done.put(MediaStore.Downloads.IS_PENDING, 0);
                        a.getContentResolver().update(uri, done, null, null);
                    } catch (Exception ignored) {}
                }
                return null;
            }
        }
        try {
            File dir = new File(a.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
                    "Comptoir");
            if (dir == null) return null;
            if (!dir.exists() && !dir.mkdirs()) return null;
            File f = writeAtomically(dir, sale, items, a);
            return f == null ? null : f.getAbsolutePath();
        } catch (Exception e) {
            return null;
        }
    }

    private static Uri findExisting(MainActivity a, Db.Sale sale) {
        if (Build.VERSION.SDK_INT < 29) return null;
        Cursor c = null;
        try {
            c = a.getContentResolver().query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Downloads._ID},
                    MediaStore.Downloads.DISPLAY_NAME + "=? AND "
                            + MediaStore.Downloads.RELATIVE_PATH + " LIKE ?",
                    new String[]{fileName(sale),
                            Environment.DIRECTORY_DOWNLOADS + "/Comptoir%"},
                    null);
            if (c != null && c.moveToFirst()) {
                return android.content.ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0));
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    /** Write via temp file + rename: readers never see a partial PDF. */
    private static File writeAtomically(File dir, Db.Sale sale,
                                        List<Db.SaleItem> items,
                                        MainActivity a) throws Exception {
        File tmp = new File(dir, fileName(sale) + ".tmp");
        File dst = new File(dir, fileName(sale));
        OutputStream out = new FileOutputStream(tmp);
        try {
            writePdf(a, sale, items, out);
        } finally {
            out.close();
        }
        if (!tmp.renameTo(dst)) {
            tmp.delete();
            return null;
        }
        return dst;
    }

    static File writeShareFile(MainActivity a, Db.Sale sale, List<Db.SaleItem> items) {
        try {
            File dir = new File(a.getCacheDir(), "receipts");
            if (!dir.exists() && !dir.mkdirs()) return null;
            return writeAtomically(dir, sale, items, a);
        } catch (Exception e) {
            return null;
        }
    }

    static void sharePdf(MainActivity a, Db.Sale sale, List<Db.SaleItem> items) {
        File f = writeShareFile(a, sale, items);
        if (f == null) {
            Ui.toast(a, "ما قدرناش نشاركو الفاتورة");
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(a,
                    a.getPackageName() + ".fileprovider", f);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("application/pdf");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(Intent.createChooser(i, "فاتورة"));
        } catch (Exception e) {
            Ui.toast(a, "ما قدرناش نشاركو الفاتورة");
        }
    }

    // ---------- customer statement (كشف حساب) ----------
    private static LinearLayout statementHeader(MainActivity a,
                                                Db.Customer c) {
        String when = Ui.arabicDate("d MMMM yyyy — HH:mm", new Date());
        LinearLayout h = shopHeader(a, "كشف حساب  ·  " + when);
        TextView name = Ui.text(a, c.name, 17, Ui.bold(), Ui.INK);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams np = Ui.lpW();
        np.topMargin = Ui.dp(a, 10);
        h.addView(name, np);
        if (!c.phone.isEmpty()) {
            TextView ph = Ui.text(a, Money.iso(c.phone), 13, Ui.reg(),
                    Ui.MUTED);
            ph.setGravity(Gravity.CENTER);
            h.addView(ph, Ui.lpW());
        }
        return h;
    }

    private static LinearLayout statementRow(MainActivity a,
                                             Db.DebtEntry e, long running) {
        boolean isPay = "payment".equals(e.type);
        LinearLayout row = Ui.row(a);
        row.setPadding(0, Ui.dp(a, 9), 0, Ui.dp(a, 9));
        LinearLayout info = Ui.col(a);
        LinearLayout.LayoutParams ilp = Ui.lp(0,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.weight = 1; ilp.setMarginEnd(Ui.dp(a, 10));
        String what = (isPay ? "خلاص" : "على الدين")
                + (e.note.isEmpty() ? "" : " — " + e.note);
        info.addView(Ui.text(a, what, 15, Ui.semi(), Ui.INK));
        info.addView(Ui.text(a, DebtUi.fmtDay(e.ts), 13, Ui.reg(), Ui.MUTED));
        row.addView(info, ilp);
        LinearLayout amt = Ui.col(a);
        amt.setGravity(Gravity.END);
        amt.addView(Ui.text(a, Money.iso((isPay ? "− " : "+ ")
                + Money.num(e.amount) + " دج"), 15, Ui.bold(), Ui.INK));
        amt.addView(Ui.text(a, running < 0
                ? "عندو عندنا: " + Money.fmt(-running)
                : "الباقي: " + Money.fmt(running),
                12.5f, Ui.reg(), Ui.MUTED));
        row.addView(amt);
        return row;
    }

    private static LinearLayout statementFooter(MainActivity a,
                                                Db.Customer c) {
        LinearLayout f = Ui.col(a);
        LinearLayout totalRow = Ui.row(a);
        totalRow.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 2));
        TextView tl = Ui.text(a, c.balance < 0 ? "عندو عندنا" : "الدين",
                16, Ui.bold(), Ui.INK);
        LinearLayout.LayoutParams tlp = Ui.lp(0,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.weight = 1;
        totalRow.addView(tl, tlp);
        totalRow.addView(Ui.text(a, Money.fmt(Math.abs(c.balance)),
                20, Ui.bold(), Ui.INK));
        f.addView(totalRow, Ui.lpW());
        if (c.balance > 0 && c.oldestDebtTs > 0) {
            f.addView(Ui.text(a, "أقدم دين "
                    + Money.debtAgeLabel(c.oldestDebtTs,
                            System.currentTimeMillis()),
                    13, Ui.reg(), Ui.MUTED), Ui.lpW());
        }
        return f;
    }

    static List<View> statementRows(MainActivity a, Db.Customer c) {
        List<Db.DebtEntry> entries = a.db.ledger(c.id);
        List<View> rows = new ArrayList<View>();
        long run = 0;
        for (Db.DebtEntry e : entries) {
            run += "charge".equals(e.type) ? e.amount : -e.amount;
            rows.add(statementRow(a, e, run));
        }
        if (rows.isEmpty())
            rows.add(Ui.text(a, "ما كاش حركات", 15, Ui.reg(), Ui.MUTED));
        return rows;
    }

    /** On-screen statement (same content the PDF renders). */
    static LinearLayout statementView(MainActivity a, Db.Customer c) {
        LinearLayout r = Ui.col(a);
        r.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        r.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE_STRONG, 1, 16, a));
        r.setPadding(Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18));
        r.addView(statementHeader(a, c), Ui.lpW());
        for (View row : statementRows(a, c)) {
            r.addView(row, Ui.lpW());
            r.addView(Ui.hairline(a));
        }
        r.addView(statementFooter(a, c), Ui.lpW());
        return r;
    }

    static void writeStatementPdf(MainActivity a, Db.Customer c,
                                  OutputStream out) throws Exception {
        writePdfViews(a, statementHeader(a, c), statementRows(a, c),
                statementFooter(a, c), out);
    }

    /** Generic multi-page A4: repeated header, rows, footer last page. */
    static void writePdfViews(final MainActivity a, final View header,
                              final List<View> rows, final View footer,
                              OutputStream out) throws Exception {
        final int width = Math.max(Ui.dp(a, 420), 900);
        int inner = width - Ui.dp(a, 56);
        int headerH = measureHeight(header, inner) + Ui.dp(a, 56);
        int footerH = measureHeight(footer, inner) + Ui.dp(a, 40);
        int[] rowH = new int[rows.size()];
        for (int i = 0; i < rows.size(); i++)
            rowH[i] = measureHeight(rows.get(i), inner) + 1;
        int pageH = width * PdfPages.A4_H / PdfPages.A4_W;
        List<int[]> ranges = PdfPages.pack(rowH, headerH, footerH, pageH);
        PdfDocument doc = new PdfDocument();
        try {
            for (int pi = 0; pi < ranges.size(); pi++) {
                int[] range = ranges.get(pi);
                LinearLayout page = Ui.col(a);
                page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                page.setBackgroundColor(Ui.PAPER);
                page.setPadding(Ui.dp(a, 28), Ui.dp(a, 28),
                        Ui.dp(a, 28), Ui.dp(a, 28));
                // header/footer views can only have one parent: rebuild
                // by moving them (ranges render sequentially)
                if (header.getParent() != null)
                    ((ViewGroup) header.getParent()).removeView(header);
                page.addView(header, Ui.lpW());
                for (int i = range[0]; i < range[1]; i++) {
                    page.addView(rows.get(i), Ui.lpW());
                    page.addView(Ui.hairline(a));
                }
                if (pi == ranges.size() - 1) {
                    if (footer.getParent() != null)
                        ((ViewGroup) footer.getParent()).removeView(footer);
                    page.addView(footer, Ui.lpW());
                }
                TextView pn = Ui.text(a, "صفحة "
                        + Money.iso((pi + 1) + "/" + ranges.size()),
                        12, Ui.reg(), Ui.MUTED);
                pn.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams pnp = Ui.lpW();
                pnp.topMargin = Ui.dp(a, 16);
                page.addView(pn, pnp);
                int height = measureHeight(page, width);
                page.layout(0, 0, width, height);
                Bitmap bmp = Bitmap.createBitmap(width, Math.max(1, height),
                        Bitmap.Config.ARGB_8888);
                try {
                    Canvas canvas = new Canvas(bmp);
                    canvas.drawColor(Ui.PAPER);
                    page.draw(canvas);
                    PdfDocument.Page pdfPage = doc.startPage(
                            new PdfDocument.PageInfo.Builder(
                                    PdfPages.A4_W, PdfPages.A4_H, pi + 1)
                                    .create());
                    Canvas cv = pdfPage.getCanvas();
                    cv.drawColor(Ui.PAPER);
                    float scale = Math.min((float) PdfPages.A4_W / width,
                            (float) PdfPages.A4_H / Math.max(1, height));
                    int dw = Math.round(width * scale);
                    int dh = Math.round(height * scale);
                    android.graphics.Rect dst = new android.graphics.Rect(
                            (PdfPages.A4_W - dw) / 2, 0,
                            (PdfPages.A4_W - dw) / 2 + dw, dh);
                    cv.drawBitmap(bmp, null, dst, new android.graphics.Paint(
                            android.graphics.Paint.FILTER_BITMAP_FLAG));
                    doc.finishPage(pdfPage);
                } finally {
                    bmp.recycle();
                }
            }
            doc.writeTo(out);
        } finally {
            doc.close();
        }
    }

    /** Statement PDF shared to WhatsApp when present, chooser otherwise. */
    public static void shareStatement(final MainActivity a,
                                      final Db.Customer c) {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                File f = null;
                try {
                    File dir = new File(a.getCacheDir(), "statements");
                    if (!dir.exists() && !dir.mkdirs()) throw new Exception();
                    File tmp = new File(dir,
                            "comptoir-statement-" + c.id + ".pdf.tmp");
                    File dst = new File(dir,
                            "comptoir-statement-" + c.id + ".pdf");
                    OutputStream out = new FileOutputStream(tmp);
                    try {
                        writeStatementPdf(a, c, out);
                    } finally {
                        out.close();
                    }
                    if (!tmp.renameTo(dst)) { tmp.delete(); throw new Exception(); }
                    f = dst;
                } catch (Exception e) {
                    f = null;
                }
                final File file = f;
                a.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (file == null) {
                            Ui.toast(a, "ما قدرناش نبعثو كشف الحساب");
                            return;
                        }
                        try {
                            Uri uri = FileProvider.getUriForFile(a,
                                    a.getPackageName() + ".fileprovider",
                                    file);
                            Intent i = new Intent(Intent.ACTION_SEND);
                            i.setType("application/pdf");
                            i.putExtra(Intent.EXTRA_STREAM, uri);
                            i.putExtra(Intent.EXTRA_TEXT,
                                    "كشف حساب — " + c.name + ": "
                                            + Money.fmt(Math.abs(c.balance)));
                            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            try {
                                a.getPackageManager().getPackageInfo(
                                        "com.whatsapp", 0);
                                i.setPackage("com.whatsapp");
                                a.startActivity(i);
                            } catch (Exception noWa) {
                                i.setPackage(null);
                                a.startActivity(Intent.createChooser(i,
                                        "كشف حساب"));
                            }
                        } catch (Exception e) {
                            Ui.toast(a, "ما قدرناش نبعثو كشف الحساب");
                        }
                    }
                });
            }
        }, "statement-pdf");
        t.setDaemon(true);
        t.start();
    }
}
