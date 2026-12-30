package io.github.rhythmcache.sblyrics;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.robv.android.xposed.XposedBridge;

/**
 * {@link LyricsProvider} backed by lrclib.net.
 */
public final class LrclibProvider implements LyricsProvider {

    private static final String LOG = "SBLyrics: ";
    private static final String BASE_URL = "https://lrclib.net/api";
    private static final String USER_AGENT =
            "SBLyrics/1.2 (https://github.com/rhythmcache/sblyrics)";
    private static final int CONNECT_TIMEOUT_MS = 5000;

    private static final Pattern BRACKET_NOISE = Pattern.compile(
            "(?i)\\s*[(\\[]"
                    + "(?:official\\s*(?:audio|video|music\\s*video|lyric\\s*video|visualizer)?|"
                    + "lyrics?|lyric\\s*video|audio|hd|4k|hq|mv|remastered(?:\\s*\\d+)?|explicit)"
                    + "[)\\]]");
    private static final Pattern FEAT_PATTERN = Pattern.compile(
            "(?i)\\s*(?:[(\\[]\\s*(?:feat\\.?|ft\\.?|featuring)\\s+[^)\\]]*[)\\]]|"
                    + "(?:feat\\.?|ft\\.?|featuring)\\s+.*$)");
    private static final Pattern TOPIC_SUFFIX = Pattern.compile("(?i)\\s*-\\s*Topic$");
    private static final Pattern VEVO_SUFFIX = Pattern.compile("(?i)VEVO$");

    @Override
    public LyricsResult fetch(TrackInfo track, int timeoutMs) {
        if (track == null || (track.title.isEmpty() && track.artist.isEmpty())) {
            return LyricsResult.notFound();
        }

        String[] split = splitArtistTitleIfNeeded(track.artist, track.title);
        String exactArtist = split[0];
        String exactTitle = split[1];
        long durationSec = track.durationMs > 0 ? Math.round(track.durationMs / 1000.0) : 0L;

        // 1. Exact /api/get
        try {
            StringBuilder url = new StringBuilder(BASE_URL).append("/get?");
            url.append("track_name=").append(encode(exactTitle));
            url.append("&artist_name=").append(encode(exactArtist));
            if (!track.album.isEmpty()) {
                url.append("&album_name=").append(encode(track.album));
            }
            if (durationSec > 0) {
                url.append("&duration=").append(durationSec);
            }
            HttpResult res = httpGet(url.toString(), timeoutMs);
            if (res.code == 200 && res.body != null) {
                return parseTrackObject(new JSONObject(res.body), res.body);
            }
            if (res.code != 404 && res.code != 400) {
                // Network or server error (non-404)
                if (res.code < 0 || res.code >= 500) {
                    return LyricsResult.error();
                }
            }
        } catch (Throwable t) {
            log("lrclib /api/get failed: " + t);
            return LyricsResult.error();
        }

        // 2. Fallback /api/search with cleaned title/artist
        String cleanTitle = cleanTitle(exactTitle);
        String cleanArtist = cleanArtist(exactArtist);
        if (cleanTitle.isEmpty()) {
            return LyricsResult.notFound();
        }

        try {
            StringBuilder url = new StringBuilder(BASE_URL).append("/search?");
            url.append("track_name=").append(encode(cleanTitle));
            if (!cleanArtist.isEmpty()) {
                url.append("&artist_name=").append(encode(cleanArtist));
            }
            HttpResult res = httpGet(url.toString(), timeoutMs);
            if (res.code == 200 && res.body != null) {
                JSONArray arr = new JSONArray(res.body);
                JSONObject best = pickBestMatch(arr, cleanTitle, cleanArtist, durationSec);
                if (best != null) {
                    return parseTrackObject(best, best.toString());
                }
                return LyricsResult.notFound();
            }
            if (res.code == 404) {
                return LyricsResult.notFound();
            }
            return LyricsResult.error();
        } catch (Throwable t) {
            log("lrclib /api/search failed: " + t);
            return LyricsResult.error();
        }
    }

    public static LyricsResult parseTrackObject(JSONObject obj, String rawJson) {
        if (obj == null) return LyricsResult.notFound();

        String synced = optNonEmpty(obj, "syncedLyrics");
        String plain = optNonEmpty(obj, "plainLyrics");
        boolean instrumental = obj.optBoolean("instrumental", false);

        if (synced != null) {
            List<LrcLine> lines = LrcParser.parse(synced);
            if (!lines.isEmpty()) {
                return new LyricsResult(LyricsResult.Status.SYNCED, lines, plain, rawJson);
            }
        }
        if (instrumental) {
            return new LyricsResult(LyricsResult.Status.INSTRUMENTAL, null, "", rawJson);
        }
        if (plain != null) {
            return new LyricsResult(LyricsResult.Status.PLAIN, null, plain, rawJson);
        }
        return LyricsResult.notFound();
    }

