package kim.der.relaycn.rwgdx.originalrml

import com.badlogic.gdx.Gdx
import kim.der.relaycn.rwgdx.host.CrashReporting
import java.util.Properties

/** 桌面字体和 drawable 位于安装根目录，其余资源保留 assets 层。 */
fun originalInternalPath(path: String, desktop: Boolean): String =
    if (desktop && !path.startsWith("res/") && !path.startsWith("font/")) "assets/$path" else path

/** 原版基础翻译与中文覆盖层来自当前宿主，错误报告选项沿用实际的隐私说明。 */
fun originalTranslations(desktop: Boolean): Properties {
    val strings = Properties()
    fun resource(file: String) = Gdx.files.internal(originalInternalPath("translations/$file", desktop))
    resource("Strings.properties").reader("UTF-8").use(strings::load)
    val localized = resource("Strings_zh_cn.properties")
    if (localized.exists()) {
        localized.reader("UTF-8").use(strings::load)
    }
    strings.setProperty("menus.settings.option.sendReports", CrashReporting.LABEL)
    return strings
}

/** 原版前缀只映射到资源根目录；相对路径允许回到根内，绝不越出根。 */
fun originalResourcePath(source: String): String {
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
