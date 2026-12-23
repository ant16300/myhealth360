package ru.health360.app

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.temporal.ChronoUnit
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.core.content.pm.PackageInfoCompat
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.health360.app.data.*
import ru.health360.app.ai.LabPhotoScreen
import ru.health360.app.health.HealthConnectCard
import com.google.gson.Gson
import ru.health360.app.data.BackupCodec
import ru.health360.app.updates.UpdateChecker
import androidx.compose.ui.text.input.PasswordVisualTransformation
import ru.health360.app.reminders.ReminderScheduler
import ru.health360.app.reminders.ReminderRoute
import ru.health360.app.reminders.MedicationAlarm
import ru.health360.app.reminders.MedicalEvents
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Bg: Color @Composable get() = MaterialTheme.colorScheme.background
private val Panel: Color @Composable get() = MaterialTheme.colorScheme.surface
private val PanelRaised: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
private val Mint: Color @Composable get() = MaterialTheme.colorScheme.primary
private val Sky: Color @Composable get() = MaterialTheme.colorScheme.secondary
private val Muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

class MainActivity : ComponentActivity() {
    private var requestedReminderId by mutableLongStateOf(0L)
    private var requestedReminderOccurrence by mutableLongStateOf(0L)
    private var requestedMedicationOccurrence by mutableLongStateOf(0L)

    private fun readReminderIntent(intent: Intent?) {
        if (intent?.action == ReminderRoute.OPEN_ACTION) {
            requestedReminderOccurrence = intent.getLongExtra(ReminderRoute.EXTRA_OCCURRENCE, 0L).coerceAtLeast(0L)
            requestedReminderId = intent.getLongExtra(ReminderRoute.EXTRA_ID, 0L).coerceAtLeast(0L)
        } else if (intent?.action == MedicationAlarm.OPEN) {
            requestedMedicationOccurrence = intent.getLongExtra(MedicationAlarm.OCCURRENCE, 0L).coerceAtLeast(0L)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readReminderIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong("pending_reminder_id", requestedReminderId)
        outState.putLong("pending_reminder_occurrence", requestedReminderOccurrence)
        outState.putLong("pending_medication_occurrence", requestedMedicationOccurrence)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readReminderIntent(intent)
        else {
            requestedReminderId = savedInstanceState.getLong("pending_reminder_id", 0L)
            requestedReminderOccurrence = savedInstanceState.getLong("pending_reminder_occurrence", 0L)
            requestedMedicationOccurrence = savedInstanceState.getLong("pending_medication_occurrence", 0L)
        }
        // Discard the experimental lock settings; opening the diary never requires app authentication.
        getSharedPreferences("privacy_options", MODE_PRIVATE).edit().clear().apply()
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val prefs = remember { getSharedPreferences("appearance", MODE_PRIVATE) }
            var appearance by remember { mutableStateOf(prefs.getString("mode", "system") ?: "system") }
            val systemDark = isSystemInDarkTheme()
            val dark = when (appearance) { "light" -> false; "dark" -> true; else -> systemDark }
            val scheme = if (dark) healthDarkColors else healthLightColors
            SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    // Some API 35 system navigation bars retain the device-theme icon tint
                    // even when an app overrides its theme. Match the system strip on that API.
                    isAppearanceLightNavigationBars = if (android.os.Build.VERSION.SDK_INT == 35) !systemDark else !dark
                }
                if (android.os.Build.VERSION.SDK_INT >= 35) {
                    // Android 15 draws the system navigation over app content.
                    // NavigationBar already paints its surface and consumes bottom insets.
                    // Avoid the platform's dark scrim behind dark icons in light mode.
                    window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(scheme.surface.toArgb()))
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                    window.isNavigationBarContrastEnforced = false
                } else {
                    window.statusBarColor = scheme.background.toArgb()
                    window.navigationBarColor = scheme.surface.toArgb()
                }
            }
            MaterialTheme(colorScheme = scheme, shapes = healthShapes) {
                var dao by remember { mutableStateOf<HealthDao?>(null) }
                var failed by remember { mutableStateOf(false) }
                var retry by remember { mutableIntStateOf(0) }
                LaunchedEffect(retry) {
                    failed = false
                    try { dao = withContext(Dispatchers.IO) { HealthDatabase.get(applicationContext).dao() } }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { failed = true }
                }
                val ready = dao
                Box(Modifier.fillMaxSize()) {
                if (ready != null) HealthApp(ready, appearance, onAppearance = { appearance = it; prefs.edit().putString("mode", it).apply() },
                    reminderRequest = requestedReminderId, reminderOccurrence = requestedReminderOccurrence,
                    onReminderConsumed = { requestedReminderId = 0L; requestedReminderOccurrence = 0L },
                    medicationRequest = requestedMedicationOccurrence, onMedicationConsumed = { requestedMedicationOccurrence = 0L })
                else Surface(modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        if (failed) {
                            Text("Не удалось открыть дневник. Не удаляйте приложение: сохранённые данные могут быть нужны для восстановления.")
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { retry++ }) { Text("Повторить") }
                        } else {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(12.dp))
                            Text("Подготовка дневника")
                        }
                    }
                }
                // Only protect the three-button system navigation strip, not app navigation,
                // gesture navigation, or content. Keep its tint readable when themes differ.
                if (android.os.Build.VERSION.SDK_INT == 35) {
                    val systemNavigationSurface = if (systemDark) healthDarkColors.surface else healthLightColors.surface
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .windowInsetsBottomHeight(WindowInsets.tappableElement)
                        .background(systemNavigationSurface))
                }
                }
            }
        }
    }
}

