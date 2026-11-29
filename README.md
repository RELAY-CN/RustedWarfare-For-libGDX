# Rusted Warfare · LWJGL 3

让 Windows x64 版《铁锈战争》1.15 用 LWJGL 3 和 Java 17 运行。仍然从原来的启动器进游戏，地图、模组和界面都从游戏目录读取。

## 安装

1. 复制一份完整的游戏目录，备份里面的 `game-lib.jar`。
2. 把构建出的 `dist/game-lib.jar` 放进副本，替换同名文件。
3. 从副本启动 `Rusted Warfare - 64.exe`。第一次启动要解压随包的 Java 17，之后会直接使用缓存。

要恢复原版，退出游戏，把备份的 `game-lib.jar` 放回去即可。

## 从源码构建

准备好原版游戏、JDK 和 Gradle。本项目用 JDK 25 和 Gradle 9.2.1 构建，游戏用的 JRE 会在构建时下载。

```powershell
gradle bundleGame "-PoriginalDir=D:/Games/Rusted Warfare"
```

`originalDir` 指向含有原版 `game-lib.jar` 和 `libs/` 的目录。构建成功后，替换包在 `dist/game-lib.jar`。

- 原版文件校验值、离线构建和补丁位置见[构建与补丁](docs/build.md)。
- 测试副本、启动日志和联机检查见[测试与排障](docs/testing.md)。
