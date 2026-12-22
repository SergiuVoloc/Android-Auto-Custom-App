package com.sergiuvoloc.carlauncher.media

import android.service.notification.NotificationListenerService

/** Reads no notifications. It exists because Android ties media session access to it. */
class MediaListener : NotificationListenerService()
