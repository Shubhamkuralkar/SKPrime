package com.shubham.speakingclock.ui

import android.app.Application
import android.speech.tts.TextToSpeech
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.applock.AppGuard
import com.shubham.speakingclock.cleanup.Cleaner
import com.shubham.speakingclock.clock.BirthdayScheduler
import com.shubham.speakingclock.clock.ClockScheduler
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.data.FailedAttempt
import com.shubham.speakingclock.data.LocationRecord
import com.shubham.speakingclock.data.Note
import com.shubham.speakingclock.data.TaskItem
import com.shubham.speakingclock.tasks.TaskScheduler
import com.shubham.speakingclock.vault.Vault
import com.shubham.speakingclock.data.Recipient
import com.shubham.speakingclock.data.RuntimeState
import com.shubham.speakingclock.location.LocationRecorder
import com.shubham.speakingclock.location.LocationScheduler
import com.shubham.speakingclock.monitor.MonitorService
import com.shubham.speakingclock.remote.Launcher
import com.shubham.speakingclock.remote.LostMode
import com.shubham.speakingclock.remote.SimGuard
import com.shubham.speakingclock.security.FrontCamera
import com.shubham.speakingclock.security.SecurityEvents
import com.shubham.speakingclock.share.ShareService
import com.shubham.speakingclock.share.ShareState
import com.shubham.speakingclock.sms.ReportBuilder
import com.shubham.speakingclock.sms.ReportScheduler
import com.shubham.speakingclock.sms.SmsSender
import com.shubham.speakingclock.speech.Speaker
import com.shubham.speakingclock.speech.VoiceCatalog
import com.shubham.speakingclock.speech.VoiceInfo
import com.shubham.speakingclock.system.Notifications
import com.shubham.speakingclock.system.Rescheduler
import com.shubham.speakingclock.usage.UsageMonitor
import com.shubham.speakingclock.util.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlin.coroutines.resume

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val store = Graph.settings(app)
    private val db = Graph.db(app)
    val runtime = Graph.runtime(app)

    val settings: StateFlow<AppSettings> = store.flow
    val runtimeVersion: StateFlow<Int> = runtime.version
    val recipients = db.recipients().observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val locations = db.locations().observeRecent(1000).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val lastLocation = db.locations().observeLast().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Bumped when returning to the app so permission-dependent UI re-evaluates. */
    private val _permTick = MutableStateFlow(0)
    val permTick: StateFlow<Int> = _permTick.asStateFlow()

    private val _usage = MutableStateFlow<UsageMonitor.Status?>(null)
    val usage: StateFlow<UsageMonitor.Status?> = _usage.asStateFlow()
    private val _todayUsageMs = MutableStateFlow<Long?>(null)
    val todayUsageMs: StateFlow<Long?> = _todayUsageMs.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    fun toast(m: String) { _message.value = m }
    fun consumeMessage() { _message.value = null }

    enum class Section { NONE, CLOCK, USAGE, USAGE_RESET, LOCATION, SMS, MONITOR, BIRTHDAY, SOS, SAFE_PLACES }

    fun update(section: Section, transform: (AppSettings) -> AppSettings) {
        store.update(transform)
        viewModelScope.launch(Dispatchers.IO) { apply(section) }
    }

    private fun apply(section: Section) {
        when (section) {
            Section.NONE -> {}
            Section.CLOCK -> ClockScheduler.reschedule(ctx)
            Section.USAGE -> { UsageMonitor.check(ctx); refreshUsageNow() }
            Section.USAGE_RESET -> { UsageMonitor.resetAndCheck(ctx); refreshUsageNow() }
            Section.LOCATION -> if (!LocationScheduler.apply(ctx)) toast("Could not start tracking service")
            Section.SMS -> ReportScheduler.reschedule(ctx)
            Section.MONITOR -> if (!MonitorService.apply(ctx)) toast("Android did not allow the Wi-Fi/battery monitor to start")
            Section.BIRTHDAY -> BirthdayScheduler.reschedule(ctx)
            Section.SOS -> com.shubham.speakingclock.remote.Sos.syncShortcut(ctx)
            Section.SAFE_PLACES -> com.shubham.speakingclock.location.SafePlaces.reschedule(ctx)
        }
    }

    /** Previews the birthday greeting aloud. */
    fun testBirthday() = previewVoice(BirthdayScheduler.text(settings.value))

    /** First-run profile; also used by the "Edit profile" dialog. */
    fun saveProfile(firstName: String, surname: String, dobMillis: Long) {
        store.update { it.copy(userName = firstName.trim().ifBlank { "Friend" }, userSurname = surname.trim(), dobMillis = dobMillis) }
        runtime.edit { putBoolean(com.shubham.speakingclock.data.RuntimeState.PROFILE_DONE, true) }
        viewModelScope.launch(Dispatchers.IO) { BirthdayScheduler.reschedule(ctx) }
    }

    fun onResume() {
        _permTick.value++
        viewModelScope.launch(Dispatchers.IO) {
            Rescheduler.all(ctx)
            refreshUsageNow()
        }
    }

    fun refreshUsage() = viewModelScope.launch(Dispatchers.IO) { refreshUsageNow() }

    private fun refreshUsageNow() {
        _usage.value = UsageMonitor.status(ctx)
        _todayUsageMs.value = UsageMonitor.todayMillis(ctx)
    }

    // --- Speaking clock ---

    fun speakNow() = ClockScheduler.speakNow(ctx)

    data class VoiceData(val languages: List<Locale>, val voices: List<VoiceInfo>, val engineOk: Boolean)
    private val _voices = MutableStateFlow<VoiceData?>(null)
    val voices: StateFlow<VoiceData?> = _voices.asStateFlow()

    fun loadVoices() {
        if (_voices.value != null) return
        viewModelScope.launch(Dispatchers.Main) {
            var tts: TextToSpeech? = null
            val ok = suspendCancellableCoroutine { c ->
                tts = TextToSpeech(ctx) { status -> if (c.isActive) c.resume(status == TextToSpeech.SUCCESS) }
            }
            val engine = tts
            _voices.value = if (!ok || engine == null) VoiceData(emptyList(), emptyList(), false) else {
                val voices = runCatching { engine.voices.orEmpty() }.getOrDefault(emptySet())
                    .filter { !it.features.orEmpty().contains("notInstalled") }
                    .map(VoiceCatalog::info)
                    .sortedWith(compareBy({ it.locale.displayName }, { it.name }))
                val langs = runCatching { engine.availableLanguages.orEmpty() }.getOrDefault(emptySet())
                    .ifEmpty { voices.map { it.locale }.toSet() }
                    .sortedBy { it.displayName }
                VoiceData(langs, voices, true)
            }
            engine?.shutdown()
        }
    }

    fun previewVoice(text: String? = null) = viewModelScope.launch {
        val s = settings.value
        val t = text ?: com.shubham.speakingclock.clock.Announcer.text(s, LocalTime.now().withSecond(0).withNano(0))
            .ifBlank { "Hello ${s.userName}" }
        if (!Speaker(ctx).speak(t, s)) toast("Text-to-Speech failed. Check that a TTS engine and voice are installed.")
    }

    // --- Usage ---

    fun testReminder() = viewModelScope.launch(Dispatchers.IO) { UsageMonitor.test(ctx) }
    fun alertSoundChanged(uri: String) {
        store.update { it.copy(alertSoundUri = uri) }
        Notifications.recreateUsageChannel(ctx)
    }

    // --- Location ---

    fun recordLocationNow() = viewModelScope.launch(Dispatchers.IO) {
        toast("Getting location… (up to a minute)")
        when (val r = LocationRecorder.recordOnce(ctx, fromBackground = false)) {
            is LocationRecorder.Result.Saved -> toast("Location saved (${LocationRecorder.accuracyLabel(r.record)})")
            is LocationRecorder.Result.Failed -> toast("Not recorded: ${r.reason}")
        }
    }
    fun deleteLocation(r: LocationRecord) = viewModelScope.launch(Dispatchers.IO) { db.locations().delete(r.id) }
    fun deleteAllLocations() = viewModelScope.launch(Dispatchers.IO) { db.locations().deleteAll() }
    fun deleteOlderThan(days: Int) = viewModelScope.launch(Dispatchers.IO) {
        val n = db.locations().deleteOlderThan(System.currentTimeMillis() - days * 86_400_000L)
        toast("Deleted $n record(s)")
    }
    fun pruneNow() = viewModelScope.launch(Dispatchers.IO) { LocationRecorder.prune(ctx) }

    // --- SMS ---

    fun saveRecipient(r: Recipient) = viewModelScope.launch(Dispatchers.IO) {
        val clean = r.copy(phone = SmsSender.normalize(r.phone), name = r.name.trim())
        if (clean.id == 0L) {
            if (db.recipients().count() >= MAX_RECIPIENTS) { toast("Maximum $MAX_RECIPIENTS recipients"); return@launch }
            db.recipients().insert(clean)
        } else db.recipients().update(clean)
    }
    fun deleteRecipient(r: Recipient) = viewModelScope.launch(Dispatchers.IO) { db.recipients().delete(r) }

    suspend fun previewDaily(): String = withContext(Dispatchers.IO) {
        ReportBuilder.daily(ctx, ReportBuilder.dailyReportDate(LocalTime.now(), LocalDate.now(TimeUtil.zone())))
    }
    suspend fun previewMonthly(): String = withContext(Dispatchers.IO) {
        ReportBuilder.monthly(ctx, LocalDate.now(TimeUtil.zone()))
    }

    /** User-initiated send from the UI (explicit action, so no scheduled-consent check). */
    fun sendReportNow(kind: ReportScheduler.Kind) = viewModelScope.launch(Dispatchers.IO) {
        val status = ReportScheduler.send(ctx, kind, automatic = false)
        toast(status.substringAfter(": "))
    }

    fun sendTestDirect(r: Recipient) = viewModelScope.launch(Dispatchers.IO) {
        val n = SmsSender.sendDirect(ctx, listOf(r), ReportBuilder.testMessage(ctx), "Test SMS")
        toast(if (n > 0) "Test SMS sending to ${r.phone}… see status below" else "Could not send – check SMS permission / SIM")
    }

    // --- Tasks & notepad ---

    val tasks = db.tasks().observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val notes = db.notes().observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun saveTask(t: TaskItem) = viewModelScope.launch(Dispatchers.IO) {
        // A task moved to a future time (or newly created) will be announced again.
        val clean = t.copy(title = t.title.trim(), note = t.note.trim(),
            announced = if (t.dueMillis > System.currentTimeMillis()) false else t.announced)
        if (clean.id == 0L) db.tasks().insert(clean) else db.tasks().update(clean)
        TaskScheduler.reschedule(ctx)
        if (clean.dueMillis > System.currentTimeMillis())
            toast("Reminder set for ${TimeUtil.formatDateTime(clean.dueMillis)}")
    }
    fun setTaskDone(t: TaskItem, done: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        db.tasks().update(t.copy(done = done)); TaskScheduler.reschedule(ctx)
    }
    fun deleteTask(t: TaskItem) = viewModelScope.launch(Dispatchers.IO) {
        db.tasks().delete(t.id); TaskScheduler.reschedule(ctx)
    }
    fun deleteCompletedTasks() = viewModelScope.launch(Dispatchers.IO) {
        toast("Deleted ${db.tasks().deleteCompleted()} completed task(s)")
    }

    fun saveNote(n: Note) = viewModelScope.launch(Dispatchers.IO) {
        val clean = n.copy(title = n.title.trim(), updatedAt = System.currentTimeMillis())
        if (clean.id == 0L) db.notes().insert(clean) else db.notes().update(clean)
    }
    fun deleteNote(n: Note) = viewModelScope.launch(Dispatchers.IO) { db.notes().delete(n.id) }

    // --- Safety: SIM alert, lost mode, fake call, captured photos ---

    val capturedPhotos = db.capturedPhotos().observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun authoriseSim() = viewModelScope.launch(Dispatchers.IO) { SimGuard.authoriseCurrent(ctx); toast("Current SIM saved as authorised") }
    fun simDescription(): String = SimGuard.describe(ctx)

    fun startLostMode() = viewModelScope.launch(Dispatchers.IO) { LostMode.start(ctx) }
    fun stopLostMode() = viewModelScope.launch(Dispatchers.IO) { LostMode.stop(ctx) }
    fun lostActive(): Boolean = LostMode.isActive(ctx)

    fun testFakeCall(delaySec: Int) = Launcher.scheduleFakeCall(ctx, delaySec)

    suspend fun loadCapturedPhoto(name: String): android.graphics.Bitmap? = withContext(Dispatchers.IO) {
        SecurityEvents.loadJpeg(ctx, name)?.let { SecurityEvents.decode(it) }
    }
    fun deleteSmsPhotoFiles() = viewModelScope.launch(Dispatchers.IO) {
        db.capturedPhotos().withFiles().forEach { it.file?.let { f -> SecurityEvents.deleteFile(ctx, f) } }
        db.capturedPhotos().clearFiles(); toast("Captured photos deleted")
    }
    fun clearSmsPhotos() = viewModelScope.launch(Dispatchers.IO) {
        db.capturedPhotos().withFiles().forEach { it.file?.let { f -> SecurityEvents.deleteFile(ctx, f) } }
        db.capturedPhotos().deleteAll()
    }

    // --- Wi-Fi & battery ---

    fun previewAnnouncement(text: String, voice: Boolean) {
        if (voice) previewVoice(text) else toast("Notification: $text")
    }

    // --- Per-app lock ---

    fun installedAppsForLock(): List<Pair<String, String>> = AppGuard.installedApps(ctx)
    fun isLockedApp(pkg: String): Boolean = settings.value.lockedPackages.split(',').map { it.trim() }.contains(pkg)
    fun setAppLocked(pkg: String, locked: Boolean) = AppGuard.setLocked(ctx, pkg, locked)
    fun appLockAccessibilityOn(): Boolean = AppGuard.isAccessibilityEnabled(ctx)
    fun appLabel(pkg: String): String = AppGuard.labelFor(ctx, pkg)

    // --- Local Wi-Fi sharing ---

    val shareFiles = ShareState.files
    val shareReceived = ShareState.received
    val shareRunning = ShareState.running
    val shareUrl = ShareState.url

    fun addShareFiles(uris: List<android.net.Uri>) = viewModelScope.launch(Dispatchers.IO) {
        val items = uris.mapNotNull { uri ->
            runCatching {
                var name = uri.lastPathSegment ?: "file"; var size = -1L
                ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) { if (!c.isNull(0)) name = c.getString(0); if (!c.isNull(1)) size = c.getLong(1) }
                }
                ShareState.Shared(uri, name, size, ctx.contentResolver.getType(uri) ?: "application/octet-stream")
            }.getOrNull()
        }
        ShareState.addFiles(items)
    }
    fun removeShareFile(uri: android.net.Uri) = ShareState.removeFile(uri)

    fun startSharing(allowUpload: Boolean, code: String) {
        ShareState.allowUpload = allowUpload
        ShareState.code = code.trim()
        ShareState.refreshReceived(ctx)
        if (ShareState.localIp() == null) { toast("Connect to Wi-Fi first"); return }
        if (!ShareService.start(ctx)) toast("Could not start the share server")
    }
    fun stopSharing() = ShareService.stop(ctx)
    fun refreshReceived() = ShareState.refreshReceived(ctx)
    suspend fun exportReceived(file: java.io.File, uri: android.net.Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } } }.isSuccess
    }
    fun deleteReceived(file: java.io.File) { runCatching { file.delete() }; ShareState.refreshReceived(ctx) }

    // --- Media lock (vault) ---

    val vaultItems = db.vault().observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Imports picked files into the encrypted vault; returns how many succeeded. */
    suspend fun importToVault(uris: List<android.net.Uri>): Int = withContext(Dispatchers.IO) {
        var ok = 0
        uris.forEach { uri ->
            Vault.importFrom(ctx, uri)?.let {
                db.vault().insert(com.shubham.speakingclock.data.VaultItem(name = it.name, mime = it.mime,
                    sizeBytes = it.size, file = it.file, isImage = it.isImage)); ok++
            }
        }
        ok
    }
    fun removeVaultItem(item: com.shubham.speakingclock.data.VaultItem) = viewModelScope.launch(Dispatchers.IO) { Vault.remove(ctx, item) }
    suspend fun loadVaultImage(item: com.shubham.speakingclock.data.VaultItem): android.graphics.Bitmap? =
        withContext(Dispatchers.IO) { Vault.decodeImage(ctx, item) }
    suspend fun exportVaultItem(item: com.shubham.speakingclock.data.VaultItem, uri: android.net.Uri): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { Vault.exportTo(ctx, item, it) } }.getOrDefault(false)
        }

    /** Deletes the original source files the user chose (after confirmation in the UI). */
    suspend fun deleteOriginals(uris: List<android.net.Uri>): Int = withContext(Dispatchers.IO) {
        uris.count { runCatching { android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, it) }.getOrDefault(false) }
    }

    // --- Largest files finder ---

    private val _bigFiles = MutableStateFlow<List<Cleaner.BigFile>?>(null)
    val bigFiles: StateFlow<List<Cleaner.BigFile>?> = _bigFiles.asStateFlow()
    fun scanLargest(treeUri: android.net.Uri) = viewModelScope.launch(Dispatchers.IO) {
        _bigFiles.value = null
        _bigFiles.value = Cleaner.largestInTree(ctx, treeUri)
    }
    suspend fun deleteBig(files: List<Cleaner.BigFile>): Pair<Long, List<String>> =
        withContext(Dispatchers.IO) { Cleaner.deleteBigFiles(ctx, files).also { refreshCleanup() } }

    // --- Device cleanup ---

    data class CleanupInfo(
        val storage: Cleaner.Storage, val ownCache: Long, val allAppsCache: Long?,
        val apps: List<Cleaner.AppCache>?, val lastAt: Long, val lastFreed: Long,
    )
    private val _cleanup = MutableStateFlow<CleanupInfo?>(null)
    val cleanup: StateFlow<CleanupInfo?> = _cleanup.asStateFlow()

    fun refreshCleanup(withApps: Boolean = false) = viewModelScope.launch(Dispatchers.IO) {
        _cleanup.value = CleanupInfo(
            Cleaner.storage(ctx), Cleaner.ownCacheBytes(ctx), Cleaner.allAppsCacheBytes(ctx),
            if (withApps) Cleaner.appCaches(ctx) else _cleanup.value?.apps,
            runtime.long(RuntimeState.CLEAN_LAST_AT), runtime.long(RuntimeState.CLEAN_LAST_FREED))
    }

    /** Clears S-Prime's own cache; returns the bytes freed. */
    suspend fun cleanOwnCache(): Long = withContext(Dispatchers.IO) { Cleaner.clearOwnCache(ctx) }.also { refreshCleanup() }

    // --- Security capture ---

    val failedAttempts = db.failedAttempts().observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Attempts made since the last successful unlock (shown once after unlocking). */
    suspend fun unseenAttempts(): List<FailedAttempt> = withContext(Dispatchers.IO) {
        db.failedAttempts().after(runtime.long(RuntimeState.SEC_SEEN_UNTIL))
    }

    fun markAttemptsSeen(deletePhotos: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        runtime.edit { putLong(RuntimeState.SEC_SEEN_UNTIL, System.currentTimeMillis()) }
        if (deletePhotos) SecurityEvents.deleteAllPhotos(ctx)
    }

    fun deleteCapturedPhotos() = viewModelScope.launch(Dispatchers.IO) {
        SecurityEvents.deleteAllPhotos(ctx); toast("Captured photos deleted")
    }

    fun clearAttemptHistory() = viewModelScope.launch(Dispatchers.IO) {
        SecurityEvents.clearHistory(ctx); toast("Failed-attempt history cleared")
    }

    suspend fun loadPhoto(name: String): android.graphics.Bitmap? = withContext(Dispatchers.IO) {
        SecurityEvents.loadJpeg(ctx, name)?.let { SecurityEvents.decode(it) }
    }

    /** Manual camera test: takes one photo and returns it for display only (never saved). */
    suspend fun testFrontCamera(rotation: Int): Pair<android.graphics.Bitmap?, String> = withContext(Dispatchers.IO) {
        when (val r = FrontCamera.capture(ctx, rotation)) {
            is FrontCamera.Result.Ok -> SecurityEvents.decode(r.jpeg, 720) to "Front camera works (${r.jpeg.size / 1024} KB photo). This test photo is not saved."
            is FrontCamera.Result.Failed -> null to "Capture failed: ${r.reason}"
        }
    }

    // --- Backup / restore (settings + recipients; never the PIN or location history) ---

    suspend fun exportBackup(): String = withContext(Dispatchers.IO) {
        JSONObject()
            .put("app", "speaking_clock").put("version", 1)
            .put("settings", settings.value.toJson())
            .put("recipients", JSONArray().apply {
                db.recipients().all().forEach { put(JSONObject().put("name", it.name).put("phone", it.phone).put("enabled", it.enabled)) }
            })
            .put("tasks", JSONArray().apply {
                db.tasks().all().forEach {
                    put(JSONObject().put("title", it.title).put("note", it.note).put("due", it.dueMillis)
                        .put("announced", it.announced).put("done", it.done))
                }
            })
            .put("notes", JSONArray().apply {
                db.notes().all().forEach { put(JSONObject().put("title", it.title).put("body", it.body).put("updated", it.updatedAt)) }
            }).toString(2)
    }

    suspend fun importBackup(json: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject(json)
            require(root.optString("app") == "speaking_clock")
            val s = AppSettings.fromJson(root.getJSONObject("settings"))
            store.update { s }
            root.optJSONArray("recipients")?.let { arr ->
                db.recipients().deleteAll()
                for (i in 0 until minOf(arr.length(), MAX_RECIPIENTS)) {
                    val o = arr.getJSONObject(i)
                    db.recipients().insert(Recipient(name = o.optString("name"), phone = SmsSender.normalize(o.optString("phone")),
                        enabled = o.optBoolean("enabled", true)))
                }
            }
            // Older backups have no tasks/notes: existing ones are then left untouched.
            root.optJSONArray("tasks")?.let { arr ->
                db.tasks().deleteAll()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.tasks().insert(TaskItem(title = o.optString("title"), note = o.optString("note"), dueMillis = o.optLong("due"),
                        announced = o.optBoolean("announced"), done = o.optBoolean("done")))
                }
            }
            root.optJSONArray("notes")?.let { arr ->
                db.notes().deleteAll()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.notes().insert(Note(title = o.optString("title"), body = o.optString("body"),
                        updatedAt = o.optLong("updated", System.currentTimeMillis())))
                }
            }
            Notifications.recreateUsageChannel(ctx)
            UsageMonitor.resetAndCheck(ctx)
            Rescheduler.all(ctx)
        }.isSuccess
    }

    companion object { const val MAX_RECIPIENTS = 5 }
}
