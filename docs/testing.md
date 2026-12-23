# 天衍 · 开发与测试

`src/main` 是发行内容。`src/test-mod` 是测试工作区，不是递归打包目录。各入口从工程根目录运行，使用 Java 25。

|目录（相对 test-mod）|用途|Gradle 入口|
|---|---|---|
|`java`、`resources`、`datapack`|测试模组；教程 ZIP 只取 datapack|`./gradlew.bat runTestClient`、`tutorialZip`|
|`fixtures/atlas`|只在带 Sect 的 GameTest 加载维度 Mixin|`./gradlew.bat runGameTestServer`；不带 Sect 加 `-PwithoutSect`|
|`standalone/java`|普通 Java 主方法回归，不启动游戏|`./gradlew.bat standaloneTest`，也由 `check` 执行|
|`integration/rollback/java`|关档回档专项探针；仅显式启用|准备 `build/rollback-libs` 的依赖后用 `./gradlew.bat -ProllbackProbe runGameTestServer`，勿对正式存档运行|

独立任务：`spatialScheduleTest`（[调度](spatial-schedule.md)）、`eventStoreTest`（账本索引与 Codec）、`regionalHistoryTest`（[地方志](../examples/hist03/README.md)）。旧 Python、PowerShell 入口只转调对应任务，不再扫描全机 Gradle 缓存。`check` 另编译测试模组和维度夹具，检查正式 JAR 隔离，不启动客户端、GameTest 或回档流程。不要用 clean 清除尚需使用的 build/rollback-libs。
