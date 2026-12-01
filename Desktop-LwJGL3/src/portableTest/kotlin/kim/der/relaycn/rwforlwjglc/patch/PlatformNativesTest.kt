package kim.der.relaycn.rwforlwjglc.patch

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path

class PlatformNativesTest {
    @TempDir
    lateinit var directory: Path

    private val rocket =
        setOf("librocketConnector.so", "libRocketCore.so.1", "libRocketControls.so.1", "libRocketDebugger.so.1")

    @Test
    fun bundlesOnlyX64LibrariesFromMixedLinuxDirectory() {
        val header = elfHeader(2, 62)
        for (name in rocket) {
            Files.write(directory.resolve(name), header)
        }
        Files.write(directory.resolve("libsteam_api.so"), elfHeader(1, 3))
        val entries = mutableMapOf<String, ByteArray>()
        PlatformNatives.collect("linux-x64", directory, entries)
        assertEquals(rocket, entries.keys.map { it.removePrefix("natives/linux-x64/") }.toSet())
    }

    @Test
    fun rejects32BitRocketLibrariesForLinuxX64() {
        val header = elfHeader(1, 3)
        for (name in rocket) {
            Files.write(directory.resolve(name), header)
        }
        val error = assertThrows(IllegalStateException::class.java) {
            PlatformNatives.collect("linux-x64", directory, mutableMapOf())
        }
        assertTrue(error.message.orEmpty().contains("librocketConnector.so"))
    }

    private fun elfHeader(elfClass: Byte, machine: Short): ByteArray =
        ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0, 0x464c457f)
            put(4, elfClass)
            put(5, 1)
            putShort(18, machine)
        }.array()
}
