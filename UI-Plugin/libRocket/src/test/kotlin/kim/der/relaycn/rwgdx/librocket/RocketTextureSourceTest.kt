package kim.der.relaycn.rwgdx.librocket

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RocketTextureSourceTest {
    @Test
    fun preservesOriginalColorChannelsAndModifiers() {
        assertEquals(0x44332211, RocketTextureSource.parse("widgets.png").color(0x11223344))
        assertEquals(0x7fffffff, RocketTextureSource.parse("nocolor:alpha(0.5):widgets.png").color(0x11223344))
        assertEquals(0x22332211, RocketTextureSource.parse("alpha(0.5):widgets.png").color(0x11223344))
    }

    @Test
    fun resolvesOriginalTexturePrefixesAndRejectsEscapes() {
        val root = File(System.getProperty("java.io.tmpdir"), "rocket-source-test").canonicalFile
        assertEquals(File(root, "assets/gui/widgets.png"), RocketTextureSource.parse("nocolor:widgets.png").file(root))
        assertEquals(File(root, "assets/gui/widgets.png"), RocketTextureSource.parse("assets/gui/widgets.png").file(root))
        assertEquals(File(root, "res/drawable/logo.png"), RocketTextureSource.parse("drawable:logo.png").file(root))
        assertEquals(File(root, "assets/maps/map.png"), RocketTextureSource.parse("lazy:thumbnail:assets:maps/map.png").file(root))
        assertFailsWith<IllegalArgumentException> { RocketTextureSource.parse("base:../outside.png").file(root) }
        assertFailsWith<IllegalArgumentException> { RocketTextureSource.parse("alpha(NaN):widgets.png") }
    }
}
