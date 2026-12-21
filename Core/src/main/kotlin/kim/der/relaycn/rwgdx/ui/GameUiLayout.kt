package kim.der.relaycn.rwgdx.ui

/**
 * 三种导航布局共用页面行为，小屏侧栏自动收为横向分区导航。
 *
 * @property itemHeight 内容按钮的最小逻辑高度
 * @property gap 内容表各行底部预留的间距
 * @property inset 根表四周的内边距
 */
enum class GameUiLayout(val itemHeight: Float, val gap: Float, val inset: Float) {
    /** 主菜单采用顶部横向导航。 */
    MATERIAL(56f, 12f, 24f),
    /** 主菜单在窄屏底部放置导航，宽屏改用侧栏。 */
    HIG(48f, 2f, 20f),
    /** 主菜单在宽屏使用侧栏，窄屏改为顶部横向导航。 */
    FLUENT(48f, 6f, 16f);

    /** 按舞台逻辑宽度判断是否使用侧栏。Fluent 从 760 起启用，HIG 从 960 起启用。 */
    fun usesSidebar(width: Float): Boolean = this == FLUENT && width >= 760f || this == HIG && width >= 960f

    internal val sidebarWidth get() = if (this == FLUENT) 200f else 220f
    internal val sidebarGap get() = 20f

    /** 给横排的两个入口各留出约 270 个逻辑单位，其余空间留给间距和滚动条。 */
    fun pairsActions(width: Float): Boolean {
        val rail = if (usesSidebar(width)) sidebarWidth + sidebarGap else 0f
        return width - inset * 2 - rail >= 560f
    }
}
