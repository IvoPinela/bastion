package dev.bastion.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

private const val CHANNEL = "reminders"

/** Before the owner allows them, nothing must be counted as already told. */
internal fun Context.mayNotify() = (Build.VERSION.SDK_INT < 33 ||
    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
    PackageManager.PERMISSION_GRANTED) &&
    getSystemService(NotificationManager::class.java).areNotificationsEnabled()

/** [open] is where tapping leads. The text stays off the lock screen. */
internal fun Context.showReminder(id: Int, title: String, text: String, open: Intent) {
    val notifications = getSystemService(NotificationManager::class.java)
    notifications.createNotificationChannel(NotificationChannel(
        CHANNEL, getString(R.string.notify_channel), NotificationManager.IMPORTANCE_DEFAULT))
    val tap = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE)
    fun builder() = Notification.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.ic_popup_reminder)
        .setContentTitle(title)
    notifications.notify(
        id,
        builder()
            .setContentText(text)
            // Names and figures stay off the lock screen.
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(builder().setContentText(getString(R.string.notify_hidden)).build())
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build(),
    )
}
