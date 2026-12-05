import java.io.IOException;
import java.lang.reflect.Field;
import java.net.Socket;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import kim.der.relaycn.rwframework.ui.CommandResult;
import kim.der.relaycn.rwgdx.host.AndroidGameClient;
import kim.der.relaycn.rwgdx.plugin.HostResources;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
import sun.misc.Unsafe;

/** 绕过需要设备的构造过程，直接验证生产关闭入口在多项清理失败后仍释放会话。 */
public final class AndroidGameClientTest {
    public static void main(String[] args) throws Exception {
        for (boolean failSocket : new boolean[] {false, true}) {
            cleanupContinuesAfterFailures(failSocket);
        }
        repeatedFailureStillReleasesRemainingResources();
        System.out.println("PASS: 3 Android client/resource cleanup checks");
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
