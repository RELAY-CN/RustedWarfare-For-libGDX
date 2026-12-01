package kim.der.relaycn.rwforlwjglc.compat

import com.Element
import com.LibRocket
import kim.der.relaycn.rwframework.desktop.DesktopMenuBackend
import kim.der.relaycn.rwforlwjglc.runtime.RuntimeFixes
import kim.der.relaycn.rwforlwjglc.runtime.SettingsMenu

internal object LwjglMenuBackend : DesktopMenuBackend {
    override fun focusedChild(element: Any) = RuntimeFixes.focusedChild(element as Element)
    override fun renderVisibleUi(rocket: Any) = RuntimeFixes.renderVisibleUi(rocket as LibRocket)
    override fun openDocument(rocket: Any, path: String?, metadata: HashMap<*, *>?) =
        SettingsMenu.open(rocket as LibRocket, path, metadata)
    override fun setChecked(element: Any, attribute: String, value: String?) =
        SettingsMenu.setChecked(element as Element, attribute, value)
}
