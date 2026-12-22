package dz.guelma.hanout;

import android.app.AlertDialog;
import android.content.Intent;
import android.text.Editable;
import android.text.TextWatcher;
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
    private TextView stickyAdd;
    private boolean oldestFirst = true;
    private long openCustomerId = 0;

    DebtUi(MainActivity a) { this.a = a; }

    void resetOpen() { openCustomerId = 0; }

    /** System Back from a ledger returns to the list, not out. */
    boolean backToList() {
        if (openCustomerId <= 0) return false;
        openCustomerId = 0;
        refresh();
        return true;
    }

    View build() {
        LinearLayout root = Ui.col(a);
        root.setBackgroundColor(Ui.PAPER);
        page = Ui.col(a);
        page.setPadding(Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 16));
        ScrollView scroll = Ui.scroll(a, page);
        LinearLayout.LayoutParams slp = Ui.lp(
                ViewGroup.LayoutParams.MATCH_PARENT, 0);
        slp.weight = 1;
        root.addView(scroll, slp);
        // «زبون جديد» fixed above the tab bar, never scrolled away
        stickyAdd = Ui.button(a, "+  زبون جديد", true);
        stickyAdd.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showCustomerForm(null); }
        });
        LinearLayout.LayoutParams abp = Ui.lpW();
        abp.setMargins(Ui.dp(a, 16), Ui.dp(a, 8), Ui.dp(a, 16), Ui.dp(a, 12));
        root.addView(stickyAdd, abp);
        return root;
    }

    void refresh() {
        if (page == null) return;
        page.removeAllViews();
        if (openCustomerId > 0) {
            Db.Customer c = a.db.customer(openCustomerId);
            if (c != null) {
                if (stickyAdd != null) stickyAdd.setVisibility(View.GONE);
                buildDetail(c);
                return;
            }
            openCustomerId = 0;
        }
        if (stickyAdd != null) stickyAdd.setVisibility(View.VISIBLE);
        buildList();
    }

    static String fmtDay(long ts) {
        long startToday = Db.startOfToday();
        String time = Money.iso(new SimpleDateFormat("HH:mm", Locale.US).format(new Date(ts)));
        if (ts >= startToday) return "اليوم — " + time;
        if (ts >= startToday - 86400000L) return "أمس — " + time;
        java.util.Calendar c = java.util.Calendar.getInstance();
        int year = c.get(java.util.Calendar.YEAR);
        c.setTimeInMillis(ts);
        String pattern = c.get(java.util.Calendar.YEAR) == year
                ? "d MMMM" : "d MMMM yyyy";
        return Ui.arabicDate(pattern, new Date(ts)) + " — " + time;
    }

    private String listQuery = "";

    private void buildList() {
        List<Db.Customer> customers = a.db.customers();
        long total = 0;
        int owing = 0;
        for (Db.Customer c : customers)
            if (c.balance > 0) { owing++; total += c.balance; }

        LinearLayout hero = Ui.row(a);
        hero.setBackground(Ui.bg(Ui.INK, Ui.R_HERO, a));
        hero.setPadding(Ui.dp(a, 20), Ui.dp(a, 18), Ui.dp(a, 20), Ui.dp(a, 18));
        LinearLayout heroInfo = Ui.col(a);
        LinearLayout.LayoutParams hip = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        hip.weight = 1;
        heroInfo.addView(Ui.text(a, "الدين الكلي", 13.5f, Ui.semi(), Ui.ON_DARK_MUTED));
        heroInfo.addView(Ui.heroValue(a, Money.fmt(total)));
        hero.addView(heroInfo, hip);
        TextView side = Ui.text(a, owing + " عليهم دين",
                13.5f, Ui.med(), Ui.ON_DARK_MUTED);
        side.setGravity(Gravity.END);
        hero.addView(side);
        page.addView(hero, Ui.lpW());

        LinearLayout secRow = Ui.row(a);
        LinearLayout.LayoutParams srp = Ui.lpW();
        srp.topMargin = Ui.dp(a, 22); srp.bottomMargin = Ui.dp(a, 10);
        secRow.addView(Ui.text(a, "الزبائن", 16, Ui.bold(), Ui.INK));
        page.addView(secRow, srp);

        LinearLayout sortRow = Ui.row(a);
        final TextView chipOld = Ui.chip(a, "الأقدم أولًا", oldestFirst);
        final TextView chipBig = Ui.chip(a, "الأكبر أولًا", !oldestFirst);
        sortRow.addView(chipOld);
        sortRow.addView(chipBig);
        LinearLayout.LayoutParams sorp = Ui.lpW();
        sorp.bottomMargin = Ui.dp(a, 12);
        page.addView(sortRow, sorp);
        chipOld.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                oldestFirst = true; refresh();
            }
        });
        chipBig.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                oldestFirst = false; refresh();
            }
        });
        final EditText search = Ui.input(a, "ابحث باسم الزبون…", false, false);
        search.setText(listQuery);
        page.addView(Ui.field(a, "البحث", search));
        final LinearLayout rowsBox = Ui.col(a);
        page.addView(rowsBox, Ui.lpW());
        final Runnable renderRows = new Runnable() {
            @Override public void run() {
                rowsBox.removeAllViews();
                List<Db.Customer> found = a.db.customers(listQuery);
                sortCustomers(found);
                if (found.isEmpty()) {
                    rowsBox.addView(Ui.emptyState(a,
                            listQuery.isEmpty() ? "ما كاش زبائن"
                                    : "ما كاش زبون بهذا الاسم", "",
                            listQuery.isEmpty() ? "+  زبون جديد" : null,
                            new View.OnClickListener() {
                                @Override public void onClick(View v) {
                                    showCustomerForm(null);
                                }
                            }));
                    return;
                }
                for (final Db.Customer c : found) {
                    rowsBox.addView(customerRow(c));
                }
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int x, int y, int z) {}
            @Override public void onTextChanged(CharSequence s, int x, int y, int z) {
                listQuery = s.toString();
                renderRows.run();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        renderRows.run();

        List<Db.Customer> archived = a.db.archivedCustomers();
        if (!archived.isEmpty()) {
            TextView sec = Ui.text(a, "مؤرشفين", 16, Ui.bold(), Ui.INK);
            LinearLayout.LayoutParams secp = Ui.lpW();
            secp.topMargin = Ui.dp(a, 24); secp.bottomMargin = Ui.dp(a, 10);
            page.addView(sec, secp);
            for (final Db.Customer c : archived) {
                LinearLayout rowL = Ui.row(a);
                rowL.setPadding(Ui.dp(a, 2), Ui.dp(a, 11), Ui.dp(a, 2), Ui.dp(a, 11));
                TextView n = Ui.text(a, c.name, 15, Ui.semi(), Ui.MUTED);
                LinearLayout.LayoutParams nlp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                nlp.weight = 1;
                rowL.addView(n, nlp);
                rowL.addView(Ui.badge(a, "مؤرشف", false));
                rowL.setClickable(true);
                Ui.pressable(rowL);
                rowL.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        a.confirmDialog("ترجّع " + c.name + "؟", null, "رجّع",
                                new Runnable() {
                                    @Override public void run() {
                                        if (a.db.unarchiveCustomer(c.id)) {
                                            refresh();
                                            a.updateDebtDot();
                                            Ui.toast(a, "ترجّع");
                                        }
                                    }
                                });
                    }
                });
                page.addView(rowL, Ui.lpW());
                page.addView(Ui.hairline(a));
            }
        }
    }

    /** Owing first: oldest debt first (collection order) or biggest
     *  first; settled/credit after, by balance. */
    private void sortCustomers(List<Db.Customer> list) {
        java.util.Collections.sort(list,
                new java.util.Comparator<Db.Customer>() {
            @Override public int compare(Db.Customer x, Db.Customer y) {
                boolean xo = x.balance > 0, yo = y.balance > 0;
                if (xo != yo) return xo ? -1 : 1;
                if (xo && oldestFirst) {
                    long xt = x.oldestDebtTs > 0 ? x.oldestDebtTs : Long.MAX_VALUE;
                    long yt = y.oldestDebtTs > 0 ? y.oldestDebtTs : Long.MAX_VALUE;
                    if (xt != yt) return xt < yt ? -1 : 1;
                }
                if (x.balance != y.balance)
                    return x.balance > y.balance ? -1 : 1;
                return x.name.compareTo(y.name);
            }
        });
    }

    private View customerRow(final Db.Customer c) {

        LinearLayout rowL = Ui.row(a);
        rowL.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE, 1, 18, a));
        rowL.setPadding(Ui.dp(a, 14), Ui.dp(a, 12), Ui.dp(a, 14), Ui.dp(a, 12));
        rowL.addView(a.avatar(c.name, 50));
        LinearLayout info = Ui.col(a);
        LinearLayout.LayoutParams ilp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.weight = 1; ilp.setMarginStart(Ui.dp(a, 12));
        TextView nameLbl = Ui.text(a, c.name, 16, Ui.semi(), Ui.INK);
        nameLbl.setMaxLines(1);
        nameLbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(nameLbl);
        String sub = c.balance > 0 && c.oldestDebtTs > 0
                ? "الدين " + Money.debtAgeLabel(c.oldestDebtTs,
                        System.currentTimeMillis())
                : c.lastTs > 0 ? fmtDay(c.lastTs) : "—";
        info.addView(Ui.text(a, sub, 13, Ui.reg(),
                c.balance > 0 && c.oldestDebtTs > 0
                        && Money.debtAgeDays(c.oldestDebtTs,
                                System.currentTimeMillis()) >= 30
                        ? Ui.DANGER : Ui.MUTED));
        if (c.debtLimit > 0 && c.balance > 0) {
            info.addView(limitBar(c));
        }
        rowL.addView(info, ilp);
        LinearLayout balBox = Ui.col(a);
        balBox.setGravity(Gravity.END);
        if (c.balance > 0) {
            balBox.addView(Ui.text(a, Money.fmt(c.balance), 17, Ui.bold(), Ui.INK));
            TextView onLbl = Ui.text(a, "عليه", 12, Ui.reg(), Ui.MUTED);
            onLbl.setGravity(Gravity.END);
            balBox.addView(onLbl, Ui.lpW());
        } else if (c.balance < 0) {
            balBox.addView(Ui.text(a, Money.fmt(-c.balance), 17, Ui.bold(), Ui.INK));
            TextView onLbl = Ui.text(a, "عندو عندنا", 12, Ui.reg(), Ui.MUTED);
            onLbl.setGravity(Gravity.END);
            balBox.addView(onLbl, Ui.lpW());
        } else {
            balBox.addView(Ui.text(a, "0 دج", 15, Ui.semi(), Ui.MUTED));
        }
        rowL.addView(balBox);
        LinearLayout.LayoutParams chp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        chp.setMarginStart(Ui.dp(a, 6));
        rowL.addView(Ui.icon(a, R.drawable.ic_chev, Ui.MUTED, 20), chp);
        rowL.setClickable(true);
        Ui.label(rowL, c.name + (c.balance > 0
                ? " — عليه " + Money.fmt(c.balance)
                : c.balance < 0 ? " — عندو عندنا " + Money.fmt(-c.balance)
                : " — الرصيد 0 دج"));
        Ui.pressable(rowL);
        rowL.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openCustomerId = c.id;
                refresh();
            }
        });
        LinearLayout.LayoutParams rp = Ui.lpW();
        rp.bottomMargin = Ui.dp(a, 10);
        rowL.setLayoutParams(rp);
        return rowL;
    }

    private View limitBar(Db.Customer c) {
        LinearLayout wrap = Ui.col(a);
        LinearLayout.LayoutParams wp = Ui.lpW();
        wp.topMargin = Ui.dp(a, 7);
        wp.setMarginEnd(Ui.dp(a, 10)); // bar never runs under the balance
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
        long pct = c.debtLimit > 0
                ? Math.round(c.balance * 100.0 / c.debtLimit) : 0;
        TextView lbl = Ui.text(a, "الحد " + Money.fmt(c.debtLimit)
                + " · " + Money.iso(pct + "%")
                + (c.balance < c.debtLimit
                        ? " · بقى " + Money.fmt(c.debtLimit - c.balance)
                        : " · فات الحد"),
                12, Ui.reg(), c.balance > c.debtLimit ? Ui.DANGER : Ui.MUTED);
        LinearLayout.LayoutParams llp = Ui.lpW();
        llp.topMargin = Ui.dp(a, 5);
        wrap.addView(lbl, llp);
        wrap.setContentDescription("حد الدين " + Money.fmt(c.debtLimit)
                + "، مستعمل " + pct + " بالمئة");
        return wrap;
    }

    private void buildDetail(final Db.Customer c) {
        LinearLayout back = Ui.row(a);
        back.setMinimumHeight(Ui.dp(a, 48));
        back.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 10));
        back.addView(Ui.icon(a, R.drawable.ic_back, Ui.INK, 20));
        TextView backLbl = Ui.text(a, "الزبائن", 15, Ui.semi(), Ui.INK);
        LinearLayout.LayoutParams blp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.setMarginStart(Ui.dp(a, 6));
        back.addView(backLbl, blp);
        back.setClickable(true);
        Ui.label(back, "ارجع للزبائن");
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
        if (!c.phone.isEmpty()) {
            TextView phoneLbl = Ui.text(a, c.phone, 13.5f, Ui.reg(), Ui.MUTED);
            Ui.ltr(phoneLbl);
            headInfo.addView(phoneLbl);
        }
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
        Ui.label(editBtn, "عدّل الزبون");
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
        bcInfo.addView(Ui.heroValue(a, Money.fmt(Math.abs(c.balance))));
        if (c.balance > 0 && c.oldestDebtTs > 0) {
            bcInfo.addView(Ui.text(a, "أقدم دين "
                    + Money.debtAgeLabel(c.oldestDebtTs,
                            System.currentTimeMillis())
                    + " — " + fmtDay(c.oldestDebtTs),
                    13, Ui.reg(), Ui.ON_DARK_MUTED));
        }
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

        LinearLayout actions2 = Ui.row(a);
        LinearLayout.LayoutParams a2p = Ui.lpW();
        a2p.topMargin = Ui.dp(a, 10);
        TextView manualBtn = Ui.softButton(a, "قيد يدوي");
        LinearLayout.LayoutParams mbp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        mbp.weight = 1; mbp.setMarginEnd(Ui.dp(a, 10));
        manualBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showManualEntry(c); }
        });
        actions2.addView(manualBtn, mbp);
        TextView statementBtn = Ui.softButton(a, "كشف حساب PDF");
        LinearLayout.LayoutParams sbp = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbp.weight = 1;
        statementBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Receipt.shareStatement(a, c);
            }
        });
        actions2.addView(statementBtn, sbp);
        page.addView(actions2, a2p);

        TextView sec = Ui.text(a, "الحركات", 16, Ui.bold(), Ui.INK);
        LinearLayout.LayoutParams secp = Ui.lpW();
        secp.topMargin = Ui.dp(a, 24); secp.bottomMargin = Ui.dp(a, 6);
        page.addView(sec, secp);

        List<Db.DebtEntry> entries = a.db.ledger(c.id);
        if (entries.isEmpty()) {
            page.addView(Ui.emptyState(a, "ما كاش حركات", "",
                    "قيد يدوي", new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            showManualEntry(c);
                        }
                    }));
            return;
        }
        long[] running = new long[entries.size()];
        long run = 0;
        for (int i = 0; i < entries.size(); i++) {
            Db.DebtEntry e = entries.get(i);
            run += "charge".equals(e.type) ? e.amount : -e.amount;
            running[i] = run;
        }
        final java.util.Set<Long> reversedIds = new java.util.HashSet<Long>();
        for (Db.DebtEntry e : entries) if (e.reversedOf > 0) reversedIds.add(e.reversedOf);
        for (int i = entries.size() - 1; i >= 0; i--) {
            final Db.DebtEntry e = entries.get(i);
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
            String what = entryLabel(e)
                    + (e.note.isEmpty() ? "" : " — " + e.note)
                    + (reversedIds.contains(e.id) ? " · معكوس" : "");
            TextView whatLbl = Ui.text(a, what, 15, Ui.semi(), Ui.INK);
            whatLbl.setMaxLines(2);
            info.addView(whatLbl);
            info.addView(Ui.text(a, fmtDay(e.ts), 13, Ui.reg(), Ui.MUTED));
            rowL.addView(info, ilp);
            LinearLayout amtBox = Ui.col(a);
            amtBox.setGravity(Gravity.END);
            amtBox.addView(Ui.text(a, Money.iso((isPay ? "− " : "+ ")
                            + Money.num(e.amount) + " دج"),
                    16, Ui.bold(), Ui.INK));
            amtBox.addView(Ui.text(a, running[i] < 0
                            ? "عندو عندنا: " + Money.fmt(-running[i])
                            : "الباقي: " + Money.fmt(running[i]),
                    12.5f, Ui.reg(), Ui.MUTED));
            rowL.addView(amtBox);
            rowL.setClickable(true);
            Ui.pressable(rowL);
            rowL.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    showEntryActions(c, e, reversedIds.contains(e.id));
                }
            });
            page.addView(rowL, Ui.lpW());
            if (i > 0) page.addView(Ui.hairline(a));
        }
    }

    private static String entryLabel(Db.DebtEntry e) {
        if ("opening".equals(e.kind)) return "دين قديم";
        if ("manual".equals(e.kind))
            return "payment".equals(e.type) ? "خلاص يدوي" : "قيد يدوي";
        if ("reversal".equals(e.kind)) return "عكس قيد";
        if ("cancel_sale".equals(e.kind)) return "إلغاء بيعة";
        return "payment".equals(e.type) ? "خلاص" : "على الدين";
    }

    /** Tap a ledger row: reverse it (linked, documented), or cancel the
     *  sale behind a sale charge so stock/profit reverse too. */
    private void showEntryActions(final Db.Customer c, final Db.DebtEntry e,
                                  boolean alreadyReversed) {
        LinearLayout body = Ui.sheetBody(a, entryLabel(e) + " — " + Money.fmt(e.amount),
                (e.note.isEmpty() ? "" : e.note + "\n") + fmtDay(e.ts));
        final AlertDialog[] holder = new AlertDialog[1];
        if (alreadyReversed) {
            body.addView(Ui.badge(a, "معكوس", false));
        } else if (e.saleId > 0 && "charge".equals(e.type)) {
            TextView receipt = Ui.softButton(a, "الفاتورة");
            receipt.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    holder[0].dismiss();
                    Receipt.show(a, e.saleId);
                }
            });
            body.addView(receipt, Ui.lpW());
            TextView cancel = Ui.button(a, "الغي البيعة", false);
            LinearLayout.LayoutParams cp = Ui.lpW();
            cp.topMargin = Ui.dp(a, 10);
            cancel.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    holder[0].dismiss();
                    Receipt.confirmCancelSale(a, e.saleId);
                }
            });
            body.addView(cancel, cp);
        } else if (!"reversal".equals(e.kind) && !"cancel_sale".equals(e.kind)) {
            TextView reverse = Ui.button(a, "اعكس القيد", false);
            reverse.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    holder[0].dismiss();
                    showReverseDialog(c, e);
                }
            });
            body.addView(reverse, Ui.lpW());
        }
        TextView close = Ui.softButton(a, "سكّر");
        LinearLayout.LayoutParams clp = Ui.lpW();
        clp.topMargin = Ui.dp(a, 10);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { holder[0].dismiss(); }
        });
        body.addView(close, clp);
        holder[0] = Ui.sheet(a, Ui.scroll(a, body));
    }

    private void showReverseDialog(final Db.Customer c, final Db.DebtEntry e) {
        LinearLayout body = Ui.sheetBody(a, "عكس — " + Money.fmt(e.amount),
                e.note.isEmpty() ? null : e.note);
        final EditText reason = Ui.input(a, "السبب", false, false);
        body.addView(Ui.field(a, "السبب", reason));
        LinearLayout actions = Ui.row(a);
        TextView cancel = Ui.softButton(a, "إلغاء");
        LinearLayout.LayoutParams c1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1.weight = 1; c1.setMarginEnd(Ui.dp(a, 10));
        actions.addView(cancel, c1);
        TextView ok = Ui.button(a, "اعكس", true);
        LinearLayout.LayoutParams c2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(ok, c2);
        body.addView(actions, Ui.lpW());
        final AlertDialog d = Ui.sheetWithKeyboard(a, Ui.scroll(a, body), reason);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                long id = a.db.reverseEntry(e.id, reason.getText().toString());
                if (id <= 0) { Ui.toast(a, "ما تعكسش — عاود"); return; }
                d.dismiss();
                refresh();
                a.updateDebtDot();
                Ui.toast(a, "تعكس القيد");
            }
        });
    }

    /** Manual entry: عليه (charge, no sale) or خلاص نقدي (payment). */
    private void showManualEntry(final Db.Customer c) {
        LinearLayout body = Ui.sheetBody(a, "قيد يدوي — " + c.name, null);
        final boolean[] charge = {true};
        LinearLayout chips = Ui.row(a);
        final TextView chipCharge = Ui.chip(a, "عليه", true);
        final TextView chipPay = Ui.chip(a, "خلاص", false);
        chips.addView(chipCharge);
        chips.addView(chipPay);
        LinearLayout.LayoutParams chp = Ui.lpW();
        chp.bottomMargin = Ui.dp(a, 14);
        body.addView(chips, chp);
        chipCharge.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                charge[0] = true;
                chipCharge.setBackground(Ui.bg(Ui.INK, 99, a));
                chipCharge.setTextColor(Ui.PAPER);
                chipPay.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE_STRONG, 1, 99, a));
                chipPay.setTextColor(Ui.INK2);
            }
        });
        chipPay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                charge[0] = false;
                chipPay.setBackground(Ui.bg(Ui.INK, 99, a));
                chipPay.setTextColor(Ui.PAPER);
                chipCharge.setBackground(Ui.bgStroke(Ui.PAPER, Ui.LINE_STRONG, 1, 99, a));
                chipCharge.setTextColor(Ui.INK2);
            }
        });
        final EditText amount = Ui.input(a, "0", true, false);
        body.addView(Ui.field(a, "المبلغ (دج)", amount));
        final EditText note = Ui.input(a, "ملاحظة", false, false);
        body.addView(Ui.field(a, "ملاحظة", note));
        LinearLayout actions = Ui.row(a);
        TextView cancel = Ui.softButton(a, "إلغاء");
        LinearLayout.LayoutParams c1 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c1.weight = 1; c1.setMarginEnd(Ui.dp(a, 10));
        actions.addView(cancel, c1);
        TextView ok = Ui.button(a, "سجّل", true);
        LinearLayout.LayoutParams c2 = Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        c2.weight = 1;
        actions.addView(ok, c2);
        body.addView(actions, Ui.lpW());
        final AlertDialog d = Ui.sheetWithKeyboard(a, Ui.scroll(a, body), amount);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                long amt = Ui.parseLong(amount);
                if (!Money.validAmount(amt)) {
                    Ui.toast(a, amt <= 0 ? "اكتب المبلغ"
                            : "المبلغ كبير بزاف — تأكد");
                    return;
                }
                long id = a.db.addManualEntry(c.id, charge[0], amt,
                        note.getText().toString());
                if (id <= 0) { Ui.toast(a, "ما تسجلش — عاود"); return; }
                d.dismiss();
                refresh();
                a.updateDebtDot();
                Ui.toast(a, Money.fmt(amt));
            }
        });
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
                if (!Money.validAmount(amt)) {
                    Ui.toast(a, amt <= 0 ? "اكتب المبلغ"
                            : "المبلغ كبير بزاف — تأكد");
                    return;
                }
                String note = c.balance <= 0 ? "دفع مسبق"
                        : amt == c.balance ? "خلّص كلش"
                        : amt < c.balance ? "خلاص جزئي" : "خلاص + زيادة";
                if (a.db.addPayment(c.id, amt, note) <= 0) {
                    Ui.toast(a, "ما تسجلش — عاود");
                    return;
                }
                d.dismiss();
                refresh();
                a.updateDebtDot();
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
        final EditText opening = Ui.input(a, "0", true, false);
        if (isNew) body.addView(Ui.field(a, "دين قديم (دج)", opening));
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
            del.setMinHeight(Ui.dp(a, 48));
            del.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 4));
            del.setClickable(true);
            body.addView(del, Ui.lpW());
            del.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Db.Customer cur = a.db.customerAny(existing.id);
                    if (cur == null) return;
                    long entries = a.db.customerEntryCount(existing.id);
                    if (cur.balance != 0) {
                        String bal = cur.balance > 0
                                ? "عليه " + Money.fmt(cur.balance)
                                : "عندو عندنا " + Money.fmt(-cur.balance);
                        a.confirmDialog("ما يتحذفش",
                                bal + " · " + entries + " حركة\nخلّص ولا صحّح أولًا.",
                                "فهمت", new Runnable() {
                                    @Override public void run() {}
                                });
                        return;
                    }
                    String desc = "الرصيد 0 دج · " + entries + " حركة"
                            + (entries > 0 ? "\nيتأرشف — الحركات تبقى." : "");
                    a.confirmDialog("تحذف " + existing.name + "؟", desc, "احذف",
                            new Runnable() {
                                @Override public void run() {
                                    int r = a.db.deleteCustomer(existing.id);
                                    if (r == Db.DELETE_BLOCKED) {
                                        Ui.toast(a, "ما تحذفش");
                                        return;
                                    }
                                    openCustomerId = 0;
                                    refresh();
                                    a.updateDebtDot();
                                                        Ui.toast(a, r == Db.ARCHIVED ? "تأرشف" : "تحذف");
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
                final String n = name.getText().toString().trim()
                        .replaceAll("\\s+", " ");
                if (n.length() < 2) {
                    Ui.toast(a, "اكتب اسم الزبون");
                    name.requestFocus();
                    return;
                }
                final long limitVal = Ui.parseLong(limit);
                final long openingVal = isNew ? Ui.parseLong(opening) : 0;
                if (!Money.validLimit(limitVal)
                        || openingVal < 0
                        || (openingVal > 0 && !Money.validAmount(openingVal))) {
                    Ui.toast(a, "المبلغ كبير بزاف — تأكد");
                    return;
                }
                final String phoneVal = phone.getText().toString().trim();
                a.warnDuplicateCustomer(n, phoneVal,
                        isNew ? 0 : existing.id, new Runnable() {
                    @Override public void run() {
                        if (isNew) {
                            long id = a.db.addCustomer(n, phoneVal, limitVal);
                            if (id <= 0) {
                                Ui.toast(a, "ما تزادش — عاود");
                                return;
                            }
                            if (openingVal > 0 && a.db.addOpeningBalance(
                                    id, openingVal, "دين قديم") <= 0) {
                                Ui.toast(a,
                                        "تزاد الزبون — الدين القديم ما تسجلش");
                                d.dismiss();
                                refresh();
                                a.updateDebtDot();
                                return;
                            }
                            name.setText("");
                        } else {
                            existing.name = n;
                            existing.phone = phoneVal;
                            existing.debtLimit = limitVal;
                            if (!a.db.updateCustomer(existing)) {
                                Ui.toast(a, "ما تسجلش — عاود");
                                return;
                            }
                        }
                        d.dismiss();
                        refresh();
                        a.updateDebtDot();
                        Ui.toast(a, "تسجّل");
                    }
                });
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
