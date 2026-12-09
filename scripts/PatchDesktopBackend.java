import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** 原版 libRocket 的 JNI 由宿主加载器装载；仅替换静态装载入口，不修改游戏或渲染逻辑。 */
class PatchDesktopBackend {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected hosted game JAR");
        Path game = Path.of(args[0]).toAbsolutePath();
        Path temporary = Files.createTempFile(game.getParent(), "desktop-native-", ".jar");
        int[] replacements = {0};
        try {
            try (var source = new ZipFile(game.toFile()); var target = new ZipOutputStream(Files.newOutputStream(temporary))) {
                for (var entry : source.stream().toList()) {
                    byte[] data = source.getInputStream(entry).readAllBytes();
                    if (entry.getName().equals("com/LibRocket.class")) {
                        var model = ClassFile.of().parse(data);
                        data = ClassFile.of().transformClass(model, ClassTransform.transformingMethodBodies((builder, element) -> {
                            if (element instanceof InvokeInstruction call && call.owner().asInternalName().equals("java/lang/System")
                                    && call.name().equalsString("loadLibrary") && call.type().equalsString("(Ljava/lang/String;)V")) {
                                builder.invokestatic(ClassDesc.of("kim.der.relaycn.rwgdx.host.DesktopNativeLibraries"),
                                    "loadLibrary", MethodTypeDesc.ofDescriptor("(Ljava/lang/String;)V"));
                                replacements[0]++;
                            } else {
                                builder.with(element);
                            }
                        }));
                    }
                    target.putNextEntry(new ZipEntry(entry.getName()));
                    target.write(data);
                    target.closeEntry();
                }
            }
            if (replacements[0] != 1) throw new IllegalStateException("Expected one libRocket loadLibrary call, got " + replacements[0]);
            Files.move(temporary, game, StandardCopyOption.REPLACE_EXISTING);
            System.out.println("Patched libRocket JNI loading in hosted game JAR");
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
