package kim.der.relaycn.rwgdx.plugin

import com.badlogic.gdx.Gdx
import kim.der.relaycn.rwframework.plugin.PluginStorage

class GdxPluginStorage : PluginStorage {
    private val preferences = Gdx.app.getPreferences("rw-framework-plugins")
    override fun read(key: String): String? = if (preferences.contains(key)) preferences.getString(key) else null
    override fun write(values: Map<String, String>) {
        values.forEach { (key, value) -> preferences.putString(key, value) }
        preferences.flush()
    }
}
