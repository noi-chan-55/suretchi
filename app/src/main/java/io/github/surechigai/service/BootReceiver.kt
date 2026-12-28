package io.github.surechigai.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.surechigai.container
import kotlinx.coroutines.launch

/** Restarts the mesh after reboot or app update, once setup has been completed. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        val c = context.container
        c.appScope.launch {
            try {
                if (c.repository.settings().onboardingDone) MeshService.start(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}
