package ru.health360.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun BackupScreen(lastVerifiedAt: Long, hasShareableCopy: Boolean, busy: Boolean,
    onCreate: () -> Unit, onShare: () -> Unit, onRestore: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Резервное копирование", style = MaterialTheme.typography.headlineSmall)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Последняя проверенная копия", style = MaterialTheme.typography.titleMedium)
                Text(if (lastVerifiedAt > 0) SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(lastVerifiedAt))
                    else "Копия ещё не создана")
                Text("Дата не подтверждает, что копия хранится вне телефона.", style = MaterialTheme.typography.bodySmall)
            }
        }
        Button(onClick = onCreate, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
            Icon(Icons.Default.FileDownload, null); Spacer(Modifier.width(8.dp)); Text("Создать резервную копию")
        }
        OutlinedButton(onClick = onShare, modifier = Modifier.fillMaxWidth(), enabled = !busy && hasShareableCopy) {
            Icon(Icons.Default.Share, null); Spacer(Modifier.width(8.dp)); Text("Поделиться копией")
        }
        OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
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
