package com.thecarlauncher.util;

import android.content.Context;

import com.thecarlauncher.BuildConfig;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The service keys built into the APK (device report, factory app upload). CI stores them encrypted
 * (AES-256-CBC, the 16-byte IV first) with a random key made for each build, which only the code
 * holds, so they are not readable as text in the APK. Local builds have none.
 */
public final class Secrets {
    public static final String REPORT = "s1.bin", APK_UPLOAD = "s2.bin";

    private Secrets() {}

    /** The key, or null when this build has none. */
    public static String get(Context c, String name) {
        String k = BuildConfig.K;
        if (k == null || k.length() != 64) return null;
        try {
            InputStream in = c.getAssets().open(name);
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int r;
            while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
            in.close();
            byte[] all = b.toByteArray();
            if (all.length <= 16) return null;
            Cipher ci = Cipher.getInstance("AES/CBC/PKCS5Padding");
            ci.init(Cipher.DECRYPT_MODE, new SecretKeySpec(hex(k), "AES"), new IvParameterSpec(all, 0, 16));
            String t = new String(ci.doFinal(all, 16, all.length - 16), "UTF-8").trim();
            return t.isEmpty() ? null : t;
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] hex(String s) {
        byte[] o = new byte[s.length() / 2];
        for (int i = 0; i < o.length; i++) o[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return o;
    }
}
