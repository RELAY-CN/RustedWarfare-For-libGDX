package kim.der.relaycn.rwforlwjglc.patch

import kim.der.relaycn.rwframework.patch.DesktopGameJar
import kim.der.relaycn.rwframework.patch.patchDesktopMenu
import kim.der.relaycn.asm.utils.transformer.ClassFileSource
import java.io.File
import java.nio.file.Path

/** 桌面构建入口，依次处理菜单、离屏资源和旧版 LWJGL 绑定。 */
object GamePatcher {
    /**
     * 生成指定平台的运行包。类目录列表按当前系统的路径分隔符拆分。
     *
     * @param args 依次为原版目录、输出文件、类目录列表、目标平台、原生库目录和至少一个依赖路径。
     * @throws IllegalArgumentException 参数少于六项。
     */
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size >= 6) { "Expected original, output, classes, target, game natives and dependencies" }
        DesktopGameJar.build(
            originalDir = Path.of(args[0]),
            destination = Path.of(args[1]),
            dependencies = args.drop(5).map { Path.of(it) },
            classDirectories = args[2].split(File.pathSeparatorChar).map { Path.of(it) },
            replacedLibraries = setOf("lwjgl.jar", "lwjgl_util.jar", "lwjgl_util_applet.jar", "jinput.jar", "natives-linux.jar", "jnlp.jar"),
            metadata = listOf("LWJGL=3.4.3"),
            platformEntries = { entries -> PlatformNatives.collect(args[3], Path.of(args[4]), entries) },
        ) { type, bytes, hierarchy ->
            val desktop = patchDesktopMenu(type, bytes, hierarchy)
            val offscreen = OffscreenBindings.apply(type, desktop)
            LegacyBindings.remap(OffscreenMixins.transform(type, offscreen, ClassFileSource.fromLoader(hierarchy)))
        }
    }
}
