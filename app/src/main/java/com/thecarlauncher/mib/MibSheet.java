package com.thecarlauncher.mib;

import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.thecarlauncher.LauncherActivity;
import com.thecarlauncher.R;

/**
 * A menu page inside the current tab, in the Setup design: title with the back key in its
 * corner, blue rule, light bars with dark text (choices with a tick box, entry fields, steppers)
 * and framed keys at the bottom. Replaces Android's pop-up dialogs. It flips in and out like
 * the other menus inside a tab; Back closes it.
 */
public final class MibSheet {
    private static MibSheet top;

    private final LauncherActivity act;
    private final FrameLayout host;
    private final LinearLayout root, rows, keys;
    private EditText firstField;
    private boolean shown;

    private MibSheet(LauncherActivity act, String title) {
        this.act = act;
        this.host = act.contentFrame();
        root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF000000);
        root.setClickable(true);

        LinearLayout head = new LinearLayout(act);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(px(22), px(8), px(16), px(8));
        TextView t = Mib.text(act, title, 34, Mib.regular(act), Mib.WHITE);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout back = new FrameLayout(act);
        back.setBackground(Mib.box(act));
        back.addView(Mib.icon(act, R.drawable.ui_ic_back, Mib.WHITE),
                new FrameLayout.LayoutParams(px(40), px(40), Gravity.CENTER));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { close(); }
        });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(px(66), px(58));
        bl.leftMargin = px(10);
        head.addView(back, bl);
        root.addView(head);
        View rule = new View(act);
        rule.setBackgroundColor(Mib.BLUE);
        root.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(2, px(2))));

        ScrollView sv = new ScrollView(act);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rows = new LinearLayout(act);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, px(14), 0, px(14));
        sv.addView(rows);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        keys = new LinearLayout(act);
        keys.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        keys.setPadding(px(26), px(8), px(58), px(14));
        keys.setVisibility(View.GONE);
        root.addView(keys);
    }

    /** A new page; fill it, then call show(). */
    public static MibSheet create(LauncherActivity act, String title) {
        return new MibSheet(act, title);
    }

    /** Back: closes the open page. True when there was one. */
    public static boolean back() {
        if (top == null) return false;
        top.close();
        return true;
    }

    /** Another tab opens: the page goes without the flip. */
    public static void dismiss() {
        if (top == null) return;
        MibSheet s = top;
        top = null;
        s.hideKeyboard();
        s.host.removeView(s.root);
    }

    private int px(int v) { return Mib.px(act, v); }

    // ---- Rows ---------------------------------------------------------------------------------

    /** A light bar as on the Setup pages. */
    public LinearLayout bar(String text, String value) {
        LinearLayout row = new LinearLayout(act);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Mib.settingsBar(act));
        row.setPadding(px(26), 0, px(22), 0);
        TextView t = Mib.text(act, text, 30, Mib.regular(act), Mib.BAR_TEXT);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (value != null) {
            TextView v = Mib.text(act, value, 24, Mib.regular(act), Mib.BAR_VALUE);
            v.setGravity(Gravity.RIGHT);
            v.setSingleLine(true);
            LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            vl.leftMargin = px(16);
            v.setMaxWidth(px(380));
            row.addView(v, vl);
        }
        rows.addView(row, barParams());
        return row;
    }

    private LinearLayout.LayoutParams barParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(78));
        lp.leftMargin = px(26);
        lp.rightMargin = px(58);
        lp.bottomMargin = px(8);
        return lp;
    }

    /** A picture at the start of a bar (flag, app icon, …). */
    public void lead(LinearLayout row, View v, int w, int h) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(w), px(h));
        lp.rightMargin = px(18);
        row.addView(v, 0, lp);
    }

    /** One of several choices (tick box); choosing closes the page and runs r. */
    public LinearLayout choice(String text, boolean selected, final Runnable r) {
        LinearLayout row = bar(text, null);
        ImageView box = Mib.icon(act, selected ? R.drawable.ui_ic_check_on : R.drawable.ui_ic_check_off, 0xFF1C1C22);
        row.addView(box, new LinearLayout.LayoutParams(px(46), px(46)));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { closeThen(r); }
        });
        return row;
    }

    /** A plain row; tapping closes the page and runs r. */
    public LinearLayout item(String text, String value, final Runnable r) {
        LinearLayout row = bar(text, value);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { closeThen(r); }
        });
        return row;
    }

    /** A tick box that toggles in place; read it with isChecked(row). */
    public LinearLayout check(String text, boolean on) {
        final LinearLayout row = bar(text, null);
        final ImageView box = Mib.icon(act, on ? R.drawable.ui_ic_check_on : R.drawable.ui_ic_check_off, 0xFF1C1C22);
        row.addView(box, new LinearLayout.LayoutParams(px(46), px(46)));
        row.setTag(on);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean now = !Boolean.TRUE.equals(row.getTag());
                row.setTag(now);
                box.setImageResource(now ? R.drawable.ui_ic_check_on : R.drawable.ui_ic_check_off);
            }
        });
        return row;
    }

    public static boolean isChecked(View row) { return Boolean.TRUE.equals(row.getTag()); }

    /** A stepper bar: the value between − and + keys. */
    public TextView stepper(String text, String value, final Runnable minus, final Runnable plus) {
        LinearLayout row = bar(text, value);
        row.setClickable(false);
        TextView v = (TextView) row.getChildAt(1);
        for (int i = 0; i < 2; i++) {
            final Runnable r = i == 0 ? minus : plus;
            TextView k = Mib.text(act, i == 0 ? "−" : "+", 34, Mib.semibold(act), Mib.BAR_TEXT);
            k.setGravity(Gravity.CENTER);
            k.setBackground(Mib.lightKey(act));
            LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(px(58), px(54));
            kl.leftMargin = px(12);
            row.addView(k, kl);
            k.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View x) { r.run(); }
            });
        }
        return v;
    }

    /** An entry field on a light bar. */
    public EditText field(String label, String hint, String value, boolean number) {
        if (label != null) note(label);
        final EditText f = new EditText(act);
        f.setSingleLine(true);
        f.setHint(hint);
        if (value != null) f.setText(value);
        f.setInputType(number ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS);
        f.setTextColor(Mib.BAR_TEXT);
        f.setHintTextColor(Mib.BAR_VALUE);
        f.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(30));
        f.setTypeface(Mib.regular(act));
        f.setBackground(Mib.settingsBar(act));
        f.setPadding(px(26), 0, px(22), 0);
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        if (value != null) f.setSelection(value.length());
        rows.addView(f, barParams());
        if (firstField == null) firstField = f;
        return f;
    }

    /** Grey text between the bars. */
    public void note(String text) {
        TextView t = Mib.text(act, text, 24, Mib.regular(act), Mib.GREY);
        t.setSingleLine(false);
        t.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        l.leftMargin = px(30);
        l.rightMargin = px(58);
        l.topMargin = px(6);
        l.bottomMargin = px(12);
        rows.addView(t, l);
    }

    /** A framed key at the bottom right (Save, OK, Start, …). closes: close the page first. */
    public TextView key(String label, final boolean closes, final Runnable r) {
        keys.setVisibility(View.VISIBLE);
        TextView k = Mib.text(act, label, 30, Mib.regular(act), Mib.WHITE);
        k.setGravity(Gravity.CENTER);
        k.setPadding(px(26), 0, px(26), 0);
        k.setBackground(Mib.box(act));
        k.setMinWidth(px(180));
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(64));
        kl.leftMargin = px(14);
        keys.addView(k, kl);
        k.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (closes) closeThen(r);
                else if (r != null) r.run();
            }
        });
        return k;
    }

    /** The keyboard's Done key runs r (the page's main key). */
    public void onDone(EditText f, final Runnable r) {
        f.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int id, KeyEvent e) {
                if (id == EditorInfo.IME_ACTION_DONE || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && e.getAction() == KeyEvent.ACTION_DOWN)) {
                    closeThen(r);
                    return true;
                }
                return false;
            }
        });
    }

    // ---- Showing ------------------------------------------------------------------------------

    public void show() {
        if (shown) return;
        shown = true;
        dismiss();
        top = this;
        Mib.swivel(host, false, new Runnable() {
            @Override
            public void run() {
                if (top != MibSheet.this) return;
                host.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                if (firstField != null) {
                    firstField.requestFocus();
                    firstField.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            InputMethodManager im = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
                            if (im != null) im.showSoftInput(firstField, InputMethodManager.SHOW_IMPLICIT);
                        }
                    }, 250);
                }
            }
        });
    }

    public void close() { closeThen(null); }

    private void closeThen(final Runnable after) {
        hideKeyboard();
        if (top != this) {
            if (after != null) after.run();
            return;
        }
        top = null;
        Mib.swivel(host, true, new Runnable() {
            @Override
            public void run() {
                host.removeView(root);
                if (after != null) after.run();
            }
        });
    }

    private void hideKeyboard() {
        if (firstField == null) return;
        InputMethodManager im = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(root.getWindowToken(), 0);
    }
}
