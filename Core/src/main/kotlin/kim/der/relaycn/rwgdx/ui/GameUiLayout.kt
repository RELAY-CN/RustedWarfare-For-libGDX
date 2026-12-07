package kim.der.relaycn.rwgdx.ui

/** 三种导航布局共用页面行为，小屏侧栏自动收为横向分区导航。 */
enum class GameUiLayout(val itemHeight: Float, val gap: Float, val inset: Float) {
    MATERIAL(56f, 12f, 24f),
    HIG(48f, 2f, 20f),
    FLUENT(48f, 6f, 16f);

    fun usesSidebar(width: Float): Boolean = this == FLUENT && width >= 760f || this == HIG && width >= 960f
}
