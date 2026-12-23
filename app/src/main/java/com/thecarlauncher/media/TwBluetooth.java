package com.thecarlauncher.media;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;

import java.lang.reflect.Method;

/**
 * The Bluetooth module of TopWay units (TS9 / TS10 / TS18) that do not use Android's Bluetooth:
 * the phone link runs in a module on a serial line that the firmware's android.tw.john.TWUtil
 * serves as channel 8 (115200 baud), the same channel the stock com.tw.bt app opens. Read from
 * the stock app (its command names are in it): commands and replies are message ids
 * 3 GET_PAIR_INFO / 4 RETURN_PAIR_INFO (arg1 0: obj3 address, obj4 name), 7 RETURN_HFP (arg1 2:
 * connected), 8 GET_HFP_INFO / 9 RETURN_HFP_INFO (arg1 3..6: connected), 16 GET_AV_INFO,
 * 20 REQUEST_AV_PLAY (0 play / pause, 2 next, 3 previous), 21 RETURN_AV_PLAY (arg1 != 0: playing),
 * 55 RETURN_ID3 (obj3 title, obj4 "artist-#album"), 71 RETURN_MS (arg1 position ms, arg2 length
 * ms). 40465,192,8 makes Bluetooth the unit's audio source (136: leaves it).
 * Units with persist.tw.bt.module=0 use Android's Bluetooth instead (the stock app does the same).
 */
final class TwBluetooth {
    private static final String CLS = "android.tw.john.TWUtil";
    private static final short[] IDS = {262, 267, 274, 513, 515, 769, 1296, (short) 40456, (short) 40477};
    private static final int GET_PAIR_INFO = 3, RETURN_PAIR_INFO = 4, RETURN_HFP = 7, GET_HFP_INFO = 8,
            RETURN_HFP_INFO = 9, GET_AV_INFO = 16, REQUEST_AV_PLAY = 20, RETURN_AV_PLAY = 21,
            RETURN_ID3 = 55, RETURN_MS = 71, MSG_ACTIVITY = 40465;
    private static final long GAP_MS = 60;

