package com.openlauncher.app.ui.widget

import com.openlauncher.app.ui.theme.LocalStyle
import com.openlauncher.app.ui.theme.or
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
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
    val contentColor = if (isDayMode) Color(0xFF111111) else MaterialTheme.colorScheme.onBackground
    val subColor     = if (isDayMode) Color(0xFF888888) else LocalStyle.current.sub or MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)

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
                        fontSize   = if (compact) 26.sp else 32.sp,
                        fontWeight = FontWeight.Light,
                        letterSpacing = 1.sp,
                        maxLines   = 1
                    )
                }
                if (compact) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = state.conditionIcon, fontSize = 24.sp)
                        Spacer(Modifier.width(8.dp))
                        temp()
                    }
                } else {
                    Text(text = state.conditionIcon, fontSize = 34.sp)
                    Spacer(Modifier.height(4.dp))
                    temp()
                }
                Text(
                    text          = state.conditionLabel.uppercase(),
                    color         = subColor,
                    fontSize      = 9.sp,
                    letterSpacing = 1.sp,
                    maxLines      = 1,
                    overflow      = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
        }
    }
}
