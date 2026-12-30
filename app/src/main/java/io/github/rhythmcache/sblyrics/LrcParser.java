package io.github.rhythmcache.sblyrics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses LRC formatted synced lyrics into sorted {@link LrcLine} entries.
 */
public final class LrcParser {

    private static final Pattern TIMESTAMP_PATTERN =
            Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern OFFSET_PATTERN =
            Pattern.compile("\\[offset:\\s*([+-]?\\d+)\\s*\\]", Pattern.CASE_INSENSITIVE);
    private static final Pattern ENHANCED_WORD_TAG =
            Pattern.compile("<\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?>");

    private LrcParser() {
    }

    public static List<LrcLine> parse(String lrc) {
        if (lrc == null || lrc.trim().isEmpty()) {
            return Collections.emptyList();
        }

        long offsetMs = 0L;
        Matcher offsetMatcher = OFFSET_PATTERN.matcher(lrc);
        if (offsetMatcher.find()) {
            try {
                offsetMs = Long.parseLong(offsetMatcher.group(1));
            } catch (NumberFormatException ignored) {
            }
        }

        List<LrcLine> result = new ArrayList<>();
        String[] rawLines = lrc.split("\\r?\\n");
        for (String rawLine : rawLines) {
            if (rawLine == null || rawLine.trim().isEmpty()) continue;

            Matcher m = TIMESTAMP_PATTERN.matcher(rawLine);
            List<Long> times = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                long min = parseLongSafe(m.group(1));
                long sec = parseLongSafe(m.group(2));
                String fracStr = m.group(3);
                long ms = parseFractionMs(fracStr);
                long totalMs = (min * 60_000L) + (sec * 1_000L) + ms - offsetMs;
                times.add(Math.max(0L, totalMs));
                lastEnd = m.end();
            }

            if (times.isEmpty()) {
                // Metadata tag ([ti:...], [ar:...], etc.) or plain text without timestamp.
                continue;
            }

            String text = rawLine.substring(lastEnd);
            text = ENHANCED_WORD_TAG.matcher(text).replaceAll("");
            text = text.trim();

            for (Long t : times) {
                result.add(new LrcLine(t, text));
            }
        }

        Collections.sort(result);
        return result;
    }

    private static long parseFractionMs(String frac) {
        if (frac == null || frac.isEmpty()) return 0L;
        long val = parseLongSafe(frac);
        if (frac.length() == 1) return val * 100L;
        if (frac.length() == 2) return val * 10L;
        return val;
    }

    private static long parseLongSafe(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
