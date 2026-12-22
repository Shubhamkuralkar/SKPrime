package com.shubham.speakingclock.ui

import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Phone
import com.shubham.speakingclock.ui.screens.CommandsScreen
import com.shubham.speakingclock.ui.screens.NotesScreen
import com.shubham.speakingclock.ui.screens.TasksScreen
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import com.shubham.speakingclock.Graph
import com.shubham.speakingclock.R
import com.shubham.speakingclock.data.FailedAttempt
import com.shubham.speakingclock.security.PinManager
import com.shubham.speakingclock.ui.screens.AppLockScreen
import com.shubham.speakingclock.ui.screens.AttemptRow
import com.shubham.speakingclock.ui.screens.BatteryScreen
import com.shubham.speakingclock.ui.screens.CleanupScreen
import com.shubham.speakingclock.ui.screens.ClockScreen
import com.shubham.speakingclock.ui.screens.HomeScreen
import com.shubham.speakingclock.ui.screens.PhotoDialog
import com.shubham.speakingclock.ui.screens.SafetyScreen
import com.shubham.speakingclock.ui.screens.ShareScreen
import com.shubham.speakingclock.ui.screens.VaultScreen
import com.shubham.speakingclock.ui.screens.WifiScreen
import com.shubham.speakingclock.ui.screens.LocationScreen
import com.shubham.speakingclock.ui.screens.PermissionsScreen
import com.shubham.speakingclock.ui.screens.SecurityScreen
import com.shubham.speakingclock.ui.screens.SettingsScreen
import com.shubham.speakingclock.ui.screens.SmsScreen
import com.shubham.speakingclock.ui.screens.UsageScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [basic] screens stay visible in "simple mode"; everything else is hidden until it is turned off. */
enum class Screen(val key: String, val title: String, val icon: ImageVector, val basic: Boolean = false) {
    HOME("home", "Home", Icons.Filled.Home, basic = true),
    CLOCK("clock", "Speaking Clock", Icons.Filled.Notifications, basic = true),
    TASKS("tasks", "Tasks & Reminders", Icons.Filled.CheckCircle, basic = true),
    NOTES("notes", "Notepad", Icons.Filled.Edit, basic = true),
    USAGE("usage", "Mobile Usage", Icons.Filled.DateRange),
    LOCATION("location", "Location History", Icons.Filled.LocationOn),
    SMS("sms", "SMS Reports", Icons.Filled.Email),
    WIFI("wifi", "Wi-Fi Reminder", Icons.Filled.Share),
    BATTERY("battery", "Battery Announcements", Icons.Filled.Warning),
    CLEANUP("cleanup", "Device Storage", Icons.Filled.Delete, basic = true),
    VAULT("vault", "Media Lock", Icons.Filled.Lock),
    SHARE("share", "Wi-Fi Share", Icons.Filled.Share),
    COMMANDS("commands", "SMS Commands", Icons.Filled.Phone),
    SAFETY("safety", "Safety & Anti-theft", Icons.Filled.Warning),
    APP_LOCK("applock", "App Lock", Icons.Filled.Lock),
    SECURITY("security", "Security", Icons.Filled.Lock),
    SETTINGS("settings", "Settings", Icons.Filled.Settings),
    PERMISSIONS("permissions", "Permissions", Icons.Filled.Info);

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } }
}

