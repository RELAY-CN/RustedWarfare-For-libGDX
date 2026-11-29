# 测试与排障

## 在游戏副本中启动

在仓库根目录运行以下命令。Gradle 会构建替换包，并将它和原版素材复制到 `.cache/test-game/`。原版附带的 JVM、存档和录像不会复制过去。

```powershell
gradle copyTestGame "-PoriginalDir=D:/Games/Rusted Warfare"
Push-Location .cache/test-game
java -jar game-lib.jar
Pop-Location
```

直接启动需要本机有可执行的 `java`。窗口打开后应能看到原版主菜单。终端会先打印 `[LWJGL3] ASM-Framework patches active`，创建窗口后再打印 Java 和 GLFW 的实际版本。

如果提示找不到 RML、字体或地图，确认启动时所在目录包含 `assets/` 和 `res/`。若报 `Cannot create OpenGL window`，检查显卡驱动是否提供 OpenGL 2.1 兼容上下文。需要用 Mesa 排查时，把 x64 DLL 的绝对路径传给引导层。

```powershell
java "-Drw.openglLibrary=D:/Mesa/x64/opengl32.dll" -jar game-lib.jar
```

## 验证补丁和原生库

`bundleGame` 会运行单测、检查改写后的 LWJGL 方法与字段，并在内置 Java 17 上校验补丁类。要实测窗口和设备，在仓库根目录单独运行原生测试。

```powershell
gradle nativeSmoke "-PoriginalDir=D:/Games/Rusted Warfare"
```

测试会创建 GLFW 窗口，检查窗口缩放、鼠标坐标、上下文重建、纹理和 FBO 回收，再测试 OpenAL 和音频管道。GLFW 枚举到显示器时还会切换一次独占全屏。运行环境没有音频设备时，可用 OpenAL Soft 的空设备跑资源回收测试。

```powershell
gradle nativeSmoke "-PoriginalDir=D:/Games/Rusted Warfare" "-PtestNullAudio=true" "-PtestOpenGL=D:/Mesa/x64/opengl32.dll"
```

`testNullAudio` 和 `testOpenGL` 只传给这次原生测试。要检查实际声音，用游戏里的音乐和音效试听。

## 中文输入和原版联机

- 打开房间聊天框，切换到中文输入法。输入拼音、翻页选词、按空格提交，再按回车发送。检查候选窗是否跟随输入框，聊天记录里是否只出现一次选中的文字。调整窗口大小或 UI 缩放后再试一次。
- 用改版建房，让原版 1.15 客户端加入。同图开局，给单位下移动命令，检查两端的单位位置和失步、重同步记录。两端应使用相同的地图与模组。
