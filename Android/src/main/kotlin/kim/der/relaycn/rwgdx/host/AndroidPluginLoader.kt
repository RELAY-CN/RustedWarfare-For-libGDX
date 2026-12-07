package kim.der.relaycn.rwgdx.host

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import dalvik.system.DexClassLoader
import kim.der.relaycn.rwframework.plugin.PluginDeclaration
import java.io.File
import java.util.zip.ZipFile

/** 宿主统一提供 Framework/libGDX 类型，只有选定入口及其依赖会执行插件代码。 */
class AndroidPluginLoader(context: Context, ui: String, protocol: String?) {
    val loader: ClassLoader
    init {
        val directory = directory(context)
        val jars = if (directory.exists()) {
            require(directory.isDirectory)
            checkNotNull(directory.listFiles()).filter { it.isFile && it.extension in setOf("jar", "apk") }.sortedBy { it.name }
        } else emptyList()
        val applications = selectedApplications(context)
        val groups = jars.map { listOf(it) } + applications.map { it.archives }
        val archives = AndroidPluginArchive.selectedArchives(groups, ui, protocol,
            PluginDeclaration.discover(javaClass.classLoader!!))
        archives.filter { it in jars }.forEach { file ->
            ZipFile(file).use { check(it.getEntry("classes.dex") != null) { "Android plugin lacks classes.dex: ${file.name}" } }
            check(file.setReadOnly()) { "Cannot protect Android plugin: ${file.name}" }
        }
        val is64Bit = if (Build.VERSION.SDK_INT >= 23) Process.is64Bit()
            else System.getProperty("os.arch").orEmpty().contains("64")
        val abis = if (is64Bit) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
        val libraries = AndroidPluginNativeLibraries.prepare(archives, File(context.codeCacheDir, "plugin-libraries"), abis.toList())
        loader = if (archives.isEmpty()) javaClass.classLoader!! else
            DexClassLoader(archives.joinToString(File.pathSeparator) { it.absolutePath }, context.codeCacheDir.path,
                libraries.joinToString(File.pathSeparator).takeIf { it.isNotEmpty() }, javaClass.classLoader)
    }

    class Installed(val component: ComponentName, val label: String, val application: ApplicationInfo) {
        val archives: List<File> get() = listOf(File(application.sourceDir)) +
            application.splitSourceDirs.orEmpty().map(::File)
    }

    companion object {
        const val CONFIGURE_ACTION = "kim.der.relaycn.rwframework.CONFIGURE_PLUGIN"
        fun directory(context: Context) = File(context.filesDir, "plugins")
        fun preferences(context: Context) = context.getSharedPreferences("rw-plugin-selection", Context.MODE_PRIVATE)

        fun selectedApplications(context: Context,
            enabled: Set<String> = preferences(context).getStringSet("packages", emptySet()).orEmpty()): List<Installed> {
            val applications = installed(context).filter { it.component.packageName in enabled }
            val missing = enabled - applications.map { it.component.packageName }.toSet()
            check(missing.isEmpty()) { "已启用的插件应用不可用，请重新保存应用选择：$missing" }
            return applications
        }

        fun installed(context: Context): List<Installed> = context.packageManager.queryIntentActivities(
            Intent(CONFIGURE_ACTION).addCategory(Intent.CATEGORY_DEFAULT), PackageManager.MATCH_DEFAULT_ONLY,
        ).filter { it.activityInfo.exported && it.activityInfo.enabled && it.activityInfo.applicationInfo.enabled }
            .map { result ->
                val activity = result.activityInfo
                Installed(ComponentName(activity.packageName, activity.name),
                    result.loadLabel(context.packageManager).toString(), activity.applicationInfo)
            }.distinctBy { it.component.packageName }.sortedBy { it.label }

        /** 列表阶段仅使用 ZIP 资源加载器，避免为了展示选项而初始化 DEX。 */
        fun declarations(context: Context,
            enabled: Set<String> = preferences(context).getStringSet("packages", emptySet()).orEmpty()): List<PluginDeclaration> {
            val imports = directory(context).listFiles().orEmpty()
                .filter { it.isFile && it.extension in setOf("jar", "apk") }.sortedBy { it.name }
            val applications = selectedApplications(context, enabled)
            return PluginDeclaration.discover(AndroidPluginLoader::class.java.classLoader!!) +
                AndroidPluginArchive.declarations(imports + applications.flatMap { it.archives })
        }
    }
}
