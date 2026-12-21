package dz.guelma.hanout;

import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** سياسة الخصوصية — منظمة ومختصرة. */
public final class PrivacyUi {
    private PrivacyUi() {}

    static String versionName(MainActivity a) {
        try {
            return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    static void show(final MainActivity a) {
        LinearLayout body = Ui.sheetBody(a, "سياسة الخصوصية", "Comptoir · ديسمبر 2026");

        section(body, a, "البيانات اللي يجمعها التطبيق",
                "حتى بيانات شخصية ما تتجمع وما تتبعث. المنتجات، الأسعار، الزبائن، الديون "
                + "والبيعات اللي تسجلها تبقى في هاتفك برك.");
        section(body, a, "التخزين",
                "كلش يتخزن محليًا في قاعدة بيانات داخل التطبيق. ما كاش حساب، ما كاش خادم "
                + "يحفظ بيانات محلك.");
        section(body, a, "الإنترنت",
                "يستعمل الإنترنت في ثلاث حالات برك: البحث على منتج بالباركود عند "
                + "Open Food Facts (يتبعث رقم الباركود وحدو)، تحميل صور المنتجات، "
                + "وفحص توفر تحديث للتطبيق. البيع والدين يخدموا بلا إنترنت.");
        section(body, a, "الصلاحيات",
                "الكاميرا لمسح الباركود برك، وما تتصورش بيها حتى صورة تتخزن. "
                + "حفظ فاتورة PDF يكون في مجلد Downloads/Comptoir بطلبك أنت.");
        section(body, a, "المشاركة",
                "بياناتك ما تتباعش وما تتشاركش مع حتى جهة. الفاتورة اللي تشاركها "
                + "بزر المشاركة تروح غير للجهة اللي تختارها أنت.");
        section(body, a, "حذف البيانات",
                "زر «امسح كلش» في الإعدادات يحذف كل بيانات المحل من الهاتف. "
                + "حذف التطبيق يحذف قاعدة البيانات معاه.");
        section(body, a, "بيانات وصور المنتجات",
                "أسماء وصور المنتجات من Open Food Facts، متاحة برخصة قاعدة البيانات "
                + "المفتوحة ODbL، والصور © مساهمينها برخصة CC-BY-SA. أسماء العلامات "
                + "تبقى ملك أصحابها.\n"
                + "Contains information from Open Food Facts (https://world.openfoodfacts.org), "
                + "which is made available under the Open Database License (ODbL) v1.0 "
                + "(https://opendatacommons.org/licenses/odbl/1-0/). "
                + "Product images are © their contributors under CC-BY-SA. "
                + "Product names/brands remain trademarks of their owners.");
        TextView link = Ui.text(a, "openfoodfacts.org", 14, Ui.semi(), Ui.INK);
        link.setPadding(0, Ui.dp(a, 2), 0, Ui.dp(a, 6));
        link.setClickable(true);
        link.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    a.startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://world.openfoodfacts.org")));
                } catch (Exception e) { Ui.toast(a, "ما كاش متصفح"); }
            }
        });
        body.addView(link, Ui.lpW());
        section(body, a, "التحديثات",
                "فحص التحديث يقرأ رقم آخر إصدار برك، وما يبعث حتى معلومة على محلك. "
                + "التثبيت يكون بقرارك أنت.");

        TextView ver = Ui.text(a, "Comptoir " + versionName(a), 12.5f, Ui.reg(), Ui.MUTED);
        ver.setGravity(android.view.Gravity.CENTER);
        LinearLayout.LayoutParams vp = Ui.lpW();
        vp.topMargin = Ui.dp(a, 16);
        body.addView(ver, vp);

        Ui.sheet(a, Ui.scroll(a, body));
    }

    private static void section(LinearLayout body, MainActivity a, String title, String text) {
        TextView t = Ui.text(a, title, 15.5f, Ui.bold(), Ui.INK);
        LinearLayout.LayoutParams tp = Ui.lpW();
        tp.topMargin = Ui.dp(a, 16); tp.bottomMargin = Ui.dp(a, 5);
        body.addView(t, tp);
        body.addView(Ui.text(a, text, 14, Ui.reg(), Ui.INK2), Ui.lpW());
    }
}
