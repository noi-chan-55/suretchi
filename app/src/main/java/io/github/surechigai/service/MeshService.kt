package io.github.surechigai.service

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import io.github.surechigai.ble.BlePermissions
import io.github.surechigai.ble.MeshEngine
import io.github.surechigai.ble.MeshState
import io.github.surechigai.container
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Keeps the mesh running in the background (spec 2 / 13-8). Relaying is always on, so there is
 * no user-facing stop switch; the service runs whenever setup is done and permissions are granted.
 */
class MeshService : LifecycleService() {

    private var engine: MeshEngine? = null

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        val c = applicationContext.container
        if (!enterForeground(c.notifier.statusNotification(c.meshState.value.copy(mode = MeshState.Mode.STARTING)))) {
            stopSelf()
            return
        }
        engine = MeshEngine(applicationContext, c.repository, c.meshState).also { it.start() }
        lifecycleScope.launch {
            c.meshState
                .debounce(1_000)
                .distinctUntilChanged()
                .collect { c.notifier.updateStatus(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (!BlePermissions.hasRequired(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        engine?.stop()
        engine = null
        super.onDestroy()
    }

    private fun enterForeground(notification: android.app.Notification): Boolean {
        val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        // Android 10-11 deliver background BLE scan results only to location-typed services.
        val withLocation = if (Build.VERSION.SDK_INT in Build.VERSION_CODES.Q..Build.VERSION_CODES.R &&
            BlePermissions.hasRequired(this)
        ) {
            base or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            base
        }
        for (type in listOf(withLocation, base).distinct()) {
            try {
                ServiceCompat.startForeground(this, Notifier.ID_STATUS, notification, type)
                return true
            } catch (e: Exception) {
                Log.w(TAG, "startForeground(type=$type) failed", e)
            }
        }
        return false
    }

    companion object {
        private const val TAG = "MeshService"

        /** Starts the service if possible. Safe to call repeatedly. */
        fun start(context: Context) {
            if (!BlePermissions.hasRequired(context)) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, MeshService::class.java))
            } catch (e: Exception) {
                // e.g. ForegroundServiceStartNotAllowedException when started from the background.
                Log.w(TAG, "could not start service", e)
            }
        }

        /** Stops the foreground service. */
        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, MeshService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "could not stop service", e)
            }
        }
    }
}
