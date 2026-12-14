package kim.der.relaycn.rwgdx.host

import android.content.Context
import kim.der.relaycn.rwframework.plugin.PluginStorage

/** 设置事务只有在写盘成功后才能报告成功；libGDX 的 Android flush 使用异步 apply。 */
class AndroidPluginStorage(context: Context) : PluginStorage {
    private val preferences = context.applicationContext.getSharedPreferences("rw-framework-plugins", Context.MODE_PRIVATE)

    /** 读取指定键的字符串设置，尚未写入时返回 null。 */
    override fun read(key: String): String? = preferences.getString(key, null)

    /**
     * 通过一次同步提交写入所有键值，保留未指定的键。
     *
     * @throws IllegalStateException 偏好设置写盘失败
     */
    override fun write(values: Map<String, String>) {
        val editor = preferences.edit()
        values.forEach { (key, value) -> editor.putString(key, value) }
        check(editor.commit()) { "插件设置写盘失败" }
    }
}
