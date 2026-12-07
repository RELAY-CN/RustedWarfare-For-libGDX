package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration

object DesktopLauncher {
    @JvmStatic fun main(args: Array<String>) {
        if (!DesktopPluginPicker.choose()) return
        val config = Lwjgl3ApplicationConfiguration().apply {
            setTitle("Rusted Warfare · libGDX")
            setWindowedMode(1280, 800)
            useVsync(true)
            setForegroundFPS(120)
        }
        Lwjgl3Application(DesktopGameApplication(), config)
    }
}
