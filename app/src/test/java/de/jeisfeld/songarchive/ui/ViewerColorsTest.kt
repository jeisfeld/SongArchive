package de.jeisfeld.songarchive.ui

import androidx.compose.ui.graphics.Color
import de.jeisfeld.songarchive.network.ClientMode
import de.jeisfeld.songarchive.network.DefaultNetworkConnection
import de.jeisfeld.songarchive.network.DisplayStyle
import de.jeisfeld.songarchive.ui.settings.SpectrumColor
import de.jeisfeld.songarchive.ui.theme.AppColors
import de.jeisfeld.songarchive.ui.theme.ViewerColorSetting
import de.jeisfeld.songarchive.ui.theme.ViewerColors
import de.jeisfeld.songarchive.ui.theme.parseViewerHex
import de.jeisfeld.songarchive.ui.theme.toViewerHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewerColorsTest {
    @Test
    fun spectrumRepresentsEditedHexColorsAndTheFullHueRange() {
        for (hex in listOf("#A3197B", "#77C432", "#54A9A9", "#50AAEE", "#888888", "#000000", "#FFFFFF")) {
            val color = requireNotNull(parseViewerHex(hex))
            assertEquals(hex, SpectrumColor.fromRgb(color).rgb.toViewerHex())
        }
        assertEquals(Color.Red, SpectrumColor(360f, 1f, 1f).rgb)
    }

    @Test
    fun spectrumRetainsHueAtBlackAndMapsShadeFieldEdgesToFullRange() {
        val blue = SpectrumColor(240f, 1f, 1f)
        val black = SpectrumColor.fromRgb(Color.Black, blue)
        assertEquals(Color.Black, black.rgb)
        assertEquals(Color.Blue, black.withShade(1.05f, -0.05f).rgb)
        assertEquals(Color.White, black.withShade(0f, 0f).rgb)
        assertEquals(Color.Black, black.withShade(0.5f, 1f).rgb)
    }

    @Test
    fun sixDigitHexColorsRoundTrip() {
        val color = Color(0xFF00A8CE)
        assertEquals(color, parseViewerHex(" #00a8Ce "))
        assertEquals(color, parseViewerHex("00A8CE"))
        assertEquals("#00A8CE", color.toViewerHex())
        for (invalidHex in listOf("#A8C", "#FF00A8CE", "#-00001", "#00G8CE")) {
            assertNull(parseViewerHex(invalidHex))
        }
    }

    @Test
    fun localAndDefaultReceiverLyricsUseDeviceColorsWithIndependentFallbacks() {
        val colors = ViewerColors(mapOf(ViewerColorSetting.LYRICS_TEXT to Color.Yellow))
        val expected = LyricsDisplayColors(Color.Yellow, Color.White)
        assertEquals(expected, lyricsDisplayColors(DisplayStyle.STANDARD, ClientMode.LYRICS_BS, colors))
        assertEquals(expected, lyricsDisplayColors(DisplayStyle.LOCAL_PREVIEW, ClientMode.LYRICS_BS, colors))
        assertEquals(expected, lyricsDisplayColors(DisplayStyle.REMOTE_DEFAULT, ClientMode.LYRICS_DEFAULT, colors))
        assertEquals(
            LyricsDisplayColors(Color.Black, Color.White),
            lyricsDisplayColors(DisplayStyle.REMOTE_DEFAULT, ClientMode.LYRICS_DEFAULT, ViewerColors.Default)
        )
    }

    @Test
    fun fixedReceiverPalettesKeepTheirColors() {
        val colors = ViewerColors(mapOf(ViewerColorSetting.LYRICS_BACKGROUND to Color.Red))
        val expected = mapOf(
            ClientMode.LYRICS_BS to LyricsDisplayColors(AppColors.TextColor, AppColors.Background),
            ClientMode.LYRICS_BW to LyricsDisplayColors(Color.Black, Color.White),
            ClientMode.LYRICS_WB to LyricsDisplayColors(Color.White, Color.Black)
        )
        for ((mode, palette) in expected) {
            assertEquals(palette, lyricsDisplayColors(DisplayStyle.REMOTE_DEFAULT, mode, colors))
        }
        assertEquals(LyricsDisplayColors(Color.Black, Color.Black), lyricsDisplayColors(DisplayStyle.REMOTE_BLACK, ClientMode.LYRICS_DEFAULT, colors))
        assertEquals(ClientMode.CHORDS_NO_CAPO, DefaultNetworkConnection.fromId(6).clientMode)
        assertEquals(ClientMode.LYRICS_DEFAULT, DefaultNetworkConnection.fromId(7).clientMode)
    }
}
