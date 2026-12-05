import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** 仅修正固定版本后端的生命周期与音乐缺陷；上游结构变化时拒绝漏补。 */
public final class PatchAndroidBackend {
    private static final String BACKEND = "com/badlogic/gdx/backends/android/";

    public static void main(String[] args) throws IOException {
        if (args.length != 2) throw new IllegalArgumentException("input.jar output.jar");
        Path target = Path.of(args[1]);
        Files.createDirectories(target.toAbsolutePath().getParent());
        int changed = 0;
        try (JarFile input = new JarFile(args[0]);
             JarOutputStream output = new JarOutputStream(Files.newOutputStream(target))) {
            var entries = input.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                byte[] bytes;
                try (var stream = input.getInputStream(entry)) { bytes = stream.readAllBytes(); }
                if (entry.getName().equals(BACKEND + "AndroidGraphics.class")) {
                    bytes = patchGraphics(bytes);
                    changed++;
                } else if (entry.getName().equals(BACKEND + "DefaultAndroidAudio.class")) {
                    bytes = patchAudio(bytes);
                    changed++;
                }
                var copy = new JarEntry(entry.getName());
                copy.setTime(0);
                output.putNextEntry(copy);
                output.write(bytes);
                output.closeEntry();
            }
        } catch (IOException | RuntimeException failure) {
            Files.deleteIfExists(target);
            throw failure;
        }
        if (changed != 2) {
            Files.deleteIfExists(target);
            throw new IllegalStateException("Expected both Android backend classes; found " + changed);
        }
        System.out.println("Patched Android backend: bounded GL lifecycle and music removal");
    }

    static byte[] patchGraphics(byte[] original) {
        ClassNode type = read(original);
        MethodNode method = method(type, "destroy", "()V");
        boolean waiting = false;
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals("java/lang/Object")
                    && call.name.equals("wait") && call.desc.equals("()V")) waiting = true;
        }
        if (!waiting) throw new IllegalStateException("Unrecognized AndroidGraphics.destroy implementation");
        MethodNode pause = method(type, "pause", "()V");
        boolean killsProcess = false;
        for (AbstractInsnNode instruction : pause.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals("android/os/Process")
                    && call.name.equals("killProcess") && call.desc.equals("(I)V")) killsProcess = true;
        }
        if (!killsProcess) throw new IllegalStateException("Unrecognized AndroidGraphics.pause implementation");
        if (type.fields.stream().anyMatch(field -> field.name.equals("hostDisposalTask")))
            throw new IllegalStateException("Backend already contains host disposal state");
        // 状态跟随 Graphics 实例，finish 与 onDestroy 共用同一次清理及失败结果。
        type.fields.add(new FieldNode(0, "hostDisposalTask", "Ljava/util/concurrent/FutureTask;", null, null));
        type.fields.add(new FieldNode(0, "hostPauseTask", "Ljava/util/concurrent/FutureTask;", null, null));
        redirectLifecycle(method, "destroy");
        redirectLifecycle(pause, "pause");
        return write(type);
    }

    private static void redirectLifecycle(MethodNode method, String operation) {
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        if (method.localVariables != null) method.localVariables.clear();
        method.visibleLocalVariableAnnotations = null;
        method.invisibleLocalVariableAnnotations = null;
        method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        method.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BACKEND + "AndroidHostLifecycle",
                operation, "(L" + BACKEND + "AndroidGraphics;)V", false));
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.maxStack = 1;
        method.maxLocals = 1;
    }

    static byte[] patchAudio(byte[] original) {
        ClassNode type = read(original);
        MethodNode method = method(type, "notifyMusicDisposed", "(L" + BACKEND + "AndroidMusic;)V");
        int replacements = 0;
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals("java/util/List")
                    && call.name.equals("remove") && call.desc.equals("(Ljava/lang/Object;)Z")) {
                AbstractInsnNode previous = instruction.getPrevious();
                while (previous != null && previous.getOpcode() < 0) previous = previous.getPrevious();
                if (!(previous instanceof VarInsnNode variable)
                        || variable.getOpcode() != Opcodes.ALOAD || variable.var != 0)
                    throw new IllegalStateException("Unrecognized music disposal implementation");
                // 原版误删 this；参数 1 才是刚释放的 AndroidMusic。
                variable.var = 1;
                replacements++;
            }
        }
        if (replacements != 1) throw new IllegalStateException("Expected one music removal; found " + replacements);
        return write(type);
    }

    private static MethodNode method(ClassNode type, String name, String descriptor) {
        return type.methods.stream().filter(it -> it.name.equals(name) && it.desc.equals(descriptor))
                .findFirst().orElseThrow(() -> new IllegalStateException("Missing " + type.name + "." + name));
    }

    private static ClassNode read(byte[] bytes) {
        var type = new ClassNode();
        new ClassReader(bytes).accept(type, 0);
        return type;
    }

    private static byte[] write(ClassNode type) {
        var writer = new ClassWriter(0);
        type.accept(writer);
        return writer.toByteArray();
    }
}
