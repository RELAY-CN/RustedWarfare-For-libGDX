package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3WindowAdapter
import java.io.File

object DesktopLauncher {
    @JvmStatic fun main(args: Array<String>) {
        val startup = DesktopStartupApplication()
        val config = Lwjgl3ApplicationConfiguration().apply {
            setTitle("Rusted Warfare · libGDX")
            setWindowedMode(1280, 800)
            useVsync(true)
            setForegroundFPS(120)
            setWindowSizeLimits(640, 480, -1, -1)
            setWindowListener(object : Lwjgl3WindowAdapter() {
                override fun filesDropped(files: Array<String>) { startup.importFiles(files.map(::File)) }
            })
        }
        Lwjgl3Application(startup, config)
    }
}
