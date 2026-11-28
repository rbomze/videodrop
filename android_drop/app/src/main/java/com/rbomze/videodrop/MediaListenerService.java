package com.rbomze.videodrop;

import android.service.notification.NotificationListenerService;

/**
 * Does nothing itself. Android only lets an app read the TV's media sessions (what is playing, how far, and
 * seeking) once the app is enabled as a notification listener, so this service is the thing to enable under
 * "Notification access". VideoDrop never reads any notification.
 */
public class MediaListenerService extends NotificationListenerService {}
