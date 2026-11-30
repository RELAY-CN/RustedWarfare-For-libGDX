package kim.der.relaycn.rwforlwjglc.patch

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path

/** 原版目录混放了两种位数的 Steam 和 Rocket 库，文件名不足以区分架构。 */
object PlatformNatives {
    private val linuxLwjgl = mapOf(
        "liblwjgl.so" to "org/lwjgl",
        "libglfw.so" to "org/lwjgl/glfw",
        "libopenal.so" to "org/lwjgl/openal",
        "liblwjgl_opengl.so" to "org/lwjgl/opengl",
        "liblwjgl_stb.so" to "org/lwjgl/stb",
    )

    fun collect(target: String, directory: Path, lwjglDirectory: Path?, entries: MutableMap<String, ByteArray>) {
        val required = when (target) {
            "windows-x64" -> listOf("rocketConnector64.dll", "librocket64.dll", "freetype.dll")
            "windows-x86" -> listOf(
                "rocketConnector.dll",
                "libRocketCore.dll",
                "libRocketControls.dll",
                "libRocketDebugger.dll",
                "libgcc_s_dw2-1.dll",
                "libstdc++-6.dll",
                "freetype6.dll",
                "zlib1.dll",
            )
            "linux-x64", "linux-x86" -> listOf(
                "librocketConnector.so",
                "libRocketCore.so.1",
                "libRocketControls.so.1",
                "libRocketDebugger.so.1",
            )
            else -> error("Unknown target: $target")
        }
        val prefix = "natives/$target/"
        check(Files.isDirectory(directory)) { "Missing $target game native directory: $directory" }
        Files.list(directory).use { files ->
            for (file in files.filter { Files.isRegularFile(it) }.sorted().toList()) {
                val name = file.fileName.toString()
                val lower = name.lowercase()
                if (!lower.endsWith(".dll") && !lower.endsWith(".so") && ".so." !in lower) {
                    continue
                }
                if (lower.removePrefix("lib").startsWith("lwjgl") ||
                    lower.removePrefix("lib").startsWith("openal") || "jinput" in lower
                ) {
                    continue
                }
                val bytes = Files.readAllBytes(file)
                if (architecture(bytes) == target) {
                    entries[prefix + name] = bytes
                }
            }
        }
        val missing = required.filter { prefix + it !in entries }
        check(missing.isEmpty()) { "Missing $target game natives in $directory: ${missing.joinToString()}" }
        if (target == "linux-x86") {
            val source = requireNotNull(lwjglDirectory) { "Set -PlinuxX86LwjglDir to the LWJGL 3.4.3 i386 libraries" }
            for ((name, module) in linuxLwjgl) {
                val bytes = Files.readAllBytes(source.resolve(name))
                check(architecture(bytes) == target) { "Expected ELF i386: ${source.resolve(name)}" }
                entries["linux/x86/$module/$name"] = bytes
            }
        }
    }

    private fun architecture(bytes: ByteArray): String? {
        if (bytes.size < 64) {
            return null
        }
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (header.getInt(0) == 0x464c457f && bytes[5].toInt() == 1) {
            return when {
                bytes[4].toInt() == 1 && header.getShort(18).toInt() == 3 -> "linux-x86"
                bytes[4].toInt() == 2 && header.getShort(18).toInt() == 62 -> "linux-x64"
                else -> null
            }
        }
        if (header.getShort(0).toInt() != 0x5a4d) {
            return null
        }
        val pe = header.getInt(0x3c)
        if (pe !in 0..bytes.size - 6 || header.getInt(pe) != 0x4550) {
            return null
        }
        return when (header.getShort(pe + 4).toInt() and 0xffff) {
            0x014c -> "windows-x86"
            0x8664 -> "windows-x64"
            else -> null
        }
    }
}
