import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.corrodinggames.rts.gameFramework.ac;
import com.corrodinggames.rts.gameFramework.utility.SlickToAndroidKeycodes;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandles;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import kim.der.relaycn.rwframework.capture.CapturedFrame;
import kim.der.relaycn.rwgdx.graphics.GdxFrameCapture;
import kim.der.relaycn.rwframework.plugin.PluginStorage;
import kim.der.relaycn.rwframework.plugin.SettingsTransaction;
import kim.der.relaycn.rwframework.ui.CommandResult;
import kim.der.relaycn.rwframework.ui.GameCommand;
import kim.der.relaycn.rwframework.ui.GameContentCapability;
import kim.der.relaycn.rwframework.ui.GameContentResult;
import kim.der.relaycn.rwframework.ui.GameContentSnapshot;
import kim.der.relaycn.rwframework.ui.GameEvent;
import kim.der.relaycn.rwframework.ui.GameListener;
import kim.der.relaycn.rwframework.ui.GameSnapshot;
import kim.der.relaycn.rwframework.ui.SkirmishOptions;
import kim.der.relaycn.rwframework.ui.UiHost;
import kim.der.relaycn.rwgdx.ui.SkirmishSelection;
import kim.der.relaycn.rwgdx.host.ServerDirectory;
import kim.der.relaycn.rwgdx.host.PasswordInput;
import kim.der.relaycn.rwgdx.host.CrashReporting;
import kim.der.relaycn.rwgdx.ui.GameUiKeyBinding;
import kim.der.relaycn.rwgdx.host.DesktopGameApplication;
import kim.der.relaycn.rwgdx.host.DesktopGameClient;
import kim.der.relaycn.rwgdx.host.DesktopKeyboard;
import kim.der.relaycn.rwgdx.host.EngineSettings;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
import sun.misc.Unsafe;

/** 不启动原版引擎，直接验证宿主投递与客户端生产关闭入口的可观察结果。 */
public final class DesktopLifecycleTest {
    public static void main(String[] args) throws Exception {
        ProtocolGameHostTest.run();
        skirmishSelectionWraps();
        captureFollowsHostLifetime();
        callbackStaysWithOriginalApplication();
        cancellationClosesSocketWhenCallbackFails();
        cleanupContinuesAfterInputAndClientFailures();
        disconnectBeforeRegistration();
        lobbyCallbacksRespectOriginalSemantics();
        rejectionStaysWithOriginalConnection();
        lateCancelKeepsJoinedSession();
        queuedPromptStaysWithOriginalConnection();
        promptReplyStaysWithOriginalConnection("old password");
        promptReplyStaysWithOriginalConnection(null);
        serverDirectoryCompletesOnce();
        keyNamesRoundTrip();
        validateSettings();
        reportingRequiresHostConsent();
        System.out.println("PASS: frame capture, desktop lifecycle, server directory, keys, settings and reporting consent");
    }

    private static void skirmishSelectionWraps() {
        var extended = new SkirmishSelection(new SkirmishOptions(9, 4, true));
        extended.nextTeam();
        check(extended.getOptions().equals(new SkirmishOptions(9, 0, false)), "扩展队伍应回环至混战");
        extended.nextCount();
        check(extended.getOptions().equals(new SkirmishOptions(0, 0, false)), "扩展人数应回环至零");
        var selection = new SkirmishSelection(new SkirmishOptions(7, 3, true));
        selection.nextTeam();
        check(selection.getOptions().equals(new SkirmishOptions(7, 0, false)), "末项应切换到混战");
        selection.nextTeam();
        check(selection.getOptions().equals(new SkirmishOptions(7, 0, true)), "混战后应回到对抗玩家");
        selection.nextTeam();
        selection.nextCount();
        check(selection.getOptions().equals(new SkirmishOptions(0, 0, true)), "沙盒归零时应清空盟友");
        var skirmish = new SkirmishSelection(null);
        while (skirmish.getOptions().getAiCount() < 7) skirmish.nextCount();
        skirmish.nextCount();
        check(skirmish.getOptions().getAiCount() == 1, "遭遇战至少需要一个 AI");
    }