    private final Handler worker;
    private final Handler incoming = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(Message m) { onMessage(m); }
    };
    private Object tw;
    private Method write1, write2, write3;
    private String error = "not connected yet";
    private long lastOpenTry, nextAt;

    private volatile boolean connected, playing, playKnown;
    private volatile String title, artist, album, address, name;
    private volatile long positionMs = -1, lengthMs, positionAt;
    private final java.util.Map<Integer, String> raw = new java.util.TreeMap<>();

    /** True when this unit's phone link runs in the TWUtil module (not in Android's Bluetooth). */
    static boolean used() {
        try {
            Class.forName(CLS);
        } catch (Throwable t) {
            return false;
        }
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            int module = (Integer) sp.getMethod("getInt", String.class, int.class).invoke(null, "persist.tw.bt.module", 2);
            return module != 0;
        } catch (Throwable t) {
            return true;
        }
    }

    TwBluetooth() {
        HandlerThread t = new HandlerThread("tw-bt");
        t.start();
        worker = new Handler(t.getLooper());
        worker.post(new Runnable() {
            public void run() { open(); }
        });
    }

    private synchronized boolean open() {
        if (tw != null) return true;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastOpenTry < 5000) return false;
        lastOpenTry = now;
        try {
            Class<?> k = Class.forName(CLS);
            Object o = k.getConstructor(int.class).newInstance(8);
            Object r;
            try {
                r = k.getMethod("open", short[].class, int.class).invoke(o, IDS, 115200);
            } catch (NoSuchMethodException e) {
                r = k.getMethod("open", short[].class).invoke(o, (Object) IDS);
            }
            k.getMethod("start").invoke(o);
            k.getMethod("addHandler", String.class, Handler.class).invoke(o, "MibDroidBt", incoming);
            write1 = k.getMethod("write", int.class);
            write2 = k.getMethod("write", int.class, int.class);
            write3 = k.getMethod("write", int.class, int.class, int.class);
            tw = o;
            error = r instanceof Integer && (Integer) r != 0 ? "open() returned " + r : null;
            // Ask the module what it knows: the phone, the call link, the music.
            send(GET_HFP_INFO, -1, 0, 1);
            send(GET_PAIR_INFO, 2, 0, 2);
            send(GET_AV_INFO, -1, 0, 1);
            return true;
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            error = "TWUtil(8): " + c.getClass().getSimpleName() + (c.getMessage() != null ? " " + c.getMessage() : "");
            tw = null;
            return false;
        }
    }

    boolean available() { return tw != null || open(); }

    /** Queues a command (argc 1: what; 2: what, a1; 3: what, a1, a2), one every 60 ms. */
    private synchronized void send(final int what, final int a1, final int a2, final int argc) {
        long now = android.os.SystemClock.uptimeMillis();
        nextAt = Math.max(now, nextAt + GAP_MS);
        worker.postAtTime(new Runnable() {
            @Override
            public void run() {
                Object o;
                Method m1, m2, m3;
                synchronized (TwBluetooth.this) {
                    if (tw == null && !open()) return;
                    o = tw;
                    m1 = write1;
                    m2 = write2;
                    m3 = write3;
                }
                try {
                    if (argc >= 3) m3.invoke(o, what, a1, a2);
                    else if (argc == 2) m2.invoke(o, what, a1);
                    else m1.invoke(o, what);
                } catch (Throwable t) {
                    synchronized (TwBluetooth.this) {
                        error = "write " + what + ": " + t.getClass().getSimpleName();
                        tw = null;
                    }
                }
            }
        }, nextAt);
    }

    // ---- Replies -----------------------------------------------------------------------------

    /** obj3 / obj4 of a TWUtil.TWObject, or the string / bytes the message carries. */
    private static String part(Object obj, String field) {
        if (obj == null) return null;
        if (obj instanceof String) return "obj3".equals(field) ? (String) obj : null;
        if (obj instanceof byte[]) return "obj3".equals(field) ? new String((byte[]) obj) : null;
        try {
            Object v = obj.getClass().getField(field).get(obj);
            if (v instanceof byte[]) return new String((byte[]) v);
            return v instanceof String ? (String) v : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String clean(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private void onMessage(Message m) {
        String s3 = part(m.obj, "obj3"), s4 = part(m.obj, "obj4");
        if (m.what < 1000) {
            synchronized (raw) {
                // The phone's address and name stay out of the device report.
                boolean priv = m.what == RETURN_PAIR_INFO;
                raw.put(m.what, m.arg1 + "," + m.arg2 + (!priv && s3 != null ? "," + s3 : "") + (!priv && s4 != null ? "," + s4 : ""));
            }
        }
        switch (m.what) {
            case RETURN_HFP:
                setConnected(m.arg1 == 2);
                break;
            case RETURN_HFP_INFO:
                setConnected(m.arg1 >= 3 && m.arg1 <= 6);
                break;
            case RETURN_PAIR_INFO:
                if (m.arg1 == 0) {
                    if (clean(s3) != null) address = clean(s3);
                    if (clean(s4) != null) name = clean(s4);
                }
                break;
            case RETURN_AV_PLAY:
                playing = m.arg1 != 0;
                playKnown = true;
                positionAt = android.os.SystemClock.elapsedRealtime();
                break;
            case RETURN_ID3: {
                title = clean(s3);
                String a = s4;
                int cut = a == null ? -1 : a.lastIndexOf("-#");
                artist = clean(cut < 0 ? a : a.substring(0, cut));
                album = cut < 0 ? null : clean(a.substring(cut + 2));
                break;
            }
            case RETURN_MS:
                positionMs = m.arg1 & Integer.MAX_VALUE;
                lengthMs = Math.max(0, m.arg2);
                positionAt = android.os.SystemClock.elapsedRealtime();
                break;
        }
    }

    private void setConnected(boolean on) {
        if (on && !connected) send(GET_PAIR_INFO, 1, 0, 2);
        if (!on) {
            address = null;
            name = null;
            title = artist = album = null;
            playing = false;
            positionMs = -1;
            lengthMs = 0;
        }
        connected = on;
    }

    // ---- For TwService -------------------------------------------------------------------------

    void enter() { send(MSG_ACTIVITY, 192, 8, 3); }

    void exit() { send(MSG_ACTIVITY, 192, 136, 3); }

    String[] song() {
        if (!connected || (title == null && artist == null)) return null;
        return new String[]{title, artist};
    }

    int playing() { return !connected || !playKnown ? -1 : playing ? 1 : 0; }

    long lengthMs() { return lengthMs; }

    long positionMs() {
        long p = positionMs;
        if (p < 0) return -1;
        // The module reports about once a second: run on in between while playing.
        if (playing) p += android.os.SystemClock.elapsedRealtime() - positionAt;
        return lengthMs > 0 ? Math.min(p, lengthMs) : p;
    }

    void playPause() {
        enter();
        send(REQUEST_AV_PLAY, 0, 0, 2);
    }

    void play() { if (playing() != 1) playPause(); }

    void next() {
        enter();
        send(REQUEST_AV_PLAY, 2, 0, 2);
    }

    void previous() {
        enter();
        send(REQUEST_AV_PLAY, 3, 0, 2);
    }

    String[] phone() {
        if (!connected) return null;
        return new String[]{address, name};
    }

    String describe() {
        String r;
        synchronized (raw) {
            r = raw.toString();
        }
        return "  bluetooth module: " + (tw != null ? "open" : "closed") + (error != null ? " (" + error + ")" : "")
                + " connected=" + connected + " phone=" + (name != null ? "yes" : "no")
                + " playing=" + playing() + " song=" + (title != null ? "yes" : "no")
                + " pos=" + positionMs + "/" + lengthMs + "\n"
                + "  bt messages: " + r + "\n";
    }
}
