package kim.der.relaycn.rwgdx

import com.badlogic.gdx.backends.android.AndroidGL20

/** 原版 GameViewOpenGL 负责 EGL 表面和生命周期，调用时上下文已绑定。 */
class AndroidRenderer : GdxRenderBackend(AndroidGL20()) {
    init {
        println("[libGDX] Android GL20 renderer active")
    }
}
