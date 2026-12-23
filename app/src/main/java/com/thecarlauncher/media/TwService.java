package com.thecarlauncher.media;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;

import java.lang.reflect.Method;

/**
 * TopWay units (TS9 / TS10 / TS18, com.tw.* firmware): the MCU radio and the audio source through
 * the firmware's android.tw.john.TWUtil, reached by reflection (no firmware classes are needed to
 * build). Message ids and commands as used by the stock radio and checked on a TS10 (UIS7862):
 * 1025 radio state / commands, 1026 tune and preset list, 1028 RDS, 1029 radiotext, 769 radio
 * on / off, 40448 audio source, 40465 "radio screen in front". Bluetooth music stays with Android's
 * media sessions (the com.tw.bt app), so the Bluetooth part of this backend reports nothing.
 */
public final class TwService implements UnitBackend {
    private static final String CLS = "android.tw.john.TWUtil";
    private static final int MSG_STATUS = 1025, MSG_PRESET = 1026, MSG_RDS = 1028, MSG_RT_TEXT = 1029,
            MSG_RANGE = 1030, MSG_RADIO_ON = 769, MSG_SOURCE = 40448, MSG_ACTIVITY = 40465;
    private static final short[] IDS = {265, 266, 274, 513, 515, 769, 1025, 1026, 1028, 1029, 1030,
            (short) 40448, (short) 40449};
    /** Status flags (1025 arg1=0): 0x08 local, 0x10 stereo, 0x80 seeking. */
    private static final int F_SEEKING = 0x80;
    /** Commands go out one at a time with this gap, so a burst never floods the MCU. */
    private static final long GAP_MS = 60;
    private static final int PRESETS = 30;

