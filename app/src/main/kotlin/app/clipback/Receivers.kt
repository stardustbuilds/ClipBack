package app.clipback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.clipback.store.ClipStore

/** After a restart or an app update, offers to resume if it was listening before. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!Settings(c).shouldListen) return
        Notices.channels(c)
        Notices.resume(c, if (i.action == Intent.ACTION_BOOT_COMPLETED) "Your phone restarted." else "The app was updated.")
    }
}

/** The Delete button on the "Clip saved" notification. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val name = i.getStringExtra("name") ?: return
        if (i.action != DELETE) return
        val done = goAsync()
        Thread {
            runCatching { ClipStore(c).run { find(name)?.let { delete(it) } } }
            Notices.clearClip(c)
            Status.changed()
            done.finish()
        }.start()
    }

    companion object { const val DELETE = "app.clipback.DELETE" }
}