@Composable
fun AppRoot(vm: AppViewModel, startScreen: String?) {
    val ctx = LocalContext.current
    val pm = remember { Graph.pin(ctx) }
    var pinState by remember { mutableStateOf(pm.state()) }
    // First run only (new PIN just created): collect the profile once. Upgrades already have a profile.
    var needProfile by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsState()

    // Unlocking the app with the PIN proves the owner has it, so lost mode ends.
    LaunchedEffect(AppLock.unlocked) {
        if (AppLock.unlocked && com.shubham.speakingclock.remote.LostMode.isActive(ctx)) {
            com.shubham.speakingclock.remote.LostMode.stop(ctx)
        }
        // The same PIN also silences an anti-theft alarm that has gone off.
        if (AppLock.unlocked && com.shubham.speakingclock.remote.AntiTheft.reason(ctx).isNotEmpty())
            com.shubham.speakingclock.remote.AntiTheft.stop(ctx)
    }

    // In-app inactivity lock.
    LaunchedEffect(AppLock.unlocked, settings.idleLockMin) {
        while (AppLock.unlocked && settings.idleLockMin > 0) {
            delay(10_000)
            if (SystemClock.elapsedRealtime() - AppLock.lastInteraction > settings.idleLockMin * 60_000L) AppLock.unlocked = false
        }
    }

    val msg by vm.message.collectAsState()
    LaunchedEffect(msg) {
        msg?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show(); vm.consumeMessage() }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when {
            pinState == PinManager.State.NOT_SET -> PinSetupFlow { pin, q, a ->
                scope.launch {
                    withContext(Dispatchers.Default) { pm.setPin(pin, q, a) }
                    AppLock.unlocked = true
                    needProfile = true
                    pinState = PinManager.State.SET
                }
            }
            !AppLock.unlocked -> UnlockScreen { AppLock.unlocked = true }
            needProfile -> ProfileSetup(
                initialFirst = settings.userName.takeIf { it != "Friend" }.orEmpty(),
                onSkip = { vm.saveProfile(settings.userName, settings.userSurname, settings.dobMillis); needProfile = false }) { first, surname, dob ->
                vm.saveProfile(first, surname, dob); needProfile = false
            }
            else -> MainScaffold(vm, Screen.of(startScreen) ?: if (pinState == PinManager.State.SET && justCreated(vm)) Screen.PERMISSIONS else Screen.HOME)
        }
    }
}

