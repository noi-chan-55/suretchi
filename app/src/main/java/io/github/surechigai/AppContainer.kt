package io.github.surechigai

import android.content.Context
import io.github.surechigai.ble.MeshState
import io.github.surechigai.data.MeshRepository
import io.github.surechigai.data.db.AppDatabase
import io.github.surechigai.service.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

/** Manual dependency container (the app is small enough not to need a DI framework). */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val database: AppDatabase = AppDatabase.create(appContext)
    val repository = MeshRepository(database)

    /** Written by the mesh engine, read by the UI and the status notification. */
    val meshState = MutableStateFlow(MeshState())

    val notifier = Notifier(appContext, repository, appScope)
}
