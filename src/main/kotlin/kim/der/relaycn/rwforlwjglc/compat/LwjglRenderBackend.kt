package kim.der.relaycn.rwforlwjglc.compat

import kim.der.relaycn.rwframework.desktop.DesktopBackend
import kim.der.relaycn.rwframework.desktop.AfterSwapFrameLimiter
import kim.der.relaycn.rwframework.desktop.DesktopMenuBackend
import kim.der.relaycn.rwforlwjglc.runtime.RuntimeFixes
import kim.der.relaycn.rwforlwjglc.runtime.TextureResources
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL13
import org.lwjgl.opengl.GL14
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL30

/** 使用当前窗口的兼容上下文，与 Slick 固定管线共享 GL 状态。 */
class LwjglRenderBackend : DesktopBackend, AfterSwapFrameLimiter, DesktopMenuBackend by LwjglMenuBackend {
    override fun limitAfterSwap(fps: Int) = Display.limitAfterSwap(fps)
    override fun initialize() = RuntimeFixes.initialize()
    override fun closeAudioStreams(stream: Any) = RuntimeFixes.closeAudioStreams(stream)
    override fun prepareChatFont(rocket: Any) = RuntimeFixes.prepareChatFont(rocket)
    override fun updateIme(rocket: Any) = RuntimeFixes.updateIme(rocket)
    override fun trackTexture(texture: Any) = TextureResources.track(texture)
    override fun releaseTexture(texture: Any, cacheName: String?) = TextureResources.release(texture, cacheName)

    override fun glBindTexture(target: Int, texture: Int) = GL11.glBindTexture(target, texture)
    override fun glBlendFunc(sfactor: Int, dfactor: Int) = GL11.glBlendFunc(sfactor, dfactor)
    override fun glClear(mask: Int) = GL11.glClear(mask)
    override fun glClearColor(red: Float, green: Float, blue: Float, alpha: Float) = GL11.glClearColor(red, green, blue, alpha)
    override fun glColorMask(red: Boolean, green: Boolean, blue: Boolean, alpha: Boolean) = GL11.glColorMask(red, green, blue, alpha)
    override fun glDepthMask(enabled: Boolean) = GL11.glDepthMask(enabled)
    override fun glDepthFunc(func: Int) = GL11.glDepthFunc(func)
    override fun glDisable(cap: Int) = GL11.glDisable(cap)
    override fun glDrawArrays(mode: Int, first: Int, count: Int) = GL11.glDrawArrays(mode, first, count)
    override fun glEnable(cap: Int) = GL11.glEnable(cap)
    override fun glFinish() = GL11.glFinish()
    override fun glFlush() = GL11.glFlush()
    override fun glGetError(): Int = GL11.glGetError()
    override fun glHint(target: Int, mode: Int) = GL11.glHint(target, mode)
    override fun glLineWidth(width: Float) = GL11.glLineWidth(width)
    override fun glPixelStorei(pname: Int, param: Int) = GL11.glPixelStorei(pname, param)
    override fun glScissor(x: Int, y: Int, width: Int, height: Int) = GL11.glScissor(x, y, width, height)
    override fun glTexParameterf(target: Int, pname: Int, param: Float) = GL11.glTexParameterf(target, pname, param)
    override fun glTexParameteri(target: Int, pname: Int, param: Int) = GL11.glTexParameteri(target, pname, param)
    override fun glViewport(x: Int, y: Int, width: Int, height: Int) = GL11.glViewport(x, y, width, height)
    override fun glActiveTexture(texture: Int) = GL13.glActiveTexture(texture)
    override fun glBlendColor(red: Float, green: Float, blue: Float, alpha: Float) = GL14.glBlendColor(red, green, blue, alpha)
    override fun glBlendFuncSeparate(srcRGB: Int, dstRGB: Int, srcAlpha: Int, dstAlpha: Int) = GL14.glBlendFuncSeparate(srcRGB, dstRGB, srcAlpha, dstAlpha)
    override fun glBindBuffer(target: Int, buffer: Int) = GL15.glBindBuffer(target, buffer)
    override fun glAttachShader(program: Int, shader: Int) = GL20.glAttachShader(program, shader)
    override fun glCompileShader(shader: Int) = GL20.glCompileShader(shader)
    override fun glCreateProgram(): Int = GL20.glCreateProgram()
    override fun glCreateShader(type: Int): Int = GL20.glCreateShader(type)
    override fun glDeleteProgram(program: Int) = GL20.glDeleteProgram(program)
    override fun glDeleteShader(shader: Int) = GL20.glDeleteShader(shader)
    override fun glDisableVertexAttribArray(index: Int) = GL20.glDisableVertexAttribArray(index)
    override fun glEnableVertexAttribArray(index: Int) = GL20.glEnableVertexAttribArray(index)
    override fun glLinkProgram(program: Int) = GL20.glLinkProgram(program)
    override fun glUniform1f(location: Int, x: Float) = GL20.glUniform1f(location, x)
    override fun glUniform1i(location: Int, x: Int) = GL20.glUniform1i(location, x)
    override fun glUniform2f(location: Int, x: Float, y: Float) = GL20.glUniform2f(location, x, y)
    override fun glUniform4f(location: Int, x: Float, y: Float, z: Float, w: Float) = GL20.glUniform4f(location, x, y, z, w)
    override fun glUseProgram(program: Int) = GL20.glUseProgram(program)
    override fun glBindFramebuffer(target: Int, framebuffer: Int) = GL30.glBindFramebuffer(target, framebuffer)
    override fun glCheckFramebufferStatus(target: Int): Int = GL30.glCheckFramebufferStatus(target)
    override fun glFramebufferTexture2D(target: Int, attachment: Int, textarget: Int, texture: Int, level: Int) = GL30.glFramebufferTexture2D(target, attachment, textarget, texture, level)
}
