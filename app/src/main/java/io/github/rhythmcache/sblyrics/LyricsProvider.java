package io.github.rhythmcache.sblyrics;

/**
 * Abstraction for a lyrics data source.
 */
public interface LyricsProvider {
    LyricsResult fetch(TrackInfo track, int timeoutMs);
}
