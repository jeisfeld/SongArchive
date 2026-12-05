package de.jeisfeld.songarchive.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import de.jeisfeld.songarchive.R

internal data class SpectrumColor(val hue: Float, val saturation: Float, val brightness: Float) {
    val rgb: Color get() = Color.hsv(hue, saturation, brightness)

    fun withShade(horizontal: Float, vertical: Float) = copy(
        saturation = horizontal.coerceIn(0f, 1f),
        brightness = 1f - vertical.coerceIn(0f, 1f)
    )

    companion object {
        val Saver = listSaver<SpectrumColor, Float>(
            save = { listOf(it.hue, it.saturation, it.brightness) },
            restore = { (hue, saturation, brightness) -> SpectrumColor(hue, saturation, brightness) }
        )

        fun fromRgb(color: Color, previous: SpectrumColor? = null): SpectrumColor {
            val maximum = maxOf(color.red, color.green, color.blue)
            val chroma = maximum - minOf(color.red, color.green, color.blue)
            val hue = when {
                chroma == 0f -> previous?.hue ?: 0f
                maximum == color.red -> (60f * (color.green - color.blue) / chroma + 360f) % 360f
                maximum == color.green -> 120f + 60f * (color.blue - color.red) / chroma
                else -> 240f + 60f * (color.red - color.green) / chroma
            }
            val saturation = if (maximum == 0f) previous?.saturation ?: 0f else chroma / maximum
            return SpectrumColor(hue, saturation, maximum)
        }
    }
}

private val hueColors = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColorSpectrumPicker(selection: SpectrumColor, onSelect: (SpectrumColor) -> Unit) {
    val selectedHue = Color.hsv(selection.hue, 1f, 1f)
    val shadeLabel = stringResource(R.string.viewer_color_shade)
    val hueLabel = stringResource(R.string.viewer_color_hue)
    val selectShade by rememberUpdatedState<(Float, Float) -> Unit> { x, y -> onSelect(selection.withShade(x, y)) }
    val fieldHeight = (LocalConfiguration.current.screenHeightDp * 0.25f).dp.coerceIn(72.dp, 152.dp)
    val shape = RoundedCornerShape(8.dp)
    Canvas(
        Modifier.fillMaxWidth().height(fieldHeight).clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .semantics { contentDescription = shadeLabel }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    selectShade(down.position.x / size.width, down.position.y / size.height)
                    drag(down.id) { change ->
                        change.consume()
                        selectShade(change.position.x / size.width, change.position.y / size.height)
                    }
                }
            }
    ) {
        drawRect(Brush.horizontalGradient(listOf(Color.White, selectedHue)))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val radius = 8.dp.toPx()
        val inset = radius + 2.dp.toPx()
        val center = Offset(
            (selection.saturation * size.width).coerceIn(inset, size.width - inset),
            ((1f - selection.brightness) * size.height).coerceIn(inset, size.height - inset)
        )
        drawCircle(Color.Black, radius, center, style = Stroke(4.dp.toPx()))
        drawCircle(Color.White, radius, center, style = Stroke(2.dp.toPx()))
    }
    val colors = if (LocalLayoutDirection.current == LayoutDirection.Rtl) hueColors.asReversed() else hueColors
    val hueSlider = remember { SliderState(selection.hue, 0, 0f..360f) }
    SideEffect { hueSlider.value = selection.hue }
    Slider(
        state = hueSlider,
        onValueChange = { onSelect(selection.copy(hue = it)) },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = hueLabel },
        thumb = {
            Box(Modifier.size(20.dp).background(selectedHue, CircleShape)
                .border(1.dp, Color.Black, CircleShape).border(3.dp, Color.White, CircleShape))
        },
        track = {
            Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(Brush.horizontalGradient(colors)))
        }
    )
}
