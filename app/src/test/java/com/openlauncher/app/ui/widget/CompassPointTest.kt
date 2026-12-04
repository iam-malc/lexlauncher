package com.openlauncher.app.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Test

class CompassPointTest {
    @Test fun sixteenPointsWithWrap() {
        assertEquals(0, compassPoint(0f))        // N
        assertEquals(0, compassPoint(11.2f))     // still N (N covers 348.75–11.25)
        assertEquals(1, compassPoint(11.3f))     // NNE
        assertEquals(15, compassPoint(338f))     // NNW
        assertEquals(0, compassPoint(355f))      // rounds up to N, not index 16
        assertEquals(8, compassPoint(180f))      // S
        assertEquals(12, compassPoint(-90f))     // W, if a bearing ever arrives negative
    }
}
