package com.thecarlauncher.screens;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.drawable.Drawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.thecarlauncher.LauncherActivity;
import com.thecarlauncher.R;
import com.thecarlauncher.apps.AppRepository;
import com.thecarlauncher.mib.Mib;
import com.thecarlauncher.mib.MibSheet;
import com.thecarlauncher.util.Theme;
import com.thecarlauncher.util.Ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Dark, touch-friendly dialogs used throughout the launcher. */
public final class Dialogs {
    public interface AppPicked { void onPicked(String pkg); }
    public interface TextEntered { void onText(String text); }
    public interface Chosen { void onChosen(int index); }

    private Dialogs() {}

    /** A message page with one or two keys (replaces Android's alert pop-up). */
    public static void message(LauncherActivity act, String title, String text, String okLabel, final Runnable ok) {
        MibSheet sh = MibSheet.create(act, title);
        sh.note(text);
        if (ok != null) sh.key(Mib.t(act, "Otkaži", "Cancel"), true, null);
        sh.key(okLabel != null ? okLabel : "OK", true, ok);
        sh.show();
    }

    /** Lets the user pick an installed app. {@code noneLabel} adds a "no app" first row. */
    public static void pickApp(final LauncherActivity act, String title, final String noneLabel, final AppPicked cb) {
        List<AppRepository.App> apps = AppRepository.get(act).all();
        List<String> pkgs = new ArrayList<>();
        for (AppRepository.App a : apps) if (!pkgs.contains(a.pkg)) pkgs.add(a.pkg);
        pickPackage(act, title, noneLabel, pkgs, cb);
    }

