package kim.der.relaycn.rwgdx.host

import android.os.Bundle
import com.badlogic.gdx.backends.android.AndroidApplication
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import kim.der.relaycn.rwframework.ui.GameUiFactory
import kim.der.relaycn.rwgdx.ui.DefaultGameUiFactory
import java.util.ServiceLoader

/** 官方 Android backend 驱动游戏；平台适配固定，展示层由 UI 工厂选择。 */
class RwGdxActivity : AndroidApplication() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val integration = DefaultAndroidGameIntegration()
        val uiId = System.getProperty("rw.ui", "libgdx")
        initialize(AndroidGameApplication(this, integration::createRenderer, {
            if (uiId == "libgdx") DefaultGameUiFactory().create()
            else ServiceLoader.load(GameUiFactory::class.java).firstOrNull { it.id == uiId }?.create()
                ?: error("GameUiFactory is not installed: $uiId")
        }, integration::createClient), AndroidApplicationConfiguration().apply {
            useAccelerometer = false
            useCompass = false
            useImmersiveMode = true
        })
    }
}
