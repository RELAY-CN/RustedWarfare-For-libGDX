package kim.der.relaycn.rwgdx.plugin

/** 从用户提供的原版安装读取 UI 图片；插件包不重新分发游戏素材。 */
interface UiAssets {
    fun image(name: String): ByteArray
}
