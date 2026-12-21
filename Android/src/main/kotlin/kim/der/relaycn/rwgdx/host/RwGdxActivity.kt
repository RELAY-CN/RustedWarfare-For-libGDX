package kim.der.relaycn.rwgdx.host

import android.os.Bundle
import com.badlogic.gdx.backends.android.AndroidApplication
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import com.badlogic.gdx.backends.android.AndroidHostLifecycle
import com.corrodinggames.rts.appFramework.updateServerPrompt

/** 官方 Android backend 驱动游戏；平台适配固定，展示层由 UI 工厂选择。 */
class RwGdxActivity : AndroidApplication() {
    /** 优先从启动 Intent 读取插件选择，再查询系统属性，并以沉浸模式启动游戏。 */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val integration = DefaultAndroidGameIntegration()
        val uiId = intent.getStringExtra("rw.ui") ?: System.getProperty("rw.ui", "rmlui")
        val protocolId = intent.getStringExtra("rw.protocol") ?: System.getProperty("rw.protocol")
        initialize(AndroidGameApplication(this, integration::createRenderer, uiId, protocolId,
            integration::createClient), AndroidApplicationConfiguration().apply {
            useAccelerometer = false
            useCompass = false
            useImmersiveMode = true
        })
    }

    internal fun showPluginError(failure: Exception) = runOnUiThread {
        android.util.Log.e("Plugins", "无法准备插件", failure)
        if (!isFinishing && !isDestroyed) {
            startActivity(android.content.Intent(this, PluginPickerActivity::class.java)
                .putExtra("rw.plugin.error", failure.message))
            finish()
        }
    }

    /** 原版直接显示密码框时由对话框接收焦点，保留其提交和取消逻辑。 */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) updateServerPrompt(dismiss = false)
    }

    /** 销毁已暂停的 libGDX 后端，即使清理失败也调用父类的销毁逻辑。 */
    override fun onDestroy() {
        try {
            updateServerPrompt(dismiss = true)
            // 后台 finish 不会再次触发 onPause，不能仅凭 isFinishing 判断已释放。
            AndroidHostLifecycle.destroyPaused(this)
        } finally { super.onDestroy() }
    }
}