    private static JSONObject pickBestMatch(
            JSONArray arr, String targetTitle, String targetArtist, long targetDurSec) {
        if (arr == null || arr.length() == 0) return null;

        JSONObject best = null;
        double bestScore = -1.0;

        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;

            double itemDur = item.optDouble("duration", 0.0);
            if (targetDurSec > 0 && itemDur > 0 && Math.abs(itemDur - targetDurSec) > 3.0) {
                continue;
            }

            String itemTitle = cleanTitle(item.optString("trackName", item.optString("name", "")));
            String itemArtist = cleanArtist(item.optString("artistName", ""));

            double titleSim = similarity(targetTitle, itemTitle);
            double artistSim = targetArtist.isEmpty() ? 1.0 : similarity(targetArtist, itemArtist);
            double syncedBonus = optNonEmpty(item, "syncedLyrics") != null ? 0.15 : 0.0;
            double durBonus = (targetDurSec > 0 && itemDur > 0)
                    ? Math.max(0.0, 1.0 - Math.abs(itemDur - targetDurSec) / 3.0) * 0.2
                    : 0.0;

            double score = (titleSim * 0.55) + (artistSim * 0.35) + syncedBonus + durBonus;
            if (score > bestScore) {
                bestScore = score;
                best = item;
            }
        }
        return best;
    }

    static String[] splitArtistTitleIfNeeded(String artist, String title) {
        String a = artist == null ? "" : artist.trim();
        String t = title == null ? "" : title.trim();
        if (a.isEmpty() && !t.isEmpty()) {
            String[] seps = {" - ", " \u2013 ", " \u2014 "};
            for (String sep : seps) {
                int idx = t.indexOf(sep);
                if (idx > 0 && idx + sep.length() < t.length()) {
                    a = t.substring(0, idx).trim();
                    t = t.substring(idx + sep.length()).trim();
                    break;
                }
            }
        }
        return new String[]{a, t};
    }

    static String cleanTitle(String title) {
        if (title == null) return "";
        String s = BRACKET_NOISE.matcher(title).replaceAll("");
        s = FEAT_PATTERN.matcher(s).replaceAll("");
        return s.replaceAll("\\s+", " ").trim();
    }

    static String cleanArtist(String artist) {
        if (artist == null) return "";
        String s = TOPIC_SUFFIX.matcher(artist).replaceAll("");
        s = VEVO_SUFFIX.matcher(s).replaceAll("");
        s = FEAT_PATTERN.matcher(s).replaceAll("");
        return s.replaceAll("\\s+", " ").trim();
    }

    private static double similarity(String a, String b) {
        String na = normalizeForCmp(a);
        String nb = normalizeForCmp(b);
        if (na.isEmpty() && nb.isEmpty()) return 1.0;
        if (na.isEmpty() || nb.isEmpty()) return 0.0;
        if (na.equals(nb)) return 1.0;
        int dist = levenshtein(na, nb);
        int maxLen = Math.max(na.length(), nb.length());
        return Math.max(0.0, 1.0 - ((double) dist / maxLen));
    }

    private static String normalizeForCmp(String s) {
        return s.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}\\s]", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] curr = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            curr[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[b.length()];
    }

    private static String optNonEmpty(JSONObject obj, String key) {
        if (!obj.has(key) || obj.isNull(key)) return null;
        String v = obj.optString(key, "");
        return v.trim().isEmpty() ? null : v;
    }

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    private static final class HttpResult {
        final int code;
        final String body;

        HttpResult(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    private static HttpResult httpGet(String urlStr, int readTimeoutMs) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(Math.max(1000, readTimeoutMs));
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", "application/json");

            int code = conn.getResponseCode();
            if (code == 200) {
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    StringBuilder sb = new StringBuilder();
                    char[] buf = new char[4096];
                    int n;
                    while ((n = reader.read(buf)) != -1) {
                        sb.append(buf, 0, n);
                    }
                    return new HttpResult(code, sb.toString());
                }
            }
            return new HttpResult(code, null);
        } catch (Throwable t) {
            log("httpGet failed (" + urlStr + "): " + t);
            return new HttpResult(-1, null);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static void log(String msg) {
        XposedBridge.log(LOG + msg);
    }
}
