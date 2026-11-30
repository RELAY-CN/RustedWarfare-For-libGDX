package com.badlogic.gdx.backends.lwjgl

import com.badlogic.gdx.graphics.GL20

/** libGDX 的 LWJGL 2 GL20 适配器为包可见；复用 Slick 已创建的窗口及其上下文。 */
internal fun desktopGl(): GL20 = LwjglGL20()
