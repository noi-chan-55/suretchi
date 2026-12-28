package io.github.surechigai

import android.app.Application
import android.content.Context

class SurechigaiApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notifier.createChannels()
        container.notifier.startListening()
    }
}

val Context.container: AppContainer
    get() = (applicationContext as SurechigaiApp).container
