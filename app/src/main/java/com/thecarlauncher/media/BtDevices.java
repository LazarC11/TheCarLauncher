package com.thecarlauncher.media;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.thecarlauncher.mib.LoadingBanner;
import com.thecarlauncher.util.Prefs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phones known to the unit's Bluetooth module, connecting to one, and pairing a new one, all
 * through the module's AT commands (the factory BT app keeps working alongside):
 * {@code AT#MX} paired list ("MX" + slot + 12-hex address + name), {@code AT#CC<addr>} connect,
 * {@code AT#CD} disconnect, {@code AT#SD}/{@code AT#ST} search start/stop ("SF" + type + address
 * + name per device, "SH" when done), {@code AT#DB<addr>} pair. Whether a phone is connected and
 * which one comes from the factory app's properties {@code sys.qf.bt.is.connect} and
 * {@code persist.sys.qf.bt.connect.addr}.
 * On hzbhd units the same is done through the nForce "hzbhd.bluetooth" service (HzbhdService).
 */
public final class BtDevices {
    public static final class Device {
        public final String address;
        public String name;

        Device(String address, String name) {
            this.address = address;
            this.name = name;
        }

        public String label() { return name != null && !name.trim().isEmpty() ? name.trim() : pretty(address); }
    }

    public interface Listener { void onDevicesChanged(); }

    private static final String P_KNOWN = "bt_known_devices";
    private static final Pattern MX = Pattern.compile("MX(\\d)([0-9A-Fa-f]{12})(.*)");
    private static final Pattern SF = Pattern.compile("SF(\\d)([0-9A-Fa-f]{12})(.*)");

    private static BtDevices instance;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Device> known = new LinkedHashMap<>();
    private final Map<String, Device> found = new LinkedHashMap<>();
    private final List<Listener> listeners = new ArrayList<>();
    private boolean searching;
    private String connecting;
    private long connectStarted;
    /**
     * nForce (hzbhd): a new phone is being paired; it is connected only once the module lists it
     * as paired (connecting while the pairing runs cancels it on these modules).
     */
    private boolean pairing, pairFallback;
    private int pairTicks;
    /** Addresses in the module's own paired list (last answer). */
    private final java.util.Set<String> modulePaired = new java.util.HashSet<>();

    public static synchronized BtDevices get(Context c) {
        if (instance == null) instance = new BtDevices(c.getApplicationContext());
        return instance;
    }

    private BtDevices(Context c) {
        app = c;
        load();
        HzbhdService.PhoneListener phones = new HzbhdService.PhoneListener() {
                @Override
                public void onPairedList(final String[] a, final String[] n) {
                    main.post(new Runnable() {
                        public void run() {
                            modulePaired.clear();
                            for (int i = 0; i < a.length; i++) modulePaired.add(norm(a[i]));
                            for (int i = 0; i < a.length; i++) remember(a[i], clean(n != null && i < n.length ? n[i] : null));
                            changed();
                        }
                    });
                }

                @Override
                public void onFound(final String address, final String name) {
                    main.post(new Runnable() {
                        public void run() {
                            String ad = norm(address);
                            if (ad.length() != 12) return;
                            found.put(ad, new Device(ad, clean(name)));
                            changed();
                        }
                    });
                }

                @Override
                public void onPhonesChanged() {
                    main.post(new Runnable() {
                        public void run() {
                            TwBluetooth tw = twModule();
                            if (tw != null && searching && !tw.searching()) {
                                searching = false;
                                LoadingBanner.stop("bt-search");
                            }
                            // Paired (or failed): the paired list says which.
                            if (pairing) hz().requestPaired();
                            changed();
                        }
                    });
                }
            };
        if ("hzbhd".equals(com.thecarlauncher.unit.Unit.ID)) HzbhdService.get(c).setPhoneListener(phones);
        TwBluetooth tw = twModule();
        if (tw != null) {
            tw.setPhoneListener(phones);
            tw.requestPaired();
        }
        goc().addLineListener(new GocBluetooth.LineListener() {
            @Override
            public void onLine(final String line) {
                main.post(new Runnable() {
                    public void run() { parse(line); }
                });
            }
        });
    }

    private GocBluetooth goc() { return GocBluetooth.get(app); }

    /** hzbhd unit whose nForce Bluetooth service answers: everything goes through it. */
    public boolean nforce() {
        if (twModule() != null) return true;
        return "hzbhd".equals(com.thecarlauncher.unit.Unit.ID) && HzbhdService.get(app).btAvailable();
    }

    /**
     * The unit's own Bluetooth module, behind one face: hzbhd's nForce service or the TopWay
     * module on TWUtil channel 8. Both pair, list and connect phones themselves.
     */
    private interface Module {
        String[] btPhone();
        void requestPaired();
        void scan(boolean on);
        void pair(String address);
        void btConnect(String address, String name);
        void disconnectAll();
        void unpair(String address);
        String localName();
    }

    private TwBluetooth twModule() {
        if (!"tw".equals(com.thecarlauncher.unit.Unit.ID)) return null;
        return TwService.ownBluetooth() ? TwService.get(app).module() : null;
    }

    private Module hz() {
        final TwBluetooth tw = twModule();
        if (tw != null) {
            return new Module() {
                public String[] btPhone() { return tw.phone(); }
                public void requestPaired() { tw.requestPaired(); }
                public void scan(boolean on) { tw.scan(on); }
                public void pair(String address) { tw.pair(address); }
                public void btConnect(String address, String name) { tw.connect(address); }
                public void disconnectAll() { tw.disconnect(); }
                // The module can only clear its whole paired list: the phone is forgotten here.
                public void unpair(String address) {}
                public String localName() { return tw.localName(); }
            };
        }
        final HzbhdService h = HzbhdService.get(app);
        return new Module() {
            public String[] btPhone() { return h.btPhone(); }
            public void requestPaired() { h.requestPaired(); }
            public void scan(boolean on) { h.scan(on); }
            public void pair(String address) { h.pair(address); }
            public void btConnect(String address, String name) { h.btConnect(address, name); }
            public void disconnectAll() { h.disconnectAll(); }
            public void unpair(String address) { h.unpair(address); }
            public String localName() { return h.localName(); }
        };
    }

    /** {address, name} of the phone the nForce module has connected, or null. */
    private String[] hzPhone() { return hz().btPhone(); }

    public void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }

    public void removeListener(Listener l) { listeners.remove(l); }

    private void changed() {
        for (Listener l : new ArrayList<>(listeners)) l.onDevicesChanged();
    }

    // ---- State ---------------------------------------------------------------------------------

    public static String norm(String a) {
        return a == null ? "" : a.replace(":", "").replace("-", "").trim().toUpperCase(Locale.ROOT);
    }

    static String pretty(String a) {
        String n = norm(a);
        if (n.length() != 12) return n;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 12; i += 2) b.append(i == 0 ? "" : ":").append(n, i, i + 2);
        return b.toString();
    }

    /** False when the connection property cannot be read (then nothing is decided from it). */
    public boolean knowsState() {
        if (nforce()) return true;
        String v = prop("sys.qf.bt.is.connect");
        return v != null && !v.isEmpty();
    }

    public boolean isConnected() {
        if (nforce()) return hzPhone() != null;
        return "true".equals(prop("sys.qf.bt.is.connect"));
    }

    /** Address of the connected phone, or null. */
    public String connectedAddress() {
        if (nforce()) {
            String[] p = hzPhone();
            return p == null ? null : norm(p[0]);
        }
        if (!isConnected()) return null;
        String a = norm(prop("persist.sys.qf.bt.connect.addr"));
        return a.length() == 12 && !a.equals("000000000000") ? a : null;
    }

    public String connecting() { return connecting; }

    public boolean searching() { return searching; }

    /** Remembered phones, the connected one first. */
    public List<Device> known() {
        String c = connectedAddress();
        if (c != null && (!known.containsKey(c) || known.get(c).name == null)) remember(c, connectedName());
        List<Device> l = new ArrayList<>(known.values());
        if (c != null) {
            for (int i = 0; i < l.size(); i++) {
                if (l.get(i).address.equals(c)) {
                    l.add(0, l.remove(i));
                    break;
                }
            }
        }
        return l;
    }

    /** Name of the connected phone from the factory BT service (its "btBinderPool" service). */
    public String connectedName() {
        if (nforce()) {
            String[] p = hzPhone();
            return p == null ? null : clean(p[1]);
        }
        android.os.Parcel d = null, r = null;
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            android.os.IBinder pool = (android.os.IBinder) sm.getMethod("getService", String.class).invoke(null, "btBinderPool");
            if (pool == null) return null;
            d = android.os.Parcel.obtain();
            r = android.os.Parcel.obtain();
            d.writeInterfaceToken("com.qf.btsdk.IBTBinderPool");
            d.writeString("btSettingBinder");
            pool.transact(512, d, r, 0);
            r.readException();
            android.os.IBinder setting = r.readStrongBinder();
            d.recycle();
            r.recycle();
            d = r = null;
            if (setting == null) return null;
            d = android.os.Parcel.obtain();
            r = android.os.Parcel.obtain();
            d.writeInterfaceToken("com.qf.btsdk.IBTSettingBinderServer");
            setting.transact(2048, d, r, 0);
            r.readException();
            String n = r.readString();
            return n == null || n.trim().isEmpty() ? null : n.trim();
        } catch (Throwable e) {
            return null;
        } finally {
            if (d != null) d.recycle();
            if (r != null) r.recycle();
        }
    }

    /** Phones found by the last search that are not remembered yet. */
    public List<Device> found() {
        List<Device> l = new ArrayList<>();
        for (Device d : found.values()) if (!known.containsKey(d.address)) l.add(d);
        return l;
    }

    /** The unit's own Bluetooth name, as phones see it. */
    public String localName() {
        if (nforce()) return hz().localName();
        String n = prop("persist.sys.qf.bt.local.name");
        return n == null || n.isEmpty() ? null : n;
    }

    // ---- Module lines --------------------------------------------------------------------------

    private void parse(String line) {
        Matcher m = MX.matcher(line);
        if (m.matches()) {
            remember(m.group(2), clean(m.group(3)));
            changed();
            return;
        }
        m = SF.matcher(line);
        if (m.matches()) {
            String a = norm(m.group(2));
            found.put(a, new Device(a, clean(m.group(3))));
            changed();
            return;
        }
        if (line.startsWith("SH") && searching) {
            searching = false;
            LoadingBanner.stop("bt-search");
            changed();
        }
    }

    private static String clean(String n) {
        if (n == null) return null;
        n = n.replace("|", " ").trim();
        return n.isEmpty() ? null : n;
    }

    private void remember(String address, String name) {
        String a = norm(address);
        if (a.length() != 12) return;
        Device d = known.get(a);
        if (d == null) known.put(a, new Device(a, name));
        else if (name != null) d.name = name;
        save();
    }

    public void forget(String address) {
        String a = norm(address);
        known.remove(a);
        if (nforce()) hz().unpair(pretty(a));
        else goc().send("CV" + a);
        save();
        changed();
    }

    // ---- Actions -------------------------------------------------------------------------------

    /** Asks the module for its paired list (a few times: we only see part of the line). */
    public void refresh() {
        if (nforce()) {
            hz().requestPaired();
            return;
        }
        goc().start();
        goc().listen(4000);
        for (int i = 0; i < 3; i++) {
            main.postDelayed(new Runnable() {
                public void run() { goc().send("MX"); }
            }, 150 + i * 1100L);
        }
    }

    /** TopWay's module searches while a phone is connected (its factory app does so too). */
    public boolean searchWhileConnected() { return twModule() != null; }

    public void search() {
        if (isConnected() && !searchWhileConnected()) {
            LoadingBanner.flash("bt-search", LoadingBanner.t("Prvo odspoji telefon", "Disconnect the phone first"), 2500);
            return;
        }
        final boolean nf = nforce();
        if (!nf) goc().start();
        found.clear();
        searching = true;
        changed();
        LoadingBanner.start("bt-search", LoadingBanner.t("Traženje uređaja…", "Searching for devices…"));
        if (nf) {
            hz().scan(true);
            // TopWay's module ends the search itself and says so: give it up to 45 s.
            main.postDelayed(new Runnable() {
                public void run() {
                    if (!searching) return;
                    hz().scan(false);
                    searching = false;
                    LoadingBanner.stop("bt-search");
                    changed();
                }
            }, twModule() != null ? 45000 : 15000);
            return;
        }
        goc().listen(16000);
        main.postDelayed(new Runnable() {
            public void run() { goc().send("SD"); }
        }, 150);
        main.postDelayed(new Runnable() {
            public void run() {
                if (!searching) return;
                goc().send("ST");
                searching = false;
                LoadingBanner.stop("bt-search");
                changed();
            }
        }, 15000);
    }

    public void connect(Device d) { connect(d, false); }

    /** Pairs a phone found by the search, then connects to it. */
    public void pair(Device d) { connect(d, true); }

    private void connect(final Device d, final boolean pair) {
        if (connecting != null) return;
        final boolean nf = nforce();
        if (!nf) goc().start();
        if (searching) {
            if (nf) hz().scan(false);
            else goc().send("ST");
            searching = false;
            LoadingBanner.stop("bt-search");
        }
        final String cur = connectedAddress();
        if (d.address.equals(cur)) return;
        connecting = d.address;
        connectStarted = System.currentTimeMillis();
        changed();
        LoadingBanner.start("bt-connect", LoadingBanner.t((pair ? "Uparivanje sa " : "Povezivanje sa ") + d.label() + "…",
                (pair ? "Pairing with " : "Connecting to ") + d.label() + "…"));
        if (nf) {
            if (cur != null) hz().disconnectAll();
            main.postDelayed(new Runnable() {
                public void run() {
                    if (pair) {
                        // Pair only; the watch connects once the module lists the phone as paired
                        // (the phone may ask to confirm the code first).
                        pairing = true;
                        pairFallback = false;
                        pairTicks = 0;
                        hz().pair(pretty(d.address));
                    } else {
                        hz().btConnect(pretty(d.address), d.name);
                    }
                }
            }, cur != null ? 1500 : 100);
            main.postDelayed(watch, 1000);
            return;
        }
        if (cur != null) goc().send("CD");
        main.postDelayed(new Runnable() {
            public void run() {
                if (pair) {
                    goc().send("DB" + d.address);
                    main.postDelayed(new Runnable() {
                        public void run() { if (!d.address.equals(connectedAddress())) goc().send("CC" + d.address); }
                    }, 6000);
                } else {
                    goc().send("CC" + d.address);
                }
            }
        }, cur != null ? 1500 : 100);
        main.postDelayed(watch, 1000);
    }

    private final Runnable watch = new Runnable() {
        @Override
        public void run() {
            if (connecting == null) return;
            if (pairing) {
                long t = System.currentTimeMillis() - connectStarted;
                if (modulePaired.contains(connecting)) {
                    // Paired: now connect calls and music, with the usual time to do so.
                    pairing = false;
                    connectStarted = System.currentTimeMillis();
                    Device d = found.get(connecting);
                    hz().btConnect(pretty(connecting), d != null ? d.name : null);
                } else if (t > 25000 && !pairFallback) {
                    // No paired list answer: some modules pair on connect instead.
                    pairFallback = true;
                    Device d = found.get(connecting);
                    hz().btConnect(pretty(connecting), d != null ? d.name : null);
                } else if (t > 60000) {
                    pairing = false;
                    connecting = null;
                    LoadingBanner.stop("bt-connect");
                    LoadingBanner.flash("bt-connect-fail", LoadingBanner.t("Povezivanje nije uspelo — uključi Bluetooth na telefonu",
                            "Could not connect — turn on Bluetooth on the phone"), 3500);
                    changed();
                    return;
                } else if (++pairTicks % 3 == 0) {
                    hz().requestPaired();
                }
                if (pairing || !connecting.equals(connectedAddress())) {
                    main.postDelayed(this, 700);
                    return;
                }
            }
            String a = connectedAddress();
            if (connecting.equals(a)) {
                Device d = known.get(a);
                if (d == null) d = found.get(a);
                remember(a, d != null ? d.name : null);
                String label = known.get(a).label();
                connecting = null;
                LoadingBanner.stop("bt-connect");
                LoadingBanner.flash("bt-connected", LoadingBanner.t("Povezano: ", "Connected: ") + label, 2500);
                // BT audio becomes the source (done already when "BT audio on connect" is on).
                if (!Prefs.bool(app, Prefs.BT_AUTO_SELECT, true) || nforce()) MediaHub.get(app).select(MediaHub.BLUETOOTH);
                changed();
                return;
            }
            if (System.currentTimeMillis() - connectStarted > 30000) {
                connecting = null;
                LoadingBanner.stop("bt-connect");
                LoadingBanner.flash("bt-connect-fail", LoadingBanner.t("Povezivanje nije uspelo — uključi Bluetooth na telefonu",
                        "Could not connect — turn on Bluetooth on the phone"), 3500);
                changed();
                return;
            }
            main.postDelayed(this, 700);
        }
    };

    public void disconnect() {
        if (nforce()) {
            hz().disconnectAll();
        } else {
            goc().start();
            goc().send("CD");
        }
        main.postDelayed(new Runnable() {
            public void run() { changed(); }
        }, 1500);
    }

    // ---- Storage -------------------------------------------------------------------------------

    private void load() {
        try {
            JSONArray a = new JSONArray(Prefs.str(app, P_KNOWN, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String ad = norm(o.optString("a"));
                if (ad.length() == 12) known.put(ad, new Device(ad, o.has("n") ? o.optString("n") : null));
            }
        } catch (Exception ignored) {
        }
    }

    private void save() {
        try {
            JSONArray a = new JSONArray();
            for (Device d : known.values()) {
                JSONObject o = new JSONObject();
                o.put("a", d.address);
                if (d.name != null) o.put("n", d.name);
                a.put(o);
            }
            Prefs.put(app, P_KNOWN, a.toString());
        } catch (Exception ignored) {
        }
    }

    private static String prop(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            return (String) sp.getMethod("get", String.class).invoke(null, key);
        } catch (Throwable e) {
            return null;
        }
    }
}
