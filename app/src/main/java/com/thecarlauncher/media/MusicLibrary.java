package com.thecarlauncher.media;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Size;

import java.io.InputStream;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads local music (internal storage, SD card, USB) from MediaStore. */
public final class MusicLibrary {
    public static final String CTX_ALL = "all";

    /** An album, artist or folder grouping in the browser. */
    public static final class Group {
        public final String key, title;
        public String subtitle;
        public long artAlbumId;
        public int count;

        Group(String key, String title) {
            this.key = key;
            this.title = title;
        }
    }

    private static volatile List<Track> sCache;
    /** Raised by invalidate(): a scan that started before it does not keep its (old) result. */
    private static volatile int generation;

    private MusicLibrary() {}

    public static String permission() {
        return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    public static boolean hasPermission(Context c) {
        return c.checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED
                || (com.thecarlauncher.util.Storage.needsAllFiles() && com.thecarlauncher.util.Storage.hasAllFiles());
    }

    /**
     * Not synchronized: it is called on the main thread (USB stick mounted, permission granted)
     * and must never wait for a scan of a slow USB stick, or Android reports the launcher as
     * not responding (seen on TopWay units at first start).
     */
    public static void invalidate() {
        generation++;
        sCache = null;
    }

    /** All tracks sorted by title. Blocking: call off the main thread. */
    public static synchronized List<Track> all(Context c) {
        List<Track> cached = sCache;
        if (cached != null) return cached;
        List<Track> out = new ArrayList<>();
        if (!hasPermission(c)) return out;
        com.thecarlauncher.mib.LoadingBanner.start("library", com.thecarlauncher.mib.Mib.t(c,
                "Čitanje muzike sa USB-a i memorije…", "Reading music from USB and storage…"));
        try {
            int g = generation;
            List<Track> r = scanAll(c, out);
            if (g == generation) sCache = r;
            return r;
        } finally {
            com.thecarlauncher.mib.LoadingBanner.stop("library");
        }
    }

    private static List<Track> scanAll(Context c, List<Track> out) {
        String[] proj = {
                MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.ARTIST_ID,
                MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA
        };
        indexed.clear();
        paths.clear();
        java.util.List<String> chosen = musicFolders(c);
        if (!chosen.isEmpty()) {
            // Only the folders chosen in Setup, read as plain folders.
            int[] count = {0};
            for (String f : chosen) walk(c, new java.io.File(f), 0, out, count);
            return sortAndKeep(out);
        }
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj,
                    MediaStore.Audio.Media.IS_MUSIC + "!=0", null, null);
            if (cur != null) {
                while (cur.moveToNext()) {
                    String data = cur.getString(7);
                    String folder = "";
                    if (data != null) {
                        int slash = data.lastIndexOf('/');
                        folder = slash > 0 ? data.substring(0, slash) : data;
                    }
                    if (data != null) indexed.add(data);
                    out.add(new Track(cur.getLong(0), clean(cur.getString(1), "Unknown title"),
                            clean(cur.getString(2), "Unknown artist"), clean(cur.getString(3), "Unknown album"),
                            cur.getLong(4), cur.getLong(5), cur.getLong(6), folder));
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        if (videos(c)) scanVideoIndex(c, out);
        scanRemovable(c, out);
        return sortAndKeep(out);
    }

    /** Music videos Android's media index knows (internal storage, SD). */
    private static void scanVideoIndex(Context c, List<Track> out) {
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, new String[]{
                    MediaStore.Video.Media._ID, MediaStore.Video.Media.TITLE, MediaStore.Video.Media.ARTIST,
                    MediaStore.Video.Media.DURATION, MediaStore.Video.Media.DATA}, null, null, null);
            while (cur != null && cur.moveToNext()) {
                String data = cur.getString(4);
                if (data == null || indexed.contains(data)) continue;
                indexed.add(data);
                java.io.File f = new java.io.File(data);
                String folder = f.getParent() == null ? "" : f.getParent();
                String[] at = artistTitle(f.getName());
                String artist = cur.getString(2) != null && !"<unknown>".equals(cur.getString(2)) ? cur.getString(2) : at[0];
                long id = -1 - (data.hashCode() & 0x7fffffffL);
                paths.put(id, data);
                out.add(new Track(id, at[1], artist, f.getParentFile() != null ? f.getParentFile().getName() : "",
                        -1 - (folder.hashCode() & 0x7fffffffL), -1 - (artist.toLowerCase().hashCode() & 0x7fffffffL),
                        cur.getLong(3), folder, data));
            }
        } catch (Exception ignored) {
        } finally {
            if (cur != null) cur.close();
        }
    }

    /** "Artist - Title.mp4" → {artist, title}. */
    private static String[] artistTitle(String name) {
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        int dash = base.indexOf(" - ");
        if (dash > 0) return new String[]{base.substring(0, dash).trim(), base.substring(dash + 3).trim()};
        return new String[]{"Unknown artist", base};
    }

