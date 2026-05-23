package com.saji.telegrammusictracker;

import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.util.Log;

public class PlaybackTracker {
    private static final String TAG = "TgMusicTracker";

    private static final long MIN_SESSION_TO_STORE_MS = 2_000;
    private static final long MIN_PLAY_TO_COUNT_MS = 30_000;
    private static final double COMPLETED_RATIO = 0.80;

    private static final long RESET_OLD_POSITION_MIN_MS = 30_000;
    private static final long RESET_NEW_POSITION_MAX_MS = 5_000;
    private static final long RESET_DROP_MIN_MS = 15_000;

    private final MusicDb db;

    private TrackInfo currentTrack;
    private long currentTrackId = -1;

    private boolean isPlaying = false;
    private long sessionStartedAtMs = -1;
    private long segmentStartedAtMs = -1;
    private long accumulatedActiveMs = 0;

    private long startPositionMs = -1;
    private long lastPositionMs = -1;
    private long maxPositionMs = -1;

    public PlaybackTracker(MusicDb db) {
        this.db = db;
    }

    public synchronized boolean isPlaying() {
        return isPlaying;
    }

    public synchronized void updateFromController(MediaController controller, String source) {
        TrackInfo info = TrackInfo.fromController(controller);
        PlaybackState state = controller.getPlaybackState();

        boolean newIsPlaying = state != null && state.getState() == PlaybackState.STATE_PLAYING;
        String stateName = stateName(state == null ? null : state.getState());
        long positionMs = extractPositionMs(state, info.durationMs);

        Log.i(TAG,
                "update source=" + source +
                " state=" + stateName +
                " positionMs=" + positionMs +
                " title=" + info.title +
                " artist=" + info.artist +
                " album=" + info.album +
                " durationMs=" + info.durationMs
        );

        updateTrackIfNeeded(info, positionMs, newIsPlaying, source);
        updatePlaybackState(newIsPlaying, positionMs, stateName);

        db.updateCurrentState(currentTrack, stateName, positionMs);
    }

    public synchronized void updateFromNotification(TrackInfo info, String source) {
        if (info == null || !info.hasUsefulMetadata()) {
            return;
        }

        Log.i(TAG,
                "updateFromNotification source=" + source +
                " title=" + info.title +
                " artist=" + info.artist +
                " album=" + info.album
        );

        updateTrackIfNeeded(info, -1, isPlaying, source);
        db.updateCurrentState(currentTrack, isPlaying ? "PLAYING" : "UNKNOWN", lastPositionMs);
    }

    public synchronized void finalizeCurrent(String reason) {
        finalizeCurrentLocked(reason);
        db.updateCurrentState(currentTrack, "FINALIZED_" + reason, lastPositionMs);
    }

    private void updateTrackIfNeeded(
            TrackInfo info,
            long positionMs,
            boolean newIsPlaying,
            String source
    ) {
        if (info == null || !info.hasUsefulMetadata()) {
            return;
        }

        if (currentTrack == null) {
            setCurrentTrack(info, positionMs, newIsPlaying, "first_track");
            return;
        }

        boolean sameTrack = currentTrack.stableKey.equals(info.stableKey);

        if (!sameTrack) {
            finalizeCurrentLocked("track_changed_" + source);
            setCurrentTrack(info, positionMs, newIsPlaying, "new_track");
            return;
        }

        currentTrack = info;
        currentTrackId = db.upsertTrack(info);

        if (positionMs >= 0) {
            boolean positionReset =
                    lastPositionMs > RESET_OLD_POSITION_MIN_MS &&
                    positionMs < RESET_NEW_POSITION_MAX_MS &&
                    lastPositionMs - positionMs > RESET_DROP_MIN_MS;

            if (positionReset) {
                finalizeCurrentLocked("position_reset_loop_or_seek");
                setCurrentTrack(info, positionMs, newIsPlaying, "same_track_reset");
            }
        }
    }

    private void setCurrentTrack(
            TrackInfo info,
            long positionMs,
            boolean newIsPlaying,
            String reason
    ) {
        currentTrack = info;
        currentTrackId = db.upsertTrack(info);

        sessionStartedAtMs = System.currentTimeMillis();
        accumulatedActiveMs = 0;

        startPositionMs = positionMs;
        lastPositionMs = positionMs;
        maxPositionMs = positionMs;

        isPlaying = false;
        segmentStartedAtMs = -1;

        if (newIsPlaying) {
            startPlayingSegment();
        }

        Log.i(TAG,
                "setCurrentTrack reason=" + reason +
                " title=" + info.title +
                " artist=" + info.artist +
                " positionMs=" + positionMs
        );
    }

    private void updatePlaybackState(boolean newIsPlaying, long positionMs, String stateName) {
        if (currentTrack == null) {
            isPlaying = newIsPlaying;
            return;
        }

        updatePositions(positionMs);

        if (newIsPlaying && !isPlaying) {
            startPlayingSegment();
        } else if (!newIsPlaying && isPlaying) {
            closePlayingSegment();
        }

        isPlaying = newIsPlaying;

        if ("STOPPED".equals(stateName) || "NONE".equals(stateName)) {
            finalizeCurrentLocked("state_" + stateName);
        }
    }

    private void startPlayingSegment() {
        segmentStartedAtMs = System.currentTimeMillis();
        isPlaying = true;
    }

