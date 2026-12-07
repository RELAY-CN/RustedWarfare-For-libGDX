package kim.der.relaycn.rwgdx.librocket

import java.io.File

/** 原版纹理修饰符与路径；保留 RCSS 的无染色和透明度语义。 */
internal data class RocketTextureSource(val path: String, val noColor: Boolean, val alpha: Float) {
    fun file(root: File): File {
        val relative = when {
            path.startsWith("drawable:") -> "res/drawable/" + path.removePrefix("drawable:")
            path.startsWith("assets:") -> "assets/" + path.removePrefix("assets:").removePrefix("assets/")
            path.startsWith("base:") -> path.removePrefix("base:")
            File(path).isAbsolute || path.startsWith("assets/gui/") -> path
            else -> "assets/gui/$path"
        }
        val file = (if (File(relative).isAbsolute) File(relative) else File(root, relative)).canonicalFile
        require(file.toPath().startsWith(root.canonicalFile.toPath())) { "Texture path escapes assets: $path" }
        return file
    }

    fun color(rgba: Int): Int {
        // JNI 传入 RRGGBBAA，libGDX 的 packed float 使用 AABBGGRR。
        val opacity = ((if (noColor) 255 else rgba and 255) * alpha).toInt().coerceIn(0, 255)
        return Integer.reverseBytes((if (noColor) -256 else rgba and -256) or opacity)
    }

    companion object {
        fun parse(source: String): RocketTextureSource {
            var path = source.removePrefix("lazy:")
            val noColor = path.startsWith("nocolor:")
            path = path.removePrefix("nocolor:").removePrefix("thumbnail:")
            var alpha = 1f
            if (path.startsWith("alpha(")) {
                val end = path.indexOf("):")
                require(end > 6) { "Invalid Rocket alpha: $source" }
                alpha = path.substring(6, end).toFloat()
                require(alpha.isFinite() && alpha in 0f..1f) { "Invalid Rocket alpha: $source" }
                path = path.substring(end + 2)
            }
            require(!path.startsWith("unit:")) { "Original unit preview rendering is not connected: $source" }
            return RocketTextureSource(path, noColor, alpha)
        }
    }
}
