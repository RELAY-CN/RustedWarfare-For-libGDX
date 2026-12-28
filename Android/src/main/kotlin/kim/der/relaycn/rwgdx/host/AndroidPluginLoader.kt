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
import kim.der.relaycn.rwgdx.plugin.UiSelection
import java.io.File
import java.util.zip.ZipFile

/** 宿主统一提供 Framework/libGDX 类型，只有选定入口及其依赖会执行插件代码。 */
class AndroidPluginLoader(context: Context, ui: String, protocol: String?) {
    /** 加载选定归档及其依赖的类加载器，无需外部文件时直接复用宿主加载器。 */
    val loader: ClassLoader
    /** 游戏内设置与启动页使用同一份选择记录。 */
    val selection: UiSelection
    init {
        val directory = directory(context)
        val jars = if (directory.exists()) {
            require(directory.isDirectory)
            checkNotNull(directory.listFiles()).filter { it.isFile && it.extension in setOf("jar", "apk") }.sortedBy { it.name }
        } else emptyList()
        val applications = selectedApplications(context)
        val groups = jars.map { listOf(it) } + applications.map { it.archives }
        val resolved = AndroidPluginArchive.resolve(groups, ui, protocol,
            PluginDeclaration.discover(javaClass.classLoader!!))
        val archives = resolved.archives
        val preferences = preferences(context)
        selection = UiSelection(resolved.catalog, ui, preferences.getString("ui", null)) { id ->
            check(preferences.edit().putString("ui", id).commit()) { "无法保存界面选择，请重试。" }
        }
        archives.filter { it in jars }.forEach { file ->
            ZipFile(file).use { check(it.getEntry("classes.dex") != null) { "Android plugin lacks classes.dex: ${file.name}" } }
            check(file.setReadOnly()) { "Cannot protect Android plugin: ${file.name}" }
        }
        val is64Bit = if (Build.VERSION.SDK_INT >= 23) Process.is64Bit()
            else System.getProperty("os.arch").orEmpty().contains("64")
        val abis = if (is64Bit) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
        val parent = javaClass.classLoader!!
        val cache = context.codeCacheDir
        loader = if (archives.isEmpty()) parent else AndroidPluginNativeLibraries.load(
            archives, File(cache, "plugin-libraries"), abis.toList()
        ) { libraries ->
            DexClassLoader(archives.joinToString(File.pathSeparator) { it.absolutePath }, cache.path,
                libraries.joinToString(File.pathSeparator).takeIf { it.isNotEmpty() }, parent)
        }
    }

    /**
     * 已安装且提供可用配置入口的插件应用。
     *
     * @property component 配置页面的组件名
     * @property label 用于列表显示和排序的应用入口名称
     * @property application 用于定位主包和拆分包的应用信息
     */
    class Installed(val component: ComponentName, val label: String, val application: ApplicationInfo) {
        /** 按主 APK 在前、拆分 APK 在后的顺序返回应用的全部归档。 */
        val archives: List<File> get() = listOf(File(application.sourceDir)) +
            application.splitSourceDirs.orEmpty().map(::File)
    }

    /** 提供插件目录、选择记录和已安装插件应用的发现入口。 */
    companion object {
        /** Material 配置页返回的动态色开关，旧版插件默认启用。 */
        const val MATERIAL_DYNAMIC_COLOR = "rw.material.dynamicColor"
        /** 用于查找和打开插件配置页面的 Intent 动作。 */
        const val CONFIGURE_ACTION = "kim.der.relaycn.rwframework.CONFIGURE_PLUGIN"
        /** 返回应用私有文件目录下的插件路径，调用本方法不会创建目录。 */
        fun directory(context: Context) = File(context.filesDir, "plugins")
        /** 返回记录插件应用、界面和协议选择的私有偏好设置。 */
        fun preferences(context: Context) = context.getSharedPreferences("rw-plugin-selection", Context.MODE_PRIVATE)

        /**
         * 按已启用的包名筛选插件应用，默认读取已保存的选择。
         *
         * @throws IllegalStateException 任一启用的包已无法找到
         */
        fun selectedApplications(context: Context,
            enabled: Set<String> = preferences(context).getStringSet("packages", emptySet()).orEmpty()): List<Installed> {
            val applications = installed(context).filter { it.component.packageName in enabled }
            val missing = enabled - applications.map { it.component.packageName }.toSet()
            check(missing.isEmpty()) { "已启用的插件应用不可用，请重新保存应用选择：$missing" }
            return applications
        }

        /** 查询导出且可用的插件配置页面，按包名去重并按显示名称排序。 */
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