@Composable private fun HealthApp(dao: HealthDao, appearance: String, onAppearance: (String) -> Unit,
    reminderRequest: Long, reminderOccurrence: Long, onReminderConsumed: () -> Unit, medicationRequest: Long, onMedicationConsumed: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var permissionSection by remember { mutableIntStateOf(-1) }
    fun navigateTo(destination: Int) { permissionSection = destination; tab = destination }
    var requestedMeasurement by rememberSaveable { mutableStateOf<String?>(null) }
    var genericReminderId by rememberSaveable { mutableLongStateOf(0L) }
    var requestedMeasurementId by rememberSaveable { mutableLongStateOf(0L) }
    var activeReminderOccurrence by rememberSaveable { mutableLongStateOf(0L) }
    var medicationOccurrence by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(reminderRequest, reminderOccurrence, requestedMeasurement, genericReminderId, medicationOccurrence) {
        if (reminderRequest <= 0L || medicationOccurrence > 0L) return@LaunchedEffect
        permissionSection = -1
        // Keep a different incoming event pending until the current dialog is closed.
        if (requestedMeasurement != null || genericReminderId > 0L) {
            if ((reminderRequest == requestedMeasurementId || reminderRequest == genericReminderId) &&
                reminderOccurrence == activeReminderOccurrence) onReminderConsumed()
            return@LaunchedEffect
        }
        val reminder = try { dao.reminderById(reminderRequest) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { null }
        // The database lookup can suspend while a medication event opens.
        if (medicationOccurrence > 0L) return@LaunchedEffect
        if (reminder != null && reminder.enabled && (reminderOccurrence == 0L ||
            (ru.health360.app.reminders.ReminderDates.isCurrentOccurrence(java.time.ZonedDateTime.now(), reminder, reminderOccurrence) &&
                !ru.health360.app.reminders.ReminderDates.isHandled(reminder, reminderOccurrence)))) {
            val action = ReminderRoute.action(reminder)
            val measurement = ReminderRoute.measurementType(action)
            when {
                measurement != null -> {
                    // A second tap on the same reminder does not discard an unfinished form.
                    if (requestedMeasurement == null) {
                        requestedMeasurement = measurement
                        requestedMeasurementId = reminder.id
                        activeReminderOccurrence = reminderOccurrence
                        tab = 1
                    }
                }
                action == ReminderRoute.MEDICINES -> { if (requestedMeasurement == null) tab = 2 }
                else -> { if (requestedMeasurement == null) { tab = 3; genericReminderId = reminder.id; activeReminderOccurrence = reminderOccurrence } }
            }
        }
        onReminderConsumed()
    }
    val scope = rememberCoroutineScope()
    val measurements by dao.measurements().collectAsStateWithLifecycle(emptyList())
    val medicines by dao.medicines().collectAsStateWithLifecycle(emptyList())
    val reminders by dao.reminders().collectAsStateWithLifecycle(emptyList())
    val intakes by dao.intakes().collectAsStateWithLifecycle(emptyList())
    val documents by dao.documents().collectAsStateWithLifecycle(emptyList())
    val context = androidx.compose.ui.platform.LocalContext.current
    var medicationEventBusy by remember { mutableStateOf(false) }
    var medicationEventFailed by remember { mutableStateOf(false) }
    LaunchedEffect(medicationRequest, requestedMeasurement, genericReminderId, medicationOccurrence, medicationEventBusy) {
        if (medicationRequest <= 0L || requestedMeasurement != null || genericReminderId > 0L || medicationEventBusy) return@LaunchedEffect
        permissionSection = -1
        if (medicationOccurrence > 0L) {
            // Repeated taps on the active event are harmless; a different event stays pending.
            if (medicationOccurrence == medicationRequest) onMedicationConsumed()
            return@LaunchedEffect
        }
        val now=System.currentTimeMillis()
        if(medicationRequest<=now && now-medicationRequest<=24*60*60_000L) {
            val current = dao.exportMedicines()
            if (requestedMeasurement != null || genericReminderId > 0L || medicationOccurrence > 0L) return@LaunchedEffect
            if(MedicationEvents.at(current,medicationRequest,java.time.ZoneId.systemDefault()).entries.isNotEmpty()){
                medicationOccurrence=medicationRequest
                medicationEventFailed=false
                tab=2
            } else Toast.makeText(context,"Это напоминание больше не действует",Toast.LENGTH_SHORT).show()
        }
        onMedicationConsumed()
    }
    val packageInfo = remember { context.packageManager.getPackageInfo(context.packageName, 0) }
    val legacyModelPrefs = remember { context.getSharedPreferences("legacy_model_notice", android.content.Context.MODE_PRIVATE) }
    var legacyModelBytes by remember { mutableStateOf<Long?>(null) }
    var legacyModelOffer by remember { mutableStateOf(false) }
    var legacyModelRemoving by remember { mutableStateOf(false) }
    var legacyModelError by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        legacyModelBytes = withContext(Dispatchers.IO) { LegacyModelStorage.size(context.filesDir) }
        legacyModelOffer = legacyModelBytes != null && !legacyModelPrefs.getBoolean("seen", false)
    }
    var pendingImportBackup by remember { mutableStateOf<BackupPayload?>(null) }
    val updatePrefs = remember { context.getSharedPreferences("release_check", android.content.Context.MODE_PRIVATE) }
    var updateEnabled by remember { mutableStateOf(updatePrefs.getBoolean("enabled", true)) }
    val currentVersion = packageInfo.versionName.orEmpty()
    var updateTag by remember { mutableStateOf(updatePrefs.getString("latest", null)?.takeIf { UpdateChecker.isNewer(it, currentVersion) }) }
    var updateStatus by remember { mutableStateOf("") }
    var checkingUpdate by remember { mutableStateOf(false) }
    suspend fun checkRelease(manual: Boolean) {
        if (checkingUpdate) return
        val now = System.currentTimeMillis()
        if (!manual && !UpdateChecker.due(now, updatePrefs.getLong("last_check", 0))) return
        checkingUpdate = true
        // Rate-limit automatic checks even when the network is unavailable.
        updatePrefs.edit().putLong("last_check", now).apply()
        try {
            val tag = UpdateChecker.latest()
            updatePrefs.edit().putString("latest", tag).apply()
            updateTag = tag.takeIf { UpdateChecker.isNewer(it, currentVersion) }
            updateStatus = if (updateTag != null) "Доступна версия $tag" else "Новой стабильной версии нет"
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { updateStatus = "Не удалось проверить обновления. Попробуйте позже." }
        finally { checkingUpdate = false }
    }
    LaunchedEffect(Unit) { StreamArchive.removeAbandonedStaging(context) }
    LaunchedEffect(updateEnabled) { if (updateEnabled) checkRelease(false) }
    val alarmPlan = remember(reminders) { ru.health360.app.reminders.ReminderDates.alarmPlan(reminders) }
    fun exactAllowed(): Boolean = android.os.Build.VERSION.SDK_INT < 31 ||
        (context.getSystemService(android.content.Context.ALARM_SERVICE) as android.app.AlarmManager).canScheduleExactAlarms()
    var exactReminders by remember { mutableStateOf(exactAllowed()) }
    LaunchedEffect(alarmPlan, exactReminders) { ReminderScheduler.scheduleAll(context, reminders) }
    LaunchedEffect(medicines, exactReminders) {
        withContext(Dispatchers.IO) { MedicationAlarm.reschedule(context, dao.exportMedicines()) }
    }
    val requestExactReminders: () -> Unit = {
        if (android.os.Build.VERSION.SDK_INT >= 31 && !exactAllowed()) {
            runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:" + context.packageName))) }
                .onFailure { Toast.makeText(context, "Разрешите точные будильники в настройках Android", Toast.LENGTH_LONG).show() }
        }
    }
    var notificationsEnabled by remember { mutableStateOf(ReminderScheduler.notificationsAvailable(context)) }
    var medicationNotificationsEnabled by remember { mutableStateOf(MedicationAlarm.notificationsAvailable(context)) }
    val notificationPrefs = remember { context.getSharedPreferences("notification_options", android.content.Context.MODE_PRIVATE) }
    var permissionOffer by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionMedicine by rememberSaveable { mutableStateOf(false) }
    fun notificationsAllowed(medicine: Boolean) = if (medicine) MedicationAlarm.notificationsAvailable(context)
        else ReminderScheduler.notificationsAvailable(context)
    fun refreshReminderPermissions() {
        notificationsEnabled = ReminderScheduler.notificationsAvailable(context)
        medicationNotificationsEnabled = MedicationAlarm.notificationsAvailable(context)
        exactReminders = exactAllowed()
    }
    fun offerExactIfNeeded() {
        if (notificationsAllowed(permissionMedicine) && !exactAllowed() &&
            !notificationPrefs.getBoolean("auto_exact_offered_21", false)) {
            notificationPrefs.edit().putBoolean("auto_exact_offered_21", true).apply()
            permissionOffer = "exact"
        }
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refreshReminderPermissions()
        if (granted) offerExactIfNeeded()
    }
    val notificationSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refreshReminderPermissions()
        offerExactIfNeeded()
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) refreshReminderPermissions()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    fun openNotificationSettings(medicine: Boolean) {
        permissionMedicine = medicine
        val appAllowed = androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
        val channel = if (medicine) MedicationAlarm.CHANNEL else ReminderScheduler.CHANNEL
        val intent = if (appAllowed && !notificationsAllowed(medicine))
            Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, channel)
        else Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
        runCatching { notificationSettings.launch(intent) }.onFailure {
            Toast.makeText(context, "Разрешите уведомления в настройках Android", Toast.LENGTH_LONG).show()
        }
    }
    fun requestNotificationsFor(medicine: Boolean, automatic: Boolean) {
        permissionMedicine = medicine
        if (notificationsAllowed(medicine)) { offerExactIfNeeded(); return }
        val needsPermission = android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        val rationale = (context as? android.app.Activity)?.let {
            androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(it, android.Manifest.permission.POST_NOTIFICATIONS)
        } == true
        if (needsPermission && (!notificationPrefs.getBoolean("asked", false) || rationale)) {
            notificationPrefs.edit().putBoolean("asked", true).apply()
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else if (automatic) {
            permissionOffer = "notifications"
        } else {
            openNotificationSettings(medicine)
        }
    }
    fun offerReminderPermissions(medicine: Boolean) {
        if (permissionOffer != null) return
        permissionMedicine = medicine
        if (!notificationsAllowed(medicine)) {
            val key = if (medicine) "auto_med_notification_offered_21" else "auto_notification_offered_21"
            if (!notificationPrefs.getBoolean(key, false)) {
                notificationPrefs.edit().putBoolean(key, true).apply()
                // If the app-wide permission was already refused, explain rather than
                // opening another system prompt without an explicit user action.
                if (notificationPrefs.getBoolean("asked", false)) permissionOffer = "notifications"
                else requestNotificationsFor(medicine, automatic = true)
            }
        } else offerExactIfNeeded()
    }
    fun medicineHasReminder(medicine: Medicine) = medicine.active &&
        MedicationSchedules.decode(medicine.structuredSchedule)?.remind == true
    val hasActiveReminders = reminders.any { it.enabled }
    val hasMedicationReminders = medicines.any { medicineHasReminder(it) }
    LaunchedEffect(permissionSection, tab, hasActiveReminders, hasMedicationReminders, reminderRequest, medicationRequest, requestedMeasurement, genericReminderId, medicationOccurrence) {
        // Existing reminders receive a single contextual offer, not an onboarding
        // dialog at every launch or a modal over a notification's destination.
        if (permissionSection == tab && reminderRequest == 0L && medicationRequest == 0L &&
            requestedMeasurement == null && genericReminderId == 0L && medicationOccurrence == 0L) {
            if (tab == 3 && hasActiveReminders) { permissionSection = -1; offerReminderPermissions(false) }
            if (tab == 2 && hasMedicationReminders) { permissionSection = -1; offerReminderPermissions(true) }
        }
    }
    LaunchedEffect(reminderRequest, medicationRequest, requestedMeasurement, genericReminderId, medicationOccurrence) {
        if (reminderRequest > 0L || medicationRequest > 0L || requestedMeasurement != null || genericReminderId > 0L || medicationOccurrence > 0L) {
            permissionSection = -1
            permissionOffer = null
        }
    }
    if (permissionOffer != null && reminderRequest == 0L && medicationRequest == 0L &&
        requestedMeasurement == null && genericReminderId == 0L && medicationOccurrence == 0L) {
        val exact = permissionOffer == "exact"
        AlertDialog(onDismissRequest = { permissionOffer = null },
            title = { Text(if (exact) "Точные будильники" else "Разрешение на уведомления") },
            text = { Text(if (exact)
                "Чтобы напоминания приходили ближе к выбранному времени, разрешите точные будильники в Android. Без разрешения возможна задержка."
                else "Напоминание сохранено. Чтобы получать уведомления, разрешите их для приложения. Без разрешения они не появятся.") },
            confirmButton = { TextButton(onClick = {
                permissionOffer = null
                if (exact) requestExactReminders() else requestNotificationsFor(permissionMedicine, automatic = false)
            }) { Text("Разрешить") } },
            dismissButton = { TextButton(onClick = { permissionOffer = null }) { Text("Не сейчас") } })
    }
    val requestNotifications: () -> Unit = { requestNotificationsFor(false, automatic = false) }
    var passwordMode by remember { mutableStateOf<String?>(null) }
    var encryptedImport by remember { mutableStateOf<ByteArray?>(null) }
    var streamUri by remember { mutableStateOf<Uri?>(null) }
    var streamPrepared by remember { mutableStateOf<StreamArchive.Prepared?>(null) }
    var backupBusy by remember { mutableStateOf(false) }
    val backupPrefs = remember { context.getSharedPreferences("verified_backup", android.content.Context.MODE_PRIVATE) }
    var lastBackupAt by remember { mutableLongStateOf(backupPrefs.getLong("last_verified_at", 0L)) }
    var lastBackupUri by remember { mutableStateOf(backupPrefs.getString("last_uri", null)) }
    var lastBackupContents by remember { mutableStateOf(ru.health360.app.data.BackupContents.decode(backupPrefs.getString("last_verified_contents", null))) }
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == android.app.Activity.RESULT_OK && uri != null && !backupBusy) {
            backupBusy = true
            scope.launch {
                try {
                    val (payload, archive) = dao.snapshotWithDocuments()
                    require(uri.toString() != lastBackupUri) { "Выберите новый файл, не заменяя последнюю проверенную копию" }
                    val verifiedContents = StreamArchive.exportPlain(context, uri, payload.copy(appearanceMode = appearance), archive)
                    runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    val verifiedAt = System.currentTimeMillis()
                    backupPrefs.edit().putLong("last_verified_at", verifiedAt)
                        .putString("last_uri", uri.toString())
                        .putString("last_verified_contents", verifiedContents.encode()).apply()
                    lastBackupContents = verifiedContents
                    lastBackupAt = verifiedAt
                    lastBackupUri = uri.toString()
                    Toast.makeText(context, "Резервная копия создана и проверена", Toast.LENGTH_LONG).show()
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { Toast.makeText(context, "Копия не создана или не прошла проверку. Проверьте свободное место и выберите новый файл. Последняя проверенная копия не обновлена.", Toast.LENGTH_LONG).show() }
                finally { backupBusy = false }
            }
        }
    }
    fun createBackup() {
        if (backupBusy) return
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(Date())
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_TITLE, "moe-zdorovie-backup-$stamp.mzbackup")
            putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        runCatching { exportBackup.launch(intent) }.onFailure {
            Toast.makeText(context, "Не удалось открыть окно сохранения файла", Toast.LENGTH_LONG).show()
        }
    }
    fun shareBackup() {
        if (backupBusy) return
        val uri = lastBackupUri?.let(Uri::parse) ?: return
        backupBusy = true
        scope.launch {
            try {
                val verified = StreamArchive.preparePlain(context, uri)
                withContext(Dispatchers.IO) { verified.discard() }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = android.content.ClipData.newRawUri("Резервная копия", uri)
                }
                context.startActivity(Intent.createChooser(intent, "Поделиться копией"))
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { Toast.makeText(context, "Копия недоступна или повреждена. Создайте новую копию.", Toast.LENGTH_LONG).show() }
            finally { backupBusy = false }
        }
    }
    var reportDays by rememberSaveable { mutableIntStateOf(30) }
    var reportIncludeMeds by rememberSaveable { mutableStateOf(true) }
    var reportOptions by rememberSaveable { mutableStateOf(false) }
    var reportBusy by remember { mutableStateOf(false) }
    var reportFormat by rememberSaveable { mutableStateOf("PDF") }
    val reportSaver = remember(context) {
        Saver<PreparedReport?, Bundle>(
            save = { report -> report?.let(ReportPreparation::saveReference) },
            restore = { state -> ReportPreparation.restoreReference(context, state) }
        )
    }
    var readyReport by rememberSaveable(stateSaver = reportSaver) { mutableStateOf<PreparedReport?>(null) }
    var previewReport by rememberSaveable { mutableStateOf(false) }
    val saveReport = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        val report = readyReport
        if (result.resultCode == android.app.Activity.RESULT_OK && uri != null && report == null) {
            Toast.makeText(context, "Временный отчёт недоступен. Сформируйте его заново.", Toast.LENGTH_LONG).show()
        }
        if (result.resultCode == android.app.Activity.RESULT_OK && uri != null && report != null && !reportBusy) {
            reportBusy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val out=context.contentResolver.openOutputStream(uri,"wt") ?: error("Файл недоступен")
                        out.use { output -> report.file.inputStream().use { it.copyTo(output) } }
                    }
                    Toast.makeText(context,"Отчёт сохранён",Toast.LENGTH_SHORT).show()
                } catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(_:Exception){Toast.makeText(context,"Не удалось сохранить отчёт",Toast.LENGTH_LONG).show()}
                finally {reportBusy=false}
            }
        }
    }
    fun prepareReport(format:ReportFormat,days:Int,includeMeds:Boolean) {
        if(reportBusy)return
        reportBusy=true
        scope.launch {
            try {
                val snapshot=dao.snapshotBackup()
                val report=withContext(Dispatchers.IO) {
                    ReportPreparation.create(context,snapshot,days,System.currentTimeMillis(),includeMeds,format,java.time.ZoneId.systemDefault())
                }
                previewReport=false
                readyReport=report
            } catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){Toast.makeText(context,"Не удалось сформировать отчёт",Toast.LENGTH_LONG).show()}
            finally {reportBusy=false}
        }
    }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { ReportPreparation.prune(context) } }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            backupBusy = true
            runCatching {
                val plain = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { StreamArchive.isPlain(it) } ?: error("Не удалось прочитать файл")
                }
                val isStream = !plain && withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { ChunkCipher.isNew(it) } ?: error("Не удалось прочитать файл")
                }
                if (plain) {
                    val prepared = StreamArchive.preparePlain(context, uri)
                    streamPrepared = prepared
                    pendingImportBackup = prepared.payload
                } else if (isStream) {
                    streamUri = uri; passwordMode = "import"
                } else {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { BackupCodec.readLimited(it) }
                        ?: error("Не удалось прочитать файл")
                }
                if (BackupCodec.isEncrypted(bytes)) {
                    encryptedImport = bytes
                    passwordMode = "import"
                } else {
                    pendingImportBackup = withContext(Dispatchers.Default) { BackupCodec.parse(bytes.toString(Charsets.UTF_8)) }
                }
                }
            }.onFailure { Toast.makeText(context, "Файл копии повреждён или не поддерживается", Toast.LENGTH_LONG).show() }
            backupBusy = false
        }
    }
    var documentBusy by remember { mutableStateOf(false) }
    val addDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !documentBusy && !backupBusy) scope.launch {
            documentBusy = true
            try {
                DocumentStore.add(context, dao, uri)
                Toast.makeText(context, "Копия сохранена в архиве", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) { Toast.makeText(context, "Не удалось добавить файл: ${e.message}", Toast.LENGTH_LONG).show() }
            finally { documentBusy = false }
        }
    }
    var moreMenuExpanded by remember { mutableStateOf(false) }
    Scaffold(containerColor = Bg, contentColor = MaterialTheme.colorScheme.onBackground, bottomBar = {
        Box {
            val configuration = androidx.compose.ui.platform.LocalConfiguration.current
            // Allocate more space to longer Russian labels on compact displays,
            // without sacrificing their names, touch targets or system font scale.
            val compactNavigation = configuration.screenWidthDp / configuration.fontScale < 360f
            NavigationBar(containerColor = Panel) {
                NavigationBarItem(
                    selected = tab == 0,
                    modifier = Modifier.weight(if (compactNavigation) 1.05f else 1f),
                    onClick = { navigateTo(0); moreMenuExpanded = false },
                    icon = { Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_nav_home), contentDescription = "Главная") },
                    label = { Text("Главная", maxLines = 2, softWrap = true, fontSize = 11.sp, letterSpacing = 0.sp) },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Mint, selectedTextColor = Mint,
                        indicatorColor = Mint.copy(alpha = .14f), unselectedIconColor = Muted, unselectedTextColor = Muted)
                )
                NavigationBarItem(
                    selected = tab == 1,
                    modifier = Modifier.weight(if (compactNavigation) 1.20f else 1f),
                    onClick = { navigateTo(1); moreMenuExpanded = false },
                    icon = { Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_diary_heart_pulse), contentDescription = "Дневник") },
                    label = { Text("Дневник", maxLines = 2, softWrap = true, fontSize = 11.sp, letterSpacing = 0.sp) },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Mint, selectedTextColor = Mint,
                        indicatorColor = Mint.copy(alpha = .14f), unselectedIconColor = Muted, unselectedTextColor = Muted)
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { navigateTo(2); moreMenuExpanded = false },
                    modifier = Modifier.weight(if (compactNavigation) 1.40f else 1f),
                    icon = { Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_nav_pill), contentDescription = "Лекарства") },
                    // The approved navigation labels stay unchanged. Give the longest
                    // label more horizontal space rather than shrinking the system font.
                    label = { Text("Лекарства", maxLines = 2, softWrap = true, fontSize = 11.sp, letterSpacing = 0.sp) },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Mint, selectedTextColor = Mint,
                        indicatorColor = Mint.copy(alpha = .14f), unselectedIconColor = Muted, unselectedTextColor = Muted)
                )
                NavigationBarItem(
                    selected = tab >= 3,
                    modifier = Modifier.weight(if (compactNavigation) .75f else 1f),
                    onClick = { moreMenuExpanded = true },
                    icon = { Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_nav_more), contentDescription = "Ещё") },
                    label = { Text("Ещё", maxLines = 2, softWrap = true, fontSize = 11.sp, letterSpacing = 0.sp) },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Mint, selectedTextColor = Mint,
                        indicatorColor = Mint.copy(alpha = .14f), unselectedIconColor = Muted, unselectedTextColor = Muted)
                )
            }
            DropdownMenu(expanded = moreMenuExpanded, onDismissRequest = { moreMenuExpanded = false }) {
                val moreItems = listOf(
                    Triple("Напоминания", R.drawable.ic_nav_bell, 3),
                    Triple("Аналитика", R.drawable.ic_nav_chart, 4),
                    Triple("Архив", R.drawable.ic_nav_folder, 5),
                    Triple("Анализы", R.drawable.ic_nav_document, 6),
                    Triple("Резервное копирование", R.drawable.ic_nav_backup, 7),
                    Triple("Оформление", R.drawable.ic_nav_palette, 9),
                    Triple("О приложении", R.drawable.ic_nav_info, 8)
                )
                moreItems.forEach { (label, icon, destination) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        leadingIcon = { Icon(androidx.compose.ui.res.painterResource(icon), contentDescription = null, tint = Mint) },
                        trailingIcon = { Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Muted) },
                        onClick = { navigateTo(destination); moreMenuExpanded = false }
                    )
                }
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("МОЁ ЗДОРОВЬЕ", modifier = Modifier.weight(1f, fill = false), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        androidx.compose.foundation.Image(
                            painter = androidx.compose.ui.res.painterResource(ru.health360.app.R.drawable.ic_launcher_foreground),
                            contentDescription = null, modifier = Modifier.size(36.dp))
                    }
                    Text("Версия ${packageInfo.versionName?.substringBefore('-') ?: "—"}", color = Muted, fontSize = 12.sp)
                }
                Surface(color = Mint.copy(alpha = 0.12f), shape = RoundedCornerShape(50)) {
                    Text("ЛОКАЛЬНО", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                }
            }
            if (updateTag != null && updateEnabled) {
                val tag = updateTag!!
                val handler = androidx.compose.ui.platform.LocalUriHandler.current
                TextButton(onClick = { runCatching { handler.openUri(UpdateChecker.releaseUrl(tag)) }
                    .onFailure { Toast.makeText(context, "Не удалось открыть страницу обновления", Toast.LENGTH_LONG).show() } }) {
                    Text("Доступна версия $tag · открыть страницу", color = Mint, fontSize = 12.sp)
                }
            }
            when (tab) {
                0 -> HomeScreen(measurements, medicines.count { it.active }, reminders, onOpenDiary = { navigateTo(1) }, onRecord = { if (requestedMeasurement == null) { requestedMeasurementId = 0L; activeReminderOccurrence = 0L; requestedMeasurement = "Давление" } }, onOpenMedicines = { navigateTo(2) }, onOpenReminders = { navigateTo(3) }, onMedicalEvent = { id -> permissionSection = -1; tab = 3; activeReminderOccurrence = 0L; genericReminderId = id })
                1 -> MeasurementsScreen(measurements, onAdd = { records -> dao.saveMeasurements(records) }, onDelete = { item -> scope.launch { dao.deleteMeasurement(item) } })
                2 -> MedicinesScreen(medicines, intakes, notificationsEnabled = medicationNotificationsEnabled, exactReminders = exactReminders, onRequestNotifications = { requestNotificationsFor(true, automatic = false) }, onRequestExact = requestExactReminders, onSave = { medicine -> scope.launch { dao.saveMedicine(medicine); if (medicineHasReminder(medicine)) offerReminderPermissions(true) } }, onDelete = { scope.launch { dao.deleteMedicine(it) } }, onToggle = { medicine -> scope.launch { val changed = medicine.copy(active = !medicine.active); dao.saveMedicine(changed); if (medicineHasReminder(changed)) offerReminderPermissions(true) } }, onTake = { med -> scope.launch { dao.addIntake(MedicationIntake(medicineId = med.id, medicineName = med.name, dose = med.dose)) } })
                3 -> RemindersScreen(reminders, exactReminders = exactReminders, onRequestExact = requestExactReminders, notificationsEnabled = notificationsEnabled, onRequestNotifications = requestNotifications, onSave = { reminder -> scope.launch { dao.saveReminder(reminder); if (reminder.enabled) offerReminderPermissions(false) } }, onDelete = { id -> scope.launch { dao.deleteReminder(id); ReminderScheduler.cancel(context, id) } }, onToggle = { reminder -> scope.launch { val changed = reminder.copy(enabled = !reminder.enabled); dao.saveReminder(changed); if (changed.enabled) offerReminderPermissions(false) } })
                4 -> AnalyticsScreen(measurements, intakes, reminders, dao, onPdf = { days -> if (!reportBusy) { reportDays = days; reportFormat = "PDF"; reportOptions = true } }, onCsv = { if (!reportBusy) { reportDays = 0; reportFormat = "CSV"; reportOptions = true } })
                5 -> ArchiveScreen(documents, busy = documentBusy || backupBusy, onAdd = { addDocument.launch(arrayOf("application/pdf", "image/*")) }, onOpen = { doc -> runCatching {
                    val uri = Uri.parse(doc.uri)
                    require(uri.scheme == "content")
                    val mime = context.contentResolver.getType(uri)?.takeIf { it != "application/octet-stream" } ?: doc.mimeType
                    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        clipData = android.content.ClipData.newRawUri("Медицинский документ", uri)
                    }
                    context.startActivity(Intent.createChooser(intent, "Открыть документ"))
                }.onFailure { Toast.makeText(context, "Не удалось открыть документ. Проверьте доступность файла и наличие приложения для просмотра.", Toast.LENGTH_LONG).show() } }, onDelete = { id -> scope.launch { val old = dao.exportDocuments().firstOrNull { it.id == id }; dao.deleteDocument(id); old?.let { ArchiveBackup.deleteOwned(context, it.uri) } } })
                6 -> LabPhotoScreen(dao)
                7 -> BackupScreen(lastBackupAt, lastBackupUri != null, backupBusy, contents = lastBackupContents, onCreate = ::createBackup,
                    onShare = ::shareBackup, onRestore = { if (!backupBusy) importBackup.launch(arrayOf("*/*")) })
                9 -> AppearanceScreen(appearance, onAppearance)
                else -> AboutAppScreen(version = packageInfo.versionName ?: "—", updateEnabled = updateEnabled, onUpdateEnabled = { updateEnabled = it; updatePrefs.edit().putBoolean("enabled", it).apply() }, updateStatus = updateStatus, checking = checkingUpdate, updateTag = updateTag, onCheck = { scope.launch { checkRelease(true) } }, onErase = {
                    scope.launch {
                        backupBusy = true
                        try {
                            val oldReminders = dao.exportReminders()
                            val oldDocuments = dao.exportDocuments()
                            dao.eraseDiary()
                            oldReminders.forEach { ReminderScheduler.cancel(context, it.id) }
                            withContext(Dispatchers.IO) {
                                oldDocuments.forEach { ArchiveBackup.deleteOwned(context, it.uri) }
                                val temporaryFilesCleared = ru.health360.app.data.DiaryTemporaryFiles.clear(context.cacheDir)
                                context.contentResolver.persistedUriPermissions.forEach { permission ->
                                    runCatching { context.contentResolver.releasePersistableUriPermission(permission.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                                }
                                check(temporaryFilesCleared) { "Не все временные файлы удалены" }
                            }
                            Toast.makeText(context, "Локальный дневник очищен", Toast.LENGTH_LONG).show()
                        } catch (e: Exception) { Toast.makeText(context, "Ошибка очистки", Toast.LENGTH_LONG).show() }
                        finally { backupBusy = false }
                    }
                }, busy = backupBusy || reportBusy || documentBusy, onRemoveLegacyModel = if (legacyModelBytes != null) ({ legacyModelError = false; legacyModelOffer = true }) else null)
            }
        }
    }
    requestedMeasurement?.let { type ->
        key(requestedMeasurementId) {
            MeasurementDialog(initial = null, initialType = type,
                onDismiss = { requestedMeasurement = null; requestedMeasurementId = 0L; activeReminderOccurrence = 0L },
                onSave = { records ->
                    val id = requestedMeasurementId
                    val occurrence = activeReminderOccurrence
                    val completed = if (id > 0L) dao.saveMeasurementsFromReminder(id, occurrence, records, java.time.ZonedDateTime.now())
                    else { dao.saveMeasurements(records); false }
                    if (completed) {
                        runCatching { ReminderScheduler.dismissOccurrence(context, id, occurrence) }
                    }
                    requestedMeasurement = null
                    requestedMeasurementId = 0L
                    activeReminderOccurrence = 0L
                })
        }
    }
    // A deleted event must not leave the notification route permanently blocked.
    LaunchedEffect(genericReminderId, reminders) {
        val id = genericReminderId
        if (id > 0L && dao.reminderById(id) == null && genericReminderId == id) { genericReminderId = 0L; activeReminderOccurrence = 0L }
    }
    if (genericReminderId > 0L) reminders.firstOrNull { it.id == genericReminderId }?.let { reminder ->
        val occurrence = activeReminderOccurrence
        var eventBusy by remember(reminder.id, occurrence) { mutableStateOf(false) }
        fun isStillOpen() = genericReminderId == reminder.id && activeReminderOccurrence == occurrence
        fun closeEvent() {
            if (isStillOpen()) { genericReminderId = 0L; activeReminderOccurrence = 0L }
        }
        fun resolveOffer(openReport: Boolean) {
            if (eventBusy || !isStillOpen()) return
            eventBusy = true
            scope.launch {
                try {
                    val updated = dao.resolveReportOffer(reminder.id, requireNotNull(reminder.medicalAt))
                    if (updated == 1 && isStillOpen()) {
                        closeEvent()
                        if (openReport) {
                            reportDays = 30
                            reportFormat = "PDF"
                            reportOptions = true
                        }
                    } else if (isStillOpen()) {
                        Toast.makeText(context, "Событие больше не действует", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { Toast.makeText(context, "Не удалось сохранить выбор", Toast.LENGTH_SHORT).show() }
                finally { eventBusy = false }
            }
        }
        AlertDialog(
            onDismissRequest = { if (!eventBusy) closeEvent() },
            title = { Text(reminder.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    reminder.medicalAt?.let { Text(MedicalEvents.dateLabel(it)) }
                    Text(reminder.details.ifBlank { "Запланированное действие" })
                    if (MedicalEvents.offerReport(reminder,System.currentTimeMillis(),java.time.ZoneId.systemDefault())) {
                        Text("Можно подготовить актуальный отчёт для врача.")
                        Button(onClick = { resolveOffer(true) }, enabled = !eventBusy,
                            modifier = Modifier.fillMaxWidth()) { Text("Подготовить отчёт") }
                        TextButton(onClick = { resolveOffer(false) }, enabled = !eventBusy) { Text("Не предлагать снова") }
                    }
                }
            },
            confirmButton = {
                if (activeReminderOccurrence > 0L && ReminderRoute.action(reminder) == ReminderRoute.OTHER) {
                    TextButton(enabled = !eventBusy, onClick = {
                        if (!eventBusy && isStillOpen()) {
                            eventBusy = true
                            scope.launch {
                                try {
                                    if (dao.markReminderOccurrence(reminder.id, occurrence, "completed", java.time.ZonedDateTime.now())) {
                                        runCatching { ReminderScheduler.dismissOccurrence(context, reminder.id, occurrence) }
                                        closeEvent()
                                    } else Toast.makeText(context, "Напоминание больше не действует", Toast.LENGTH_SHORT).show()
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (_: Exception) { Toast.makeText(context, "Не удалось сохранить отметку", Toast.LENGTH_SHORT).show() }
                                finally { eventBusy = false }
                            }
                        }
                    }) { Text("Выполнено") }
                } else TextButton(enabled = !eventBusy, onClick = { closeEvent() }) { Text("Закрыть") }
            },
            dismissButton = {
                if (activeReminderOccurrence > 0L && ReminderRoute.action(reminder) == ReminderRoute.OTHER)
                    TextButton(enabled = !eventBusy, onClick = { closeEvent() }) { Text("Закрыть") }
            }
        )
    }
    if (legacyModelOffer) legacyModelBytes?.let { bytes ->
        LegacyModelNotice(bytes, removing = legacyModelRemoving, error = legacyModelError, onRemove = {
            if (!legacyModelRemoving) {
                legacyModelRemoving = true
                legacyModelError = false
                scope.launch {
                    try {
                        val removed = withContext(Dispatchers.IO) { LegacyModelStorage.remove(context.filesDir) }
                        if (removed) {
                            legacyModelPrefs.edit().putBoolean("seen", true).apply()
                            legacyModelBytes = null
                            legacyModelOffer = false
                        } else legacyModelError = true
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { legacyModelError = true }
                    finally { legacyModelRemoving = false }
                }
            }
        }, onKeep = {
            legacyModelPrefs.edit().putBoolean("seen", true).apply()
            legacyModelOffer = false
            legacyModelError = false
        })
    }
    LaunchedEffect(medicationOccurrence, medicines) {
        val occurrence = medicationOccurrence
        if (occurrence > 0L) {
            val current = dao.exportMedicines()
            if (MedicationEvents.at(current, occurrence, java.time.ZoneId.systemDefault()).entries.isEmpty() &&
                medicationOccurrence == occurrence && !medicationEventBusy) medicationOccurrence = 0L
        }
    }
    if(medicationOccurrence>0L) {
        val occurrence=medicationOccurrence
        val event=remember(medicines,occurrence) { MedicationEvents.at(medicines,occurrence,java.time.ZoneId.systemDefault()) }
        val confirmed=intakes.filter{it.scheduledOccurrence==occurrence}.map{it.medicineId}.toSet()
        if(event.entries.isNotEmpty())MedicationEventDialog(event,confirmed,medicationEventBusy,medicationEventFailed,
            onConfirm={chosen ->
                if(!medicationEventBusy){
                    medicationEventBusy=true
                    medicationEventFailed=false
                    scope.launch {
                        try {
                            val expected=event.entries.filter{it.medicineId in chosen}.associate{it.medicineId to (it.name to it.dose)}
                            val count=dao.confirmMedicationEvent(occurrence,expected,java.time.ZoneId.systemDefault())
                            if(count>0)Toast.makeText(context,"Приём отмечен",Toast.LENGTH_SHORT).show()
                            else Toast.makeText(context,"Нет новых отметок для сохранения",Toast.LENGTH_SHORT).show()
                            MedicationAlarm.dismiss(context,occurrence)
                            medicationOccurrence=0L
                        } catch(e:kotlinx.coroutines.CancellationException){throw e}
                        catch(_:Exception){medicationEventFailed=true}
                        finally{medicationEventBusy=false}
                    }
                }
            },
            onLater={MedicationAlarm.snooze(context,occurrence);medicationOccurrence=0L},
            onDismiss={medicationOccurrence=0L})
    }
    if (reportOptions) {
        ReportFlowDialog(title = "Отчёт для врача", closeLabel = "Отмена", onClose = { reportOptions = false },
            bottomAction = {
                Button(onClick = {
                    reportOptions = false
                    val format = ReportFormat.entries.first { it.label == reportFormat }
                    prepareReport(format, reportDays, reportIncludeMeds && format != ReportFormat.CSV)
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text("Сформировать отчёт")
                }
            }) {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.CalendarToday, null, tint = Mint)
                            Text("Период отчёта", style = MaterialTheme.typography.titleMedium)
                        }
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val effectiveWidth = maxWidth.value / maxOf(1f, androidx.compose.ui.platform.LocalDensity.current.fontScale)
                            val columns = if (effectiveWidth >= 290f) 3 else if (effectiveWidth >= 185f) 2 else 1
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(7, 14, 30, 90, 365, 0).chunked(columns).forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        row.forEach { days ->
                                            FilterChip(selected = reportDays == days,
                                                onClick = { reportDays = days },
                                                modifier = Modifier.weight(1f),
                                                label = {
                                                    Text(when (days) {
                                                        90 -> "90 дней"
                                                        365 -> "365 дней"
                                                        0 -> "Всё время"
                                                        else -> russianQuantity(R.plurals.days, days)
                                                    })
                                                })
                                        }
                                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
                }
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Формат отчёта", style = MaterialTheme.typography.titleMedium)
                        val formats = listOf("PDF" to "Для врача и печати", "Excel" to "Для работы с таблицами", "CSV" to "Для других программ")
                        formats.forEach { (format, description) ->
                            val selected = reportFormat == format
                            OutlinedCard(onClick = { reportFormat = format }, modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.outlinedCardColors(containerColor =
                                    if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)) {
                                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_nav_document), null, tint = Mint)
                                    Column(Modifier.weight(1f)) {
                                        Text(format, fontWeight = FontWeight.SemiBold)
                                        Text(description, style = MaterialTheme.typography.bodySmall)
                                    }
                                    RadioButton(selected = selected, onClick = null)
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(reportIncludeMeds && reportFormat != "CSV", { reportIncludeMeds = it }, enabled = reportFormat != "CSV")
                            Text("Включить текущий список препаратов", modifier = Modifier.weight(1f))
                        }
                    }
                }
                Text("В отчёте будут измерения и заметки за выбранный период. Журнал приёма, фото и документы архива не включаются. Файл не зашифрован — передавайте его только выбранному получателю.", style = MaterialTheme.typography.bodySmall, color = Muted)
            }
    }
    if(reportBusy && readyReport==null) {
        AlertDialog(onDismissRequest={},title={Text("Подготовка отчёта")},text={LinearProgressIndicator(Modifier.fillMaxWidth())},confirmButton={})
    }
    readyReport?.let { report ->
        val sharePrepared: () -> Unit = {runCatching{report.share(context)}.onFailure{Toast.makeText(context,"Не удалось открыть меню отправки",Toast.LENGTH_LONG).show()}}
        val printPrepared: () -> Unit = {
                if(report.format==ReportFormat.PDF)runCatching{report.print(context)}.onFailure{
                    Toast.makeText(context,"Печать недоступна. Сохраните или отправьте PDF.",Toast.LENGTH_LONG).show()
                }
                else if(!reportBusy) {
                    reportBusy=true
                    scope.launch {
                        try {
                            val pdf=withContext(Dispatchers.IO) { report.printableCopy() }
                            if(pdf!=null) {
                                previewReport=false
                                readyReport=pdf
                            } else Toast.makeText(context,"PDF для печати недоступен. Исходный отчёт можно сохранить или отправить.",Toast.LENGTH_LONG).show()
                        } finally { reportBusy=false }
                    }
                }
            }
        val savePrepared: () -> Unit = {
                val intent=Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type=report.format.mime
                    putExtra(Intent.EXTRA_TITLE,report.name)
                }
                runCatching{saveReport.launch(intent)}.onFailure{Toast.makeText(context,"Не удалось открыть окно сохранения",Toast.LENGTH_LONG).show()}
            }
        if (previewReport && report.format == ReportFormat.PDF) {
            PdfPreview(report, busy = reportBusy, onShare = sharePrepared, onPrint = printPrepared, onSave = savePrepared,
                onClose = { if (!reportBusy) previewReport = false })
        } else ReportReadyDialog(report, reportBusy,
            onView = {
                if (report.format == ReportFormat.PDF) previewReport = true
                else runCatching { report.openExternal(context) }.onFailure {
                    Toast.makeText(context, "Нет подходящего просмотрщика. Сохраните или отправьте файл.", Toast.LENGTH_LONG).show()
                }
            },
            onShare = sharePrepared, onPrint = printPrepared, onSave = savePrepared,
            onClose = { if (!reportBusy) { readyReport = null; previewReport = false } })
    }
    passwordMode?.let { mode ->
        var password by remember(mode) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { passwordMode = null; encryptedImport = null; streamUri = null },
            title = { Text("Открыть ранее защищённую резервную копию") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Введите пароль, заданный при создании старой копии.")
                OutlinedTextField(password, { password = it }, label = { Text("Пароль") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            } },
            confirmButton = { TextButton(enabled = password.isNotEmpty(), onClick = {
                passwordMode = null
                val bytes = encryptedImport
                val uri = streamUri
                encryptedImport = null; streamUri = null
                if (bytes != null || uri != null) scope.launch {
                    backupBusy = true
                    runCatching {
                        if (uri != null) {
                            val prepared = StreamArchive.prepare(context, uri, password)
                            streamPrepared = prepared; pendingImportBackup = prepared.payload
                        } else pendingImportBackup = withContext(Dispatchers.Default) { BackupCodec.parse(BackupCodec.decrypt(requireNotNull(bytes), password)) }
                    }.onFailure { Toast.makeText(context, "Неверный пароль или повреждённая копия. Выберите файл повторно.", Toast.LENGTH_LONG).show() }
                    backupBusy = false
                }
            }) { Text("Открыть") } },
            dismissButton = { TextButton(onClick = { passwordMode = null; encryptedImport = null; streamUri = null }) { Text("Отмена") } }
        )
    }
    pendingImportBackup?.let { payload ->
        val staged = streamPrepared
        val count = staged?.documents?.size ?: payload.archive?.size
        fun discard() { pendingImportBackup = null; streamPrepared = null; staged?.let { scope.launch(Dispatchers.IO) { it.discard() } } }
        AlertDialog(
            onDismissRequest = { discard() },
            title = { Text("Восстановить резервную копию?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Текущие записи дневника и журнал приёма будут заменены данными из файла.")
                    Text("В резервной копии:")
                    Text(russianQuantity(R.plurals.measurements, payload.measurements.size))
                    Text(russianQuantity(R.plurals.medicines, payload.medicines.size))
                    Text(russianQuantity(R.plurals.reminders, payload.reminders.size))
                    Text(if (count == null) "Архив не изменится." else "Архив будет заменён: " + russianQuantity(R.plurals.documents, count) + ".")
                    Text("Перед восстановлением рекомендуется сохранить текущую резервную копию.")
                }
            },
            confirmButton = { TextButton(onClick = {
                pendingImportBackup = null; streamPrepared = null
                scope.launch {
                    backupBusy = true
                    runCatching {
                        val previousIds = dao.exportReminders().map { it.id }
                        if (staged != null) StreamArchive.restore(context, dao, staged) else ArchiveBackup.restore(context, dao, payload)
                        payload.appearanceMode?.let(onAppearance)
                        val alarmsRestored = runCatching {
                            previousIds.forEach { ReminderScheduler.cancel(context, it) }
                            ReminderScheduler.scheduleAll(context, dao.exportReminders())
                            MedicationAlarm.reschedule(context, dao.exportMedicines())
                        }.isSuccess
                        Toast.makeText(context, if (!alarmsRestored) "Данные восстановлены. Проверьте напоминания." else if (count == null) "Данные восстановлены. Архив не изменён." else "Данные и документы восстановлены.", Toast.LENGTH_LONG).show()
                    }.onFailure { Toast.makeText(context, "Ошибка восстановления: ${it.message}", Toast.LENGTH_LONG).show() }
                    backupBusy = false
                }
            }) { Text("Заменить данные") } },
            dismissButton = { TextButton(onClick = { discard() }) { Text("Отмена") } }
        )
    }
}




