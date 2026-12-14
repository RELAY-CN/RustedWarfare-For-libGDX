package kim.der.relaycn.rwgdx.host

import com.corrodinggames.rts.gameFramework.k
import kim.der.relaycn.rwframework.ui.UiHost

/** 为 Android 宿主提供引擎渲染器和连接界面的游戏客户端。 */
interface AndroidGameIntegration {
    /** 创建供进程运行时持有的渲染器。 */
    fun createRenderer(): AndroidEngineRenderer
    /** 将当前 Activity、游戏视图和界面宿主连接到已有引擎。 */
    fun createClient(engine: k, activity: RwGdxActivity, view: AndroidGameView, host: UiHost): AndroidGameClient
}
