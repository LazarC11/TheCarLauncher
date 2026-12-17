package com.thecarlauncher.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.VideoView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Optional start picture or video (Setup → Screen → Boot screen, off by default): shown full
 * screen when the launcher starts after the unit boots, then it fades into the launcher. A
 * picture stays for the chosen time, a video plays to its end (muted unless its sound is
 * switched on); a touch ends either at once. The Android boot animation itself belongs to the
 * firmware and is not changed.
 */
public final class BootScreen {
    public static final String P_ON = "boot_screen_on", P_SECONDS = "boot_screen_seconds",
            P_SOUND = "boot_screen_sound";
    private static final int MAX = 1920;
    /** Once per process: not again when the launcher's screen is only rebuilt. */
    private static boolean shown;

    private BootScreen() {}

    public interface Done { void onDone(boolean ok); }

    public static File file(Context c) { return new File(c.getFilesDir(), "boot_screen.jpg"); }

    public static File video(Context c) { return new File(c.getFilesDir(), "boot_screen.mp4"); }

    public static boolean on(Context c) { return Prefs.bool(c, P_ON, false); }

    /** A picture or a video has been chosen. */
    public static boolean hasPicture(Context c) { return file(c).exists() || video(c).exists(); }

    public static boolean isVideo(Context c) { return video(c).exists(); }

    public static boolean sound(Context c) { return Prefs.bool(c, P_SOUND, false); }

    public static int seconds(Context c) { return Math.max(1, Math.min(10, Prefs.integer(c, P_SECONDS, 3))); }

    public static void setSeconds(Context c, int s) { Prefs.put(c, P_SECONDS, Math.max(1, Math.min(10, s))); }

    /**
     * Copies the chosen picture (scaled to the screen) or video into the launcher's own files,
     * in the background; done runs on the main thread.
     */
    public static void set(final Context c, final Uri uri, final Done done) {
        final Context app = c.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                String type = null;
                try {
                    type = app.getContentResolver().getType(uri);
                } catch (Exception ignored) {
                }
                String path = String.valueOf(uri.getLastPathSegment()).toLowerCase(java.util.Locale.ROOT);
                boolean vid = type != null ? type.startsWith("video/")
                        : path.matches(".*\\.(mp4|m4v|3gp|webm|mkv|mov)$");
                final boolean ok = vid ? copyVideo(app, uri) : setPicture(app, uri);
                if (ok) Prefs.put(app, P_ON, true);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (done != null) done.onDone(ok);
                    }
                });
            }
        }, "boot-screen").start();
    }

    private static boolean setPicture(Context c, Uri uri) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = c.getContentResolver().openInputStream(uri);
            BitmapFactory.decodeStream(in, null, o);
            in.close();
            if (o.outWidth <= 0) return false;
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= MAX) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            in = c.getContentResolver().openInputStream(uri);
            Bitmap b = BitmapFactory.decodeStream(in, null, o);
            in.close();
            if (b == null) return false;
            FileOutputStream fo = new FileOutputStream(file(c));
            b.compress(Bitmap.CompressFormat.JPEG, 92, fo);
            fo.close();
            video(c).delete();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean copyVideo(Context c, Uri uri) {
        File tmp = new File(c.getFilesDir(), "boot_screen.tmp");
        try {
            InputStream in = c.getContentResolver().openInputStream(uri);
            if (in == null) return false;
            OutputStream out = new FileOutputStream(tmp);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.close();
            in.close();
            if (tmp.length() == 0 || !tmp.renameTo(video(c))) {
                tmp.delete();
                return false;
            }
            file(c).delete();
            return true;
        } catch (Exception e) {
            tmp.delete();
            return false;
        }
    }

    public static void clear(Context c) {
        file(c).delete();
        video(c).delete();
        Prefs.put(c, P_ON, false);
    }

    /** Shows the picture or video over {@code root} on the first start of this process, if switched on. */
    public static void showOnStart(Context c, final ViewGroup root) {
        if (shown) return;
        shown = true;
        if (!on(c) || !hasPicture(c)) return;
        if (isVideo(c)) {
            showVideo(c, root);
            return;
        }
        Bitmap b = BitmapFactory.decodeFile(file(c).getAbsolutePath());
        if (b == null) return;
        final ImageView v = new ImageView(c);
        v.setBackgroundColor(0xFF000000);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setImageBitmap(b);
        v.setClickable(true); // nothing underneath reacts while it is shown
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) { fade(root, v); }
        });
        root.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        v.postDelayed(new Runnable() {
            @Override
            public void run() { fade(root, v); }
        }, seconds(c) * 1000L);
    }

    /** The video full screen on black, to its end (or until touched / if it cannot play). */
    private static void showVideo(Context c, final ViewGroup root) {
        final FrameLayout box = new FrameLayout(c);
        box.setBackgroundColor(0xFF000000);
        box.setClickable(true);
        final VideoView vv = new VideoView(c);
        box.addView(vv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        final boolean withSound = sound(c);
        // A video surface does not fade with its view: hide it, then fade the black cover.
        final Runnable end = new Runnable() {
            @Override
            public void run() {
                if (box.getTag() != null) return;
                try {
                    vv.stopPlayback();
                } catch (Exception ignored) {
                }
                vv.setVisibility(View.INVISIBLE);
                fade(root, box);
            }
        };
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) { end.run(); }
        });
        vv.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                if (!withSound) mp.setVolume(0f, 0f);
                // Safety net: gone at the latest a little after the video's own length.
                int len = mp.getDuration();
                box.postDelayed(end, (len > 0 ? Math.min(len, 120000) : 30000) + 2000L);
            }
        });
        vv.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(MediaPlayer mp) { end.run(); }
        });
        vv.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                end.run();
                return true;
            }
        });
        root.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        vv.setVideoPath(video(c).getAbsolutePath());
        vv.start();
        // Never stuck if the player does not answer at all.
        box.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!vv.isPlaying() && vv.getCurrentPosition() == 0) end.run();
            }
        }, 8000L);
    }

    private static void fade(final ViewGroup root, final View v) {
        if (v.getParent() == null || v.getTag() != null) return;
        v.setTag("fading");
        v.animate().alpha(0f).setDuration(600).withEndAction(new Runnable() {
            @Override
            public void run() { root.removeView(v); }
        }).start();
    }
}
