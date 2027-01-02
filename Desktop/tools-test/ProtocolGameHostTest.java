import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import kim.der.relaycn.rwframework.ui.*;
import kim.der.relaycn.rwgdx.host.ProtocolGameHost;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

/** 直接驱动两端共用的房间状态机，用非方形地图区分迷雾列与行。 */
final class ProtocolGameHostTest extends ProtocolGameHost<Object> {
    private static final String MAP = "maps/skirmish/[p2]Island.tmx";
    private final byte[][] fog = new byte[2][3];
    private final List<Object> removed = new ArrayList<>();
    private final List<Integer> dirty = new ArrayList<>();
    private int loads, unloads;
    private boolean failLoad;

    private ProtocolGameHostTest() {
        super(new GameClient() {
            public GameSnapshot snapshot() {
                return new GameSnapshot(GamePhase.MENU, "Local", null,
                    List.of(new GameMap("maps/mission/intro.tmx", "Intro"), new GameMap(MAP, "Island")), List.of(), false);
            }
            public Subscription subscribe(GameListener listener) { return () -> {}; }
            public void submit(GameCommand command, Function1<? super CommandResult, Unit> completion) {
                completion.invoke(CommandResult.Success.INSTANCE);
            }
        });
    }

    static void run() {
        var host = new ProtocolGameHostTest();
        host.setAuthority(true);
        host.expect(new GameCommand.HostRoom("Host", null, false, false), true);
        host.playerJoined(0, "Host");
        host.expect(GameCommand.StartGame.INSTANCE, false);
        host.playerJoined(1, "Guest");
        host.playerJoined(1, "Guest");
        check(host.snapshot().getRoom().getPlayers().size() == 2, "重连重复分配了玩家");
        var options = host.snapshot().getRoom().getOptions();
        check(options.getMapId().equals(MAP), "默认地图包含战役");
        host.failLoad = true;
        host.expect(GameCommand.StartGame.INSTANCE, false);
        check(host.unloads == 1 && host.snapshot().getPhase() == GamePhase.ROOM, "载图失败后未恢复房间");
        host.failLoad = false;
        host.expect(GameCommand.StartGame.INSTANCE, true);
        check(host.getSimulating(), "房主未取得模拟权限");
        host.expect(new GameCommand.SetPlayerTeam(1, 0, false), false);
        host.expect(GameCommand.ReturnToRoom.INSTANCE, true);
        check(!host.getSimulating() && host.snapshot().getRoom().getCanStart(), "返回房间后不能重新开局");
        host.expect(GameCommand.StartGame.INSTANCE, true);
        host.stopSession();
        host.stopSession();
        check(host.loads == 3 && host.unloads == 3, "房主世界生命周期不对称");

        var guest = new ProtocolGameHostTest();
        guest.setAuthority(false);
        var room = new RoomSnapshot(false, options, List.of(
            new PlayerSnapshot(0, "Host", 0, false, false), new PlayerSnapshot(1, "Guest", 1, true, false)), false);
        guest.receiveRoom(room, GamePhase.ROOM);
        guest.expect(GameCommand.StartGame.INSTANCE, false);
        guest.receiveRoom(room, GamePhase.PLAYING);
        guest.receiveRoom(room, GamePhase.PLAYING);
        check(guest.loads == 1 && !guest.getSimulating(), "重复开局或客户端运行了模拟");
        var tank = new UnitSnapshot(25, "tank", 0, 10, 20, 0, 90, 100, 100, 1);
        byte[] cells = {0, 1, 2, 3, 4, 5};
        guest.receiveFrame(new PlayerFrame(1, 500, new FogSnapshot(2, 3, cells), List.of(tank)));
        var unit = guest.getUnitsById().get(25L);
        check(guest.remoteId(unit) == 25L, "无法反查访客指令中的单位");
        check(Arrays.deepEquals(guest.fog, new byte[][]{{0, 1, 2}, {3, 4, 5}}), "迷雾网格转置");
        guest.dirty.clear();
        guest.receiveFrame(new PlayerFrame(2, 510, new FogSnapshot(2, 3, cells), List.of(tank)));
        check(guest.dirty.isEmpty() && guest.getUnitsById().get(25L) == unit, "相同帧重建了图层或单位");
        cells[4] = 10;
        guest.receiveFrame(new PlayerFrame(3, 525, new FogSnapshot(2, 3, cells), List.of()));
        check(guest.dirty.equals(List.of(4)), "迷雾变化未精确标记");
        check(guest.remoteId(unit) == null && guest.removed.equals(List.of(unit)), "视野消失后仍可选中或发送指令");
        byte[][] light = new byte[2][3], dark = new byte[2][3];
        guest.invalidateFogEdges(0, 2, light, dark);
        byte[][] expected = {{0, 127, 127}, {0, 127, 127}};
        check(Arrays.deepEquals(expected, light) && Arrays.deepEquals(expected, dark), "地图边角的明暗迷雾缓存刷新范围不正确");
        guest.receiveRoom(room, GamePhase.ROOM);
        guest.receiveRoom(room, GamePhase.PLAYING);
        guest.stopSession();
        check(guest.loads == 2 && guest.unloads == 2 && guest.snapshot().getPhase() == GamePhase.MENU, "访客未清理对局");
        System.out.println("PASS: protocol room, reload, replication, visibility and fog");
    }

    private void expect(GameCommand command, boolean success) {
        var results = new ArrayList<CommandResult>();
        submit(command, result -> { results.add(result); return Unit.INSTANCE; });
        check(results.size() == 1 && (results.getFirst() == CommandResult.Success.INSTANCE) == success,
            command + " => " + results);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    protected void loadWorld(RoomSnapshot room) {
        loads++;
        if (failLoad) throw new IllegalStateException("载图失败");
    }
    protected void unloadWorld() { unloads++; }
    protected int getMapWidth() { return 2; }
    protected int getMapHeight() { return 3; }
    protected byte[][] fogColumns(int player) { return fog; }
    protected void applyView(int player, double credits) { check(player == 1, "资金写入了其他玩家"); }
    protected void fogChanged(int x, int y) { dirty.add(x * getMapHeight() + y); }
    protected Object applyUnit(Object previous, UnitSnapshot unit) { return previous == null ? new Object() : previous; }
    protected void removeUnit(Object unit) { removed.add(unit); }
    public int getPort() { return 0; }
    public List<PlayerAction> drainActions() { return List.of(); }
    public List<UnitSnapshot> units() { throw new AssertionError(); }
    public boolean visible(int player, UnitSnapshot unit) { throw new AssertionError(); }
    public double credits(int player) { throw new AssertionError(); }
    public boolean insideMap(float x, float y) { throw new AssertionError(); }
    protected boolean issue(int player, List<?> actors, PlayerAction action, Object target) { throw new AssertionError(); }
}
