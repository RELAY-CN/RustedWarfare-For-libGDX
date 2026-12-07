package kim.der.relaycn.rwforlwjglc.patch

import kim.der.relaycn.rwframework.patch.DesktopGameJar
import kim.der.relaycn.rwframework.patch.patchDesktopMenu
import kim.der.relaycn.asm.utils.transformer.ClassFileSource
import java.io.File
import java.nio.file.Path

object GamePatcher {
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
