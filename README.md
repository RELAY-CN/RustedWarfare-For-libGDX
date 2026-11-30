# Rusted Warfare · LWJGL 3 (Only PC)

把《铁锈战争》1.15 桌面版的窗口、输入、OpenGL 和音频接到 LWJGL 3。安装只需换一个 `game-lib.jar`，游戏继续从原目录读取界面、地图和模组，可以与同版本的原版联机。

## 功能与修复

- **从 LWJGL 2 迁移到 LWJGL 3.4.3。**  
<img width="1741" height="754" alt="9675eb6e353e6b832522383160f83633" src="https://github.com/user-attachments/assets/f5b4aa47-1a5d-4716-992f-65647adff1a3" />

- **支持 Windows 中文输入法。** 加入房间后，第一次点聊天框就能看到已经选好的汉字，按 Enter 发送。候选窗跟随输入框位置和界面缩放。
<img width="473" height="260" alt="image" src="https://github.com/user-attachments/assets/0bce925c-31a9-47ad-85e1-24e6b9a43cbb" />

- **缩短设置菜单的等待。** 
- **调整限帧时机。**  
- **修复快速进图时的界面崩溃。**  
- **修复离屏纹理和音频回收。**  

## 选哪个包

在 GitHub Actions 构建记录的 **Artifacts** 中按平台下载。

| 游戏平台 | 下载文件 | 游戏使用的 Java |
| --- | --- | --- |
| Windows x64 | `game-lib-runtime_win-x64.jar` | 随包的 Temurin 17 |
| Windows x64 | `game-lib_win-x64.jar` | 系统的 64 位 Java 17 或更高版本 |
| Windows x86 | `game-lib-windows-x86.jar` | 系统的 32 位 Java 17 或更高版本 |
| Linux x64 | `game-lib-linux-x64.jar` | 系统的 x86-64 Java 17 或更高版本 |

Linux x86 留有构建入口。已知的 1.15 Linux 发行包只有 64 位 Rocket，LWJGL 3.4.3 也没有发布 Linux i386 原生库，现阶段没有可用的 32 位 Linux 包。

## 安装

1. 复制一份完整的游戏目录，备份其中的 `game-lib.jar`。
2. 将选好的 JAR 放进游戏副本，文件名统一改为 `game-lib.jar`。
3. Windows 可以照常用原版 EXE。使用系统 Java 时，也可以在游戏目录中运行下面的命令。Linux 使用同一条命令。

```shell
java -jar game-lib.jar
```

Windows 内置版首次启动会把 Java 解压到 `game-lib.jar` 旁的 `jvm_17/`，需要游戏目录的写权限。系统版沿用运行命令的 Java。如果从原版 EXE 启动系统版，请将对应位数的 Java 配在 `JAVA_HOME` 或 `PATH` 里。要恢复原版，退出游戏后放回备份的 JAR。

## 构建

使用 JDK 25 和 Gradle 9.2.1。在仓库根目录运行下面的命令，默认生成 Windows x64 的两个包。构建用的 1.15 原版 JAR 和桌面原生库已放在 `libs/`。

```powershell
gradle build
```

每次推送都会在 GitHub Actions 构建 Windows x64。手动构建其他平台和替换依赖的方法见[构建与补丁](docs/build.md)。房间中文输入、原版联机和渲染的检查方法见[测试与排障](docs/testing.md)。
