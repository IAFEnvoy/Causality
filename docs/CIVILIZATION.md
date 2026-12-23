# 连续前史与世界对象

## 复现一条时间线

Test Client → 新世界 → 时间线：十万年文明演化。种子 `42`，允许命令。测试数据只在 testMod 和样例 ZIP 内。使用普通客户端时，建档前启用 ZIP。新类型与词池纳入内容指纹，不要覆盖旧存档的绑定配置。

```mcfunction
/causality time
/causality objects
/causality objects 10
/causality trace 5
/causality export
/causality skip 10000y
```

等进度条结束再导出。用 `@10` 查对象 10 的参与记录，`#5` 查事件 5，或搜「霜崖会战」。这场战争发生在十万年前的第 250 年，白武盟灭宁武盟。对象查询需要游戏管理员权限，导出和跳时需要 COMMANDS_ADMIN。`/causality signal example:disaster` 可以人为干预；这是一次真实事件，不是预览。`/causality book` 可查看史书目录。

## 数据包契约

入口：[profile](../src/test-mod/datapack/data/example/causality/profile/civilization.json) · [前史](../src/test-mod/datapack/data/example/causality/history/civilization.json) · [对象](../src/test-mod/datapack/data/example/causality/object_type/realm.json) · [世界演算](../src/test-mod/datapack/data/example/causality/event/ages.json) · [外交](../src/test-mod/datapack/data/example/causality/event/politics.json) · [发展](../src/test-mod/datapack/data/example/causality/event/development.json) · [分裂](../src/test-mod/datapack/data/example/causality/event/succession.json) · [词池](../src/test-mod/datapack/data/example/saturn/name_pool/wars.json)。词池使用 Saturn 动态注册表；其他定义位于 `data/<namespace>/causality/<注册表>/<路径>.json`。

### 开局之前

`history.simulation: {"duration":"100000y"}` 为可选项。不写时保留旧章节模式。连续模式允许 `chapters: []`，章节不得早于历史起点。起点发一次 `causality:history_start`，此后按 T0 对齐的整周期触发，截止 T0（含）。同刻顺序：到期预约按键名、订阅的 world_tick、every 从短到长、章节按 ID，最后才是 T0 的 world_ready。运行时不会再次处理 T0。前史没有玩家、区块采样和在线实体动作；前史产生的未来预约照常保留。Jupiter 的 `scheduler.historyLimit` 默认 500000，限制前史时间点和记录数，超限失败而不是截断世界。编史写入临时账本，成功后一次替换；不要把逐 Tick 的规则用于十万年历史。

### 逻辑对象

profile 的 `objects` 列出 object_type，`name_pools` 列出对象和事件使用的 name_pool。对象类型配置 names、初始整数 facts、活跃数 limit、抽象 regions 和可选 growth。ID 在单个账本内递增，名称在该账本历史中去重，退场后不回收。抽象地区只是数据包标签，不生成建筑、实体或区块。派生对象保存创建者 parent。关系为同类型之间的双向单值关系；退场后对方保留历史关系，查询现存关系时需过滤已退场目标。

- `scope: {"kind":"object","type":"example:realm","select":"pair"}`。`one` 抽一个，`pair` 抽两个不同活跃对象，`all` 取该规则开始时的活跃集合。选择使用种子、规则、逻辑刻和事件序号。对象预约会固定主对象，若其已退场则忽略。普通 emit 重新按接收规则选取。普通规则 facts 按事件定义 ID 和对象隔离；对象 stat 按对象存储，可跨规则定义共享。
- 条件：`{"capacity":"example:realm"}`、`{"stat":["power","ge",40]}`（lt/le/gt/ge/eq/ne）、`{"relation":"ally"}`。`none` 表示没有关系。
- 效果：`{"spawn":["example:realm",1]}`、`{"stat_add":["wealth",50]}`、`{"stat_set":["power",0]}`、`{"target_add":["power",5]}`、`{"relate":"ally"}`、`{"retire":"target"}`。`relate:none` 解除关系。上限只约束生成，不会取消其余效果；生成史书用 capacity 保护。`retire` 后不要继续写该对象。
- `growth: {"wealth":["1y",2,4500,"example:surplus"]}`：每满一年增加 2，按出生时刻对齐，不丢半个周期。跨过 4500 时向该对象发信号，必须有订阅。动作改变属性后重新预估，退场取消。只写前两项则查询时直接计算，不创建预约。每个属性一个增长方向阈值；非线性、随机、任意组合条件仍需显式 every/预约。数值必须在 32 位有符号范围内。不能将任意有副作用规则自动合并。
- Saturn 词池用 `slots`、`patterns` 定义词条组合。事件 `event_name` 是独立对象，`pool` 引用词池，`patterns` 可选，模板支持 `{stem}`、`{region}`、`{self}`、`{target}`、`{era}`。chronicle 可用 `{event}`、`{created}`、`{region}`、`{self}`、`{target}`、`{era}`。历法 `reform.names` 直接引用同一注册表，改元使用 Saturn 词池，不执行事件上下文替换。
- `level`：`none` 不写效果详情，保留依赖骨架；`summary` 汇总线性增长和本次变更；`normal` 默认；`major`、`legendary` 用于筛选。史书仅由显式 chronicle 或章节发布。查看器筛选会隐藏其他节点，追溯完整依赖请恢复全部记录。并非删除内部节点节省空间。
- 服务端主线程只读入口 `new WorldHistory()`，提供 objects、object、history、causes、trace。`history(id,beforeExclusive,limit)` 倒序查询，最多 512 条，按日志块扫描，不适合每帧轮询。`WorldObject` 是不可变快照；旧快照不会自动刷新。

## 基准与边界

`./gradlew --offline build runGameTestServer`，日志搜索 `Civilization history=`。本地 Seed 42 一轮，十二个初始势力、活跃上限 24、250 年一次局势判定、每个势力有财富阈值。前史十万年 2502 条已发生记录，累计 118 个势力、24 个存续、27 次纪元建立或更替。编史 74 ms，T0 账本压缩 NBT 107136 字节，内存快照恢复 232 µs，续推一万年累计调度 3 ms。不是磁盘恢复、真实等待时长、游戏加载时间或整服 MSPT。该基准不代表上千活跃对象或按日模拟。动态对象事务仍在服务端线程按顺序提交，超大 all 选择受事务步数限制。

GameTest 检查同 Seed 重放、不同 Seed、分支隔离、过期对象冻结、阈值前后一刻、跨 T0 信使、预约重建、直接因果 ID 与分段跳时一致性。未接入第三方联动，不代表实际跨模组回档已验证。
