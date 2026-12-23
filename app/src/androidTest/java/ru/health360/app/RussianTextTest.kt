package ru.health360.app

import android.content.res.Configuration
import android.os.LocaleList
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class RussianTextTest {
    @Test fun russianFormsAreIndependentOfDeviceLanguage() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val samples=mapOf(
            0 to "записей",1 to "запись",2 to "записи",3 to "записи",4 to "записи",
            5 to "записей",6 to "записей",10 to "записей",11 to "записей",12 to "записей",
            13 to "записей",14 to "записей",15 to "записей",20 to "записей",21 to "запись",
            22 to "записи",23 to "записи",24 to "записи",25 to "записей",84 to "записи",
            99 to "записей",100 to "записей",101 to "запись",104 to "записи",
            111 to "записей",112 to "записей",113 to "записей",114 to "записей",115 to "записей",
            121 to "запись",122 to "записи",123 to "записи",124 to "записи",125 to "записей",
            1000 to "записей",1001 to "запись",Int.MAX_VALUE to "записей")
        for(tag in listOf("ru-RU","en-US","nl-NL","ar-EG")) {
            val localized=ctx.createConfigurationContext(Configuration(ctx.resources.configuration).apply{
                setLocales(LocaleList(Locale.forLanguageTag(tag)))
            })
            samples.forEach{(n,word)->assertEquals("$n $word",RussianText.quantity(localized,R.plurals.records,n))}
            assertEquals("1 минуту",RussianText.quantity(localized,R.plurals.minutes_after,1))
            assertEquals("2 минуты",RussianText.quantity(localized,R.plurals.minutes_after,2))
            assertEquals("15 минут",RussianText.quantity(localized,R.plurals.minutes_after,15))
            assertEquals("Последнее 21 измерение",RussianText.quantity(localized,R.plurals.last_measurements,21))
            assertEquals("Последние 12 измерений",RussianText.quantity(localized,R.plurals.last_measurements,12))
            assertEquals("1 страница",RussianText.quantity(localized,R.plurals.pages,1))
        }
    }
}