@Composable private fun ScreenTitle(title: String, subtitle: String) {
    Text(title, fontSize = 25.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 3.dp))
    Text(subtitle, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 12.dp))
}
@Composable private fun InfoCard(title: String, value: String, caption: String) {
    Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(15.dp)) { Text(title, color = Muted, fontSize = 13.sp); Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold); Text(caption, color = Muted, fontSize = 12.sp) }
    }
}
@Composable private fun HomeScreen(data: List<Measurement>, meds: Int, reminders: List<Reminder>, onOpenDiary: () -> Unit, onRecord: () -> Unit, onOpenMedicines: () -> Unit, onOpenReminders: () -> Unit, onMedicalEvent: (Long) -> Unit) {
    val pressure=data.firstOrNull { it.type=="Давление" && it.value2!=null }
    val pulse=data.firstOrNull { it.type=="Пульс" }; val weight=data.firstOrNull { it.type=="Вес" }
    var now by remember { mutableStateOf(java.time.ZonedDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = java.time.ZonedDateTime.now(); kotlinx.coroutines.delay(30_000) } }
    val next = remember(reminders, now) { ru.health360.app.reminders.ReminderDates.upcoming(now, reminders) }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement=Arrangement.spacedBy(12.dp), contentPadding=PaddingValues(bottom=18.dp)) {
        item {
            Card(onClick = onOpenDiary, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ВАШЕ ЗДОРОВЬЕ", color = Mint, style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold)
                    Text("Всё важное в одном месте", style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold)
                    Text("Показатели, препараты и напоминания.", color = Muted,
                        style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.Lock, null, tint = Mint, modifier = Modifier.size(18.dp))
                        Text("Данные хранятся на устройстве", color = Mint,
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        item {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val density = androidx.compose.ui.platform.LocalDensity.current
                val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                val labelStyle = LocalTextStyle.current.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                val valueStyle = LocalTextStyle.current.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold)
                val reminderCount = reminders.count { it.enabled }.toString()
                val stats = listOf("Записи" to data.size.toString(), "Препараты" to meds.toString(),
                    "Напоминания" to reminderCount)
                // Measure the real labels and counts at the system font scale.
                // Keep padding and a small rounding margin; never squeeze the text.
                fun fits(columns: Int, entries: List<Pair<String, String>>): Boolean {
                    val available = with(density) {
                        (maxWidth.toPx() - 9.dp.toPx() * (columns - 1)) / columns - 26.dp.toPx()
                    }
                    return entries.all { (label, value) ->
                        measurer.measure(label, style = labelStyle, maxLines = 1, softWrap = false).size.width <= available &&
                            measurer.measure(value, style = valueStyle, maxLines = 1, softWrap = false).size.width <= available
                    }
                }
                if (fits(3, stats)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        MiniStat("Записи", data.size.toString(), R.drawable.ic_diary_heart_pulse, onOpenDiary, Modifier.weight(1f))
                        MiniStat("Препараты", meds.toString(), R.drawable.ic_nav_pill, onOpenMedicines, Modifier.weight(1f))
                        MiniStat("Напоминания", reminderCount, R.drawable.ic_nav_bell, onOpenReminders, Modifier.weight(1f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        if (fits(2, stats.take(2))) {
                            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                MiniStat("Записи", data.size.toString(), R.drawable.ic_diary_heart_pulse, onOpenDiary, Modifier.weight(1f))
                                MiniStat("Препараты", meds.toString(), R.drawable.ic_nav_pill, onOpenMedicines, Modifier.weight(1f))
                            }
                        } else {
                            MiniStat("Записи", data.size.toString(), R.drawable.ic_diary_heart_pulse, onOpenDiary, Modifier.fillMaxWidth())
                            MiniStat("Препараты", meds.toString(), R.drawable.ic_nav_pill, onOpenMedicines, Modifier.fillMaxWidth())
                        }
                        MiniStat("Напоминания", reminderCount, R.drawable.ic_nav_bell, onOpenReminders, Modifier.fillMaxWidth())
                    }
                }
            }
        }
        item { Text("Последние показатели", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        item {
            HomeVitalCard("Артериальное давление", pressure, R.drawable.ic_diary_heart_pulse,
                onOpenDiary, Modifier.fillMaxWidth(), prominent = true)
        }
        item {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val effectiveWidth = maxWidth.value / maxOf(1f, androidx.compose.ui.platform.LocalDensity.current.fontScale)
                if (effectiveWidth >= 280f) {
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        HomeVitalCard("Пульс", pulse, R.drawable.ic_home_activity, onOpenDiary, Modifier.weight(1f))
                        HomeVitalCard("Вес", weight, R.drawable.ic_home_scale, onOpenDiary, Modifier.weight(1f))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        HomeVitalCard("Пульс", pulse, R.drawable.ic_home_activity, onOpenDiary, Modifier.fillMaxWidth())
                        HomeVitalCard("Вес", weight, R.drawable.ic_home_scale, onOpenDiary, Modifier.fillMaxWidth())
                    }
                }
            }
        }
        item {
            Button(onClick = onRecord, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = RoundedCornerShape(15.dp)) {
                Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Записать")
            }
        }
        MedicalEvents.upcoming(now.toInstant().toEpochMilli(), reminders)?.let { event ->
            item {
                Card(onClick = { onMedicalEvent(event.id) }, modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor=Panel)) {
                    Row(Modifier.padding(14.dp), verticalAlignment=Alignment.CenterVertically) {
                        Icon(Icons.Default.Event,null,tint=Mint)
                        Column(Modifier.weight(1f).padding(start=12.dp)) {
                            Text("Ближайшее медицинское событие", color=Muted)
                            Text(event.title,fontWeight=FontWeight.Bold)
                            Text(MedicalEvents.dateLabel(requireNotNull(event.medicalAt)))
                        }
                        Icon(Icons.Default.ChevronRight,"Открыть",tint=Mint)
                    }
                }
            }
        }
        item { Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(18.dp)) { Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(Icons.Default.Alarm,null,tint=Mint,modifier=Modifier.size(22.dp)); Column(Modifier.weight(1f).padding(start=12.dp)){Text("Ближайшее напоминание",color=Muted,fontSize=11.sp);Text(next?.let { "${it.first.title} · ${it.second.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm"))}" } ?: "Пока не настроено",fontWeight=FontWeight.SemiBold,fontSize=13.sp)}; IconButton(onClick=onOpenReminders){Icon(Icons.Default.ChevronRight,"Открыть",tint=Mint)}
        } } }
        item { OutlinedButton(onClick = onOpenReminders, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Notifications, null); Spacer(Modifier.width(8.dp)); Text("Напоминания") } }
        item { PressureHistoryCard(data) }
        item { Text("Недавняя история",fontSize=17.sp,fontWeight=FontWeight.Bold) }
        items(data.take(4)) { row -> Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(16.dp)) { Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) { Column(Modifier.weight(1f)){Text(row.type,fontWeight=FontWeight.SemiBold,fontSize=13.sp);Text(dateTime(row.measuredAt),color=Muted,fontSize=10.sp)};Text(measurementValue(row),color=Mint,fontWeight=FontWeight.Bold,fontSize=15.sp) } } }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable private fun HomeVitalCard(label: String, record: Measurement?, icon: Int, onClick: () -> Unit,
    modifier: Modifier = Modifier, prominent: Boolean = false) {
    Card(onClick = onClick, modifier = modifier.semantics { testTagsAsResourceId = true }.testTag("home-vital-$label"),
        colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(androidx.compose.ui.res.painterResource(icon), null, tint = Mint, modifier = Modifier.size(24.dp))
                Text(label, color = Muted, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
            if (record == null) {
                Text("Нет данных", style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(measurementValue(record),
                    style = if (prominent) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
                Text(dateTime(record.measuredAt), style = MaterialTheme.typography.bodySmall, color = Muted)
            }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable private fun MiniStat(label: String, value: String, icon: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(onClick = onClick, modifier = modifier.semantics { testTagsAsResourceId = true }.testTag("home-stat-$label"),
        colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(17.dp)) {
        Column(Modifier.fillMaxWidth().padding(11.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(androidx.compose.ui.res.painterResource(icon), null, tint = Mint, modifier = Modifier.size(24.dp))
            Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            Text(label, color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
@Composable private fun PressureHistoryCard(data: List<Measurement>) {
    val rows = data.filter { it.type == "Давление" && it.value2 != null }.take(5)
    Card(Modifier.fillMaxWidth(), colors=CardDefaults.cardColors(containerColor=Panel), shape=RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Icon(Icons.Default.ShowChart, null, tint=Mint, modifier=Modifier.size(20.dp))
                Text("  Динамика давления", fontWeight=FontWeight.Bold, fontSize=15.sp)
                Spacer(Modifier.weight(1f))
                Text(russianQuantity(R.plurals.records, rows.size), color=Muted, fontSize=10.sp)
            }
            Text("Последние измерения из вашего дневника", color=Muted, fontSize=11.sp, modifier=Modifier.padding(top=4.dp,bottom=8.dp))
            if (rows.isEmpty()) {
                Text("Добавьте измерение давления — история появится здесь.", color=Muted, fontSize=12.sp)
            } else {
                rows.forEachIndexed { index, row ->
                    Row(Modifier.fillMaxWidth().padding(vertical=7.dp), verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if(index==0) Mint else Muted))
                        Column(Modifier.weight(1f).padding(start=10.dp)) {
                            Text(measurementValue(row), fontWeight=FontWeight.SemiBold, fontSize=14.sp)
                            Text(dateTime(row.measuredAt), color=Muted, fontSize=10.sp)
                        }
                        if(index==0) Text("ПОСЛЕДНЕЕ", color=Mint, fontSize=9.sp, fontWeight=FontWeight.Bold)
                    }
                    if(index != rows.lastIndex) Divider(color=Muted.copy(alpha=.15f))
                }
            }
        }
    }
}


private fun measurementValue(m: Measurement): String {
    fun display(value: Double) = if (m.type == "Давление" || m.type == "Пульс") HealthValueFormat.vital(value) else fmt(value)
    return if (m.value2 != null) "${display(m.value1)}/${display(m.value2)} ${m.unit}" else "${display(m.value1)} ${m.unit}"
}
private fun fmt(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.getDefault(), "%.1f", v)
private fun dateTime(t: Long) = SimpleDateFormat("dd.MM.yyyy · HH:mm", Locale.getDefault()).format(Date(t))

@Composable private fun MeasurementsScreen(items: List<Measurement>, onAdd: suspend (List<Measurement>) -> Unit, onDelete: (Measurement) -> Unit) {
    var show by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableLongStateOf(0L) }
    val editing = items.firstOrNull { it.id == editingId }
    var deleting by remember { mutableStateOf<Measurement?>(null) }
    var filter by rememberSaveable { mutableStateOf("Все") }
    var graph by rememberSaveable { mutableStateOf(false) }
    val types = remember(items) { listOf("Все") + items.map { it.type }.distinct().sorted() }
    val selected = filter.takeIf { it in types } ?: "Все"
    val shown = remember(items, selected) {
        (if (selected == "Все") items else items.filter { it.type == selected })
            .sortedWith(compareByDescending<Measurement> { it.measuredAt }.thenByDescending { it.id })
    }
    val zone = java.time.ZoneId.systemDefault()
    val days = remember(shown, zone) { shown.groupBy { Instant.ofEpochMilli(it.measuredAt).atZone(zone).toLocalDate() } }
    val dayFormat = remember { java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy, EEEE", Locale("ru", "RU")) }
    Text("Дневник показателей", style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
    Button(onClick = { show = true }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Добавить измерение")
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !graph, onClick = { graph = false }, label = { Text("Список") }, modifier = Modifier.weight(1f))
        FilterChip(selected = graph, onClick = { graph = true }, label = { Text("График") }, modifier = Modifier.weight(1f))
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        types.forEach { label -> FilterChip(selected = selected == label, onClick = { filter = label }, label = { Text(label) }) }
    }
    if (graph) {
        // Never mix different units or types on one scale. Invalid entries remain
        // visible/editable in the diary but cannot become points on a graph.
        val groups = remember(shown) { shown.groupBy { it.type to it.unit }.entries.toList() }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Text("Динамика измерений", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (groups.isEmpty()) Text("Нет записей. Добавьте измерение.", color = Muted)
            }
            items(groups) { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(entry.key.first, fontWeight = FontWeight.SemiBold)
                    val valid = entry.value.filter(PersonalAnalytics::valid)
                    if (valid.size < 2) {
                        Text("Для графика нужно не менее двух корректных измерений в одинаковых единицах.", color = Muted)
                    } else if (entry.key.first == "Давление") {
                        PressureTrend(valid)
                    } else {
                        TrendChart(valid)
                    }
                    if (valid.size != entry.value.size)
                        Text("Некорректные записи не включены в график. Их можно исправить в списке.", color = Muted,
                            style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    } else {
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 16.dp)) {
            if (shown.isEmpty()) item { Text("Нет записей. Добавьте измерение.", color = Muted, modifier = Modifier.padding(vertical = 12.dp)) }
            days.forEach { (day, rows) ->
                item(key = "diary-day-$day") {
                    Text(day.format(dayFormat), color = Muted, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                }
                items(rows, key = { it.id }) { row ->
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
                        Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(when (row.type) {
                                        "Давление" -> Icons.Default.MonitorHeart
                                        "Пульс" -> Icons.Default.FavoriteBorder
                                        "Вес" -> Icons.Default.FitnessCenter
                                        else -> Icons.Default.ShowChart
                                    }, null, tint = Mint, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(row.type, color = Muted, style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f))
                                }
                                Text(measurementValue(row), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                val time = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
                                    .format(Instant.ofEpochMilli(row.measuredAt).atZone(zone))
                                Text(time, color = Muted, style = MaterialTheme.typography.bodySmall)
                                if (row.note.isNotBlank()) Text(row.note, color = Muted, style = MaterialTheme.typography.bodySmall)
                            }
                            Column {
                                IconButton(onClick = { editingId = row.id }) { Icon(Icons.Default.Edit, "Изменить запись") }
                                IconButton(onClick = { deleting = row }) { Icon(Icons.Default.Delete, "Удалить запись", tint = Muted) }
                            }
                        }
                    }
                }
            }
        }
    }
    if (show || editing != null) key(editingId) {
        MeasurementDialog(initial = editing, onDismiss = { show = false; editingId = 0L },
            onSave = { onAdd(it); show = false; editingId = 0L })
    }
    deleting?.let { row -> ConfirmDelete("Удалить запись «${row.type}»?", { deleting = null }) { onDelete(row); deleting = null } }
}
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable private fun MeasurementDialog(initial: Measurement?, initialType: String = "Давление", onDismiss: () -> Unit, onSave: suspend (List<Measurement>) -> Unit) {
    var invalid by rememberSaveable { mutableStateOf(false) }
    var type by rememberSaveable { mutableStateOf(initial?.type ?: initialType) }
    var a by rememberSaveable { mutableStateOf(initial?.value1?.toString().orEmpty()) }
    var b by rememberSaveable { mutableStateOf(initial?.value2?.toString().orEmpty()) }
    var pulse by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf(initial?.note.orEmpty()) }
    var noteExpanded by rememberSaveable { mutableStateOf(note.isNotBlank()) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var discardRequested by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val formFocus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    var timestamp by rememberSaveable { mutableLongStateOf(initial?.measuredAt ?: System.currentTimeMillis()) }
    fun requestDismiss() {
        if (!saving) {
            if (a.isNotBlank() || b.isNotBlank() || pulse.isNotBlank() || note.isNotBlank()) discardRequested = true
            else onDismiss()
        }
    }
    val unit = when (type) { "Вес" -> "кг"; "Талия" -> "см"; "Пульс" -> "уд/мин"; "Температура" -> "°C"; "Глюкоза" -> "ммоль/л"; "Сон" -> "ч"; "Шаги" -> "шагов"; "Вода" -> "мл"; "Тренировка" -> "мин"; "Самочувствие", "Настроение" -> "балл/5"; else -> "мм рт. ст." }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = ::requestDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false,
            dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            // Full-screen dialog windows on API 35/36 can report a zero navigation
            // inset even while the system navigation bar overlays their content.
            // Reserve at least the standard three-button bar plus a small margin;
            // union (not addition) avoids double padding with actual bars or IME.
            val safeFormInsets = WindowInsets.safeDrawing.union(WindowInsets.ime)
                .union(WindowInsets(bottom = 56.dp))
            Column(Modifier.fillMaxSize().windowInsetsPadding(safeFormInsets).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = ::requestDismiss, enabled = !saving,
                        contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Icon(Icons.Default.ArrowBack, null)
                        Spacer(Modifier.width(4.dp))
                        Text("Отмена")
                    }
                    Text(if (initial == null) "Новое измерение" else "Изменить измерение",
                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !saving, onClick = {
                val cal = java.util.Calendar.getInstance().apply { timeInMillis = timestamp }
                android.app.DatePickerDialog(context, { _, y, month, day ->
                    cal.set(y, month, day)
                    android.app.TimePickerDialog(context, { _, h, minute ->
                        cal.set(java.util.Calendar.HOUR_OF_DAY, h); cal.set(java.util.Calendar.MINUTE, minute)
                        cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
                        timestamp = cal.timeInMillis
                    }, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE), true).show()
                }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH)).apply { datePicker.maxDate = System.currentTimeMillis() }.show()
            }) { Icon(Icons.Default.CalendarToday, null); Spacer(Modifier.width(6.dp)); Text(dateTime(timestamp), Modifier.weight(1f)); Icon(Icons.Default.Edit, null) }
            var expanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { if (initial == null && !saving) expanded = it }) {
                OutlinedTextField(type, {}, readOnly = true, label = { Text("Показатель") }, modifier = Modifier.menuAnchor().fillMaxWidth())
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) { listOf("Давление", "Пульс", "Вес", "Талия", "Температура", "Глюкоза", "Сон", "Шаги", "Вода", "Тренировка", "Самочувствие", "Настроение").forEach { DropdownMenuItem(text = { Text(it) }, onClick = { type = it; expanded = false }) } }
            }
            if (type == "Давление") {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val effectiveWidth = maxWidth.value / maxOf(1f, androidx.compose.ui.platform.LocalDensity.current.fontScale)
                    if (effectiveWidth >= 350f) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MeasurementValueTile(a, { a = it }, "Верхнее давление", unit, !saving, KeyboardType.Number, Modifier.weight(1f), hasNext = true, fieldTag = "measurement-upper")
                            MeasurementValueTile(b, { b = it }, "Нижнее давление", unit, !saving, KeyboardType.Number, Modifier.weight(1f), hasNext = initial == null, fieldTag = "measurement-lower")
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            MeasurementValueTile(a, { a = it }, "Верхнее давление", unit, !saving, KeyboardType.Number, Modifier.fillMaxWidth(), hasNext = true, fieldTag = "measurement-upper")
                            MeasurementValueTile(b, { b = it }, "Нижнее давление", unit, !saving, KeyboardType.Number, Modifier.fillMaxWidth(), hasNext = initial == null, fieldTag = "measurement-lower")
                        }
                    }
                }
                if (initial == null) MeasurementValueTile(pulse, { pulse = it }, "Пульс (необязательно)", "уд/мин", !saving, KeyboardType.Number, Modifier.fillMaxWidth(), fieldTag = "measurement-pulse")
            } else {
                MeasurementValueTile(a, { a = it }, "Значение", unit, !saving,
                    if (type == "Пульс") KeyboardType.Number else KeyboardType.Decimal, Modifier.fillMaxWidth())
            }
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel),
                shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(12.dp)) {
                    TextButton(modifier = Modifier.fillMaxWidth(), enabled = !saving, onClick = { noteExpanded = !noteExpanded }) {
                        Icon(Icons.Default.Notes, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (noteExpanded) "Свернуть примечание" else "Добавить примечание", Modifier.weight(1f))
                        Icon(if (noteExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                    }
                    if (noteExpanded) OutlinedTextField(note, { note = it }, enabled = !saving,
                        modifier = Modifier.fillMaxWidth(), label = { Text("Примечание (необязательно)") })
                }
            }
                }
                if (invalid) Text("Проверьте введённые значения и дату измерения.", color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth())
                if (saveFailed) Text("Не удалось сохранить измерение. Введённые данные остались в форме.", color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth())
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                Button(modifier = Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }.testTag("measurement-save"), enabled = !saving, onClick = {
        val av = a.replace(',', '.').toDoubleOrNull()
        val bv = if (type == "Давление") b.replace(',', '.').toDoubleOrNull() else null
        val pv = if (type == "Давление" && pulse.isNotBlank()) pulse.replace(',', '.').toDoubleOrNull() else null
        if (av != null && av.isFinite() && av >= 0 && (type != "Давление" || (bv != null && bv.isFinite() && bv > 0 && av > bv)) && (type != "Давление" || pulse.isBlank() || (pv != null && pv.isFinite() && pv > 0))) {
            if (timestamp > System.currentTimeMillis()) { invalid = true; return@Button }
            val records = mutableListOf(Measurement(id = initial?.id ?: 0, type = type, value1 = av, value2 = bv, unit = initial?.unit ?: unit, note = note, measuredAt = timestamp))
            if (type == "Давление" && pv != null) records += Measurement(type = "Пульс", value1 = pv, unit = "уд/мин", note = "Записан вместе с давлением", measuredAt = timestamp)
            if (saving) return@Button
            saving = true
            invalid = false
            saveFailed = false
            formFocus.clearFocus()
            keyboard?.hide()
            scope.launch {
                try { onSave(records) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { saveFailed = true }
                finally { saving = false }
            }
        } else { invalid = true }
                }) {
                    Icon(Icons.Default.Check, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Сохранить")
                }
            }
        }
    }
    if (discardRequested) AlertDialog(
        onDismissRequest = { discardRequested = false },
        title = { Text("Отменить ввод?") },
        text = { Text("Несохранённые изменения будут потеряны.") },
        confirmButton = { TextButton(onClick = { discardRequested = false; onDismiss() }) { Text("Не сохранять") } },
        dismissButton = { TextButton(onClick = { discardRequested = false }) { Text("Продолжить ввод") } }
    )
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable private fun MeasurementValueTile(value: String, onChange: (String) -> Unit, label: String,
    unit: String, enabled: Boolean, keyboard: KeyboardType, modifier: Modifier, hasNext: Boolean = false, fieldTag: String = "measurement-value") {
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedTextField(value, onChange, enabled = enabled, modifier = Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }.testTag(fieldTag),
                textStyle = MaterialTheme.typography.headlineMedium, label = { Text(label) },
                keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (hasNext) androidx.compose.ui.text.input.ImeAction.Next else androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                    onNext = { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Next) },
                    onDone = { focusManager.clearFocus() }), singleLine = true,
                shape = RoundedCornerShape(16.dp))
            Text(unit, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}


