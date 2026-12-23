# S-Prime – Personal Speaking Clock & Safety Assistant (Android)

A lightweight, offline-first personal Android app: a speaking clock, spoken task reminders, a notepad,
Wi-Fi and battery announcements, a mobile-usage break reminder, an hourly location history with optional
SMS reports, storage cleanup and wrong-PIN security capture, all behind an app PIN.

Version 2.0 renamed the app from "Speaking Clock" to **S-Prime**. The package name
`com.shubham.speakingclock` is unchanged, so 2.0 installs over 1.0 and keeps the PIN, settings,
location history and recipients. The database moves from v1 to v3 via Room auto-migrations, which only add tables.

- **Kotlin + Jetpack Compose (Material 3), MVVM**, compileSdk/targetSdk **36**, minSdk 26 (Android 8.0)
- **Release APK ≈ 2.0 MB**, debug APK ≈ 12 MB
- **No Firebase, analytics, ads or Google Play Services** (location uses the platform `LocationManager`; on Android 12+ its built-in fused provider).
- **INTERNET permission:** added in 2.0 **only** for the local Wi-Fi file-share server (it needs a listening socket). The app opens a server solely when you tap Start on the Share screen and connects to nothing on its own — there is no analytics, no upload, no cloud. Before 2.0 the app had no INTERNET permission at all; if you don't want the share feature, that build still exists in git history.
- Dependencies: AndroidX core/activity/lifecycle, Compose (material3 + icons-core), Room, WorkManager. Nothing else.

## Build

Requirements (already set up on this machine): JDK 25, Android SDK at `C:\Android` (platform 36, build-tools 36.0.0).
No Android Studio needed.

```bat
gradlew.bat assembleDebug      :: app\build\outputs\apk\debug\app-debug.apk
gradlew.bat assembleRelease    :: app\build\outputs\apk\release\app-release.apk  (R8 + resource shrinking)
```

Toolchain: Gradle 9.9.3 (wrapper), Android Gradle Plugin 9.5.3 (built-in Kotlin), Kotlin 2.4.21, KSP 2.3.16,
Compose BOM 2026.03.01, Room 2.8.4, WorkManager 2.11.1.
Newer AndroidX releases require compileSdk 37, so versions are pinned to the last ones built for API 36.

**Signing:** the release build is signed with the debug key so it installs directly (fine for a personal sideloaded app).
For long-term use create your own keystore (`keytool -genkeypair -v -keystore my.jks -keyalg RSA -keysize 2048 -validity 10000 -alias me`)
and add a `signingConfigs` block in `app/build.gradle.kts`. Note: apps signed with different keys can't update each other — uninstall first.

## Install

1. Copy the APK to the phone and open it (allow "Install unknown apps" for your file manager), **or**
   `adb install -r app\build\outputs\apk\release\app-release.apk`
2. Open **S-Prime**, create your PIN (1–10 digits, leading zeros allowed) and a recovery question.
3. You land on **Permissions** — grant what you need (each card explains why):

| Permission | Needed for |
|---|---|
| Notifications | Break reminders, report notices, warnings |
| Alarms & reminders (exact alarms) | On-time announcements (auto-granted on Android 13+ via `USE_EXACT_ALARM`) |
| Usage access | Measuring active phone usage |
| Location (precise) + "Allow all the time" | Location history while the app is closed |
| Send SMS (optional) | "Send directly" report mode only |
| Ignore battery optimization (recommended) | Prevents Android from delaying alarms/work |
| Camera (optional) | Security capture on wrong PIN only |

**Permissions added in 2.0** (manifest): `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` (Wi-Fi events and name; normal
permissions), `FOREGROUND_SERVICE_SPECIAL_USE` (the Wi-Fi/battery monitor service on Android 14+), `CAMERA` (runtime,
optional), plus `<uses-feature>` camera/wifi `required=false`. A `<queries>` entry for launcher apps lets Device Cleanup
list app cache sizes (no `QUERY_ALL_PACKAGES`). Later 2.0 work added `RECEIVE_SMS`, `VIBRATE`, `ACCESS_NOTIFICATION_POLICY`,
`WRITE_SETTINGS`, `WRITE_SECURE_SETTINGS` (adb-only), `READ_PHONE_STATE` (SIM-change alert), `USE_FULL_SCREEN_INTENT`
(lost mode / fake call), device admin (force-lock only), and — for Wi-Fi sharing — `INTERNET` and `FOREGROUND_SERVICE_DATA_SYNC`.

