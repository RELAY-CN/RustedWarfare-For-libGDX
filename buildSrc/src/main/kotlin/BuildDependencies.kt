import org.gradle.api.Project

/** 两个桌面后端和 Android 共用同一组发布坐标，避免本地联调与 CI 选择不同版本。 */
object BuildDependencies {
    const val FRAMEWORK_GROUP = "com.github.RELAY-CN.RustedWarfare-Framework-Api"
    const val GDX_VERSION = "1.13.1"

    /** 按显式的 frameworkLocal 参数选择本地发布，否则锁定已发布修订。 */
    fun framework(project: Project, module: String): String {
        val version = if (project.providers.gradleProperty("frameworkLocal").isPresent) "local" else "ef0213253d"
        return "$FRAMEWORK_GROUP:$module:$version"
    }
}