@Composable private fun MedicinesScreen(items: List<Medicine>, intakes: List<MedicationIntake>, notificationsEnabled: Boolean, exactReminders: Boolean, onRequestNotifications: () -> Unit, onRequestExact: () -> Unit, onSave: (Medicine) -> Unit, onDelete: (Long) -> Unit, onToggle: (Medicine) -> Unit, onTake: (Medicine) -> Unit) {
    var show by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Medicine?>(null) }
    var deleting by remember { mutableStateOf<Medicine?>(null) }
    var confirmingIntake by remember { mutableStateOf<Medicine?>(null) }
    val dayStart = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY,0); set(java.util.Calendar.MINUTE,0); set(java.util.Calendar.SECOND,0); set(java.util.Calendar.MILLISECOND,0) }.timeInMillis
    val today = intakes.filter { it.takenAt in dayStart..System.currentTimeMillis() }
    Text("Препараты", style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
    Card(Modifier.fillMaxWidth().padding(bottom = 8.dp),
        colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Приём сегодня", color = Muted, style = MaterialTheme.typography.bodyMedium)
            Text(russianQuantity(R.plurals.marks, today.size), color = Mint,
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Отмечайте только фактически принятые препараты.", color = Muted,
                style = MaterialTheme.typography.bodySmall)
        }
    }
    if (items.any { it.active && MedicationSchedules.decode(it.structuredSchedule)?.remind == true }) {
        if (!notificationsEnabled) {
            Text("Уведомления о приёме отключены в Android.", color = Muted, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onRequestNotifications, modifier = Modifier.fillMaxWidth()) { Text("Включить уведомления") }
        }
        if (!exactReminders) {
            Text("Без точных будильников возможна задержка напоминаний.", color = Muted, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onRequestExact, modifier = Modifier.fillMaxWidth()) { Text("Разрешить точные будильники") }
        }
    }
    Button(onClick = { show = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Icon(Icons.Default.Add, null)
        Spacer(Modifier.width(8.dp))
        Text("Добавить препарат")
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)) {
        if (items.isEmpty()) item {
            Text("Список препаратов пока пуст.", color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        items(items, key = { it.id }) { item ->
            val takenToday = today.count { it.medicineId == item.id }
            val plan = remember(item.structuredSchedule) { MedicationSchedules.decode(item.structuredSchedule) }
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_nav_pill), null,
                            tint = Mint, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(item.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(item.dose.ifBlank { "Дозировка не указана" }, color = Mint,
                                style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    plan?.let {
                        Text(it.frequency(), color = Muted, style = MaterialTheme.typography.bodyMedium)
                        it.slots.forEach { slot ->
                            Text("${slot.time} · ${slot.dose.ifBlank { "Доза не указана" }}",
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_nav_bell), null,
                                tint = if (item.active && it.remind) Mint else Muted, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (!item.active) "Препарат неактивен" else if (it.remind)
                                "Напоминания включены" else "Без напоминаний",
                                color = Muted, modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (item.schedule.isNotBlank()) Text("График: ${item.schedule}", color = Muted,
                        style = MaterialTheme.typography.bodySmall)
                    if (item.instructions.isNotBlank()) Text(item.instructions, color = Muted,
                        style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider(color = Mint.copy(alpha = .14f))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (item.active) "Активен" else "Неактивен", modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium)
                        Switch(item.active, { onToggle(item) })
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Сегодня: " + russianQuantity(R.plurals.intakes, takenToday),
                            color = Muted, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        IconButton(onClick = { editing = item }) {
                            Icon(Icons.Default.Edit, "Изменить препарат", tint = Mint)
                        }
                        IconButton(onClick = { deleting = item }) {
                            Icon(Icons.Default.Delete, "Удалить", tint = Muted)
                        }
                    }
                    OutlinedButton(onClick = { confirmingIntake = item }, enabled = item.active,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.Default.Check, null)
                        Spacer(Modifier.width(5.dp))
                        Text("Отметить приём")
                    }
                }
            }
        }
    }
    if (show || editing != null) MedicineDialog(initial = editing, onDismiss = { show = false; editing = null }, onSave = { onSave(it); show = false; editing = null })
    confirmingIntake?.let { med ->
        ManualIntakeDialog(med,onDismiss={confirmingIntake=null},onConfirm={ actual -> confirmingIntake=null; onTake(actual) })
    }
    deleting?.let { row -> ConfirmDelete("Удалить препарат «${row.name}»? История приёма сохранится.", { deleting = null }) { onDelete(row.id); deleting = null } }
}

