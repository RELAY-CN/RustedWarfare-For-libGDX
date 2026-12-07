package kim.der.relaycn.rwgdx.host

import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipFile

/** 按进程 ABI 提取插件原生库；内容哈希隔离版本，避免覆盖仍由旧游戏实例使用的库。 */
object AndroidPluginNativeLibraries {
    private const val MAX_NATIVE_BYTES = 256L * 1024 * 1024

    /** 返回可供 DexClassLoader 搜索的私有目录，兼容 APK 中压缩和未压缩的 .so。 */
    fun prepare(archives: List<File>, directory: File, abis: List<String>): List<String> {
        return archives.mapNotNull { archive ->
            ZipFile(archive).use { zip ->
                val available = zip.entries().asSequence().map { it.name.split('/') }
                    .filter { it.size >= 3 && it[0] == "lib" && it.last().endsWith(".so") }
                    .map { it[1] }.toSet()
                if (available.isEmpty()) return@mapNotNull null
                // 每个选中归档均须兼容；不能用另一插件的 ABI 掩盖当前归档缺库。
                val abi = requireNotNull(abis.firstOrNull { it in available }) {
                    "插件 ${archive.name} 原生库不支持当前进程 ABI：$abis"
                }
                val entries = zip.entries().asSequence().filter {
                    it.name.startsWith("lib/$abi/") && it.name.endsWith(".so") && !it.isDirectory
                }.toList()
                if (entries.isEmpty()) return@mapNotNull null
                val names = entries.map { it.name.removePrefix("lib/$abi/") }
                require(names.all { it.matches(Regex("lib[A-Za-z0-9_.+-]+\\.so")) } &&
                    names.distinct().size == names.size) { "插件包含非法或重复原生库路径：${archive.name}" }
                val digest = MessageDigest.getInstance("SHA-256")
                archive.inputStream().use { input ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                val target = File(directory, "$hash/$abi")
                check(target.isDirectory || target.mkdirs()) { "无法创建插件原生库目录" }
                var total = 0L
                entries.zip(names).forEach { (entry, name) ->
                    require(entry.size >= 0 && entry.size <= MAX_NATIVE_BYTES - total) { "插件原生库超过 256 MiB" }
                    total += entry.size
                    val library = File(target, name)
                    if (!library.isFile) {
                        val temporary = File.createTempFile("native-", ".tmp", target)
                        try {
                            zip.getInputStream(entry).use { input ->
                                FileOutputStream(temporary).use { output ->
                                    val buffer = ByteArray(65536)
                                    var written = 0L
                                    while (true) {
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        written += count
                                        require(written <= entry.size) { "插件原生库长度不一致" }
                                        output.write(buffer, 0, count)
                                    }
                                    check(written == entry.size) { "插件原生库不完整" }
                                    output.fd.sync()
                                }
                            }
                            check(temporary.renameTo(library)) { "无法保存插件原生库" }
                        } finally {
                            if (temporary.exists()) check(temporary.delete()) { "无法清理插件原生库临时文件" }
                        }
                    }
                }
                target.absolutePath
            }
        }
    }
}
