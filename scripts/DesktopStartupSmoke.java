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
import com.badlogic.gdx.utils.Clipboard;
import kim.der.relaycn.rwframework.capture.CapturedFrame;
import kim.der.relaycn.rwframework.capture.FrameCapture;
import kim.der.relaycn.rwframework.plugin.PluginServices;
import kim.der.relaycn.rwgdx.host.DesktopStartupApplication;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Future;

/** 真实 GL 窗口验证缺插件、导入及同窗口切换；截图从 framebuffer 读取。 */
public class DesktopStartupSmoke {
    public static void main(String[] args) throws Exception {
        if (args.length < 2 || args.length > 3) throw new IllegalArgumentException("plugin.jar|--bundled evidence-directory [ui-id]");
        boolean bundled = args[0].equals("--bundled");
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
        config.setWindowedMode(bundled ? 1280 : 640, bundled ? 800 : 480);
        // 断开的 Windows 会话可能没有主显示器，测试不依赖 GLFW 自动居中。
        config.setWindowPosition(0, 0);
        config.setForegroundFPS(30);
        // 仅在测试窗口内接收复制结果，避免覆盖桌面上的私人剪贴板。
        Clipboard clipboard = new Clipboard() {
            private String contents = "";
            public boolean hasContents() { return !contents.isEmpty(); }
            public String getContents() { return contents; }
            public void setContents(String value) { contents = value; }
        };
        try {
            new Lwjgl3Application(new ApplicationAdapter() {
                int step;
                int gameFrames;
                Future<CapturedFrame> capture;
                boolean loadingSeen;
                long started = System.nanoTime();
                @Override public void create() { startup.create(); }
                @Override public void resize(int w, int h) { startup.resize(w, h); }
                @Override public void render() {
                    startup.render();
                    // 软件 GL 首帧还会建立地图缓存，给完整原版引擎初始化保留有界时间。
                    if ((System.nanoTime() - started) / 1_000_000_000L > 180) throw new AssertionError("Startup timed out at " + step);
                    if (step == 3) {
                        var stage = (Stage) Gdx.input.getInputProcessor();
                        screenshot(evidence.resolve("error.png"));
                        if (clipboard.hasContents()) throw new AssertionError("堆栈被自动复制");
                        click(stage, "点击复制");
                        if (!clipboard.getContents().contains("IllegalStateException: 窗口错误页测试") ||
                            !clipboard.getContents().contains("DesktopStartupSmoke.java:"))
                            throw new AssertionError("错误页没有复制完整堆栈");
                        click(stage, "退出");
                        System.out.println("PASS: error screen, copy and exit");
                        return;
                    }
                    if (bundled && field("start") != null) throw new AssertionError("Bundled JAR displayed the installer");
                    if ((Boolean) field("busy")) {
                        if (!loadingSeen && field("loading") != null) {
                            screenshot(evidence.resolve("loading.png"));
                            loadingSeen = true;
                        }
                        return;
                    }
                    if (bundled) step = 2;
                    if (step == 0) {
                        TextButton start = (TextButton) field("start");
                        if (!start.isDisabled() || field("game") != null) throw new AssertionError("Missing plugin started game");
                        if (Gdx.input.getInputProcessor() == null) throw new AssertionError("Picker input not in libGDX");
                        screenshot(evidence.resolve("picker-empty.png"));
                        startup.importFiles(java.util.List.of(plugin));
                        step++;
                    } else if (step == 1) {
                        TextButton start = (TextButton) field("start");
                        if (start.isDisabled()) throw new AssertionError("Imported default plugin rejected: " + field("message"));
                        screenshot(evidence.resolve("picker-installed.png"));
                        Stage stage = (Stage) field("stage");
                        for (int i = 0; stage.getKeyboardFocus() != start && i < 20; i++) {
                            Gdx.input.getInputProcessor().keyDown(Input.Keys.TAB);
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
                        Gdx.input.getInputProcessor().keyDown(Input.Keys.ENTER);
                        step++;
                    } else if (field("game") != null) {
                        if (field("stage") != null || Gdx.input.getInputProcessor() instanceof Stage)
                            throw new AssertionError("Picker retained after game launch");
                        if (!loadingSeen) throw new AssertionError("Loading screen missing");
                        if (++gameFrames < 44) return;
                        if (capture == null) {
                            var plugins = field(field("game"), "plugins");
                            var services = (PluginServices) field(field(plugins, "manager"), "services");
                            capture = services.require(FrameCapture.class).request();
                            return;
                        }
                        verifyCapture(capture);
                        screenshot(evidence.resolve("picker-game.png"));
                        System.out.println(bundled ? "PASS: bundled startup without plugin picker" :
                            "PASS: missing-plugin Scene2D UI, import and same-window game launch");
                        if (bundled) Gdx.app.exit();
                        else {
                            step = 3;
                            startup.guarded(() -> { throw new IllegalStateException("窗口错误页测试"); });
                        }
                    }
                }
                Object field(String name) {
                    return field(startup, name);
                }
                Object field(Object owner, String name) {
                    try {
                        var field = owner.getClass().getDeclaredField(name);
                        field.setAccessible(true);
                        return field.get(owner);
                    } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
                }
                @Override public void dispose() { startup.dispose(); }
            }, config) {
                @Override public Clipboard getClipboard() { return clipboard; }
            };
        } finally {
            try (var paths = Files.walk(directory)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void verifyCapture(Future<CapturedFrame> capture) {
        if (!capture.isDone()) {
            throw new AssertionError("宿主未在下一帧交付画面");
        }
        CapturedFrame frame;
        try {
            frame = capture.get();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new AssertionError(error);
        } catch (java.util.concurrent.ExecutionException error) {
            throw new AssertionError(error.getCause());
        }
        int width = Gdx.graphics.getBackBufferWidth();
        int height = Gdx.graphics.getBackBufferHeight();
        if (frame.getWidth() != width || frame.getHeight() != height ||
                frame.getLogicalWidth() != Gdx.graphics.getWidth() || frame.getLogicalHeight() != Gdx.graphics.getHeight()) {
            throw new AssertionError("采样尺寸与窗口不符");
        }
        // Pixmap 按 GL 的底行优先顺序读回，独立核对 UI 合成结果、通道和行方向。
        var pixels = Pixmap.createFromFrameBuffer(0, 0, width, height);
        try {
            var raw = pixels.getPixels();
            byte[] rgba = frame.getRgba();
            boolean asymmetric = false;
            int stride = width * 4;
            for (int y = 0; y < height; y++) {
                int bottom = (height - y - 1) * stride;
                for (int x = 0; x < stride; x++) {
                    int index = y * stride + x;
                    if (rgba[index] != raw.get(bottom + x)) {
                        throw new AssertionError("采样与绘制后的窗口不符，字节位置 " + index);
                    }
                    asymmetric |= rgba[index] != raw.get(index);
                }
            }
            if (!asymmetric) {
                throw new AssertionError("画面上下对称，无法验证行方向");
            }
            System.out.println("PASS: plugin frame capture RGBA8888 " + width + "x" + height);
        } finally {
            pixels.dispose();
        }
    }

    private static void click(Stage stage, String name) {
        TextButton button = stage.getRoot().findActor(name);
        if (button == null) throw new AssertionError("找不到按钮 " + name);
        var point = button.localToScreenCoordinates(new Vector2(button.getWidth() / 2, button.getHeight() / 2));
        if (!stage.touchDown((int) point.x, (int) point.y, 0, Input.Buttons.LEFT))
            throw new AssertionError("无法点击按钮 " + name);
        stage.touchUp((int) point.x, (int) point.y, 0, Input.Buttons.LEFT);
    }

    private static void screenshot(Path output) {
        Pixmap pixels = Pixmap.createFromFrameBuffer(0, 0, Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
        try { PixmapIO.writePNG(Gdx.files.absolute(output.toString()), pixels, -1, true); }
        finally { pixels.dispose(); }
    }
}