    private static List<Track> sortAndKeep(List<Track> out) {
        final Collator col = Collator.getInstance();
        Collections.sort(out, new Comparator<Track>() {
            @Override
            public int compare(Track a, Track b) {
                return col.compare(a.title, b.title);
            }
        });
        return out;
    }

    // ---- USB sticks / SD cards read as folders --------------------------------------------

    // Read by the cover loaders on other threads while a scan fills them: concurrent maps.
    private static final java.util.Set<String> indexed =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
    private static final Map<Long, String> paths = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.regex.Pattern AUDIO =
            java.util.regex.Pattern.compile("(?i).+\\.(mp3|m4a|aac|flac|ogg|oga|opus|wav|wma|amr|3gp|mka)$");
    private static final java.util.regex.Pattern VIDEO =
            java.util.regex.Pattern.compile("(?i).+\\.(mp4|m4v|mkv|avi|mov|webm|mpg|mpeg|ts|flv|wmv)$");

    /** Music folders chosen in Setup (one per line); empty = find music automatically. */
    public static final String P_FOLDERS = "music_folders", P_VIDEOS = "music_videos";

    public static boolean isVideo(String path) { return VIDEO.matcher(path).matches(); }

    public static java.util.List<String> musicFolders(Context c) {
        java.util.List<String> out = new ArrayList<>();
        for (String s : com.thecarlauncher.util.Prefs.str(c, P_FOLDERS, "").split("\n")) if (!s.trim().isEmpty()) out.add(s.trim());
        return out;
    }

    public static void setFolders(Context c, java.util.List<String> f) {
        StringBuilder b = new StringBuilder();
        for (String s : f) b.append(s).append('\n');
        com.thecarlauncher.util.Prefs.put(c, P_FOLDERS, b.toString());
        invalidate();
    }

    private static boolean videos(Context c) { return com.thecarlauncher.util.Prefs.bool(c, P_VIDEOS, true); }

    private static boolean wanted(Context c, String name) {
        return AUDIO.matcher(name).matches() || (videos(c) && VIDEO.matcher(name).matches());
    }
    private static final int MAX_FILES = 20000, MAX_DEPTH = 12;

    /**
     * Adds songs from USB sticks / SD cards that Android's media index does not know about.
     * Needs "All files access" on Android 11+. Title / artist come from the file name
     * ("Artist - Title.mp3"), the album is the folder.
     */
    private static void scanRemovable(Context c, List<Track> out) {
        if (com.thecarlauncher.util.Storage.needsAllFiles() && !com.thecarlauncher.util.Storage.hasAllFiles()) return;
        int[] count = {0};
        for (java.io.File root : com.thecarlauncher.util.Storage.removableRoots(c)) {
            walk(c, root, 0, out, count);
        }
    }

    private static void walk(Context c, java.io.File dir, int depth, List<Track> out, int[] count) {
        if (depth > MAX_DEPTH || count[0] >= MAX_FILES) return;
        java.io.File[] files = dir.listFiles();
        if (files == null) return;
        for (java.io.File f : files) {
            String name = f.getName();
            if (name.startsWith(".") || name.equals("LOST.DIR") || name.equals("Android")) continue;
            if (f.isDirectory()) {
                walk(c, f, depth + 1, out, count);
            } else if (wanted(c, name) && !indexed.contains(f.getPath())) {
                String folder = dir.getPath();
                String base = name.substring(0, name.lastIndexOf('.'));
                String artist = "Unknown artist", title = base;
                int dash = base.indexOf(" - ");
                if (dash > 0) {
                    artist = base.substring(0, dash).trim();
                    title = base.substring(dash + 3).trim();
                }
                long id = -1 - (f.getPath().hashCode() & 0x7fffffffL);
                long albumId = -1 - (folder.hashCode() & 0x7fffffffL);
                long artistId = -1 - (artist.toLowerCase().hashCode() & 0x7fffffffL);
                paths.put(id, f.getPath());
                out.add(new Track(id, title, artist, dir.getName(), albumId, artistId, 0, folder, f.getPath()));
                count[0]++;
            }
        }
    }

