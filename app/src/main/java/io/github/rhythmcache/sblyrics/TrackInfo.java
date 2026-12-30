package io.github.rhythmcache.sblyrics;

import android.media.MediaMetadata;
import android.media.session.PlaybackState;
import android.os.SystemClock;

import java.util.Objects;

/**
 * Immutable snapshot of the currently active media track and playback state.
 */
public final class TrackInfo {

    public final String title;
    public final String artist;
    public final String album;
    public final long durationMs;
    public final String packageName;
    public final int state;
    public final long position;
    public final long positionUpdateTime;
    public final float playbackSpeed;

    public TrackInfo(
            String title,
            String artist,
            String album,
            long durationMs,
            String packageName,
            int state,
            long position,
            long positionUpdateTime,
            float playbackSpeed) {
        this.title = title == null ? "" : title.trim();
        this.artist = artist == null ? "" : artist.trim();
        this.album = album == null ? "" : album.trim();
        this.durationMs = Math.max(0L, durationMs);
        this.packageName = packageName == null ? "" : packageName;
        this.state = state;
        this.position = Math.max(0L, position);
        this.positionUpdateTime = positionUpdateTime;
        this.playbackSpeed = playbackSpeed;
    }

    public static TrackInfo fromMedia(String packageName, MediaMetadata meta, PlaybackState pb) {
        String title = "";
        String artist = "";
        String album = "";
        long duration = 0L;
        if (meta != null) {
            CharSequence t = meta.getText(MediaMetadata.METADATA_KEY_TITLE);
            if (t == null) t = meta.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            CharSequence a = meta.getText(MediaMetadata.METADATA_KEY_ARTIST);
            if (a == null) a = meta.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            CharSequence al = meta.getText(MediaMetadata.METADATA_KEY_ALBUM);
            title = t == null ? "" : t.toString();
            artist = a == null ? "" : a.toString();
            album = al == null ? "" : al.toString();
            duration = meta.getLong(MediaMetadata.METADATA_KEY_DURATION);
        }

        int state = PlaybackState.STATE_NONE;
        long pos = 0L;
        long updateTime = 0L;
        float speed = 1.0f;
        if (pb != null) {
            state = pb.getState();
            pos = pb.getPosition();
            updateTime = pb.getLastPositionUpdateTime();
            speed = pb.getPlaybackSpeed();
        }

        return new TrackInfo(title, artist, album, duration, packageName, state, pos, updateTime, speed);
    }

    public boolean isPlaying() {
        return state == PlaybackState.STATE_PLAYING;
    }

    public long interpolatedPositionMs() {
        long pos = position;
        if (isPlaying() && positionUpdateTime > 0L) {
            long elapsed = SystemClock.elapsedRealtime() - positionUpdateTime;
            if (elapsed > 0L) {
                pos = position + Math.round(elapsed * playbackSpeed);
            }
        }
        if (pos < 0L) pos = 0L;
        if (durationMs > 0L && pos > durationMs) pos = durationMs;
        return pos;
    }

    public String formatArtistTitle() {
        if (!artist.isEmpty() && !title.isEmpty()) {
            return artist + " - " + title;
        }
        return !title.isEmpty() ? title : artist;
    }

    public boolean sameTrack(TrackInfo other) {
        if (other == null) return false;
        return durationMs == other.durationMs
                && Objects.equals(title, other.title)
                && Objects.equals(artist, other.artist)
                && Objects.equals(album, other.album)
                && Objects.equals(packageName, other.packageName);
    }

    public boolean sameState(TrackInfo other) {
        if (other == null) return false;
        return sameTrack(other)
                && state == other.state
                && position == other.position
                && positionUpdateTime == other.positionUpdateTime
                && Float.compare(playbackSpeed, other.playbackSpeed) == 0;
    }

    @Override
    public String toString() {
        return "TrackInfo{pkg=" + packageName
                + ", title=\"" + title + "\""
                + ", artist=\"" + artist + "\""
                + ", dur=" + durationMs
                + ", state=" + state
                + ", pos=" + position + "}";
    }
}