@Composable private fun MedicineDialog(initial: Medicine?, onDismiss: () -> Unit, onSave: (Medicine) -> Unit) {
    MedicationScheduleEditor(initial,onDismiss,onSave)
}

@Composable private fun RemindersScreen(items: List<Reminder>, exactReminders: Boolean, onRequestExact: () -> Unit, notificationsEnabled: Boolean, onRequestNotifications: () -> Unit, onSave: (Reminder) -> Unit, onDelete: (Long) -> Unit, onToggle: (Reminder) -> Unit) {
    var show by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Reminder?>(null) }
    var deleting by remember { mutableStateOf<Reminder?>(null) }
    ScreenTitle("Напоминания", "Свои названия, время, дни недели или число месяца")
    if (!notificationsEnabled) {
        Text("Уведомления отключены в Android. Напоминания можно создавать и редактировать, но для получения уведомлений разрешите их.", color = Muted, fontSize = 12.sp)
        OutlinedButton(onClick = onRequestNotifications, modifier = Modifier.fillMaxWidth()) { Text("Включить уведомления") }
    }
    if (!exactReminders) {
        Text("Android может задерживать напоминания. Для доставки ближе к выбранному времени разрешите точные будильники.", color = Muted, fontSize = 12.sp)
        OutlinedButton(onClick = onRequestExact, modifier = Modifier.fillMaxWidth()) { Text("Разрешить точные будильники") }
    }
    Button(onClick = { show = true }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Создать напоминание") }
    LazyColumn { items(items, key = { it.id }) { r -> Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Panel)) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(r.title, fontWeight = FontWeight.Bold); Text(r.medicalAt?.let { MedicalEvents.dateLabel(it) } ?: String.format(Locale.getDefault(), "%02d:%02d", r.hour, r.minute), color = Mint); Text(r.details, color = Muted, fontSize = 12.sp); r.lastHandledOccurrence?.let { at -> Text((if (r.lastHandledStatus == "completed") "Выполнено: " else "Пропущено: ") + MedicalEvents.dateLabel(at), color = Muted, fontSize = 11.sp) }; Text(if (MedicalEvents.isMedical(r.actionType)) "Медицинское событие" else if (r.monthDay > 0) "Ежемесячно: ${r.monthDay}-го числа" else daysLabel(r.weekdaysMask), color = Muted, fontSize = 11.sp) }; Switch(r.enabled, { onToggle(r) }); IconButton(onClick = { editing = r }) { Icon(Icons.Default.Edit, "Изменить напоминание") }; IconButton(onClick = { deleting = r }) { Icon(Icons.Default.Delete, "Удалить") } } } } }
    if (show || editing != null) ReminderDialog(initial = editing, onDismiss = { show = false; editing = null }, onSave = { onSave(it); show = false; editing = null })
    deleting?.let { row -> ConfirmDelete("Удалить напоминание «${row.title}»?", { deleting = null }) { onDelete(row.id); deleting = null } }
}
private fun daysLabel(mask: Int): String { val names = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"); return names.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.joinToString(" · ").ifBlank { "Дни не выбраны" } }
@Composable private fun ReminderDialog(initial: Reminder?, onDismiss: () -> Unit, onSave: (Reminder) -> Unit) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var details by remember { mutableStateOf(initial?.details.orEmpty()) }
    var hour by remember { mutableStateOf(initial?.hour?.toString() ?: "09") }
    var minute by remember { mutableStateOf(initial?.minute?.toString() ?: "00") }
    var mask by remember { mutableIntStateOf(initial?.weekdaysMask ?: 127) }
    var monthly by remember { mutableStateOf((initial?.monthDay ?: 0) > 0) }
    var day by remember { mutableStateOf(initial?.monthDay?.takeIf { it > 0 }?.toString() ?: "1") }
    var actionType by rememberSaveable { mutableStateOf(initial?.let(ReminderRoute::action) ?: ReminderRoute.OTHER) }
    var eventDate by rememberSaveable { mutableStateOf(initial?.medicalAt?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.uuuu")) }.orEmpty()) }
    val medical = MedicalEvents.isMedical(actionType)
    val h = hour.toIntOrNull()
    val min = minute.toIntOrNull()
    val date = day.toIntOrNull()
    val event = remember(eventDate,h,min,medical) {
        if (!medical || h==null || min==null) null else runCatching {
            java.time.LocalDate.parse(eventDate,java.time.format.DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(java.time.format.ResolverStyle.STRICT))
                .atTime(h,min).atZone(java.time.ZoneId.systemDefault())
        }.getOrNull()
    }
    val valid = title.isNotBlank() && h != null && h in 0..23 && min != null && min in 0..59 &&
        (if (medical) event != null && event.toInstant().toEpochMilli() > System.currentTimeMillis() else if (monthly) date != null && date in 1..31 else mask != 0)
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (initial == null) "Новое напоминание" else "Изменить напоминание") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            OutlinedTextField(title, { title = it.take(160) }, label = { Text("Название") }, singleLine = true)
            OutlinedTextField(details, { details = it.take(4000) }, label = { Text(if(medical) "Указания врача, документы и детали" else "Описание") }, modifier=Modifier.fillMaxWidth())
            Text("Действие при нажатии на уведомление")
            ReminderRoute.choices.forEach { (value, label) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = actionType == value, onClick = { actionType = value })
                    Text(label)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(hour, { hour = it.take(2).filter(Char::isDigit) }, label = { Text("Часы") }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = h == null || h !in 0..23)
                OutlinedTextField(minute, { minute = it.take(2).filter(Char::isDigit) }, label = { Text("Минуты") }, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = min == null || min !in 0..59)
            }
            if (medical) {
                OutlinedTextField(eventDate,{eventDate=it.take(10)},label={Text("Дата события (ДД.ММ.ГГГГ)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                if (actionType == MedicalEvents.DOCTOR) Text("Основное напоминание накануне, если до приёма остаётся больше суток. Предложение отчёта можно отклонить.",color=Muted)
            } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = !monthly, onClick = { monthly = false }, label = { Text("По неделям") })
                FilterChip(selected = monthly, onClick = { monthly = true }, label = { Text("Ежемесячно") })
            }
            if (monthly) {
                OutlinedTextField(day, { day = it.take(2).filter(Char::isDigit) }, label = { Text("Число месяца (1–31)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = date == null || date !in 1..31, singleLine = true)
                Text("Если такого числа нет, напоминание придёт в последний день месяца.", color = Muted, fontSize = 12.sp)
            } else {
                listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").forEachIndexed { i, label ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(mask and (1 shl i) != 0, { mask = if (it) mask or (1 shl i) else mask and (1 shl i).inv() })
                        Text(label)
                    }
                }
            }
            }
            Text("Android может доставлять уведомления с задержкой из-за энергосбережения.", color = Muted, fontSize = 12.sp)
        }
    }, confirmButton = { TextButton(enabled = valid, onClick = {
        val eventAt=event?.toInstant()?.toEpochMilli()
        val unchanged=eventAt!=null && initial?.medicalAt==eventAt && initial?.actionType==actionType
        val notifyAt=if(unchanged)initial?.medicalNotifyAt else event?.let{ MedicalEvents.notificationTime(actionType,it,java.time.ZonedDateTime.now(it.zone)) }
        onSave(Reminder(id = initial?.id ?: 0, enabled = initial?.enabled ?: true, title = title.trim(), details = details.trim(), hour = requireNotNull(h), minute = requireNotNull(min), weekdaysMask = if (medical || monthly) 127 else mask, monthDay = if (!medical && monthly) requireNotNull(date) else 0, actionType = actionType,medicalAt=eventAt,medicalNotifyAt=notifyAt,reportOfferResolved=unchanged && initial?.reportOfferResolved==true))
    }) { Text("Сохранить") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
}

@Composable private fun ConfirmDelete(message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Подтверждение удаления") }, text = { Text(message) }, confirmButton = { TextButton(onClick = onConfirm) { Text("Удалить", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
}

@Composable private fun TrendChart(rows: List<Measurement>) {
    val sorted = remember(rows) { PersonalAnalytics.chartRows(rows) }
    if (sorted.size < 2) return
    val values = sorted.map { it.value1 }
    val chartMuted = Muted
    val chartMint = Mint
    val low = values.min() - 5.0
    val high = values.max() + 5.0
    val first = sorted.first().measuredAt
    val last = sorted.last().measuredAt
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(12.dp)) {
        Text("Единица измерения: " + sorted.first().unit, color = Muted, fontSize = 11.sp)
        Canvas(Modifier.fillMaxWidth().height(170.dp).padding(8.dp)) {
            val left = 8f; val right = size.width - 8f; val top = 8f; val bottom = size.height - 8f
            for (i in 0..3) {
                val y = top + (bottom - top) * i / 3f
                drawLine(chartMuted.copy(alpha = 0.18f), androidx.compose.ui.geometry.Offset(left, y), androidx.compose.ui.geometry.Offset(right, y), 1f)
            }
            val range = (high - low).coerceAtLeast(1.0)
            val path = Path()
            values.forEachIndexed { index, value ->
                val x = left + (right - left) * PersonalAnalytics.timeFraction(sorted[index].measuredAt, first, last)
                val y = bottom - ((value - low) / range).toFloat() * (bottom - top)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                drawCircle(chartMint, 4f, androidx.compose.ui.geometry.Offset(x, y))
            }
            drawPath(path, chartMint, style = Stroke(width = 3f))
        }
        ChartTimeCaption(sorted, rows.size)
        }
    }
}

