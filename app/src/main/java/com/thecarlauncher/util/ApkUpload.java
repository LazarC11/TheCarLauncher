package com.thecarlauncher.util;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;

import com.thecarlauncher.LauncherActivity;
import com.thecarlauncher.mib.LoadingBanner;
import com.thecarlauncher.mib.Mib;
import com.thecarlauncher.mib.MibSheet;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Sends the unit's factory car apps (radio, Bluetooth, MCU / car services: DeviceReport's list)
 * to the developer's private repository, so a build for the unit can be made without asking the
 * owner for them. Only after the owner agreed once. Each app goes as one zip to
 * apks/&lt;package&gt;/&lt;versionCode&gt;-&lt;hash&gt;.zip (an app already there is skipped, so units
 * with the same firmware send it once), plus a list of the unit's apps in units/.
 * The upload key (assets/apk_token) can only write to that repository.
 */
public final class ApkUpload {
    static final String REPO = "LazarC11/mibdroid-unit-apks";
    /** -1 not asked yet, 0 no, 1 yes. */
    private static final String P_CONSENT = "apk_upload_consent";
    /** Firmware fingerprint whose apps were all sent. */
    private static final String P_DONE = "apk_upload_done";
    private static final long MAX_ZIP = 45L * 1024 * 1024, MAX_TOTAL = 300L * 1024 * 1024;
    /** The question after an update was shown (it is shown once). */
    private static final String P_OFFERED = "apk_upload_offered";
    private static volatile boolean running, offering;

    private ApkUpload() {}

