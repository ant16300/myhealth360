package ru.health360.app.data

import com.google.gson.Gson
import com.google.gson.JsonParser
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Explicitly entered schedule. Legacy free-text schedules are never interpreted as prescriptions. */
internal data class MedicationSlot(val minuteOfDay:Int,val dose:String) {
    val time:String get()=LocalTime.of(minuteOfDay/60,minuteOfDay%60).format(DateTimeFormatter.ofPattern("HH:mm"))
}
internal data class MedicationSchedule(val mode:String,val daysMask:Int,val slots:List<MedicationSlot>,val remind:Boolean=false,val confirm:Boolean=false) {
    fun matches(day:LocalDate):Boolean = when(mode) {
        "daily" -> true
        "weekly" -> daysMask and (1 shl (day.dayOfWeek.value-1)) != 0
        else -> false
    }
    fun frequency():String = when(mode) {
        "daily" -> if(slots.isEmpty()) "Ежедневно" else "${slots.size} р/сут"
        "weekly" -> listOf("Пн","Вт","Ср","Чт","Пт","Сб","Вс").filterIndexed { i,_ -> daysMask and (1 shl i)!=0 }
            .joinToString(", ")+(if(slots.isEmpty()) "" else " · ${slots.size} р/сут")
        "as_needed" -> "По необходимости"
        else -> "Индивидуально"
    }
}

internal object MedicationSchedules {
    private val modes=setOf("daily","weekly","as_needed","individual")
    fun validate(plan:MedicationSchedule):MedicationSchedule {
        require(plan.mode in modes && plan.daysMask in 0..127)
        require(plan.mode!="weekly" || plan.daysMask!=0)
        require(plan.slots.size<=24 && plan.slots.map { it.minuteOfDay }.distinct().size==plan.slots.size)
        require(plan.slots.all { it.minuteOfDay in 0..1439 && it.dose.length<=1024 })
        require(plan.mode!="as_needed" || plan.slots.isEmpty())
        require(!plan.remind || (plan.mode in setOf("daily","weekly") && plan.slots.isNotEmpty()))
        require(!plan.confirm || plan.remind)
        return plan.copy(slots=plan.slots.sortedBy { it.minuteOfDay })
    }
    fun encode(plan:MedicationSchedule):String=Gson().toJson(validate(plan))
    fun decode(raw:String?):MedicationSchedule? {
        if(raw==null)return null
        require(raw.length<=40000)
        val root=JsonParser.parseString(raw).asJsonObject
        val mode=root.get("mode").asString
        val days=root.get("daysMask").asInt
        val slots=root.getAsJsonArray("slots")
        require(slots.size()<=24)
        return validate(MedicationSchedule(mode,days,slots.map {
            val item=it.asJsonObject
            MedicationSlot(item.get("minuteOfDay").asInt,item.get("dose").asString)
        },root.get("remind")?.asBoolean ?: false,root.get("confirm")?.asBoolean ?: false))
    }
    fun parseTime(text:String):Int? {
        val match=Regex("""^([0-9]{1,2}):([0-9]{2})$""").matchEntire(text.trim()) ?: return null
        val hour=match.groupValues[1].toInt()
        val minute=match.groupValues[2].toInt()
        return if(hour in 0..23 && minute in 0..59)hour*60+minute else null
    }
    data class ReportRow(val name:String,val dose:String,val time:String,val frequency:String,val comment:String)
    fun reportRows(medicine:Medicine):List<ReportRow> {
        val plan=decode(medicine.structuredSchedule)
        if(plan==null)return listOf(ReportRow(medicine.name,medicine.dose.ifBlank{"—"},"—",medicine.schedule.ifBlank{"—"},medicine.instructions))
        val frequency=plan.frequency()
        val scheme=listOf(frequency,medicine.schedule).filter{it.isNotBlank()}.joinToString(" · ")
        if(plan.slots.isEmpty())return listOf(ReportRow(medicine.name,medicine.dose.ifBlank{"—"},"—",scheme,medicine.instructions))
        return plan.slots.mapIndexed { i,slot ->
            ReportRow(if(i==0)medicine.name else "",slot.dose.ifBlank{"—"},slot.time,if(i==0)scheme else "",if(i==0)medicine.instructions else "")
        }
    }
}
