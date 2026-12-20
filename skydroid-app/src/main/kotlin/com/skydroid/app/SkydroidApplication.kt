package com.skydroid.app

import android.app.Application
import com.skydroid.app.debug.DebugServer
import com.skydroid.app.session.SessionController

class SkydroidApplication : Application() {
    lateinit var session: SessionController
        private set

    override fun onCreate() {
        super.onCreate()
        session = SessionController(this)
        if (BuildConfig.DEBUG) {
            DebugServer(session).start()
        }
    }
}
