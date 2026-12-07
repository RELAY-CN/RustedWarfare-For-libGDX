package kim.der.relaycn.rwgdx.host

import kim.der.relaycn.rwframework.plugin.PluginDeclaration
import java.awt.Desktop
import java.awt.GraphicsEnvironment
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.Paths
import java.net.URLClassLoader
import javax.swing.JFileChooser
import javax.swing.JOptionPane
import javax.swing.ButtonGroup
import javax.swing.BoxLayout
import javax.swing.JPanel
import javax.swing.JRadioButton

/** 缺失默认 UI 时先提供安装入口，避免初始化引擎后才因无插件崩溃。 */
object DesktopPluginPicker {
    fun choose(): Boolean {
        val directory = DesktopPluginLoader.directory()
        while (true) {
            val declarations = try {
                DesktopPluginLoader(directory).use { PluginDeclaration.discover(it.loader) }
            } catch (failure: Exception) {
                if (GraphicsEnvironment.isHeadless()) { System.err.println("插件读取失败：${failure.message}；目录：$directory"); return false }
                JOptionPane.showMessageDialog(null, "插件读取失败：${failure.message}\n请打开插件目录移除损坏或重复的 JAR。")
                emptyList()
            }
            val interfaces = declarations.flatMap { it.uiIds }.sorted()
            val selected = System.getProperty("rw.ui", "rmlui")
            val protocol = System.getProperty("rw.protocol", "legacy")
            val problem = try {
                require(declarations.none { "legacy" in it.protocolIds }) { "插件协议与内置 legacy 冲突" }
                PluginDeclaration.select(declarations, selected, protocol.takeUnless { it == "legacy" })
                return true
            } catch (failure: Exception) { failure.message }
            val message = "插件选择无效：$problem\n请安装或选择界面插件（默认 rmlui）。\n插件目录：$directory\n已安装界面：${interfaces.joinToString().ifEmpty { "无" }}"
            if (GraphicsEnvironment.isHeadless()) { System.err.println(message); return false }
            when (JOptionPane.showOptionDialog(null, message, "游戏插件", JOptionPane.DEFAULT_OPTION,
                JOptionPane.INFORMATION_MESSAGE, null, arrayOf("导入 JAR", "选择界面", "打开目录", "退出"), "导入 JAR")) {
                0 -> {
                    val picker = JFileChooser().apply { dialogTitle = "选择可信来源的插件 JAR" }
                    if (picker.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                        try { install(picker.selectedFile, directory) } catch (failure: Exception) {
                            JOptionPane.showMessageDialog(null, "导入失败：${failure.message}")
                        }
                    }
                }
                1 -> {
                    val buttons = interfaceButtons(declarations, selected)
                    val choices = JPanel().apply {
                        layout = BoxLayout(this, BoxLayout.Y_AXIS)
                        buttons.forEach(::add)
                    }
                    if (JOptionPane.showConfirmDialog(null, choices, "选择界面", JOptionPane.OK_CANCEL_OPTION,
                            JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) continue
                    val ui = buttons.singleOrNull { it.isSelected && it.isEnabled }?.actionCommand ?: continue
                    val protocols = (listOf("legacy") + declarations.flatMap { it.protocolIds }).distinct().toTypedArray()
                    val chosenProtocol = JOptionPane.showInputDialog(null, "联机协议", "选择协议", JOptionPane.QUESTION_MESSAGE,
                        null, protocols, protocol) as? String ?: continue
                    System.setProperty("rw.ui", ui); System.setProperty("rw.protocol", chosenProtocol)
                }
                2 -> { directory.mkdirs(); if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(directory) }
                else -> return false
            }
        }
    }

    /** 仅使用声明展示选项；不支持的平台保留可见原因，鼠标和键盘均不能选择。 */
    fun interfaceButtons(declarations: List<PluginDeclaration>, selected: String): List<JRadioButton> {
        val group = ButtonGroup()
        return declarations.flatMap { declaration -> declaration.uiIds.map { it to declaration } }
            .sortedBy { it.first }.map { (id, declaration) ->
                val available = declaration.supportsPlatform()
                val reason = "当前 ${PluginDeclaration.currentPlatform()} 不可用；此插件仅声明支持 ${declaration.supportedPlatforms.joinToString()}"
                JRadioButton(if (available) id else "$id（$reason）").apply {
                    actionCommand = id
                    isEnabled = available
                    isSelected = available && id == selected
                    if (!available) toolTipText = reason
                    group.add(this)
                }
            }
    }

    fun install(source: File, directory: File) {
        require(source.isFile && source.extension == "jar") { "请选择插件 JAR" }
        check(directory.isDirectory || directory.mkdirs()) { "无法创建插件目录" }
        val temporary = Files.createTempFile(Paths.get(directory.absolutePath), "import-", ".tmp")
        try {
            Files.copy(Paths.get(source.absolutePath), temporary, StandardCopyOption.REPLACE_EXISTING)
            val importedLoader = URLClassLoader(arrayOf(temporary.toUri().toURL()), null)
            val imported = (importedLoader as java.io.Closeable).use { PluginDeclaration.discover(importedLoader).single() }
            val target = File(directory, "${imported.descriptor.id}.jar")
            val files = directory.listFiles().orEmpty().filter { it.extension == "jar" && it != target }
            val validationLoader = URLClassLoader((files.map { it.toURI().toURL() } + temporary.toUri().toURL()).toTypedArray(), null)
            (validationLoader as java.io.Closeable).use {
                val prospective = PluginDeclaration.discover(validationLoader)
                PluginDeclaration.validate(prospective)
                require(prospective.none { "legacy" in it.protocolIds }) { "插件协议与内置 legacy 冲突" }
            }
            Files.move(temporary, Paths.get(target.absolutePath), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temporary) }
    }
}
