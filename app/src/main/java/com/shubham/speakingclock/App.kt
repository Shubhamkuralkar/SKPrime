package com.shubham.speakingclock

import android.app.Application
import android.content.Context
import com.shubham.speakingclock.data.AppDatabase
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.data.SettingsStore
import com.shubham.speakingclock.security.PinManager
import com.shubham.speakingclock.system.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannels(this)
    }
}

/** Minimal manual dependency container — avoids a DI framework to keep the APK small. */
object Graph {
    @Volatile private var ctx: Context? = null
    private fun c(context: Context): Context = ctx ?: context.applicationContext.also { ctx = it }

    private var _settings: SettingsStore? = null
    private var _runtime: RuntimeState? = null
    private var _db: AppDatabase? = null
    private var _pin: PinManager? = null

    @Synchronized fun settings(context: Context) = _settings ?: SettingsStore(c(context)).also { _settings = it }
    @Synchronized fun runtime(context: Context) = _runtime ?: RuntimeState(c(context)).also { _runtime = it }
    @Synchronized fun db(context: Context) = _db ?: AppDatabase.build(c(context)).also { _db = it }
    @Synchronized fun pin(context: Context) = _pin ?: PinManager(c(context)).also { _pin = it }

    /** Process-wide scope for short jobs that must outlive a screen (e.g. a security capture). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}
