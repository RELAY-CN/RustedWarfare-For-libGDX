import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import kim.der.relaycn.rwgdx.host.DesktopStartupApplication;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/** 真实 GL 窗口验证缺插件、导入及同窗口切换；截图从 framebuffer 读取。 */
public class DesktopStartupSmoke {
    public static void main(String[] args) throws Exception {
        if (args.length < 2 || args.length > 3) throw new IllegalArgumentException("plugin.jar evidence-directory [ui-id]");
        File plugin = new File(args[0]);
        Path evidence = Path.of(args[1]);
        Files.createDirectories(evidence);
        Path directory = Files.createTempDirectory("rw-startup-smoke-");
        System.setProperty("rw.plugins", directory.toString());
        System.setProperty("rw.ui", args.length == 3 ? args[2] : "rmlui");
        System.clearProperty("rw.protocol");
        var startup = new DesktopStartupApplication();
        var config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("Rusted Warfare · startup smoke");
        config.setWindowedMode(640, 480);
        // 断开的 Windows 会话可能没有主显示器，测试不依赖 GLFW 自动居中。
        config.setWindowPosition(0, 0);
        config.setForegroundFPS(30);
        try {
            new Lwjgl3Application(new ApplicationAdapter() {
                int step;
                int gameFrames;
                long started = System.nanoTime();
                @Override public void create() { startup.create(); }
                @Override public void resize(int w, int h) { startup.resize(w, h); }
                @Override public void render() {
                    startup.render();
                    // 软件 GL 首帧还会建立地图缓存，给完整原版引擎初始化保留有界时间。
                    if ((System.nanoTime() - started) / 1_000_000_000L > 180) throw new AssertionError("Startup timed out at " + step);
                    if ((Boolean) field("busy")) return;
                    if (step == 0) {
                        TextButton start = (TextButton) field("start");
                        if (!start.isDisabled() || field("game") != null) throw new AssertionError("Missing plugin started game");
                        if (Gdx.input.getInputProcessor() != field("stage")) throw new AssertionError("Picker input not in libGDX");
                        screenshot(evidence.resolve("picker-empty.png"));
                        startup.importFiles(java.util.List.of(plugin));
                        step++;
                    } else if (step == 1) {
                        TextButton start = (TextButton) field("start");
                        if (start.isDisabled()) throw new AssertionError("Imported default plugin rejected: " + field("message"));
                        screenshot(evidence.resolve("picker-installed.png"));
                        Stage stage = (Stage) field("stage");
                        for (int i = 0; stage.getKeyboardFocus() != start && i < 20; i++) {
                            stage.keyDown(Input.Keys.TAB);
                            // ScrollPane 在 draw 时应用滚动后的控件位置，按实际显示结果断言。
                            stage.draw();
                            var focus = stage.getKeyboardFocus();
                            if (focus == null) throw new AssertionError("Tab lost focus");
                            Vector2 point = focus.localToStageCoordinates(new Vector2());
                            if (point.y < 0 || point.y + focus.getHeight() > Gdx.graphics.getHeight())
                                throw new AssertionError("Tab focused an offscreen control: " + point);
                        }
                        if (stage.getKeyboardFocus() != start) throw new AssertionError("Tab cannot reach Start");
                        stage.draw();
                        screenshot(evidence.resolve("picker-keyboard.png"));
                        stage.keyDown(Input.Keys.ENTER);
                        step++;
                    } else if (field("game") != null) {
                        if (field("stage") != null || Gdx.input.getInputProcessor() instanceof Stage)
                            throw new AssertionError("Picker retained after game launch");
                        if (++gameFrames < 3) return;
                        screenshot(evidence.resolve("picker-game.png"));
                        System.out.println("PASS: missing-plugin Scene2D UI, import and same-window game launch");
                        Gdx.app.exit();
                    }
                }
                Object field(String name) {
                    try {
                        var field = startup.getClass().getDeclaredField(name);
                        field.setAccessible(true);
                        return field.get(startup);
                    } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
                }
                @Override public void dispose() { startup.dispose(); }
            }, config);
        } finally {
            try (var paths = Files.walk(directory)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void screenshot(Path output) {
        Pixmap pixels = Pixmap.createFromFrameBuffer(0, 0, Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
        try { PixmapIO.writePNG(Gdx.files.absolute(output.toString()), pixels, -1, true); }
        finally { pixels.dispose(); }
    }
}
