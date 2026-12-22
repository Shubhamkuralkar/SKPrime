package com.shubham.speakingclock.applock

import android.content.Context
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.shubham.speakingclock.Graph

/**
 * Self-protection: shows the S-Prime PIN gate when someone opens S-Prime's own page inside the system
 * Settings app or the uninstaller (App info, the uninstall confirmation, the Device-admin description).
 * This stops a person who knows the phone's lock-screen PIN from force-stopping or uninstalling S-Prime,
 * or from turning off uninstall protection, without also knowing the S-Prime PIN.
 *
 * It only ever reads window content on these system screens (Settings / the package installer), and only
 * to find S-Prime's own package name there — it never inspects the content of ordinary apps.
 *
 * Honest limits: needs the Accessibility permission on; there is a brief moment before the gate appears;
 * Settings screens vary by manufacturer so detection is best-effort; and it is bypassed in Safe Mode
 * (where accessibility services are off) and by a factory reset.
 */
object SelfProtectGuard {
    private const val VERIFIED_MS = 45_000L
    private const val MAX_NODES = 600

    /** After a correct PIN, allow the owner a short window to act without being re-prompted each event. */
    @Volatile private var verifiedUntil = 0L

    fun enabled(c: Context): Boolean = Graph.settings(c).value.selfProtect

    fun markVerified() { verifiedUntil = SystemClock.elapsedRealtime() + VERIFIED_MS }
    fun isVerified(): Boolean = SystemClock.elapsedRealtime() < verifiedUntil
    fun reset() { verifiedUntil = 0L }

    /** System Settings / uninstaller packages — the only places this guard reads window content. */
    fun isSensitivePackage(pkg: String): Boolean =
        pkg == "com.android.settings" ||
            pkg.endsWith(".settings") ||
            pkg.contains("packageinstaller") ||
            pkg == "com.miui.securitycenter" ||
            pkg == "com.samsung.android.packageinstaller"

    /** True when the current Settings/installer window is showing S-Prime's own page. */
    fun shouldGuard(root: AccessibilityNodeInfo?, selfPackage: String): Boolean {
        if (isVerified() || root == null) return false
        return runCatching { containsSelf(root, selfPackage) }.getOrDefault(false)
    }

    /** Breadth-limited search for S-Prime's package name in the window's text / descriptions / ids. */
    private fun containsSelf(root: AccessibilityNodeInfo, selfPackage: String): Boolean {
        var seen = 0
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        while (stack.isNotEmpty() && seen < MAX_NODES) {
            val node = stack.removeLast() ?: continue
            seen++
            val hay = buildString {
                node.text?.let { append(it); append('\n') }
                node.contentDescription?.let { append(it); append('\n') }
                node.viewIdResourceName?.let { append(it) }
            }
            if (hay.contains(selfPackage)) return true
            for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it) }
        }
        return false
    }
}
