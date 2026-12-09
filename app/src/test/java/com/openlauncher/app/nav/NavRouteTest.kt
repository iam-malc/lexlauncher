package com.openlauncher.app.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavRouteTest {
    // keys as OsmAnd+ 5.4.11's ExternalApiHelper.getRouteDirectionsInfo writes them
    @Test fun fullTurnInfo() {
        val t = mapOf<String, Any?>(
            "current_turn_type" to "TR", "current_turn_name" to "Oxford Rd",
            "next_turn_distance" to 450, "next_turn_imminent" to 0, "next_turn_type" to "RNDB3",
            "next_turn_name" to " Jan Smuts Ave ", "next_turn_lanes" to "[5, 2, 3]",
            "after_nextturn_distance" to 900, "after_nextturn_type" to "TL"
        )
        assertEquals(
            NavRoute("RNDB3", 450, "Jan Smuts Ave", listOf(5, 2, 3), 3, 1080, 12400, 1_765_300_000L),
            parseRoute(t, true, 1080, 12400, 1_765_300_000L)
        )
    }

    @Test fun noRouteAndSparseRoute() {
        assertNull(parseRoute(null, false, 0, 0, 0))
        // a route with nothing else known (last stretch, or only distance + turn)
        assertEquals(NavRoute(), parseRoute(emptyMap(), false, 0, 0, 0))
        assertEquals(NavRoute(turnType = "C", turnDistanceM = 80), parseRoute(mapOf("next_turn_type" to "C", "next_turn_distance" to 80, "next_turn_name" to ""), true, 0, 0, 0))
        assertEquals(NavRoute(), parseRoute(null, true, 0, 0, 0))
        assertNull(parseLanes("[]"))
    }

    @Test fun arrows() {
        assertEquals(NavArrow(ArrowShape.TURN), navArrow("TL"))
        assertEquals(NavArrow(ArrowShape.TURN, right = true), navArrow("TR"))
        assertEquals(NavArrow(ArrowShape.STRAIGHT), navArrow("C"))
        assertEquals(NavArrow(ArrowShape.KEEP), navArrow("KL"))
        assertEquals(NavArrow(ArrowShape.SLIGHT, right = true), navArrow("TSLR"))
        assertEquals(NavArrow(ArrowShape.SHARP), navArrow("TSHL"))
        assertEquals(NavArrow(ArrowShape.UTURN, right = true), navArrow("TRU"))
        assertEquals(NavArrow(ArrowShape.ROUNDABOUT, exit = 3), navArrow("RNDB3"))
        assertEquals(NavArrow(ArrowShape.ROUNDABOUT, right = true, exit = 12), navArrow("RNLB12"))
        assertEquals(NavArrow(ArrowShape.STRAIGHT), navArrow("OFFR"))
        assertEquals(NavArrow(ArrowShape.STRAIGHT), navArrow(null))
        // lanes: (v shr 1) and 15 = turn, bit 0 = take this lane; 5 = TL taken, 2 = C, 11 = TR taken
        assertEquals(NavArrow(ArrowShape.TURN), laneArrow(5))
        assertEquals(true, laneActive(5))
        assertEquals(NavArrow(ArrowShape.STRAIGHT), laneArrow(2))
        assertEquals(false, laneActive(2))
        assertEquals(NavArrow(ArrowShape.TURN, right = true), laneArrow(11))
    }
}
