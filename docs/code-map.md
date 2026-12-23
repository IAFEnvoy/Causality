# Causality 代码地图

主包 `src/main/java/com/iafenvoy/causality/` 只放模组入口 `Causality`。公开 Java 类型已按职责迁移，外部调用方需要更新 import 并重新编译；注册 ID 不变。账本已改为分区存储，不兼容旧版扁平 NBT。

| 改动目标 | 入口 |
| --- | --- |
| 对外查询与扩展 | `api/CausalityTime`、`api/WorldHistory`、`api/RuleApi` |
| Jupiter 配置、数据包注册表 | `config/CausalitySettings`、`registry/CausalityDatapackRegistries` |
| 时间线入口与公共字段 | `data/ProfileDefinition`、`data/DefinitionFields`、`data/DataCodecs` |
| 历法与纪元 | `data/calendar/WorldCalendar`、`CalendarDefinition`；内置算法放在 `data/calendar/builtin/` |
| 事件和史书 | `data/event/` 放事件定义和实例，`data/history/` 放前史、史名和 `BookIndex` |
| 地理与模拟 | `data/world/` 放世界对象、关系、界域与山门；`data/simulation/` 放模拟范围、分级策略和时间流速 |
| 服务端启动、登录、触发器、每刻处理和关闭 | `runtime/engine/ServerRuntime`，跳时进度由同包 `SkipBar` 维护 |
| 内置规则定义 | `data/event/condition`、`data/event/effect`、`data/event/selector`。只描述参数、Codec 和引用，不依赖 `Turn`。外部扩展直接实现 `RuleApi` 对应接口，不加入内置类型列表 |
| 编译及事务 | `runtime/engine/Program` → `Rules` / `ObjectCatalog` → `ConditionCompiler` / `EffectCompiler` → `Turn` / `ObjectTurn`。编译结果捕获包内事务类型，故同包维护 |
| 独立存储 | `runtime/storage/FactStore` 管理事实和来源，`PlayerStore` 管理身份、押金、退款，`Escrow` 处理结算，`TimelineProgress` 管理跳时、时间余数和调度边界 |
| 调度与存储 | `runtime/engine/Ledger`、`Frames`、`Scheduler`；独立采样边界算法在 `runtime/SpatialSchedule`。异步任务不得直接修改账本 |
| 履历、史书与事件图 | `runtime/history/Journal`、`JournalEntry`、`Archive`、`Books`、`GraphExport`；阅读包在 `network/payload/ReadingS2CPayload` |
| 指令 | `command/ServerCommandManager` 统一注册，`command/server/` 按组维护。新增组时同步检查权限与建议补全 |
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

- `registry/CausalityDatapackRegistries` 给天衍各数据包注册表绑定相应定义的 `CODEC`，词池由 Saturn 提供。字段、默认值与范围由 `RecordCodecBuilder` 和 `DataCodecs` 描述；注册表直接保存定义对象。指纹取自 Codec 重新编码、对象键排序后的内容，不保存原始 JSON。`CalendarDefinition.CODEC` 通过 `reform.names` 引用 `Holder<NamePool>`，`WorldCalendar.BASE_CODEC` 在建档时将完整词池写入 NBT。两者共用 `WorldCalendar.Era` 和 `EraReform<T>`，动态改元记录另存。多态表达式在数据包解码时按注册表分派，编译时绑定运行环境。
- `runtime/engine/LedgerSnapshot` 是 SavedData 的持久化结构。`ObjectStore` 管理对象及版本索引，`JournalEntry` 编码单条事件。不要在每次存档时解压全部历史。
- 冻结帧和改元使用有序列表。`JournalRecord` 区分前史章节和运行时事件；每 128 条压成一块，按序号定位，最多缓存四个解压块。未满块的记录放在 `tail`，史书索引放在 `publications`。
- `src/test-mod` 的 `CodecTests` 验证分区账本及损坏日志拒绝、快照隔离、损坏预约、定义往返和非法字段。无需本机存档。

## 扩展历法

- `data/calendar/CalendarSystem` 是无状态算法契约。实现返回同一个已注册的 `MapCodec` 实例，使用 `DeferredRegister` 注册（参见 `CausalityCalendarSystems`）。数据包的 `system.type` 选择实现；不要把日期或运行时状态写入注册表。
- `date(day)` 与 `day(date)` 互逆，历日 0 是 0 年 1 月 1 日；`monthIndex` 对每个连续月份加一，包括闰月。`plusMonths` 和 `plusYears` 接受负数、保持目标月份或年份并处理不存在的日期。应直接计算任意跨度，不逐日迭代。`Epoch` 单独将建档日期映射至 T0。
- `data/calendar/CalendarInterval` 负责以原始锚点求第 n 个边界和反求周期编号，`WorldCalendar` 在民用日期上附加纪元。`data/simulation/TimeScale` 仅影响自然推进。存档的时钟、队列、事件和改元只记录绝对刻，同刻先后由事件序号判定。实现语义改变时请使用新 ID，内容指纹无法识别同一 ID 的 Java 实现变化。
