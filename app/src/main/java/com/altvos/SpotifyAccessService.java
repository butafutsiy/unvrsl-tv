package com.altvos;

import android.service.notification.NotificationListenerService;

/**
 * Android requires a user-enabled notification listener component to expose active media
 * sessions to a third-party launcher. This stub intentionally inspects no notifications:
 * no callbacks, getActiveNotifications(), listeners, persistence or network.
 */
public final class SpotifyAccessService extends NotificationListenerService {}
