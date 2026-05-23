package com.saji.telegrammusictracker;

import android.app.Notification;
import android.media.MediaMetadata;
import android.media.session.MediaController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.Locale;

public class TrackInfo {
    public final String packageName;
    public final String title;
    public final String artist;
    public final String album;
    public final long durationMs;
    public final String stableKey;

    public TrackInfo(String packageName, String title, String artist, String album, long durationMs) {
        this.packageName = packageName;
        this.title = emptyToNull(title);
        this.artist = emptyToNull(artist);
        this.album = emptyToNull(album);
        this.durationMs = durationMs > 0 ? durationMs : -1;
        this.stableKey = makeStableKey(packageName, this.title, this.artist, this.album, this.durationMs);
    }

    public static TrackInfo fromController(MediaController controller) {
        MediaMetadata metadata = controller.getMetadata();

        String title = null;
        String artist = null;
        String album = null;
        long duration = -1;

        if (metadata != null) {
            title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
            artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
            album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM);
            duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
        }

        return new TrackInfo(controller.getPackageName(), title, artist, album, duration);
    }

    public static TrackInfo fromNotification(String packageName, Notification notification) {
        String title = null;
        String artist = null;
        String album = null;

        if (notification != null && notification.extras != null) {
            CharSequence rawTitle = notification.extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence rawText = notification.extras.getCharSequence(Notification.EXTRA_TEXT);
            CharSequence rawSubText = notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT);

            title = rawTitle == null ? null : rawTitle.toString();
            artist = rawText == null ? null : rawText.toString();
            album = rawSubText == null ? null : rawSubText.toString();
        }

        return new TrackInfo(packageName, title, artist, album, -1);
    }

    public boolean hasUsefulMetadata() {
        return title != null || artist != null || album != null || durationMs > 0;
    }

    public static String makeStableKey(
            String packageName,
            String title,
            String artist,
            String album,
            long durationMs
    ) {
        String joined =
                normalizeForKey(packageName) + "\u001F" +
                normalizeForKey(title) + "\u001F" +
                normalizeForKey(artist) + "\u001F" +
                normalizeForKey(album) + "\u001F" +
                durationMs;

        return sha256(joined);
    }

    private static String normalizeForKey(String value) {
        if (value == null) {
            return "<NULL>";
        }

        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC);
        normalized = normalized.trim().replaceAll("\\s+", " ");
        normalized = normalized.toLowerCase(Locale.ROOT);

        if (normalized.length() == 0) {
            return "<EMPTY>";
        }

        return normalized;
    }

    private static String emptyToNull(String value) {
        if (value == null) {
            return null;
        }

        String trimmed = value.trim();
        return trimmed.length() == 0 ? null : trimmed;
    }

    private static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));

            StringBuilder out = new StringBuilder();
            for (byte b : bytes) {
                out.append(String.format("%02x", b));
            }
            return out.toString();
        } catch (Exception e) {
            return String.valueOf(text.hashCode());
        }
    }
}