On Xiaomi/Samsung/Oppo/Vivo also allow Autostart / "never sleeping" (see Settings › Permissions & battery).

## Features & how they work

**Speaking clock** – One exact `AlarmManager` alarm at a time (fixed request code → never duplicated). Slots are multiples of
the interval from midnight (5/10/15/30/60 min or custom), filtered by active hours (overnight ranges supported) and
optional "full hours only". Greetings (customisable, `{name}`) are spoken on full hours: morning 4–12, afternoon 12–17,
evening 17–21, night 21–4, e.g. *"Good afternoon, Shubham. Time is 2 o'clock."* / *"Time is 3:30 o'clock."*
Speech runs in a short-lived `mediaPlayback` foreground service (allowed from exact alarms); the TTS engine is created per
announcement and shut down afterwards. Skipped during phone calls; ducks music. Alarms more than 3 min late (e.g. after
a manual clock change) are not spoken but the schedule is re-computed.
Voice: language and specific voice are picked from voices **actually installed** on the device; Male/Female is chosen only
when the engine labels a voice's gender (many engines don't — the app says so and lets you preview/pick a voice).

**Mobile usage** – Reads `UsageStatsManager` events. Active time = some activity resumed **and** screen interactive; all apps
are merged into one timeline, so overlapping/split-screen time is counted once and screen-off time never counts. Counting
starts at the later of the last acknowledgement and the start of today's monitoring window. No background service: one alarm
is set for the earliest moment the limit could be reached. When reached: high-priority ongoing notification
(OK / Snooze 5 min / More…) + optional voice. It repeats every *N* minutes (only while the screen is on) until OK.
"More…" opens a small screen with snooze 5/10/15 min and "next reminder after…". The app cannot pause other apps — it
only reminds.

**Location history** – Interval ≥ 15 min: periodic `WorkManager` job (battery-friendly, may run a few minutes late).
Interval < 15 min: `location` foreground service with a persistent "Location tracking is active" notification and a Stop action.
Each sample tries fused → GPS → network with timeouts; a cached fix is accepted only if the system obtained it in the last
5 minutes. **If no real fix is obtained nothing is saved** and the reason is shown (permission, GPS off, no fix).
Stored in Room: date, time, latitude, longitude, accuracy, provider, Google Maps link. Near-identical fixes within 2 minutes
are stored once. Retention 7/30/90/365 days or forever; delete single rows, old rows, or everything. "View on map" opens
any map app (geo: URI) or the Maps link.

**SMS reports** – Up to 5 recipients (edit/delete/enable each). Daily report at a set time (before 6 AM → previous day;
more than 24 fixes are thinned to the first fix per hour), monthly date-wise summary on a set day/time (day 29–31 clamps to
month end). Titles support `{name}`, `{date}`, `{month}`, plus an optional note.
- Scheduled reports require the explicit **consent** switch (with a confirmation dialog) *and* enabled recipients.
- **Review in SMS app** (default): a notification opens your SMS app pre-filled; you press Send.
- **Send directly**: uses `SmsManager` (needs `SEND_SMS` + a SIM); every send posts a visible "report sent" notification and
  the per-recipient result (sent / no service / radio off…) is shown. `SEND_SMS` is fine for a sideloaded APK but is
  restricted on Google Play to default-SMS-handler apps — publish there only with compose mode.
- Test SMS, Preview and Send-now buttons. Each scheduled report is sent at most once per day; a daily report missed while the
  phone was off is sent on boot if within 6 hours.

