package kim.der.relaycn.rwforlwjglc.runtime

import org.newdawn.slick.Graphics

/** 为 Slick 提供纹理到绘图上下文的映射，引用直接保存在生成的纹理上。 */
class OffscreenGraphics {
    /** 读取已登记的上下文，普通纹理和空引用均返回 null。 */
    fun get(texture: Any?): Any? = (texture as? GeneratedTexture)?.graphics

    /**
     * 替换生成纹理的绘图上下文并返回旧值，首次登记返回 null。
     *
     * @throws ClassCastException 参数不是生成纹理和 Slick 绘图上下文
     */
    fun put(texture: Any, graphics: Any): Any? {
        // Slick 的 FBO 和 pbuffer 构造器均先用 createTexture 替换目标纹理，再登记上下文。
        val target = texture as GeneratedTexture
        val previous = target.graphics
        target.graphics = graphics as Graphics
        return previous
    }

    /** 解除纹理对上下文的引用并返回原值，不负责销毁上下文。 */
    fun remove(texture: Any?): Any? {
        val target = texture as? GeneratedTexture ?: return null
        return target.graphics.also { target.graphics = null }
    }
}
