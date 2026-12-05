package de.jeisfeld.songarchive.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BatteryOptimizationSettingsTest {
    private val appPackage = "de.jeisfeld.songarchive"
    private val appBatteryAction = "android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL"

    @Test
    fun opensTheAppsBatteryPageWhenAvailable() {
        val intents = mutableListOf<Intent>()
        val page = openBatteryOptimizationSettings(appPackage) { intents.add(it) }

        assertEquals(BatterySettingsPage.APP_BATTERY_USAGE, page)
        val intent = intents.single()
        assertEquals(appBatteryAction, intent.action)
        assertEquals("com.android.settings", intent.getPackage())
        assertEquals("package:$appPackage", intent.dataString)
    }

    @Test
    fun unavailableBatteryPageFallsBackToTheAppsInfo() {
        val intents = mutableListOf<Intent>()
        val page = openBatteryOptimizationSettings(appPackage) { intent ->
            intents.add(intent)
            if (intent.action == appBatteryAction) throw ActivityNotFoundException()
        }

        assertEquals(BatterySettingsPage.APP_INFO, page)
        assertEquals(listOf(appBatteryAction, Settings.ACTION_APPLICATION_DETAILS_SETTINGS), intents.map { it.action })
        assertEquals("package:$appPackage", intents.last().dataString)
    }

    @Test
    fun restrictedPerAppPagesFallBackToTheOptimizationList() {
        val intents = mutableListOf<Intent>()
        val page = openBatteryOptimizationSettings(appPackage) { intent ->
            intents.add(intent)
            if (intent.action != Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) throw SecurityException()
        }

        assertEquals(BatterySettingsPage.OPTIMIZATION_LIST, page)
        assertEquals(
            listOf(appBatteryAction, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            intents.map { it.action }
        )
        assertNull(intents.last().data)
    }

    @Test
    fun unavailableSettingsReturnControlToTheAppForManualInstructions() {
        val page = openBatteryOptimizationSettings(appPackage) { throw ActivityNotFoundException() }

        assertNull(page)
    }
}
