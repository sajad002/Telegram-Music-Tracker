package com.saji.telegrammusictracker;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class TelegramMusicListenerService extends NotificationListenerService {
    private static final String TAG = "TgMusicTracker";
    private static final long SAMPLE_INTERVAL_MS = 15_000;

    private final Set<String> telegramPackages = new HashSet<>(Arrays.asList(
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "org.thunderdog.challegram"
    ));

    private final Map<MediaSession.Token, ControllerRegistration> registrations = new HashMap<>();

    private MediaSessionManager mediaSessionManager;
    private PlaybackTracker tracker;
    private MusicDb db;

    private MediaController activeTelegramController;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable sampler = new Runnable() {
        @Override
        public void run() {
            if (tracker != null && activeTelegramController != null && tracker.isPlaying()) {
                tracker.updateFromController(activeTelegramController, "sampler");
                handler.postDelayed(this, SAMPLE_INTERVAL_MS);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        db = new MusicDb(this);
        tracker = new PlaybackTracker(db);
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();

        Log.i(TAG, "Notification listener connected");

        mediaSessionManager =
                (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);

        ComponentName component =
                new ComponentName(this, TelegramMusicListenerService.class);

        mediaSessionManager.addOnActiveSessionsChangedListener(controllers -> {
            int count = controllers == null ? 0 : controllers.size();
            Log.i(TAG, "Active sessions changed count=" + count);

            if (controllers != null) {
                for (MediaController controller : controllers) {
                    maybeAttachController(controller, "active_sessions_changed");
                }
            }
        }, component);

        for (MediaController controller : mediaSessionManager.getActiveSessions(component)) {
            maybeAttachController(controller, "listener_connected_active_session");
        }

        StatusBarNotification[] active = getActiveNotifications();
        if (active != null) {
            for (StatusBarNotification sbn : active) {
                inspectNotification(sbn, "active_on_connect");
            }
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        inspectNotification(sbn, "posted");
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn != null && telegramPackages.contains(sbn.getPackageName())) {
            Log.i(TAG, "Telegram notification removed key=" + sbn.getKey());
            if (tracker != null) {
                tracker.finalizeCurrent("notification_removed");
            }
            stopSampler();
        }
    }

    @Override
    public void onDestroy() {
        if (tracker != null) {
            tracker.finalizeCurrent("service_destroyed");
        }

        for (ControllerRegistration registration : registrations.values()) {
            try {
                registration.controller.unregisterCallback(registration.callback);
            } catch (Exception ignored) {
            }
        }

        registrations.clear();
        stopSampler();
        super.onDestroy();
    }

    private void inspectNotification(StatusBarNotification sbn, String source) {
        if (sbn == null || !telegramPackages.contains(sbn.getPackageName())) {
            return;
        }

        Notification notification = sbn.getNotification();
        if (notification == null) {
            return;
        }

        String template = notification.extras == null ? null : notification.extras.getString("android.template");

        Log.i(TAG,
                "Notification source=" + source +
                " pkg=" + sbn.getPackageName() +
                " category=" + notification.category +
                " template=" + template
        );

        MediaSession.Token token = null;
        try {
            token = notification.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION);
        } catch (Exception ignored) {
        }

        if (token != null) {
            maybeAttachController(new MediaController(this, token), "notification_" + source);
        } else {
            TrackInfo info = TrackInfo.fromNotification(sbn.getPackageName(), notification);
            tracker.updateFromNotification(info, "notification_no_token_" + source);
        }
    }

    private void maybeAttachController(MediaController controller, String source) {
        if (controller == null || !telegramPackages.contains(controller.getPackageName())) {
            return;
        }

        activeTelegramController = controller;

        MediaSession.Token token = controller.getSessionToken();

        if (!registrations.containsKey(token)) {
            MediaController.Callback callback = new MediaController.Callback() {
                @Override
                public void onMetadataChanged(android.media.MediaMetadata metadata) {
                    if (tracker != null) {
                        tracker.updateFromController(controller, "metadata_changed");
                        updateSampler();
                    }
                }

                @Override
                public void onPlaybackStateChanged(android.media.session.PlaybackState state) {
                    if (tracker != null) {
                        tracker.updateFromController(controller, "state_changed");
                        updateSampler();
                    }
                }

                @Override
                public void onSessionDestroyed() {
                    if (tracker != null) {
                        tracker.finalizeCurrent("session_destroyed");
                    }
                    stopSampler();
                }
            };

            controller.registerCallback(callback);
            registrations.put(token, new ControllerRegistration(controller, callback));

            Log.i(TAG, "Attached callback source=" + source + " pkg=" + controller.getPackageName());
        }

        tracker.updateFromController(controller, "attach_" + source);
        updateSampler();
    }

    private void updateSampler() {
        stopSampler();

        if (tracker != null && tracker.isPlaying() && activeTelegramController != null) {
            handler.postDelayed(sampler, SAMPLE_INTERVAL_MS);
        }
    }

    private void stopSampler() {
        handler.removeCallbacks(sampler);
    }

    private static class ControllerRegistration {
        final MediaController controller;
        final MediaController.Callback callback;

        ControllerRegistration(MediaController controller, MediaController.Callback callback) {
            this.controller = controller;
            this.callback = callback;
        }
    }
}
