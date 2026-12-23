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
 * with every device report, to the developer's private repository, so a build for the unit can be
 * made without asking the owner for them. Layout there:
 *   reports/&lt;date&gt;_&lt;maker&gt;_&lt;model&gt;_&lt;id&gt;/report.txt  the report as sent
 *   reports/&lt;same&gt;/index.txt   the unit, the GitHub issue of the report, and its apps (paths below)
 *   apks/&lt;package&gt;/&lt;versionCode&gt;-&lt;hash&gt;.zip   one app; an app already there is not sent again
 * The issue names the report folder, and index.txt names the issue, so each finds the other.
 * The upload key (encrypted, see Secrets) can only write to that repository.
 */
public final class ApkUpload {
    static final String REPO = "LazarC11/mibdroid-unit-apks";
    private static final long MAX_ZIP = 45L * 1024 * 1024, MAX_TOTAL = 300L * 1024 * 1024;
    /** The report folder still to send (no internet or an error before), and its issue. */
    private static final String P_FOLDER = "apk_upload_folder", P_ISSUE = "apk_upload_issue";
    /** The question after an update was answered (it is asked once). */
    private static final String P_OFFERED = "apk_upload_offered";
    /** Failed tries of the waiting folder, when the last one was, and GitHub's last answer. */
    private static final String P_TRIES = "apk_upload_tries", P_LAST_TRY = "apk_upload_last_try", P_LAST_RESULT = "apk_upload_result";
    private static final int MAX_TRIES = 5;
    private static final long RETRY_GAP = 6L * 3600 * 1000;
    private static volatile boolean running, offering;

    private ApkUpload() {}

    /** The upload key built into this APK, or null. */
    private static String token(Context c) {
        return Secrets.get(c, Secrets.APK_UPLOAD);
    }

    public static boolean canSend(Context c) { return token(c) != null; }

    /** A new report folder, e.g. reports/2026-12-22_2141_TopWay_TS10_3fa2. */
    /** reports/<date>_<maker_model>_unit-<tag>_<random>: the unit tag is the same for every report of a unit. */
    static String newFolder(Context c) {
        String when = new java.text.SimpleDateFormat("yyyy-MM-dd_HHmm", java.util.Locale.US).format(new java.util.Date());
        return "reports/" + when + "_" + clean(Build.MANUFACTURER + "_" + Build.MODEL) + "_unit-" + DeviceReport.unitTag(c) + "_"
                + Integer.toHexString(0x1000 + new java.util.Random().nextInt(0xefff));
    }

    /** Where the report's apps are, for the issue text. */
    static String link(String folder) { return "https://github.com/" + REPO + "/tree/main/" + folder; }

    /**
     * After a report was made (sent as an issue or not): sends the report and the factory apps into
     * its folder, now or as soon as the unit is online. A newer report replaces one still waiting.
     */
    static void queue(Context c, String folder, String report, String issueUrl) {
        try {
            FileOutputStream o = new FileOutputStream(new File(c.getFilesDir(), "apk-report.txt"));
            o.write(report.getBytes("UTF-8"));
            o.close();
        } catch (Exception e) {
            return;
        }
        Prefs.put(c, P_FOLDER, folder);
        Prefs.put(c, P_ISSUE, issueUrl == null ? "" : issueUrl);
        Prefs.put(c, P_TRIES, 0);
        start(c);
    }