    private void closePlayingSegment() {
        if (segmentStartedAtMs > 0) {
            long now = System.currentTimeMillis();
            long delta = now - segmentStartedAtMs;
            if (delta > 0 && delta < 24L * 60L * 60L * 1000L) {
                accumulatedActiveMs += delta;
            }
        }
        segmentStartedAtMs = -1;
        isPlaying = false;
    }

    private void updatePositions(long positionMs) {
        if (positionMs < 0) {
            return;
        }

        if (startPositionMs < 0) {
            startPositionMs = positionMs;
        }

        lastPositionMs = positionMs;

        if (maxPositionMs < 0 || positionMs > maxPositionMs) {
            maxPositionMs = positionMs;
        }
    }

    private void finalizeCurrentLocked(String reason) {
        TrackInfo trackToStore = currentTrack;
        long trackIdToStore = currentTrackId;
        long startedAtToStore = sessionStartedAtMs;
        long startPositionToStore = startPositionMs;
        long lastPositionToStore = lastPositionMs;
        long maxPositionToStore = maxPositionMs;

        if (trackToStore == null || trackIdToStore < 0 || startedAtToStore <= 0) {
            resetSession();
            return;
        }

        if (isPlaying) {
            closePlayingSegment();
        }

        long endedAtMs = System.currentTimeMillis();
        long listenedMs = Math.max(0, accumulatedActiveMs);

        long durationMs = trackToStore.durationMs;
        long playThresholdMs = computePlayThresholdMs(durationMs);

        boolean reachedCompletionPosition =
                durationMs > 0 &&
                maxPositionToStore > 0 &&
                maxPositionToStore >= (long) (durationMs * COMPLETED_RATIO);

        /*
         * Important:
         * Do not mark a track as completed only because the playback position was near
         * the end. The user may have seeked/skipped near the end.
         *
         * Completion should mean:
         * - playback reached 80% of the track
         * - and the user actually listened long enough
         */
        boolean completed =
                reachedCompletionPosition &&
                listenedMs >= playThresholdMs;

        boolean counted =
                listenedMs >= playThresholdMs;

        if (listenedMs >= MIN_SESSION_TO_STORE_MS) {
            db.insertListenSession(
                    trackIdToStore,
                    startedAtToStore,
                    endedAtMs,
                    listenedMs,
                    startPositionToStore,
                    lastPositionToStore,
                    maxPositionToStore,
                    durationMs,
                    counted,
                    completed,
                    reason
            );

            Log.i(TAG,
                    "Stored session reason=" + reason +
                    " title=" + trackToStore.title +
                    " listenedMs=" + listenedMs +
                    " counted=" + counted +
                    " completed=" + completed +
                    " maxPositionMs=" + maxPositionToStore +
                    " durationMs=" + durationMs
            );
        } else {
            Log.i(TAG,
                    "Ignored short session reason=" + reason +
                    " listenedMs=" + listenedMs
            );
        }

        resetSession();
    }

    private void resetSession() {
        currentTrack = null;
        currentTrackId = -1;
        isPlaying = false;
        sessionStartedAtMs = -1;
        segmentStartedAtMs = -1;
        accumulatedActiveMs = 0;
        startPositionMs = -1;
        lastPositionMs = -1;
        maxPositionMs = -1;
    }
    
    
    private long computePlayThresholdMs(long durationMs) {
        if (durationMs <= 0) {
            return MIN_PLAY_TO_COUNT_MS; // 30 seconds when duration is unknown
        }

        /*
         * Count as a play after:
         * - 50% of short tracks
         * - but usually no more than 30 seconds
         * - and at least 10 seconds for normal music
         */
        long halfDuration = durationMs / 2;
        return Math.min(MIN_PLAY_TO_COUNT_MS, Math.max(10_000, halfDuration));
    }
    
    
    private long extractPositionMs(PlaybackState state, long durationMs) {
        if (state == null) {
            return -1;
        }

        long position = state.getPosition();

        if (position < 0) {
            return -1;
        }

        if (state.getState() == PlaybackState.STATE_PLAYING) {
            long lastUpdateElapsed = state.getLastPositionUpdateTime();
            float speed = state.getPlaybackSpeed();

            if (lastUpdateElapsed > 0 && speed > 0) {
                long elapsed = SystemClock.elapsedRealtime() - lastUpdateElapsed;
                if (elapsed > 0 && elapsed < 60_000) {
                    position += (long) (elapsed * speed);
                }
            }
        }

        if (durationMs > 0 && position > durationMs) {
            position = durationMs;
        }

        return position;
    }

    private String stateName(Integer state) {
        if (state == null) return "null";

        switch (state) {
            case PlaybackState.STATE_NONE: return "NONE";
            case PlaybackState.STATE_STOPPED: return "STOPPED";
            case PlaybackState.STATE_PAUSED: return "PAUSED";
            case PlaybackState.STATE_PLAYING: return "PLAYING";
            case PlaybackState.STATE_FAST_FORWARDING: return "FAST_FORWARDING";
            case PlaybackState.STATE_REWINDING: return "REWINDING";
            case PlaybackState.STATE_BUFFERING: return "BUFFERING";
            case PlaybackState.STATE_ERROR: return "ERROR";
            case PlaybackState.STATE_CONNECTING: return "CONNECTING";
            case PlaybackState.STATE_SKIPPING_TO_PREVIOUS: return "SKIPPING_TO_PREVIOUS";
            case PlaybackState.STATE_SKIPPING_TO_NEXT: return "SKIPPING_TO_NEXT";
            case PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM: return "SKIPPING_TO_QUEUE_ITEM";
            default: return "UNKNOWN_" + state;
        }
    }
}
