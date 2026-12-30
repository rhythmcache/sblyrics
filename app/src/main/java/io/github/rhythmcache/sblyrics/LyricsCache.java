package io.github.rhythmcache.sblyrics;

import android.content.Context;
import android.util.LruCache;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;

import de.robv.android.xposed.XposedBridge;

/**
 * Two-level (memory LRU + disk) cache for {@link LyricsResult} keyed by track metadata.
 */
final class LyricsCache {

    private static final String LOG = "SBLyrics: ";
    private static final String CACHE_DIR_NAME = "sblyrics_cache";
    private static final int MEMORY_CACHE_SIZE = 20;
    private static final long NEGATIVE_TTL_MS = 6L * 3600L * 1000L; // 6 hours
    private static final long MAX_DISK_BYTES = 20L * 1024L * 1024L; // 20 MB

    private final LruCache<String, CacheEntry> memoryCache = new LruCache<>(MEMORY_CACHE_SIZE);

    private static final class CacheEntry {
        final LyricsResult result;
        final long timestampMs;

        CacheEntry(LyricsResult result, long timestampMs) {
            this.result = result;
            this.timestampMs = timestampMs;
        }

        boolean isExpired() {
            return result.status == LyricsResult.Status.NOT_FOUND
                    && (System.currentTimeMillis() - timestampMs) > NEGATIVE_TTL_MS;
        }
    }

    static String keyFor(TrackInfo track) {
        String[] split = LrclibProvider.splitArtistTitleIfNeeded(track.artist, track.title);
        long durSec = track.durationMs > 0 ? Math.round(track.durationMs / 1000.0) : 0L;
        String raw = (split[0].toLowerCase(Locale.ROOT) + "|"
                + split[1].toLowerCase(Locale.ROOT) + "|"
                + durSec);
        return sha256(raw);
    }

    LyricsResult get(Context context, String key) {
        if (key == null) return null;

        synchronized (memoryCache) {
            CacheEntry mem = memoryCache.get(key);
            if (mem != null) {
                if (mem.isExpired()) {
                    memoryCache.remove(key);
                } else {
                    return mem.result;
                }
            }
        }

        File file = cacheFile(context, key);
        if (file == null || !file.isFile()) return null;

        try {
            String json = readFileUtf8(file);
            if (json == null) return null;
            JSONObject wrapper = new JSONObject(json);
            long ts = wrapper.optLong("ts", 0L);
            boolean notFound = wrapper.optBoolean("notFound", false);
            if (notFound) {
                if ((System.currentTimeMillis() - ts) > NEGATIVE_TTL_MS) {
                    //noinspection ResultOfMethodCallIgnored
                    file.delete();
                    return null;
                }
                LyricsResult nf = LyricsResult.notFound();
                putMemory(key, nf, ts);
                return nf;
            }
            String payload = wrapper.optString("payload", "");
            if (payload.isEmpty()) return null;
            // Touch lastModified so disk eviction behaves as LRU rather than FIFO.
            //noinspection ResultOfMethodCallIgnored
            file.setLastModified(System.currentTimeMillis());
            LyricsResult res = LrclibProvider.parseTrackObject(new JSONObject(payload), payload);
            putMemory(key, res, ts);
            return res;
        } catch (Throwable t) {
            log("cache read failed: " + t);
            return null;
        }
    }

    void put(Context context, String key, LyricsResult result) {
        if (key == null || result == null) return;
        if (result.status == LyricsResult.Status.ERROR) return;

        long now = System.currentTimeMillis();
        putMemory(key, result, now);

        File file = cacheFile(context, key);
        if (file == null) return;

        try {
            JSONObject wrapper = new JSONObject();
            wrapper.put("ts", now);
            if (result.status == LyricsResult.Status.NOT_FOUND) {
                wrapper.put("notFound", true);
            } else {
                wrapper.put("notFound", false);
                wrapper.put("payload", result.rawJson == null ? "" : result.rawJson);
            }
            writeFileUtf8(file, wrapper.toString());
            trimDiskCache(file.getParentFile());
        } catch (Throwable t) {
            log("cache write failed: " + t);
        }
    }

    void clear(Context context) {
        synchronized (memoryCache) {
            memoryCache.evictAll();
        }
        File dir = cacheDir(context, false);
        if (dir != null && dir.isDirectory()) {
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        }
        log("lyrics cache cleared");
    }

    private void putMemory(String key, LyricsResult result, long ts) {
        synchronized (memoryCache) {
            memoryCache.put(key, new CacheEntry(result, ts));
        }
    }

    private static File cacheDir(Context context, boolean create) {
        if (context == null) return null;
        File base = context.getCacheDir();
        if (base == null) return null;
        File dir = new File(base, CACHE_DIR_NAME);
        if (create && !dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    private static File cacheFile(Context context, String key) {
        File dir = cacheDir(context, true);
        if (dir == null) return null;
        return new File(dir, key + ".json");
    }

    private static void trimDiskCache(File dir) {
        if (dir == null || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) return;

        long total = 0L;
        for (File f : files) {
            total += f.length();
        }
        if (total <= MAX_DISK_BYTES) return;

        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(a.lastModified(), b.lastModified());
            }
        });

        for (File f : files) {
            if (total <= MAX_DISK_BYTES) break;
            long len = f.length();
            if (f.delete()) {
                total -= len;
            }
        }
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Throwable t) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private static String readFileUtf8(File file) {
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void writeFileUtf8(File file, String content) {
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable t) {
            log("cache writeFile failed: " + t);
        }
    }

    private static void log(String msg) {
        XposedBridge.log(LOG + msg);
    }
}
