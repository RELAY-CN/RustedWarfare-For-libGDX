package kim.der.relaycn.rwgdx.librocket

import kim.der.relaycn.rwgdx.ui.OriginalViewport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OriginalViewportTest {
    @Test
    fun mapsWindowAndPointerWithTheSameScale() {
        val viewport = OriginalViewport()
        viewport.resize(640, 480)
        assertEquals(1f, viewport.scale)

        viewport.setMinimum(listOf(700.0, 900.0))
        viewport.resize(640, 480)
        assertEquals(1200, viewport.width)
        assertEquals(900, viewport.height)
        assertEquals(600, viewport.coordinate(320))
        assertEquals(450, viewport.coordinate(240))

        viewport.resize(1280, 960)
        assertEquals(1f, viewport.scale)
        assertEquals(320, viewport.coordinate(320))
    }

    @Test
    fun clearsPreviousMinimumWhenOpeningAnotherPage() {
        val viewport = OriginalViewport()
        viewport.setMinimum(listOf(700.0, 700.0))
        viewport.resize(640, 480)
        assertEquals(933, viewport.width)
        assertEquals(700, viewport.height)
        viewport.reset()
        viewport.resize(640, 480)
        assertEquals(800, viewport.width)
        assertEquals(600, viewport.height)
        assertFailsWith<IllegalArgumentException> { viewport.setMinimum(listOf(900.0, Double.NaN)) }
        assertFailsWith<IllegalArgumentException> { viewport.setMinimum(listOf(0.0, 600.0)) }
        assertFailsWith<IllegalArgumentException> { viewport.setMinimum(listOf(700.0)) }
        viewport.resize(600, 800)
        assertEquals(800, viewport.width)
        assertEquals(1067, viewport.height)
    }
}