    /**
     * The first start after the update that brought this: asks once whether the device report (and
     * with it the factory apps) may be sent, and sends it on yes.
     */
    public static void offerAfterUpdate(final LauncherActivity act) {
        if (offering || Prefs.bool(act, P_OFFERED, false) || !Compat.canSend(act)) return;
        final boolean apps = canSend(act);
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
                        // Asked once: it counts as asked as soon as it shows, whatever happens next.
                        Prefs.put(act, P_OFFERED, true);
                        showOffer(act, !list.isEmpty(), list.size(), mb);
                    }
                });
            }
        }, "apk-offer").start();
    }

    private static void showOffer(final LauncherActivity act, boolean apps, int count, long mb) {
        MibSheet sh = MibSheet.create(act, Mib.t(act, "Pomozi podršku za ovaj uređaj", "Help support this unit"));
        sh.note(apps
                ? Mib.t(act, "Da li da pošaljem programeru izveštaj o uređaju i fabričke aplikacije ovog uređaja (radio, Bluetooth, MCU)? "
                        + "Tako radio, Bluetooth i ostalo mogu bolje da rade na ovom uređaju. Ništa lično se ne šalje.",
                "Send the device report and this unit's factory apps (radio, Bluetooth, MCU) to the developer? "
                        + "That way the radio, Bluetooth and the rest can work better on this unit. Nothing personal is sent.")
                        + "\n\n" + count + " APK · ~" + mb + " MB"
                : Mib.t(act, "Da li da pošaljem izveštaj o uređaju programeru? Tako radio, Bluetooth i ostalo mogu bolje da rade "
                        + "na ovom uređaju. Ništa lično se ne šalje.",
                "Send the device report to the developer? That way the radio, Bluetooth and the rest can work better "
                        + "on this unit. Nothing personal is sent."));
        sh.key(Mib.t(act, "Ne", "No"), true, new Runnable() {
            @Override
            public void run() { Prefs.put(act, P_OFFERED, true); }
        });
        if (apps) {
            sh.key(Mib.t(act, "Samo izveštaj", "Report only"), true, new Runnable() {
                @Override
                public void run() { sendAfterUpdate(act, false); }
            });
        }
        sh.key(Mib.t(act, "Pošalji", "Send"), true, new Runnable() {
            @Override
            public void run() { sendAfterUpdate(act, true); }
        });
        sh.show();
    }

    private static void sendAfterUpdate(final LauncherActivity act, final boolean withApps) {
        {
            {
                Prefs.put(act, P_OFFERED, true);
                LoadingBanner.start("report-send", Mib.t(act, "Slanje izveštaja o uređaju…", "Sending the device report…"));
                Compat.sendReportAfterUpdate(act, withApps, new Compat.Sent() {
                    @Override
                    public void onSent(String url, String savedPath, String error) {
                        LoadingBanner.stop("report-send");
                        // The apps went with it: their page shows what goes where.
                        if (withApps && waiting(act)) act.show(LauncherActivity.UPLOAD, true);
                        if (url != null) LoadingBanner.flash("report-sent", Mib.t(act, "Izveštaj o uređaju je poslat programeru.",
                                "The device report was sent to the developer."), 4000);
                        else if ("offline".equals(error)) LoadingBanner.flash("report-sent", Mib.t(act,
                                "Izveštaj o uređaju biće poslat čim uređaj dobije internet. Sačuvan je i ovde: ",
                                "The device report will be sent as soon as the unit is online. It is also saved here: ") + savedPath, 6000);
                    }
                });
            }
        }
    }

    // ---- Progress (shown on the upload page, like Software update) ---------------------------

    public static final int WAITING = 0, SENDING = 1, DONE = 2, THERE = 3, SKIPPED = 4, FAILED = 5;

    /** One line of the upload page: the report, an app, or the app list. */
    public static final class Item {
        public final String label;
        public volatile String dest;
        public volatile int state = WAITING, pct = -1;
        public volatile String note;

        Item(String label, String dest) {
            this.label = label;
            this.dest = dest;
        }
    }

    public interface Watcher { void onUploadProgress(); }

    private static final List<Item> items = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<Watcher> watchers = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
    private static volatile String shownFolder;
    private static volatile boolean finished, failedRun;

    public static void addWatcher(Watcher w) { if (!watchers.contains(w)) watchers.add(w); }

    public static void removeWatcher(Watcher w) { watchers.remove(w); }

    private static void changed() {
        MAIN.post(new Runnable() {
            public void run() { for (Watcher w : watchers) w.onUploadProgress(); }
        });
    }

    public static List<Item> items() { return items; }

    public static boolean running() { return running; }

    public static boolean finished() { return finished; }

    public static boolean failedRun() { return failedRun; }

    /** The folder being (or last) sent, e.g. reports/2026-12-23_0756_UNISOC_…_66a8. */
    public static String shownFolder() { return shownFolder; }

    /** A report folder is still waiting to go up. */
    public static boolean waiting(Context c) { return !Prefs.str(c, P_FOLDER, "").isEmpty(); }

    /** Where the folder is on GitHub, for the page. */
    public static String repoPath(String folder) { return REPO.substring(REPO.indexOf('/') + 1) + "/" + folder; }

    /** The "Try again" key of the page: right away, whatever the earlier tries. */
    public static void retryNow(Context c) {
        Prefs.put(c, P_TRIES, 0);
        start(c);
    }

    /** Sends a report folder still waiting (online, with an upload key). */
    public static void resume(final Context c) {
        // Tries again in the background, quietly: after a failure at most every 6 hours, 5 times.
        if (Prefs.integer(c, P_TRIES, 0) >= MAX_TRIES) return;
        if (System.currentTimeMillis() - Prefs.longVal(c, P_LAST_TRY, 0) < RETRY_GAP) return;
        start(c);
    }

    /** What the last upload did, for the device report (so a failure shows its reason). */
    public static String lastResult(Context c) {
        String r = Prefs.str(c, P_LAST_RESULT, "");
        int tries = Prefs.integer(c, P_TRIES, 0);
        return (r.isEmpty() ? "no upload yet" : r) + (tries > 0 ? " (failed tries of the waiting report: " + tries + ")" : "");
    }

    private static void start(final Context c) {
        if (running || Prefs.str(c, P_FOLDER, "").isEmpty() || !canSend(c) || !Compat.online(c)) return;
        running = true;
        finished = false;
        failedRun = false;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    upload(c.getApplicationContext());
                } finally {
                    running = false;
                    finished = true;
                    changed();
                }
            }
        }, "apk-upload").start();
    }

    private static String why(Exception e) { return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName(); }

    private static void failedTry(Context c, String err) {
        failedRun = true;
        Prefs.put(c, P_LAST_RESULT, new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                .format(new java.util.Date()) + " failed: " + err);
        // Only a failed run waits 6 hours; one cut short (unit switched off) goes on next start.
        Prefs.put(c, P_TRIES, Prefs.integer(c, P_TRIES, 0) + 1);
        Prefs.put(c, P_LAST_TRY, System.currentTimeMillis());
    }

    private static void upload(Context c) {
        String tok = token(c);
        String folder = Prefs.str(c, P_FOLDER, "");
        String issue = Prefs.str(c, P_ISSUE, "");
        File report = new File(c.getFilesDir(), "apk-report.txt");
        if (folder.isEmpty() || !report.isFile()) return;
        List<PackageInfo> apps = DeviceReport.factoryApps(c);
        // Smallest first: a unit is often switched off before a large one is up; what is up stays.
        java.util.Collections.sort(apps, new java.util.Comparator<PackageInfo>() {
            @Override
            public int compare(PackageInfo a, PackageInfo b) {
                return Long.compare(new File(a.applicationInfo.sourceDir).length(), new File(b.applicationInfo.sourceDir).length());
            }
        });
        shownFolder = folder;
        items.clear();
        Item rep = new Item(Mib.t(c, "Izveštaj o uređaju", "Device report"), folder + "/report.txt");
        items.add(rep);
        java.util.List<Item> appItems = new java.util.ArrayList<>();
        for (PackageInfo p : apps) {
            Item it = new Item(p.packageName + "  v" + p.versionName, "apks/" + p.packageName + "/");
            appItems.add(it);
            items.add(it);
        }
        Item list = new Item(Mib.t(c, "Spisak aplikacija", "List of the apps"), folder + "/index.txt");
        items.add(list);
        changed();

        // The report goes first (a few KB), so it is there even when the apps take several drives.
        try {
            rep.state = SENDING;
            changed();
            put(tok, folder + "/report.txt", "Report " + Build.MANUFACTURER + " " + Build.MODEL, report,
                    existing(tok, folder + "/report.txt"), rep);
            rep.state = DONE;
        } catch (Exception e) {
            rep.state = FAILED;
            rep.note = why(e);
            failedTry(c, why(e));
            return;
        }
        StringBuilder index = new StringBuilder();
        index.append("unit: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" (").append(Build.HARDWARE).append(", Android ").append(Build.VERSION.RELEASE).append(")\n")
                .append("fingerprint: ").append(Build.FINGERPRINT).append('\n')
                .append("launcher: ").append(Updater.installedName(c)).append('\n')
                .append("detected build: ").append(UnitKind.detect(c)).append('\n')
                .append("report issue: ").append(issue.isEmpty() ? "not sent as an issue (see report.txt)" : issue)
                .append("\n\napps:\n");
        int sent = 0, failed = 0;
        String lastError = null;
        long total = 0;
        File tmp = new File(c.getCacheDir(), "apk-upload.zip");
        for (int k = 0; k < apps.size(); k++) {
            PackageInfo p = apps.get(k);
            Item it = appItems.get(k);
            it.state = SENDING;
            changed();
            String line = "  " + p.packageName + " v" + p.versionName + " (" + versionCode(p) + ")";
            try {
                long n = zip(p, tmp);
                if (n > MAX_ZIP || total + n > MAX_TOTAL) {
                    it.state = SKIPPED;
                    it.note = (n / (1024 * 1024)) + " MB";
                    index.append(line).append("  skipped (").append(n / (1024 * 1024)).append(" MB)\n");
                    changed();
                    continue;
                }
                String path = "apks/" + p.packageName + "/" + versionCode(p) + "-" + sha1(tmp).substring(0, 10) + ".zip";
                it.dest = path;
                if (existing(tok, path) == null) {
                    put(tok, path, "Factory app " + p.packageName + " " + p.versionName, tmp, null, it);
                    it.state = DONE;
                    sent++;
                    total += n;
                } else {
                    it.state = THERE;
                }
                index.append(line).append("  ").append(path).append('\n');
            } catch (Exception e) {
                failed++;
                lastError = why(e);
                it.state = FAILED;
                it.note = lastError;
                index.append(line).append("  failed: ").append(lastError).append('\n');
            }
            changed();
        }
        tmp.delete();
        boolean ok = failed == 0;
        try {
            list.state = SENDING;
            changed();
            File idx = new File(c.getCacheDir(), "apk-index.txt");
            FileOutputStream o = new FileOutputStream(idx);
            o.write(index.toString().getBytes("UTF-8"));
            o.close();
            put(tok, folder + "/index.txt", "Apps of " + Build.MANUFACTURER + " " + Build.MODEL, idx,
                    existing(tok, folder + "/index.txt"), list);
            idx.delete();
            list.state = DONE;
        } catch (Exception e) {
            ok = false;
            lastError = why(e);
            list.state = FAILED;
            list.note = lastError;
        }
        if (!ok) {
            failedTry(c, lastError + " (" + failed + " of " + apps.size() + " apps failed)");
            return;
        }
        Prefs.put(c, P_LAST_RESULT, new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                .format(new java.util.Date()) + " sent (" + sent + " new apps) to " + folder);
        // Only a folder still the latest is cleared (a newer report may have come meanwhile).
        if (folder.equals(Prefs.str(c, P_FOLDER, ""))) {
            Prefs.put(c, P_FOLDER, "");
            report.delete();
        }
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
        h.setRequestProperty("User-Agent", "MibDroid");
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
            String m = errorText(h);
            h.disconnect();
            throw new java.io.IOException("HTTP " + code + " " + m);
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
    private static void put(String tok, String path, String message, File f, String sha, Item it) throws Exception {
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
        long done = 0;
        while ((r = in.read(buf)) > 0) {
            e.write(buf, 0, r);
            done += r;
            int pct = n > 0 ? (int) (done * 100 / n) : 100;
            if (it != null && pct != it.pct) {
                it.pct = pct;
                changed();
            }
        }
        in.close();
        e.close();
        o.write(tb);
        o.close();
        int code = h.getResponseCode();
        h.disconnect();
        if (code != 200 && code != 201) throw new java.io.IOException("HTTP " + code + " " + errorText(h));
    }

    /** GitHub's error message ("Resource not accessible by personal access token" …). */
    private static String errorText(HttpURLConnection h) {
        try {
            InputStream in = h.getErrorStream();
            if (in == null) return "";
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) > 0 && b.size() < 8192) b.write(buf, 0, r);
            in.close();
            return new JSONObject(b.toString("UTF-8")).optString("message", "");
        } catch (Exception e) {
            return "";
        }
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