**PIN lock** – PIN and recovery answer are hashed with PBKDF2-HMAC-SHA256 (random 16-byte salt, 120 000 iterations); the
record is then encrypted with AES-256-GCM using a non-exportable Android Keystore key. 5 wrong attempts → 30 s lockout,
doubling up to 30 min (shared by PIN and recovery answer). Locks when leaving the app (immediately or after 30 s – 15 min),
after in-app inactivity (1–10 min or never), on "Lock now", and whenever the app is closed. Recents thumbnail hidden
(Android 13+). Forgot PIN → answer the recovery question → set a new PIN. Last resort: clear app data. The PIN protects
only this app, not the phone. The break-reminder acknowledgement screen intentionally works without the PIN (it shows no data).

**Branding** – Name **S-Prime** (launcher label, lock screen, dashboard, drawer, notifications, Settings ›
Application Branding with logo and version). The logo comes from `F:\level44\Gemini_Generated_Image_676d069e6825b840.png`
(1024×1024 PNG; a copy is kept in `tools/logo_original.png`). `tools/make_icons.ps1` cuts the rounded tile out of its
white canvas without distorting it and writes the adaptive-icon foreground for mdpi–xxxhdpi (108–432 px; tile at
64/108 so the wordmark stays inside the safe zone), a navy gradient background, and `drawable-nodpi/sprime_logo.png`
for the dashboard. Splash: Android 12+ system splash (icon on navy); older versions show the logo as window background.

**Tasks & reminders** – Add tasks with a date and time, plus an optional note; they're listed by day. One exact alarm
is set for the earliest pending task. At that time S-Prime speaks *"Shubham, reminder: {task}."* (message editable)
and posts a notification. Each task is marked as reminded, so it is never repeated, including after reboots and
updates. A reminder missed while the phone was off is shown as a "missed" notification after boot, not spoken.
You can mark tasks done, edit, delete, or delete all completed.

**Notepad** – Simple notes (title + text) with search, stored in the local database behind the app PIN.

**Wi-Fi reminder** – `ConnectivityManager` network callbacks for the Wi-Fi transport, with no polling.
- A state is only announced after it has been stable for 4 s, and the last announced state is stored, so the same
  state is never announced twice. Restarts and reboots take the current state silently as a baseline.
- Options: connect and disconnect separately, say the network name, active hours, voice or notification-only, and
  custom messages (`{name}`, `{network}`).
- Android reveals the network name only with precise location "Allow all the time" and Location turned on.
  Otherwise it just says "Wi-Fi connected". Passwords are never read.

**Battery announcements** – A dynamic `ACTION_BATTERY_CHANGED` receiver; no polling.
- The low-battery threshold is 5–50% (default 10): *"Shubham, your battery is below 10%. Please connect your
  charger."* (`{name}`, `{threshold}`, `{level}`).