    /** The upload key built into this APK, or null. */
    private static String token(Context c) {
        try {
            InputStream in = c.getAssets().open("apk_token");
            byte[] b = new byte[512];
            int n = in.read(b);
            in.close();
            String t = n > 0 ? new String(b, 0, n, "UTF-8").trim() : "";
            return t.isEmpty() ? null : t;
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean canSend(Context c) { return token(c) != null; }

    public static int consent(Context c) { return Prefs.integer(c, P_CONSENT, -1); }

    public static void setConsent(Context c, boolean yes) {
        Prefs.put(c, P_CONSENT, yes ? 1 : 0);
        if (yes) resume(c);
    }

    private static boolean done(Context c) { return Build.FINGERPRINT.equals(Prefs.str(c, P_DONE, "")); }

    /**
     * Asks the owner once (after a device report went out) whether the factory apps may be sent
     * too. Nothing happens when asked before, without an upload key or without such apps.
     */
    public static void askOnce(LauncherActivity act) { askOnce(act, null); }

    /** As askOnce; after runs once the owner answered (to show the new choice). */
    public static void askOnce(final LauncherActivity act, final Runnable after) {
        if (consent(act) >= 0 || !canSend(act) || done(act)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<PackageInfo> apps = DeviceReport.factoryApps(act);
                if (apps.isEmpty()) return;
                long mb = 0;
                for (PackageInfo p : apps) mb += new File(p.applicationInfo.sourceDir).length();
                final long size = Math.max(1, mb / (1024 * 1024));
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() { showAsk(act, apps.size(), size, after); }
                });
            }
        }, "apk-ask").start();
    }

    /**
     * The first start after the update that brought this: asks once whether the device report and
     * the factory apps may be sent, and sends them on yes. Units that already answered skip it.
     */
    public static void offerAfterUpdate(final LauncherActivity act) {
        if (offering || Prefs.bool(act, P_OFFERED, false)) return;
        final boolean apps = canSend(act) && consent(act) < 0, report = Compat.canSend(act);
        if (!apps && !report) return;
        offering = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<PackageInfo> list = apps ? DeviceReport.factoryApps(act) : new java.util.ArrayList<PackageInfo>();
                long b = 0;
                for (PackageInfo p : list) b += new File(p.applicationInfo.sourceDir).length();
                final long mb = Math.max(1, b / (1024 * 1024));
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        offering = false;
                        if (act.isFinishing() || Prefs.bool(act, P_OFFERED, false)) return;
                        showOffer(act, apps && !list.isEmpty(), report, list.size(), mb);
                    }
                });
            }
        }, "apk-offer").start();
    }

    private static void showOffer(final LauncherActivity act, final boolean apps, final boolean report, int count, long mb) {
        if (!apps && !report) {
            Prefs.put(act, P_OFFERED, true);
            return;
        }
        MibSheet sh = MibSheet.create(act, Mib.t(act, "Pomozi podršku za ovaj uređaj", "Help support this unit"));
        sh.note(apps
                ? Mib.t(act, "Da li da pošaljem programeru izveštaj o uređaju i fabričke aplikacije ovog uređaja (radio, Bluetooth, MCU)? "
                        + "Tako radio, Bluetooth i ostalo mogu bolje da rade na ovom uređaju. Ništa lično se ne šalje. "
                        + "Možeš to promeniti u Setup → Softver → Izveštaj o uređaju.",
                "Send the device report and this unit's factory apps (radio, Bluetooth, MCU) to the developer? "
                        + "That way the radio, Bluetooth and the rest can work better on this unit. Nothing personal is sent. "
                        + "You can change this in Setup → Software → Device report.")
                        + "\n\n" + count + " APK · ~" + mb + " MB"
                : Mib.t(act, "Da li da pošaljem izveštaj o uređaju programeru? Tako radio, Bluetooth i ostalo mogu bolje da rade "
                        + "na ovom uređaju. Ništa lično se ne šalje.",
                "Send the device report to the developer? That way the radio, Bluetooth and the rest can work better "
                        + "on this unit. Nothing personal is sent."));
        sh.key(Mib.t(act, "Ne", "No"), true, new Runnable() {
            @Override
            public void run() {
                Prefs.put(act, P_OFFERED, true);
                if (apps) setConsent(act, false);
            }
        });
        sh.key(Mib.t(act, "Pošalji", "Send"), true, new Runnable() {
            @Override
            public void run() {
                Prefs.put(act, P_OFFERED, true);
                if (report) {
                    LoadingBanner.start("report-send", Mib.t(act, "Slanje izveštaja o uređaju…", "Sending the device report…"));
                    Compat.sendReportAfterUpdate(act, new Compat.Sent() {
                        @Override
                        public void onSent(String url, String savedPath, String error) {
                            LoadingBanner.stop("report-send");
                            if (url != null) LoadingBanner.flash("report-sent", Mib.t(act, "Izveštaj o uređaju je poslat programeru.",
                                    "The device report was sent to the developer."), 4000);
                            else if ("offline".equals(error)) LoadingBanner.flash("report-sent", Mib.t(act,
                                    "Izveštaj o uređaju biće poslat čim uređaj dobije internet. Sačuvan je i ovde: ",
                                    "The device report will be sent as soon as the unit is online. It is also saved here: ") + savedPath, 6000);
                            if (apps) setConsent(act, true);
                        }
                    });
                } else if (apps) {
                    setConsent(act, true);
                }
            }
        });
        sh.show();
    }

    /** From Setup → Device report: the question again (the answer can be changed). */
    public static void askAgain(LauncherActivity act, Runnable after) {
        Prefs.put(act, P_CONSENT, -1);
        Prefs.put(act, P_DONE, "");
        askOnce(act, after);
    }

    /** The question as a page inside the tab; from Setup → device report it can be asked again. */
    public static void showAsk(final LauncherActivity act, int count, long mb, final Runnable after) {
        MibSheet sh = MibSheet.create(act, Mib.t(act, "Fabričke aplikacije", "Factory apps"));
        sh.note(Mib.t(act, "Da li da pošaljem i fabričke aplikacije ovog uređaja (radio, Bluetooth, MCU) programeru? "
                        + "One pomažu da se napravi verzija za ovaj uređaj. Šalju se samo te aplikacije, ništa lično. "
                        + "Možeš to promeniti u Setup → Softver → Izveštaj o uređaju.",
                "Also send this unit's factory apps (radio, Bluetooth, MCU) to the developer? They help to make a version "
                        + "for this unit. Only those apps are sent, nothing personal. You can change this in Setup → Software → Device report.")
                + "\n\n" + count + " APK · ~" + mb + " MB");
        sh.key(Mib.t(act, "Ne", "No"), true, new Runnable() {
            @Override
            public void run() {
                setConsent(act, false);
                if (after != null) after.run();
            }
        });
        sh.key(Mib.t(act, "Pošalji", "Send"), true, new Runnable() {
            @Override
            public void run() {
                setConsent(act, true);
                if (after != null) after.run();
            }
        });
        sh.show();
    }

    /** Sends what is still missing (agreed, online, not done for this firmware). */
    public static void resume(final Context c) {
        if (running || consent(c) != 1 || done(c) || !canSend(c) || !Compat.online(c)) return;
        running = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    upload(c.getApplicationContext());
                } finally {
                    running = false;
                }
            }
        }, "apk-upload").start();
    }

    private static void upload(Context c) {
        String tok = token(c);
        List<PackageInfo> apps = DeviceReport.factoryApps(c);
        StringBuilder index = new StringBuilder();
        index.append("unit: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" (").append(Build.HARDWARE).append(", Android ").append(Build.VERSION.RELEASE).append(")\n")
                .append("fingerprint: ").append(Build.FINGERPRINT).append('\n')
                .append("launcher: ").append(Updater.installedName(c)).append('\n')
                .append("detected build: ").append(UnitKind.detect(c)).append("\n\napps:\n");
        int sent = 0, failed = 0, i = 0;
        long total = 0;
        File tmp = new File(c.getCacheDir(), "apk-upload.zip");
        for (PackageInfo p : apps) {
            i++;
            LoadingBanner.start("apk-upload", Mib.t(c, "Slanje fabričkih aplikacija…", "Sending the factory apps…") + " "
                    + i + "/" + apps.size());
            String line = "  " + p.packageName + " v" + p.versionName + " (" + versionCode(p) + ")";
            try {
                long n = zip(p, tmp);
                if (n > MAX_ZIP || total + n > MAX_TOTAL) {
                    index.append(line).append("  skipped (").append(n / (1024 * 1024)).append(" MB)\n");
                    continue;
                }
                String path = "apks/" + p.packageName + "/" + versionCode(p) + "-" + sha1(tmp).substring(0, 10) + ".zip";
                if (existing(tok, path) == null) {
                    put(tok, path, "Factory app " + p.packageName + " " + p.versionName, tmp, null);
                    sent++;
                    total += n;
                }
                index.append(line).append("  ").append(path).append('\n');
            } catch (Exception e) {
                failed++;
                index.append(line).append("  failed: ").append(e.getClass().getSimpleName()).append('\n');
            }
        }
        tmp.delete();
        boolean ok = failed == 0;
        try {
            String unit = "units/" + clean(Build.MANUFACTURER + "_" + Build.MODEL) + "_"
                    + Integer.toHexString(Build.FINGERPRINT.hashCode()) + ".txt";
            File idx = new File(c.getCacheDir(), "apk-index.txt");
            FileOutputStream o = new FileOutputStream(idx);
            o.write(index.toString().getBytes("UTF-8"));
            o.close();
            put(tok, unit, "Unit " + Build.MANUFACTURER + " " + Build.MODEL, idx, existing(tok, unit));
            idx.delete();
        } catch (Exception e) {
            ok = false;
        }
        if (ok) Prefs.put(c, P_DONE, Build.FINGERPRINT);
        LoadingBanner.stop("apk-upload");
        LoadingBanner.flash("apk-upload-done", ok
                ? Mib.t(c, "Fabričke aplikacije su poslate programeru.", "The factory apps were sent to the developer.") + " (" + sent + ")"
                : Mib.t(c, "Neke fabričke aplikacije nisu poslate; pokušaće se ponovo kasnije.",
                "Some factory apps were not sent; it will try again later."), 6000);
    }

    private static long versionCode(PackageInfo p) {
        return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
    }

    private static String clean(String s) { return s.replaceAll("[^A-Za-z0-9._-]+", "-"); }

    /** The app's APK (and split APKs) in one zip; returns the zip's size. */
    private static long zip(PackageInfo p, File out) throws Exception {
        ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out));
        try {
            addFile(z, new File(p.applicationInfo.sourceDir), p.packageName + ".apk");
            String[] splits = p.applicationInfo.splitSourceDirs;
            if (splits != null) for (String s : splits) addFile(z, new File(s), new File(s).getName());
        } finally {
            z.close();
        }
        return out.length();
    }

    private static void addFile(ZipOutputStream z, File f, String name) throws Exception {
        z.putNextEntry(new ZipEntry(name));
        FileInputStream in = new FileInputStream(f);
        byte[] b = new byte[65536];
        int r;
        while ((r = in.read(b)) > 0) z.write(b, 0, r);
        in.close();
        z.closeEntry();
    }

    private static String sha1(File f) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-1");
        FileInputStream in = new FileInputStream(f);
        byte[] b = new byte[65536];
        int r;
        while ((r = in.read(b)) > 0) d.update(b, 0, r);
        in.close();
        StringBuilder s = new StringBuilder();
        for (byte x : d.digest()) s.append(String.format("%02x", x));
        return s.toString();
    }

    private static HttpURLConnection open(String tok, String path, String method) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL("https://api.github.com/repos/" + REPO + "/contents/" + path)
                .openConnection();
        h.setRequestMethod(method);
        h.setConnectTimeout(20000);
        h.setReadTimeout(120000);
        h.setRequestProperty("Authorization", "Bearer " + tok);
        h.setRequestProperty("Accept", "application/vnd.github+json");
        return h;
    }

    /** The file's sha when it is already in the repository, else null. */
    private static String existing(String tok, String path) throws Exception {
        HttpURLConnection h = open(tok, path, "GET");
        int code = h.getResponseCode();
        if (code == 404) {
            h.disconnect();
            return null;
        }
        if (code != 200) {
            h.disconnect();
            throw new java.io.IOException("HTTP " + code);
        }
        InputStream in = h.getInputStream();
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = in.read(buf)) > 0 && b.size() < 64 * 1024) b.write(buf, 0, r);
        in.close();
        h.disconnect();
        try {
            return new JSONObject(b.toString("UTF-8")).optString("sha", "x");
        } catch (Exception e) {
            return "x";
        }
    }

    /** Creates (or, with sha, replaces) a file; the content is streamed as base64. */
    private static void put(String tok, String path, String message, File f, String sha) throws Exception {
        String head = "{\"message\":" + JSONObject.quote(message)
                + (sha != null ? ",\"sha\":" + JSONObject.quote(sha) : "") + ",\"content\":\"";
        String tail = "\"}";
        long n = f.length();
        long b64 = (n + 2) / 3 * 4;
        byte[] hb = head.getBytes("UTF-8"), tb = tail.getBytes("UTF-8");
        HttpURLConnection h = open(tok, path, "PUT");
        h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        h.setFixedLengthStreamingMode(hb.length + b64 + tb.length);
        OutputStream o = h.getOutputStream();
        o.write(hb);
        android.util.Base64OutputStream e = new android.util.Base64OutputStream(new NonClosing(o), android.util.Base64.NO_WRAP);
        FileInputStream in = new FileInputStream(f);
        byte[] buf = new byte[48 * 1024];
        int r;
        while ((r = in.read(buf)) > 0) e.write(buf, 0, r);
        in.close();
        e.close();
        o.write(tb);
        o.close();
        int code = h.getResponseCode();
        h.disconnect();
        if (code != 200 && code != 201) throw new java.io.IOException("HTTP " + code);
    }

    /** Lets the base64 stream finish without closing the connection under it. */
    private static final class NonClosing extends java.io.FilterOutputStream {
        NonClosing(OutputStream o) { super(o); }

        @Override
        public void write(byte[] b, int off, int len) throws java.io.IOException { out.write(b, off, len); }

        @Override
        public void close() throws java.io.IOException { flush(); }
    }
}
