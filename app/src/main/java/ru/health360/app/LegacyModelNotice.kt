package ru.health360.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
internal fun LegacyModelNotice(bytes: Long, removing: Boolean, error: Boolean, onRemove: () -> Unit, onKeep: () -> Unit) {
    val size = when {
        bytes >= 1_000_000_000L -> String.format(Locale.forLanguageTag("ru-RU"), "%.2f ГБ", bytes / 1_000_000_000.0)
        bytes >= 1_000_000L -> String.format(Locale.forLanguageTag("ru-RU"), "%.1f МБ", bytes / 1_000_000.0)
        else -> "$bytes байт"
    }
    AlertDialog(
        onDismissRequest = { if (!removing) onKeep() },
        title = { Text("Больше пользы — меньше лишнего") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("В процессе развития приложения мы пришли к выводу, что использование отдельной нейросети не оправдало наших ожиданий и занимало значительный объём памяти телефона.")
                Text("Вместо неё мы разработали персональную аналитику, которая наглядно показывает динамику ваших показателей, сравнивает периоды и помогает замечать изменения.")
                Text("Всё работает без интернета и дополнительных загрузок.")
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Можно освободить")
                        Text(size, style = MaterialTheme.typography.headlineSmall)
                        Text("Удаление нейросети не затронет ваши медицинские данные")
                    }
                }
                if (error) Text("Не удалось удалить файл. Он по-прежнему хранится в приложении.", color = MaterialTheme.colorScheme.error)
                Text("Спасибо, что пользуетесь нашим приложением!")
            }
        },
        confirmButton = { TextButton(enabled = !removing, onClick = onRemove) { Text("Удалить нейросеть") } },
        dismissButton = { TextButton(enabled = !removing, onClick = onKeep) { Text("Оставить пока") } }
    )
}
