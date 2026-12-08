package ru.health360.app.health

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.PermissionController
import kotlinx.coroutines.launch
import ru.health360.app.data.HealthDao
import ru.health360.app.data.Measurement
import java.time.Duration
import java.time.Instant

@Composable
fun HealthConnectCard(items: List<Measurement>, dao: HealthDao) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val permissions = remember {
        setOf(
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.getReadPermission(SleepSessionRecord::class)
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        if (granted.containsAll(permissions)) {
            scope.launch {
                runCatching { syncHealthConnect(context, dao, items) }
                    .onSuccess { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                    .onFailure { Toast.makeText(context, "Health Connect: ${it.message}", Toast.LENGTH_LONG).show() }
            }
        } else Toast.makeText(context, "Доступ к шагам и сну не предоставлен", Toast.LENGTH_LONG).show()
    }
    Card(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(15.dp)) {
            Text("Health Connect", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text("Импорт шагов и длительности сна за последние 24 часа. Доступ выдаётся отдельно и может быть отозван в настройках.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
            Button(onClick = {
                val status = HealthConnectClient.getSdkStatus(context)
                if (status == HealthConnectClient.SDK_AVAILABLE) permissionLauncher.launch(permissions)
                else Toast.makeText(context, "Health Connect недоступен. Проверьте, установлен ли он и обновлён ли на устройстве.", Toast.LENGTH_LONG).show()
            }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Sync, null); Spacer(Modifier.width(8.dp)); Text("Подключить и синхронизировать") }
        }
    }
}

private suspend fun syncHealthConnect(context: Context, dao: HealthDao, existing: List<Measurement>): String {
    val client = HealthConnectClient.getOrCreate(context)
    val permissions = setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class)
    )
    val granted = client.permissionController.getGrantedPermissions()
    check(granted.containsAll(permissions)) { "Разрешения Health Connect не выданы" }
    val end = Instant.now()
    val start = end.minus(Duration.ofHours(24))
    val range = TimeRangeFilter.between(start, end)
    val steps = client.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), range))[StepsRecord.COUNT_TOTAL] ?: 0L
    val sleepRecords = client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, timeRangeFilter = range)).records
    val sleepHours = sleepRecords.sumOf { Duration.between(it.startTime, it.endTime).toMinutes().coerceAtLeast(0) } / 60.0
    val dayStart = System.currentTimeMillis() - Duration.ofHours(24).toMillis()
    var added = 0
    if (steps > 0 && existing.none { it.type == "Шаги" && it.note.contains("Health Connect") && it.measuredAt >= dayStart }) {
        dao.addMeasurement(Measurement(type = "Шаги", value1 = steps.toDouble(), unit = "шагов", note = "Импортировано из Health Connect")); added++
    }
    if (sleepHours > 0 && existing.none { it.type == "Сон" && it.note.contains("Health Connect") && it.measuredAt >= dayStart }) {
        dao.addMeasurement(Measurement(type = "Сон", value1 = sleepHours, unit = "ч", note = "Импортировано из Health Connect за 24 часа")); added++
    }
    return if (added == 0) "Новых данных нет или они уже импортированы. Шагов за 24 ч: $steps; сон: ${"%.1f".format(sleepHours)} ч." else "Импортировано записей: $added. Шагов: $steps; сон: ${"%.1f".format(sleepHours)} ч."
}
