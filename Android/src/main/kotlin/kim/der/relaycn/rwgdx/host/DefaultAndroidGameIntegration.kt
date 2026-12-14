package kim.der.relaycn.rwgdx.host

import com.corrodinggames.rts.gameFramework.k
import kim.der.relaycn.rwframework.ui.UiHost
import kim.der.relaycn.rwgdx.graphics.AndroidGameRenderer

/** 原版引擎适配在这里组装，UI 工厂始终只接触公共业务接口。 */
class DefaultAndroidGameIntegration : AndroidGameIntegration {
    /** 创建由共享 libGDX 绘图核心支持的根渲染器。 */
    override fun createRenderer(): AndroidEngineRenderer = AndroidGameRenderer()
    /** 为当前 Activity 构造客户端，复用进程运行时持有的引擎。 */
    override fun createClient(engine: k, activity: RwGdxActivity, view: AndroidGameView, host: UiHost) =
        AndroidGameClient(engine, activity, view, host)
}
