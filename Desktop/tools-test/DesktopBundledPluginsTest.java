import kim.der.relaycn.rwgdx.host.DesktopPluginLoader;
import kim.der.relaycn.rwgdx.host.DesktopPluginPicker;
import kim.der.relaycn.rwframework.plugin.PluginDeclaration;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 在真实外层 JAR 的子进程中验收嵌套发现、外置覆盖、导入校验和释放。 */
public final class DesktopBundledPluginsTest {
    private static final String PREFIX = "META-INF/rw-bundled-plugins/";
    private static final List<String> IDS = List.of(
        "rustedwarfare.librocket", "rustedwarfare.original-rmlui", "rustedwarfare.material-ui",
        "rustedwarfare.hig-ui", "rustedwarfare.fluent-ui");

    public static void main(String[] args) throws Exception {
        if (args.length > 0) { child(Path.of(args[1]), args[0].equals("broken")); return; }
        Path root = Files.createTempDirectory("bundled-plugin-test-");
        try {
            Files.createDirectory(root.resolve("tmp"));
            for (boolean broken : List.of(false, true)) {
                Path host = root.resolve(broken ? "broken.jar" : "host.jar");
                Path classes = Path.of(DesktopPluginLoader.class.getProtectionDomain().getCodeSource().getLocation().toURI());
                try (var zip = new ZipOutputStream(Files.newOutputStream(host)); var paths = Files.walk(classes)) {
                    for (Path path : paths.filter(Files::isRegularFile).toList()) {
                        if (path.getFileName().toString().startsWith("DesktopPluginLoader")) {
                            put(zip, classes.relativize(path).toString().replace('\\', '/'), Files.readAllBytes(path));
                        }
                    }
                    put(zip, PREFIX + "index.txt", (broken ? "missing.jar" : String.join(".jar\n", IDS) + ".jar").getBytes(StandardCharsets.UTF_8));
                    if (!broken) for (String id : IDS) put(zip, PREFIX + id + ".jar", plugin(id, "1", uiFor(id), true));
                }
                var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-Djava.awt.headless=true", "-Djava.io.tmpdir=" + root.resolve("tmp"), "-cp",
                    host + File.pathSeparator + System.getProperty("java.class.path"),
                    DesktopBundledPluginsTest.class.getName(), broken ? "broken" : "valid", root.toString()).inheritIO().start();
                if (!process.waitFor(30, TimeUnit.SECONDS)) { process.destroyForcibly(); throw new AssertionError("嵌套加载测试超时"); }
                check(process.exitValue() == 0, "子进程加载失败");
            }
            System.out.println("PASS: nested plugins, external replacement, conflict preservation and cleanup");
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void child(Path root, boolean broken) throws Exception {
        File directory = root.resolve("plugins").toFile();
        if (broken) {
            boolean failed = false;
            try (var ignored = new DesktopPluginLoader(directory)) { }
            catch (IllegalArgumentException expected) { failed = true; }
            check(failed, "缺失嵌套插件必须失败");
        } else {
            try (var loader = new DesktopPluginLoader(directory)) {
                var declarations = PluginDeclaration.Companion.discover(loader.getLoader());
                check(declarations.size() == 5, "必须发现全部五个嵌套主题");
                check(PluginDeclaration.Companion.select(declarations, "rmlui", null).size() == 1, "默认主题依赖选择失败");
            }
            Files.createDirectories(directory.toPath());
            Files.write(directory.toPath().resolve("update.jar"), plugin("rustedwarfare.original-rmlui", "2", "rmlui", false));
            try (var loader = new DesktopPluginLoader(directory)) {
                var declarations = PluginDeclaration.Companion.discover(loader.getLoader());
                check(declarations.size() == 5, "覆盖后声明重复");
                var rmlui = declarations.stream().filter(it -> it.getDescriptor().getId().equals("rustedwarfare.original-rmlui")).findFirst().orElseThrow();
                check(rmlui.getDescriptor().getVersion().equals("2"), "未使用外置更新");
                check(loader.getLoader().getResource("bundled-rustedwarfare.original-rmlui.txt") == null, "被覆盖的旧归档仍可见");
            }
            Path conflicting = Files.write(root.resolve("conflict.jar"), plugin("conflict", "1", "material", false));
            boolean failed = false;
            try { DesktopPluginPicker.INSTANCE.install(conflicting.toFile(), directory); }
            catch (IllegalArgumentException expected) { failed = true; }
            check(failed && !Files.exists(directory.toPath().resolve("conflict.jar")), "冲突导入未拒绝或破坏目录");
        }
        try (var paths = Files.list(root.resolve("tmp"))) {
            check(paths.findAny().isEmpty(), "加载关闭或构造失败后遗留解包目录");
        }
    }

    private static String uiFor(String id) {
        return switch (id) {
            case "rustedwarfare.librocket" -> "librocket";
            case "rustedwarfare.original-rmlui" -> "rmlui";
            case "rustedwarfare.material-ui" -> "material";
            case "rustedwarfare.hig-ui" -> "hig";
            case "rustedwarfare.fluent-ui" -> "fluent";
            default -> throw new IllegalArgumentException(id);
        };
    }

    private static byte[] plugin(String id, String version, String ui, boolean bundled) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            String entry = "test." + id.replace(".", "_").replace("-", "_") + ".Entry";
            put(zip, PluginDeclaration.INDEX_RESOURCE, entry.getBytes(StandardCharsets.UTF_8));
            put(zip, PluginDeclaration.RESOURCE_PREFIX + entry + ".properties",
                ("id=" + id + "\nversion=" + version + "\napiVersion=1\nentryPoint=" + entry + "\nuiIds=" + ui).getBytes(StandardCharsets.UTF_8));
            if (bundled) put(zip, "bundled-" + id + ".txt", new byte[] {1});
        }
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, byte[] bytes) throws Exception {
        zip.putNextEntry(new ZipEntry(name)); zip.write(bytes); zip.closeEntry();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
