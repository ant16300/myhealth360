package ru.health360.app

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import android.view.Gravity
import android.graphics.Color

class PermissionsRationaleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(9, 19, 22))
            textSize = 17f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(48, 48, 48, 48)
            text = "Моё здоровье использует Health Connect только для чтения количества шагов и продолжительности сна за последние 24 часа.\n\nИмпортированные значения сохраняются в локальной базе приложения. Приложение не отправляет их на собственный сервер и не передаёт рекламным сервисам.\n\nРазрешения можно отозвать в настройках Health Connect. Доступ к другим типам медицинских данных не запрашивается."
        }
        setContentView(text)
    }
}
