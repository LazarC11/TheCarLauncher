package com.thecarlauncher.apps;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

import com.thecarlauncher.R;

import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Draws an app's icon as a factory MENU tile picture: the original icon traced, every edge
 * between two of its colours becoming a thin silver line (light at the top, darker below) with
 * the factory's black drop shadow, sized and placed like the factory artwork (235×154; made here
 * at twice that).
 *
 * <p>The unit's own apps (radio, phone, navigation, settings…) get the factory picture of their
 * kind. Pictures are cached until the app is updated.
 */
public final class IconStyler {
    private IconStyler() {}

    /** Bump when the drawing changes, so cached pictures are made again. */
    private static final int VERSION = 3;
    /** Size the app's icon is read at. */
    private static final int S = 192;
    /** Working scale: four times the factory picture; the result is half of that. */
    private static final int K = 4;
    private static final int OUT_W = 235 * 2, OUT_H = 154 * 2;
    /** Factory line width (3.9 px on the 235×154 picture). */
    private static final float SW = 3.9f * K;
    private static final int RAD = Math.round(SW / 2);
    /** Empty margin around the symbol while working (blur, shadow). */
    private static final int M = 12 * K;

    private static final Map<Integer, Drawable> RES = new HashMap<>();

    /** Tile picture for an app, or null when its icon can't be read. */
    public static Drawable tile(Context c, String pkg, String cls, String label, Drawable icon,
                                boolean system, long stamp) {
        if (system) {
            int res = factory(pkg + " " + cls + " " + label);
            if (res != 0) return resTile(c, res);
        }
        String name = Integer.toHexString((pkg + "/" + cls).hashCode());
        File dir = new File(c.getCacheDir(), "tiles");
        File f = new File(dir, name + "_" + stamp + "_v" + VERSION + ".png");
        if (f.exists()) {
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) return new BitmapDrawable(c.getResources(), b);
        }
        Bitmap b;
        try {
            b = traceIcon(icon);
        } catch (Throwable t) {
            return null;
        }
        if (b == null) return null;
        try {
            dir.mkdirs();
            File[] old = dir.listFiles();
            if (old != null) for (File o : old) if (o.getName().startsWith(name + "_")) o.delete();
            FileOutputStream out = new FileOutputStream(f);
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.close();
        } catch (Exception ignored) {
        }
        return new BitmapDrawable(c.getResources(), b);
    }

    /**
     * Tile picture for one of the launcher's own pictures: factory tile artwork as it is; a line
     * glyph (ui_ic_…) redrawn with the factory line and shadow.
     */
    public static synchronized Drawable resTile(Context c, int res) {
        Drawable d = RES.get(res);
        if (d == null) {
            Bitmap src = BitmapFactory.decodeResource(c.getResources(), res);
            Bitmap b = null;
            if (src != null && src.getWidth() == 235 && src.getHeight() == 154) {
                b = src;
            } else if (src != null) {
                try {
                    b = lineGlyph(src);
                } catch (Throwable ignored) {
                }
            }
            d = b != null ? new BitmapDrawable(c.getResources(), b) : c.getDrawable(res);
            RES.put(res, d);
        }
        return d.getConstantState().newDrawable(c.getResources());
    }

    // ---- The unit's own apps: factory pictures ------------------------------------------------

    private static final Object[][] KINDS = {
            // Kinds the factory has no picture for: traced from their own icon.
            {0, "video", "camera", "gallery", "photo", "movie"},
            {R.drawable.ui_ic_bt, "bluetooth", "bt.", ".bt", "nforce", "a2dp"},
            {R.drawable.ui_tile_radio, "radio", "tuner", " fm"},
            {R.drawable.ui_tile_carplay, "carplay"},
            {R.drawable.ui_tile_androidauto, "android auto", "androidauto", "gearhead"},
            {R.drawable.ui_tile_appconnect, "carlife", "zlink", "autolink", "mirror", "easyconn", "phonelink"},
            {R.drawable.ui_tile_nav, "navi", "gps", "igo"},
            {R.drawable.ui_tile_phone, "dialer", "phone", "telecom"},
            {R.drawable.ui_ic_person, "contact", "people"},
            {R.drawable.ui_tile_sound, "equaliz", "equalis", " eq", "dsp"},
            {R.drawable.ui_tile_media, "music", "audio", "media", "mp3"},
            {R.drawable.ui_ic_aux, "aux", "avin", "av in", "line in"},
            {R.drawable.ui_ic_usb, "usb"},
            {R.drawable.ui_ic_clock, "clock", "alarm", "deskclock"},
            {R.drawable.ui_ic_folder, "filemanager", "file manager", "explorer"},
            {R.drawable.ui_ic_wlan, "wifi", "wlan", "hotspot"},
            {R.drawable.ui_tile_car, "obd", "vehicle", "carinfo", "canbus"},
            {R.drawable.ui_tile_settings, "setting", "setup"},
            {R.drawable.ui_ic_download, "update"},
    };

    /** Factory picture for the kind of system app the name says, or 0. */
    static int factory(String name) {
        String n = " " + name.toLowerCase(Locale.ROOT) + " ";
        for (Object[] k : KINDS) {
            for (int i = 1; i < k.length; i++) if (n.contains((String) k[i])) return (Integer) k[0];
        }
        return 0;
    }

    // ---- Tracing an app's icon -------------------------------------------------------------------

    static Bitmap traceIcon(Drawable icon) {
        int[] px = render(icon);
        int n = S * S;
        boolean[] op = new boolean[n];
        int opaque = 0;
        for (int i = 0; i < n; i++) if ((px[i] >>> 24) > 128) { op[i] = true; opaque++; }
        if (opaque < n / 50) return null;
        int[] lab = new int[n];
        int count = regions(px, op, opaque, lab);

        int x0 = S, y0 = S, x1 = -1, y1 = -1, sil = 0;
        for (int y = 0; y < S; y++) for (int x = 0; x < S; x++) {
            if (lab[y * S + x] < 0) continue;
            sil++;
            if (x < x0) x0 = x;
            if (x > x1) x1 = x;
            if (y < y0) y0 = y;
            if (y > y1) y1 = y;
        }
        if (x1 < 0) return null;
        int bw = x1 - x0 + 1, bh = y1 - y0 + 1;
        // A full-bleed square (an adaptive icon's background) has no outline of its own.
        boolean square = sil > 0.97f * bw * bh;
        Geo g = new Geo(bw, bh);
        boolean[] line = new boolean[g.w * g.h];
        boolean[] mask = new boolean[n];
        for (int k = 0; k < count; k++) {
            boolean any = false;
            for (int i = 0; i < n; i++) { mask[i] = lab[i] == k; any |= mask[i]; }
            if (!any) continue;
            boolean[] reg = place(mask, S, S, x0, y0, bw, bh, g);
            // The edge of this colour area: a band of the factory line width along it.
            float[] in = chamfer(reg, g.w, g.h, true);
            boolean[] out = not(reg);
            float[] dOut = chamfer(out, g.w, g.h, false);
            for (int i = 0; i < line.length; i++) {
                if (reg[i] ? in[i] <= RAD : dOut[i] <= RAD) line[i] = true;
            }
        }
        if (square) {
            for (int i = 0; i < n; i++) mask[i] = lab[i] >= 0;
            boolean[] s = place(mask, S, S, x0, y0, bw, bh, g);
            float[] in = chamfer(s, g.w, g.h, true);
            float[] out = chamfer(not(s), g.w, g.h, false);
            for (int i = 0; i < line.length; i++) {
                if (s[i] ? in[i] <= 2 * RAD : out[i] <= 2 * RAD) line[i] = false;
            }
        }
        return style(line, g);
    }

    /** One line along each stroke of a line glyph (the launcher's own ui_ic_ pictures). */
    static Bitmap lineGlyph(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        boolean[] m = new boolean[w * h];
        int x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            if ((px[y * w + x] >>> 24) <= 127) continue;
            m[y * w + x] = true;
            if (x < x0) x0 = x;
            if (x > x1) x1 = x;
            if (y < y0) y0 = y;
            if (y > y1) y1 = y;
        }
        if (x1 < 0) return null;
        Geo g = new Geo(x1 - x0 + 1, y1 - y0 + 1);
        boolean[] a = place(m, w, h, x0, y0, x1 - x0 + 1, y1 - y0 + 1, g);
        boolean[] sk = thin(a, g.w, g.h);
        float[] d = chamfer(not(sk), g.w, g.h, false);
        boolean[] line = new boolean[a.length];
        for (int i = 0; i < line.length; i++) line[i] = sk[i] || d[i] <= RAD;
        return style(line, g);
    }

    /** Where the symbol goes: sized like the factory symbols (about 77×72, wide ones up to 95). */
    private static final class Geo {
        final int nw, nh, w, h;

        Geo(int bw, int bh) {
            float sc = Math.min(Math.min(95f * K / bw, 82f * K / bh), (float) Math.sqrt(77f * K * 72f * K / ((float) bw * bh)));
            nw = Math.max(1, Math.round(bw * sc));
            nh = Math.max(1, Math.round(bh * sc));
            w = nw + 2 * M;
            h = nh + 2 * M;
        }
    }

    /** The icon drawn at the working size (an adaptive icon: the part a launcher shows). */
    private static int[] render(Drawable d) {
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        if (Build.VERSION.SDK_INT >= 26 && d instanceof android.graphics.drawable.AdaptiveIconDrawable) {
            android.graphics.drawable.AdaptiveIconDrawable a = (android.graphics.drawable.AdaptiveIconDrawable) d;
            int o = S * 18 / 72; // the middle 72 of 108 units
            for (Drawable l : new Drawable[]{a.getBackground(), a.getForeground()}) {
                if (l == null) continue;
                l.setBounds(-o, -o, S + o, S + o);
                l.draw(cv);
            }
        } else {
            Rect keep = d.copyBounds();
            d.setBounds(0, 0, S, S);
            d.draw(cv);
            d.setBounds(keep);
        }
        int[] px = new int[S * S];
        b.getPixels(px, 0, S, 0, 0, S, S);
        b.recycle();
        return px;
    }

    private static int dist(int a, int b) {
        return Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255))
                + Math.abs((a & 255) - (b & 255));
    }

    /**
     * The icon's colour areas (a gradient stays one area); areas under 1.2 % of the icon join
     * the neighbour they share most edge with. Returns the number of labels; lab[i] = -1 outside.
     */
    private static int regions(int[] px, boolean[] op, int opaque, int[] lab) {
        int n = S * S;
        java.util.Arrays.fill(lab, -1);
        int[] queue = new int[n];
        int[] sizes = new int[n];
        int count = 0;
        for (int s = 0; s < n; s++) {
            if (!op[s] || lab[s] >= 0) continue;
            int k = count++, seed = px[s], head = 0, tail = 0;
            lab[s] = k;
            queue[tail++] = s;
            while (head < tail) {
                int i = queue[head++], x = i % S, y = i / S;
                for (int dir = 0; dir < 4; dir++) {
                    int nx = x + (dir == 0 ? 1 : dir == 1 ? -1 : 0), ny = y + (dir == 2 ? 1 : dir == 3 ? -1 : 0);
                    if (nx < 0 || ny < 0 || nx >= S || ny >= S) continue;
                    int j = ny * S + nx;
                    if (!op[j] || lab[j] >= 0) continue;
                    if (dist(px[i], px[j]) < 48 && dist(seed, px[j]) < 150) {
                        lab[j] = k;
                        queue[tail++] = j;
                    }
                }
            }
            sizes[k] = tail;
        }
        int min = Math.round(opaque * 0.012f);
        boolean changed = true;
        int[] shared = new int[count];
        while (changed) {
            changed = false;
            for (int k = 0; k < count; k++) {
                if (sizes[k] == 0 || sizes[k] >= min) continue;
                java.util.Arrays.fill(shared, 0);
                for (int i = 0; i < n; i++) {
                    if (lab[i] != k) continue;
                    int x = i % S, y = i / S;
                    if (x > 0 && lab[i - 1] >= 0 && lab[i - 1] != k) shared[lab[i - 1]]++;
                    if (x < S - 1 && lab[i + 1] >= 0 && lab[i + 1] != k) shared[lab[i + 1]]++;
                    if (y > 0 && lab[i - S] >= 0 && lab[i - S] != k) shared[lab[i - S]]++;
                    if (y < S - 1 && lab[i + S] >= 0 && lab[i + S] != k) shared[lab[i + S]]++;
                }
                int to = -1;
                for (int t = 0; t < count; t++) if (shared[t] > 0 && (to < 0 || shared[t] > shared[to])) to = t;
                for (int i = 0; i < n; i++) if (lab[i] == k) lab[i] = to;
                if (to >= 0) sizes[to] += sizes[k];
                sizes[k] = 0;
                changed = true;
            }
        }
        return count;
    }

    /**
     * A mask (part x0,y0,bw,bh of a w-wide picture) scaled into the working canvas, its pixel
     * steps rounded off.
     */
    private static boolean[] place(boolean[] m, int w, int h, int x0, int y0, int bw, int bh, Geo g) {
        int[] src = new int[w * h];
        for (int i = 0; i < src.length; i++) src[i] = m[i] ? 0xFFFFFFFF : 0;
        Bitmap sb = Bitmap.createBitmap(src, w, h, Bitmap.Config.ARGB_8888);
        Bitmap cv = Bitmap.createBitmap(g.w, g.h, Bitmap.Config.ARGB_8888);
        new Canvas(cv).drawBitmap(sb, new Rect(x0, y0, x0 + bw, y0 + bh), new Rect(M, M, M + g.nw, M + g.nh),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        sb.recycle();
        int[] px = new int[g.w * g.h];
        cv.getPixels(px, 0, g.w, 0, 0, g.w, g.h);
        cv.recycle();
        float[] a = new float[px.length];
        for (int i = 0; i < px.length; i++) a[i] = (px[i] >>> 24) / 255f;
        blur(a, g.w, g.h, 4);
        boolean[] out = new boolean[a.length];
        for (int i = 0; i < a.length; i++) out[i] = a[i] > 0.5f;
        return out;
    }

    private static boolean[] not(boolean[] a) {
        boolean[] o = new boolean[a.length];
        for (int i = 0; i < a.length; i++) o[i] = !a[i];
        return o;
    }

    /**
     * Distance (px) from each set pixel to the nearest unset one (3-4 chamfer). Outside the
     * canvas counts as unset when edgeEmpty, else as far away.
     */
    private static float[] chamfer(boolean[] a, int w, int h, boolean edgeEmpty) {
        final int INF = 1 << 28;
        int e = edgeEmpty ? 0 : INF;
        int[] d = new int[w * h];
        for (int i = 0; i < d.length; i++) d[i] = a[i] ? INF : 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (d[i] == 0) continue;
            int v = d[i];
            v = Math.min(v, (x > 0 ? d[i - 1] : e) + 3);
            if (y > 0) {
                v = Math.min(v, d[i - w] + 3);
                v = Math.min(v, (x > 0 ? d[i - w - 1] : e) + 4);
                v = Math.min(v, (x < w - 1 ? d[i - w + 1] : e) + 4);
            } else v = Math.min(v, e + 3);
            d[i] = v;
        }
        for (int y = h - 1; y >= 0; y--) for (int x = w - 1; x >= 0; x--) {
            int i = y * w + x;
            if (d[i] == 0) continue;
            int v = d[i];
            v = Math.min(v, (x < w - 1 ? d[i + 1] : e) + 3);
            if (y < h - 1) {
                v = Math.min(v, d[i + w] + 3);
                v = Math.min(v, (x < w - 1 ? d[i + w + 1] : e) + 4);
                v = Math.min(v, (x > 0 ? d[i + w - 1] : e) + 4);
            } else v = Math.min(v, e + 3);
            d[i] = v;
        }
        float[] f = new float[d.length];
        for (int i = 0; i < d.length; i++) f[i] = d[i] >= INF ? Float.MAX_VALUE : d[i] / 3f;
        return f;
    }

    /** Gaussian-like blur: three box blurs of radius r each way. */
    private static void blur(float[] a, int w, int h, int r) {
        float[] t = new float[a.length];
        for (int pass = 0; pass < 3; pass++) {
            for (int y = 0; y < h; y++) {
                float sum = 0;
                int row = y * w;
                for (int x = -r; x <= r; x++) sum += a[row + Math.max(0, Math.min(w - 1, x))];
                for (int x = 0; x < w; x++) {
                    t[row + x] = sum / (2 * r + 1);
                    sum += a[row + Math.min(w - 1, x + r + 1)] - a[row + Math.max(0, x - r)];
                }
            }
            for (int x = 0; x < w; x++) {
                float sum = 0;
                for (int y = -r; y <= r; y++) sum += t[Math.max(0, Math.min(h - 1, y)) * w + x];
                for (int y = 0; y < h; y++) {
                    a[y * w + x] = sum / (2 * r + 1);
                    sum += t[Math.min(h - 1, y + r + 1) * w + x] - t[Math.max(0, y - r) * w + x];
                }
            }
        }
    }

    /** Zhang-Suen thinning: a connected one-pixel centre line. */
    private static boolean[] thin(boolean[] in, int w, int h) {
        boolean[] a = in.clone();
        int[] list = new int[a.length];
        int len = 0;
        for (int i = 0; i < a.length; i++) {
            int x = i % w, y = i / w;
            if (a[i] && x > 0 && y > 0 && x < w - 1 && y < h - 1) list[len++] = i;
        }
        int[] del = new int[len];
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int step = 0; step < 2; step++) {
                int nd = 0;
                for (int k = 0; k < len; k++) {
                    int i = list[k];
                    if (!a[i]) continue;
                    boolean p2 = a[i - w], p3 = a[i - w + 1], p4 = a[i + 1], p5 = a[i + w + 1],
                            p6 = a[i + w], p7 = a[i + w - 1], p8 = a[i - 1], p9 = a[i - w - 1];
                    boolean[] nb = {p2, p3, p4, p5, p6, p7, p8, p9};
                    int b = 0, t = 0;
                    for (int q = 0; q < 8; q++) {
                        if (nb[q]) b++;
                        if (!nb[q] && nb[(q + 1) % 8]) t++;
                    }
                    if (b < 2 || b > 6 || t != 1) continue;
                    if (step == 0 ? (p2 && p4 && p6) || (p4 && p6 && p8) : (p2 && p4 && p8) || (p2 && p6 && p8)) continue;
                    del[nd++] = i;
                }
                for (int k = 0; k < nd; k++) a[del[k]] = false;
                if (nd > 0) changed = true;
            }
        }
        return a;
    }

    /**
     * The line in the factory look: silver from light (top) to darker (bottom), black shadow a
     * few pixels lower; placed like the factory symbols and halved to the output size.
     */
    private static Bitmap style(boolean[] line, Geo g) {
        int w = g.w, h = g.h;
        float[] la = new float[line.length];
        int top = h, bottom = -1;
        for (int i = 0; i < line.length; i++) {
            if (!line[i]) continue;
            la[i] = 1;
            int y = i / w;
            if (y < top) top = y;
            if (y > bottom) bottom = y;
        }
        if (bottom < 0) return null;
        blur(la, w, h, 3);
        for (int i = 0; i < la.length; i++) la[i] = Math.max(0, Math.min(1, (la[i] - 0.5f) * 2.2f + 0.5f));
        int off = Math.round(3.5f * K);
        // Working canvas position inside the 4× factory picture.
        int bigW = 235 * K, bigH = 154 * K;
        int ox = Math.round(117.5f * K) - g.nw / 2 - M, oy = 75 * K - g.nh / 2 - M;
        float[] alpha = new float[bigW * bigH], grey = new float[bigW * bigH];
        for (int y = 0; y < h; y++) {
            int by = oy + y;
            if (by < 0 || by >= bigH) continue;
            float t = Math.max(0, Math.min(1, (y - top) / (float) Math.max(1, bottom - top)));
            float gr = 244 - 120 * t;
            for (int x = 0; x < w; x++) {
                int bx = ox + x;
                if (bx < 0 || bx >= bigW) continue;
                int i = y * w + x;
                float l = la[i];
                float sh = (y >= off && x >= 1) ? la[(y - off) * w + x - 1] * 0.95f : 0;
                float al = l + sh * (1 - l);
                alpha[by * bigW + bx] = al;
                grey[by * bigW + bx] = gr * l; // premultiplied
            }
        }
        int[] out = new int[OUT_W * OUT_H];
        for (int y = 0; y < OUT_H; y++) for (int x = 0; x < OUT_W; x++) {
            float al = 0, gp = 0;
            for (int dy = 0; dy < 2; dy++) for (int dx = 0; dx < 2; dx++) {
                int i = (y * 2 + dy) * bigW + x * 2 + dx;
                al += alpha[i];
                gp += grey[i];
            }
            al /= 4;
            gp /= 4;
            if (al < 0.004f) continue;
            int gv = Math.min(255, Math.round(gp / al));
            out[y * OUT_W + x] = Math.round(al * 255) << 24 | gv << 16 | gv << 8 | gv;
        }
        return Bitmap.createBitmap(out, OUT_W, OUT_H, Bitmap.Config.ARGB_8888);
    }
}
