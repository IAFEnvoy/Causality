# HIST-03 地方历史

在项目根目录运行 `./gradlew.bat regionalHistoryTest`。入口类为
`src/test-mod/standalone/java/com/iafenvoy/causalitytest/RegionalHistoryStandaloneTest.java`。
需要 JDK 25、已缓存的项目依赖和现有 `build/classes/java/main`；脚本不启动 Gradle，
仅编译 RegionalHistory、RegionalPolicy、RegionalEntity 和独立测试类。
输出到 `build/reports/regional-history/result.json`。

## 配置

将同目录 `regional_history.json` 的完整内容放入现有 simulation 定义的
`regional_history` 字段。示例用 tick 缩短验证时间，正式内容可用 `1y`、`3mo` 等历法时长。
示例信号 `example:rise`、`example:ban` 须替换为项目真实全局里程碑信号。

`every` 控制采样间隔，`limit` 为 1..16384；长历史仅保留均匀采样的边界。
`choices` 与 `milestones` 保持原有语义，支持封存时替换 `{era}`。
新增 `entities` 最多 256 个模板，每个模板在一个区域中最多产生一个封存实体：

- `id`：区域内唯一的模板/查询 ID。
- `kind`：`entity`、`ruin`、`inheritance`、`person`。
- `names`：确定性抽签的名字，也支持 `{era}`。
- `lifespan`：正历法时长；`ended` 必须不晚于区域发现时间。
- `requires`：所有指定信号均须在出生时或之前出现，记录最近一次对应主历史事件 ID 为 `causes`。
- `forbids`：任何指定信号若在结束时或之前出现，则不生成该候选；发现之后的信号不会回写封存结果。
- `predecessor`：可选，必须引用配置中更早的模板；前任未生成时后继跳过，后继出生不得早于前任结束。

出生点从符合约束的区域采样条目中抽取。没有候选时跳过，不强行补生。
`ruin` 的 ended 表示本次封存的历史记述区间结束，并不表示物理遗址被移除。
不同区域可以使用相同局部 ID；跨区域引用需同时保存区域 key。
全局约束针对 Ledger 提供的里程碑信号，不读取或修改世界方块、地形或主历史。

## 查询和接入

现有 `WorldHistory.regionalHistory(key)` / `Ledger.regionalHistory(key)` 仍返回
`Optional<RegionalHistory>`。获得区域快照后可用：

```java
region.entities();                    // 全部封存实体
region.entity("old_school");         // Optional<RegionalEntity>
region.entities("ruin");             // 遗址
region.successors("old_school");     // 传承与遗址等后继
region.between(fromTick, toTick);      // 两端包含的历史条目
```

快照和配置均防御性复制集合；旧配置、旧区域存档、原构造器继续兼容。
现有 ObjectStore 使用 RegionalHistory.CODEC，因此新增实体随既有区域存档封存，
不需要修改 Ledger、WorldHistory 或 ObjectStore 接口。
已发现区域保持原快照，不会因配置新增模板或全局历史继续推进而重新生成。
若要迁移旧区域，应另行设计显式迁移接口，本实现不自动重写。

本次独立测试验证纯生成、查询与 Codec 往返；未启动 Minecraft 服务端，通过 Gradle 的 JavaExec 任务执行。
