package dz.guelma.hanout;

import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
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
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Invoice screen + PDF. The PDF page is a bitmap render of the receipt
 *  view, so Arabic shaping/RTL is exactly what Android draws on screen. */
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
        TextView pdf = Ui.softButton(a, "حفظ PDF");
        LinearLayout.LayoutParams p1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p1.weight = 1; p1.setMarginEnd(Ui.dp(a, 10));
        actions.addView(pdf, p1);
        TextView share = Ui.softButton(a, "مشاركة");
        LinearLayout.LayoutParams p2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p2.weight = 1; p2.setMarginEnd(Ui.dp(a, 10));
        actions.addView(share, p2);
        TextView ok = Ui.button(a, "تم", true);
        LinearLayout.LayoutParams p3 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p3.weight = 1;
        actions.addView(ok, p3);
        body.addView(actions, ap);
        final AlertDialog d = Ui.sheet(a, Ui.scroll(a, body));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        pdf.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String where = savePdf(a, sale, items);
                Ui.toast(a, where != null ? "تحفظت: " + where : "ما تحفظتش الفاتورة");
            }
        });
        share.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sharePdf(a, sale, items); }
        });
    }

    static LinearLayout receiptView(MainActivity a, Db.Sale sale, List<Db.SaleItem> items) {
        LinearLayout r = Ui.col(a);
        r.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE_STRONG, 1, 16, a));
        r.setPadding(Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18));
        TextView brand = Ui.text(a, "Comptoir", 22, Ui.bold(), Ui.INK);
        brand.setGravity(Gravity.CENTER);
        r.addView(brand, Ui.lpW());
        String when = new SimpleDateFormat("d MMMM yyyy — HH:mm", new Locale("ar"))
                .format(new Date(sale.ts));
        TextView meta = Ui.text(a, when + "  ·  #" + sale.id, 13, Ui.reg(), Ui.MUTED);
        meta.setGravity(Gravity.CENTER);
        r.addView(meta, Ui.lpW());
        r.addView(Ui.spacer(a, 12));
        r.addView(Ui.hairline(a));
        for (Db.SaleItem it : items) {
            LinearLayout row = Ui.row(a);
            row.setPadding(0, Ui.dp(a, 9), 0, Ui.dp(a, 9));
            LinearLayout info = Ui.col(a);
            LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            ilp.weight = 1; ilp.setMarginEnd(Ui.dp(a, 10));
            TextView n = Ui.text(a, it.name, 15, Ui.semi(), Ui.INK);
            n.setMaxLines(2);
            info.addView(n);
            String q = it.weightBased
                    ? Money.weightLabel(it.qty) + " × " + Money.fmt(it.price) + "/كغ"
                    : it.qty + " × " + Money.fmt(it.price);
            info.addView(Ui.text(a, q, 13, Ui.reg(), Ui.MUTED));
            row.addView(info, ilp);
            row.addView(Ui.text(a, Money.fmt(it.total()), 15, Ui.bold(), Ui.INK));
            r.addView(row, Ui.lpW());
            r.addView(Ui.hairline(a));
        }
        LinearLayout totalRow = Ui.row(a);
        totalRow.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 2));
        TextView tl = Ui.text(a, "المجموع", 16, Ui.bold(), Ui.INK);
        LinearLayout.LayoutParams tlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.weight = 1;
        totalRow.addView(tl, tlp);
        totalRow.addView(Ui.text(a, Money.fmt(sale.total), 20, Ui.bold(), Ui.INK));
        r.addView(totalRow, Ui.lpW());
        String pay = "debt".equals(sale.paymentType)
                ? "على الدين" + (sale.customerName == null || sale.customerName.isEmpty()
                        ? "" : " — " + sale.customerName)
                : "نقدي";
        TextView payLbl = Ui.text(a, pay, 14, Ui.semi(), Ui.INK2);
        LinearLayout.LayoutParams plp = Ui.lpW();
        plp.topMargin = Ui.dp(a, 6);
        r.addView(payLbl, plp);
        return r;
    }

    /** Render the receipt view to a bitmap (Arabic shaped by Android). */
    static Bitmap renderBitmap(MainActivity a, Db.Sale sale, List<Db.SaleItem> items) {
        LinearLayout r = receiptView(a, sale, items);
        int width = Ui.dp(a, 420);
        r.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = r.getMeasuredHeight();
        r.layout(0, 0, width, height);
        Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        canvas.drawColor(Ui.PAPER);
        r.draw(canvas);
        return bmp;
    }

    static void writePdf(MainActivity a, Db.Sale sale, List<Db.SaleItem> items,
                         OutputStream out) throws Exception {
        Bitmap bmp = renderBitmap(a, sale, items);
        int pageW = 595; // A4 width in points
        int pageH = Math.max(200, bmp.getHeight() * pageW / bmp.getWidth());
        PdfDocument doc = new PdfDocument();
        PdfDocument.Page page = doc.startPage(
                new PdfDocument.PageInfo.Builder(pageW, pageH, 1).create());
        Canvas c = page.getCanvas();
        c.drawColor(Ui.PAPER);
        android.graphics.Rect dst = new android.graphics.Rect(0, 0, pageW, pageH);
        c.drawBitmap(bmp, null, dst, new android.graphics.Paint(
                android.graphics.Paint.FILTER_BITMAP_FLAG));
        doc.finishPage(page);
        doc.writeTo(out);
        doc.close();
        bmp.recycle();
    }

    static String fileName(Db.Sale sale) {
        return "comptoir-facture-" + sale.id + ".pdf";
    }

    /** Save to Downloads/Comptoir (MediaStore on API 29+). Returns label. */
    static String savePdf(MainActivity a, Db.Sale sale, List<Db.SaleItem> items) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, fileName(sale));
                v.put(MediaStore.Downloads.MIME_TYPE, "application/pdf");
                v.put(MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/Comptoir");
                Uri uri = a.getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return null;
                OutputStream out = a.getContentResolver().openOutputStream(uri);
                if (out == null) return null;
                writePdf(a, sale, items, out);
                out.close();
                return "Downloads/Comptoir";
            }
            File dir = new File(a.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
                    "Comptoir");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, fileName(sale));
            FileOutputStream out = new FileOutputStream(f);
            writePdf(a, sale, items, out);
            out.close();
            return f.getAbsolutePath();
        } catch (Exception e) {
            return null;
        }
    }

    static void sharePdf(MainActivity a, Db.Sale sale, List<Db.SaleItem> items) {
        try {
            File dir = new File(a.getCacheDir(), "receipts");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, fileName(sale));
            FileOutputStream out = new FileOutputStream(f);
            writePdf(a, sale, items, out);
            out.close();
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
}
