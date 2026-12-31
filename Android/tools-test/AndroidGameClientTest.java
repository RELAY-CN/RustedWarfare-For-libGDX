import java.io.IOException;
import java.lang.reflect.Field;
import java.net.Socket;
import java.util.ArrayList;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import android.view.KeyEvent;
import com.badlogic.gdx.Input;
import kim.der.relaycn.rwframework.ui.CommandResult;
import kim.der.relaycn.rwframework.ui.GameEvent;
import com.corrodinggames.rts.gameFramework.j.RoomChat;
import kim.der.relaycn.rwgdx.host.AndroidGameClient;
import kim.der.relaycn.rwgdx.host.AndroidGameView;
import kim.der.relaycn.rwgdx.plugin.HostResources;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
import sun.misc.Unsafe;
import static kim.der.relaycn.rwgdx.host.AndroidGameApplicationKt.engineKeyCodeForAndroid;

/** 绕过需要设备的构造过程，直接验证生产关闭入口在多项清理失败后仍释放会话。 */
public final class AndroidGameClientTest {
    public static void main(String[] args) throws Exception {
        for (boolean failSocket : new boolean[] {false, true}) {
            cleanupContinuesAfterFailures(failSocket);
        }
        repeatedFailureStillReleasesRemainingResources();
        touchSnapshotPreservesTapAndMultitouch();
        backKeyUsesEscapeOnlyAtEngineBoundary();
        roomChatFollowsEngineQueue();
        System.out.println("PASS: Android client cleanup, touch input, key mapping and room chat");
    }

    private static void backKeyUsesEscapeOnlyAtEngineBoundary() {
        check(KeyEvent.KEYCODE_ESCAPE == engineKeyCodeForAndroid(Input.Keys.BACK), "Back 未映射到引擎 Escape");
        check(Input.Keys.SPACE == engineKeyCodeForAndroid(Input.Keys.SPACE), "普通按键被意外重映射");
    }

    private static void roomChatFollowsEngineQueue() {
        var log = new com.corrodinggames.rts.gameFramework.j.a();
        var chat = new RoomChat();
        var events = new ArrayList<GameEvent.Chat>();
        Function1<GameEvent.Chat, Unit> append = event -> { events.add(event); return Unit.INSTANCE; };
        log.a(-1, null, "开始", null);
        log.a(2, "A:B", "第一行\n第二行", null);
        chat.poll(log, append);
        chat.poll(log, append);
        check(events.size() == 2 && new GameEvent.Chat(-1, "系统", "开始", false).equals(events.get(0))
            && new GameEvent.Chat(2, "A:B", "第一行\n第二行", false).equals(events.get(1)), "聊天顺序、发送者或消息内容丢失");
        // 原版队列最多保留 45 条，满时连续相同的消息也要各交付一次。
        for (int i = 0; i < 50; i++) {
            log.a(2, "玩家", "收到", null);
            chat.poll(log, append);
        }
        check(events.size() == 52, "聊天滚动时丢失新消息或重放了旧记录");
        for (int i = 0; i < 48; i++) log.a(1, "新房间", String.valueOf(i), null);
        chat.poll(log, append);
        check(events.size() == 97 && "3".equals(events.get(52).getMessage()), "游标被淘汰后应继续读取现有队列");
    }

    private static void touchSnapshotPreservesTapAndMultitouch() {
        var view = new AndroidGameView(() -> Unit.INSTANCE, () -> null);
        var touch = view.getCurrTouchPoint();
        view.pointer(5, 60, 80, true);
        check(touch.n && touch.p && touch.q == 1 && touch.b[0] == 60, "触屏按下状态丢失");
        view.pointer(8, 140, 90, true);
        check(touch.q == 2 && touch.b[1] == 140, "第二个触点丢失");
        view.pointer(5, 61, 80, false);
        check(touch.q == 1 && touch.b[0] == 140, "抬指后未压紧触点");
        view.pointer(8, 142, 95, false);
        check(!touch.n && touch.p && touch.b[0] == 142 && touch.c[0] == 95, "同帧轻触被抹掉或抬指坐标过期");
        view.clearTouches();
        check(!touch.n && !touch.p && touch.a == 0 && touch.q == 0, "暂停后仍有按下状态");
        for (int i = 0; i < touch.b.length; i++) view.pointer(i, i, i, true);
        view.pointer(100, 800, 900, true);
        check(!view.hasPointer(100) && view.hasPointer(0), "已满时不能接收额外触点的拖动");
        view.pointer(100, 800, 900, false);
        view.pointer(0, 50, 51, true);
        check(touch.a == touch.b.length && touch.b[0] == 50, "触点满时应只更新已接受的手指");
        view.onParentWindowFocusChanged(false);
        check(!view.hasPointer(0), "失焦后仍在向引擎传递拖动");
        view.pointer(0, 1, 2, false);
        check(!touch.p && touch.q == 0 && touch.b[0] == 50, "失焦后的抬指不应形成新轻触");
    }

    private static void repeatedFailureStillReleasesRemainingResources() {
        var failure = new IllegalStateException("shared cleanup failure");
        var calls = new AtomicInteger();
        try {
            HostResources.INSTANCE.close(() -> { throw failure; }, () -> { throw failure; },
                    () -> { calls.incrementAndGet(); return Unit.INSTANCE; });
            throw new AssertionError("原始清理错误未报告");
        } catch (IllegalStateException expected) {
            check(expected == failure, "原始清理错误被替换");
        }
        check(calls.get() == 1, "重复异常中断后续释放");
    }

    private static void cleanupContinuesAfterFailures(boolean failSocket) throws Exception {
        Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        AndroidGameClient client = (AndroidGameClient) ((Unsafe) unsafeField.get(null))
                .allocateInstance(AndroidGameClient.class);
        Socket socket = new Socket() {
            @Override public synchronized void close() throws IOException {
                super.close();
                if (failSocket) throw new IOException("socket cleanup failed");
            }
        };
        var listeners = new CopyOnWriteArrayList<>();
        listeners.add(new Object());
        var completions = new AtomicInteger();
        set(client, "connectionLock", new Object());
        set(client, "directory", new kim.der.relaycn.rwgdx.host.ServerDirectory());
        set(client, "pendingSocket", socket);
        set(client, "generation", 7L);
        set(client, "running", true);
        set(client, "paused", true);
        set(client, "listeners", listeners);
        set(client, "joinCompletion", (Function1<CommandResult, Unit>) result -> {
            if (!(result instanceof CommandResult.Rejected)) throw new AssertionError("取消结果丢失");
            completions.incrementAndGet();
            throw new IllegalStateException("completion failed");
        });
        try {
            client.close();
            throw new AssertionError("清理错误未报告");
        } catch (Exception expected) {
            // 引擎边界故意留空；即使断线失败，回调、状态和监听器仍必须完成清理。
            check(expected.getSuppressed().length > 0, "后续清理错误未聚合");
        }
        check(socket.isClosed() && get(client, "pendingSocket") == null, "socket 未释放");
        check(get(client, "joinCompletion") == null && completions.get() == 1, "完成通知未交付或清除");
        check((Long) get(client, "generation") == 8L, "旧连接代数未失效");
        check((Boolean) get(client, "closed") && !(Boolean) get(client, "running")
                && !(Boolean) get(client, "paused"), "关闭状态未完成");
        check(listeners.isEmpty(), "清理异常遗留监听器");
        client.close();
        check(completions.get() == 1, "重复关闭重复通知");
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
