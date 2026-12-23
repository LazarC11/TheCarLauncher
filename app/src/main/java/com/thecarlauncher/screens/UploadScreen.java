package com.thecarlauncher.screens;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.thecarlauncher.LauncherActivity;
import com.thecarlauncher.R;
import com.thecarlauncher.mib.Mib;
import com.thecarlauncher.util.ApkUpload;

/**
 * The factory app upload, laid out like the Software update progress page: a spinner and title,
 * OK / N/A / NOK / Remaining, then one bar per item (the report, each app, the list of apps) with
 * where it goes in the developer's repository under it.
 */
public class UploadScreen extends Screen implements ApkUpload.Watcher {
    private static final int RED = 0xFFE04545;
    private LinearLayout list;

    public UploadScreen(LauncherActivity act) { super(act); }

    private String s(String sr, String en) { return Mib.t(act, sr, en); }

    @Override
    public String title() { return s("Slanje aplikacija", "App upload"); }

    @Override
    public boolean hasOwnBack() { return true; }

    @Override
    public boolean onBack() { return false; }

    @Override
    protected View create(ViewGroup parent) {
        LinearLayout r = new LinearLayout(act);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, Mib.px(act, 14), 0, 0);

        LinearLayout head = new LinearLayout(act);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Mib.px(act, 30), 0, Mib.px(act, 26), Mib.px(act, 10));
        head.addView(Mib.text(act, title(), 40, Mib.semibold(act), Mib.WHITE),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout back = new FrameLayout(act);
        back.setBackground(Mib.box(act));
        back.addView(Mib.icon(act, R.drawable.ui_ic_back, Mib.WHITE),
                new FrameLayout.LayoutParams(Mib.px(act, 30), Mib.px(act, 30), Gravity.CENTER));
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { act.goBack(); }
        });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(Mib.px(act, 70), Mib.px(act, 54));
        bl.leftMargin = Mib.px(act, 10);
        head.addView(back, bl);
        r.addView(head);

        View rule = new View(act);
        rule.setBackgroundColor(Mib.BLUE);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(2, Mib.px(act, 2.4f)));
        rl.leftMargin = Mib.px(act, 12);
        rl.rightMargin = Mib.px(act, 12);
        r.addView(rule, rl);

        ScrollView scroll = new ScrollView(act);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Mib.px(act, 8), Mib.px(act, 6), Mib.px(act, 40), Mib.px(act, 16));
        scroll.addView(list);
        r.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        render();
        return r;
    }

    @Override
    public void onShow() {
        ApkUpload.addWatcher(this);
        render();
    }

    @Override
    public void onHide() { ApkUpload.removeWatcher(this); }

    @Override
    public void onUploadProgress() { render(); }

    private void render() {
        if (list == null) return;
        list.removeAllViews();
        java.util.List<ApkUpload.Item> items = ApkUpload.items();
        boolean running = ApkUpload.running();
        boolean waiting = ApkUpload.waiting(act);
        int ok = 0, na = 0, nok = 0, left = 0;
        for (ApkUpload.Item it : items) {
            if (it.state == ApkUpload.DONE) ok++;
            else if (it.state == ApkUpload.THERE || it.state == ApkUpload.SKIPPED) na++;
            else if (it.state == ApkUpload.FAILED) nok++;
            else left++;
        }
        boolean failed = !running && (ApkUpload.failedRun() || nok > 0);
        boolean done = !running && !items.isEmpty() && !failed && left == 0;

        LinearLayout top = new LinearLayout(act);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Mib.px(act, 26), Mib.px(act, 12), 0, Mib.px(act, 6));
        if (running) top.addView(spinner(), spinnerLp());
        String head = running ? s("Slanje fabričkih aplikacija u toku…", "Sending the factory apps…")
                : failed ? s("Slanje nije uspelo", "Upload failed")
                : done ? s("Slanje završeno", "Upload finished")
                : waiting ? s("Čeka internet", "Waiting for the internet")
                : s("Nema ništa za slanje", "Nothing to send");
        top.addView(Mib.text(act, head, 32, Mib.semibold(act), Mib.WHITE));
        list.addView(top);

        if (items.isEmpty()) {
            note(s("Fabričke aplikacije idu uz svaki izveštaj o uređaju (Setup → Android sistem → Izveštaj o uređaju).",
                    "The factory apps go with every device report (Setup → Android system → Device report)."));
            note(com.thecarlauncher.util.ApkUpload.lastResult(act));
            if (waiting) key(s("Pošalji sada", "Send now"), new Runnable() {
                public void run() { ApkUpload.retryNow(act); render(); }
            });
            return;
        }

        LinearLayout counts = new LinearLayout(act);
        counts.setPadding(Mib.px(act, 26), Mib.px(act, 6), Mib.px(act, 10), Mib.px(act, 4));
        String[] c = {"OK: " + ok, "N/A: " + na, "NOK: " + nok, s("Preostalo: ", "Remaining: ") + left};
        for (String t : c) {
            counts.addView(Mib.text(act, t, 28, Mib.semibold(act), Mib.WHITE),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, t.startsWith("R") || t.startsWith("P") ? 1.6f : 1f));
        }
        list.addView(counts);
        if (ApkUpload.shownFolder() != null) {
            note(s("U", "To") + ": " + ApkUpload.repoPath(ApkUpload.shownFolder()));
        }

        for (ApkUpload.Item it : items) {
            boolean bad = it.state == ApkUpload.FAILED;
            LinearLayout line = new LinearLayout(act);
            line.setOrientation(LinearLayout.VERTICAL);
            line.setPadding(Mib.px(act, 26), Mib.px(act, 8), Mib.px(act, 10), Mib.px(act, 2));
            LinearLayout labelRow = new LinearLayout(act);
            labelRow.addView(Mib.text(act, it.label, 22, Mib.semibold(act), Mib.WHITE),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            String right = bad ? "NOK"
                    : it.state == ApkUpload.DONE ? "OK"
                    : it.state == ApkUpload.THERE ? s("već postoji", "already there")
                    : it.state == ApkUpload.SKIPPED ? s("preskočeno", "skipped") + (it.note != null ? " (" + it.note + ")" : "")
                    : it.state == ApkUpload.SENDING ? (it.pct < 0 ? "…" : it.pct + " %") : "";
            labelRow.addView(Mib.text(act, right, 26, Mib.semibold(act), bad ? RED : Mib.WHITE));
            line.addView(labelRow);
            com.thecarlauncher.mib.MibProgress track = new com.thecarlauncher.mib.MibProgress(act).noKnob();
            int p = it.state == ApkUpload.DONE || it.state == ApkUpload.THERE || bad ? 100
                    : it.state == ApkUpload.SENDING ? Math.max(0, it.pct) : 0;
            track.setFraction(p / 100f);
            if (bad) track.setFillColor(RED);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Mib.px(act, 16));
            tl.topMargin = Mib.px(act, 4);
            line.addView(track, tl);
            TextView dest = Mib.text(act, bad && it.note != null ? it.note : it.dest, 18, Mib.regular(act), bad ? RED : Mib.GREY);
            dest.setPadding(0, Mib.px(act, 2), 0, 0);
            line.addView(dest);
            list.addView(line);
        }
        if (failed) {
            note(s("Pokušaće ponovo sam, tiho, najviše na svakih 6 sati.", "It tries again by itself, quietly, at most every 6 hours."));
            key(s("Pokušaj ponovo", "Try again"), new Runnable() {
                public void run() { ApkUpload.retryNow(act); render(); }
            });
        }
    }

    private ImageView spinner() {
        ImageView spin = new ImageView(act);
        android.graphics.drawable.AnimationDrawable a = new android.graphics.drawable.AnimationDrawable();
        int[] f = {R.drawable.ui_spin_11, R.drawable.ui_spin_10, R.drawable.ui_spin_09, R.drawable.ui_spin_08,
                R.drawable.ui_spin_07, R.drawable.ui_spin_06, R.drawable.ui_spin_05, R.drawable.ui_spin_04,
                R.drawable.ui_spin_03, R.drawable.ui_spin_02, R.drawable.ui_spin_01, R.drawable.ui_spin_00};
        for (int id : f) a.addFrame(act.getDrawable(id).mutate(), 60);
        a.setOneShot(false);
        a.setColorFilter(new android.graphics.PorterDuffColorFilter(Mib.BLUE, android.graphics.PorterDuff.Mode.SRC_IN));
        spin.setImageDrawable(a);
        a.start();
        return spin;
    }

    private LinearLayout.LayoutParams spinnerLp() {
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(Mib.px(act, 40), Mib.px(act, 40));
        sl.rightMargin = Mib.px(act, 16);
        return sl;
    }

    private void key(String text, final Runnable r) {
        LinearLayout bottom = new LinearLayout(act);
        bottom.setGravity(Gravity.RIGHT);
        bottom.setPadding(0, Mib.px(act, 18), Mib.px(act, 10), 0);
        TextView key = Mib.text(act, text, 28, Mib.regular(act), Mib.WHITE);
        key.setGravity(Gravity.CENTER);
        key.setBackground(Mib.box(act));
        Mib.pressText(key);
        key.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { r.run(); }
        });
        bottom.addView(key, new LinearLayout.LayoutParams(Mib.px(act, 260), Mib.px(act, 54)));
        list.addView(bottom);
    }

    private void note(String text) {
        TextView n = Mib.text(act, text, 22, Mib.regular(act), Mib.GREY);
        n.setSingleLine(false);
        n.setMaxLines(4);
        n.setPadding(Mib.px(act, 30), Mib.px(act, 10), Mib.px(act, 24), Mib.px(act, 6));
        list.addView(n);
    }
}
