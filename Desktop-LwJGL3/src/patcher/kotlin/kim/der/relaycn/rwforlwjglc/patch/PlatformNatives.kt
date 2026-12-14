package kim.der.relaycn.rwforlwjglc.patch

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path

/** 原版目录混放了两种位数的 Steam 和 Rocket 库，文件名不足以区分架构。 */
object PlatformNatives {
    /**
     * 按文件头筛选目标平台的游戏库，跳过由新后端提供的 LWJGL、OpenAL 和 JInput。
     *
     * @param target 支持 windows-x64、windows-x86 和 linux-x64。
     * @param directory 仅扫描该目录直接包含的常规文件。
     * @param entries 原地写入 natives/目标平台/文件名，同名条目会被替换。
     * @throws IllegalStateException 平台未知、目录不存在或缺少必需库。校验失败时已写入的条目不会回滚。
     */
    fun collect(target: String, directory: Path, entries: MutableMap<String, ByteArray>) {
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
            "linux-x64" -> listOf(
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
    }

    /** 按小端 ELF 或 PE 文件头识别支持的平台，无法匹配的文件返回 null。 */
    private fun architecture(bytes: ByteArray): String? {
        if (bytes.size < 64) {
            return null
        }
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (header.getInt(0) == 0x464c457f && bytes[5].toInt() == 1) {
            return if (bytes[4].toInt() == 2 && header.getShort(18).toInt() == 62) "linux-x64" else null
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
