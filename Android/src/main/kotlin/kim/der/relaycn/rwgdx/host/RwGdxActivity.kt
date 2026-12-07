package kim.der.relaycn.rwgdx.host

import android.os.Bundle
import com.badlogic.gdx.backends.android.AndroidApplication
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import com.badlogic.gdx.backends.android.AndroidHostLifecycle

/** 官方 Android backend 驱动游戏；平台适配固定，展示层由 UI 工厂选择。 */
class RwGdxActivity : AndroidApplication() {
    lateinit var pluginLoader: AndroidPluginLoader
        private set
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val integration = DefaultAndroidGameIntegration()
        val uiId = intent.getStringExtra("rw.ui") ?: System.getProperty("rw.ui", "rmlui")
        val protocolId = intent.getStringExtra("rw.protocol") ?: System.getProperty("rw.protocol")
        try { pluginLoader = AndroidPluginLoader(this, uiId, protocolId) } catch (failure: Exception) {
            android.util.Log.e("Plugins", "无法准备插件", failure)
            startActivity(android.content.Intent(this, PluginPickerActivity::class.java)
                .putExtra("rw.plugin.error", failure.message))
            finish()
            return
        }
        initialize(AndroidGameApplication(this, integration::createRenderer, uiId, protocolId,
            integration::createClient), AndroidApplicationConfiguration().apply {
            useAccelerometer = false
            useCompass = false
            useImmersiveMode = true
        })
    }

    override fun onDestroy() {
        try {
            // 后台 finish 不会再次触发 onPause，不能仅凭 isFinishing 判断已释放。
            AndroidHostLifecycle.destroyPaused(this)
        } finally { super.onDestroy() }
    }
}
