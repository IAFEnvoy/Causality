# Causality 代码地图

主包 `src/main/java/com/iafenvoy/causality/`。`Causality` 负责模组注册；为避免破坏已有调用，`BookIndex`、`WorldHistory`、`WorldObject`、`CausalityTime`、`WorldCalendar` 等公开类型保留原包名。内部实现已迁移，例如 `Ledger`、`Program` 现在位于 `runtime`，直接依赖它们的开发代码须更新 import。

| 改动目标 | 入口 |
| --- | --- |
| Jupiter 配置、数据包注册表 | `config/Settings`、`registry/CausalityDatapackRegistries` |
| 定义字段、模拟范围、史书、词池 | `data/DefinitionFields`、`Simulation`、`Almanac`、`NamePool` |
| 服务端启动、登录、触发器、每刻处理和关闭 | `runtime/ServerRuntime`。客户端界面不要放在此处 |
| 编译及事务 | `runtime/Program` → `Rules` / `ObjectCatalog` → `Turn` / `ObjectTurn`。编译结果捕获包内事务类型，故同包维护 |
| 调度与存储 | `runtime/Ledger`、`Frames`、`Journal`、`Archive`。地理采样按冻结顺序消费，异步任务不得直接修改账本 |
| 史书、事件导出、跳时进度 | `runtime/Books`、`GraphExport`、`SkipBar`；阅读包在 `network/Reading` |
| 指令 | `command/server/ServerCommandManager` 统一注册，各组独立维护。新增组时同步检查权限与建议补全 |
| 界面与原版注入 | `screen/`、`mixin/`，注入清单在 `src/main/resources/causality.mixins.json` |
| Sect | `compat/sect/SectGeography` 读目录，`SectPublisher` 写快照。只有该包直接引用 Sect 类型，由 `verifyCoreJar` 检查 |
| 确定性抽取 | `util/SeededDraw`。键、排序和随机算法会影响同种子结果 |

## 测试与发行

- `src/test-mod/java/com/iafenvoy/causalitytest/testmod` 注册测试模组，`probe/CausalityTests` 注册探针，断言按事件、历法、历史、调度、导出与 Sect 分文件。Gradle 源集仍为 `testMod`。
- `src/test-mod/datapack` 是可独立打包的示例；`resources` 仅给测试模组。`src/test-mod/fixtures/atlas` 只在含 Sect 的 GameTest 环境加载，不能打进正式包或 Test Client。
- 编译：`./gradlew.bat compileJava compileTestModJava`。测试包资源变更后执行 `./gradlew.bat processTestModResources`。
- 发行与验证：`./gradlew.bat build runGameTestServer`；独立运行：`./gradlew.bat -PwithoutSect runGameTestServer`。客户端另用 `./gradlew.bat runTestClient` 手测。

## 数据编解码

- 跨注册表引用用 `RegistryFixedCodec.create(CausalityResourceKeys.EVENT)` 和 `Holder<T>`，只接受已注册的 ID，不接受内联定义。信号、选择、作者和章节等非注册表名称用 `Identifier.CODEC`。编解码含引用的定义时使用 `lookup.createSerializationContext(JsonOps.INSTANCE)`；不要在解码阶段提前调用 `Holder.value()`。
- 未选中时间线中的注册表引用也必须存在。是否安装 Sect 仍在选用模拟方案时检查。存档历法在写入前展开词池，读取时无需重新查询词池，仍需安装提供该历法的模组。

- `registry/CausalityDatapackRegistries` 给七类数据包注册表分别绑定 `data/*Definition.CODEC` 或 `NamePool.CODEC`。字段、默认值与范围由 `RecordCodecBuilder` 和 `DataCodecs` 描述；注册表直接保存定义对象。指纹取自 Codec 重新编码、对象键排序后的内容，不保存原始 JSON。`CalendarDefinition.CODEC` 通过 `reform.names` 引用 `Holder<NamePool>`，`WorldCalendar.BASE_CODEC` 在建档时将完整词池写入 NBT。两者共用 `WorldCalendar.Era` 和 `EraReform<T>`，动态改元记录另存。条件、动作等多态表达式仍在规则编译阶段解析。
- `runtime/LedgerSnapshot` 是 SavedData 的持久化结构。`ObjectStore` 管理对象及版本索引，`JournalEntry` 编码单条事件。不要在每次存档时解压全部历史。
- v1 冻结帧和改元序列使用数字字符串键，按数值顺序恢复。动态事务键、身份和压缩日志块仍保留在扁平 NBT 中；新增根字段时同步更新 `LedgerSnapshot.FIELDS` 的排除集合，防止旧值覆盖新值。
- `src/test-mod` 的 `CodecTests` 验证 v1 样例、快照隔离、损坏预约、定义往返和非法字段。无需本机存档。

## 扩展历法

- `calendar/CalendarSystem` 是无状态算法契约。实现返回同一个已注册的 `MapCodec` 实例，在 `RegisterEvent` 调用 `event.register(CausalityResourceKeys.CALENDAR_SYSTEM, entries -> entries.register(id, MyCalendar.CODEC))`。数据包的 `system.type` 选择实现；不要把日期或运行时状态写入注册表。
- `date(day)` 与 `day(date)` 互逆，历日 0 是 0 年 1 月 1 日；`monthIndex` 对每个连续月份加一，包括闰月。`plusMonths` 和 `plusYears` 接受负数、保持目标月份或年份并处理不存在的日期。应直接计算任意跨度，不逐日迭代。`Epoch` 单独将建档日期映射至 T0。
- `calendar/CalendarInterval` 负责以原始锚点求第 n 个边界和反求周期编号，`WorldCalendar` 在民用日期上附加纪元。`data/TimeScale` 仅影响自然推进。存档的时钟、队列、事件和改元只记录绝对刻，同刻先后由事件序号判定。实现语义改变时请使用新 ID，内容指纹无法识别同一 ID 的 Java 实现变化。
