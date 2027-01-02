package kim.der.relaycn.rwgdx.originalrml

import kim.der.relaycn.rwgdx.rmlui.RmlNative

/** 保留原版字体族、四种 Delicious 字形以及中文别名。 */
internal fun loadOriginalFonts(handle: Long) {
    listOf("Roman", "Italic", "Bold", "BoldItalic").forEach { face ->
        RmlNative.loadFontFace(handle, "font/Delicious-$face.otf", "Delicious",
            if (face.endsWith("Italic")) "italic" else "normal", if (face.startsWith("Bold")) 700 else 400)
    }
    RmlNative.loadFontFace(handle, "font/Roboto-Regular.ttf", "Roboto", "normal", 400)
    RmlNative.loadFontFace(handle, "font/Roboto-Bold.ttf", "Roboto", "normal", 700)
    RmlNative.loadFontFace(handle, "font/NotoSansCJKsc-Regular.otf", "notoSans", "normal", 400)
    RmlNative.loadFontFace(handle, "font/DroidSansFallback.ttf", "fallback", "normal", 400, fallback = true)
}
