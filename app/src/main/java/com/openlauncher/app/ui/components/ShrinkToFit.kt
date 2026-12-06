package com.openlauncher.app.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * Text scale (0..1] that fits content needing [needW] × [needH] sp into [availW] × [availH] dp.
 * Never grows: at 1 the text is the size the tile asks for.
 */
internal fun fitScale(availW: Float, availH: Float, needW: Float, needH: Float, fontScale: Float): Float =
    minOf(1f, availW / (needW * fontScale), availH / (needH * fontScale)).coerceAtLeast(0.1f)

/**
 * Shrinks every sp inside when the content wouldn't fit the space it gets; dp sizes stay.
 * [needW]/[needH]: what the content needs at text scale 1, in sp (count fixed dp gaps as sp).
 * ponytail: the caller estimates its needs (monospace ≈ 0.6 em per character); measure the
 * real text if the estimates prove off on some tile.
 */
@Composable
fun ShrinkToFit(needW: Float, needH: Float, modifier: Modifier = Modifier.fillMaxSize(), content: @Composable () -> Unit) {
    BoxWithConstraints(modifier) {
        val d = LocalDensity.current
        val fit = fitScale(maxWidth.value, maxHeight.value, needW, needH, d.fontScale)
        CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * fit)) { content() }
    }
}
