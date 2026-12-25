package app.clipback

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Notices.channels(this)
    }
}
