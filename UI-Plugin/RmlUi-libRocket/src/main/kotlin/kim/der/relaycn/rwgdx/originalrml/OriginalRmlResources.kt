package kim.der.relaycn.rwgdx.originalrml

/** 桌面安装目录保留 assets 层，Android 的 internal 文件系统已以该层为根。 */
internal fun originalInternalPath(path: String, desktop: Boolean): String =
    if (desktop && !path.startsWith("res/")) "assets/$path" else path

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