    private static TwService sInstance;
    private final Context app;
    private final Handler worker;
    private final Handler incoming = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(Message m) { onMessage(m); }
    };

    private Object tw;
    private Method write2, write3;
    private String error = "not connected yet";
    private long lastOpenTry;

    private volatile int freq, flags, source = -1, band = -1;
    private volatile boolean radioOn;
    private volatile String ps, rt;
    private final int[] presets = new int[PRESETS];
    /** Last messages (id → values), for the device report. */
    private final java.util.Map<Integer, String> raw = new java.util.TreeMap<>();

    public static synchronized TwService get(Context c) {
        if (sInstance == null) sInstance = new TwService(c.getApplicationContext());
        return sInstance;
    }

    /** True when the firmware has TopWay's TWUtil. */
    public static boolean present() {
        try {
            Class.forName(CLS);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The unit's Bluetooth module, or null when the unit uses Android's Bluetooth. */
    private final TwBluetooth bt;

    /** True when the phone link runs in the unit's own Bluetooth module (not Android's). */
    public static boolean ownBluetooth() { return present() && TwBluetooth.used(); }

    public boolean hasOwnBluetooth() { return bt != null; }

    /** The unit's Bluetooth module, for the devices page (null with Android's Bluetooth). */
    public TwBluetooth module() { return bt; }

    private TwService(Context c) {
        app = c;
        bt = TwBluetooth.used() ? new TwBluetooth() : null;
        HandlerThread t = new HandlerThread("tw-mcu");
        t.start();
        worker = new Handler(t.getLooper());
        open();
    }

    private synchronized boolean open() {
        if (tw != null) return true;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastOpenTry < 5000) return false;
        lastOpenTry = now;
        try {
            Class<?> k = Class.forName(CLS);
            Object o;
            try {
                o = k.getConstructor(int.class).newInstance(1);
            } catch (NoSuchMethodException e) {
                o = k.getConstructor().newInstance();
            }
            Object r = k.getMethod("open", short[].class).invoke(o, (Object) IDS);
            k.getMethod("start").invoke(o);
            k.getMethod("addHandler", String.class, Handler.class).invoke(o, "MibDroid", incoming);
            write2 = k.getMethod("write", int.class, int.class);
            write3 = k.getMethod("write", int.class, int.class, int.class);
            tw = o;
            error = r instanceof Integer && (Integer) r != 0 ? "open() returned " + r : null;
            // Ask the MCU for its whole radio state.
            send(MSG_STATUS, 255, 0, 2);
            send(MSG_RDS, 255, 0, 2);
            send(MSG_RANGE, 0, 0, 2);
            return true;
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            error = "TWUtil: " + c.getClass().getSimpleName() + (c.getMessage() != null ? " " + c.getMessage() : "");
            tw = null;
            return false;
        }
    }

    private synchronized void closeLink(String why) {
        error = why;
        Object o = tw;
        tw = null;
        if (o == null) return;
        try {
            o.getClass().getMethod("removeHandler", String.class).invoke(o, "MibDroid");
            o.getClass().getMethod("stop").invoke(o);
            o.getClass().getMethod("close").invoke(o);
        } catch (Throwable ignored) {
        }
    }

    // ---- Commands ------------------------------------------------------------------------------

    private long nextAt;

    /** Queues a command (argc 2: what, a1; 3: what, a1, a2). */
    private synchronized void send(final int what, final int a1, final int a2, final int argc) {
        // 1025,0 is the radio's AUTO STORE: it would overwrite every station saved in the radio.
        if (what == MSG_STATUS && a1 == 0) return;
        long now = android.os.SystemClock.uptimeMillis();
        nextAt = Math.max(now, nextAt + GAP_MS);
        worker.postAtTime(new Runnable() {
            @Override
            public void run() {
                Object o;
                Method m2, m3;
                synchronized (TwService.this) {
                    if (tw == null && !open()) return;
                    o = tw;
                    m2 = write2;
                    m3 = write3;
                }
                try {
                    if (argc >= 3) m3.invoke(o, what, a1, a2);
                    else m2.invoke(o, what, a1);
                } catch (Throwable t) {
                    closeLink("write " + what + ": " + t.getClass().getSimpleName());
                }
            }
        }, nextAt);
    }

    private void send(int what, int a1) { send(what, a1, 0, 2); }

    private void send(int what, int a1, int a2) { send(what, a1, a2, 3); }

    // ---- Incoming ------------------------------------------------------------------------------

    private void onMessage(Message m) {
        if (m.what != 274) {
            synchronized (raw) {
                raw.put(m.what, m.arg1 + "," + m.arg2 + (m.obj instanceof String ? "," + m.obj : ""));
            }
        }
        switch (m.what) {
            case MSG_STATUS:
                if (m.arg1 == 0) flags = m.arg2;
                else if (m.arg1 == 1) band = m.arg2;
                else if (m.arg1 == 2) {
                    if (m.arg2 != freq) {
                        freq = m.arg2;
                        rt = null;
                        ps = null;
                    }
                    if (m.obj instanceof String) setPs((String) m.obj);
                }
                break;
            case MSG_PRESET: {
                int idx = m.arg1 & 0xFF;
                if (idx < PRESETS && m.arg2 > 0) presets[idx] = m.arg2;
                break;
            }
            case MSG_RDS:
                if (m.obj instanceof String) setPs((String) m.obj);
                break;
            case MSG_RT_TEXT:
                if (m.obj instanceof String) {
                    String t = ((String) m.obj).trim();
                    rt = t.length() > 0 ? t : null;
                }
                break;
            case MSG_RADIO_ON:
                radioOn = m.arg1 != 0;
                break;
            case MSG_SOURCE:
                source = m.arg1;
                break;
        }
    }

    private void setPs(String s) {
        String t = s.trim();
        ps = t.length() > 0 ? t : null;
    }

    // ---- UnitBackend ---------------------------------------------------------------------------

    @Override
    public boolean available() {
        return tw != null || open();
    }

    @Override
    public String error() { return error; }

    /** True while the radio is the unit's audio source. */
    public boolean radioIsSource() { return source == 1 && radioOn; }

    /** The unit switched to another audio source (not known yet: false). */
    public boolean radioLostToOther() { return source >= 0 && source != 1; }

    @Override
    public void claimForMedia() {
        if (radioOn || source == 1) radioOff();
    }

    /** Like Back in the stock radio: the MCU switches the radio off, Android media plays again. */
    private void radioOff() { send(MSG_ACTIVITY, 192, 129); }

    @Override
    public void enterRadio() {
        // "Radio in front" switches the radio on; then the radio becomes the audio source.
        send(MSG_ACTIVITY, 192, 1);
        send(MSG_SOURCE, 1);
        send(MSG_STATUS, 255);
    }

    @Override
    public void exitRadio() { radioOff(); }

    @Override
    public int radioFreq() {
        int f = freq;
        return f >= 6000 && f <= 11000 ? f : 0;
    }

    @Override
    public String radioName() { return ps; }

    @Override
    public String radioText() { return rt; }

    @Override
    public boolean radioSeeking() { return (flags & F_SEEKING) != 0; }

    @Override
    public void radioTune(int f) { send(MSG_PRESET, 255, f); }

    /** 1025,1,0 seeks up, 1025,1,1 down. */
    @Override
    public void radioSeek(boolean up) { send(MSG_STATUS, 1, up ? 0 : 1); }

    @Override
    public void radioLocal(boolean on) { send(MSG_STATUS, 4, on ? 1 : 0); }

    @Override
    public void radioRds(boolean on) { send(MSG_RDS, 0, on ? 1 : 0); }

    /** The radio's own search stores into its presets (overwriting them): the launcher scans by seeking. */
    @Override
    public boolean radioSearch() { return false; }

    @Override
    public int[] radioStations() { return null; }

    @Override
    public void enterBluetooth() { if (bt != null) bt.enter(); }

    @Override
    public void exitBluetooth() { if (bt != null) bt.exit(); }

    @Override
    public String[] btSong() { return bt != null ? bt.song() : null; }

    @Override
    public int btPlaying() { return bt != null ? bt.playing() : -1; }

    @Override
    public long btDurationMs() { return bt != null ? bt.lengthMs() : 0; }

    @Override
    public long btPositionMs() { return bt != null ? bt.positionMs() : -1; }

    @Override
    public void btPlayPause() { if (bt != null) bt.playPause(); }

    @Override
    public void btPlay() { if (bt != null) bt.play(); }

    @Override
    public void btNext() { if (bt != null) bt.next(); }

    @Override
    public void btPrevious() { if (bt != null) bt.previous(); }

    @Override
    public void btPowerOn() {}

    @Override
    public void btConnect(String address, String name) { if (bt != null) bt.connect(address); }

    @Override
    public String[] btPhone() { return bt != null ? bt.phone() : null; }

    @Override
    public String appOnTop() { return null; }

    @Override
    public String radioPackage() { return null; }

    @Override
    public String btPackage() { return "com.tw.bt"; }

    @Override
    public String describe() {
        if (!available()) return "  not available (" + error + ")\n";
        String r;
        synchronized (raw) {
            r = raw.toString();
        }
        return "  freq=" + freq + " band=" + band + " flags=0x" + Integer.toHexString(flags) + " radioOn=" + radioOn
                + " source=" + source + " ps=" + ps + (error != null ? " (" + error + ")" : "") + "\n"
                + "  presets=" + java.util.Arrays.toString(presets) + "\n"
                + "  messages: " + r + "\n"
                + (bt != null ? bt.describe() : "  bluetooth: Android's (persist.tw.bt.module=0)\n");
    }
}
