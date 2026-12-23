package ru.health360.app.ai

import org.junit.Assert.*
import org.junit.Test
import ru.health360.app.data.Measurement

class DiaryAnalyticsTest {
    private val now = 1_800_000_000_000L
    private val engine = DiaryAnalytics(now)
    @Test fun followsPeriodAndTopic() {
        val first=engine.parse("давление за 14 дней")
        assertEquals(DiaryTopic.PRESSURE,first.topic)
        assertEquals(14,first.days)
        assertEquals(DiaryQuery(DiaryTopic.PRESSURE,7),engine.parse("а за неделю?",first))
    }
    @Test fun unknownDoesNotInvent() {
        assertEquals(DiaryTopic.UNKNOWN,engine.parse("какая у меня болезнь").topic)
    }
    @Test fun guardMedicationAndEmergency() {
        assertNotNull(engine.guard("Как увеличить дозу лекарства?"))
        assertTrue(engine.guard("Болит грудь")!!.contains("112"))
    }
    @Test fun periodExcludesOldAndFutureRows() {
        fun row(value: Double, time: Long)=Measurement(type="Вес",value1=value,unit="кг",measuredAt=time)
        val result=engine.summary(DiaryTopic.WEIGHT,7,listOf(row(80.0,now),row(90.0,now-30*86_400_000L),row(100.0,now+1)))
        assertTrue(result.contains("Записей: 1"))
        assertTrue(result.contains("80,0"))
        assertFalse(result.contains("90,0"))
        assertFalse(result.contains("100,0"))
    }
    @Test fun incompatibleUnitsNotAveraged() {
        val result=engine.summary(DiaryTopic.WEIGHT,7,listOf(Measurement(type="Вес",value1=80.0,unit="кг",measuredAt=now),Measurement(type="Вес",value1=180.0,unit="lb",measuredAt=now)))
        assertTrue(result.contains("разные единицы"))
    }
    @Test fun recognizesCommonRussianSynonymsWithoutModel() {
        assertEquals(DiaryTopic.PRESSURE, engine.parse("Покажи АД за неделю").topic)
        assertEquals(DiaryTopic.PULSE, engine.parse("Как менялась частота сердцебиения?").topic)
        assertEquals(DiaryTopic.WEIGHT, engine.parse("Покажи взвешивания").topic)
        assertEquals(DiaryTopic.WAIST, engine.parse("Обхват живота").topic)
        assertEquals(DiaryTopic.SLEEP, engine.parse("Длительность сна").topic)
        assertEquals(DiaryQuery(DiaryTopic.PRESSURE, 14), engine.parse("а за две недели?", DiaryQuery(DiaryTopic.PRESSURE, 7)))
        assertNotNull(engine.guard("Как снизить давление?"))
        assertNotNull(engine.guard("Какие таблетки пить?"))
    }

    @Test fun calendarTodayAndYesterdayUseLocalMidnight() {
        val zone = java.time.ZoneId.of("Europe/Riga")
        val today = java.time.LocalDate.of(2026, 12, 10)
        val midnight = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val instant = midnight + 8 * 3_600_000L
        val local = DiaryAnalytics(instant, zone)
        val query = local.parse("давление сегодня")
        assertEquals(0,query.calendarOffset)
        assertEquals(midnight..instant,local.window(query).current)
        val yesterday = local.parse("а вчера?", query)
        assertEquals(DiaryTopic.PRESSURE,yesterday.topic)
        assertEquals(1,yesterday.calendarOffset)
        assertEquals((midnight-86_400_000L)..(midnight-1),local.window(yesterday).current)
        assertNull(local.parse("а за неделю?", yesterday).calendarOffset)
        assertEquals(1,local.parse("пульс", yesterday).calendarOffset)
    }
    @Test fun calendarDayHandlesDaylightSavingTransition() {
        val zone = java.time.ZoneId.of("Europe/Riga")
        val date = java.time.LocalDate.of(2026,3,29)
        val next = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val local = DiaryAnalytics(next+3_600_000L,zone)
        val yesterday = local.window(local.parse("сон вчера"))
        assertEquals(23*3_600_000L,yesterday.current.last-yesterday.current.first+1)
    }

    @Test fun numericPeriodsUseRequestedDuration() {
        assertEquals(28, engine.parse("давление за 4 недели").days)
        assertEquals(60, engine.parse("вес за 2 месяца").days)
        assertEquals(730, engine.parse("сон за 2 года").days)
        assertEquals(3650, engine.parse("вес за 9999 лет").days)
        assertEquals(5, engine.parse("пульс за 5 суток").days)
        assertEquals(28, engine.parse("а за 4 недели?", DiaryQuery(DiaryTopic.PULSE, 7)).days)
    }

    @Test fun dayBeforeYesterdayIsCalendarDay() {
        val zone = java.time.ZoneId.of("Europe/Riga")
        val date = java.time.LocalDate.of(2026, 12, 10)
        val local = DiaryAnalytics(date.atStartOfDay(zone).toInstant().toEpochMilli() + 3600000, zone)
        val q = local.parse("а позавчера?", DiaryQuery(DiaryTopic.PULSE, 7))
        assertEquals(DiaryTopic.PULSE, q.topic)
        assertEquals(2, q.calendarOffset)
        val start = date.minusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        assertEquals(start..end, local.window(q).current)
        assertEquals("Позавчера", local.window(q).label)
        assertNull(local.parse("а за 4 недели?", q).calendarOffset)
    }
    @Test fun vitalSignsRoundOnlyForDisplay() {
        val records = listOf(
            Measurement(type = "Давление", value1 = 126.0, value2 = 73.0, unit = "мм рт. ст.", measuredAt = now - 1),
            Measurement(type = "Давление", value1 = 127.0, value2 = 74.0, unit = "мм рт. ст.", measuredAt = now)
        )
        val result = engine.summary(DiaryTopic.PRESSURE, 7, records)
        assertTrue(result.contains("Среднее: 127/74"))
        assertTrue(result.contains("Последнее: 127/74"))
        assertEquals(126.0, records.first().value1, 0.0)
    }
}
