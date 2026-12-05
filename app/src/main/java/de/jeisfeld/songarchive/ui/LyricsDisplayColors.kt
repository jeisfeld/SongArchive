package de.jeisfeld.songarchive.ui

import androidx.compose.ui.graphics.Color
import de.jeisfeld.songarchive.network.ClientMode
import de.jeisfeld.songarchive.network.DisplayStyle
import de.jeisfeld.songarchive.ui.theme.AppColors
import de.jeisfeld.songarchive.ui.theme.ViewerColorSetting
import de.jeisfeld.songarchive.ui.theme.ViewerColors

internal data class LyricsDisplayColors(val text: Color, val background: Color)

internal fun lyricsDisplayColors(style: DisplayStyle, mode: ClientMode, colors: ViewerColors): LyricsDisplayColors = when (style) {
    DisplayStyle.STANDARD, DisplayStyle.LOCAL_PREVIEW -> colors.lyricsColors()
    DisplayStyle.REMOTE_BLACK -> LyricsDisplayColors(Color.Black, Color.Black)
    DisplayStyle.REMOTE_DEFAULT -> when (mode) {
        ClientMode.LYRICS_DEFAULT -> colors.lyricsColors()
        ClientMode.LYRICS_BS -> LyricsDisplayColors(AppColors.TextColor, AppColors.Background)
        ClientMode.LYRICS_WB -> LyricsDisplayColors(Color.White, Color.Black)
        ClientMode.LYRICS_BW, ClientMode.CHORDS, ClientMode.CHORDS_NO_CAPO -> LyricsDisplayColors(Color.Black, Color.White)
    }
}

private fun ViewerColors.lyricsColors() = LyricsDisplayColors(
    text = this[ViewerColorSetting.LYRICS_TEXT],
    background = this[ViewerColorSetting.LYRICS_BACKGROUND]
)
