package ru.health360.app

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

/** Russian UI retains Russian inflection even on a phone set to another language. */
internal object RussianText {
    private val locale = Locale.forLanguageTag("ru-RU")
    fun quantity(context: Context, @PluralsRes id: Int, count: Int): String {
        val configuration = Configuration(context.resources.configuration).apply {
            setLocales(LocaleList(locale))
        }
        val resources = context.createConfigurationContext(configuration).resources
        return resources.getQuantityString(id, count, count)
    }
}

@Composable
internal fun russianQuantity(@PluralsRes id: Int, count: Int): String {
    val context = LocalContext.current
    return remember(context, id, count) { RussianText.quantity(context, id, count) }
}
