package kim.der.relaycn.rwgdx.librocket

import java.io.File
import java.nio.file.Files

/** 原版 JNI 仅接受文件路径，因此把插件内的原版资源释放到独立临时目录。 */
internal object RocketAssets {
    fun extract(): File {
        val loader = RocketAssets::class.java.classLoader
        val index = checkNotNull(loader.getResourceAsStream("librocket-assets.list")) { "libRocket original asset index is missing" }
        val root = Files.createTempDirectory("rw-librocket-").toFile()
        root.deleteOnExit()
        index.bufferedReader().useLines { paths -> paths.filter { it.isNotBlank() }.forEach { path ->
            require(!path.startsWith('/') && ':' !in path && path.split('/').none { it == ".." }) { "Invalid bundled asset: $path" }
            val target = File(root, path)
            target.parentFile.mkdirs()
            checkNotNull(loader.getResourceAsStream("original-ui/$path")) { "Missing bundled asset: $path" }.use { input ->
                target.outputStream().use { input.copyTo(it) }
            }
            target.deleteOnExit()
        } }
        return root
    }
}
