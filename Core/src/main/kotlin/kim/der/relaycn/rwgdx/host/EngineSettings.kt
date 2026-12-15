package kim.der.relaycn.rwgdx.host

import kim.der.relaycn.rwframework.ui.GameSetting
import kim.der.relaycn.rwframework.ui.SettingKind

/** 两端只公布能由原版 1.15 读取和保存的字段。宿主授权选项由 [CrashReporting] 单独管理。 */
object EngineSettings {
    private val switches = mapOf(
        "enableSounds" to "启用声音", "showFps" to "显示帧率", "mouseSupport" to "鼠标支持",
        "keyboardSupport" to "键盘支持", "showUnitWaypoints" to "显示单位目标路径点",
        "showHp" to "始终显示单位生命值", "showUnitIcons" to "缩小后显示单位图标",
        "renderDoubleScale" to "半分辨率渲染", "renderClouds" to "渲染云彩效果",
        "shaderEffects" to "着色器效果", "teamShaders" to "队伍颜色着色器",
        "quickRally" to "快速设置集合点", "doubleClickToAttackMove" to "双击发送进军指令",
        "showZoomButton" to "显示缩放按钮", "showSelectedUnitsList" to "显示选中的单位列表",
        "useMinimapAllyColors" to "小地图显示友军颜色", "showWarLogOnScreen" to "显示战斗日志",
        "smartSelection_v2" to "智能选择", "autosaving" to "自动保存",
        "saveMultiplayerReplays" to "保存多人回放", "replaysShowRecordedChat" to "回放显示聊天",
        "showChatAndPingShortcuts" to "显示聊天和标记快捷键", "showMapPingsOnBattlefield" to "战场显示标记",
        "showMapPingsOnMinimap" to "小地图显示标记", "showPlayerChatInGame" to "显示玩家聊天",
        "renderVsync" to "垂直同步"
    )

    /** 两端共用的设置键，桌面额外提供窗口垂直同步。 */
    val common = listOf("masterVolume", "musicVolume", "gameVolume", "scrollSpeed", "aiDifficulty") +
        (switches.keys - "renderVsync")

    /** 由字段声明确定控件类别，避免用当前值猜测类型。 */
    fun setting(id: String, value: String) = GameSetting(id, switches[id] ?: id, value,
        if (id in switches) SettingKind.BOOLEAN else SettingKind.NUMBER)

    /** 在开始写入任何字段前检查平台允许的键和取值范围。 */
    fun validate(ids: List<String>, values: Map<String, String>) {
        values.forEach { (key, value) ->
            require(key in ids) { "不支持的设置: $key" }
            require(when (key) {
                in switches -> value == "true" || value == "false"
                "aiDifficulty" -> value.toIntOrNull()?.let { it in -2..3 } == true
                "scrollSpeed" -> value.toFloatOrNull()?.let { it.isFinite() && it > 0f } == true
                else -> value.toFloatOrNull()?.let { it in 0f..1f } == true
            }) { "无效设置值: $key" }
        }
    }
}