@Composable private fun ChartTimeCaption(sorted: List<Measurement>, total: Int) {
    if (sorted.isEmpty()) return
    Text("С " + dateTime(sorted.first().measuredAt), color = Muted, fontSize = 11.sp)
    Text("По " + dateTime(sorted.last().measuredAt), color = Muted, fontSize = 11.sp)
    val caption = if (sorted.size < total) russianQuantity(R.plurals.last_measurements, sorted.size) + " из $total"
        else "На графике: " + russianQuantity(R.plurals.measurements, sorted.size)
    Text(caption, color = Muted, fontSize = 11.sp)
    if (sorted.first().measuredAt == sorted.last().measuredAt)
        Text("Измерения сделаны в одно время; точки могут совпадать.", color = Muted, fontSize = 11.sp)
}

@Composable private fun PressureTrend(rows: List<Measurement>) {
    val chartMuted = Muted
    val chartMint = Mint
    val chartSky = Sky
    val sorted = remember(rows) { PersonalAnalytics.chartRows(rows.filter { it.value2 != null }) }
    if (sorted.size < 2) return
    val high = kotlin.math.ceil((sorted.maxOf { it.value1 } + 5.0) / 10.0) * 10
    val low = kotlin.math.floor((sorted.minOf { it.value2!! } - 5.0) / 10.0) * 10
    val start = sorted.first().measuredAt
    val end = sorted.last().measuredAt
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("● Верхнее", color = Mint, fontSize = 12.sp)
                Text("● Нижнее", color = Sky, fontSize = 12.sp)
            }
            Row(Modifier.fillMaxWidth().height(170.dp)) {
                Column(Modifier.fillMaxHeight().width(42.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    for (i in 0..4) Text(HealthValueFormat.vital(high - (high - low) * i / 4.0), color = Muted, fontSize = 10.sp)
                }
                Canvas(Modifier.weight(1f).fillMaxHeight().padding(vertical = 8.dp, horizontal = 4.dp)) {
                    for (i in 0..4) {
                        val y = size.height * i / 4f
                        drawLine(chartMuted.copy(alpha = .18f), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), 1f)
                    }
                    fun drawSeries(values: List<Double>, color: Color) {
                        val path = Path()
                        values.forEachIndexed { index, value ->
                            val x = PersonalAnalytics.timeFraction(sorted[index].measuredAt, start, end) * size.width
                            val y = size.height * (1 - (value - low) / (high - low)).toFloat()
                            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            drawCircle(color, 3f, androidx.compose.ui.geometry.Offset(x, y))
                        }
                        drawPath(path, color, style = Stroke(width = 2f))
                    }
                    drawSeries(sorted.map { it.value1 }, chartMint)
                    drawSeries(sorted.map { it.value2!! }, chartSky)
                }
            }
            ChartTimeCaption(sorted, rows.size)
            Text("мм рт. ст.", color = Muted, fontSize = 11.sp)
        }
    }
}