/** After the very first PIN setup, start on the permissions page. */
private fun justCreated(vm: AppViewModel): Boolean {
    val rt = vm.runtime
    if (rt.bool("onboarded")) return false
    rt.edit { putBoolean("onboarded", true) }
    return true
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(vm: AppViewModel, initial: Screen) {
    val ctx = LocalContext.current
    var current by rememberSaveable { mutableStateOf(initial.key) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val go: (Screen) -> Unit = { current = it.key; scope.launch { drawer.close() } }

    // "Simple mode" ALWAYS starts on when the app launches (and after every re-unlock): the app looks
    // like a plain clock/notes app, showing only the basic screens. Revealing the rest is held in memory
    // only and is never saved, so closing and reopening the app hides everything again until the 3-tap
    // gesture on the title bar is repeated.
    var simple by remember { mutableStateOf(true) }
    var titleTaps by remember { mutableStateOf(0) }
    var lastTitleTap by remember { mutableStateOf(0L) }
    val toggleSimple = {
        val now = SystemClock.elapsedRealtime()
        titleTaps = if (now - lastTitleTap < 1500) titleTaps + 1 else 1
        lastTitleTap = now
        if (titleTaps >= 3) {
            titleTaps = 0
            simple = !simple
            if (simple && Screen.of(current)?.basic != true) current = Screen.HOME.key
            Toast.makeText(ctx, if (simple) "Extra features hidden" else "Extra features shown", Toast.LENGTH_SHORT).show()
        }
    }
    // While hidden, a non-basic screen (e.g. one restored after the app was killed) falls back to Home.
    val screen = (Screen.of(current) ?: Screen.HOME).let { if (simple && !it.basic) Screen.HOME else it }

    BackHandler(enabled = drawer.isOpen || screen != Screen.HOME) {
        if (drawer.isOpen) scope.launch { drawer.close() } else current = Screen.HOME.key
    }

    // After a successful unlock: show wrong-PIN attempts made since the previous unlock, once.
    var unseen by remember { mutableStateOf<List<FailedAttempt>>(emptyList()) }
    LaunchedEffect(Unit) { unseen = vm.unseenAttempts() }
    if (unseen.isNotEmpty()) IntruderReport(vm, unseen) { unseen = emptyList() }

    ModalNavigationDrawer(drawerState = drawer, drawerContent = {
        ModalDrawerSheet {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(16.dp))
                Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.sprime_logo), "S-Prime logo", Modifier.size(40.dp))
                    Text("S-Prime", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Text(vm.settings.collectAsState().value.userName, Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Screen.entries.filter { !simple || it.basic }.forEach { s ->
                    NavigationDrawerItem(
                        label = { Text(s.title) }, icon = { Icon(s.icon, null) },
                        selected = s == screen, onClick = { go(s) },
                        modifier = Modifier.padding(horizontal = 12.dp))
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }) {
        Scaffold(topBar = {
            TopAppBar(title = {
                // Secret gesture: 3 quick taps on the title toggle simple mode (no ripple, no on-screen hint).
                Text(screen.title, Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { toggleSimple() })
            }, navigationIcon = {
                IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, "Menu") }
            }, actions = {
                IconButton(onClick = { AppLock.unlocked = false }) { Icon(Icons.Filled.Lock, "Lock now") }
            })
        }) { pad ->
            Column(Modifier.padding(pad).fillMaxSize()) {
                when (screen) {
                    Screen.HOME -> HomeScreen(vm, go, simple)
                    Screen.CLOCK -> ClockScreen(vm)
                    Screen.TASKS -> TasksScreen(vm)
                    Screen.NOTES -> NotesScreen(vm)
                    Screen.USAGE -> UsageScreen(vm, go)
                    Screen.LOCATION -> LocationScreen(vm, go)
                    Screen.SMS -> SmsScreen(vm, go)
                    Screen.WIFI -> WifiScreen(vm, go)
                    Screen.BATTERY -> BatteryScreen(vm)
                    Screen.CLEANUP -> CleanupScreen(vm, go)
                    Screen.VAULT -> VaultScreen(vm)
                    Screen.SHARE -> ShareScreen(vm)
                    Screen.APP_LOCK -> AppLockScreen(vm)
                    Screen.COMMANDS -> CommandsScreen(vm)
                    Screen.SAFETY -> SafetyScreen(vm, go)
                    Screen.SECURITY -> SecurityScreen(vm)
                    Screen.SETTINGS -> SettingsScreen(vm, go)
                    Screen.PERMISSIONS -> PermissionsScreen(vm)
                }
            }
        }
    }
}

@Composable
private fun IntruderReport(vm: AppViewModel, attempts: List<FailedAttempt>, onClose: () -> Unit) {
    val s by vm.settings.collectAsState()
    val scope = rememberCoroutineScope()
    var viewing by remember { mutableStateOf<Bitmap?>(null) }
    val photos = attempts.count { it.photoFile != null }
    val close = { delete: Boolean -> vm.markAttemptsSeen(delete); onClose() }
    AlertDialog(onDismissRequest = {}, title = { Text("${attempts.size} wrong PIN attempt(s)") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Since you last unlocked S-Prime:", style = MaterialTheme.typography.bodyMedium)
                attempts.forEach { a -> AttemptRow(a) { name -> scope.launch { viewing = vm.loadPhoto(name) } } }
                if (photos > 0 && s.captureAutoDelete) Hint("These photos will be deleted when you close this (your setting).")
            }
        },
        confirmButton = { TextButton(onClick = { close(s.captureAutoDelete) }) { Text("OK") } },
        dismissButton = { if (photos > 0 && !s.captureAutoDelete) TextButton(onClick = { close(true) }) { Text("Delete photos") } })
    viewing?.let { bmp -> PhotoDialog("Captured photo", bmp, null) { viewing = null } }
}

/** Standard scrolling page body used by every screen. */
@Composable
fun Page(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(PaddingValues(16.dp)),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        content()
        Spacer(Modifier.height(24.dp))
    }
}
