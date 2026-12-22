package dz.guelma.hanout;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** الإعدادات: separate page (gear in header) — backup, shop identity,
 *  privacy, update, danger zone. Not buried under «اليوم». */
public class SettingsUi {
    private final MainActivity a;
    private LinearLayout page;

    SettingsUi(MainActivity a) { this.a = a; }

    View build() {
        LinearLayout root = Ui.col(a);
        root.setBackgroundColor(Ui.PAPER);
        root.setPadding(Ui.dp(a, 16), Ui.dp(a, 14), Ui.dp(a, 16), Ui.dp(a, 8));
        LinearLayout head = Ui.row(a);
        LinearLayout back = Ui.col(a);
        back.setGravity(Gravity.CENTER);
        back.setBackground(Ui.bg(Ui.WASH, 99, a));
        back.setLayoutParams(Ui.lp(Ui.dp(a, 48), Ui.dp(a, 48)));
        back.addView(Ui.icon(a, R.drawable.ic_back, Ui.INK, 22));
        back.setClickable(true);
        Ui.label(back, "ارجع");
        Ui.pressable(back);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.closeSettings(); }
        });
        head.addView(back);
        TextView title = Ui.text(a, "الإعدادات", 19, Ui.bold(), Ui.INK);
        LinearLayout.LayoutParams tlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.weight = 1; tlp.setMarginStart(Ui.dp(a, 12));
        head.addView(title, tlp);
        root.addView(head, Ui.lpW());
        page = Ui.col(a);
        page.setPadding(0, 0, 0, Ui.dp(a, 28));
        ScrollView scroll = Ui.scroll(a, page);
        LinearLayout.LayoutParams slp = Ui.lp(
                ViewGroup.LayoutParams.MATCH_PARENT, 0);
        slp.weight = 1;
        root.addView(scroll, slp);
        return root;
    }

    void refresh() {
        if (page == null) return;
        page.removeAllViews();
        // settings / reset
        // backup
        page.addView(Ui.section(a, "النسخ الاحتياطي"));
        long lastBackup = a.db.lastBackupTs();
        Db.Counts counts = a.db.counts();
        boolean hasData = counts.sales > 0 || counts.customers > 0
                || counts.totalDebt > 0;
        boolean stale = hasData && Money.backupStale(lastBackup,
                System.currentTimeMillis());
        String lastLine = lastBackup > 0
                ? "آخر نسخة: " + Ui.arabicDate("d MMMM — HH:mm",
                        new java.util.Date(lastBackup))
                : "ما كاش نسخة";
        TextView lastLbl = Ui.text(a, stale && lastBackup > 0
                ? lastLine + " · فاتت 7 أيام" : lastLine,
                14, Ui.semi(), stale ? Ui.DANGER : Ui.MUTED);
        LinearLayout.LayoutParams llp2 = Ui.lpW();
        llp2.bottomMargin = Ui.dp(a, 10);
        page.addView(lastLbl, llp2);
        TextView warn = Ui.text(a, "النسخة فيها الديون والأرقام — ابعثها غير لروحك",
                12.5f, Ui.reg(), Ui.MUTED);
        LinearLayout.LayoutParams wlp = Ui.lpW();
        wlp.bottomMargin = Ui.dp(a, 12);
        page.addView(warn, wlp);
        LinearLayout backupRow = Ui.row(a);
        TextView shareBtn = Ui.button(a, "احفظ نسخة", stale);
        LinearLayout.LayoutParams b1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        b1.weight = 1; b1.setMarginEnd(Ui.dp(a, 10));
        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!Backup.shareBackup(a)) Ui.toast(a, "ما تحفظتش النسخة");
                else refresh();
            }
        });
        backupRow.addView(shareBtn, b1);
        TextView dlBtn = Ui.softButton(a, "Downloads");
        LinearLayout.LayoutParams b2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        b2.weight = 1;
        dlBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String where = Backup.saveToDownloads(a);
                Ui.toast(a, where != null ? "تحفظت: " + where : "ما تحفظتش النسخة");
                if (where != null) refresh();
            }
        });
        backupRow.addView(dlBtn, b2);
        page.addView(backupRow, Ui.lpW());
        TextView restoreBtn = Ui.softButton(a, "رجّع نسخة");
        LinearLayout.LayoutParams rbp = Ui.lpW();
        rbp.topMargin = Ui.dp(a, 10);
        restoreBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.launchRestorePicker(); }
        });
        page.addView(restoreBtn, rbp);
        java.util.List<java.io.File> snaps = Backup.listSnapshots(a);
        if (!snaps.isEmpty()) {
            TextView snapSec = Ui.text(a, "نسخ محفوظة في الهاتف", 14, Ui.bold(), Ui.INK);
            LinearLayout.LayoutParams ssp = Ui.lpW();
            ssp.topMargin = Ui.dp(a, 18); ssp.bottomMargin = Ui.dp(a, 6);
            page.addView(snapSec, ssp);
            for (final java.io.File snap : snaps) {
                LinearLayout rowL = Ui.row(a);
                rowL.setPadding(Ui.dp(a, 2), Ui.dp(a, 11), Ui.dp(a, 2), Ui.dp(a, 11));
                String when = Ui.arabicDate("d MMMM — HH:mm",
                        new java.util.Date(snap.lastModified()));
                TextView n = Ui.text(a, when, 14.5f, Ui.semi(), Ui.INK);
                LinearLayout.LayoutParams nlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                nlp.weight = 1;
                rowL.addView(n, nlp);
                rowL.addView(Ui.badge(a, "رجّع", false));
                rowL.setClickable(true);
                Ui.pressable(rowL);
                rowL.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        a.showRestorePreview(Backup.preview(a, snap));
                    }
                });
                page.addView(rowL, Ui.lpW());
                page.addView(Ui.hairline(a));
            }
        }

        // shop identity: invoice + statement header
        page.addView(Ui.section(a, "المحل"));
        final android.widget.EditText shopName =
                Ui.input(a, "اسم المحل", false, false);
        shopName.setText(a.db.shopName());
        page.addView(Ui.field(a, "اسم المحل", shopName));
        final android.widget.EditText shopPhone =
                Ui.input(a, "05…", true, false);
        shopPhone.setText(a.db.shopPhone());
        page.addView(Ui.field(a, "هاتف المحل", shopPhone));
        TextView saveShop = Ui.button(a, "احفظ", true);
        saveShop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.db.setShopIdentity(shopName.getText().toString(),
                        shopPhone.getText().toString());
                Ui.toast(a, "تسجّل");
            }
        });
        page.addView(saveShop, Ui.lpW());

        // danger zone: destructive actions grouped, red, apart
        page.addView(Ui.section(a, "منطقة الخطر"));
        TextView reseedBtn = Ui.button(a, "رجّع منتجات البداية", false);
        reseedBtn.setTextColor(Ui.DANGER);
        reseedBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final Db.Counts k = a.db.counts();
                a.confirmDialog("ترجّع منتجات البداية؟",
                        "المنتجات برك (" + k.products + ") تتبدّل.\n"
                                + "البيعات والدين والزبائن يبقاو: "
                                + MainActivity.countsLine(k),
                        "رجّع", new Runnable() {
                            @Override public void run() {
                                a.confirmDestructive("متأكد؟",
                                        "منتجات البداية برك.", "رجّع",
                                        new Runnable() {
                                            @Override public void run() {
                                                if (Backup.snapshot(a, a.db,
                                                        "before-reseed") == null) {
                                                    Ui.toast(a, "ما تحفظتش نسخة — وقّفنا");
                                                    return;
                                                }
                                                int n = a.db.reseedProducts();
                                                if (n < 0) {
                                                    Ui.toast(a, "ما ترجّعوش — منتجاتك كيما كانوا");
                                                    return;
                                                }
                                                a.purgeCartAndUndo();
                                                a.refreshAll();
                                                Ui.toast(a, "ترجّعو " + n + " منتج");
                                            }
                                        });
                            }
                        });
            }
        });
        page.addView(reseedBtn, Ui.lpW());
        TextView wipeBtn = Ui.text(a, "امسح كلش", 15, Ui.semi(), Ui.DANGER);
        wipeBtn.setGravity(Gravity.CENTER);
        wipeBtn.setBackground(Ui.bgStroke(Ui.PAPER, Ui.DANGER, 1.5f, 16, a));
        wipeBtn.setMinHeight(Ui.dp(a, 54));
        wipeBtn.setPadding(Ui.dp(a, 18), Ui.dp(a, 14), Ui.dp(a, 18), Ui.dp(a, 14));
        wipeBtn.setClickable(true);
        Ui.pressable(wipeBtn);
        LinearLayout.LayoutParams wbp = Ui.lpW();
        wbp.topMargin = Ui.dp(a, 10);
        wipeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final Db.Counts k = a.db.counts();
                a.confirmDialog("تمسح كلش؟",
                        MainActivity.countsLine(k)
                                + "\nكلش يتمسح. تتحفظ نسخة قبل المسح.",
                        "امسح", new Runnable() {
                            @Override public void run() {
                                a.confirmDestructive("متأكد؟",
                                        MainActivity.countsLine(k), "امسح",
                                        new Runnable() {
                                            @Override public void run() {
                                                if (Backup.snapshot(a, a.db,
                                                        "before-wipe") == null) {
                                                    Ui.toast(a, "ما تحفظتش نسخة — وقّفنا");
                                                    return;
                                                }
                                                a.db.wipeAll();
                                                a.purgeCartAndUndo();
                                                a.debtUi.resetOpen();
                                                a.refreshAll();
                                                Ui.toast(a, "تمسح كلش");
                                            }
                                        });
                            }
                        });
            }
        });
        page.addView(wipeBtn, wbp);

        LinearLayout privacyRow = Ui.row(a);
        privacyRow.setBackground(Ui.bg(Ui.WASH, 16, a));
        privacyRow.setPadding(Ui.dp(a, 18), Ui.dp(a, 16), Ui.dp(a, 18), Ui.dp(a, 16));
        privacyRow.setClickable(true);
        Ui.pressable(privacyRow);
        privacyRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { PrivacyUi.show(a); }
        });
        TextView pl = Ui.text(a, "سياسة الخصوصية", 15.5f, Ui.semi(), Ui.INK);
        LinearLayout.LayoutParams plp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.weight = 1;
        privacyRow.addView(pl, plp);
        privacyRow.addView(Ui.icon(a, R.drawable.ic_chev, Ui.MUTED, 20));
        LinearLayout.LayoutParams prp = Ui.lpW();
        prp.topMargin = Ui.dp(a, 10);
        page.addView(privacyRow, prp);
        TextView updateBtn = Ui.softButton(a, "فحص التحديث");
        updateBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Updater.checkManual(a); }
        });
        LinearLayout.LayoutParams ubp = Ui.lpW();
        ubp.topMargin = Ui.dp(a, 10);
        page.addView(updateBtn, ubp);
        String updStatus = Updater.statusLine(a);
        if (!updStatus.isEmpty()) {
            TextView us = Ui.text(a, updStatus, 12.5f, Ui.reg(), Ui.MUTED);
            us.setGravity(android.view.Gravity.CENTER);
            LinearLayout.LayoutParams usp = Ui.lpW();
            usp.topMargin = Ui.dp(a, 8);
            page.addView(us, usp);
        }
        TextView ver = Ui.text(a, "Comptoir " + PrivacyUi.versionName(a), 12, Ui.reg(), Ui.MUTED);
        ver.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams vp = Ui.lpW();
        vp.topMargin = Ui.dp(a, 18);
        page.addView(ver, vp);
    }
}