/** A local comparison selected by the user; does not create or alter medical records. */
@Composable private fun EventComparisonCard(items: List<Measurement>, reminders: List<Reminder>, days: Int) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableLongStateOf(0L) }
    var customAt by rememberSaveable { mutableLongStateOf(0L) }
    var customTitle by rememberSaveable { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val now = System.currentTimeMillis()
    val events = reminders.filter {
        MedicalEvents.isMedical(it.actionType) && (it.medicalAt ?: Long.MAX_VALUE) <= now
    }.sortedByDescending { it.medicalAt }
    val event = events.firstOrNull { it.id == selectedId }
    val at = if (selectedId != 0L) event?.medicalAt else customAt.takeIf { it > 0L }
    val name = if (selectedId != 0L) event?.title.orEmpty() else customTitle.trim()
    Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Panel),
        shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Event, null)
                Spacer(Modifier.width(6.dp))
                Text("Сравнение до и после события", modifier = Modifier.weight(1f))
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            }
            if (expanded) {
                Text("Выберите медицинское событие или укажите дату изменения привычек, питания или лечения.", color = Muted)
                if (events.isNotEmpty()) {
                    Box {
                        OutlinedButton(onClick = { menuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Выбрать медицинское событие")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            events.forEach { row ->
                                DropdownMenuItem(text = {
                                    Text(row.title + " · " + MedicalEvents.dateLabel(requireNotNull(row.medicalAt)))
                                }, onClick = { selectedId = row.id; menuOpen = false })
                            }
                        }
                    }
                }
                OutlinedButton(onClick = {
                    val cal = java.util.Calendar.getInstance().apply {
                        timeInMillis = at ?: System.currentTimeMillis()
                    }
                    android.app.DatePickerDialog(context, { _, y, month, day ->
                        cal.set(y, month, day)
                        android.app.TimePickerDialog(context, { _, hour, minute ->
                            cal.set(java.util.Calendar.HOUR_OF_DAY, hour)
                            cal.set(java.util.Calendar.MINUTE, minute)
                            cal.set(java.util.Calendar.SECOND, 0)
                            cal.set(java.util.Calendar.MILLISECOND, 0)
                            customAt = cal.timeInMillis
                            selectedId = 0L
                        }, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE), true).show()
                    }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH))
                        .apply { datePicker.maxDate = System.currentTimeMillis() }.show()
                }, modifier = Modifier.fillMaxWidth()) { Text("Указать дату и время") }
                if (selectedId == 0L && customAt > 0L) {
                    OutlinedTextField(customTitle, { customTitle = it.take(160) },
                        label = { Text("Название события") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                }
                if (at != null) {
                    Text((name.ifBlank { "Выбранное событие" }) + " · " + dateTime(at), fontWeight = FontWeight.SemiBold)
                    val windows = PersonalAnalytics.eventWindows(now, at, days)
                    if (windows == null) {
                        Text("Для сравнения нужны два завершённых периода одинаковой длительности. После события ещё недостаточно времени.", color = Muted)
                    } else {
                        Text("До: " + dateTime(windows.prior.first) + " — " + dateTime(windows.prior.last), color = Muted)
                        Text("После: " + dateTime(windows.current.first) + " — " + dateTime(windows.current.last), color = Muted)
                        val before = remember(items, windows) { PersonalAnalytics.rows(items, windows.prior) }
                        val after = remember(items, windows) { PersonalAnalytics.rows(items, windows.current) }
                        listOf("Давление", "Пульс", "Вес").forEach { type ->
                            val old = PersonalAnalytics.mean(before, type)
                            val recent = PersonalAnalytics.mean(after, type)
                            fun number(value: Double) = if (type == "Вес") fmt(value) else HealthValueFormat.vital(value)
                            fun meanLabel(mean: PersonalAnalytics.Mean?, count: Int): String =
                                if (mean == null) {
                                    if (count == 0) "Нет записей" else "Несопоставимые единицы"
                                } else number(mean.first) + (mean.second?.let { "/" + number(it) } ?: "") + " " + mean.unit
                            fun delta(value: Double): String {
                                val rendered = number(value)
                                return if (value > 0 && rendered !in listOf("0", "0,0", "0.0")) "+$rendered" else rendered
                            }
                            val beforeCount = before.count { it.type == type }
                            val afterCount = after.count { it.type == type }
                            Text(type, fontWeight = FontWeight.SemiBold)
                            Text("До: " + meanLabel(old, beforeCount) + " · записей: $beforeCount")
                            Text("После: " + meanLabel(recent, afterCount) + " · записей: $afterCount")
                            if (PersonalAnalytics.comparable(recent, old) && recent != null && old != null) {
                                val second = if (recent.second != null && old.second != null) "/" + delta(recent.second - old.second) else ""
                                Text("Разница средних: " + delta(recent.first - old.first) + second + " " + recent.unit, color = Mint)
                            } else Text("Недостаточно сопоставимых записей для сравнения.", color = Muted)
                        }
                    }
                } else if (selectedId != 0L) Text("Событие больше недоступно. Выберите другое.", color = Muted)
                Text("Разница показателей не доказывает влияние события и не является основанием менять лечение.", color = Muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable private fun AnalyticsScreen(items: List<Measurement>, intakes: List<MedicationIntake>, reminders: List<Reminder>, dao: HealthDao, onPdf: (Int) -> Unit, onCsv: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
    var period by rememberSaveable { mutableIntStateOf(30) }
    var detailsExpanded by rememberSaveable { mutableStateOf(false) }
    var comparisonExpanded by rememberSaveable { mutableStateOf(false) }
    val now = remember(period, items) { System.currentTimeMillis() }
    val windows = remember(now, period) { PersonalAnalytics.windows(now, period) }
    val filtered = remember(items, windows) { PersonalAnalytics.rows(items, windows.current) }
    val previous = remember(items, windows) { PersonalAnalytics.rows(items, windows.prior) }
    Text("Аналитика", style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 8.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(7,14,30,90,365).forEach { days -> FilterChip(selected = period == days, onClick = { period = days }, label = { Text(russianQuantity(R.plurals.days, days)) }) } }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { onPdf(period) }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.PictureAsPdf, null); Spacer(Modifier.width(3.dp)); Text("Отчёт врачу") }
    }
    OutlinedButton(onClick = onCsv, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.TableChart, null); Spacer(Modifier.width(7.dp)); Text("Экспорт измерений в CSV") }
    if (filtered.isEmpty()) Text("За выбранный период записей нет.", color = Muted, modifier = Modifier.padding(top = 12.dp))
    Text("С " + dateTime(windows.current.first) + " по " + dateTime(windows.current.last),
        color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
    val pressure = filtered.filter { it.type == "Давление" && it.value2 != null }.sortedBy { it.measuredAt }
    val summaryTypes = listOf("Давление", "Пульс", "Вес")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val effectiveWidth = maxWidth.value / maxOf(1f, androidx.compose.ui.platform.LocalDensity.current.fontScale)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AnalyticsSummaryCard("Давление", filtered, Modifier.fillMaxWidth())
            if (effectiveWidth >= 320f) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnalyticsSummaryCard("Пульс", filtered, Modifier.weight(1f))
                    AnalyticsSummaryCard("Вес", filtered, Modifier.weight(1f))
                }
            } else {
                AnalyticsSummaryCard("Пульс", filtered, Modifier.fillMaxWidth())
                AnalyticsSummaryCard("Вес", filtered, Modifier.fillMaxWidth())
            }
        }
    }
    if (pressure.size >= 2 && pressure.map { it.unit }.distinct().size == 1) {
        Text("Динамика давления", fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
        PressureTrend(pressure)
    } else if (pressure.isNotEmpty()) {
        Text("Для графика давления нужны сопоставимые измерения в одинаковых единицах.",
            color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
    }
    AnalyticsDisclosure("Сравнение периодов", "analytics-comparison", comparisonExpanded) { comparisonExpanded = !comparisonExpanded }
    if (comparisonExpanded) {
    Text("Текущий: ${dateTime(windows.current.first)} — ${dateTime(windows.current.last)}", color = Muted, fontSize = 11.sp)
    Text("Предыдущий: ${dateTime(windows.prior.first)} — ${dateTime(windows.prior.last)}", color = Muted, fontSize = 11.sp)
    summaryTypes.forEach { type ->
        val recentMean = PersonalAnalytics.mean(filtered, type)
        val priorMean = PersonalAnalytics.mean(previous, type)
        val recentCount = filtered.count { it.type == type }
        val priorCount = previous.count { it.type == type }
        fun display(v: Double) = if (type == "Давление" || type == "Пульс") HealthValueFormat.vital(v) else fmt(v)
        fun meanText(mean: PersonalAnalytics.Mean?, count: Int): String =
            if (mean == null) { if (count == 0) "Нет записей" else "Несопоставимые единицы" }
            else display(mean.first) + (mean.second?.let { "/" + display(it) } ?: "") + " " + mean.unit
        Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(type, color = Muted, fontSize = 13.sp)
                Text(meanText(recentMean, recentCount), fontWeight = FontWeight.Bold, fontSize = 23.sp)
                Text("Текущий период · записей: $recentCount", color = Muted, fontSize = 12.sp)
                Text("Предыдущий: ${meanText(priorMean, priorCount)}", fontSize = 14.sp)
                Text("Записей: $priorCount", color = Muted, fontSize = 12.sp)
                if (PersonalAnalytics.comparable(recentMean, priorMean) && recentMean != null && priorMean != null) {
                    fun signed(value: Double): String {
                        val displayed = display(value)
                        return if (value > 0 && displayed != "0" && displayed != "0,0" && displayed != "0.0") "+$displayed" else displayed
                    }
                    val delta = signed(recentMean.first - priorMean.first)
                    val second = if (recentMean.second != null && priorMean.second != null) "/" + signed(recentMean.second - priorMean.second) else ""
                    Text("Разница средних: $delta$second ${recentMean.unit}", color = Mint, fontSize = 13.sp)
                } else Text("Недостаточно сопоставимых записей для сравнения.", color = Muted, fontSize = 12.sp)
            }
        }
    }
    }
    EventComparisonCard(items, reminders, period)
    AnalyticsDisclosure("Подробности измерений", "analytics-details", detailsExpanded) { detailsExpanded = !detailsExpanded }
    if (detailsExpanded) {
    if (pressure.isNotEmpty() && pressure.map { it.unit }.distinct().size == 1) {
        ru.health360.app.data.PressureStats.byTimeOfDay(pressure, java.time.ZoneId.systemDefault()).forEach { stat ->
            InfoCard(stat.label, "${HealthValueFormat.vital(stat.systolic)}/${HealthValueFormat.vital(stat.diastolic)} мм рт. ст.", "Записей: ${stat.count} · ${stat.hours}")
        }
     }
    filtered.groupBy { it.type }.toSortedMap().forEach { (type, list) ->
        val sorted = list.sortedBy { it.measuredAt }; val latest = sorted.last(); val first = sorted.first()
        InfoCard(type, measurementValue(latest), "Записей: ${list.size} · С ${dateTime(first.measuredAt)}")
        if (list.size >= 2 && type != "Давление" && list.map { it.unit }.distinct().size == 1) { Text("Динамика: ${if (type == "Пульс") HealthValueFormat.vital(first.value1) else fmt(first.value1)} → ${if (type == "Пульс") HealthValueFormat.vital(latest.value1) else fmt(latest.value1)} ${latest.unit}", color = Mint, fontSize = 12.sp) ; TrendChart(sorted) }
    }
    }
    val recentPressure = pressure.takeLast(7)
    val insights = buildList {
        if (recentPressure.isNotEmpty()) {
            val latest = recentPressure.last()
            add("Последнее сохранённое давление: ${measurementValue(latest)}.")
        }
        val sleep = filtered.filter { it.type == "Сон" }.sortedBy { it.measuredAt }
        if (sleep.size >= 2 && sleep.map { it.unit }.distinct().size == 1) add("Средняя длительность сна по внесённым записям: ${String.format(Locale.getDefault(), "%.1f", sleep.map { it.value1 }.average())} ч.")
        val weight = filtered.filter { it.type == "Вес" }.sortedBy { it.measuredAt }
        if (weight.size >= 2 && weight.map { it.unit }.distinct().size == 1) add("Изменение веса между первой и последней записью: ${String.format(Locale.getDefault(), "%+.1f", weight.last().value1 - weight.first().value1)} кг.")
        if (isEmpty()) add("Пока недостаточно данных для автоматических наблюдений.")
    }
    Card(Modifier.fillMaxWidth().padding(top = 10.dp), colors = CardDefaults.cardColors(containerColor = PanelRaised), shape = RoundedCornerShape(18.dp)) { Column(Modifier.padding(15.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Lightbulb, null, tint = Mint); Spacer(Modifier.width(8.dp)); Text("Наблюдения", color = Mint, fontWeight = FontWeight.Bold) }
        Text("Наблюдения по сохранённым данным. Они не устанавливают причины изменений, не являются диагнозом и не заменяют врача.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp, bottom = 8.dp))
        insights.forEach { Text("• $it", color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp)) }
        Text("Отметок приёма препаратов за всё время: ${intakes.size}", color = Mint, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    } }
    Text("При резком ухудшении самочувствия или тревожных симптомах обращайтесь за медицинской помощью. Не меняйте препараты по выводам приложения.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 12.dp))
    HealthConnectCard(items, dao)
    }
}

