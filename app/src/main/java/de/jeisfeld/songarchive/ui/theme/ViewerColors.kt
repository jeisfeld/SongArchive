package de.jeisfeld.songarchive.ui.theme

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import de.jeisfeld.songarchive.R
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

internal enum class ViewerColorSetting(@StringRes val label: Int, val default: Color) {
    LYRICS_TEXT(R.string.viewer_color_text, Color.Black),
    LYRICS_BACKGROUND(R.string.viewer_color_background, Color.White),
    CHORD_LYRICS(R.string.viewer_color_chord_lyrics, Color(0xFF171717)),
    CHORD_BACKGROUND(R.string.viewer_color_background, Color.White),
    CHORDS(R.string.viewer_colors_chords, Color(0xFF00649E)),
    CHORD_COMMENTS(R.string.viewer_color_comments, Color(0xFF757575)),
    CHORD_DETAILS(R.string.viewer_color_heading_details, Color(0xFF16704B)),
    CHORD_PITCH(R.string.viewer_color_pitch, Color(0xFF806000));

    fun save(context: Context, color: Color?) {
        val editor = viewerColorPreferences(context).edit()
        if (color == null) editor.remove(name) else editor.putInt(name, color.toArgb())
        editor.apply()
    }
}

internal data class ViewerColors(private val overrides: Map<ViewerColorSetting, Color> = emptyMap()) {
    operator fun get(setting: ViewerColorSetting): Color = get(setting, setting.default)

    fun get(setting: ViewerColorSetting, fallback: Color): Color = overrides[setting] ?: fallback

    companion object {
        val Default = ViewerColors()

        fun load(context: Context): ViewerColors {
            val stored = viewerColorPreferences(context).all
            val overrides = ViewerColorSetting.entries.mapNotNull { setting ->
                (stored[setting.name] as? Int)?.let { setting to Color(it) }
            }.toMap()
            return ViewerColors(overrides)
        }

        fun observe(context: Context) = callbackFlow {
            val preferences = viewerColorPreferences(context)
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(load(context)) }
            preferences.registerOnSharedPreferenceChangeListener(listener)
            trySend(load(context))
            awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
        }
    }
}

@Composable
internal fun currentViewerColors(): ViewerColors {
    val context = LocalContext.current
    val initial = remember(context) { ViewerColors.load(context) }
    return remember(context) { ViewerColors.observe(context) }.collectAsState(initial).value
}

private fun viewerColorPreferences(context: Context) =
    context.getSharedPreferences("viewer_colors", Context.MODE_PRIVATE)

internal fun Color.toViewerHex(): String = "#" + (toArgb() and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

internal fun parseViewerHex(value: String): Color? {
    val rgb = value.trim().removePrefix("#")
    if (rgb.length != 6 || rgb.any { it !in '0'..'9' && it.lowercaseChar() !in 'a'..'f' }) return null
    return Color(0xFF000000 or rgb.toLong(16))
}
