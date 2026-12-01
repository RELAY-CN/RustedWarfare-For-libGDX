package kim.der.relaycn.rwforlwjglc.runtime

import com.Element
import com.ElementDocument
import com.LibRocket
import com.corrodinggames.librocket.scripts.ScriptEngine
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat

object SettingsMenu {
    private const val PLACEHOLDER = "settingsPlaceholder.rml"
    private const val SETTINGS = "settings.rml"
    private const val MAIN = "mainMenu.rml"
    private const val MAIN_HASH = "175e9322ae0c28f0311e4c6f93a72b4d3d4af471a491ba9b216329e6a6319d09"
    private const val PLACEHOLDER_HASH = "d0957b4a2bbbabdb3edd0f2ebe1fa2852de44b51cd33ba001f56b816227e62c3"
    private const val SETTINGS_HASH = "073e29b96b8d0549a0eb2cad73e70a4521d68033b454d57b6299c401bbf07e4f"

    @JvmStatic
    fun setChecked(input: Element, attribute: String, value: String?) {
        // 写 checked 会让 Rocket 重新计算控件样式。滑块的 value 仍由原版写入并触发 onchange。
        if (input.getAttribute(attribute) != value || input.getAttribute("onchange") != null) {
            input.setAttribute(attribute, value)
        }
    }

    @JvmStatic
    fun open(rocket: LibRocket, path: String?, metadata: HashMap<*, *>?): ElementDocument? {
        val menu = rocket.activeDocument
        if (path != PLACEHOLDER || metadata != null || menu?.documentPath != MAIN ||
            !matches(rocket.getDocumentPath(MAIN), 10817, MAIN_HASH) ||
            !matches(rocket.getDocumentPath(PLACEHOLDER), 4059, PLACEHOLDER_HASH) ||
            !matches(rocket.getDocumentPath(SETTINGS), 22724, SETTINGS_HASH)
        ) {
            return rocket.setDocument(path, metadata)
        }
        val button = menu.getElementById("settingsButton")
        if (button == null) {
            return rocket.setDocument(path, metadata)
        }
        // 先把原版的加载提示画在按钮上。解析整页 RML 和生成中文字形都会占用渲染线程。
        button.setInnerRML("<p>...</p>")
        ScriptEngine.getInstance().addRunnableToQueue {
            if (rocket.activeDocument === menu) {
                rocket.setDocument(SETTINGS)
            }
        }.framesDelay = 1
        return null
    }

    private fun matches(name: String, size: Long, hash: String): Boolean {
        val file = Path.of(name)
        return try {
            Files.size(file) == size && Files.newInputStream(file).use {
                val bytes = it.readNBytes(size.toInt() + 1)
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)) == hash
            }
        } catch (_: IOException) {
            // 路径也可能由游戏自己的资源加载器解析。
            false
        }
    }
}
