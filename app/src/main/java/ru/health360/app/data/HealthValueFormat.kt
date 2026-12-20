package ru.health360.app.data
import java.math.BigDecimal
import java.math.RoundingMode

/** Format vital signs only at the presentation boundary. */
internal object HealthValueFormat {
    fun vital(value: Double): String =
        if (value.isFinite()) BigDecimal.valueOf(value).setScale(0, RoundingMode.HALF_UP).toPlainString() else "—"
}
