package com.kuraft.s700self.app

import android.app.Application
import com.stripe.stripeterminal.TerminalApplicationDelegate

class S700SelfApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        TerminalApplicationDelegate.onCreate(this)
        container = AppContainer(this)
    }
}
