package kim.der.relaycn.rwgdx.originalrml

import kim.der.relaycn.rwgdx.rmlui.RmlNative

/** 桌面字体和 drawable 位于安装根目录，其余资源保留 assets 层。 */
internal fun originalInternalPath(path: String, desktop: Boolean): String =
    if (desktop && !path.startsWith("res/") && !path.startsWith("font/")) "assets/$path" else path

/** 保留原版字体族、四种 Delicious 字形以及中文别名。 */
internal fun loadOriginalFonts(handle: Long) {
    listOf("Roman", "Italic", "Bold", "BoldItalic").forEach { face ->
        RmlNative.loadFontFace(handle, "font/Delicious-$face.otf", "Delicious",
            if (face.endsWith("Italic")) "italic" else "normal", if (face.startsWith("Bold")) 700 else 400)
    }
    RmlNative.loadFontFace(handle, "font/Roboto-Regular.ttf", "Roboto", "normal", 400)
    RmlNative.loadFontFace(handle, "font/Roboto-Bold.ttf", "Roboto", "normal", 700)
    RmlNative.loadFontFace(handle, "font/NotoSansCJKsc-Regular.otf", "notoSans", "normal", 400)
    RmlNative.loadFontFace(handle, "font/DroidSansFallback.ttf", "fallback", "normal", 400, fallback = true)
}

/** 原版前缀只映射到资源根目录；相对路径允许回到根内，绝不越出根。 */
internal fun originalResourcePath(source: String): String {
    // RmlUi 可能已经在修饰符前拼上文档目录，仅普通相对图片继承该目录。
    val raw = source.replace('\\', '/')
    val local = raw.removePrefix("gui/")
    val path = local.removePrefix("lazy:").removePrefix("thumbnail:").removePrefix("nocolor:")
    require(path.isNotBlank() && !path.startsWith('/')) { "Invalid original RML resource: $source" }
    val mapped = when {
        path.startsWith("drawable:") -> "res/drawable/" + path.removePrefix("drawable:")
        path.startsWith("assets:") -> path.removePrefix("assets:")
        path.startsWith("base:") -> path.removePrefix("base:").removePrefix("assets/")
        raw.startsWith("gui/") -> "gui/$path"
        else -> path
    }
    require(mapped.isNotBlank() && !mapped.startsWith('/') && ':' !in mapped && '\u0000' !in mapped) { "Invalid original RML resource: $source" }
    val parts = ArrayDeque<String>()
    mapped.split('/').forEach { part ->
        when (part) {
            "", "." -> Unit
            ".." -> { require(parts.isNotEmpty()) { "Original RML resource escapes root: $source" }; parts.removeLast() }
            else -> parts.addLast(part)
        }
    }
    require(parts.isNotEmpty()) { "Empty original RML resource: $source" }
    val resolved = parts.joinToString("/")
    if (path.startsWith("drawable:")) require(resolved.startsWith("res/drawable/")) { "Drawable escapes directory: $source" }
    return resolved
}
