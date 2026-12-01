package kim.der.relaycn.rwgdx.ui

import kim.der.relaycn.rwframework.ui.GameUi
import kim.der.relaycn.rwframework.ui.GameUiFactory

/** 默认展示层可通过公共 GameUiFactory 契约整体替换。 */
class DefaultGameUiFactory : GameUiFactory {
    override val id = "libgdx"
    override fun create(): GameUi = DefaultGameUi()
}
