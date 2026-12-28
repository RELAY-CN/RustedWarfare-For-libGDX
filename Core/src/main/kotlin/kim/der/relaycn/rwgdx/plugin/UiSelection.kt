package kim.der.relaycn.rwgdx.plugin

import kim.der.relaycn.rwframework.plugin.*
import kim.der.relaycn.rwframework.ui.GameSetting
import kim.der.relaycn.rwframework.ui.SettingKind

/**
 * 宿主提供的下次启动选项。当前 UI 与原生库一直由本次会话持有。
 *
 * @param catalog 已安装并启用的完整声明目录，仅按声明判断可用性
 * @param active 本次实际启动的 UI，允许由启动参数临时指定
 * @param saved 启动前保存的 UI，缺失时为 null
 * @param persist 同步保存选择，传入 null 恢复缺失的键，写盘失败须抛出异常
 */
class UiSelection(
    internal val catalog: List<PluginDeclaration>,
    internal val active: String,
    private var saved: String?,
    private val persist: (String?) -> Unit
) : GamePlugin, PluginSettings {
    override val descriptor = PluginDescriptor("rwgdx.host", "1")
    private val key = "${descriptor.id}.ui"
    private val choices = available(catalog).flatMap { it.uiIds }.sorted()
    private val selected get() = saved?.takeIf { it in choices } ?: active

    override fun load(context: PluginContext) = context.registerSettings(this)

    override fun snapshot() = listOf(GameSetting(key, "UI 框架（下次启动生效）", selected, SettingKind.CHOICE, choices))

    override fun prepare(values: Map<String, String>): SettingsTransaction {
        val next = values.getValue(key)
        require(next in choices) { "界面插件不可用：$next" }
        val previous = saved
        // 原版表单提交所有字段，避免把临时启动参数写成用户偏好。
        val changed = next != selected
        return object : SettingsTransaction {
            override fun commit() {
                if (changed) {
                    persist(next)
                    saved = next
                }
            }

            override fun rollback() {
                if (changed) {
                    saved = previous
                    persist(previous)
                }
            }
        }
    }

    companion object {
        /** 目录冲突直接拒绝。单个入口缺依赖、依赖成环或不支持本平台时仅排除该入口。 */
        fun available(catalog: List<PluginDeclaration>): List<PluginDeclaration> {
            PluginDeclaration.validate(catalog)
            return catalog.filter { declaration ->
                try {
                    PluginDeclaration.dependencyOrder(catalog, setOf(declaration.descriptor.id))
                    true
                } catch (_: IllegalArgumentException) {
                    false
                } catch (_: IllegalStateException) {
                    false
                }
            }
        }
    }
}
