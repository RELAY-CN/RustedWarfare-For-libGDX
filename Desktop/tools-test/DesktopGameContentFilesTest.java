import kim.der.relaycn.rwgdx.host.DesktopGameContentFiles;
import java.nio.file.Files;
import java.nio.file.Path;

/** 直接运行生产目录适配器，验证文件边界及真实保存发布行为。 */
public final class DesktopGameContentFilesTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("rw-content-test-");
        DesktopGameContentFiles files = new DesktopGameContentFiles(root.toFile(), ".rwsave");
        try {
            for (String invalid : new String[]{"../escape", "C:\\escape", "a/b", "NUL", "..", "a?b", " x"}) {
                rejected(() -> files.name(invalid));
            }
            if (!"测试.rwsave".equals(files.name("测试"))) throw new AssertionError("extension");
            Files.writeString(root.resolve("pending.rwsave"), "new save");
            Files.writeString(root.resolve("pending.rwsave.map"), "new map");
            files.publish("pending.rwsave", "first.rwsave", false);
            if (!"new save".equals(Files.readString(root.resolve("first.rwsave")))) throw new AssertionError("publish");
            if (!"new map".equals(Files.readString(root.resolve("first.rwsave.map")))) throw new AssertionError("publish map");
            Files.writeString(root.resolve("pending.rwsave"), "replacement");
            rejected(() -> files.publish("pending.rwsave", "first.rwsave", false));
            if (!"new save".equals(Files.readString(root.resolve("first.rwsave")))) throw new AssertionError("overwrite protection");
            files.publish("pending.rwsave", "first.rwsave", true);
            if (Files.exists(root.resolve("first.rwsave.map"))) throw new AssertionError("stale map retained");
            Files.writeString(root.resolve("first.rwsave.map"), "replacement map");
            files.rename("first.rwsave", "renamed");
            if (!"replacement".equals(Files.readString(root.resolve("renamed.rwsave")))) throw new AssertionError("rename");
            if (!"replacement map".equals(Files.readString(root.resolve("renamed.rwsave.map")))) throw new AssertionError("rename map");
            Files.writeString(root.resolve("occupied.rwsave.map"), "orphan map");
            rejected(() -> files.rename("renamed.rwsave", "occupied"));
            if (!"replacement".equals(Files.readString(root.resolve("renamed.rwsave")))) throw new AssertionError("rejected rename lost save");
            if (!"orphan map".equals(Files.readString(root.resolve("occupied.rwsave.map")))) throw new AssertionError("overwrote orphan map");
            if (System.getProperty("os.name").startsWith("Windows")) {
                try (var locked = new java.io.FileInputStream(root.resolve("renamed.rwsave").toFile())) {
                    rejected(() -> files.rename("renamed.rwsave", "locked"));
                    if (!"replacement map".equals(Files.readString(root.resolve("renamed.rwsave.map")))) throw new AssertionError("failed rename lost map");
                    if (Files.exists(root.resolve("locked.rwsave.map"))) throw new AssertionError("failed rename left new map");
                }
            }
            Files.createFile(root.resolve("empty.rwsave"));
            rejected(() -> files.publish("empty.rwsave", "bad.rwsave", false));
            rejected(() -> files.existing("missing.rwsave"));
            if (files.list().size() != 2) throw new AssertionError("directory listing");
            files.delete("renamed.rwsave");
            if (Files.exists(root.resolve("renamed.rwsave"))) throw new AssertionError("delete");
            if (Files.exists(root.resolve("renamed.rwsave.map"))) throw new AssertionError("delete map");
            System.out.println("PASS: production file adapter rejects traversal, reserved names, overwrite and missing files; publishes, renames and deletes real files");
        } finally {
            try (var children = Files.walk(root)) {
                for (Path file : children.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
    }
    private static void rejected(Runnable action) {
        try { action.run(); } catch (Exception expected) { return; }
        throw new AssertionError("operation should reject");
    }
}
