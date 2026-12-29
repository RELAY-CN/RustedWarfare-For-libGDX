/** 两个桌面后端和 Android 共用同一组发布坐标，避免本地联调与 CI 选择不同版本。 */
object BuildDependencies {
    /** 本地联调和已发布 Framework 模块共用的 Maven 组标识。 */
    const val FRAMEWORK_GROUP = "com.github.RELAY-CN.RustedWarfare-Framework-Api"
    /** 各后端和共享模块解析 libGDX 依赖时使用的统一版本。 */
    const val GDX_VERSION = "1.13.1"

    /** 所有后端从 JitPack 解析同一提交的 Framework 模块。 */
    fun framework(module: String): String = "$FRAMEWORK_GROUP:$module:39fed5bdd5"
}
