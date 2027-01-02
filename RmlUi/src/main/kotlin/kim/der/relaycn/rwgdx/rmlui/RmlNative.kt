package kim.der.relaycn.rwgdx.rmlui

import java.io.File
import java.nio.file.Files
import kim.der.relaycn.rwframework.plugin.PluginDeclaration

/** JNI 只传值与资源句柄；原生端不持有引擎对象，所有调用限定在同一渲染线程。 */
object RmlNative {
    init {
        val path = System.getProperty("rw.rmlui.library")
        when {
            path != null -> System.load(path)
            // Android 由已选插件加载自己的 JNI 库，同一套方法分别绑定到两个独立 APK。
            !System.getProperty("java.vm.name").equals("Dalvik", ignoreCase = true) -> {
                val platform = when (val current = PluginDeclaration.currentPlatform()) {
                    "windows-x86" -> "win-x86"
                    "windows-x86_64" -> "win-x64"
                    "linux-x86_64" -> "linux-x64"
                    "linux-arm" -> "linux-arm"
                    "linux-arm64" -> "linux-arm64"
                    "macos-x86_64" -> "macos-x64"
                    "macos-arm64" -> "macos-arm64"
                    else -> error("Unsupported RmlUi desktop platform: $current")
                }
                val name = when {
                    platform.startsWith("win-") -> "rw_rmlui.dll"
                    platform.startsWith("macos-") -> "librw_rmlui.dylib"
                    else -> "librw_rmlui.so"
                }
                val resource = "/META-INF/natives/$platform/$name"
                // 只加载插件随包携带的 native，临时目录隔离不同插件版本。
                val location = requireNotNull(RmlNative::class.java.getResource(resource)) {
                    "Missing bundled RmlUi native: $resource; install the $platform desktop plugin JAR"
                }
                location.openConnection().apply { useCaches = false }.getInputStream().use {
                    val directory = Files.createTempDirectory("rw-rmlui-").toFile().apply { deleteOnExit() }
                    val library = File(directory, name).apply { deleteOnExit() }
                    library.outputStream().use { output -> it.copyTo(output) }
                    System.load(library.absolutePath)
                }
            }
        }
    }
    /**
     * 在当前渲染线程创建唯一的原生会话，直到 [destroy] 前持有回调引用。
     *
     * @param font 非空字体文件内容
     * @param density 有限且为正的设备像素比
     * @return 后续调用使用的正数会话句柄
     * @throws IllegalStateException 会话已存在、尺寸或密度无效，或原生初始化失败
     */
    @JvmStatic external fun create(callbacks: RmlCallbacks, font: ByteArray, width: Int, height: Int, density: Float): Long
    /**
     * 通过文件回调加载指定字体族，RmlUi 持有字体数据直到会话销毁。
     *
     * @param handle 当前渲染线程的有效会话句柄
     * @param path 传给 [RmlCallbacks.readFile] 的资源路径
     * @param family RCSS 使用的非空字体族名称
     * @param style `normal` 或 `italic`
     * @param weight 1 至 1000 的字重
     * @param fallback 是否用于补充其他字体缺失的字符
     * @throws IllegalStateException 参数无效或字体无法加载
     */
    @JvmStatic external fun loadFontFace(
        handle: Long,
        path: String,
        family: String,
        style: String,
        weight: Int,
        fallback: Boolean = false
    )
    /** 清理指针和按键状态，按资源路径加载并准备新文档，成功后关闭旧文档并显示新文档。 */
    @JvmStatic external fun loadDocumentPath(handle: Long, path: String)
    /** 读取当前文档元素属性，表单的 value 取控件当前值。元素或属性不存在时返回 null。 */
    @JvmStatic external fun getAttribute(handle: Long, id: String, name: String): String?
    /**
     * 写入元素属性。表单 value 同步到控件，checked 的字符串值 false 会移除该属性。
     *
     * @throws IllegalStateException 找不到目标元素
     */
    @JvmStatic external fun setAttribute(handle: Long, id: String, name: String, value: String)
    /** 读取目标元素内部的 RML 标记，文档或元素不存在时返回 null。 */
    @JvmStatic external fun getInnerRml(handle: Long, id: String): String?
    /**
     * 将传入的 RML 解析为目标元素的新内容。
     *
     * @throws IllegalStateException 找不到目标元素
     */
    @JvmStatic external fun setInnerRml(handle: Long, id: String, value: String)
    /** 点击当前文档中首个带 click_on_escape 属性的元素，未找到时返回 false。 */
    @JvmStatic external fun escape(handle: Long): Boolean
    /** 先更新上下文再绘制。原生回调失败后须销毁会话再重建。 */
    @JvmStatic external fun render(handle: Long)
    /** 更新原生上下文的正宽高与有限正像素比，宿主另行同步绘图端尺寸。 */
    @JvmStatic external fun resize(handle: Long, width: Int, height: Int, density: Float)
    /** 按文档左上角坐标更新指针，事件被界面消费时返回 true。 */
    @JvmStatic external fun pointerMove(handle: Long, x: Int, y: Int): Boolean
    /** 发送编号 0 至 2 的按钮按下或释放事件，越界或未消费时返回 false。 */
    @JvmStatic external fun pointerButton(handle: Long, button: Int, down: Boolean): Boolean
    /** 发送有限的水平与垂直滚动增量，事件被界面消费时返回 true。 */
    @JvmStatic external fun scroll(handle: Long, x: Float, y: Float): Boolean
    /** 转换按键并维护修饰键状态，未映射的键或未消费的事件返回 false。 */
    @JvmStatic external fun key(handle: Long, keyCode: Int, down: Boolean): Boolean
    /** 向原生上下文提交已输入的文本，事件被界面消费时返回 true。 */
    @JvmStatic external fun text(handle: Long, text: String): Boolean
    /** 在创建线程销毁会话并使句柄失效，回调失败后仍可调用。重复使用失效句柄会抛出异常。 */
    @JvmStatic external fun destroy(handle: Long)
}
