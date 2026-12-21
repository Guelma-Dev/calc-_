package dz.guelma.hanout;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** الدين: customer balances, ledger, payments, WhatsApp reminder. */
public class DebtUi {
    private final MainActivity a;
    private LinearLayout page;
    private long openCustomerId = 0;

    DebtUi(MainActivity a) { this.a = a; }

    View build() {
        page = Ui.col(a);
        page.setPadding(Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 28));
        ScrollView scroll = Ui.scroll(a, page);
        scroll.setBackgroundColor(Ui.PAPER);
        return scroll;
    }

    void refresh() {
        if (page == null) return;
        page.removeAllViews();
        if (openCustomerId > 0) {
            Db.Customer c = a.db.customer(openCustomerId);
            if (c != null) { buildDetail(c); return; }
            openCustomerId = 0;
        }
        buildList();
    }

    static String fmtDay(long ts) {
        long startToday = Db.startOfToday();
        String time = new SimpleDateFormat("HH:mm", Locale.US).format(new Date(ts));
        if (ts >= startToday) return "اليوم — " + time;
        if (ts >= startToday - 86400000L) return "أمس — " + time;
        return new SimpleDateFormat("d MMMM", new Locale("ar")).format(new Date(ts)) + " — " + time;
    }

    private void buildList() {
        List<Db.Customer> customers = a.db.customers();
        long total = a.db.totalDebt();
        int owing = 0;
        for (Db.Customer c : customers) if (c.balance > 0) owing++;

        LinearLayout hero = Ui.row(a);
        hero.setBackground(Ui.bgStroke(Ui.PAPER, Ui.INK, 1.5f, 20, a));
        hero.setPadding(Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18));
        LinearLayout heroInfo = Ui.col(a);
        LinearLayout.LayoutParams hip = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        hip.weight = 1;
        heroInfo.addView(Ui.text(a, "الدين الكلي", 13.5f, Ui.semi(), Ui.MUTED));
        heroInfo.addView(Ui.text(a, Money.fmt(total), 30, Ui.bold(), Ui.INK));
        hero.addView(heroInfo, hip);
        TextView side = Ui.text(a, owing > 0 ? owing + " زبائن" : "0 زبائن",
                13.5f, Ui.med(), Ui.INK2);
        side.setGravity(Gravity.END);
        hero.addView(side);
        page.addView(hero, Ui.lpW());

        LinearLayout secRow = Ui.row(a);
        LinearLayout.LayoutParams srp = Ui.lpW();
        srp.topMargin = Ui.dp(a, 22); srp.bottomMargin = Ui.dp(a, 10);
        secRow.addView(Ui.text(a, "الزبائن", 16, Ui.bold(), Ui.INK));
        page.addView(secRow, srp);

        if (customers.isEmpty()) {
            page.addView(Ui.emptyState(a, "ما كاش زبائن", ""));
        }
        for (final Db.Customer c : customers) {
            LinearLayout rowL = Ui.row(a);
            rowL.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE, 1, 18, a));
            rowL.setPadding(Ui.dp(a, 14), Ui.dp(a, 12), Ui.dp(a, 14), Ui.dp(a, 12));
            rowL.addView(a.avatar(c.name, 50));
            LinearLayout info = Ui.col(a);
            LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            ilp.weight = 1; ilp.setMarginStart(Ui.dp(a, 12));
            info.addView(Ui.text(a, c.name, 16, Ui.semi(), Ui.INK));
            info.addView(Ui.text(a, c.lastTs > 0 ? fmtDay(c.lastTs) : "—",
                    13, Ui.reg(), Ui.MUTED));
            if (c.debtLimit > 0 && c.balance > 0) {
                info.addView(limitBar(c));
            }
            rowL.addView(info, ilp);
            LinearLayout balBox = Ui.col(a);
            balBox.setGravity(Gravity.END);
            if (c.balance > 0) {
                balBox.addView(Ui.text(a, Money.fmt(c.balance), 17, Ui.bold(), Ui.INK));
                balBox.addView(Ui.text(a, "عليه", 12, Ui.reg(), Ui.MUTED));
            } else if (c.balance < 0) {
                balBox.addView(Ui.text(a, Money.fmt(-c.balance), 17, Ui.bold(), Ui.INK));
                balBox.addView(Ui.text(a, "عندو عندنا", 12, Ui.reg(), Ui.MUTED));
            } else {
                balBox.addView(Ui.text(a, "0 دج", 15, Ui.semi(), Ui.MUTED));
            }
            rowL.addView(balBox);
            LinearLayout.LayoutParams chp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            chp.setMarginStart(Ui.dp(a, 6));
            rowL.addView(Ui.icon(a, R.drawable.ic_chev, Ui.MUTED, 20), chp);
            rowL.setClickable(true);
            Ui.pressable(rowL);
            rowL.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    openCustomerId = c.id;
                    refresh();
                }
            });
            LinearLayout.LayoutParams rp = Ui.lpW();
            rp.bottomMargin = Ui.dp(a, 10);
            page.addView(rowL, rp);
        }

        TextView addBtn = Ui.button(a, "+  زبون جديد", true);
        LinearLayout.LayoutParams abp = Ui.lpW();
        abp.topMargin = Ui.dp(a, 12);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showCustomerForm(null); }
        });
        page.addView(addBtn, abp);
    }

    private View limitBar(Db.Customer c) {
        LinearLayout wrap = Ui.col(a);
        LinearLayout.LayoutParams wp = Ui.lpW();
        wp.topMargin = Ui.dp(a, 7);
        wrap.setLayoutParams(wp);
        LinearLayout track = Ui.row(a);
        track.setBackground(Ui.bg(Ui.WASH2, 99, a));
        float frac = c.debtLimit > 0 ? Math.min(1f, (float) c.balance / c.debtLimit) : 0;
        View fill = new View(a);
        fill.setBackground(Ui.bg(c.balance > c.debtLimit ? Ui.DANGER : Ui.INK, 99, a));
        LinearLayout.LayoutParams fp = Ui.lp(0, Ui.dp(a, 6));
        fp.weight = Math.max(0.02f, frac);
        track.addView(fill, fp);
        View rest = new View(a);
        LinearLayout.LayoutParams rsp = Ui.lp(0, Ui.dp(a, 6));
        rsp.weight = Math.max(0.001f, 1f - frac);
        track.addView(rest, rsp);
        wrap.addView(track, Ui.lpW());
        TextView lbl = Ui.text(a, "الحد " + Money.fmt(c.debtLimit), 11.5f, Ui.reg(), Ui.MUTED);
        LinearLayout.LayoutParams llp = Ui.lpW();
        llp.topMargin = Ui.dp(a, 3);
        wrap.addView(lbl, llp);
        return wrap;
    }

    private void buildDetail(final Db.Customer c) {
        LinearLayout back = Ui.row(a);
        back.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 10));
        back.addView(Ui.icon(a, R.drawable.ic_back, Ui.INK, 20));
        TextView backLbl = Ui.text(a, "الزبائن", 15, Ui.semi(), Ui.INK);
        LinearLayout.LayoutParams blp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.setMarginStart(Ui.dp(a, 6));
        back.addView(backLbl, blp);
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openCustomerId = 0; refresh(); }
        });
        page.addView(back, Ui.lpW());

        LinearLayout head = Ui.row(a);
        head.addView(a.avatar(c.name, 58));
        LinearLayout headInfo = Ui.col(a);
        LinearLayout.LayoutParams hip = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        hip.weight = 1; hip.setMarginStart(Ui.dp(a, 14));
        headInfo.addView(Ui.text(a, c.name, 20, Ui.bold(), Ui.INK));
        if (!c.phone.isEmpty()) headInfo.addView(Ui.text(a, c.phone, 13.5f, Ui.reg(), Ui.MUTED));
        if (c.debtLimit > 0) {
            headInfo.addView(Ui.text(a, "الحد: " + Money.fmt(c.debtLimit), 13, Ui.reg(), Ui.MUTED));
        }
        head.addView(headInfo, hip);
        LinearLayout editBtn = Ui.col(a);
        editBtn.setGravity(Gravity.CENTER);
        editBtn.setBackground(Ui.bg(Ui.WASH, 12, a));
        editBtn.setLayoutParams(Ui.lp(Ui.dp(a, 48), Ui.dp(a, 48)));
        editBtn.addView(Ui.icon(a, R.drawable.ic_edit, Ui.INK2, 21));
        editBtn.setClickable(true);
        Ui.pressable(editBtn);
        editBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showCustomerForm(c); }
        });
        head.addView(editBtn);
        page.addView(head, Ui.lpW());

        LinearLayout balanceCard = Ui.row(a);
        balanceCard.setBackground(Ui.bg(Ui.INK, 20, a));
        balanceCard.setPadding(Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18), Ui.dp(a, 18));
        LinearLayout bcInfo = Ui.col(a);
        LinearLayout.LayoutParams bcip = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        bcip.weight = 1;
        bcInfo.addView(Ui.text(a, c.balance < 0 ? "عندو عندنا" : "الدين",
                13.5f, Ui.semi(), Ui.ON_DARK_MUTED));
        bcInfo.addView(Ui.text(a, Money.fmt(Math.abs(c.balance)), 30, Ui.bold(), Ui.PAPER));
        balanceCard.addView(bcInfo, bcip);
                LinearLayout.LayoutParams bcp = Ui.lpW();
        bcp.topMargin = Ui.dp(a, 14);
        page.addView(balanceCard, bcp);

        // actions: payment + whatsapp
        LinearLayout actions = Ui.row(a);
        LinearLayout.LayoutParams acp = Ui.lpW();
        acp.topMargin = Ui.dp(a, 12);
        TextView payBtn = Ui.button(a, "تسجيل خلاص", true);
        LinearLayout.LayoutParams p1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p1.weight = 1;
        if (!c.phone.isEmpty() && c.balance > 0) p1.setMarginEnd(Ui.dp(a, 10));
        payBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPaymentDialog(c); }
        });
        actions.addView(payBtn, p1);
        if (!c.phone.isEmpty() && c.balance > 0) {
            TextView waBtn = Ui.button(a, "تذكير واتساب", false);
            LinearLayout.LayoutParams p2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            p2.weight = 1;
            waBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { sendWhatsApp(c); }
            });
            actions.addView(waBtn, p2);
        }
        page.addView(actions, acp);

        TextView sec = Ui.text(a, "الحركات", 16, Ui.bold(), Ui.INK);
        LinearLayout.LayoutParams secp = Ui.lpW();
        secp.topMargin = Ui.dp(a, 24); secp.bottomMargin = Ui.dp(a, 6);
        page.addView(sec, secp);

        List<Db.DebtEntry> entries = a.db.ledger(c.id);
        if (entries.isEmpty()) {
            page.addView(Ui.emptyState(a, "ما كاش حركات", ""));
            return;
        }
        long[] running = new long[entries.size()];
        long run = 0;
        for (int i = 0; i < entries.size(); i++) {
            Db.DebtEntry e = entries.get(i);
            run += "charge".equals(e.type) ? e.amount : -e.amount;
            running[i] = run;
        }
        for (int i = entries.size() - 1; i >= 0; i--) {
            Db.DebtEntry e = entries.get(i);
            boolean isPay = "payment".equals(e.type);
            LinearLayout rowL = Ui.row(a);
            rowL.setPadding(Ui.dp(a, 2), Ui.dp(a, 13), Ui.dp(a, 2), Ui.dp(a, 13));
            LinearLayout icWrap = Ui.col(a);
            icWrap.setGravity(Gravity.CENTER);
            icWrap.setBackground(Ui.bg(isPay ? Ui.INK : Ui.WASH, 12, a));
            icWrap.setLayoutParams(Ui.lp(Ui.dp(a, 42), Ui.dp(a, 42)));
            icWrap.addView(Ui.icon(a, isPay ? R.drawable.ic_cash : R.drawable.ic_basket,
                    isPay ? Ui.PAPER : Ui.INK2, 20));
            rowL.addView(icWrap);
            LinearLayout info = Ui.col(a);
            LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            ilp.weight = 1; ilp.setMarginStart(Ui.dp(a, 12));
            String what = (isPay ? "خلاص" : "على الدين")
                    + (e.note.isEmpty() ? "" : " — " + e.note);
            TextView whatLbl = Ui.text(a, what, 15, Ui.semi(), Ui.INK);
            whatLbl.setMaxLines(2);
            info.addView(whatLbl);
            info.addView(Ui.text(a, fmtDay(e.ts), 13, Ui.reg(), Ui.MUTED));
            rowL.addView(info, ilp);
            LinearLayout amtBox = Ui.col(a);
            amtBox.setGravity(Gravity.END);
            amtBox.addView(Ui.text(a, (isPay ? "− " : "+ ") + Money.fmt(e.amount),
                    16, Ui.bold(), Ui.INK));
            amtBox.addView(Ui.text(a, "الباقي: " + Money.fmt(Math.max(0, running[i])),
                    12.5f, Ui.reg(), Ui.MUTED));
            rowL.addView(amtBox);
            page.addView(rowL, Ui.lpW());
            if (i > 0) page.addView(Ui.hairline(a));
        }
    }

    private void showPaymentDialog(final Db.Customer c) {
        LinearLayout body = Ui.sheetBody(a, "خلاص — " + c.name,
                c.balance > 0 ? Money.fmt(c.balance) : null);
        final EditText amount = Ui.input(a, "0", true, false);
        body.addView(Ui.field(a, "المبلغ (دج)", amount));
        if (c.balance > 0) {
            TextView allBtn = Ui.softButton(a, "خلّص كلش (" + Money.fmt(c.balance) + ")");
            allBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    amount.setText(String.valueOf(c.balance));
                    amount.setSelection(amount.getText().length());
                }
            });
            body.addView(allBtn, Ui.lpW());
        }
        LinearLayout actions = Ui.row(a);
        LinearLayout.LayoutParams acp = Ui.lpW();
        acp.topMargin = Ui.dp(a, 16);
        TextView cancel = Ui.softButton(a, "إلغاء");
        LinearLayout.LayoutParams c1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1.weight = 1; c1.setMarginEnd(Ui.dp(a, 10));
        actions.addView(cancel, c1);
        TextView ok = Ui.button(a, "سجّل", true);
        LinearLayout.LayoutParams c2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(ok, c2);
        body.addView(actions, acp);
        final AlertDialog d = Ui.sheet(a, Ui.scroll(a, body));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                long amt = Ui.parseLong(amount);
                if (amt <= 0) { Ui.toast(a, "اكتب المبلغ"); return; }
                a.db.addPayment(c.id, amt, amt >= c.balance && c.balance > 0 ? "خلّص كلش" : "خلاص جزئي");
                d.dismiss();
                refresh();
                a.updateDebtDot();
                a.todayUi.refresh();
                Ui.toast(a, Money.fmt(amt));
            }
        });
    }

    void showCustomerForm(final Db.Customer existing) {
        final boolean isNew = existing == null;
        LinearLayout body = Ui.sheetBody(a, isNew ? "زبون جديد" : "الزبون", null);
        final EditText name = Ui.input(a, "الاسم", false, false);
        if (!isNew) name.setText(existing.name);
        body.addView(Ui.field(a, "الاسم", name));
        final EditText phone = Ui.input(a, "05…", true, false);
        if (!isNew) phone.setText(existing.phone);
        body.addView(Ui.field(a, "الهاتف", phone));
        final EditText limit = Ui.input(a, "0 = بلا حد", true, false);
        if (!isNew && existing.debtLimit > 0) limit.setText(String.valueOf(existing.debtLimit));
        body.addView(Ui.field(a, "حد الدين (دج)", limit));
        LinearLayout actions = Ui.row(a);
        TextView cancel = Ui.softButton(a, "إلغاء");
        LinearLayout.LayoutParams c1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1.weight = 1; c1.setMarginEnd(Ui.dp(a, 10));
        actions.addView(cancel, c1);
        TextView save = Ui.button(a, isNew ? "زيد الزبون" : "احفظ", true);
        LinearLayout.LayoutParams c2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(save, c2);
        body.addView(actions, Ui.lpW());
        if (!isNew) {
            TextView del = Ui.text(a, "احذف", 15, Ui.semi(), Ui.DANGER);
            del.setGravity(Gravity.CENTER);
            del.setPadding(0, Ui.dp(a, 16), 0, Ui.dp(a, 4));
            del.setClickable(true);
            body.addView(del, Ui.lpW());
            del.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    a.confirmDialog("تحذف " + existing.name + "؟", null, "احذف", new Runnable() {
                                @Override public void run() {
                                    a.db.deleteCustomer(existing.id);
                                    openCustomerId = 0;
                                    refresh();
                                    a.updateDebtDot();
                                    Ui.toast(a, "تحذف");
                                }
                            });
                }
            });
        }
        if (isNew) name.setText("");
        final AlertDialog d = Ui.sheetWithKeyboard(a, Ui.scroll(a, body), isNew ? name : null);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String n = name.getText().toString().trim().replaceAll("\\s+", " ");
                if (n.length() < 2) {
                    Ui.toast(a, "اكتب اسم الزبون");
                    name.requestFocus();
                    return;
                }
                if (isNew) {
                    long id = a.db.addCustomer(n, phone.getText().toString().trim(),
                            Ui.parseLong(limit));
                    if (id <= 0) { Ui.toast(a, "ما تزادش — عاود"); return; }
                    name.setText("");
                } else {
                    existing.name = n;
                    existing.phone = phone.getText().toString().trim();
                    existing.debtLimit = Ui.parseLong(limit);
                    a.db.updateCustomer(existing);
                }
                d.dismiss();
                refresh();
                Ui.toast(a, "تسجّل");
            }
        });
    }

    private void sendWhatsApp(Db.Customer c) {
        String num = Money.waNumber(c.phone);
        if (num.isEmpty()) { Ui.toast(a, "ما كاش رقم"); return; }
        String msg = "السلام عليكم " + c.name + "، معاك Comptoir. الدين: "
                + Money.fmt(c.balance) + ".";
        try {
            Intent i = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://wa.me/" + num + "?text=" + Uri.encode(msg)));
            a.startActivity(i);
        } catch (Exception e) {
            Ui.toast(a, "واتساب ما تفتحش");
        }
    }
}
