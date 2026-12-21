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
    public static final int LINE_STRONG = 0xFFC9C9C4;
    public static final int DANGER = 0xFFB3261E;
    public static final int ON_DARK_MUTED = 0xFFC8C8C8;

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
        pressable(b);
        return b;
    }

    public static ImageView icon(Context c, int res, int tint, int sizeDp) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(res);
        iv.setColorFilter(tint);
        iv.setLayoutParams(lp(dp(c, sizeDp), dp(c, sizeDp)));
        return iv;
    }

    public static EditText input(Context c, String hint, boolean numeric, boolean decimal) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(0xFFA8A8A4);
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
        TextView t = text(c, label, 13.5f, semi(), INK2);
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
        t.setMinHeight(dp(c, 42));
        t.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 8));
        t.setBackground(selected ? bg(INK, 99, c) : bgStroke(PAPER, LINE_STRONG, 1, 99, c));
        t.setClickable(true);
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

    public static void toast(Context c, String msg) {
        Toast t = new Toast(c);
        TextView v = text(c, msg, 15, semi(), PAPER);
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
        AlertDialog d = new AlertDialog.Builder(c).setView(content).create();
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
        l.setPadding(dp(c, 20), dp(c, 14), dp(c, 20), dp(c, 20));
        View grab = new View(c);
        grab.setBackground(bg(WASH2, 99, c));
        LinearLayout.LayoutParams gp = lp(dp(c, 44), dp(c, 5));
        gp.gravity = Gravity.CENTER_HORIZONTAL;
        gp.bottomMargin = dp(c, 16);
        grab.setLayoutParams(gp);
        l.addView(grab);
        if (title != null) l.addView(text(c, title, 19, bold(), INK));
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

    public static long parseLong(EditText e) {
        try {
            String s = e.getText().toString().trim().replace(",", "").replace(" ", "");
            if (s.isEmpty()) return 0;
            return Math.round(Double.parseDouble(s));
        } catch (Exception ex) { return 0; }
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
