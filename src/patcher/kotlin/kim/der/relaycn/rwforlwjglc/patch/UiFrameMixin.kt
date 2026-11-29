package kim.der.relaycn.rwforlwjglc.patch

import kim.der.relaycn.asm.api.annotation.AsmInject
import kim.der.relaycn.asm.api.annotation.AsmMixin
import kim.der.relaycn.asm.api.annotation.InjectionPoint
import kim.der.relaycn.rwforlwjglc.runtime.RuntimeFixes

@AsmMixin("com/LibRocket")
class UiFrameMixin {
    @AsmInject(method = "postUpdate()V", target = InjectionPoint.HEAD, inline = true, require = 1, allow = 1)
    fun updateIme() = RuntimeFixes.updateIme(this)
}
