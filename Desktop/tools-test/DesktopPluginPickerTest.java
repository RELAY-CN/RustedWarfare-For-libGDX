import kim.der.relaycn.rwgdx.host.DesktopPluginPicker;
import kim.der.relaycn.rwgdx.host.DesktopPluginLoader;
import kim.der.relaycn.rwgdx.plugin.UiSelection;
import kim.der.relaycn.rwframework.plugin.PluginDeclaration;
import kim.der.relaycn.rwframework.plugin.SettingsTransactions;
import kotlin.Unit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 调用生产声明预检与导入入口，不依赖窗口系统或提前构造插件。 */
public final class DesktopPluginPickerTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("desktop-picker-test-");
        String oldPlugins = System.getProperty("rw.plugins");
        String oldUi = System.getProperty("rw.ui");
        String oldOs = System.getProperty("os.name");
        String oldArch = System.getProperty("os.arch");
        try {
            Path directory = root.resolve("plugins");
            System.setProperty("rw.plugins", directory.toString());
            System.clearProperty("rw.ui");
            check(!canStart(), "缺少插件应保留明确安装入口并停止启动");
            Path source = archive(root.resolve("source.jar"), "sample.plugin", "sample.Entry", "rmlui");
            DesktopPluginPicker.INSTANCE.install(source.toFile(), directory.toFile());
            byte[] installed = Files.readAllBytes(directory.resolve("sample.plugin.jar"));
            check(canStart(), "已安装默认界面应允许启动");
            Path conflict = archive(root.resolve("conflict.jar"), "other.plugin", "other.Entry", "rmlui");
            fails(() -> DesktopPluginPicker.INSTANCE.install(conflict.toFile(), directory.toFile()));
            check(!Files.exists(directory.resolve("other.plugin.jar")), "冲突插件不应落盘");
            Files.write(source, new byte[] {1, 2});
            fails(() -> DesktopPluginPicker.INSTANCE.install(source.toFile(), directory.toFile()));
            check(Arrays.equals(installed, Files.readAllBytes(directory.resolve("sample.plugin.jar"))), "损坏更新破坏旧插件");
            Path selected = directory.resolve("sample.plugin.jar");
            archive(selected, "sample.plugin", "sample.Entry", "rmlui", "requires=missing.plugin\n");
            check(!canStart(), "缺少 requires 依赖应在预检拒绝");
            archive(directory.resolve("missing.plugin.jar"), "missing.plugin", "missing.Entry", "", "requires=sample.plugin\n");
            check(!canStart(), "循环依赖应在预检拒绝");
            archive(directory.resolve("missing.plugin.jar"), "missing.plugin", "missing.Entry", "", "apiVersion=2\n");
            check(!canStart(), "不兼容 API 应在预检拒绝");
            archive(directory.resolve("missing.plugin.jar"), "missing.plugin", "missing.Entry", "", "");
            check(canStart(), "完整依赖闭包应允许启动且不执行入口类");
            archive(directory.resolve("rocket.plugin.jar"), "rocket.plugin", "unloadable.Rocket", "librocket",
                "supportedPlatforms=windows-x86,windows-x86_64\n");
            System.setProperty("os.name", "Linux");
            System.setProperty("os.arch", "aarch64");
            check(canStart(), "不支持的未选插件不能阻止默认 rmlui 启动");
            try (var loader = new DesktopPluginLoader(directory.toFile())) {
                var declarations = PluginDeclaration.Companion.discover(loader.getLoader());
                var rocket = declarations.stream().filter(plugin -> plugin.getUiIds().contains("librocket")).findFirst().orElseThrow();
                check(!rocket.supportsPlatform("linux-arm64"), "不支持的 libRocket 必须禁用");
            }
            System.setProperty("rw.ui", "librocket");
            check(!canStart(), "直接指定 libRocket 必须在引擎启动前拒绝");
            System.clearProperty("rw.ui");
            archive(directory.resolve("material.jar"), "material.plugin", "absent.Material", "material");
            archive(directory.resolve("broken.jar"), "broken.plugin", "absent.Broken", "broken", "requires=missing.host\n");
            checkUiSelection(DesktopPluginPicker.INSTANCE.scan());
            archive(directory.resolve("conflict.plugin.jar"), "conflict.plugin", "conflict.Entry", "rmlui");
            check(!canStart(), "外部直接写入的冲突声明应在预检拒绝");
            System.out.println("PASS: desktop picker import, missing UI, conflict and failed update preservation");
        } finally {
            if (oldPlugins == null) System.clearProperty("rw.plugins"); else System.setProperty("rw.plugins", oldPlugins);
            restore("rw.ui", oldUi); restore("os.name", oldOs); restore("os.arch", oldArch);
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void checkUiSelection(List<PluginDeclaration> catalog) throws Exception {
        var writes = new ArrayList<String>();
        var selection = new UiSelection(catalog, "rmlui", null, id -> {
            writes.add(id);
            return Unit.INSTANCE;
        });
        var setting = selection.snapshot().getFirst();
        check(setting.getChoices().equals(List.of("material", "rmlui")), "只应列出当前平台依赖完整的 UI");
        var key = setting.getId();
        fails(() -> selection.prepare(Map.of(key, "librocket")));
        selection.prepare(Map.of(key, "rmlui")).commit();
        check(writes.isEmpty(), "未修改的选择不能写入临时启动参数");
        var change = selection.prepare(Map.of(key, "material"));
        check(writes.isEmpty(), "准备事务时提前写入 UI");
        change.commit();
        check(selection.snapshot().getFirst().getValue().equals("material"), "保存后未显示下次启动的 UI");
        change.rollback();
        check(writes.equals(Arrays.asList("material", null)), "应恢复缺失的偏好键");
        var failing = new UiSelection(catalog, "rmlui", "material", id -> {
            writes.add(id);
            if ("rmlui".equals(id)) throw new IllegalStateException("写盘失败");
            return Unit.INSTANCE;
        });
        fails(() -> SettingsTransactions.INSTANCE.commit(List.of(failing.prepare(Map.of(key, "rmlui")))));
        check(writes.getLast().equals("material") && failing.snapshot().getFirst().getValue().equals("material"),
            "写盘失败后应恢复原偏好和设置快照");
    }

    private static boolean canStart() {
        try {
            DesktopPluginPicker.INSTANCE.validate(DesktopPluginPicker.INSTANCE.scan(),
                System.getProperty("rw.ui", "rmlui"), System.getProperty("rw.protocol", "legacy"));
            return true;
        } catch (Exception expected) { return false; }
    }

    private static void restore(String name, String value) {
        if (value == null) System.clearProperty(name); else System.setProperty(name, value);
    }

    private static Path archive(Path path, String id, String entry, String ui) throws IOException {
        return archive(path, id, entry, ui, "");
    }

    private static Path archive(Path path, String id, String entry, String ui, String extra) throws IOException {
        try (var zip = new ZipOutputStream(Files.newOutputStream(path))) {
            put(zip, "META-INF/services/kim.der.relaycn.rwframework.plugin.GamePlugin", entry);
            put(zip, "META-INF/rw-plugins/" + entry + ".properties", "id=" + id + "\nversion=1\napiVersion=1\nentryPoint=" + entry + "\nuiIds=" + ui + "\n" + extra);
        }
        return path;
    }

    private static void put(ZipOutputStream zip, String name, String value) throws IOException {
        zip.putNextEntry(new ZipEntry(name)); zip.write(value.getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
    }

    private static void fails(Checked action) throws Exception {
        try { action.run(); } catch (Exception expected) { return; }
        throw new AssertionError("应拒绝无效输入");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private interface Checked { void run() throws Exception; }
}