@Composable private fun AnalyticsSummaryCard(type: String, records: List<Measurement>, modifier: Modifier) {
    val mean = remember(records, type) { PersonalAnalytics.mean(records, type) }
    val count = records.count { it.type == type }
    fun display(value: Double) = if (type == "Давление" || type == "Пульс") HealthValueFormat.vital(value) else fmt(value)
    Card(modifier, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(when (type) {
                    "Давление" -> Icons.Default.MonitorHeart
                    "Пульс" -> Icons.Default.FavoriteBorder
                    else -> Icons.Default.FitnessCenter
                }, null, tint = Mint, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(6.dp))
                Text(when (type) {
                    "Давление" -> "Среднее давление"
                    "Пульс" -> "Средний пульс"
                    else -> "Средний вес"
                }, color = Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
            if (mean != null) {
                Text(display(mean.first) + (mean.second?.let { "/" + display(it) } ?: ""),
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(mean.unit, color = Muted, style = MaterialTheme.typography.bodySmall)
            } else {
                Text(if (count == 0) "Нет записей" else "Несопоставимые единицы",
                    style = MaterialTheme.typography.bodyLarge)
            }
            Text("Записей: " + count, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable private fun AnalyticsDisclosure(title: String, tag: String, expanded: Boolean, onToggle: () -> Unit) {
    Card(onClick = onToggle, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
        .semantics { testTagsAsResourceId = true }.testTag(tag),
        shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                if (expanded) "Свернуть" else "Развернуть", tint = Mint)
        }
    }
}

@Composable private fun ArchiveScreen(items: List<HealthDocument>, busy: Boolean, onAdd: () -> Unit, onOpen: (HealthDocument) -> Unit, onDelete: (Long) -> Unit) {
    var deleting by remember { mutableStateOf<HealthDocument?>(null) }
    var details by remember { mutableStateOf<HealthDocument?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    ScreenTitle("Медицинский архив", "Новые PDF и фотографии сохраняются в приложении; прежние ссылки остаются доступными")
    Button(enabled = !busy, onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Добавить PDF или фото") }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (items.isEmpty()) Text("Архив пока пуст. Добавьте результаты анализов, заключения или снимки.", color = Muted, modifier = Modifier.padding(top = 18.dp))
    LazyColumn { items(items, key = { it.id }) { doc ->
        val owned = Uri.parse(doc.uri).authority == context.packageName + ".archive"
        Card(Modifier.fillMaxWidth().padding(vertical = 5.dp), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(when (doc.mimeType) { "application/pdf" -> Icons.Default.PictureAsPdf; DocumentStore.manualLabMime -> Icons.Default.Description; else -> Icons.Default.Image }, null, tint = Mint)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(doc.title, fontWeight = FontWeight.SemiBold)
                        Text(dateTime(doc.addedAt), color = Muted, fontSize = 11.sp)
                        Text(if (doc.mimeType == DocumentStore.manualLabMime) "Введено вручную" else if (owned) "Копия в архиве" else "Ссылка на исходный файл", color = Muted, fontSize = 11.sp)
                    }
                    IconButton(onClick = { if (doc.mimeType == DocumentStore.manualLabMime) details = doc else onOpen(doc) }) { Icon(Icons.Default.OpenInNew, "Открыть документ") }
                    IconButton(enabled = !busy, onClick = { deleting = doc }) { Icon(Icons.Default.Delete, "Удалить документ") }
                }
                if (doc.note.isNotBlank()) TextButton(onClick = { details = doc }) { Text("Посмотреть текст и заметки") }
            }
        }
    } }
    deleting?.let { doc -> ConfirmDelete("Удалить «${doc.title}» из архива? Исходный внешний файл останется.", { deleting = null }) { onDelete(doc.id); deleting = null } }
    details?.let { doc ->
        AlertDialog(onDismissRequest = { details = null }, title = { Text(doc.title) },
            text = { Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) { Text(doc.note) } },
            confirmButton = { TextButton(onClick = { details = null }) { Text("Закрыть") } })
    }
}

data class BackupPayload(
    val formatVersion: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val measurements: List<Measurement> = emptyList(),
    val medicines: List<Medicine> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
    val intakes: List<MedicationIntake> = emptyList(),
    val archive: List<BackupDocument>? = null,
    val appearanceMode: String? = null
)


@Composable private fun AboutAppScreen(version: String, updateEnabled: Boolean, onUpdateEnabled: (Boolean) -> Unit, updateStatus: String, checking: Boolean, updateTag: String?, onCheck: () -> Unit, onErase: () -> Unit, busy: Boolean, onRemoveLegacyModel: (() -> Unit)? = null) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var erase by remember { mutableStateOf(false) }
    var eraseText by remember { mutableStateOf("") }
    if (erase) AlertDialog(onDismissRequest = { erase = false; eraseText = "" }, title = { Text("Удалить все записи?") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Будут удалены измерения, препараты, журнал приёма, напоминания и медицинский архив приложения. Исходные внешние файлы и созданные резервные копии останутся. Для восстановления нужна резервная копия. Введите УДАЛИТЬ.")
            OutlinedTextField(eraseText, { eraseText = it }, singleLine = true)
        } }, confirmButton = { TextButton(enabled = eraseText == "УДАЛИТЬ" && !busy, onClick = { erase = false; eraseText = ""; onErase() }) { Text("Удалить", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(onClick = { erase = false; eraseText = "" }) { Text("Отмена") } })
    var licenseName by remember { mutableStateOf<String?>(null) }
    val licenseFiles = remember { listOf("Components.txt" to "Сторонние компоненты", "Apache-2.0.txt" to "Apache License 2.0", "Tesseract.txt" to "Tesseract OCR", "Leptonica.txt" to "Leptonica", "libpng.txt" to "libpng", "IJG-libjpeg.txt" to "Independent JPEG Group", "SQLCipher-Android.txt" to "SQLCipher for Android", "SQLCipher-Core.txt" to "SQLCipher core", "LibTomCrypt.txt" to "LibTomCrypt", "Checker-Qual.txt" to "Checker Framework qualifiers (MIT)", "Health-Connect-Protobuf.txt" to "Health Connect external Protobuf", "DataStore-Protobuf.txt" to "DataStore external Protobuf", "JSR305-BSD.txt" to "JSR305 (BSD)", "ZXing-NOTICE.txt" to "ZXing NOTICE") }
    licenseName?.let { name ->
        val content = remember(name) { runCatching { context.assets.open("licenses/$name").bufferedReader().use { it.readText() } }.getOrElse { "Не удалось открыть текст лицензии" } }
        AlertDialog(onDismissRequest = { licenseName = null }, title = { Text(licenseFiles.firstOrNull { it.first == name }?.second ?: "Лицензия") }, text = { Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) { Text(content, fontSize = 12.sp) } }, confirmButton = { TextButton(onClick = { licenseName = null }) { Text("Закрыть") } })
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)
    ) {
        item {
            ScreenTitle("О приложении", "Сведения о разработчике, назначении и правилах использования")
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("МОЁ ЗДОРОВЬЕ", color = Mint, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("Версия $version", color = Muted, fontSize = 12.sp)
                    Text("Разработчик", color = Muted, fontSize = 12.sp)
                    Text("Антон Ильинов", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text("Связь с разработчиком", color = Muted, fontSize = 12.sp)
                    TextButton(onClick = { uriHandler.openUri("mailto:antonili882@gmail.com?subject=Моё%20здоровье") }) {
                        Icon(Icons.Default.Email, null)
                        Spacer(Modifier.width(8.dp))
                        Text("antonili882@gmail.com")
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Обновления", color = Mint, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Автоматически проверять при открытии приложения (не чаще раза в сутки)", Modifier.weight(1f), fontSize = 13.sp)
                        Switch(checked = updateEnabled, onCheckedChange = onUpdateEnabled)
                    }
                    OutlinedButton(onClick = onCheck, enabled = !checking, modifier = Modifier.fillMaxWidth()) { Text(if (checking) "Проверка…" else "Проверить обновления") }
                    if (updateStatus.isNotBlank()) Text(updateStatus, color = Muted, fontSize = 12.sp)
                    if (updateTag != null) TextButton(onClick = { runCatching { uriHandler.openUri(UpdateChecker.releaseUrl(updateTag)) } }) { Text("Открыть стабильный релиз $updateTag") }
                    Text("Проверяется только номер версии на GitHub. Медицинские данные не передаются. Установка — только по вашему решению из доверенного источника.", color = Muted, fontSize = 11.sp)
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Управление данными", color = Mint, fontWeight = FontWeight.SemiBold)
                    Text("При необходимости можно удалить все локальные записи. Оригинальные внешние документы и экспортированные файлы не удаляются.", color = Muted, fontSize = 12.sp)
                    OutlinedButton(onClick = { eraseText = ""; erase = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Удалить все записи дневника", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        item {
            AboutInfoCard("Назначение приложения",
                "«Моё здоровье» — персональный электронный журнал для самостоятельной записи и просмотра показателей здоровья, сведений о препаратах, напоминаний, документов и результатов анализов. Приложение предоставляет справочные инструменты и не оказывает медицинские услуги.")
        }
        item {
            AboutInfoCard("Важное медицинское предупреждение",
                "Приложение не является медицинским изделием, медицинской организацией или заменой консультации врача. Оно не предназначено для диагностики, лечения, профилактики заболеваний или принятия решений о назначении, отмене и изменении дозировок лекарств. Графики, средние значения, распознавание текста и персональная аналитика могут содержать ошибки и не должны использоваться как единственное основание для медицинских решений. При ухудшении самочувствия обратитесь за медицинской помощью; при неотложном состоянии вызовите экстренную службу.")
        }
        item {
            AboutInfoCard("Совместимость",
                "Приложение не требует Google Play Services, Google-аккаунта, Firebase или Google Play Integrity. Дневник, лекарства, напоминания, архив и локальный помощник работают на устройстве. Health Connect — необязательная интеграция: если поставщик Health Connect отсутствует, импорт шагов и сна просто недоступен.")
        }
        item {
            AboutInfoCard("Данные и конфиденциальность",
                "Записи дневника, список препаратов, напоминания и журнал приёма сохраняются в локальной зашифрованной базе SQLCipher. Ключ защищён Android Keystore. Для переноса на другое устройство нужна резервная копия. Отдельно хранимые фотографии, PDF и экспортированные отчёты не шифруются этой базой. Приложение не предоставляет разработчику доступ к этим записям через личный кабинет. По выбору пользователя файлы резервных копий и отчёты могут сохраняться или передаваться через другие приложения и сервисы — их обработка регулируется правилами соответствующих сервисов. Языковые файлы OCR входят в APK; фотографии и результаты распознаются локально, без отправки по сети. При подключении Health Connect чтение отдельных показателей возможно только после выдачи пользователем соответствующих разрешений.")
        }
        item {
            AboutInfoCard("Персональная аналитика",
                "Расчёты выполняются на устройстве по сохранённым записям. Интернет и отдельная нейросеть для них не нужны. Сравнение периодов отражает измерения, а не причину изменений.")
            if (onRemoveLegacyModel != null) OutlinedButton(onClick = onRemoveLegacyModel, modifier = Modifier.fillMaxWidth()) { Text("Освободить память от прежней нейросети") }
            AboutInfoCard("Ответственность и ограничения",
                "Пользователь самостоятельно проверяет правильность введённых данных, распознанного текста, расчётов и экспортированных отчётов. Разработчик не гарантирует абсолютную точность, полноту, бесперебойную работу или пригодность приложения для конкретной медицинской задачи. В пределах, допускаемых применимым законодательством, разработчик не отвечает за решения, принятые исключительно на основании информации приложения, ошибки исходных данных, потерю данных вследствие действий пользователя, неисправности устройства или сторонних сервисов. Этот раздел не ограничивает права потребителя и не исключает ответственность, которую нельзя ограничить по закону.")
        }
        item {
            AboutInfoCard("Резервные копии и удаление данных",
                "Создавайте резервные копии и храните их в надёжном месте вне телефона. Новые копии не зашифрованы и содержат медицинские данные. Для ранее созданной защищённой копии потребуется прежний пароль. Полная копия включает фото, PDF и текст анализов архива (до 512 МиБ вложений). Удаление приложения или очистка его данных может привести к удалению локальных записей. Экспортированные копии, документы и файлы, сохранённые в других приложениях или облачных хранилищах, необходимо удалять отдельно.")
        }
        item {
            AboutInfoCard("Разрешения",
                "Уведомления используются для напоминаний. Доступ к Health Connect запрашивается отдельно и только для выбранных показателей. Доступ к выбранным пользователем PDF-файлам и изображениям нужен для медицинского архива и распознавания анализов.")
        }
        item {
            Text("Используя приложение, вы подтверждаете, что ознакомились с его назначением и ограничениями. Политика конфиденциальности и условия использования доступны также в публичном репозитории проекта.",
                color = Muted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 4.dp))
            OutlinedButton(onClick = { uriHandler.openUri("https://github.com/ant16300/myhealth360/blob/main/PRIVACY.md") }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Policy, null)
                Spacer(Modifier.width(8.dp))
                Text("Политика конфиденциальности")
            }
            OutlinedButton(onClick = { uriHandler.openUri("https://github.com/ant16300/myhealth360/blob/main/TERMS.md") }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Description, null)
                Spacer(Modifier.width(8.dp))
                Text("Условия использования")
            }
            Text("Лицензии сторонних компонентов", color = Mint, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
            licenseFiles.forEach { (name, label) ->
                TextButton(onClick = { licenseName = name }, modifier = Modifier.fillMaxWidth()) { Text(label) }
            }
            Text("© 2026 Антон Ильинов. Все права защищены.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            Text("Уведомление относится к собственным материалам приложения в пределах принадлежащих автору прав. Сторонние компоненты распространяются на условиях их собственных лицензий.", color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable private fun AboutInfoCard(title: String, body: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = Mint, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(body, color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}