    public static void pickPackage(final LauncherActivity act, String title, final String noneLabel,
                                   final List<String> pkgs, final AppPicked cb) {
        if (act != null) {
            MibSheet sh = MibSheet.create(act, title);
            final AppRepository repo0 = AppRepository.get(act);
            if (noneLabel != null) {
                LinearLayout r = sh.item(noneLabel, null, new Runnable() {
                    public void run() { cb.onPicked(null); }
                });
                sh.lead(r, com.thecarlauncher.mib.Mib.icon(act, R.drawable.ic_close, com.thecarlauncher.mib.Mib.BAR_VALUE), 40, 40);
            }
            for (final String pkg : pkgs) {
                AppRepository.App a = repo0.findPackage(pkg);
                Drawable d = null;
                String label = pkg;
                if (a != null) {
                    d = a.icon;
                    label = a.label;
                } else {
                    try {
                        d = act.getPackageManager().getApplicationIcon(pkg);
                        label = act.getPackageManager().getApplicationLabel(
                                act.getPackageManager().getApplicationInfo(pkg, 0)).toString();
                    } catch (Exception ignored) {
                    }
                }
                LinearLayout r = sh.item(label, null, new Runnable() {
                    public void run() { cb.onPicked(pkg); }
                });
                ImageView iv = new ImageView(act);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setImageDrawable(d);
                sh.lead(r, iv, 44, 44);
            }
            sh.show();
            return;
        }
        final List<String> rows = new ArrayList<>();
        if (noneLabel != null) rows.add(null);
        rows.addAll(pkgs);
        final AppRepository repo = AppRepository.get(act);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(act, R.layout.row_item, rows) {
            @Override
            public View getView(int pos, View v, ViewGroup parent) {
                if (v == null) v = LayoutInflater.from(act).inflate(R.layout.row_item, parent, false);
                String pkg = rows.get(pos);
                ImageView icon = v.findViewById(R.id.row_icon);
                TextView t = v.findViewById(R.id.row_title);
                v.findViewById(R.id.row_subtitle).setVisibility(View.GONE);
                if (pkg == null) {
                    icon.setImageResource(R.drawable.ic_close);
                    icon.setImageTintList(android.content.res.ColorStateList.valueOf(Theme.TEXT_SECONDARY));
                    t.setText(noneLabel);
                } else {
                    AppRepository.App a = repo.findPackage(pkg);
                    Drawable d = null;
                    String label = pkg;
                    if (a != null) {
                        d = a.icon;
                        label = a.label;
                    } else {
                        try {
                            d = act.getPackageManager().getApplicationIcon(pkg);
                            label = act.getPackageManager().getApplicationLabel(
                                    act.getPackageManager().getApplicationInfo(pkg, 0)).toString();
                        } catch (Exception ignored) {
                        }
                    }
                    icon.setImageDrawable(d);
                    icon.setImageTintList(null);
                    t.setText(label);
                }
                icon.setPadding(0, 0, 0, 0);
                return v;
            }
        };
        new AlertDialog.Builder(act)
                .setTitle(title)
                .setAdapter(adapter, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        cb.onPicked(rows.get(which));
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public static void text(Context c, String title, String hint, String value, final TextEntered cb) {
        if (c instanceof LauncherActivity) {
            final LauncherActivity act = (LauncherActivity) c;
            MibSheet sh = MibSheet.create(act, title);
            final EditText f = sh.field(null, hint, value, false);
            Runnable save = new Runnable() {
                public void run() { cb.onText(f.getText().toString().trim()); }
            };
            sh.onDone(f, save);
            sh.key(Mib.t(act, "Otkaži", "Cancel"), true, null);
            sh.key(Mib.t(act, "Sačuvaj", "Save"), true, save);
            sh.show();
            return;
        }
        final EditText field = new EditText(c);
        field.setSingleLine(true);
        field.setHint(hint);
        field.setText(value);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS);
        field.setTextColor(Theme.TEXT_PRIMARY);
        field.setHintTextColor(Theme.TEXT_DIM);
        if (value != null) field.setSelection(value.length());
        LinearLayout wrap = new LinearLayout(c);
        int p = Ui.dp(c, 20);
        wrap.setPadding(p, Ui.dp(c, 8), p, 0);
        wrap.addView(field, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        cb.onText(field.getText().toString().trim());
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public interface NumberEntered { void onNumber(double value); }
    public interface DatePicked { void onDate(long millis); }
    public interface RefuelEntered { void onRefuel(double litres, double price, boolean full); }

    private static EditText numberField(Context c, String hint, String value) {
        EditText f = new EditText(c);
        f.setSingleLine(true);
        f.setHint(hint);
        if (value != null) f.setText(value);
        f.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        f.setTextColor(Theme.TEXT_PRIMARY);
        f.setHintTextColor(Theme.TEXT_DIM);
        if (value != null) f.setSelection(value.length());
        return f;
    }

    private static double parse(EditText f) {
        try {
            return Double.parseDouble(f.getText().toString().trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static void number(Context c, String title, String hint, String value, final NumberEntered cb) {
        if (c instanceof LauncherActivity) {
            final LauncherActivity act = (LauncherActivity) c;
            MibSheet sh = MibSheet.create(act, title);
            final EditText f = sh.field(null, hint, value, true);
            Runnable ok = new Runnable() {
                public void run() {
                    double v = parse(f);
                    if (v >= 0) cb.onNumber(v);
                }
            };
            sh.onDone(f, ok);
            sh.key(Mib.t(act, "Otkaži", "Cancel"), true, null);
            sh.key("OK", true, ok);
            sh.show();
            return;
        }
        final EditText field = numberField(c, hint, value);
        LinearLayout wrap = new LinearLayout(c);
        int p = Ui.dp(c, 20);
        wrap.setPadding(p, Ui.dp(c, 8), p, 0);
        wrap.addView(field, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        double v = parse(field);
                        if (v >= 0) cb.onNumber(v);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public static void date(Context c, long initial, final DatePicked cb) {
        if (c instanceof LauncherActivity) {
            final LauncherActivity act = (LauncherActivity) c;
            final java.util.Calendar cal0 = java.util.Calendar.getInstance();
            if (initial > 0) cal0.setTimeInMillis(initial);
            cal0.set(java.util.Calendar.HOUR_OF_DAY, 12);
            MibSheet sh = MibSheet.create(act, Mib.t(act, "Datum", "Date"));
            final TextView[] v = new TextView[3];
            final int[] fields = {java.util.Calendar.DAY_OF_MONTH, java.util.Calendar.MONTH, java.util.Calendar.YEAR};
            final String[] names = {Mib.t(act, "Dan", "Day"), Mib.t(act, "Mesec", "Month"), Mib.t(act, "Godina", "Year")};
            final Runnable update = new Runnable() {
                public void run() {
                    v[0].setText(String.valueOf(cal0.get(java.util.Calendar.DAY_OF_MONTH)));
                    v[1].setText(cal0.getDisplayName(java.util.Calendar.MONTH, java.util.Calendar.LONG,
                            com.thecarlauncher.util.Lang.locale(act)));
                    v[2].setText(String.valueOf(cal0.get(java.util.Calendar.YEAR)));
                }
            };
            for (int i = 0; i < 3; i++) {
                final int field = fields[i];
                v[i] = sh.stepper(names[i], "", new Runnable() {
                    public void run() { cal0.add(field, -1); update.run(); }
                }, new Runnable() {
                    public void run() { cal0.add(field, 1); update.run(); }
                });
            }
            update.run();
            sh.key(Mib.t(act, "Otkaži", "Cancel"), true, null);
            sh.key("OK", true, new Runnable() {
                public void run() { cb.onDate(cal0.getTimeInMillis()); }
            });
            sh.show();
            return;
        }
        java.util.Calendar cal = java.util.Calendar.getInstance();
        if (initial > 0) cal.setTimeInMillis(initial);
        new android.app.DatePickerDialog(c, new android.app.DatePickerDialog.OnDateSetListener() {
            @Override
            public void onDateSet(android.widget.DatePicker v, int y, int m, int d) {
                java.util.Calendar out = java.util.Calendar.getInstance();
                out.set(y, m, d, 12, 0, 0);
                cb.onDate(out.getTimeInMillis());
            }
        }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH),
                cal.get(java.util.Calendar.DAY_OF_MONTH)).show();
    }

    /** Fill-up entry: litres, price per litre, and whether the tank was filled to the brim. */
    public static void refuel(Context c, String title, String litresHint, String priceHint, String fullLabel,
                              String lastPrice, final RefuelEntered cb) {
        if (c instanceof LauncherActivity) {
            final LauncherActivity act = (LauncherActivity) c;
            MibSheet sh = MibSheet.create(act, title);
            final EditText litres = sh.field(litresHint, litresHint, null, true);
            final EditText price = sh.field(priceHint, priceHint, lastPrice, true);
            final LinearLayout full = sh.check(fullLabel, true);
            Runnable ok = new Runnable() {
                public void run() {
                    double l = parse(litres);
                    if (l > 0) cb.onRefuel(l, Math.max(0, parse(price)), MibSheet.isChecked(full));
                }
            };
            sh.key(Mib.t(act, "Otkaži", "Cancel"), true, null);
            sh.key("OK", true, ok);
            sh.show();
            return;
        }
        final EditText litres = numberField(c, litresHint, null);
        final EditText price = numberField(c, priceHint, lastPrice);
        final android.widget.CheckBox full = new android.widget.CheckBox(c);
        full.setText(fullLabel);
        full.setChecked(true);
        full.setTextColor(Theme.TEXT_PRIMARY);
        LinearLayout wrap = new LinearLayout(c);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(c, 20);
        wrap.setPadding(p, Ui.dp(c, 8), p, 0);
        wrap.addView(litres);
        wrap.addView(price);
        wrap.addView(full);
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        double l = parse(litres);
                        if (l > 0) cb.onRefuel(l, Math.max(0, parse(price)), full.isChecked());
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public static void choose(Context c, String title, String[] options, int checked, final Chosen cb) {
        if (c instanceof LauncherActivity) {
            MibSheet sh = MibSheet.create((LauncherActivity) c, title);
            for (int i = 0; i < options.length; i++) {
                final int idx = i;
                sh.choice(options[i], i == checked, new Runnable() {
                    public void run() { cb.onChosen(idx); }
                });
            }
            sh.show();
            return;
        }
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setSingleChoiceItems(options, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        d.dismiss();
                        cb.onChosen(which);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

}
