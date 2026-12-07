package kim.der.relaycn.rwgdx.librocket

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LibRocketPlatformTest {
    @Test fun rejectsUnsupportedArchitectureBeforeNativeInitialization() {
        val os = System.getProperty("os.name")
        val arch = System.getProperty("os.arch")
        try {
            System.setProperty("os.name", "Linux")
            System.setProperty("os.arch", "aarch64")
            val failure = assertFailsWith<IllegalStateException> { LibRocketPlugin.requireSupportedPlatform() }
            assertTrue(failure.message.orEmpty().contains("linux-arm64"))
        } finally {
            System.setProperty("os.name", os)
            System.setProperty("os.arch", arch)
        }
    }
}
