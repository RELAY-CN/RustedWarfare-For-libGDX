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
    fun rejects64BitRocketLibrariesForLinuxX86() {
        val header = elfHeader(2, 62)
        for (name in rocket) {
            Files.write(directory.resolve(name), header)
        }
        val entries = mutableMapOf<String, ByteArray>()
        PlatformNatives.collect("linux-x64", directory, null, entries)
        assertEquals(rocket, entries.keys.map { it.removePrefix("natives/linux-x64/") }.toSet())
        val error = assertThrows(IllegalStateException::class.java) {
            PlatformNatives.collect("linux-x86", directory, null, mutableMapOf())
        }
        assertTrue(error.message.orEmpty().contains("librocketConnector.so"))
    }

    @Test
    fun installsI386LibrariesUnderTheirLwjglResourcePaths() {
        val header = elfHeader(1, 3)
        for (name in rocket) {
            Files.write(directory.resolve(name), header)
        }
        val lwjgl = Files.createDirectory(directory.resolve("lwjgl"))
        val resources = listOf(
            "liblwjgl.so",
            "glfw/libglfw.so",
            "openal/libopenal.so",
            "opengl/liblwjgl_opengl.so",
            "stb/liblwjgl_stb.so",
        )
        for (path in resources) {
            Files.write(lwjgl.resolve(path.substringAfterLast('/')), header)
        }
        val entries = mutableMapOf<String, ByteArray>()
        PlatformNatives.collect("linux-x86", directory, lwjgl, entries)
        val expected = rocket.map { "natives/linux-x86/$it" } + resources.map { "linux/x86/org/lwjgl/$it" }
        assertEquals(expected.toSet(), entries.keys)

        Files.write(lwjgl.resolve("libglfw.so"), elfHeader(1, 40))
        val error = assertThrows(IllegalStateException::class.java) {
            PlatformNatives.collect("linux-x86", directory, lwjgl, mutableMapOf())
        }
        assertTrue(error.message.orEmpty().contains("Expected ELF i386"))
    }

    private fun elfHeader(elfClass: Byte, machine: Short): ByteArray =
        ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0, 0x464c457f)
            put(4, elfClass)
            put(5, 1)
            putShort(18, machine)
        }.array()
}
