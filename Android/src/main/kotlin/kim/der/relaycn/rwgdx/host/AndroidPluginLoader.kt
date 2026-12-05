package kim.der.relaycn.rwgdx.host

import android.content.Context
import dalvik.system.DexClassLoader
import java.io.File
import java.util.zip.ZipFile

/** Android 外部插件是含 classes.dex 的 JAR；私有副本设为只读以支持 Android 14。 */
class AndroidPluginLoader(context: Context) {
    val loader: ClassLoader
    init {
        val directory = File(context.filesDir, "plugins")
        val jars = if (directory.exists()) {
            require(directory.isDirectory)
            checkNotNull(directory.listFiles()).filter { it.isFile && it.extension == "jar" }.sortedBy { it.name }
        } else emptyList()
        jars.forEach { file ->
            ZipFile(file).use { check(it.getEntry("classes.dex") != null) { "Android plugin lacks classes.dex: ${file.name}" } }
            check(file.setReadOnly()) { "Cannot protect Android plugin: ${file.name}" }
        }
        loader = if (jars.isEmpty()) javaClass.classLoader!! else
            DexClassLoader(jars.joinToString(File.pathSeparator) { it.absolutePath }, context.codeCacheDir.path, null, javaClass.classLoader)
    }
}
