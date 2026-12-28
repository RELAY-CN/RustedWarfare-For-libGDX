package kim.der.relaycn.rwgdx.host

import kim.der.relaycn.rwframework.plugin.PluginDeclaration
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.DataInputStream
import java.net.URLClassLoader
import java.util.zip.ZipFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.Adler32

/** 导入文件只读发布；读取声明不触碰 DEX 或执行插件代码。 */
object AndroidPluginArchive {
    private const val MAX_APK_BYTES = 256L * 1024 * 1024

    /** 在不继承宿主资源的临时加载器中汇总指定归档的插件声明。 */
    fun declarations(files: List<File>): List<PluginDeclaration> =
        URLClassLoader(files.map { it.toURI().toURL() }.toTypedArray(), null).use {
            PluginDeclaration.discover(it)
        }

    /** 每个导入 APK 对应一个独立插件；调用者负责关闭输入流。 */
    @JvmOverloads
    fun install(input: InputStream, directory: File, external: List<PluginDeclaration> = emptyList(),
        maxDexVersion: Int = 41, validatePlatform: (File) -> Unit = {}): PluginDeclaration {
        check(directory.isDirectory || directory.mkdirs()) { "无法创建插件目录" }
        val temporary = File.createTempFile("import-", ".tmp", directory)
        var failure: Throwable? = null
        try {
            FileOutputStream(temporary).use { output ->
                // Android 14 要求先打开句柄，再在写入任何字节前将路径标记为只读。
                check(temporary.setReadOnly()) { "无法保护导入文件" }
                val buffer = ByteArray(65536)
                var total = 0L
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException("导入已取消")
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_APK_BYTES) { "插件 APK 不能超过 256 MiB" }
                    output.write(buffer, 0, count)
                }
                output.fd.sync()
            }
            ZipFile(temporary).use { zip ->
                var expanded = 0L
                zip.entries().asSequence().forEach { entry ->
                    require(entry.size in 0..MAX_APK_BYTES) { "APK 解压长度无效" }
                    expanded += entry.size
                    require(expanded <= MAX_APK_BYTES) { "插件 APK 解压内容不能超过 256 MiB" }
                }
                require(zip.getEntry("classes.dex") != null && zip.getEntry("AndroidManifest.xml") != null) {
                    "请选择包含 DEX 的插件 APK"
                }
                zip.entries().asSequence().filter { it.name.matches(Regex("classes([2-9]|[1-9][0-9]+)?\\.dex")) }
                    .forEach { entry ->
                        require(entry.size in 112..MAX_APK_BYTES) { "DEX 长度无效" }
                        zip.getInputStream(entry).use { validateDex(it, entry.size, maxDexVersion) }
                    }
                val manifest = zip.getEntry("AndroidManifest.xml")
                require(manifest.size in 8..(4 * 1024 * 1024)) { "Manifest 长度无效" }
                validateManifest(zip.getInputStream(manifest).use { it.readBytes() })
            }
            validatePlatform(temporary)
            val declaration = declarations(listOf(temporary)).singleOrNull()
                ?: error("每个插件 APK 必须声明一个独立入口")
            val target = File(directory, "${declaration.descriptor.id}.apk")
            val existing = directory.listFiles().orEmpty().filter {
                it.isFile && it != target && it.extension in setOf("jar", "apk")
            }.flatMap { declarations(listOf(it)) }
            validateDeclarations(external + existing + declaration)
            // 同目录 rename 在 Android 私有文件系统原子替换，失败时旧插件仍保留。
            check(temporary.renameTo(target)) { "无法保存插件 APK" }
            return declaration
        } catch (caught: Throwable) {
            failure = caught
            throw caught
        } finally {
            if (temporary.exists() && !temporary.delete()) {
                // Windows 不允许删除只读临时文件；该路径从未交给类加载器。
                val removed = temporary.setWritable(true) && temporary.delete()
                if (!removed) {
                    val cleanup = java.io.IOException("无法清理导入临时文件")
                    if (failure != null) failure.addSuppressed(cleanup) else throw cleanup
                }
            }
        }
    }

    /** 校验插件声明集合，并拒绝占用内置 legacy 标识的协议。 */
    fun validateDeclarations(declarations: List<PluginDeclaration>) {
        PluginDeclaration.validate(declarations)
        require(declarations.none { "legacy" in it.protocolIds }) { "插件协议与内置 legacy 冲突" }
    }

    /** 返回所选界面、可选协议及其依赖的插件 ID 集合，legacy 由宿主提供。 */
    fun selected(declarations: List<PluginDeclaration>, ui: String, protocol: String?): Set<String> {
        validateDeclarations(declarations)
        return PluginDeclaration.select(declarations, ui, protocol.takeUnless { it == "legacy" })
            .map { it.descriptor.id }.toSet()
    }

    /** [catalog] 用于展示可选界面，只有 [archives] 中的包进入原生库与 DEX 加载流程。 */
    class Selection(val catalog: List<PluginDeclaration>, val archives: List<File>)

    /** 将每组归档视为一个整体。内置声明参与选择，不增加文件。 */
    fun resolve(groups: List<List<File>>, ui: String, protocol: String?, builtin: List<PluginDeclaration>): Selection {
        val declared = groups.map(::declarations)
        val catalog = builtin + declared.flatten()
        val selected = selected(catalog, ui, protocol)
        val archives = groups.zip(declared).filter { (_, entries) -> entries.any { it.descriptor.id in selected } }
            .flatMap { it.first }
        return Selection(catalog, archives)
    }

    private fun validateDex(input: InputStream, length: Long, maxVersion: Int) {
        val header = ByteArray(112)
        DataInputStream(input).readFully(header)
        val data = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val version = String(header, 4, 3, Charsets.US_ASCII).toIntOrNull()
        require(data.getInt(0) == 0x0a786564 && header[7] == 0.toByte() &&
            version in setOf(35, 37, 38, 39, 40, 41) && version!! <= maxVersion) { "DEX 格式或 Android 版本不兼容" }
        require(data.getInt(32).toLong() == length && data.getInt(36) == 112 && data.getInt(40) == 0x12345678) { "DEX 头部损坏" }
        val map = data.getInt(52)
        require(map >= 112 && map <= length - 4 && map % 4 == 0) { "DEX 缺少映射表" }
        for ((offset, width) in listOf(56 to 4, 64 to 4, 72 to 12, 80 to 8, 88 to 8, 96 to 32, 104 to 1)) {
            val size = data.getInt(offset); val start = data.getInt(offset + 4)
            require(size >= 0 && (size == 0 && start == 0 || size > 0 && start >= 112 && start.toLong() + size.toLong() * width <= length)) { "DEX 段越界" }
        }
        // 只保留头部和固定缓冲区，压缩 DEX 不得按解压长度成倍占用堆内存。
        val digest = MessageDigest.getInstance("SHA-1").apply { update(header, 32, 80) }
        val checksum = Adler32().apply { update(header, 12, 100) }
        val mapCount = ByteArray(4)
        val buffer = ByteArray(65536)
        var total = 112L
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException("导入已取消")
            val count = input.read(buffer)
            if (count < 0) break
            require(total + count <= length) { "DEX 长度不一致" }
            for (index in 0..3) {
                val position = map.toLong() + index - total
                if (position >= 0 && position < count) mapCount[index] = buffer[position.toInt()]
            }
            digest.update(buffer, 0, count)
            checksum.update(buffer, 0, count)
            total += count
        }
        require(total == length) { "DEX 长度不一致" }
        val count = ByteBuffer.wrap(mapCount).order(ByteOrder.LITTLE_ENDIAN).int
        require(count > 0 && count.toLong() * 12 + map + 4 <= length) { "DEX 映射表损坏" }
        require(header.copyOfRange(12, 32).contentEquals(digest.digest())) { "DEX 签名不一致" }
        require((data.getInt(8).toLong() and 0xffffffffL) == checksum.value) { "DEX 校验和不一致" }
    }

    private fun validateManifest(bytes: ByteArray) {
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(data.getShort(0).toInt() == 3 && data.getShort(2).toInt() == 8 && data.getInt(4) == bytes.size) { "Manifest 不是有效二进制 XML" }
        var offset = 8; var depth = 0; var roots = 0; var strings = false
        while (offset < bytes.size) {
            require(offset <= bytes.size - 8) { "Manifest 块头不完整" }
            val type = data.getShort(offset).toInt() and 0xffff
            val header = data.getShort(offset + 2).toInt() and 0xffff
            val size = data.getInt(offset + 4)
            require(header >= 8 && size >= header && size <= bytes.size - offset) { "Manifest 块越界" }
            when (type) {
                1 -> { require(header >= 28 && !strings); strings = true }
                0x102 -> {
                    require(strings && header == 16 && size >= 36) { "Manifest 元素损坏" }
                    val attributes = data.getShort(offset + 28).toInt() and 0xffff
                    val start = data.getShort(offset + 24).toInt() and 0xffff
                    val width = data.getShort(offset + 26).toInt() and 0xffff
                    require(start >= 20 && width >= 20 && 16L + start + attributes.toLong() * width <= size) { "Manifest 属性越界" }
                    if (depth++ == 0) roots++
                }
                0x103 -> { require(header == 16 && size >= 24 && depth > 0); depth-- }
                0x100, 0x101, 0x104, 0x180 -> Unit
                else -> error("Manifest 包含未知块")
            }
            offset += size
        }
        require(strings && roots == 1 && depth == 0) { "Manifest 缺少根元素或未闭合" }
    }
}
