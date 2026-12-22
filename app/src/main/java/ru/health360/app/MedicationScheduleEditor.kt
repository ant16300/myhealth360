package ru.health360.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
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
import ru.health360.app.data.*

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun MedicationScheduleEditor(initial:Medicine?,onDismiss:()->Unit,onSave:(Medicine)->Unit) {
    val existing=remember(initial){MedicationSchedules.decode(initial?.structuredSchedule)}
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var dose by rememberSaveable { mutableStateOf(initial?.dose.orEmpty()) }
    var instructions by rememberSaveable { mutableStateOf(initial?.instructions.orEmpty()) }
    var legacy by rememberSaveable { mutableStateOf(initial?.schedule.orEmpty()) }
    var mode by rememberSaveable { mutableStateOf(existing?.mode ?: if(initial!=null)"legacy" else "individual") }
    var days by rememberSaveable { mutableIntStateOf(existing?.daysMask ?: 0) }
    var times by rememberSaveable { mutableStateOf(ArrayList(existing?.slots?.map{it.time}.orEmpty())) }
    var doses by rememberSaveable { mutableStateOf(ArrayList(existing?.slots?.map{it.dose}.orEmpty())) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    var remind by rememberSaveable { mutableStateOf(existing?.remind ?: false) }
    var confirm by rememberSaveable { mutableStateOf(existing?.confirm ?: false) }
    val canRemind = mode in setOf("daily","weekly") && times.isNotEmpty()
    fun setTime(index:Int,value:String){times=ArrayList(times).apply{set(index,value.take(5))}}
    fun setDose(index:Int,value:String){doses=ArrayList(doses).apply{set(index,value.take(1024))}}
    val modes=listOf("daily" to "Ежедневно","weekly" to "По дням недели","as_needed" to "По необходимости","individual" to "Индивидуально")+
        if(initial!=null && existing==null)listOf("legacy" to "Прежняя схема") else emptyList()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    var submitting by remember { mutableStateOf(false) }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false,
            dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val safeInsets = WindowInsets.safeDrawing.union(WindowInsets.ime).union(WindowInsets(bottom = 56.dp))
            Column(Modifier.fillMaxSize().windowInsetsPadding(safeInsets)
                .padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !submitting, onClick = onDismiss) { Text("Отмена") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_nav_pill), null,
                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (initial == null) "Новый препарат" else "Изменить препарат",
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f))
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name,{name=it.take(1024)},label={Text("Название")},modifier=Modifier.fillMaxWidth()
                .semantics { testTagsAsResourceId = true }.testTag("medicine-name"),singleLine=true)
            OutlinedTextField(dose,{dose=it.take(1024)},label={Text("Разовая дозировка и единица")},modifier=Modifier.fillMaxWidth()
                .semantics { testTagsAsResourceId = true }.testTag("medicine-dose"))
            Text("Режим приёма",style=MaterialTheme.typography.titleSmall)
            modes.forEach{(key,label)->
                Row(verticalAlignment=Alignment.CenterVertically){
                    RadioButton(selected=mode==key,onClick={mode=key;invalid=false})
                    Text(label)
                }
            }
            if(mode=="weekly"){
                listOf("Понедельник","Вторник","Среда","Четверг","Пятница","Суббота","Воскресенье").forEachIndexed{i,label->
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Checkbox(checked=days and (1 shl i)!=0,onCheckedChange={days=if(it)days or (1 shl i) else days and (1 shl i).inv()})
                        Text(label)
                    }
                }
            }
            if(mode!="as_needed" && mode!="legacy"){
                Text("Время и разовая доза",style=MaterialTheme.typography.titleSmall)
                Text("Укажите фактическую схему самостоятельно. Если точного времени нет, оставьте список пустым.",style=MaterialTheme.typography.bodySmall)
                times.forEachIndexed{i,time->
                    Card(Modifier.fillMaxWidth()){
                        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Text("Приём ${i+1}",modifier=Modifier.weight(1f))
                                IconButton(onClick={times=ArrayList(times).apply{removeAt(i)};doses=ArrayList(doses).apply{removeAt(i)}}){Icon(Icons.Default.Delete,"Убрать время")}
                            }
                            OutlinedTextField(time,{setTime(i,it)},label={Text("Время (ЧЧ:ММ)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                            OutlinedTextField(doses[i],{setDose(i,it)},label={Text("Доза в это время")},modifier=Modifier.fillMaxWidth())
                        }
                    }
                }
                OutlinedButton(onClick={times=ArrayList(times).apply{add("")};doses=ArrayList(doses).apply{add(dose)}},enabled=times.size<24,modifier=Modifier.fillMaxWidth()){
                    Icon(Icons.Default.Add,null);Spacer(Modifier.width(6.dp));Text("Добавить время приёма")
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Switch(checked=remind && canRemind,onCheckedChange={remind=it;if(!it)confirm=false},enabled=canRemind)
                Spacer(Modifier.width(8.dp))
                Text("Напоминать о приёме",modifier=Modifier.weight(1f))
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Switch(checked=confirm && remind && canRemind,onCheckedChange={confirm=it},enabled=remind && canRemind)
                Spacer(Modifier.width(8.dp))
                Text("Предлагать отметить приём после напоминания",modifier=Modifier.weight(1f))
            }
            Text("Для напоминания укажите время и ежедневный или недельный режим. Отметка приёма всегда добровольная.",style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(legacy,{legacy=it.take(4096)},label={Text(if(mode=="legacy")"Прежняя схема приёма" else "Дополнительная схема")},modifier=Modifier.fillMaxWidth())
            OutlinedTextField(instructions,{instructions=it.take(4096)},label={Text("Комментарий")},modifier=Modifier.fillMaxWidth())
                }
                if(invalid) Text("Проверьте время, повторяющиеся приёмы и выбранные дни.",
                    color=MaterialTheme.colorScheme.error, style=MaterialTheme.typography.bodySmall)
                Button(enabled = name.isNotBlank() && !submitting,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
            if (submitting || name.isBlank()) return@Button
            focus.clearFocus()
            keyboard?.hide()
            val result=runCatching{
                val structured=if(mode=="legacy")null else MedicationSchedules.encode(MedicationSchedule(mode,days,
                    if(mode=="as_needed")emptyList() else times.mapIndexed{i,time->
                        MedicationSlot(requireNotNull(MedicationSchedules.parseTime(time)),doses[i].trim())
                    },remind=remind && canRemind,confirm=confirm && remind && canRemind))
                Medicine(id=initial?.id?:0L,name=name.trim(),dose=dose.trim(),instructions=instructions.trim(),active=initial?.active?:true,
                    schedule=legacy.trim(),structuredSchedule=structured)
            }
            result.onSuccess {
                submitting = true
                onSave(it)
            }.onFailure { invalid = true }
                }) { Text("Сохранить") }
            }
        }
    }
}