    /** Cover for a song read from a folder: embedded picture, else cover.jpg / folder.jpg. */
    private static Bitmap fileArt(String path, int size) {
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(path);
            byte[] pic = r.getEmbeddedPicture();
            if (pic != null) return decodeSampled(pic, size);
            if (isVideo(path)) {
                // Music video: a frame from a few seconds in stands for the cover.
                // Scaled: a full 4K frame is ~33 MB and runs the launcher out of memory.
                Bitmap f = Build.VERSION.SDK_INT >= 27
                        ? r.getScaledFrameAtTime(8_000_000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size, size)
                        : r.getFrameAtTime(8_000_000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (f != null && Math.max(f.getWidth(), f.getHeight()) > size * 2) {
                    float k = (float) size / Math.max(f.getWidth(), f.getHeight());
                    Bitmap s = Bitmap.createScaledBitmap(f, Math.max(1, (int) (f.getWidth() * k)), Math.max(1, (int) (f.getHeight() * k)), true);
                    if (s != f) f.recycle();
                    f = s;
                }
                if (f != null) return f;
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                r.release();
            } catch (Throwable ignored) {
            }
        }
        java.io.File dir = new java.io.File(path).getParentFile();
        if (dir != null) {
            for (String n : new String[]{"cover.jpg", "folder.jpg", "Cover.jpg", "Folder.jpg", "front.jpg", "cover.png"}) {
                java.io.File f = new java.io.File(dir, n);
                if (f.isFile()) {
                    try {
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inJustDecodeBounds = true;
                        BitmapFactory.decodeFile(f.getPath(), o);
                        int sample = 1;
                        while (o.outWidth / (sample * 2) >= size) sample *= 2;
                        o = new BitmapFactory.Options();
                        o.inSampleSize = sample;
                        return BitmapFactory.decodeFile(f.getPath(), o);
                    } catch (Throwable e) {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    private static Bitmap decodeSampled(byte[] data, int size) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= size) sample *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(data, 0, data.length, o);
    }

    private static String clean(String s, String def) {
        if (s == null || s.length() == 0 || "<unknown>".equals(s)) return def;
        return s;
    }

    public static List<Group> albums(Context c) {
        Map<String, Group> map = new LinkedHashMap<>();
        for (Track t : all(c)) {
            String k = "album:" + t.albumId;
            Group g = map.get(k);
            if (g == null) {
                g = new Group(k, t.album);
                g.subtitle = t.artist;
                g.artAlbumId = t.albumId;
                map.put(k, g);
            }
            g.count++;
        }
        return sorted(map);
    }

    public static List<Group> artists(Context c) {
        Map<String, Group> map = new LinkedHashMap<>();
        for (Track t : all(c)) {
            String k = "artist:" + t.artistId;
            Group g = map.get(k);
            if (g == null) {
                g = new Group(k, t.artist);
                g.artAlbumId = t.albumId;
                map.put(k, g);
            }
            g.count++;
        }
        List<Group> out = sorted(map);
        for (Group g : out) g.subtitle = g.count + (g.count == 1 ? " song" : " songs");
        return out;
    }

    public static List<Group> folders(Context c) {
        Map<String, Group> map = new LinkedHashMap<>();
        for (Track t : all(c)) {
            String k = "folder:" + t.folder;
            Group g = map.get(k);
            if (g == null) {
                int slash = t.folder.lastIndexOf('/');
                g = new Group(k, slash >= 0 ? t.folder.substring(slash + 1) : t.folder);
                g.subtitle = t.folder;
                g.artAlbumId = t.albumId;
                map.put(k, g);
            }
            g.count++;
        }
        return sorted(map);
    }

    private static List<Group> sorted(Map<String, Group> map) {
        List<Group> out = new ArrayList<>(map.values());
        final Collator col = Collator.getInstance();
        Collections.sort(out, new Comparator<Group>() {
            @Override
            public int compare(Group a, Group b) {
                return col.compare(a.title, b.title);
            }
        });
        return out;
    }

    /** Resolves a queue context ("all", "album:12", "artist:4", "folder:/x") to tracks. */
    public static List<Track> resolve(Context c, String ctx) {
        List<Track> all = all(c);
        if (ctx == null || CTX_ALL.equals(ctx)) return all;
        List<Track> out = new ArrayList<>();
        for (Track t : all) {
            if (ctx.equals("album:" + t.albumId) || ctx.equals("artist:" + t.artistId)
                    || ctx.equals("folder:" + t.folder)) {
                out.add(t);
            }
        }
        if (ctx.startsWith("album:")) {
            // Album order is better than alphabetical for an album.
            Collections.sort(out, new Comparator<Track>() {
                @Override
                public int compare(Track a, Track b) {
                    return Long.compare(a.id, b.id);
                }
            });
        }
        return out;
    }

    /** Loads cover art for an album, or null. Blocking. */
    public static Bitmap loadArt(Context c, long albumId, long trackId, int size) {
        // Songs read from a folder have negative ids.
        if (trackId < 0 || (trackId == 0 && albumId < 0)) {
            String path = trackId < 0 ? paths.get(trackId) : null;
            if (path == null && albumId < 0) {
                List<Track> cache = sCache;
                if (cache != null) for (Track t : cache) if (t.albumId == albumId && t.path != null) { path = t.path; break; }
            }
            return path == null ? null : fileArt(path, size);
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                Uri u = trackId > 0
                        ? ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, trackId)
                        : ContentUris.withAppendedId(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, albumId);
                return c.getContentResolver().loadThumbnail(u, new Size(size, size), null);
            }
            Uri art = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = c.getContentResolver().openInputStream(art);
            if (in == null) return null;
            BitmapFactory.decodeStream(in, null, o);
            in.close();
            int sample = 1;
            while (o.outWidth / (sample * 2) >= size) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            in = c.getContentResolver().openInputStream(art);
            if (in == null) return null;
            Bitmap b = BitmapFactory.decodeStream(in, null, o);
            in.close();
            return b;
        } catch (Exception e) {
            return null;
        }
    }
}
