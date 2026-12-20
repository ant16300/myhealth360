package ru.health360.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

internal object MedicationEvents {
    data class Entry(val medicineId:Long,val name:String,val dose:String,val confirm:Boolean)
    data class Event(val occurrence:Long,val entries:List<Entry>)

    private fun plans(medicines:List<Medicine>) = medicines.filter { it.active }.mapNotNull { med ->
        val plan=MedicationSchedules.decode(med.structuredSchedule)
        if(plan?.remind==true)med to plan else null
    }
    fun at(medicines:List<Medicine>,occurrence:Long,zone:ZoneId):Event {
        val time=Instant.ofEpochMilli(occurrence).atZone(zone)
        val rows=plans(medicines).flatMap { (med,plan) ->
            if(!plan.matches(time.toLocalDate()))emptyList()
            else plan.slots.filter { slot ->
                val scheduled=time.toLocalDate().atTime(LocalTime.of(slot.minuteOfDay/60,slot.minuteOfDay%60)).atZone(zone)
                scheduled.toInstant().toEpochMilli()==occurrence
            }.map { Entry(med.id,med.name,it.dose,plan.confirm) }
        }.sortedWith(compareBy({it.name},{it.medicineId}))
        return Event(occurrence,rows)
    }
    fun next(medicines:List<Medicine>,now:ZonedDateTime):Long? {
        val plans=plans(medicines)
        for(offset in 0..7) {
            val day=now.toLocalDate().plusDays(offset.toLong())
            val result=plans.flatMap { (_,plan) ->
                if(!plan.matches(day))emptyList()
                else plan.slots.map {
                    day.atTime(LocalTime.of(it.minuteOfDay/60,it.minuteOfDay%60)).atZone(now.zone).toInstant().toEpochMilli()
                }
            }.filter{it>now.toInstant().toEpochMilli()}.minOrNull()
            if(result!=null)return result
        }
        return null
    }
}
