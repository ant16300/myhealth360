package ru.health360.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Share
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import ru.health360.app.data.BackupContents
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun BackupScreen(lastVerifiedAt: Long, hasShareableCopy: Boolean, busy: Boolean,
    onCreate: () -> Unit, onShare: () -> Unit, onRestore: () -> Unit, contents: BackupContents? = null) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Резервное копирование", style = MaterialTheme.typography.headlineSmall)
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_nav_backup), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Последняя проверенная копия", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(if (lastVerifiedAt > 0) SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(lastVerifiedAt))
                            else "Копия ещё не создана", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (lastVerifiedAt > 0 && contents != null) {
                    HorizontalDivider()
                    BackupCountRow("Измерения", contents.measurements, "backup-count-measurements", R.drawable.ic_diary_heart_pulse)
                    BackupCountRow("Препараты", contents.medicines, "backup-count-medicines", R.drawable.ic_nav_pill)
                    BackupCountRow("Медицинские документы", contents.documents, "backup-count-documents", R.drawable.ic_nav_document)
                    BackupCountRow("Напоминания и события", contents.reminders, "backup-count-reminders", R.drawable.ic_nav_bell)
                    BackupCountRow("Отметки приёма препаратов", contents.intakes, "backup-count-intakes", R.drawable.ic_nav_pill)
                } else if (lastVerifiedAt > 0) {
                    Text("Состав этой копии неизвестен. Будет показан после создания новой проверенной копии.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Text("Дата не подтверждает, что копия хранится вне телефона.", style = MaterialTheme.typography.bodySmall)
            }
        }
        Button(onClick = onCreate, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy, shape = RoundedCornerShape(16.dp)) {
            Icon(Icons.Default.FileDownload, null); Spacer(Modifier.width(8.dp)); Text("Создать резервную копию")
        }
        OutlinedButton(onClick = onShare, modifier = Modifier.fillMaxWidth(), enabled = !busy && hasShareableCopy) {
            Icon(Icons.Default.Share, null); Spacer(Modifier.width(8.dp)); Text("Поделиться копией")
        }
        OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy, shape = RoundedCornerShape(16.dp)) {
            Icon(Icons.Default.FileUpload, null); Spacer(Modifier.width(8.dp)); Text("Восстановить данные")
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Позаботьтесь о сохранности ваших данных", style = MaterialTheme.typography.titleMedium)
                Text("Храните резервную копию в надёжном месте вне телефона. Вы можете перенести её на компьютер, внешний накопитель или отправить себе через установленное приложение.")
                Text("Файл не зашифрован и содержит медицинские данные. Не передавайте его посторонним.",
                    color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun BackupCountRow(label: String, count: Int, tag: String, icon: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(androidx.compose.ui.res.painterResource(icon), null,
            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(count.toString(), fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag(tag))
    }
}
