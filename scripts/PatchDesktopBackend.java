import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** 适配 libRocket 装载、错误上传和目录线程的退出行为，保留原版请求与协议。 */
class PatchDesktopBackend {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected hosted game JAR");
        Path game = Path.of(args[0]).toAbsolutePath();
        Path temporary = Files.createTempFile(game.getParent(), "desktop-native-", ".jar");
        int[] replacements = {0};
        int[] reporters = {0};
        int[] directoryTimers = {0};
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
                    } else if (entry.getName().equals("com/corrodinggames/rts/gameFramework/j/q.class")) {
                        // 目录只安排一次延迟清理，原版未持有或取消 Timer。它不能在关闭窗口后阻止 JVM 退出。
                        var model = ClassFile.of().parse(data);
                        data = ClassFile.of().transformClass(model, ClassTransform.transformingMethodBodies(
                            method -> method.methodName().equalsString("run") && method.methodType().equalsString("()V"),
                            (builder, element) -> {
                                if (element instanceof InvokeInstruction call && call.owner().asInternalName().equals("java/util/Timer")
                                        && call.name().equalsString("<init>") && call.type().equalsString("()V")) {
                                    builder.iconst_1().invokespecial(ClassDesc.of("java.util.Timer"), "<init>", MethodTypeDesc.ofDescriptor("(Z)V"));
                                    directoryTimers[0]++;
                                } else builder.with(element);
                            }));
                    } else if (entry.getName().equals("com/corrodinggames/rts/gameFramework/j/n.class")) {
                        // 1.15 的崩溃处理和 ANR 看门狗共用此方法，不能只检查 sendReports。
                        var model = ClassFile.of().parse(data);
                        data = ClassFile.of().transformClass(model, ClassTransform.transformingMethods(
                            method -> method.methodName().equalsString("a")
                                && method.methodType().equalsString("(Ljava/lang/String;Ljava/lang/String;)V")
                                && method.code().orElseThrow().elementStream().anyMatch(element ->
                                    element instanceof ConstantInstruction value && "startErrorReport".equals(value.constantValue())),
                            (builder, element) -> {
                                if (element instanceof java.lang.classfile.CodeModel) {
                                    reporters[0]++;
                                    builder.withCode(code -> code.return_());
                                } else builder.with(element);
                            }));
                    }
                    target.putNextEntry(new ZipEntry(entry.getName()));
                    target.write(data);
                    target.closeEntry();
                }
            }
            if (replacements[0] != 1) throw new IllegalStateException("Expected one libRocket loadLibrary call, got " + replacements[0]);
            if (reporters[0] != 1) throw new IllegalStateException("Expected one desktop error reporter, got " + reporters[0]);
            if (directoryTimers[0] != 1) throw new IllegalStateException("Expected one server directory timer, got " + directoryTimers[0]);
            Files.move(temporary, game, StandardCopyOption.REPLACE_EXISTING);
            System.out.println("Patched libRocket JNI loading, server directory timer and original error reporter");
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
