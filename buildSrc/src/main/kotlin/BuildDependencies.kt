import org.gradle.api.Project

/** 两个桌面后端和 Android 共用同一组发布坐标，避免本地联调与 CI 选择不同版本。 */
object BuildDependencies {
    /** 本地联调和已发布 Framework 模块共用的 Maven 组标识。 */
    const val FRAMEWORK_GROUP = "com.github.RELAY-CN.RustedWarfare-Framework-Api"
    /** 各后端和共享模块解析 libGDX 依赖时使用的统一版本。 */
    const val GDX_VERSION = "1.13.1"

    /** 按显式的 frameworkLocal 参数选择本地发布，否则锁定已发布修订。 */
    fun framework(project: Project, module: String): String {
        val version = if (project.providers.gradleProperty("frameworkLocal").isPresent) "local" else "6f70cd7ba8"
        return "$FRAMEWORK_GROUP:$module:$version"
    }
}
