package io.github.rhythmcache.sblyrics;

/**
 * Single timestamped lyric line.
 */
public final class LrcLine implements Comparable<LrcLine> {

    public final long timeMs;
    public final String text;

    public LrcLine(long timeMs, String text) {
        this.timeMs = Math.max(0L, timeMs);
        this.text = text == null ? "" : text;
    }

    @Override
    public int compareTo(LrcLine other) {
        return Long.compare(this.timeMs, other.timeMs);
    }
}
