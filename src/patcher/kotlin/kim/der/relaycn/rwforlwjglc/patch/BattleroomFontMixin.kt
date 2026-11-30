package kim.der.relaycn.rwforlwjglc.patch

import kim.der.relaycn.asm.api.annotation.AsmInject
import kim.der.relaycn.asm.api.annotation.AsmMixin
import kim.der.relaycn.asm.api.annotation.InjectionPoint
import kim.der.relaycn.rwforlwjglc.runtime.RuntimeFixes

@AsmMixin("com/corrodinggames/librocket/b")
class BattleroomFontMixin {
    @AsmInject(
        method = "newDocumentLoaded(Lcom/ElementDocument;)V",
        target = InjectionPoint.TAIL,
        inline = true,
        require = 1,
        allow = 1,
    )
    fun prepareChatFont() = RuntimeFixes.prepareChatFont(this)
}
