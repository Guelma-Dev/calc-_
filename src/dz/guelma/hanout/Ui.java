package dz.guelma.hanout;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Mono luxury design system: ink on paper, hairlines, 4pt grid. */
public final class Ui {
    private Ui() {}

    public static final int INK = 0xFF0A0A0A;
    public static final int INK2 = 0xFF3D3D3D;
    public static final int MUTED = 0xFF6E6E6E;
    public static final int PAPER = 0xFFFFFFFF;
    public static final int WASH = 0xFFF4F4F2;
    public static final int WASH2 = 0xFFECECE8;
    public static final int LINE = 0xFFE4E4E0;
    public static final int LINE_STRONG = 0xFF8F8F89; // >=3:1 on paper
    public static final int DANGER = 0xFFB3261E;
    public static final int ON_DARK_MUTED = 0xFFC8C8C8;

    // ---- unified scale (Phase D): one type/spacing/radius ladder ----
    public static final float T_CAPTION = 12.5f;
    public static final float T_BODY = 15f;
    public static final float T_LABEL = 13.5f;
    public static final float T_TITLE = 16f;
    public static final float T_SHEET = 19f;
    public static final float T_HERO = 34f;
    public static final int S_PAGE = 16;
    public static final int S_GAP = 10;
    public static final int S_SECTION = 24;
    public static final float R_CARD = 18f;
    public static final float R_HERO = 20f;
    public static final float R_BTN = 16f;
    public static final int TOUCH_MIN = 48;

    private static Typeface regular, medium, semi, bold;

    public static void initFonts(Context c) {
        if (regular != null) return;
        try {
            regular = Typeface.createFromAsset(c.getAssets(), "fonts/IBMPlexSansArabic-Regular.ttf");
            medium = Typeface.createFromAsset(c.getAssets(), "fonts/IBMPlexSansArabic-Medium.ttf");
            semi = Typeface.createFromAsset(c.getAssets(), "fonts/IBMPlexSansArabic-SemiBold.ttf");
            bold = Typeface.createFromAsset(c.getAssets(), "fonts/IBMPlexSansArabic-Bold.ttf");
        } catch (Exception e) {
            regular = medium = semi = bold = Typeface.DEFAULT;
        }
    }
    public static Typeface reg() { return regular; }
    public static Typeface med() { return medium; }
    public static Typeface semi() { return semi; }
    public static Typeface bold() { return bold; }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable bg(int fill, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }
    public static GradientDrawable bgStroke(int fill, int stroke, float strokeDp, float radiusDp, Context c) {
        GradientDrawable d = bg(fill, radiusDp, c);
        d.setStroke(Math.max(1, dp(c, strokeDp)), stroke);
        return d;
    }

