# Java-Doc

Desktop-LwJGL3 的 API 文档由仓库根目录的 `Java-Doc` 统一聚合，模块内不再保留独立文档子项目。完整生成命令和输入要求见[根项目 Java-Doc 教程](../../docs/java-doc.md)。

只检查本模块文档时，使用 JDK 25 和 Gradle 9.2.1，从 libGDX 仓库根目录运行：

```shell
gradle :Desktop-LwJGL3:dokkaGenerateHtml -PframeworkLocal "-PoriginalDir=/games/Rusted Warfare"
```

此命令输出到 `Desktop-LwJGL3/build/dokka/html/`；根聚合任务输出到 `Java-Doc/pages/snapshot/`。文档覆盖主源码集，不包含 `bootstrap`、`patcher` 和测试源码集。生成 HTML 只验证源码分析，不代替编译、游戏运行或原生库检查。
