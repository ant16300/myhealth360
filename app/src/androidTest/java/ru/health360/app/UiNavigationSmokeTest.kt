package ru.health360.app

import android.content.Intent
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Accessibility-level smoke test. It does not replace visual inspection or real hardware tests. */
@RunWith(AndroidJUnit4::class)
class UiNavigationSmokeTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val context=instrumentation.targetContext
    private val device=UiDevice.getInstance(instrumentation)
    private fun visible(label:String) = requireNotNull(device.wait(Until.findObject(By.text(label)),15_000)) {
        "Missing accessible label: $label"
    }.also {
        assertTrue("Empty accessible bounds for $label", !it.visibleBounds.isEmpty)
        assertTrue("Label outside display: $label", Rect(0,0,device.displayWidth,device.displayHeight).contains(it.visibleBounds))
    }
    private fun tap(label:String) {
        val point=visible(label).visibleCenter
        assertTrue(device.click(point.x,point.y))
        device.waitForIdle(2_000)
    }
    private fun openMore(label:String,expected:String) {
        tap("Ещё")
        tap(label)
        visible(expected)
    }
    @Test fun navigateAllSectionsAndCancelUnfinishedMeasurement() {
        context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        visible("Главная")
        visible("Дневник")
        visible("Лекарства")
        visible("Ещё")
        tap("Дневник")
        tap("Добавить измерение")
        visible("Новое измерение")
        // The first EditText is the read-only measurement-type selector.
        // Target the actual numeric field, not the dropdown's accessibility node.
        val upper=By.clazz("android.widget.EditText").textContains("Верхнее давление")
        val field=device.wait(Until.findObject(upper),3_000)
            ?: device.findObjects(By.clazz("android.widget.EditText")).firstOrNull {
                it.text?.contains("Давление",ignoreCase=true)!=true && it.isEnabled
            }
            ?: error("Upper pressure input not accessible")
        field.click()
        field.text="123"
        assertNotNull("Numeric entry did not reach the editable pressure field",
            device.wait(Until.findObject(By.clazz("android.widget.EditText").textContains("123")),5_000))
        device.pressBack() // dismiss keyboard if visible
        device.waitForIdle(2_000)
        if(device.findObject(By.text("Отменить ввод?"))==null)tap("Отмена")
        visible("Отменить ввод?")
        tap("Продолжить ввод")
        assertNotNull("Draft value was lost",device.wait(Until.findObject(By.clazz("android.widget.EditText").textContains("123")),5_000))
        tap("Отмена")
        tap("Не сохранять")
        visible("Добавить измерение")
        tap("Лекарства")
        openMore("Напоминания","Создать напоминание")
        openMore("Аналитика","Аналитика")
        openMore("Архив","Медицинский архив")
        openMore("Анализы","Ввести вручную")
        openMore("Резервное копирование","Создать резервную копию")
        openMore("Оформление","Как на устройстве")
        tap("Светлая")
        visible("Светлая")
        tap("Тёмная")
        visible("Тёмная")
        tap("Как на устройстве")
        openMore("О приложении","О приложении")
        tap("Главная")
        visible("Главная")
    }
}
