package kim.der.relaycn.rwgdx.rmlui

import kim.der.relaycn.rwframework.ui.GameUi
import kim.der.relaycn.rwframework.ui.GameUiFactory

class RmlGameUiFactory : GameUiFactory {
    override val id = "rmlui"
    override fun create(): GameUi = RmlGameUi()
}
