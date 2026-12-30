package io.github.rhythmcache.sblyrics;

import java.util.Collections;
import java.util.List;

/**
 * Result of a lyrics lookup.
 */
public final class LyricsResult {

    public enum Status {
        SYNCED,
        PLAIN,
        INSTRUMENTAL,
        NOT_FOUND,
        ERROR
    }

    public final Status status;
    public final List<LrcLine> lines;
    public final String plainLyrics;
    public final String rawJson;

    public LyricsResult(Status status, List<LrcLine> lines, String plainLyrics, String rawJson) {
        this.status = status;
        this.lines = lines == null
                ? Collections.<LrcLine>emptyList()
                : Collections.unmodifiableList(lines);
        this.plainLyrics = plainLyrics == null ? "" : plainLyrics;
        this.rawJson = rawJson;
    }

    public static LyricsResult notFound() {
        return new LyricsResult(Status.NOT_FOUND, null, "", null);
    }

    public static LyricsResult error() {
        return new LyricsResult(Status.ERROR, null, "", null);
    }

    public boolean hasSynced() {
        return status == Status.SYNCED && !lines.isEmpty();
    }
}
