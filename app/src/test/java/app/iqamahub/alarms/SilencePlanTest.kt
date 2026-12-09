package app.iqamahub.alarms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SilencePlanTest {
    private val min = 60_000L

    @Test fun joinsOverlapsAndFindsEdges() {
        val p = SilencePlan.parse("""{"mode":"vibrate","windows":[[${30 * min},${45 * min}],[${0},${20 * min}],[${15 * min},${25 * min}]]}""")!!
        assertEquals(listOf(Quiet(0, 25 * min), Quiet(30 * min, 45 * min)), p.windows)
        assertEquals(Quiet(0, 25 * min), SilencePlan.inside(p, 10 * min))
        assertNull(SilencePlan.inside(p, 25 * min)) // the end itself is no longer quiet
        assertEquals(25 * min, SilencePlan.nextEdge(p, 10 * min))
        assertEquals(30 * min, SilencePlan.nextEdge(p, 26 * min))
        assertNull(SilencePlan.nextEdge(p, 45 * min))
    }

    @Test fun refusesBadData() {
        assertNull(SilencePlan.parse(null))
        assertNull(SilencePlan.parse("{"))
        assertNull(SilencePlan.parse("""{"mode":"loud","windows":[]}"""))
        // backwards or hours long: dropped
        assertEquals(emptyList<Quiet>(), SilencePlan.parse("""{"mode":"dnd","windows":[[100,50],[0,${4 * 60 * min}]]}""")!!.windows)
    }
}
