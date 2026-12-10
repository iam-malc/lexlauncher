package com.openlauncher.app.ui.widget

import com.openlauncher.app.ui.theme.LexText
import com.openlauncher.app.ui.theme.LocalColors
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.model.WeatherState

@Composable
fun WeatherWidget(
    state: WeatherState?,
    accent: Color,
    metric: Boolean,
    isDayMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val c = LocalColors.current
    val contentColor = c.fg
    val subColor     = c.sub

    // ponytail: two layouts by tile height; the tile title sits in the top ~20 dp, so short
    // tiles (3x3 / 4x3 grids) put the icon beside the temperature instead of above it.
    BoxWithConstraints(modifier = modifier) {
        if (state != null) {
            val compact = maxHeight < 220.dp
            Column(
                modifier            = Modifier.fillMaxSize().padding(start = 14.dp, top = 22.dp, bottom = if (compact) 10.dp else 14.dp),
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.Start
            ) {
                val temp = @Composable {
                    Text(
                        text       = state.temperatureDisplay(metric),
                        color      = contentColor,
                        fontSize   = if (compact) LexText.Value else LexText.Big,   // compact 1×1 keeps room beside the icon
                        fontWeight = FontWeight.Light,
                        letterSpacing = 1.sp,
                        maxLines   = 1
                    )
                }
                if (compact) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = state.conditionIcon, fontSize = LexText.Value)
                        Spacer(Modifier.width(8.dp))
                        temp()
                    }
                } else {
                    Text(text = state.conditionIcon, fontSize = LexText.Big)
                    Spacer(Modifier.height(4.dp))
                    temp()
                }
                Text(
                    text          = state.conditionLabel.uppercase(),
                    color         = subColor,
                    fontSize      = LexText.Small,
                    letterSpacing = 1.sp,
                    maxLines      = 1,
                    overflow      = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
        }
    }
}
