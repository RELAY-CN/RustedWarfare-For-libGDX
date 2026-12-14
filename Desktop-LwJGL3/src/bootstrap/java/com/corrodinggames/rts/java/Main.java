package com.corrodinggames.rts.java;

import kim.der.relaycn.rwforlwjglc.bootstrap.Launcher;

/** 原版 Windows 启动器按这个类名启动游戏。 */
public final class Main {
    /** 此类只提供原版启动器查找的静态入口。 */
    private Main() {}

    /**
     * 将原版 EXE 的参数原样转交给与可执行 JAR 共用的引导程序。
     *
     * @param args 启动器传入的游戏参数，顺序保持不变
     * @throws Exception 引导程序准备运行环境、启动或等待游戏进程时失败
     * @see Launcher#main(String[])
     */
    public static void main(String[] args) throws Exception {
        Launcher.main(args);
    }
}
