package kim.der.relaycn.rwgdx.host

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3WindowAdapter
import java.io.File

/** 配置桌面窗口并启动 LWJGL3 应用。 */
object DesktopLauncher {
    /** 创建启动界面，启用垂直同步并将窗口拖入的文件交给启动界面导入。 */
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
