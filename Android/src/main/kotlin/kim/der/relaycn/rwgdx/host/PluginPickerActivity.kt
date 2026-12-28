package kim.der.relaycn.rwgdx.host

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.util.Log
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import kim.der.relaycn.rwgdx.plugin.UiSelection
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** 安装和选择在独立 Activity 完成，libGDX 宿主始终走完整初始化及销毁流程。 */
class PluginPickerActivity : Activity() {
    private val worker = ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(1)) {
        Thread(it, "rw-plugin-import")
    }
    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var ui: Spinner
    private lateinit var protocol: Spinner
    private lateinit var launch: Button
    private val buttons = mutableListOf<Button>()
    private var uiIds = emptyList<String>()
    private var protocolIds = listOf("legacy")
    private var busy = false
    private var pendingImport: Uri? = null
    private var configuringPackage: String? = null

    /** 创建插件管理和启动控件，恢复等待配置结果的插件包名。 */
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        configuringPackage = savedInstanceState?.getString("configuringPackage")
        title = "游戏插件"
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (24 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(content) })
        label("游戏插件", 26f)
        label("选择界面和联机协议。插件将在游戏进程中运行，请只导入可信来源的 APK。")
        button("导入插件 APK") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/vnd.android.package-archive"
            }, IMPORT_APK)
        }
        button("选择已安装插件应用") { chooseApplications() }
        button("配置已安装插件") { configureApplication() }
        button("管理已导入插件") { manageImports() }
        button("刷新插件列表") { refresh() }
        label("界面")
        ui = Spinner(this).also { content.addView(it, row()); it.contentDescription = "界面插件" }
        label("联机协议")
        protocol = Spinner(this).also { content.addView(it, row()); it.contentDescription = "联机协议" }
        progress = ProgressBar(this).apply { visibility = View.GONE }.also { content.addView(it) }
        status = label("")
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        launch = button("启动游戏") { startGame() }
    }

    /** 返回前台时，若无后台任务或待导入文件则重新读取插件声明。 */
    override fun onResume() {
        super.onResume()
        if (!busy && pendingImport == null) refresh()
    }

    private fun refresh() {
        uiIds = emptyList()
        execute("正在读取插件声明…") {
            readDeclarations()
        }
    }

    private fun readDeclarations(declarations: List<kim.der.relaycn.rwframework.plugin.PluginDeclaration> =
        AndroidPluginLoader.declarations(this)) {
        AndroidPluginArchive.validateDeclarations(declarations)
        val available = UiSelection.available(declarations)
        val interfaces = available.flatMap { it.uiIds }.sorted()
        val protocols = available.flatMap { it.protocolIds }.sorted()
        val preferences = AndroidPluginLoader.preferences(this)
        val selectedUi = intent.getStringExtra("rw.ui") ?: preferences.getString("ui", "rmlui")
        val selectedProtocol = intent.getStringExtra("rw.protocol") ?: preferences.getString("protocol", "legacy")
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            uiIds = interfaces
            protocolIds = listOf("legacy") + protocols
            bind(ui, uiIds, selectedUi)
            bind(protocol, protocolIds, selectedProtocol)
            status.text = intent.getStringExtra("rw.plugin.error") ?: if (uiIds.isEmpty()) "尚未安装界面插件，请导入 APK 或选择已安装应用。"
                else "可用插件 ${available.size} / ${declarations.size}，请选择界面后启动。"
            intent.removeExtra("rw.plugin.error")
        }
    }

    private fun bind(spinner: Spinner, values: List<String>, selected: String?) {
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, listOf("请选择") + values).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        // 缺失原选择时保留“请选择”，不能静默换成另一种 UI 或协议。
        spinner.setSelection(values.indexOf(selected) + 1)
    }

    private fun chooseApplications() {
        val applications = AndroidPluginLoader.installed(this)
        val preferences = AndroidPluginLoader.preferences(this)
        val enabled = preferences.getStringSet("packages", emptySet()).orEmpty().toMutableSet()
        AlertDialog.Builder(this).setTitle("启用已安装插件")
            .setMultiChoiceItems(applications.map { "${it.label}\n${it.component.packageName}" }.toTypedArray(),
                applications.map { it.component.packageName in enabled }.toBooleanArray()) { _, which, checked ->
                val name = applications[which].component.packageName
                if (checked) enabled.add(name) else enabled.remove(name)
            }.setNegativeButton("取消", null).setPositiveButton("保存") { _, _ ->
                // 同步清除已卸载插件，避免旧包名永远阻塞下一次启动。
                enabled.retainAll(applications.map { it.component.packageName }.toSet())
                execute("正在验证插件选择…") {
                    val declarations = AndroidPluginLoader.declarations(this, enabled)
                    AndroidPluginArchive.validateDeclarations(declarations)
                    check(preferences.edit().putStringSet("packages", enabled).commit()) { "无法保存插件选择，请重试。" }
                    readDeclarations(declarations)
                }
            }.show()
    }

    private fun configureApplication() {
        val applications = AndroidPluginLoader.installed(this)
        if (applications.isEmpty()) { status.text = "请先安装插件应用，再打开其配置页。"; return }
        AlertDialog.Builder(this).setTitle("插件配置")
            .setItems(applications.map { it.label }.toTypedArray()) { _, which ->
                try {
                    configuringPackage = applications[which].component.packageName
                    startActivityForResult(Intent(AndroidPluginLoader.CONFIGURE_ACTION)
                        .setComponent(applications[which].component)
                        .putExtra("rw.ui", uiIds.getOrNull(ui.selectedItemPosition - 1))
                        .putExtra("rw.protocol", protocolIds.getOrNull(protocol.selectedItemPosition - 1)), CONFIGURE_PLUGIN)
                } catch (failure: ActivityNotFoundException) {
                    status.text = "插件应用已不可用，请重新选择。"
                    Log.e("Plugins", "无法打开插件配置", failure)
                } catch (failure: SecurityException) {
                    status.text = "插件配置页未允许游戏访问，请从插件应用打开。"
                    Log.e("Plugins", "插件配置权限不足", failure)
                }
            }.setNegativeButton("取消", null).show()
    }

    private fun manageImports() {
        val files = AndroidPluginLoader.directory(this).listFiles().orEmpty()
            .filter { it.isFile && it.extension in setOf("apk", "jar") }.sortedBy { it.name }
        if (files.isEmpty()) { status.text = "尚未导入插件。"; return }
        AlertDialog.Builder(this).setTitle("删除已导入插件")
            .setItems(files.map { it.name }.toTypedArray()) { _, which ->
                val file = files[which]
                AlertDialog.Builder(this).setMessage("删除 ${file.name}？之后可重新导入旧版本。")
                    .setNegativeButton("取消", null).setPositiveButton("删除") { _, _ ->
                        execute("正在删除插件…") { check(file.delete()) { "无法删除插件" }; readDeclarations() }
                    }.show()
            }.setNegativeButton("取消", null).show()
    }

    private fun startGame() {
        val selectedUi = uiIds.getOrNull(ui.selectedItemPosition - 1)
        val selectedProtocol = protocolIds.getOrNull(protocol.selectedItemPosition - 1)
        if (selectedUi == null || selectedProtocol == null) {
            status.text = "请选择已安装的界面和联机协议。"; return
        }
        val saved = AndroidPluginLoader.preferences(this).edit()
            .putString("ui", selectedUi).putString("protocol", selectedProtocol).commit()
        if (!saved) { status.text = "无法保存选择，请重试。"; return }
        // 返回启动页时重新读取游戏中保存的选择。
        intent.removeExtra("rw.ui")
        intent.removeExtra("rw.protocol")
        startActivity(Intent(this, RwGdxActivity::class.java)
            .putExtra("rw.ui", selectedUi).putExtra("rw.protocol", selectedProtocol))
    }

    /** 校验并保存插件配置返回的选择，或将选中的 APK 交给后台导入流程。 */
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CONFIGURE_PLUGIN) {
            val packageName = configuringPackage
            configuringPackage = null
            if (resultCode != RESULT_OK || packageName == null) return
            execute("正在保存插件配置…") {
                val application = checkNotNull(AndroidPluginLoader.installed(this)
                    .singleOrNull { it.component.packageName == packageName }) { "插件应用已不可用" }
                val declarations = AndroidPluginArchive.declarations(application.archives)
                val selectedUi = data?.getStringExtra("rw.ui")
                val selectedProtocol = data?.getStringExtra("rw.protocol")
                require(selectedUi == null || declarations.any { selectedUi in it.uiIds }) { "配置返回未声明的界面" }
                require(selectedProtocol == null || selectedProtocol == "legacy" || declarations.any {
                    selectedProtocol in it.protocolIds
                }) { "配置返回未声明的协议" }
                val preferences = AndroidPluginLoader.preferences(this)
                val enabled = preferences.getStringSet("packages", emptySet()).orEmpty() + packageName
                val candidate = AndroidPluginLoader.declarations(this, enabled)
                // 全量候选及依赖验证成功后才持久化，失败不能覆盖上一次可用选择。
                AndroidPluginArchive.selected(candidate,
                    selectedUi ?: intent.getStringExtra("rw.ui") ?: preferences.getString("ui", "rmlui")!!,
                    selectedProtocol ?: intent.getStringExtra("rw.protocol") ?: preferences.getString("protocol", "legacy"))
                val editor = preferences.edit().putStringSet("packages", enabled)
                if (selectedUi != null) editor.putString("ui", selectedUi)
                // 仅允许已验证的 Material 提供方修改主题，旧版结果保留既有偏好。
                val colorKey = AndroidPluginLoader.MATERIAL_DYNAMIC_COLOR
                if (selectedUi == "material" && data.hasExtra(colorKey)) {
                    // 类型不匹配时 getBooleanExtra 会返回默认值，需先确认原始类型。
                    @Suppress("DEPRECATION")
                    val enabledColor = data.extras?.get(colorKey) as? Boolean
                    requireNotNull(enabledColor) { "动态色配置必须为布尔值" }
                    editor.putBoolean(colorKey, enabledColor)
                }
                if (selectedProtocol != null) editor.putString("protocol", selectedProtocol)
                check(editor.commit()) { "无法保存配置" }
                if (selectedUi != null) intent.removeExtra("rw.ui")
                if (selectedProtocol != null) intent.removeExtra("rw.protocol")
                readDeclarations(candidate)
            }
            return
        }
        if (requestCode != IMPORT_APK || resultCode != RESULT_OK) return
        pendingImport = data?.data ?: return
        if (!busy) importPending()
    }

    private fun importPending() {
        val uri = pendingImport ?: return
        pendingImport = null
        uiIds = emptyList()
        execute("正在导入并校验 APK…") {
            checkNotNull(contentResolver.openInputStream(uri)) { "无法打开选择的 APK" }.use {
                val external = kim.der.relaycn.rwframework.plugin.PluginDeclaration.discover(javaClass.classLoader!!) +
                    AndroidPluginLoader.selectedApplications(this).flatMap { app -> AndroidPluginArchive.declarations(app.archives) }
                val dexVersion = when { Build.VERSION.SDK_INT >= 35 -> 41; Build.VERSION.SDK_INT >= 30 -> 40
                    Build.VERSION.SDK_INT >= 28 -> 39; Build.VERSION.SDK_INT >= 26 -> 38
                    Build.VERSION.SDK_INT >= 24 -> 37; else -> 35 }
                AndroidPluginArchive.install(it, AndroidPluginLoader.directory(this), external, dexVersion) { file ->
                    val info = checkNotNull(packageManager.getPackageArchiveInfo(file.absolutePath, 0)) { "Android 无法解析插件 APK" }
                    if (Build.VERSION.SDK_INT >= 24) require(checkNotNull(info.applicationInfo).minSdkVersion <= Build.VERSION.SDK_INT) {
                        "插件要求更新的 Android 版本"
                    }
                }
            }
            readDeclarations()
        }
    }

    private fun execute(message: String, action: () -> Unit) {
        if (busy) return
        busy = true
        uiIds = emptyList()
        buttons.forEach { it.isEnabled = false }
        progress.visibility = View.VISIBLE
        status.text = message
        worker.execute {
            try { action() } catch (failure: Exception) {
                Log.e("Plugins", message, failure)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) status.text = "${failure.message}\n请检查插件文件或应用选择后重试。"
                }
            } finally {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        busy = false
                        progress.visibility = View.GONE
                        buttons.forEach { it.isEnabled = true }
                        launch.isEnabled = uiIds.isNotEmpty()
                        if (pendingImport != null) importPending()
                    }
                }
            }
        }
    }

    private fun label(value: String, size: Float = 16f) = TextView(this).apply {
        text = value; textSize = size
        setPadding(0, 8, 0, 8)
        content.addView(this, row())
    }

    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value; isAllCaps = false
        minHeight = (48 * resources.displayMetrics.density).toInt()
        setOnClickListener { action() }
        content.addView(this, row())
        buttons.add(this)
    }

    private fun row() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT)

    /** 请求中断正在处理的插件任务并放弃排队任务。 */
    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }

    /** 保存正在配置的应用包名，以便重建后核对配置结果。 */
    override fun onSaveInstanceState(state: Bundle) {
        state.putString("configuringPackage", configuringPackage)
        super.onSaveInstanceState(state)
    }

    /** 区分文件选择和外部插件配置页面的返回请求。 */
    companion object { private const val IMPORT_APK = 1; private const val CONFIGURE_PLUGIN = 2 }
}
