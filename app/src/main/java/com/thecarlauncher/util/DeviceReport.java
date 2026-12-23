package com.thecarlauncher.util;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * "Device report": everything the launcher can see about a head unit it does not know yet, so
 * radio and Bluetooth music can be made to work on it. Plain text, saved where a file manager
 * finds it (Download/ and the launcher's own folder), and shown on screen.
 */
public final class DeviceReport {
    private DeviceReport() {}

    /** Packages / properties worth listing: factory apps for radio, Bluetooth, MCU, projection. */
    private static final Pattern INTERESTING = Pattern.compile(
            "(?i).*(radio|fm|tuner|bt|blue|music|mcu|can|nwd|tw|topway|syu|fyt|qf|microntek|hct|carplay|zlink|carlink|"
                    + "autokit|easyconn|audio|amp|eq|sound|car|vehicle|launcher|goc|xr8|allwinner|sunxi|hzbhd|nfore).*");

    /** Builds the report (blocking: a few seconds; call on a worker thread). */
    /**
     * Android's own record of why the launcher last stopped (Android 11+): it also has the closes
     * the crash log can't see, a freeze ("not responding") with its stack, a native crash, or
     * the system ending it for memory.
     */
    /**
     * Anonymous tag of this unit: the first 8 hex digits of a one-way hash of its Android ID, so
     * reports of the same unit can be told apart from those of another unit of the same model
     * without sending the ID itself. Changes only with a factory reset.
     */
    public static String unitTag(Context c) {
        try {
            String id = android.provider.Settings.Secure.getString(c.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
            if (id == null || id.isEmpty()) id = Build.FINGERPRINT + Build.HARDWARE;
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(("mibdroid-unit:" + id).getBytes("UTF-8"));
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < 4; i++) s.append(String.format(Locale.US, "%02x", h[i] & 0xff));
            return s.toString();
        } catch (Exception e) {
            return "unknown";
        }
    }

    static String exits(Context c) {
        if (Build.VERSION.SDK_INT < 30) return "";
        StringBuilder b = new StringBuilder("\n== Why the launcher last closed (Android) ==\n");
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            java.util.List<android.app.ApplicationExitInfo> l = am.getHistoricalProcessExitReasons(null, 0, 10);
            if (l.isEmpty()) b.append("  nothing recorded\n");
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US);
            int traces = 0;
            for (android.app.ApplicationExitInfo e : l) {
                b.append("  ").append(f.format(new java.util.Date(e.getTimestamp()))).append("  ")
                        .append(exitReason(e.getReason())).append("  status=").append(e.getStatus())
                        .append("  importance=").append(e.getImportance())
                        .append("  pss=").append(e.getPss() / 1024).append("MB");
                if (e.getDescription() != null) b.append("  ").append(e.getDescription());
                b.append('\n');
                if (traces < 2 && (e.getReason() == android.app.ApplicationExitInfo.REASON_ANR
                        || e.getReason() == android.app.ApplicationExitInfo.REASON_CRASH_NATIVE)) {
                    traces++;
                    String t = trace(e);
                    if (t != null) b.append(t);
                }
            }
        } catch (Throwable e) {
            b.append("  not readable: ").append(e).append('\n');
        }
        return b.toString();
    }

    private static String exitReason(int r) {
        switch (r) {
            case 1: return "exited by itself";
            case 2: return "killed (signal)";
            case 3: return "LOW MEMORY";
            case 4: return "CRASH (Java)";
            case 5: return "CRASH (native)";
            case 6: return "NOT RESPONDING (ANR)";
            case 7: return "start-up failed";
            case 8: return "permission change";
            case 9: return "too many resources";
            case 10: return "closed by the user";
            case 11: return "stopped by the user";
            case 12: return "dependency died";
            case 13: return "other";
            case 14: return "frozen";
            default: return "unknown (" + r + ")";
        }
    }

    /** The main thread of a freeze's trace (or the top of a native crash's), kept short. */
    private static String trace(android.app.ApplicationExitInfo e) {
        try {
            java.io.InputStream in = e.getTraceInputStream();
            if (in == null) return null;
            java.io.BufferedReader rd = new java.io.BufferedReader(new java.io.InputStreamReader(in, "UTF-8"));
            StringBuilder out = new StringBuilder();
            String line;
            boolean main = e.getReason() != android.app.ApplicationExitInfo.REASON_ANR;
            int n = 0;
            while ((line = rd.readLine()) != null && n < 45) {
                if (!main && line.startsWith("\"main\"")) main = true;
                else if (main && e.getReason() == android.app.ApplicationExitInfo.REASON_ANR && line.isEmpty() && n > 0) break;
                if (main) {
                    out.append("    ").append(line).append('\n');
                    n++;
                }
            }
            rd.close();
            return out.length() == 0 ? null : out.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    public static String build(Context c) {
        StringBuilder r = new StringBuilder();
        r.append("MibDroid device report  ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date())).append('\n');
        r.append("launcher ").append(Updater.installedName(c)).append(" (").append(Updater.installedCode(c)).append(")\n");
        r.append("unit tag ").append(unitTag(c)).append("  (the same on every report of this unit)\n\n");

        r.append("== Build ==\n");
        r.append("manufacturer=").append(Build.MANUFACTURER).append(" brand=").append(Build.BRAND).append(" model=").append(Build.MODEL)
                .append(" device=").append(Build.DEVICE).append(" product=").append(Build.PRODUCT).append('\n');
        r.append("board=").append(Build.BOARD).append(" hardware=").append(Build.HARDWARE).append('\n');
        r.append("android=").append(Build.VERSION.RELEASE).append(" sdk=").append(Build.VERSION.SDK_INT).append('\n');
        r.append("display=").append(Build.DISPLAY).append('\n').append("fingerprint=").append(Build.FINGERPRINT).append('\n');
        r.append("kernel=").append(System.getProperty("os.version")).append('\n');
        r.append("launcher build=").append(com.thecarlauncher.unit.Unit.ID).append(" unit detected=").append(UnitKind.detect(c)).append("\n\n");

        r.append("== Framework classes ==\n");
        for (String k : new String[]{"android.tw.john.TWUtil", "android.tw.john.TWClient", "android.os.IMcuManager",
                "android.app.CarManager", "com.nwd.android.mcu.McuManager", "android.microntek.mtcser.BTServiceInf",
                "com.syu.ipc.RemoteModuleProxy", "android.car.Car"}) {
            boolean ok;
            try {
                Class.forName(k);
                ok = true;
            } catch (Throwable e) {
                ok = false;
            }
            r.append(ok ? "  [x] " : "  [ ] ").append(k).append('\n');
        }

        r.append("\n== System services ==\n");
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            String[] list = (String[]) sm.getMethod("listServices").invoke(null);
            if (list != null) for (String s : list) if (INTERESTING.matcher(s).matches()) r.append("  ").append(s).append('\n');
        } catch (Throwable e) {
            r.append("  (not readable: ").append(e.getClass().getSimpleName()).append(")\n");
        }

        r.append("\n== Devices (/dev) ==\n");
        File[] dev = new File("/dev").listFiles();
        if (dev != null) {
            for (File f : dev) {
                String n = f.getName();
                if (n.matches("(?i).*(tty|serial|goc|bt|blue|mcu|fm|radio|uart|can|i2c|snd|audio|tw).*") && !n.matches("tty\\d+"))
                    r.append("  ").append(n).append(f.canRead() ? " r" : "").append(f.canWrite() ? "w" : "").append('\n');
            }
        }

        r.append("\n== Properties (filtered) ==\n");
        for (String line : run("getprop")) if (INTERESTING.matcher(line).matches()) r.append("  ").append(line).append('\n');

        r.append("\n== Factory / car packages ==\n");
        try {
            List<PackageInfo> pkgs = c.getPackageManager().getInstalledPackages(
                    android.content.pm.PackageManager.GET_SERVICES | android.content.pm.PackageManager.GET_RECEIVERS);
            for (PackageInfo p : pkgs) {
                boolean sys = p.applicationInfo != null && (p.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                String label = p.applicationInfo == null ? "" : String.valueOf(c.getPackageManager().getApplicationLabel(p.applicationInfo));
                if (!INTERESTING.matcher(p.packageName + " " + label).matches()) continue;
                if (p.packageName.startsWith("com.android.") && !p.packageName.contains("bluetooth") && !p.packageName.contains("fm")) continue;
                r.append("  ").append(p.packageName).append("  \"").append(label).append("\"  v").append(p.versionName)
                        .append(sys ? "  system" : "").append('\n');
                if (p.services != null) for (ServiceInfo s : p.services) {
                    r.append("      service ").append(s.name.replace(p.packageName, "")).append(s.exported ? " (exported)" : "").append('\n');
                }
                if (p.receivers != null) for (android.content.pm.ActivityInfo s : p.receivers) {
                    r.append("      receiver ").append(s.name.replace(p.packageName, "")).append(s.exported ? " (exported)" : "").append('\n');
                }
            }
        } catch (Throwable e) {
            r.append("  (").append(e.getClass().getSimpleName()).append(")\n");
        }

        r.append("\n== Audio ==\n");
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            r.append("  music active=").append(am.isMusicActive()).append(" mode=").append(am.getMode()).append('\n');
            r.append("  music volume=").append(am.getStreamVolume(AudioManager.STREAM_MUSIC)).append('/')
                    .append(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).append('\n');
        } catch (Throwable ignored) {
        }

        r.append("\n== Bluetooth (Android) ==\n");
        try {
            android.bluetooth.BluetoothAdapter a = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            r.append("  adapter=").append(a != null).append(a != null ? " enabled=" + a.isEnabled() : "").append('\n');
            if (a != null && a.getBondedDevices() != null) {
                // Only how many: the names are the owners' phones.
                r.append("  bonded devices: ").append(a.getBondedDevices().size()).append('\n');
            }
        } catch (Throwable e) {
            r.append("  (").append(e.getClass().getSimpleName()).append(")\n");
        }

        r.append("\n== Unit service (android.car / SYU / TopWay) ==\n");
        try {
            // Both probed on every build, so a report from an unknown unit shows which one it has.
            r.append(" android.car:\n").append(com.thecarlauncher.media.CarService.get(c).describe());
            r.append(" SYU MainServer:\n").append(com.thecarlauncher.media.SyuService.get(c).describe());
            r.append(" hzbhd services:\n").append(com.thecarlauncher.media.HzbhdService.get(c).describe());
            r.append(" hcn services:\n").append(com.thecarlauncher.media.HcnService.get(c).describe());
            // TopWay: only opened where the firmware has TWUtil (opening it talks to the MCU).
            r.append(" TopWay TWUtil:\n").append(com.thecarlauncher.media.TwService.present()
                    ? com.thecarlauncher.media.TwService.get(c).describe() : "  not available (no android.tw.john.TWUtil)\n");
        } catch (Throwable e) {
            r.append("  (").append(e.getClass().getSimpleName()).append(")\n");
        }

        r.append("\n== Media sources seen by the launcher ==\n");
        try {
            com.thecarlauncher.media.MediaHub hub = com.thecarlauncher.media.MediaHub.get(c);
            r.append("  notification access=").append(hub.hasNotificationAccess()).append('\n');
            for (String s : hub.sources()) r.append("  ").append(s).append('\n');
            r.append("  current=").append(hub.packageName()).append(" title=").append(hub.title()).append(" playing=").append(hub.isPlaying()).append('\n');
        } catch (Throwable e) {
            r.append("  (").append(e.getClass().getSimpleName()).append(")\n");
        }
        String checks = Prefs.str(c, com.thecarlauncher.screens.WelcomeScreen.P_RESULTS, "");
        if (checks != null && !checks.isEmpty()) {
            r.append("\n== Setup assistant checks ==\n");
            String brand = Prefs.str(c, com.thecarlauncher.screens.WelcomeScreen.P_BRAND, null);
            if (brand != null) r.append("  vehicle brand=").append(brand).append('\n');
            for (String line : checks.split("\n")) r.append("  ").append(line).append('\n');
        }
        r.append("\n== Factory app upload ==\n  ").append(ApkUpload.lastResult(c)).append('\n');
        String crashes = CrashLog.read(c);
        r.append("\n== Launcher crashes ==\n").append(crashes == null ? "  none\n" : crashes);
        r.append(exits(c));
        return scrub(r.toString());
    }

    private static final Pattern MAC = Pattern.compile("(?i)\\b([0-9a-f]{2}[:-]){5}[0-9a-f]{2}\\b");
    /** Properties whose value identifies the unit or its owner. */
    private static final Pattern PRIVATE_PROP = Pattern.compile(
            "(?im)^(\\s*\\[[^\\]]*(serial|imei|meid|iccid|imsi|addr|mac|ssid|psk|passw|account|email|phone|msisdn|"
                    + "\\.name|devicename|friendly|uuid|android_id|boot\\.id|cid)[^\\]]*\\]: )\\[[^\\]]*\\]");
    /** name=… / number=… values from the unit services (connected phone, caller, contacts). */
    private static final Pattern PRIVATE_VALUE = Pattern.compile(
            "(?i)\\b(bt ?name|device ?name|phone ?name|local ?name|remote ?name|phone ?number|number|contact|caller|address)(\\s*[=:]\\s*)[^\\s,;)]+");

    /**
     * Takes out what identifies the unit or its owner before the report leaves the unit: hardware
     * addresses, serial numbers, network names, phone names and numbers. The report is public.
     */
    static String scrub(String s) {
        s = MAC.matcher(s).replaceAll("xx:xx:xx:xx:xx:xx");
        s = PRIVATE_PROP.matcher(s).replaceAll("$1[hidden]");
        s = PRIVATE_VALUE.matcher(s).replaceAll("$1$2[hidden]");
        return s;
    }

    /** Factory apps worth studying for a unit build (radio, Bluetooth, MCU / car services). */
    private static final Pattern FACTORY = Pattern.compile(
            "(?i).*(radio|bluetooth|\\.bt|music|mcu|canbus|midware|gocsdk|goodocom|hzbhd|nwd|\\.tw\\.|qf\\.|syu|fyt|microntek|android\\.car\\.).*");

    /**
     * Copies the unit's factory radio / Bluetooth / MCU apps (their APK files) to
     * Download/TheCarLauncher-apks/, so they can be studied for a build made for this unit.
     * Returns the folder and how many were copied. Blocking.
     */
    /** The unit's factory radio / Bluetooth / MCU apps (system apps whose APK can be read). */
    public static java.util.List<PackageInfo> factoryApps(Context c) {
        java.util.List<PackageInfo> out = new java.util.ArrayList<>();
        try {
            for (PackageInfo p : c.getPackageManager().getInstalledPackages(0)) {
                ApplicationInfo ai = p.applicationInfo;
                if (ai == null || (ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0 || ai.sourceDir == null) continue;
                if (!FACTORY.matcher(p.packageName).matches()) continue;
                if (p.packageName.startsWith("com.android.") && !p.packageName.equals("com.android.bluetooth")) continue;
                if (!new File(ai.sourceDir).canRead()) continue;
                out.add(p);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static String exportApks(Context c) {
        File dir = new File(new File(android.os.Environment.getExternalStorageDirectory(), "Download"), "MibDroid-apks");
        if (!dir.mkdirs() && !dir.isDirectory()) {
            File own = c.getExternalFilesDir("apks");
            if (own == null) return null;
            dir = own;
        }
        int n = 0;
        long total = 0;
        try {
            for (PackageInfo p : factoryApps(c)) {
                ApplicationInfo ai = p.applicationInfo;
                File src = new File(ai.sourceDir);
                if (!src.canRead() || src.length() > 60L * 1024 * 1024 || total + src.length() > 400L * 1024 * 1024) continue;
                java.io.FileInputStream in = new java.io.FileInputStream(src);
                FileOutputStream o = new FileOutputStream(new File(dir, p.packageName + ".apk"));
                byte[] buf = new byte[65536];
                int r;
                while ((r = in.read(buf)) > 0) o.write(buf, 0, r);
                o.close();
                in.close();
                total += src.length();
                n++;
            }
        } catch (Exception ignored) {
        }
        return dir.getPath() + "  (" + n + " APK, " + (total / (1024 * 1024)) + " MB)";
    }

    /** Saves the report; returns the path shown to the user (or null). */
    public static String save(Context c, String text) {
        String name = "MibDroid-report.txt";
        String shown = null;
        File[] dirs = {new File(android.os.Environment.getExternalStorageDirectory(), "Download"), c.getExternalFilesDir(null)};
        for (File d : dirs) {
            if (d == null) continue;
            try {
                d.mkdirs();
                File f = new File(d, name);
                FileOutputStream o = new FileOutputStream(f);
                o.write(text.getBytes("UTF-8"));
                o.close();
                if (shown == null) shown = f.getPath();
            } catch (Exception ignored) {
            }
        }
        return shown;
    }

    private static java.util.List<String> run(String cmd) {
        java.util.List<String> out = new java.util.ArrayList<>();
        try {
            Process p = Runtime.getRuntime().exec(cmd);
            BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String l;
            while ((l = in.readLine()) != null && out.size() < 4000) out.add(l);
            in.close();
            p.destroy();
        } catch (Exception ignored) {
        }
        return out;
    }
}