    private static void captureFollowsHostLifetime() throws Exception {
        var host = new DesktopGameApplication();
        var capture = (GdxFrameCapture) get(host, "capture");
        var first = CompletableFuture.supplyAsync(capture::request).get(5, TimeUnit.SECONDS);
        check(!(first instanceof Runnable), "插件能在非渲染线程主动执行读回");
        expectCaptureRejected(capture);
        check(first.cancel(true), "未执行的采样不能取消");
        var paused = capture.request();
        host.pause();
        check(paused.isCancelled(), "暂停遗留了未完成请求");
        expectCaptureRejected(capture);
        host.resume();
        var failed = capture.request();
        capture.endFrame();
        try {
            failed.get(1, TimeUnit.SECONDS);
            throw new AssertionError("无图形上下文仍返回了画面");
        } catch (ExecutionException expected) {
            check(expected.getCause() instanceof IllegalStateException, "读回失败原因丢失");
        }
        var closing = capture.request();
        host.dispose();
        host.resume();
        check(closing.isCancelled(), "宿主关闭后仍在等待采样");
        expectCaptureRejected(capture);
        try {
            new CapturedFrame(65536, 65536, 1, 1, new byte[0]);
            throw new AssertionError("溢出的帧尺寸通过了长度校验");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("65536"), "帧长度错误缺少尺寸");
        }
    }

    private static void expectCaptureRejected(GdxFrameCapture capture) {
        try {
            capture.request();
            throw new AssertionError("宿主不可用或已有请求时仍接收了采样");
        } catch (IllegalStateException expected) {
            check(!expected.getMessage().isBlank(), "采样拒绝缺少原因");
        }
    }

    private static void serverDirectoryCompletesOnce() throws Exception {
        var fixture = new CallbackFixture();
        var directory = new ServerDirectory();
        var callbacks = new ArrayList<Runnable>();
        var results = new ArrayList<GameContentResult>();
        var snapshots = new ArrayList<GameContentSnapshot>();
        var base = new GameContentSnapshot();
        var host = (UiHost) get(fixture.client, "host");
        var server = directory.server("s", "Room", "127.0.0.1", 5123, 123, "Map", 1, 4, true, "1.15");
        check("127.0.0.1:5123".equals(server.getAddress()), "公开房间地址应可直接连接");
        var hidden = directory.server("hidden", "Room", null, 5123, 456, "Map", 1, 4, true, "1.15");
        check(directory.lookup(hidden.getAddress()).getQueryId() == 456, "未公开地址的房间应保留原版查询编号");
        Runnable start = () -> directory.refresh(host, () -> {
            snapshots.add(directory.content(base));
            return Unit.INSTANCE;
        }, result -> { results.add(result); return Unit.INSTANCE; },
            done -> { callbacks.add(done); return Unit.INSTANCE; }, () -> List.of(server));
        var capability = GameContentCapability.SERVER_DIRECTORY;
        start.run();
        check(snapshots.getLast().getLoading().contains(capability), "请求未发布加载状态");
        try {
            directory.lookup(hidden.getAddress());
            throw new AssertionError("刷新后仍能使用过期的房间编号");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("刷新"), "失效房间应提示刷新");
        }
        start.run();
        check(callbacks.size() == 1 && results.removeFirst() instanceof GameContentResult.Rejected, "重复请求未拒绝");
        callbacks.getFirst().run();
        callbacks.getFirst().run();
        check(results.isEmpty(), "引擎线程不应直接交付结果");
        fixture.drain();
        check(results.equals(List.of(GameContentResult.Success.INSTANCE)), "双节点重复交付结果");
        check(snapshots.getLast().getServers().equals(List.of(server)), "目录快照缺少服务器");
        start.run();
        directory.poll(System.nanoTime() + 60_000_000_000L);
        check(results.getLast() instanceof GameContentResult.Rejected && snapshots.getLast().getErrors().containsKey(capability),
            "超时未报告");
        start.run();
        callbacks.get(1).run();
        fixture.drain();
        check(results.size() == 2 && snapshots.getLast().getLoading().contains(capability), "旧回调结束新请求");
        directory.close();
        callbacks.getLast().run();
        fixture.drain();
        check(results.size() == 3 && results.getLast() instanceof GameContentResult.Rejected, "关闭后仍然回调");
        check(directory.server("s", "Room", "get|x", 5123, 0, "", 0, 0, false, "").getUnavailableReason() != null,
            "目录中的非直接地址不应进入加入流程");
        directory.refresh(host, () -> {
            if (directory.content(base).getLoading().contains(capability)) throw new IllegalStateException("刷新通知失败");
            return Unit.INSTANCE;
        }, result -> { results.add(result); return Unit.INSTANCE; },
            done -> { throw new AssertionError("加载通知失败后不应启动网络请求"); }, List::of);
        check(results.getLast() instanceof GameContentResult.Rejected failure && "刷新通知失败".equals(failure.getReason())
            && directory.content(base).getLoading().isEmpty(), "加载通知失败后仍占用请求");
    }

    private static void validateSettings() {
        EngineSettings settings = EngineSettings.INSTANCE;
        var ids = settings.getCommon();
        settings.validate(ids, Map.of("showHp", "false", "scrollSpeed", "1.5", "masterVolume", "0", "aiDifficulty", "-2"));
        for (var invalid : List.of(Map.of("renderVsync", "true"), Map.of("sendReports", "true"),
                Map.of("showHp", "1"), Map.of("scrollSpeed", "Infinity"), Map.of("aiDifficulty", "4"),
                Map.of("masterVolume", "NaN"), Map.of("musicVolume", "1.01"))) {
            try {
                settings.validate(ids, invalid);
                throw new AssertionError("接受了无效的通用设置 " + invalid);
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage().contains(invalid.keySet().iterator().next()), "错误未标明设置名");
            }
        }
    }

    private static void keyNamesRoundTrip() throws Exception {
        var previous = ac.b;
        try {
            ac.b = DesktopKeyboard.INSTANCE;
            check(SlickToAndroidKeycodes.a("CTRL_LEFT") == DesktopKeyboard.INSTANCE.engineCode(Input.Keys.CONTROL_LEFT)
                    && SlickToAndroidKeycodes.a("CTRL_RIGHT") == DesktopKeyboard.INSTANCE.engineCode(Input.Keys.CONTROL_RIGHT)
                    && Input.Keys.W == DesktopKeyboard.INSTANCE.engineCode(Input.Keys.W), "对局键码与原版不一致");
            for (int code = 1; code <= android.view.KeyEvent.a(); code++) {
                String name = ac.b.c(code, 0);
                check(code == SlickToAndroidKeycodes.a(name), "原版无法回读 " + code + " / " + name);
            }
            for (String name : List.of("UNKNOWN", "WAKEUP")) {
                try {
                    DesktopKeyboard.INSTANCE.bindingCode(name);
                    throw new AssertionError("接受了引擎范围外的按键 " + name);
                } catch (IllegalArgumentException expected) {
                    check(expected.getMessage().contains(name), "未报告无效按键名");
                }
            }
            checkSavedKeys();
        } finally {
            ac.b = previous;
        }
    }

    private static void checkSavedKeys() throws Exception {
        var controller = new ac();
        var button = controller.a("Test binding");
        button.a(Input.Keys.W, 0, 1, true);
        button.a(0, 1, 0, true);
        check("ctrl+w,CLEARED".equalsIgnoreCase(controller.a(button)), "原版配置写入了 " + controller.a(button));
        for (int code : new int[]{Input.Keys.A, Input.Keys.COMMA, Input.Keys.PERIOD, Input.Keys.SLASH,
                Input.Keys.BACKSLASH, Input.Keys.LEFT_BRACKET, Input.Keys.RIGHT_BRACKET, Input.Keys.APOSTROPHE,
                Input.Keys.GRAVE, Input.Keys.SEMICOLON, Input.Keys.MINUS, Input.Keys.EQUALS, Input.Keys.PLUS,
                Input.Keys.NUMPAD_0, Input.Keys.NUMPAD_1, Input.Keys.NUMPAD_9, Input.Keys.END,
                Input.Keys.PRINT_SCREEN, Input.Keys.PAUSE, Input.Keys.AT, Input.Keys.NUM_LOCK, Input.Keys.NUMPAD_ADD,
                Input.Keys.NUMPAD_DIVIDE, Input.Keys.NUMPAD_MULTIPLY, Input.Keys.NUMPAD_SUBTRACT, Input.Keys.NUMPAD_DOT,
                Input.Keys.NUMPAD_COMMA, Input.Keys.NUMPAD_ENTER, Input.Keys.NUMPAD_EQUALS,
                Input.Keys.NUMPAD_LEFT_PAREN, Input.Keys.NUMPAD_RIGHT_PAREN}) {
            String name = GameUiKeyBinding.INSTANCE.keyName(code);
            check(code == DesktopKeyboard.INSTANCE.bindingCode(name), "原版未还原按键 " + code + " / " + name);
            button.a(code, 0, 7, true);
            String saved = controller.a(button);
            var expected = button.a(0);
            button.a(Input.Keys.W, 0, 0, true);
            button.a(Input.Keys.W, 1, 0, true);
            controller.a(button.e(), saved);
            check(expected.a(button.a(0)) && button.a(1).d(), "原版按键配置回读失败 " + name + " / " + saved);
        }
        check(GameUiKeyBinding.INSTANCE.keyName(Input.Keys.UNKNOWN) == null, "未知键不能作为按键名保存");
    }

    private static final class Storage implements PluginStorage {
        final Map<String, String> saved = new HashMap<>();
        boolean failOnce;
        public String read(String key) { return saved.get(key); }
        public void write(Map<String, String> values) {
            saved.putAll(values);
            if (failOnce) {
                failOnce = false;
                throw new IllegalStateException("storage failed");
            }
        }
    }

    private static void reportingRequiresHostConsent() {
        var storage = new Storage();
        storage.saved.put("sendReports", "true");
        var reporting = new CrashReporting(storage);
        check("false".equals(reporting.getSetting().getValue()), "沿用了原版默认同意值");
        var calls = new ArrayList<String>();
        Function1<Map<String, String>, SettingsTransaction> engine = values -> {
            check(Map.of("showFps", "true").equals(values), "上报设置进入了原版引擎");
            return new SettingsTransaction() {
                public void commit() { calls.add("commit"); }
                public void rollback() { calls.add("rollback"); }
                public void close() { calls.add("close"); }
            };
        };
        var settings = Map.of("showFps", "true", "sendReports", "true");
        storage.failOnce = true;
        try (var transaction = reporting.prepare(settings, engine)) {
            try {
                transaction.commit();
                throw new AssertionError("存储错误被忽略");
            } catch (IllegalStateException expected) {
                check("storage failed".equals(expected.getMessage()), "存储错误丢失");
                transaction.rollback();
            }
        }
        check(List.of("commit", "rollback", "close").equals(calls), "引擎事务未正确回滚");
        check("false".equals(new CrashReporting(storage).getSetting().getValue()), "写入失败仍记录了同意");
        try (var transaction = reporting.prepare(settings, engine)) { transaction.commit(); }
        check("true".equals(new CrashReporting(storage).getSetting().getValue()), "未保存宿主选择");
        check("true".equals(storage.read("sendReports")), "覆盖了原版设置");
    }

    private static void callbackStaysWithOriginalApplication() throws Exception {
        List<Runnable> original = new ArrayList<>();
        List<Runnable> replacement = new ArrayList<>();
        DesktopGameApplication host = new DesktopGameApplication();
        set(host, "application", application(original, false));
        Application previous = Gdx.app;
        try {
            Gdx.app = application(replacement, false);
            AtomicInteger calls = new AtomicInteger();
            host.post(calls::incrementAndGet);
            check(original.size() == 1 && replacement.isEmpty(), "投递逃逸到其他宿主");
            original.remove(0).run();
            check(calls.get() == 1, "有效回调未执行");
            host.post(calls::incrementAndGet);
            set(host, "disposed", true);
            original.remove(0).run();
            host.post(calls::incrementAndGet);
            check(calls.get() == 1 && original.isEmpty(), "销毁后仍执行或排队回调");
        } finally {
            Gdx.app = previous;
        }
    }

    private static void cancellationClosesSocketWhenCallbackFails() throws Exception {
        DesktopGameClient client = bareClient();
        Socket socket = new Socket();
        set(client, "pendingSocket", socket);
        set(client, "joinGeneration", 7L);
        AtomicInteger calls = new AtomicInteger();
        set(client, "joinCompletion", (Function1<CommandResult, Unit>) result -> {
            calls.incrementAndGet();
            throw new IllegalStateException("completion failed");
        });
        var finish = DesktopGameClient.class.getDeclaredMethod("finishJoin", CommandResult.class);
        finish.setAccessible(true);
        try {
            finish.invoke(client, new CommandResult.Rejected("cancelled"));
            throw new AssertionError("回调失败未保留");
        } catch (InvocationTargetException expected) {
            check(expected.getCause() instanceof IllegalStateException, "错误类型丢失");
        }
        check(socket.isClosed(), "GL 队列未推进时 socket 未关闭");
        check(get(client, "pendingSocket") == null, "已关闭 socket 仍被持有");
        check((Long) get(client, "joinGeneration") == 8L, "旧代连接未失效");
        check(get(client, "joinCompletion") == null && calls.get() == 1, "完成回调未清除");
    }

    private static void cleanupContinuesAfterInputAndClientFailures() throws Exception {
        DesktopGameApplication host = new DesktopGameApplication();
        DesktopGameClient client = bareClient();
        Socket socket = new Socket();
        set(client, "pendingSocket", socket);
        CopyOnWriteArrayList<Object> listeners = new CopyOnWriteArrayList<>();
        listeners.add(new Object());
        set(client, "listeners", listeners);
        set(host, "application", application(new ArrayList<>(), true));
        set(host, "client", client);
        try {
            host.dispose();
            throw new AssertionError("输入资源释放失败未报告");
        } catch (IllegalStateException expected) {
            check("input cleanup failed".equals(expected.getMessage()), "首个清理错误丢失");
            check(expected.getSuppressed().length > 0, "客户端清理错误未聚合");
        }
        check((Boolean) get(client, "closed"), "输入清理异常中断客户端关闭");
        check(socket.isClosed() && listeners.isEmpty(), "客户端异常中断剩余清理");
        host.dispose();
        client.close();
    }

    private static DesktopGameClient bareClient() throws Exception {
        // 构造完整引擎需要 GL 和素材；仅注入关闭入口所需状态，不替换生产方法。
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        DesktopGameClient client = (DesktopGameClient) ((Unsafe) field.get(null))
            .allocateInstance(DesktopGameClient.class);
        set(client, "connectionLock", new Object());
        set(client, "directory", new ServerDirectory());
        set(client, "listeners", new CopyOnWriteArrayList<>());
        return client;
    }

    private static void disconnectBeforeRegistration() throws Exception {
        var fixture = new CallbackFixture();
        Object peer = fixture.startSession();
        fixture.finishSession();
        // 房主没有出站连接。访客未通过密码校验时，原版断线通知没有玩家名。
        fixture.disconnect(peer, null);
        check(fixture.queue.isEmpty(), "未注册访客离开时不应中断房主");
        Object current = fixture.startSession();
        fixture.disconnect(current, null);
        fixture.disconnect(current, null);
        fixture.drain();
        check(fixture.completions.get() == 2 && get(fixture.client, "activeSocket") == null &&
            new CommandResult.Rejected("服务器断开连接").equals(fixture.lastResult),
            "握手期间断线应只拒绝一次并释放连接");
    }

    private static void lobbyCallbacksRespectOriginalSemantics() throws Exception {
        var fixture = new CallbackFixture();
        Object peer = fixture.startSession();
        var events = new ArrayList<GameEvent>();
        fixture.client.subscribe(new GameListener() {
            public void onSnapshot(GameSnapshot snapshot) {}
            public void onEvent(GameEvent event) { events.add(event); }
        });
        var callbacks = fixture.callbackType;
        var connection = fixture.connectionType;
        var joined = callbacks.getMethod("c", connection, String.class, String.class);
        joined.invoke(fixture.callback, peer, "玩家", null);
        joined.invoke(fixture.callback, peer, "玩家", "旧名");
        var chat = callbacks.getMethod("a", int.class, String.class, String.class, connection);
        chat.invoke(fixture.callback, -1, null, "游戏开始", null);
        chat.invoke(fixture.callback, 1, "玩家", "就绪", peer);
        callbacks.getMethod("b", connection, String.class, String.class)
            .invoke(fixture.callback, peer, "玩家", "就绪");
        fixture.drain();
        check(List.of(new GameEvent.Chat(-1, "系统", "游戏开始", false),
            new GameEvent.Chat(1, "玩家", "就绪", false)).equals(events),
            "注册信息混入聊天或房主重复收到了玩家消息");
    }

    private static void rejectionStaysWithOriginalConnection() throws Exception {
        CallbackFixture fixture = new CallbackFixture();
        Object original = fixture.startSession();
        fixture.disconnect(original, "旧玩家");
        fixture.finishSession();
        Object replacement = fixture.startSession();
        fixture.drain();
        fixture.disconnect(original, "旧玩家");
        fixture.drain();
        check(fixture.completions.get() == 1, "旧拒绝结束了新连接");
        check(get(fixture.client, "activeSocket") == get(replacement, "d"), "旧拒绝清除了新连接身份");
        fixture.disconnect(replacement, "新玩家");
        fixture.drain();
        check(fixture.completions.get() == 2 && get(fixture.client, "joinCompletion") == null,
            "当前连接拒绝未交付");
        check(new CommandResult.Rejected("服务器断开连接").equals(fixture.lastResult), "不能将玩家名用作断线原因");
    }

    private static void lateCancelKeepsJoinedSession() throws Exception {
        CallbackFixture fixture = new CallbackFixture();
        Object connection = fixture.startSession();
        var finish = DesktopGameClient.class.getDeclaredMethod("finishJoin", CommandResult.class);
        finish.setAccessible(true);
        finish.invoke(fixture.client, CommandResult.Success.INSTANCE);
        var generation = get(fixture.client, "joinGeneration");
        var execute = DesktopGameClient.class.getDeclaredMethod("execute", GameCommand.class);
        execute.setAccessible(true);
        execute.invoke(fixture.client, GameCommand.CancelJoin.INSTANCE);
        check(get(fixture.client, "activeSocket") == get(connection, "d") &&
            generation.equals(get(fixture.client, "joinGeneration")) && fixture.completions.get() == 1,
            "迟到的取消命令断开了已加入的房间");
    }

    private static void queuedPromptStaysWithOriginalConnection() throws Exception {
        CallbackFixture fixture = new CallbackFixture();
        fixture.startSession();
        fixture.prompt(new RecordingPrompt());
        fixture.finishSession();
        fixture.startSession();
        fixture.drain();
        check(fixture.answers.isEmpty(), "旧会话排队的密码框仍显示");
    }

    private static void promptReplyStaysWithOriginalConnection(String answer) throws Exception {
        CallbackFixture fixture = new CallbackFixture();
        fixture.startSession();
        RecordingPrompt original = new RecordingPrompt();
        fixture.prompt(original);
        fixture.drain();
        check(fixture.answers.size() == 1, "有效密码框未显示");
        check(PasswordInput.INSTANCE.isPassword(fixture.title), "密码请求未启用掩码");
        // 答复已经排队后再换会话，执行时仍须校验，不能只在输入监听器中检查。
        fixture.answers.remove(0).invoke(answer);
        fixture.finishSession();
        fixture.startSession();
        fixture.drain();
        check(original.calls == 0, "旧密码答复或取消作用到了新会话");

        RecordingPrompt current = new RecordingPrompt();
        fixture.promptType.getField("d").setBoolean(current.delegate, true);
        fixture.promptType.getField("b").set(current.delegate, "请选择阵营");
        fixture.prompt(current);
        fixture.drain();
        check("请选择阵营".equals(fixture.title) && !PasswordInput.INSTANCE.isPassword(fixture.title), "服务器提问应保留原文");
        fixture.answers.remove(0).invoke(answer);
        fixture.drain();
        check(current.calls == 1 && java.util.Objects.equals(answer, current.answer),
            "当前会话密码答复或取消未交付");
    }

    private static final IdentityHashMap<Object, RecordingPrompt> prompts = new IdentityHashMap<>();
    private static final class RecordingPrompt {
        final Object delegate;
        int calls;
        String answer;
        RecordingPrompt() throws Exception {
            delegate = promptClass().getConstructor().newInstance();
            prompts.put(delegate, this);
        }
    }

    public static void recordPrompt(Object prompt, String answer) {
        RecordingPrompt recording = prompts.get(prompt);
        recording.calls++;
        recording.answer = answer;
    }

    private static Class<?> recordingPromptClass;
    private static Class<?> promptClass() throws Exception {
        if (recordingPromptClass != null) return recordingPromptClass;
        // 原版同时有 j 类与 j 包，javac 无法引用 ae；仅动态生成记录答复的测试替身。
        ClassDesc parent = ClassDesc.of("com.corrodinggames.rts.gameFramework.j.ae");
        ClassDesc self = ClassDesc.of("DesktopLifecycleTest");
        ClassDesc voidType = ClassDesc.ofDescriptor("V");
        ClassDesc stringType = ClassDesc.of("java.lang.String");
        MethodTypeDesc empty = MethodTypeDesc.of(voidType);
        MethodTypeDesc record = MethodTypeDesc.of(voidType, ClassDesc.of("java.lang.Object"), stringType);
        byte[] bytes = ClassFile.of().build(ClassDesc.of("DesktopRecordingPrompt"), builder -> builder
            .withFlags(ClassFile.ACC_PUBLIC).withSuperclass(parent)
            .withMethodBody("<init>", empty, ClassFile.ACC_PUBLIC, code ->
                code.aload(0).invokespecial(parent, "<init>", empty).return_())
            .withMethodBody("a", MethodTypeDesc.of(voidType, stringType), ClassFile.ACC_PUBLIC, code ->
                code.aload(0).aload(1).invokestatic(self, "recordPrompt", record).return_())
            .withMethodBody("a", empty, ClassFile.ACC_PUBLIC, code ->
                code.aload(0).aconst_null().invokestatic(self, "recordPrompt", record).return_()));
        return recordingPromptClass = MethodHandles.lookup().defineClass(bytes);
    }

    private static final class CallbackFixture {
        final DesktopGameClient client = bareClient();
        final List<Runnable> queue = new ArrayList<>();
        final List<Function1<String, Unit>> answers = new ArrayList<>();
        String title;
        CommandResult lastResult;
        final AtomicInteger completions = new AtomicInteger();
        final Object callback;
        final Class<?> connectionType = Class.forName("com.corrodinggames.rts.gameFramework.j.c");
        final Class<?> callbackType = Class.forName("com.corrodinggames.rts.gameFramework.j.ac");
        final Class<?> promptType = Class.forName("com.corrodinggames.rts.gameFramework.j.ae");

        @SuppressWarnings("unchecked")
        CallbackFixture() throws Exception {
            Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            Unsafe unsafe = (Unsafe) unsafeField.get(null);
            var engine = (com.corrodinggames.rts.game.i) unsafe.allocateInstance(com.corrodinggames.rts.game.i.class);
            engine.getClass().getField("bX").set(engine,
                unsafe.allocateInstance(Class.forName("com.corrodinggames.rts.gameFramework.j.ad")));
            set(client, "engine", engine);
            set(client, "settingsIds", List.of());
            set(client, "reporting", new CrashReporting(new Storage()));
            set(client, "maps", List.of());
            set(client, "host", Proxy.newProxyInstance(UiHost.class.getClassLoader(), new Class<?>[] {UiHost.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("post")) queue.add((Runnable) args[0]);
                    if (method.getName().equals("requestTextInput")) {
                        title = (String) args[0];
                        answers.add((Function1<String, Unit>) args[2]);
                    }
                    return null;
                }));
            // 调用真实引擎适配回调；仅绕过需要 GL 和素材的宿主构造。
            var constructor = Class.forName(DesktopGameClient.class.getName() + "$1")
                .getDeclaredConstructor(DesktopGameClient.class);
            constructor.setAccessible(true);
            callback = constructor.newInstance(client);
        }

        void disconnect(Object connection, String playerName) throws Exception {
            callbackType.getMethod("b", connectionType, String.class).invoke(callback, connection, playerName);
        }

        void prompt(RecordingPrompt prompt) throws Exception {
            callbackType.getMethod("a", promptType).invoke(callback, prompt.delegate);
        }

        Object startSession() throws Exception {
            Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            Object connection = ((Unsafe) unsafeField.get(null)).allocateInstance(connectionType);
            Socket socket = new Socket();
            set(connection, "d", socket);
            set(client, "activeSocket", socket);
            set(client, "joinGeneration", (Long) get(client, "joinGeneration") + 1);
            set(client, "joinDeadline", Long.MAX_VALUE);
            set(client, "joinCompletion", (Function1<CommandResult, Unit>) result -> {
                lastResult = result;
                completions.incrementAndGet(); return Unit.INSTANCE;
            });
            return connection;
        }

        void finishSession() throws Exception {
            var finish = DesktopGameClient.class.getDeclaredMethod("finishJoin", CommandResult.class);
            finish.setAccessible(true);
            finish.invoke(client, new CommandResult.Rejected("cancelled"));
        }

        void drain() { while (!queue.isEmpty()) queue.remove(0).run(); }
    }

    private static Application application(List<Runnable> queue, boolean failCleanup) {
        Input input = (Input) Proxy.newProxyInstance(Input.class.getClassLoader(), new Class<?>[] {Input.class},
            (proxy, method, args) -> {
                if (failCleanup && method.getName().equals("setInputProcessor")) {
                    throw new IllegalStateException("input cleanup failed");
                }
                return null;
            });
        return (Application) Proxy.newProxyInstance(Application.class.getClassLoader(),
            new Class<?>[] {Application.class}, (proxy, method, args) -> {
                if (method.getName().equals("postRunnable")) queue.add((Runnable) args[0]);
                if (method.getName().equals("getInput")) return input;
                return null;
            });
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
