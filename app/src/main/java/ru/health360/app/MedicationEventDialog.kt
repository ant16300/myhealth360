package ru.health360.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.health360.app.data.MedicationEvents
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun MedicationEventDialog(event:MedicationEvents.Event,alreadyConfirmed:Set<Long>,busy:Boolean,
    failed:Boolean,onConfirm:(List<Long>)->Unit,onLater:()->Unit,onDismiss:()->Unit) {
    var selected by rememberSaveable(event.occurrence){mutableStateOf(arrayListOf<Long>())}
    val eligible=event.entries.filter{it.confirm && it.medicineId !in alreadyConfirmed}.map{it.medicineId}.toSet()
    val chosen=selected.filter{it in eligible}
    val time=Instant.ofEpochMilli(event.occurrence).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},title={Text(if(eligible.isEmpty())"Приём препаратов" else "Подтвердить приём")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(time,style=MaterialTheme.typography.titleMedium)
            if(eligible.isNotEmpty())Text("Отметьте только фактически принятые препараты.")
            event.entries.forEach{entry->
                Card(Modifier.fillMaxWidth()){
                    Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){
                            Text(entry.name,style=MaterialTheme.typography.titleMedium)
                            Text(entry.dose.ifBlank{"Доза не указана"},color=MaterialTheme.colorScheme.primary)
                            when {
                                entry.medicineId in alreadyConfirmed -> Text("Приём уже отмечен")
                                !entry.confirm -> Text("Подтверждение не требуется")
                            }
                        }
                        if(entry.medicineId in eligible)Checkbox(checked=entry.medicineId in chosen,enabled=!busy,
                            onCheckedChange={ checked -> selected=ArrayList(chosen).apply{if(checked)add(entry.medicineId) else remove(entry.medicineId)} })
                    }
                }
            }
            if(failed)Text("Не удалось сохранить выбранные отметки. Повторите попытку.",color=MaterialTheme.colorScheme.error)
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(onClick=onLater,enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("Напомнить через 15 минут")}
        }
    },confirmButton={
        if(eligible.isNotEmpty())TextButton(enabled=chosen.isNotEmpty()&&!busy,onClick={onConfirm(chosen)}){Text("Подтвердить")}
        else TextButton(enabled=!busy,onClick=onDismiss){Text("Готово")}
    },dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text("Отмена")}})
}
