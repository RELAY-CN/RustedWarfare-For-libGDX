package kim.der.relaycn.rwgdx.host

import com.corrodinggames.rts.zx.gameFramework.k
import kim.der.relaycn.rwframework.ui.UiHost

interface AndroidGameIntegration {
    fun createRenderer(): AndroidEngineRenderer
    fun createClient(engine: k, activity: RwGdxActivity, view: AndroidGameView, host: UiHost): AndroidGameClient
}
