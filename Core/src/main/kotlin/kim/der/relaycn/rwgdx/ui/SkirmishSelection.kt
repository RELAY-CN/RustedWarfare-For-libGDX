package kim.der.relaycn.rwgdx.ui

import kim.der.relaycn.rwframework.ui.SkirmishOptions

/**
 * 移动菜单和三种主题共用的 AI 选项，提交时传递不可变快照。
 *
 * @param sandboxDefaults 非空时使用宿主的沙盒默认配置并允许选择零个 AI
 */
class SkirmishSelection(sandboxDefaults: SkirmishOptions? = null) {
    private val minimum = if (sandboxDefaults == null) 1 else 0

    /** 当前 AI 总数和队伍配置。 */
    var options = sandboxDefaults ?: SkirmishOptions()
        private set

    /** 当前分队方式的短标题。 */
    val teamLabel: String get() = when {
        !options.teamedUp -> "混战"
        options.alliedAiCount == 0 -> "对抗玩家"
        else -> "${options.alliedAiCount} 个盟友"
    }

    /** 循环选择 AI 数量，缩小人数时同步限制盟友数。 */
    fun nextCount() {
        val count = if (options.aiCount == 7) minimum else options.aiCount + 1
        options = options.copy(aiCount = count, alliedAiCount = minOf(count, options.alliedAiCount))
    }

    /** 遍历当前人数允许的分队方式，最后一项为混战。 */
    fun nextTeam() {
        options = when {
            !options.teamedUp -> SkirmishOptions(options.aiCount)
            options.alliedAiCount == minOf(3, options.aiCount) -> SkirmishOptions(options.aiCount, 0, false)
            else -> options.copy(alliedAiCount = options.alliedAiCount + 1)
        }
    }
}
