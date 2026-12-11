package kim.der.relaycn.rwgdx.graphics

import com.badlogic.gdx.Application.ApplicationType
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.files.FileHandle

/** 桌面使用游戏字体，Android 使用系统提供的中日韩字体。 */
object GameFonts {
    /** 按平台候选路径查找可用的中日韩字体文件。 */
    fun resolve(): FileHandle {
        val candidates = mutableListOf(
            Gdx.files.internal("font/DroidSansFallback.ttf"),
            Gdx.files.internal("assets/font/DroidSansFallback.ttf")
        )
        // Android 原版 APK 不带桌面字体；不同系统版本使用 Noto 或 Droid 字体。
        if (Gdx.app.type == ApplicationType.Android) {
            candidates += Gdx.files.absolute("/system/fonts/NotoSansCJK-Regular.ttc")
            candidates += Gdx.files.absolute("/system/fonts/DroidSansFallback.ttf")
        }
        return candidates.firstOrNull { it.exists() && !it.isDirectory }
            ?: error("找不到中文字体：${candidates.joinToString { it.path() }}")
    }
}
