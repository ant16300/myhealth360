package ru.health360.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.health360.app.data.MedicationEvents
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun MedicationEventDialog(event:MedicationEvents.Event,alreadyConfirmed:Set<Long>,busy:Boolean,
    failed:Boolean,onConfirm:(List<Long>)->Unit,onLater:()->Unit,onDismiss:()->Unit) {
    var selected by rememberSaveable(event.occurrence){mutableStateOf(arrayListOf<Long>())}
    val eligible=event.entries.filter{it.confirm && it.medicineId !in alreadyConfirmed}.map{it.medicineId}.toSet()
    val chosen=selected.filter{it in eligible}
    val time=Instant.ofEpochMilli(event.occurrence).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false,
            dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val safeInsets = WindowInsets.safeDrawing.union(WindowInsets.ime).union(WindowInsets(bottom = 56.dp))
            Column(Modifier.fillMaxSize().windowInsetsPadding(safeInsets)
                .padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !busy, onClick = onDismiss) { Text("Отмена") }
                Text(if (eligible.isEmpty()) "Приём препаратов" else "Подтвердить приём",
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(time, style = MaterialTheme.typography.titleMedium)
                    if (eligible.isNotEmpty()) Text("Отметьте только фактически принятые препараты.")
                    event.entries.forEach { entry ->
                        Card(Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_nav_pill), null,
                                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(entry.name, style = MaterialTheme.typography.titleMedium)
                                    Text(entry.dose.ifBlank { "Доза не указана" }, color = MaterialTheme.colorScheme.primary)
                                    when {
                                        entry.medicineId in alreadyConfirmed -> Text("Приём уже отмечен")
                                        !entry.confirm -> Text("Подтверждение не требуется")
                                    }
                                }
                                if (entry.medicineId in eligible) Checkbox(
                                    checked = entry.medicineId in chosen, enabled = !busy,
                                    modifier = Modifier.semantics { testTagsAsResourceId = true }
                                        .testTag("medication-choice-" + entry.medicineId),
                                    onCheckedChange = { checked ->
                                        selected = ArrayList(chosen).apply {
                                            if (checked) add(entry.medicineId) else remove(entry.medicineId)
                                        }
                                    })
                            }
                        }
                    }
                }
                if (failed) Text("Не удалось сохранить выбранные отметки. Повторите попытку.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Button(enabled = !busy && (eligible.isEmpty() || chosen.isNotEmpty()),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .semantics { testTagsAsResourceId = true }.testTag("medication-confirm"),
                    onClick = {
                        if (!busy) {
                            if (eligible.isEmpty()) onDismiss()
                            else if (chosen.isNotEmpty()) onConfirm(chosen)
                        }
                    }) { Text(if (eligible.isEmpty()) "Готово" else "Подтвердить") }
                OutlinedButton(onClick = onLater, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Напомнить через 15 минут")
                }
            }
        }
    }
}
