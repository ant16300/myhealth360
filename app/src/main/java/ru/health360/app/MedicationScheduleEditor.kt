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
import androidx.compose.ui.unit.dp
import ru.health360.app.data.*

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
    fun setTime(index:Int,value:String){times=ArrayList(times).apply{set(index,value.take(5))}}
    fun setDose(index:Int,value:String){doses=ArrayList(doses).apply{set(index,value.take(1024))}}
    val modes=listOf("daily" to "Ежедневно","weekly" to "По дням недели","as_needed" to "По необходимости","individual" to "Индивидуально")+
        if(initial!=null && existing==null)listOf("legacy" to "Прежняя схема") else emptyList()
    AlertDialog(onDismissRequest=onDismiss,title={Text(if(initial==null)"Новый препарат" else "Изменить препарат")},text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(name,{name=it.take(1024)},label={Text("Название")},modifier=Modifier.fillMaxWidth(),singleLine=true)
            OutlinedTextField(dose,{dose=it.take(1024)},label={Text("Разовая дозировка и единица")},modifier=Modifier.fillMaxWidth())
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
            OutlinedTextField(legacy,{legacy=it.take(4096)},label={Text(if(mode=="legacy")"Прежняя схема приёма" else "Дополнительная схема")},modifier=Modifier.fillMaxWidth())
            OutlinedTextField(instructions,{instructions=it.take(4096)},label={Text("Комментарий")},modifier=Modifier.fillMaxWidth())
            if(invalid)Text("Проверьте время, повторяющиеся приёмы и выбранные дни.",color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={
        TextButton(enabled=name.isNotBlank(),onClick={
            val result=runCatching{
                val structured=if(mode=="legacy")null else MedicationSchedules.encode(MedicationSchedule(mode,days,
                    if(mode=="as_needed")emptyList() else times.mapIndexed{i,time->
                        MedicationSlot(requireNotNull(MedicationSchedules.parseTime(time)),doses[i].trim())
                    }))
                Medicine(id=initial?.id?:0L,name=name.trim(),dose=dose.trim(),instructions=instructions.trim(),active=initial?.active?:true,
                    schedule=legacy.trim(),structuredSchedule=structured)
            }
            result.onSuccess(onSave).onFailure{invalid=true}
        }){Text("Сохранить")}
    },dismissButton={TextButton(onClick=onDismiss){Text("Отмена")}})
}
