package com.shubham.speakingclock.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.shubham.speakingclock.applock.AppGuard
import com.shubham.speakingclock.data.AppSettings
import com.shubham.speakingclock.screen.Brightness
import com.shubham.speakingclock.ui.AppLock
import com.shubham.speakingclock.ui.AppViewModel
import com.shubham.speakingclock.ui.AppViewModel.Section
import com.shubham.speakingclock.ui.ClickRow
import com.shubham.speakingclock.ui.Hint
import com.shubham.speakingclock.ui.NumberDialog
import com.shubham.speakingclock.ui.Section
import com.shubham.speakingclock.ui.SwitchRow
import com.shubham.speakingclock.ui.WarningCard

@Composable
fun TapBrightnessSection(vm: AppViewModel) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsState()
    val perm by vm.permTick.collectAsState()
    var edit by remember { mutableStateOf("") }
    val set = { t: (AppSettings) -> AppSettings -> vm.update(Section.NONE, t) }

    Section("Tap for full brightness") {
        SwitchRow("Tap the screen ${s.tapBrightCount} times", s.tapBright, "Quick taps anywhere turn the brightness up") { v -> set { it.copy(tapBright = v) } }
        if (s.tapBright) {
            if (remember(perm) { !Brightness.allowed(ctx) }) WarningCard("Allow \"Modify system settings\", so S-Prime can change the brightness.", "Allow") {
                AppLock.allowExternalTrip()
                runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
            }
            if (remember(perm) { !AppGuard.isAccessibilityEnabled(ctx) }) WarningCard("Turn on \"S-Prime App Lock\" in Accessibility settings, " +
                "so S-Prime can notice taps outside its own screens.", "Open") {
                AppLock.allowExternalTrip(); runCatching { ctx.startActivity(AppGuard.accessibilitySettingsIntent()) }
            }
        }
        ClickRow("Number of taps", "${s.tapBrightCount}") { edit = "count" }
        ClickRow("Time for all taps", "${s.tapBrightSec} s") { edit = "sec" }
        ClickRow("Brightness", "${s.tapBrightLevel}%") { edit = "level" }
        SwitchRow("Also on the lock screen", s.tapBrightLockScreen, "The screen must be lit") { v -> set { it.copy(tapBrightLockScreen = v) } }
        SwitchRow("Tap again to go back", s.tapBrightToggle, "The same taps bring the old brightness back") { v -> set { it.copy(tapBrightToggle = v) } }
        Hint("Automatic brightness is turned off by this. S-Prime only learns that the screen was touched, not where. Typing on the keyboard " +
            "is ignored, but a quickly entered lock-screen PIN or fast taps in a game can count too; then choose more taps or less time.")
    }
    when (edit) {
        "count" -> NumberDialog("Number of taps", s.tapBrightCount, 3, 10, onDismiss = { edit = "" }) { v -> set { it.copy(tapBrightCount = v) }; edit = "" }
        "sec" -> NumberDialog("Seconds for all taps", s.tapBrightSec, 1, 5, onDismiss = { edit = "" }) { v -> set { it.copy(tapBrightSec = v) }; edit = "" }
        "level" -> NumberDialog("Brightness in %", s.tapBrightLevel, 10, 100, onDismiss = { edit = "" }) { v -> set { it.copy(tapBrightLevel = v) }; edit = "" }
    }
}
