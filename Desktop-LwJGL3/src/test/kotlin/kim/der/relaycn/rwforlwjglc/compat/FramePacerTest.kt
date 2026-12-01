package kim.der.relaycn.rwforlwjglc.compat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FramePacerTest {
    @Test
    fun resumesAtNormalCadenceAfterALongFrame() {
        val pacer = FramePacer()
        assertEquals(10_000_000L, pacer.delayNanos(100, 0))
        assertEquals(7_000_000L, pacer.delayNanos(100, 13_000_000))
        assertEquals(0L, pacer.delayNanos(100, 200_000_000))
        assertEquals(8_000_000L, pacer.delayNanos(100, 202_000_000))
    }

    @Test
    fun resetsWhenTheLimitChangesOrIsDisabled() {
        val pacer = FramePacer()
        assertEquals(10_000_000L, pacer.delayNanos(100, 0))
        assertEquals(20_000_000L, pacer.delayNanos(50, 1_000_000))
        assertEquals(0L, pacer.delayNanos(0, 2_000_000))
        assertEquals(20_000_000L, pacer.delayNanos(50, 3_000_000))
    }
}
