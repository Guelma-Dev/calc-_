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
                "التطبيق ما يجمعش بياناتك عندو وما كاش حساب. المنتجات، الأسعار، "
                + "الزبائن، الديون والبيعات تتخزن في قاعدة بيانات في هاتفك.");
        section(body, a, "النسخ الاحتياطي تاع Google",
                "إذا النسخ الاحتياطي تاع Google مفعّل في هاتفك، أندرويد يقدر "
                + "يحفظ نسخة من قاعدة بيانات المحل (فيها الزبائن والديون) في "
                + "حساب Google تاعك، ويرجّعها كي تعاود تثبّت التطبيق ولا تبدّل "
                + "الهاتف. ذي نسختك أنت عند Google، ماشي عندنا. تقدر تطفيها من "
                + "إعدادات الهاتف. النسخة اليدوية من داخل التطبيق تبقى بيدك أنت.");
        section(body, a, "الإنترنت",
                "يستعمل الإنترنت في هذي الحالات: البحث على منتج بالباركود عند "
                + "Open Food Facts (يتبعث رقم الباركود)، تحميل صور المنتجات من "
                + "Open Food Facts، فحص توفر تحديث عند فتح التطبيق، وتذكير "
                + "واتساب كي تضغط عليه أنت. البيع والدين يخدموا بلا إنترنت.");
        section(body, a, "واتساب",
                "زر «تذكير واتساب» يفتح واتساب برسالة فيها اسم الزبون ومبلغ "
                + "الدين ورقمو — ذي المعلومات تروح لواتساب (Meta) كي تبعثها أنت. "
                + "التطبيق وحدو ما يبعث والو.");
        section(body, a, "مسح الباركود (ML Kit)",
                "المسح يخدم بمكتبة ML Kit تاع Google داخل الهاتف، والصور ما "
                + "تتخزنش. المكتبة تقدر تبعث لـ Google بيانات استعمال مجهولة "
                + "(بلا اسم محلك ولا زبائنك ولا ديونك).");
        section(body, a, "الصلاحيات",
                "الكاميرا لمسح الباركود برك. إذن تثبيت التحديثات يستعمل غير "
                + "باش التطبيق يثبّت تحديثو بعد موافقتك. حفظ فاتورة PDF يكون "
                + "في مجلد Downloads/Comptoir بطلبك أنت.");
        section(body, a, "المشاركة",
                "بياناتك ما تتباعش. الفاتورة ولا ملف النسخة الاحتياطية اللي "
                + "تشاركهم بطلبك يروحوا غير للجهة اللي تختارها أنت. النسخة "
                + "فيها الديون وأرقام الزبائن — حافظ عليها.");
        section(body, a, "حذف البيانات",
                "زر «امسح كلش» يحذف بيانات المحل من التطبيق، وقبلها تتحفظ "
                + "نسخة داخل التطبيق للاسترجاع. الفواتير والنسخ اللي حفظتها "
                + "في Downloads تبقى حتى تمسحها أنت، ونسخة Google الاحتياطية "
                + "تقدر ترجّع البيانات كي تعاود التثبيت. حذف التطبيق يحذف "
                + "قاعدة البيانات والنسخ الداخلية من الهاتف.");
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
        link.setMinHeight(Ui.dp(a, 48));
        link.setGravity(android.view.Gravity.CENTER_VERTICAL);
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
                "عند فتح التطبيق يفحص رقم آخر إصدار عند GitHub، وما يبعث حتى "
                + "معلومة على محلك. التثبيت يكون بقرارك أنت، والتحديث اللازم "
                + "ما يتأجلش.");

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
