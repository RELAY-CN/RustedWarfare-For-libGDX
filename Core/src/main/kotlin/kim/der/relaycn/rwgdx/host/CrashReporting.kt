package kim.der.relaycn.rwgdx.host

import kim.der.relaycn.rwframework.plugin.PluginStorage
import kim.der.relaycn.rwframework.plugin.SettingsTransaction
import kim.der.relaycn.rwframework.ui.GameSetting
import kim.der.relaycn.rwframework.ui.SettingKind

/** 仅保存用户在本宿主作出的选择。原游戏的默认同意值不代表用户同意向其他地址发送。 */
class CrashReporting(private val storage: PluginStorage) {
    private var enabled = storage.read(PREFERENCE) == "true"
    /** 按本地保存的用户选择生成布尔设置项，未明确同意时默认为关闭。 */
    val setting get() = GameSetting(ID, LABEL, enabled.toString(), SettingKind.BOOLEAN)

    /** 宿主选项不交给原游戏的动态设置接口，跟随该次保存一起回滚。 */
    fun prepare(values: Map<String, String>, engine: (Map<String, String>) -> SettingsTransaction): SettingsTransaction {
        val requested = values[ID]?.toBooleanStrict() ?: return engine(values)
        val previous = enabled
        val original = engine(values - ID)
        if (requested == previous) return original
        return object : SettingsTransaction {
            private var attempted = false
            override fun commit() {
                original.commit()
                attempted = true
                save(requested)
            }
            override fun rollback() {
                try { if (attempted) save(previous) } finally { original.rollback() }
            }
            override fun close() = original.close()
        }
    }

    private fun save(value: Boolean) {
        storage.write(mapOf(PREFERENCE to value.toString()))
        enabled = value
    }

    /** 宿主设置和原版菜单共用的崩溃上报选项定义。 */
    companion object {
        /** 菜单提交设置时使用的标识，本地同意记录使用独立的存储键。 */
        const val ID = "sendReports"
        /** 向用户说明当前没有配置上报地址，开启选项也不会上传。 */
        const val LABEL = "允许崩溃上报（未配置地址，不会上传）"
        private const val PREFERENCE = "host.crashReporting.optIn"
    }
}
