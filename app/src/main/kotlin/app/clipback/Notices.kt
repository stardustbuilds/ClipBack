package app.clipback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.clipback.ui.MainActivity

object Notices {
    const val LISTENING_ID = 1
    private const val CLIP_ID = 2
    const val RESUME_ID = 3
    private const val LISTENING = "listening"
    private const val CLIPS = "clips"
    private const val ALERTS = "alerts"

    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)

    fun channels(c: Context) {
        manager(c).createNotificationChannels(listOf(
            NotificationChannel(LISTENING, "Listening status", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown the whole time the microphone is on"; setShowBadge(false)
            },
            NotificationChannel(CLIPS, "Saved clips", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown when a clip is saved, with a button to delete it"
            },
            NotificationChannel(ALERTS, "Listening stopped", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Shown when something interrupted listening"
            },
        ))
    }

    private fun screen(c: Context, code: Int, action: String): PendingIntent = PendingIntent.getActivity(
        c, code, Intent(c, MainActivity::class.java).setAction(action)
            .apply { if (action == MainActivity.RESUME) putExtra("key", Settings(c).resumeKey) }
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun service(c: Context, code: Int, action: String): PendingIntent = PendingIntent.getService(
        c, code, Intent(c, ListenService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun listening(c: Context): Notification {
        val (title, text) = when (Status.mode) {
            Status.Mode.STARTING -> "Starting…" to "Getting the microphone ready"
            Status.Mode.BLOCKED -> "Can't hear right now" to "A call, another app or the mic switch is blocking the microphone"
            Status.Mode.RETRYING -> "Reconnecting" to "The microphone stopped. Trying again"
            else -> "Listening" to "Only the last 20 seconds are kept, in memory"
        }
        return Notification.Builder(c, LISTENING)
            .setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(screen(c, 1, MainActivity.HOME))
            .addAction(Notification.Action.Builder(null, "Clip now", service(c, 2, ListenService.CLIP)).build())
            .addAction(Notification.Action.Builder(null, "Stop", service(c, 3, ListenService.STOP)).build())
            .apply { if (android.os.Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()
    }

    fun updateListening(c: Context) = manager(c).notify(LISTENING_ID, listening(c))

    fun clipSaved(c: Context, name: String, folderFailed: Boolean) {
        val delete = PendingIntent.getBroadcast(
            c, name.hashCode(), Intent(c, ActionReceiver::class.java).setAction(ActionReceiver.DELETE).putExtra("name", name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager(c).notify(CLIP_ID, Notification.Builder(c, CLIPS)
            .setSmallIcon(R.drawable.ic_stat).setContentTitle("Clip saved")
            .setContentText(if (folderFailed) "Your folder wasn't available, so it's in the app instead" else "Tap to hear it")
            .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(screen(c, 4, MainActivity.LIBRARY))
            .addAction(Notification.Action.Builder(null, "Delete", delete).build()).build())
    }

    fun clipFailed(c: Context) = manager(c).notify(CLIP_ID, Notification.Builder(c, ALERTS)
        .setSmallIcon(R.drawable.ic_stat).setContentTitle("Couldn't save that clip")
        .setContentText("Check that your phone has free space").setAutoCancel(true)
        .setContentIntent(screen(c, 4, MainActivity.LIBRARY)).build())

    fun clearClip(c: Context) = manager(c).cancel(CLIP_ID)

    /** Android won't let an app turn the mic back on by itself, so this asks for a tap. */
    fun resume(c: Context, why: String) = manager(c).notify(RESUME_ID, Notification.Builder(c, ALERTS)
        .setSmallIcon(R.drawable.ic_stat).setContentTitle("ClipBack isn't listening")
        .setContentText("$why Tap to start again").setAutoCancel(true)
        .setContentIntent(screen(c, 5, MainActivity.RESUME)).build())

    fun clearResume(c: Context) = manager(c).cancel(RESUME_ID)
}
