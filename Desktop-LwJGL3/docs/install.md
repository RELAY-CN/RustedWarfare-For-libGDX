# 安装与平台选择


本页适用于 LWJGL3 技术探索的独立桌面包，主线关系见[架构说明](architecture.md)。将构建产物放入游戏目录副本后，游戏继续从原目录读取界面、地图和模组；与同版本原版的联机仍需按[测试流程](testing.md)验证。

## 功能与修复

- **从 LWJGL 2 迁移到 LWJGL 3.4.3。**
<img width="1741" height="754" alt="9675eb6e353e6b832522383160f83633" src="images/lwjgl3.png" />

- **支持 Windows 中文输入法。** 加入房间后，第一次点聊天框就能看到已经选好的汉字，按 Enter 发送。候选窗跟随输入框位置和界面缩放。
<img width="473" height="260" alt="image" src="images/chinese-ime.png" />

- **缩短设置菜单的等待。**
- **调整限帧时机。**
- **修复快速进图时的界面崩溃。**
- **修复离屏纹理和音频回收。**

## 选哪个包

请按[本地构建任务](build.md#选择目标)生成所需平台的包。本地构建文件与 GitHub Actions 下载文件的名称有所不同：

| 游戏平台 | 本地构建文件 | Actions 下载文件 | 游戏使用的 Java |
| --- | --- | --- | --- |
| Windows x64 | `game-lib.jar` | `game-lib-runtime_win-x64.jar` | 随包的 Temurin 17 |
| Windows x64 | `game-lib-system-java.jar` | `game-lib_win-x64.jar` | 系统的 64 位 Java 17 或更高版本 |
| Windows x86 | `game-lib-windows-x86.jar` | 同本地名称 | 系统的 32 位 Java 17 或更高版本 |
| Linux x64 | `game-lib-linux-x64.jar` | 同本地名称 | 系统的 x86-64 Java 17 或更高版本 |

Actions 默认只上传 Windows x64 两个包；手动运行时勾选 `build_all` 才会同时上传 Windows x86 和 Linux x64 包。

## 安装

1. 复制一份完整的游戏目录，备份其中的 `game-lib.jar`。
2. 将选好的 JAR 放进游戏副本，文件名统一改为 `game-lib.jar`。
3. Windows 可以照常用原版 EXE。使用系统 Java 时，也可以在游戏目录中运行下面的命令。Linux 使用同一条命令。

```shell
java -jar game-lib.jar
```

Windows 内置版首次启动会把 Java 解压到 `game-lib.jar` 旁的 `jvm_17/`，需要游戏目录的写权限。系统版沿用运行命令的 Java。如果从原版 EXE 启动系统版，请将对应位数的 Java 配在 `JAVA_HOME` 或 `PATH` 里。要恢复原版，退出游戏后放回备份的 JAR。

## 构建

使用 JDK 25 和 Gradle 9.2.1。在 libGDX 仓库根目录运行下面的命令，默认生成 Windows x64 的两个包，输出到 `Desktop-LwJGL3/build/dist/`。构建用的 1.15 原版 JAR 和桌面原生库已放在 `Desktop-LwJGL3/libs/`。

```powershell
gradle :Desktop-LwJGL3:build
```

构建其他平台和替换依赖的方法见[构建与补丁](build.md)。房间中文输入、原版联机和渲染的检查方法见[测试与排障](testing.md)。
