package de.jeisfeld.songarchive.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings

// AOSP's Settings app exports this action, but it is not part of the public SDK.
private const val APP_BATTERY_USAGE_ACTION = "android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL"

internal enum class BatterySettingsPage {
    APP_BATTERY_USAGE,
    APP_INFO,
    OPTIMIZATION_LIST
}

internal fun openBatteryOptimizationSettings(
    packageName: String,
    startActivity: (Intent) -> Unit
): BatterySettingsPage? {
    val app = Uri.fromParts("package", packageName, null)
    val destinations = listOf(
        BatterySettingsPage.APP_BATTERY_USAGE to Intent(APP_BATTERY_USAGE_ACTION, app)
            .setPackage("com.android.settings"),
        BatterySettingsPage.APP_INFO to Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app),
        BatterySettingsPage.OPTIMIZATION_LIST to Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    )
    for ((page, intent) in destinations) {
        try {
            startActivity(intent)
            return page
        } catch (_: ActivityNotFoundException) {
            // Some devices provide only the more general settings screens.
        } catch (_: SecurityException) {
            // The manufacturer may restrict access to this settings screen.
        }
    }
    return null
}