/** A manual intake is an observed event, not an automatic copy of a planned dose. */
@Composable
internal fun ManualIntakeDialog(medicine:Medicine,onDismiss:()->Unit,onConfirm:(Medicine)->Unit) {
    val slots=remember(medicine){MedicationSchedules.decode(medicine.structuredSchedule)?.slots.orEmpty()}
    var actualDose by rememberSaveable { mutableStateOf(if(slots.isEmpty())medicine.dose else "") }
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    var acknowledged by rememberSaveable { mutableStateOf(false) }
    AlertDialog(onDismissRequest=onDismiss,title={Text("Подтвердить приём")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(medicine.name,style=MaterialTheme.typography.titleMedium)
            Text("Отметьте только фактически принятый препарат.")
            slots.forEach{slot->
                Row(verticalAlignment=Alignment.CenterVertically){
                    RadioButton(selected=selected==slot.minuteOfDay,onClick={selected=slot.minuteOfDay;actualDose=slot.dose;acknowledged=false})
                    Text("${slot.time} · ${slot.dose.ifBlank{"Доза не указана"}}")
                }
            }
            OutlinedTextField(actualDose,{actualDose=it.take(1024);selected=null;acknowledged=false},
                modifier=Modifier.fillMaxWidth(),label={Text("Фактическая доза (если известна)")})
            Row(verticalAlignment=Alignment.CenterVertically){
                Checkbox(checked=acknowledged,onCheckedChange={acknowledged=it})
                Text("Препарат принят")
            }
        }
    },confirmButton={TextButton(enabled=acknowledged,onClick={if(acknowledged){acknowledged=false;onConfirm(medicine.copy(dose=actualDose.trim()))}}){Text("Подтвердить")}},
        dismissButton={TextButton(onClick=onDismiss){Text("Отмена")}})
}
