package kim.der.relaycn.rwgdx.host

import com.corrodinggames.rts.zx.gameFramework.k
import kim.der.relaycn.rwframework.ui.UiHost
import kim.der.relaycn.rwgdx.graphics.AndroidGameRenderer

/** 原版引擎适配在这里组装，UI 工厂始终只接触公共业务接口。 */
class DefaultAndroidGameIntegration : AndroidGameIntegration {
    override fun createRenderer(): AndroidEngineRenderer = AndroidGameRenderer()
    override fun createClient(engine: k, activity: RwGdxActivity, view: AndroidGameView, host: UiHost) =
        AndroidGameClient(engine, activity, view, host)
}