- Choose once per discharge cycle (re-armed when a charger is connected) or repeat at every further 1% drop.
- Optional: charging started, 50% and 80% while charging, fully charged, and a temperature warning at ≥ 45 °C
  (re-armed below 42 °C; hidden if the device doesn't report temperature).
- Silent hours: outside them the low warning becomes a silent notification and other events are skipped.
- Each event has a persisted "done" flag (`monitor/BatteryRules.kt`, pure logic), so nothing is repeated.

Wi-Fi and battery share **one** foreground service (`MonitorService`, type `specialUse`). It runs only while one of
them is enabled and shows a low-priority "S-Prime is listening for changes" notification. Android doesn't deliver
these events to closed apps, so a running process is needed. It is restarted on boot and after app updates.

**Device Cleanup / CLEAN DEVICE** – The dashboard button clears **S-Prime's own cache** and shows *"Cleanup completed.
Freed X MB."*. The cleanup page shows:
- available storage, S-Prime's cache, and all apps' cache (with Usage access)
- an estimate of recoverable space and the last cleanup
- the apps with the most cache (tap → App info › Clear cache)
- a shortcut to Android's storage manager
- "Temporary files you choose": the system picker, tick files, confirm, delete

Never possible (and never claimed): clearing other apps' caches or files, thumbnails or RAM. No root, hidden APIs or
all-files access. Nothing is deleted without your selection and confirmation.

**Security capture** – Every wrong PIN on S-Prime's lock screen is recorded with date, time and attempt number. If
enabled (with camera permission asked behind an explanation), from attempt 3, 5 or 10 onwards a single front-camera
photo is taken:
- It uses Camera2 directly, with no library. The camera is open for about 1.5 s, and Android's camera indicator shows.
- The photo is about 10 KB JPEG at 640×480 and quality 70, AES-GCM encrypted with an Android Keystore key, in private
  storage (`files/security`). It is never uploaded. The newest 30 are kept.
- If Android blocks the camera (app in background, device locked), the attempt is still recorded and a notification
  is shown instead.
- After the next successful unlock, a one-time review lists the attempts with "View photo", plus "Delete photos" or
  automatic deletion (setting).
- The Security page has the full history and **Test front camera**, which takes a test photo that is shown but not
  saved.
- This protects S-Prime only; it does not lock the phone.

**SMS remote commands** – From any phone send `<command> <security key>`, for example `torch on Blue77k`,
`turn on torch Blue77k`, `say Dinner is ready Blue77k` or `remind Call mom at 6:30 pm Blue77k`.
- **The key** is set in S-Prime › SMS Commands. It's stored only as a PBKDF2 hash and must have letters and digits
  (digit-only SMS can be held back by Android as possible one-time codes).
- **Safety rules:**
  - A wrong key gets no reply.
  - 5 wrong keys block that number for 30 minutes, with a notification.
  - "Only allowed numbers" is optional.
  - Ordinary SMS are ignored and never stored.
  - Every executed command is shown as a notification, logged in History, and optionally answered by SMS.
- **Customising:** every command has its own switch and editable words (comma-separated alternatives).

| Command (default words) | Needs |
|---|---|
| torch on / off (auto-off after N min, kept alive by a foreground service), ring (alarm at full volume, even on silent), stop, vibrate, say <text>, volume <0-100>, ringer normal / vibrate, status, remind <task> at <time> [tomorrow], help | SMS permissions only |
| where (real GPS fix → Maps link, never added to history) | Location "Allow all the time" |
| ringer silent, dnd on / off | Do Not Disturb access |
| lock | Device admin (lock-screen policy only) |
| call <number> / call me (places a normal, visible outgoing call via TelecomManager) | Call phone permission |
| lock <app> / unlock <app> (per-app lock) · applist (reply with installed app names) | Accessibility (for lock) |
| brightness <0-100>, rotate on / off | "Modify system settings" |
| gps on / off | One-time `adb shell pm grant com.shubham.speakingclock android.permission.WRITE_SECURE_SETTINGS` |

**Not possible** on unrooted Android: mobile data, Wi-Fi, hotspot, Bluetooth, airplane mode and NFC switching, plus remote
photos or recordings. Such SMS get an honest "Not possible" reply. S-Prime isn't the SMS app, so it can't delete
command messages, and the key stays visible in the inbox. Change it if someone may have seen it.

**Uninstall protection** – S-Prime › Security › Turn on protection activates a device admin with only the "lock screen"
policy. While it is active, Android refuses to uninstall S-Prime (`DELETE_FAILED_DEVICE_POLICY_MANAGER`).
- To uninstall, someone must first turn it off in Settings › Security › Device admin apps, which needs the phone
  unlocked. Android lets no app put its own password on that step.
- When protection is turned off, S-Prime notifies and SMSes your trusted number with the time and the last recorded
  location.
- A factory reset still removes everything. Use a strong screen lock plus Android's Theft protection and Find My Device.

**Permissions added for these features:** `RECEIVE_SMS`, `VIBRATE`, `ACCESS_NOTIFICATION_POLICY`, `WRITE_SETTINGS`
(special access), `WRITE_SECURE_SETTINGS` (only via adb), and device admin (`BIND_DEVICE_ADMIN` receiver,
`force-lock` only). `RECEIVE_SMS` is fine for this sideloaded APK; Google Play only allows it for default SMS apps.

**App Lock (per-app, accessibility)** – Lock chosen apps behind the S-Prime PIN. An **Accessibility service**
(`applock/AppLockService.kt`) reads only the foreground package name (no window content) and, when a locked app opens,
`LockGateActivity` covers it with the PIN pad; the correct PIN lets it through until you leave the app, then it re-locks
(immediately or after a grace period). Lock/unlock from the App Lock screen (a searchable app list) or by SMS
`lock youtube <key>` / `unlock youtube <key>`. Needs the **Accessibility** permission (and, recommended, "display over
other apps"); screen-off clears all unlocks. **Honest limits:** it works only while the Accessibility permission is on —
someone who can reach Settings can turn it off — and it does not make apps unremovable. For a child's phone, Google
Family Link is the stronger, OS-level control; App Lock is the best an installed app can do. Google Play bans accessibility
used this way, so this stays a sideloaded feature.

**Tap for full brightness** (Settings) – Tap the screen 5 times within 2 seconds, in any app or on the lit lock screen, and the
brightness goes to 100 %. Number of taps, time, brightness level, lock screen and "tap again to go back" are configurable; off by
default. Uses the same Accessibility service (a 1-pixel window that is told *that* the screen was touched, not where) and "Modify
system settings". Turns automatic brightness off. Fast taps in a game or a quickly typed lock-screen PIN can also trigger it.

**Profile & birthday** – On first run (after the PIN) S-Prime asks for your **first name, surname and date of birth**
(all editable later in Settings › Profile; DOB optional). The name — not a hard-coded "Shubham" — fills every `{name}`
placeholder in greetings, break/battery/Wi-Fi reminders and SMS reports, so anyone can use the app. `clock/BirthdayScheduler.kt`
sets one daily alarm; on your date of birth it speaks and notifies a greeting (*"Happy birthday, {name}!"*, `{name}`/`{age}`,
editable) once per year, at a time you choose. Handles Feb 29 (greets Mar 1 in non-leap years). Upgrades keep their existing
name and skip the first-run form.

**Local Wi-Fi share** – A built-in, dependency-free HTTP server (raw sockets, `share/ShareServer.kt`). The receiver needs
no app: they open `http://<phone-ip>:<port>` (shown big on the Share screen) in any browser on the same Wi-Fi and
download. It serves **only** the files you added to the share list — never the rest of the phone — and, when you enable
it, accepts uploads into a "Received" folder. Options: allow uploads, and an optional access code (gate page + cookie).
The server runs only between **Start** and **Stop**, inside a `dataSync` foreground service so transfers survive the
screen turning off, and stops when you leave. Plain HTTP on the LAN; data never leaves your local network. This is the
one feature that needs the `INTERNET` permission (any listening socket does); the app connects to nothing on its own.

**Media lock (vault)** – Move photos, videos or any files into S-Prime (`vault/Vault.kt`). Each is streamed through
AES-256-GCM (no full-file load, so large videos are fine) with an Android Keystore key, into private storage, viewable
only in the unlocked app. View images, export a file back out, then delete the originals yourself. Nothing is uploaded.

**Largest-files finder** – Device Cleanup › pick a folder (Storage Access Framework). S-Prime lists that folder's files
biggest-first; you tick and confirm to delete. Only the folder you chose is read; nothing else is touched.

**SIM-change alert** – `remote/SimGuard.kt` fingerprints the active SIM(s) from what a normal app may read (carrier,
operator, subscription id, last digits — Android reserves the ICCID for system apps). On boot and app resume it compares
with the authorised SIM; a change notifies and texts the trusted number the new carrier and last recorded location. A
swap to the **same** carrier may not be detected; the screen says so.

**Lost mode** – `remote/LostMode.kt`: locks the phone (device admin), rings loudly, shows a full-screen "if found,
call…" over the lock screen (dial button), and texts your location to the trusted number at a set interval. Started from
the app or by SMS `lost <key>`; ended by SMS `found <key>` or by entering your PIN. Survives reboot.

**SMS photo** – `photo <key>` / `photo back <key>` take one front/back photo via `CaptureActivity` (screen turns on,
Android's camera indicator shows — never hidden). Encrypted in private storage, viewable only in Safety. If Android
blocks the camera (locked/background), the attempt is recorded and a notification shown instead.

**Fake incoming call** – A realistic incoming-call screen (ringtone + vibrate, Accept/Decline) to leave an awkward
moment. Trigger now or after a delay from the Safety screen, or by SMS `fake call <key>`. Optional spoken line on answer.

**Caller name** (Speaking Clock page) – Speaks "Mom is calling" while the phone rings (contact name, number read out or
"Unknown number"; 1–5 times). Stops when the call is answered or declined. The ringtone is turned down meanwhile and put
back afterwards. Quiet on silent/vibrate/DND unless you choose otherwise. Needs Phone, Call log and Contacts.

**SOS button** (Safety) – A home-screen shortcut that needs no PIN: after a short countdown it texts all trusted numbers,
calls the first one, then texts the exact location from a foreground service. Turning it off greys out the pinned icon.

**Safe places** (Safety) – Any number of places, each with its own safe distance (1 km by default). An alarm checks the
location every 5–120 min; leaving (two readings in a row, allowing for GPS inaccuracy) or arriving sends one SMS to the
trusted numbers, and so does location being switched off. Needs precise location "Allow all the time" and Send SMS.

**Anti-theft alarm** (Safety) – Turned on by hand; unplugging the charger and/or moving the phone opens a PIN screen and rings
at full volume until the S-Prime PIN is entered. Sensitivity, delays and an optional SMS are configurable.

**Reliability** – `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `TIME_SET`, `TIMEZONE_CHANGED` and exact-alarm-permission changes
re-run an idempotent rescheduler. Revoked permissions are detected by background work and reported once by notification
(and on the dashboard / Permissions page). `allowBackup=false` and data-extraction rules keep data off cloud backups.

**Backup & restore** – Settings › Backup writes settings, recipients, tasks and notes to a JSON file you choose. It
never includes the PIN, location history or security photos. 1.0 backups still restore; tasks and notes are then kept.

### 2.0 feature testing report (Android 15 emulator, release/R8 build)

| Test | Result |
|---|---|
| Upgrade 1.0 → 2.0 over existing data (PIN 0012, location record, SMS recipient, consent) | Pass – same PIN unlocks, all data present, DB migrated 1→2→3 |
| Launcher icon, label "S-Prime", dashboard/drawer logo | Pass (verified in app drawer, circle mask) |
| Wi-Fi off/on → "Wi-Fi disconnected" / "Wi-Fi connected. Network: AndroidWifi." spoken once each | Pass – app in foreground, background and after reboot without opening |
| Wi-Fi state baseline on (re)start not re-announced | Pass |
| Low battery at threshold 10: levels 15→12→10→9→8→7 | Pass – spoken once at 9%, not repeated |
| Charger in → charging started, 50%, 80%, full, 46 °C (47 °C not repeated) | Pass – each once |
| Unplug again at 8% → low warning re-armed after charging | Pass |
| Task reminder at set date/time with app in background (clock moved forward) | Pass – spoken + notification |
| Notepad create/save | Pass |
| Camera permission prompt + Test front camera | Pass (emulated camera) |
| 3 wrong PINs → recorded; photo on attempt 3; review after unlock; view photo | Pass; file on disk is encrypted (no JPEG header) |
| CLEAN DEVICE → "Cleanup completed. Freed 3.07 MB." (3 MB test file in own cache) | Pass; file in /sdcard/Download untouched |
| Device Cleanup app cache list (Usage access) | Pass |
| Reboot → monitor service (BOOT_COMPLETED), clock alarm restored | Pass |
| SMS (emulator `adb emu sms send`): status, say, torch on/off, ring, stop, vibrate, volume, ringer, DND, remind, brightness, rotate, gps off/on, help, where, lock | Pass – all 17 executed and logged |
| "turn on wifi" → honest "Not possible" reply; plain "hello" ignored | Pass |
| Torch still on 15 s after the SMS (foreground service started under Android's SMS allowance) | Pass |
| Wrong key silent; 5 wrong keys → number blocked, later correct key ignored, notification | Pass |
| Uninstall while protected → `DELETE_FAILED_DEVICE_POLICY_MANAGER`; turn off → alert SMS sent; turn on via system screen | Pass |
| App Lock: enable + lock Clock; opening Clock shows "Unlock Clock" PIN gate; wrong PIN blocks, correct PIN opens it, leaving + reopening re-locks | Pass (accessibility service enabled) |
| First-run profile form (name/surname/DOB); name "Priya" flows to dashboard, drawer and `{name}` in battery/other alerts | Pass |
| Birthday "Test greeting" → GoogleTTS synthesised the greeting with the profile name | Pass (date-match gate is logic; same exact-alarm path as tasks, already proven to fire with the app closed) |
| Upgrade with the DB migrating 1→5 (auto-migrations only add tables) over existing PIN/location/recipient data | Pass |
| SMS lost/found, photo/photo back, fake call now & delayed, SIM alert fields | Pass (fake-call screen verified; SIM needs a real SIM swap, not on emulator) |
| Media lock: import file (streamed AES-GCM), list, export, remove | Pass (build + flow) |
| Largest files: pick folder, list by size, delete selected | Pass (build + flow) |
| Wi-Fi share: add file, Start → `http://ip:port`; browser downloads file (exact bytes + headers); 13 MB binary upload round-trip MD5-identical; access code gate blocks no/wrong code, allows correct; Stop closes the port | Pass (via adb port-forward) |
| SMS `applist <key>` replies with the installed app names; `lock youtube <key>` locks YouTube by name | Pass |
| SMS `call <number> <key>` places a real, visible outgoing call (in-call screen shown, telecom off-hook) | Pass |
| Daily report: in "Send directly" mode, sent automatically at the set time (clock advanced to 9 PM → SMS sent, rescheduled next day); compose mode now warns it only notifies | Pass |
| `assembleDebug`, `assembleRelease` (lint vital + R8) | Pass, no Kotlin warnings |

Not verified: a physical phone (only the emulator, with audio disabled — speech confirmed by TTS completion
callbacks), and a camera capture refused because the phone locked mid-attempt (the code path records the attempt
and notifies, but wasn't triggered in testing).

## Testing guide (on a phone)

1. **PIN** – first run: create `0012`, confirm, set recovery. Leave the app (Home) and return → locked. Enter `12` → rejected.
   "Forgot PIN?" → answer (any case) → new PIN. Security › Change PIN.
2. **Speaking clock** – Speaking Clock › 5 min interval. Lock the phone and wait for the next :x0/:x5 → announcement.
   Try "Speak now", Preview voices, speed/pitch.
3. **Restart recovery** – reboot the phone, don't open the app; the next announcement still happens. Home shows the next time.
4. **Usage** – grant Usage access, Mobile Usage › Custom limit 2 min, use the phone 2 min → notification + voice.
   Snooze 5 min → returns after 5 min. OK → counting restarts. Then set your real limit.
5. **Location** – grant location + "Allow all the time", enable, "Record now" → entry appears. Turn GPS off and "Record now" →
   failure reason shown, nothing saved. Set interval 5 min → persistent tracking notification appears.
6. **SMS** – add your own number, "Send test SMS" (compose mode opens Messages). Switch to Send directly + grant SMS → test
   again. Preview daily report. Enable consent + daily report at a time 2 minutes ahead → report notification.
7. **Size** – release APK ≈ 2.0 MB.
8. **Tasks** – Tasks & Reminders › Add task 2 minutes ahead, close the app → spoken + notification.
9. **Wi-Fi / battery** – enable on their pages, toggle Wi-Fi; unplug and let the battery fall below the threshold.
10. **Security capture** – enable, Lock now, enter a wrong PIN 3 times, unlock → review dialog with photo.

### What was verified here (Android 15 emulator, x86_64)

Build: `assembleDebug` and `assembleRelease` succeed with no warnings. On the emulator: PIN setup/confirm/leading zeros,
wrong-PIN counter, lock on restart, inactivity lock, Lock now, recovery + new 10-digit PIN; runtime permission flows
(notifications, location, "Allow all the time"); "Speak now" and alarm-driven announcements every 5 min **with the app
process killed**; announcements resumed after a **reboot** without opening the app (alarms + WorkManager job restored);
time-zone change rescheduling; usage reminder after 2 min of real use, voice, snooze, repeat-until-OK, OK reset; location fix
saved, history, map intent; direct test SMS and daily report (radio reported "sent"); compose intent opens Messages pre-filled;
release (R8) build smoke-tested. **Not yet verified on a physical phone** (no device was connected), and emulator audio was
disabled, so TTS was confirmed via its completion callback rather than by ear.
