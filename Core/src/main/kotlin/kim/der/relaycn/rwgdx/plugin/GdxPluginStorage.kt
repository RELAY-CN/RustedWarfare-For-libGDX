package kim.der.relaycn.rwgdx.plugin

import com.badlogic.gdx.Gdx
import kim.der.relaycn.rwframework.plugin.PluginStorage

/** 使用 libGDX Preferences 持久化插件配置。 */
class GdxPluginStorage : PluginStorage {
    private val preferences = Gdx.app.getPreferences("rw-framework-plugins")
    /** 读取配置键；键不存在时返回 `null`。 */
    override fun read(key: String): String? = if (preferences.contains(key)) preferences.getString(key) else null
    /** 批量写入配置并同步刷新到持久化存储。 */
    override fun write(values: Map<String, String>) {
        values.forEach { (key, value) -> preferences.putString(key, value) }
        preferences.flush()
    }
}