    public static TextView text(Context c, String s, float sp, Typeface tf, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(tf);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, 1.25f);
        return t;
    }

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }
    public static LinearLayout.LayoutParams lpW() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }
    public static View spacer(Context c, int hDp) {
        View v = new View(c);
        v.setLayoutParams(lp(1, dp(c, hDp)));
        return v;
    }
    public static View hairline(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 1))));
        return v;
    }

    /** Subtle press scale (Emil-style: fast, small). */
    public static void pressable(final View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        view.animate().scaleX(0.975f).scaleY(0.975f).setDuration(90).start();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                        break;
                }
                return false;
            }
        });
    }

    public static TextView button(Context c, String label, boolean primary) {
        TextView b = text(c, label, 16, semi(), primary ? PAPER : INK);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 54));
        b.setPadding(dp(c, 18), dp(c, 12), dp(c, 18), dp(c, 12));
        b.setBackground(primary ? bg(INK, 16, c) : bgStroke(PAPER, INK, 1.5f, 16, c));
        b.setClickable(true);
        b.setFocusable(true);
        b.setContentDescription(label);
        pressable(b);
        return b;
    }
    public static TextView softButton(Context c, String label) {
        TextView b = text(c, label, 16, semi(), INK);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 54));
        b.setPadding(dp(c, 18), dp(c, 12), dp(c, 18), dp(c, 12));
        b.setBackground(bg(WASH, 16, c));
        b.setClickable(true);
        b.setFocusable(true);
        b.setContentDescription(label);
        pressable(b);
        return b;
    }

    public static ImageView icon(Context c, int res, int tint, int sizeDp) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(res);
        iv.setColorFilter(tint);
        iv.setLayoutParams(lp(dp(c, sizeDp), dp(c, sizeDp)));
        // Decorative: the clickable parent carries the TalkBack label.
        iv.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return iv;
    }

    public static EditText input(Context c, String hint, boolean numeric, boolean decimal) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(MUTED); // hints carry instructions: AA
        e.setTextColor(INK);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setTypeface(medium);
        e.setSingleLine(true);
        e.setMinHeight(dp(c, 54));
        e.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        e.setBackground(bgStroke(PAPER, LINE_STRONG, 1.5f, 14, c));
        if (numeric) {
            e.setInputType(InputType.TYPE_CLASS_NUMBER
                    | (decimal ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0));
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        }
        e.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                v.setBackground(bgStroke(PAPER, f ? INK : LINE_STRONG, 1.5f, 14, v.getContext()));
            }
        });
        return e;
    }

    /** Label + input field block. */
    public static LinearLayout field(Context c, String label, EditText input) {
        LinearLayout l = col(c);
        TextView t = text(c, label, T_LABEL, semi(), INK2);
        if (input.getId() == View.NO_ID) input.setId(View.generateViewId());
        t.setLabelFor(input.getId());
        input.setContentDescription(label);
        t.setPadding(dp(c, 2), 0, dp(c, 2), dp(c, 6));
        l.addView(t);
        l.addView(input, lpW());
        LinearLayout.LayoutParams p = lpW();
        p.bottomMargin = dp(c, 12);
        l.setLayoutParams(p);
        return l;
    }

    public static TextView chip(Context c, String label, boolean selected) {
        TextView t = text(c, label, 14, semi(), selected ? PAPER : INK2);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, TOUCH_MIN));
        t.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 8));
        t.setBackground(selected ? bg(INK, 99, c) : bgStroke(PAPER, LINE_STRONG, 1, 99, c));
        t.setClickable(true);
        t.setFocusable(true);
        t.setSelected(selected);
        t.setContentDescription(label);
        pressable(t);
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMarginEnd(dp(c, 8));
        t.setLayoutParams(p);
        return t;
    }

    public static TextView badge(Context c, String label, boolean dark) {
        TextView t = text(c, label, 12.5f, semi(), dark ? PAPER : INK2);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(true);
        t.setLineSpacing(0, 1f);
        t.setPadding(dp(c, 10), dp(c, 3), dp(c, 10), dp(c, 3));
        t.setBackground(bg(dark ? INK : WASH, 99, c));
        return t;
    }

    public static LinearLayout emptyState(Context c, String title, String sub) {
        LinearLayout l = col(c);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.setPadding(dp(c, 20), dp(c, 34), dp(c, 20), dp(c, 34));
        l.setBackground(bgStroke(PAPER, LINE_STRONG, 1, 20, c));
        TextView t = text(c, title, 16, semi(), INK2);
        t.setGravity(Gravity.CENTER);
        TextView s = text(c, sub, 14, reg(), MUTED);
        s.setGravity(Gravity.CENTER);
        l.addView(t);
        if (sub != null && !sub.isEmpty()) {
            l.addView(spacer(c, 4));
            l.addView(s);
        }
        return l;
    }

    /** Empty state with exactly one next step. */
    public static LinearLayout emptyState(Context c, String title, String sub,
                                          String actionLabel,
                                          View.OnClickListener action) {
        LinearLayout l = emptyState(c, title, sub);
        if (actionLabel != null && action != null) {
            TextView b = button(c, actionLabel, true);
            LinearLayout.LayoutParams bp = lpW();
            bp.topMargin = dp(c, 16);
            b.setOnClickListener(action);
            l.addView(b, bp);
        }
        return l;
    }

    /** Unified black hero (every tab): radius/padding identical. */
    public static LinearLayout hero(Context c) {
        LinearLayout h = col(c);
        h.setBackground(bg(INK, R_HERO, c));
        h.setPadding(dp(c, 20), dp(c, 18), dp(c, 20), dp(c, 18));
        return h;
    }

    /** Hero total that shrinks instead of clipping/wrapping «دج». */
    public static TextView heroValue(Context c, String value) {
        TextView v = text(c, value, T_HERO, bold(), PAPER);
        v.setMaxLines(1);
        autoSize(v, 20, 38);
        return v;
    }

    public static void autoSize(TextView v, int minSp, int maxSp) {
        v.setAutoSizeTextTypeUniformWithConfiguration(minSp, maxSp, 1,
                TypedValue.COMPLEX_UNIT_SP);
    }

    /** Shared stat box (Today + Stats were drifting copies). */
    public static LinearLayout statBox(Context c, String value, String label) {
        LinearLayout box = col(c);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackground(bgStroke(PAPER, LINE, 1, R_CARD, c));
        box.setPadding(dp(c, 8), dp(c, 14), dp(c, 8), dp(c, 14));
        TextView v = text(c, value, 18, bold(), INK);
        v.setGravity(Gravity.CENTER);
        v.setMaxLines(1);
        autoSize(v, 12, 18);
        box.addView(v);
        TextView l = text(c, label, T_CAPTION, semi(), MUTED);
        l.setGravity(Gravity.CENTER);
        l.setMaxLines(1);
        box.addView(l);
        box.setContentDescription(label + " " + value);
        return box;
    }

    public static TextView section(Context c, String title) {
        TextView t = text(c, title, T_TITLE, bold(), INK);
        LinearLayout.LayoutParams p = lpW();
        p.topMargin = dp(c, S_SECTION); p.bottomMargin = dp(c, S_GAP);
        t.setLayoutParams(p);
        return t;
    }

    /** TalkBack label + focus for an icon-only / custom control. */
    public static <T extends View> T label(T v, String desc) {
        v.setContentDescription(desc);
        v.setFocusable(true);
        return v;
    }

    /** Arabic-only app: layout is RTL whatever the phone language is
     *  (a French-locale phone must not mirror the whole shop). */
    public static void forceRtl(android.app.Activity a) {
        a.getWindow().getDecorView()
                .setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    }

    /** Standalone Latin run (barcode, phone): read left-to-right. */
    public static void ltr(TextView t) {
        t.setTextDirection(View.TEXT_DIRECTION_LTR);
        t.setGravity(Gravity.START);
    }

    /** Arabic date with Latin numerals, like every amount. */
    public static String arabicDate(String pattern, java.util.Date d) {
        return new java.text.SimpleDateFormat(pattern,
                java.util.Locale.forLanguageTag("ar-u-nu-latn")).format(d);
    }

    public static void toast(Context c, String msg) {
        Toast t = new Toast(c);
        TextView v = text(c, msg, 15, semi(), PAPER);
        v.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(c, 20), dp(c, 13), dp(c, 20), dp(c, 13));
        v.setBackground(bg(INK, 14, c));
        t.setView(v);
        t.setDuration(Toast.LENGTH_SHORT);
        t.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, dp(c, 150));
        t.show();
    }

    /** Bottom-sheet style dialog with our own content. Returns dialog. */
    public static AlertDialog sheet(Context c, View content) {
        content.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        final AlertDialog d = new AlertDialog.Builder(c).setView(content).create();
        wireSheetClose(content, d);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(bg(PAPER, 24, c));
            w.setGravity(Gravity.BOTTOM);
            w.getAttributes().windowAnimations = android.R.style.Animation_Dialog;
        }
        d.show();
        Window w2 = d.getWindow();
        if (w2 != null) {
            w2.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return d;
    }

    private static void wireSheetClose(View v, final AlertDialog d) {
        if ("sheet_close".equals(v.getTag())) {
            v.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View x) { d.dismiss(); }
            });
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++)
                wireSheetClose(g.getChildAt(i), d);
        }
    }

    /** Sheet that reliably opens the keyboard on the given field:
     *  resize mode + explicit focus + showSoftInput after show, and a
     *  tap on the field re-requests the IME (some OEM skins swallow the
     *  first request inside bottom-gravity dialog windows). */
    public static AlertDialog sheetWithKeyboard(final Context c, View content, final EditText focus) {
        AlertDialog d = sheet(c, content);
        Window w = d.getWindow();
        if (w != null) {
            w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                    | android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
        if (focus != null) {
            focus.setFocusable(true);
            focus.setFocusableInTouchMode(true);
            focus.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showKeyboard(c, focus); }
            });
            focus.postDelayed(new Runnable() {
                @Override public void run() { showKeyboard(c, focus); }
            }, 250);
        }
        return d;
    }

    public static void showKeyboard(Context c, View v) {
        v.requestFocus();
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager)
                        c.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(v,
                android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
    }

    public static LinearLayout sheetBody(Context c, String title, String desc) {
        LinearLayout l = col(c);
        l.setPadding(dp(c, 20), dp(c, 10), dp(c, 20), dp(c, 20));
        View grab = new View(c);
        grab.setBackground(bg(LINE_STRONG, 99, c)); // visible handle
        grab.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams gp = lp(dp(c, 56), dp(c, 6));
        gp.gravity = Gravity.CENTER_HORIZONTAL;
        gp.bottomMargin = dp(c, 6);
        grab.setLayoutParams(gp);
        l.addView(grab);
        LinearLayout titleRow = row(c);
        if (title != null) {
            TextView t = text(c, title, T_SHEET, bold(), INK);
            t.setMaxLines(2);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tp = lp(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            tp.weight = 1;
            titleRow.addView(t, tp);
        } else {
            View sp = new View(c);
            LinearLayout.LayoutParams tp = lp(0, 1);
            tp.weight = 1;
            titleRow.addView(sp, tp);
        }
        TextView close = text(c, "✕", 18, semi(), INK2);
        close.setGravity(Gravity.CENTER);
        close.setBackground(bg(WASH, 99, c));
        close.setLayoutParams(lp(dp(c, TOUCH_MIN), dp(c, TOUCH_MIN)));
        close.setTag("sheet_close");
        close.setClickable(true);
        label(close, "سكّر");
        pressable(close);
        titleRow.addView(close);
        l.addView(titleRow, lpW());
        if (desc != null) {
            TextView d = text(c, desc, 14, reg(), MUTED);
            LinearLayout.LayoutParams p = lpW();
            p.topMargin = dp(c, 4); p.bottomMargin = dp(c, 16);
            l.addView(d, p);
        } else {
            l.addView(spacer(c, 16));
        }
        return l;
    }

    public static ScrollView scroll(Context c, View child) {
        ScrollView s = new ScrollView(c);
        s.setFillViewport(true);
        s.setVerticalScrollBarEnabled(false);
        s.addView(child, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return s;
    }

    /** Strict integer (see Money.parseLongText): invalid/empty = 0,
     *  which every caller already treats as "not written". No double,
     *  no silent decimal/comma/exponent reinterpretation. */
    public static long parseLong(EditText e) {
        Long v = Money.parseLongText(e.getText().toString());
        return v == null ? 0 : v;
    }

    public static void setStatusBarDark(android.app.Activity a) {
        Window w = a.getWindow();
        w.setStatusBarColor(PAPER);
        w.setNavigationBarColor(PAPER);
        if (Build.VERSION.SDK_INT >= 23) {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
        if (Build.VERSION.SDK_INT >= 26) {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }
}
