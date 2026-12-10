package ru.health360.app.ai

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.health360.app.data.*
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler

private const val INTRO = "Я помогу найти и сравнить записи дневника, рассчитать средние и собрать сводку для врача. Работаю локально по проверяемым правилам, не ставлю диагнозы и не назначаю лечение."

@Composable
fun LocalHealthAssistantScreen(measurements: List<Measurement>, medicines: List<Medicine>, reminders: List<Reminder>, intakes: List<MedicationIntake>) {
    var messages by rememberSaveable { mutableStateOf(arrayListOf(INTRO)) }
    var input by rememberSaveable { mutableStateOf("") }
    var lastTopic by rememberSaveable { mutableStateOf(DiaryTopic.UNKNOWN.name) }
    var lastDays by rememberSaveable { mutableStateOf(30) }
    var lastCalendarOffset by rememberSaveable { mutableIntStateOf(-1) }
    val state = rememberLazyListState()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val supported = remember { NativeModel.supported(context) }
    var installed by remember { mutableStateOf(NativeModel.installed(context)) }
    var busy by remember { mutableStateOf(false) }
    var modelStatus by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) scope.launch {
            busy = true
            try { NativeModel.install(context, uri); installed = true; modelStatus = "Модель проверена и установлена" }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { modelStatus = e.message ?: "Ошибка установки" }
            finally { busy = false }
        }
    }
    fun ask(raw: String) {
        val q = raw.trim().take(1000)
        if(q.isBlank() || busy) return
        input = ""
        busy = true
        scope.launch {
        try {
        val engine = DiaryAnalytics()
        var query = engine.parse(q, DiaryQuery(DiaryTopic.valueOf(lastTopic), lastDays, lastCalendarOffset.takeIf { it >= 0 }))
        val guarded = engine.guard(q)
        if (guarded == null && query.topic == DiaryTopic.UNKNOWN && installed && supported) {
            val topic = try { NativeModel.route(context, q) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null } catch (_: LinkageError) { null }
            if (topic != null) query = query.copy(topic = topic)
        }
        val window = engine.window(query)
        val answer = guarded ?: when(query.topic) {
            DiaryTopic.UNKNOWN -> "Я не распознал запрос. Назовите показатель дневника и период, например: «давление за 7 дней». Я не отвечаю на произвольные медицинские вопросы."
            DiaryTopic.MEDICINES -> "В вашем списке активных препаратов: ${medicines.count { it.active }}. Отметок приёма (${window.label}): ${intakes.count { it.takenAt in window.current }}. Включённых напоминаний: ${reminders.count { it.enabled }}. Отметка не подтверждает фактический приём. Не меняйте лечение по данным дневника."
            DiaryTopic.ALL -> listOf(DiaryTopic.PRESSURE,DiaryTopic.PULSE,DiaryTopic.WEIGHT,DiaryTopic.WAIST,DiaryTopic.SLEEP).joinToString("\n\n") { engine.summary(query.copy(topic=it),measurements) }
            else -> engine.summary(query,measurements)
        }
        if(guarded == null && query.topic != DiaryTopic.UNKNOWN) { lastTopic=query.topic.name; lastDays=query.days; lastCalendarOffset=query.calendarOffset ?: -1 }
        messages = ArrayList((messages.drop(1).takeLast(38)).let { listOf(INTRO)+it+q+answer })
        } finally { busy = false }
        }
    }
    LaunchedEffect(messages.size) { if(messages.isNotEmpty()) state.animateScrollToItem(messages.lastIndex) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome,null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(30.dp))
            Column(Modifier.weight(1f).padding(start=12.dp)) {
                Text("Помощник", fontSize=23.sp,fontWeight=FontWeight.Bold)
                Text("Локальная аналитика · без облака",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
            }
            TextButton(enabled = !busy, onClick={ messages=arrayListOf(INTRO);lastTopic=DiaryTopic.UNKNOWN.name;lastDays=30;lastCalendarOffset=-1 }) { Text("Очистить") }
        }
        Text("Только записи и расчёты. Не медицинская консультация.",style=MaterialTheme.typography.bodySmall)
        if (supported) {
            Text(if (installed) "Qwen 2.5 · нейросеть для понимания запросов" else "Дополнительная локальная нейросеть (${NativeModel.downloadDescription})", style = MaterialTheme.typography.labelMedium)
            if (!installed) {
                Text("Необязательно. Для импорта нужно 1,35 ГБ свободного места; загрузка файла может расходовать мобильный трафик. Без модели дневник и расчёты продолжают работать.", style = MaterialTheme.typography.bodySmall)
                Row {
                    TextButton(enabled = !busy, onClick = { runCatching { uriHandler.openUri(NativeModel.modelUrl) } }) { Text("Скачать модель") }
                    TextButton(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }) { Text("Установить файл") }
                }
            } else TextButton(enabled = !busy, onClick = { scope.launch { NativeModel.remove(context); installed = NativeModel.installed(context) } }) { Text("Удалить модель") }
        }
        if (modelStatus.isNotBlank()) Text(modelStatus, style = MaterialTheme.typography.labelSmall)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            AssistChip(onClick={ask("Давление за 7 дней")},label={Text("Давление")})
            AssistChip(onClick={ask("Общий отчёт за 30 дней")},label={Text("Сводка")})
            AssistChip(onClick={ask("Вес за 30 дней")},label={Text("Вес")})
        }
        LazyColumn(state=state,modifier=Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            items(messages.size) { i ->
                val user=i%2==1
                Row(Modifier.fillMaxWidth(),horizontalArrangement=if(user) Arrangement.End else Arrangement.Start) {
                    Surface(color=if(user) Color(0xFF24534F) else Color(0xFF142327),shape=RoundedCornerShape(20.dp),modifier=Modifier.fillMaxWidth(if(user) .85f else .97f)) {
                        Text(messages[i], modifier=Modifier.padding(14.dp), color=Color.White,fontSize=14.sp,lineHeight=20.sp)
                    }
                }
            }
        }
        OutlinedTextField(value=input,onValueChange={input=it.take(1000)},modifier=Modifier.fillMaxWidth(),
            placeholder={Text("Например: а за 14 дней?")},shape=RoundedCornerShape(20.dp),maxLines=3,
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Send),keyboardActions=KeyboardActions(onSend={ask(input)}),
            trailingIcon={IconButton(onClick={ask(input)},enabled=input.isNotBlank() && !busy){Icon(Icons.Default.Send,"Отправить")}})
    }
}
