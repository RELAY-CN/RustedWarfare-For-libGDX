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
    /** 将本帧限速推迟到主窗口交换缓冲区之后。 */
    override fun limitAfterSwap(fps: Int) = Display.limitAfterSwap(fps)
    /** 在首次 GL 调用前检查运行平台并配置指定的 OpenGL 库。 */
    override fun initialize() = RuntimeFixes.initialize()
    /** 关闭音频管道和解码源，使阻塞的读取线程能结束。 */
    override fun closeAudioStreams(stream: Any) = RuntimeFixes.closeAudioStreams(stream)
    /** 在房间聊天框首次布局前启用 Unicode 字体样式。 */
    override fun prepareChatFont(rocket: Any) = RuntimeFixes.prepareChatFont(rocket)
    /** 在 Windows 上按当前输入焦点更新输入法状态和候选窗位置。 */
    override fun updateIme(rocket: Any) = RuntimeFixes.updateIme(rocket)
    /** 登记 Slick 纹理的当前 GL 名称，供渲染线程回收。 */
    override fun trackTexture(texture: Any) = TextureResources.track(texture)
    /** 将已登记的纹理排入回收队列并清除指定的 Slick 缓存项。 */
    override fun releaseTexture(texture: Any, cacheName: String?) = TextureResources.release(texture, cacheName)

    /** 在当前活动纹理单元绑定指定目标的纹理，零表示恢复默认绑定。 */
    override fun glBindTexture(target: Int, texture: Int) = GL11.glBindTexture(target, texture)
    /** 同时为颜色和透明度设置源、目标混合因子。 */
    override fun glBlendFunc(sfactor: Int, dfactor: Int) = GL11.glBlendFunc(sfactor, dfactor)
    /** 按位掩码清除指定缓冲区，遵循当前裁剪和写入掩码。 */
    override fun glClear(mask: Int) = GL11.glClear(mask)
    /** 设置后续清除颜色缓冲区使用的 RGBA 值。 */
    override fun glClearColor(red: Float, green: Float, blue: Float, alpha: Float) = GL11.glClearColor(red, green, blue, alpha)
    /** 逐通道控制颜色缓冲区是否允许写入。 */
    override fun glColorMask(red: Boolean, green: Boolean, blue: Boolean, alpha: Boolean) = GL11.glColorMask(red, green, blue, alpha)
    /** 设置深度缓冲区是否允许写入，保留当前深度测试开关。 */
    override fun glDepthMask(enabled: Boolean) = GL11.glDepthMask(enabled)
    /** 选择深度测试时新片元与已存深度值的比较函数。 */
    override fun glDepthFunc(func: Int) = GL11.glDepthFunc(func)
    /** 关闭指定的 GL 状态，后续 Slick 绘制也沿用此设置。 */
    override fun glDisable(cap: Int) = GL11.glDisable(cap)
    /** 从首个顶点索引开始，按指定图元模式绘制给定数量的顶点。 */
    override fun glDrawArrays(mode: Int, first: Int, count: Int) = GL11.glDrawArrays(mode, first, count)
    /** 开启指定的 GL 状态，后续 Slick 绘制也沿用此设置。 */
    override fun glEnable(cap: Int) = GL11.glEnable(cap)
    /** 阻塞到此前提交的 GL 命令全部执行完毕。 */
    override fun glFinish() = GL11.glFinish()
    /** 提交缓冲的 GL 命令，不要求 GPU 在返回前执行完毕。 */
    override fun glFlush() = GL11.glFlush()
    /** 读取并清除一个 GL 错误标志，无错误时返回 GL_NO_ERROR。 */
    override fun glGetError(): Int = GL11.glGetError()
    /** 为指定操作提供实现偏好，驱动可自行决定是否采用。 */
    override fun glHint(target: Int, mode: Int) = GL11.glHint(target, mode)
    /** 设置后续线图元的栅格化宽度，单位为像素。 */
    override fun glLineWidth(width: Float) = GL11.glLineWidth(width)
    /** 设置像素上传或读回时使用的内存布局参数。 */
    override fun glPixelStorei(pname: Int, param: Int) = GL11.glPixelStorei(pname, param)
    /** 按窗口左下角坐标设置裁剪矩形，启用裁剪测试后生效。 */
    override fun glScissor(x: Int, y: Int, width: Int, height: Int) = GL11.glScissor(x, y, width, height)
    /** 为当前绑定的目标纹理设置浮点参数。 */
    override fun glTexParameterf(target: Int, pname: Int, param: Float) = GL11.glTexParameterf(target, pname, param)
    /** 为当前绑定的目标纹理设置整数或枚举参数。 */
    override fun glTexParameteri(target: Int, pname: Int, param: Int) = GL11.glTexParameteri(target, pname, param)
    /** 以左下角和像素尺寸设置从标准化设备坐标映射到窗口的视口。 */
    override fun glViewport(x: Int, y: Int, width: Int, height: Int) = GL11.glViewport(x, y, width, height)
    /** 用 GL_TEXTURE0 等枚举选择后续纹理操作的活动单元。 */
    override fun glActiveTexture(texture: Int) = GL13.glActiveTexture(texture)
    /** 设置常量颜色和常量透明度混合因子使用的 RGBA 值。 */
    override fun glBlendColor(red: Float, green: Float, blue: Float, alpha: Float) = GL14.glBlendColor(red, green, blue, alpha)
    /** 为 RGB 和透明度分别选择源、目标混合因子。 */
    override fun glBlendFuncSeparate(srcRGB: Int, dstRGB: Int, srcAlpha: Int, dstAlpha: Int) = GL14.glBlendFuncSeparate(srcRGB, dstRGB, srcAlpha, dstAlpha)
    /** 将缓冲对象绑定到指定目标，传零解除绑定。 */
    override fun glBindBuffer(target: Int, buffer: Int) = GL15.glBindBuffer(target, buffer)
    /** 将着色器附加到程序对象，供下一次链接使用。 */
    override fun glAttachShader(program: Int, shader: Int) = GL20.glAttachShader(program, shader)
    /** 编译已提交的着色器源码，编译结果需另查状态。 */
    override fun glCompileShader(shader: Int) = GL20.glCompileShader(shader)
    /** 创建尚未链接的程序对象，返回 GL 分配的名称。 */
    override fun glCreateProgram(): Int = GL20.glCreateProgram()
    /** 按着色阶段创建着色器对象并返回名称。 */
    override fun glCreateShader(type: Int): Int = GL20.glCreateShader(type)
    /** 请求删除程序对象，仍在使用时由 GL 延迟回收。 */
    override fun glDeleteProgram(program: Int) = GL20.glDeleteProgram(program)
    /** 请求删除着色器，仍附加到程序时由 GL 延迟回收。 */
    override fun glDeleteShader(shader: Int) = GL20.glDeleteShader(shader)
    /** 禁用指定索引的顶点属性数组，改用当前属性值。 */
    override fun glDisableVertexAttribArray(index: Int) = GL20.glDisableVertexAttribArray(index)
    /** 启用指定索引的顶点属性数组，供后续绘制读取。 */
    override fun glEnableVertexAttribArray(index: Int) = GL20.glEnableVertexAttribArray(index)
    /** 链接程序已附加的着色器，链接结果需另查状态。 */
    override fun glLinkProgram(program: Int) = GL20.glLinkProgram(program)
    /** 按位置更新当前程序的浮点标量 uniform。 */
    override fun glUniform1f(location: Int, x: Float) = GL20.glUniform1f(location, x)
    /** 按位置更新当前程序的整数 uniform 或采样器使用的纹理单元编号。 */
    override fun glUniform1i(location: Int, x: Int) = GL20.glUniform1i(location, x)
    /** 按位置更新当前程序的二分量浮点 uniform。 */
    override fun glUniform2f(location: Int, x: Float, y: Float) = GL20.glUniform2f(location, x, y)
    /** 按位置更新当前程序的四分量浮点 uniform。 */
    override fun glUniform4f(location: Int, x: Float, y: Float, z: Float, w: Float) = GL20.glUniform4f(location, x, y, z, w)
    /** 激活已链接的着色器程序，传零在兼容上下文中恢复固定管线。 */
    override fun glUseProgram(program: Int) = GL20.glUseProgram(program)
    /** 将帧缓冲绑定到读或写目标，零表示默认帧缓冲。 */
    override fun glBindFramebuffer(target: Int, framebuffer: Int) = GL30.glBindFramebuffer(target, framebuffer)
    /** 返回指定目标当前绑定的帧缓冲完整性状态码。 */
    override fun glCheckFramebufferStatus(target: Int): Int = GL30.glCheckFramebufferStatus(target)
    /** 把二维纹理图像的指定层级连接到帧缓冲附件，传零纹理解除连接。 */
    override fun glFramebufferTexture2D(target: Int, attachment: Int, textarget: Int, texture: Int, level: Int) = GL30.glFramebufferTexture2D(target, attachment, textarget, texture, level)
}
