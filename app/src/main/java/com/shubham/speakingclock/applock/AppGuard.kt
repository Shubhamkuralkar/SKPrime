package com.shubham.speakingclock.applock

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.data.AppSettings
import java.util.concurrent.ConcurrentHashMap

/**
 * Per-app lock state. The accessibility service (AppLockService) detects which app is in front and
 * asks here whether it should be blocked. An app the user unlocks (with the S-Prime PIN) stays open
 * while it is in the foreground; leaving it re-locks it (immediately, or after a grace period).
 *
 * Honest limits: this only blocks the apps the user lists, needs the Accessibility permission, and a
 * determined user can turn that permission off in Settings. It does not make any app unremovable.
 */
object AppGuard {
    /** package -> moment the unlock expires (MAX while the app is on screen). Absent = locked. */
    private val unlocked = ConcurrentHashMap<String, Long>()
    @Volatile private var foreground = ""

    fun lockedSet(s: AppSettings): Set<String> =
        s.lockedPackages.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    fun isAppLocked(context: Context, pkg: String): Boolean {
        val s = Graph.settings(context).value
        if (!s.appLockEnabled || pkg !in lockedSet(s)) return false
        val until = unlocked[pkg] ?: return true
        if (until != Long.MAX_VALUE && SystemClock.elapsedRealtime() > until) { unlocked.remove(pkg); return true }
        return false
    }

    fun markUnlocked(pkg: String) { unlocked[pkg] = Long.MAX_VALUE }

    /** Called by the service when the foreground app changes, so leaving an app re-locks it. */
    fun onForeground(context: Context, pkg: String) {
        if (pkg == foreground) return
        val left = foreground
        foreground = pkg
        if (left.isEmpty()) return
        val grace = Graph.settings(context).value.appLockGraceSec
        if (grace <= 0) unlocked.remove(left)
        else unlocked[left]?.let { if (it == Long.MAX_VALUE) unlocked[left] = SystemClock.elapsedRealtime() + grace * 1000L }
    }

    /** Screen off clears every unlock, so each app asks for the PIN again next time. */
    fun clearAll() { unlocked.clear(); foreground = "" }

    fun isAccessibilityEnabled(c: Context): Boolean {
        val svc = ComponentName(c, AppLockService::class.java)
        val list = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return list.split(':').any { it.equals(svc.flattenToString(), true) || it.equals(svc.flattenToShortString(), true) }
    }

    fun accessibilitySettingsIntent() = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Launchable, user-facing apps (excludes S-Prime itself), as (package, label), sorted by label. */
    fun installedApps(c: Context): List<Pair<String, String>> {
        val pm = c.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.applicationInfo }
            .filter { it.packageName != c.packageName }
            .distinctBy { it.packageName }
            .map { it.packageName to pm.getApplicationLabel(it).toString() }
            .sortedBy { it.second.lowercase() }
    }

    fun labelFor(c: Context, pkg: String): String =
        runCatching { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)

    /** Resolves a spoken/typed app name (e.g. "youtube") to an installed package. */
    fun resolvePackage(c: Context, name: String): String? {
        val q = name.trim().lowercase()
        if (q.isBlank()) return null
        val apps = installedApps(c)
        return apps.firstOrNull { it.second.equals(q, true) }?.first
            ?: apps.firstOrNull { it.second.lowercase().replace(" ", "").contains(q.replace(" ", "")) }?.first
            ?: apps.firstOrNull { it.first.contains(q) }?.first
    }

    fun setLocked(context: Context, pkg: String, locked: Boolean) {
        Graph.settings(context).update { s ->
            val set = lockedSet(s).toMutableSet()
            if (locked) set.add(pkg) else set.remove(pkg)
            s.copy(lockedPackages = set.joinToString(","), appLockEnabled = if (locked) true else s.appLockEnabled)
        }
        if (!locked) unlocked.remove(pkg)
    }
}
