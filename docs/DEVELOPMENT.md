# 天衍（Causality） · 独立核心开发版

> 存档格式变更：时间线按 Codec 编码后的定义计算指纹，历法使用结构化 NBT。不读取旧 JSON 历法；规则已统一为 type 格式。备份存档和原数据包后再升级，详见 [升级与运维](UPGRADE.md)。

Minecraft 26.1.2 · NeoForge 26.1.2.130 · Java 25 · Jupiter 2.4.3 · Saturn 1.6.1。版本号 1.0.0 沿用模板，不表示稳定版。默认方案 `causality:default` 无故事。

[代码地图与验证方式](code-map.md) · [独立回归与联动测试](testing.md)

## 运行与隔离

```powershell
.\gradlew.bat build runGameTestServer
```

- `../build/libs/causality-1.0.0.jar`：正式核心。`verifyCoreJar` 随 `check` 检查测试包名、示例及部分非核心引用。
- `../src/test-mod/java`：独立 `causality_test` 测试模组，仅 Test Client 和 GameTest Server 加载它。`src/test-mod/datapack` 同时供 GameTest 和 `tutorialZip` 使用，ZIP 不含测试代码或模组元数据。
- 在**新测试世界**启用 `../build/distributions/causality-tutorial.zip`，在创建世界的“游戏”页设置列表末尾点击“时间线”切换。`config/causality-server.json` 的 `content.profile` 仅作单人建档默认值及专服新档启动值；界面选择不会写回配置。专服首次启动前将 ZIP 放到世界 `datapacks/`。旧档绑定 ID、内容摘要和兼容性清单；默认只接纳通过结构检查的更新。动态注册表按重开世界处理。

| 方案 | 操作 |
| --- | --- |
| `example:tutorial` | `/causality status` 首次登录为 1，重登不变。 |
| `example:hundred` | 河港十年（百事件）：建档即完成十年演算，每年 1 章、9 个规则事件。水情影响粮食与船税，赈灾开支影响疏浚，积沙影响次年水患。进入世界后直接 `/causality export`。 |
| `example:festival` | 无需 NPC 或参赛玩家。首次登录后 1200 个逻辑刻结算两支队伍，前史影响优势。管理员可在截止前 `/causality signal example:delay` 延期一次或 `example:storm` 停赛。 |
| `example:cup` | `/causality choose example:enter` 报名，`example:leave` 退出。1200 刻不足 4 人延期一次；仍不足取消。满员条件满足后赛三轮，间隔 200 刻，冠军 `/causality choose example:claim` 领一枚金锭。报名免费。`/causality book buy` 花 2 枚普通绿宝石购买当时版本的史书。 |
| `example:paid` | 河港杯收费版本。报名托管 2 枚普通绿宝石，退赛或取消时记入个人退款余额，正式开赛收取。用 `/causality refund` 领取。 |

玩家还可 `/causality name [set <史名>|reset]`、`/causality book`。仅 `choices` 白名单开放给玩家，不向玩家返回隐藏履历。管理员 `/causality validate` 重编当前注册表并显示摘要、时间、履历数及待办；`preview <long种子>` 在临时账本预览前 32 条；`explain <信号>` 试算不交付，不保证扣费成功；`signal <信号>` 实际执行；`trace <序号>` 查看单条记录，按 parent 和读事实的 @版本追溯来源。调试命令只在可信环境执行。

## Test Client

刷新 Gradle 后在 IDE 选择 `Test Client`，或执行 `.\gradlew.bat runTestClient`。默认使用独立目录 `../run-test-client`，启动前构建主模组与测试模组，样例数据包随测试模组加载，不需要重复安装 ZIP。普通 `runClient` 不加载测试模组。

```powershell
.\gradlew.bat runTestClient -PcausalityTestClientUsername=Tester -PcausalityTestClientGameDirectory=run-test-client
```

要试跑赛事，在创建世界时点击“时间线”切换到“河港杯”（`example:cup`）即可，无需修改配置。

## 连续前史与世界对象

选择 **十万年文明演化**（`example:civilization`），再用 `/causality objects` 查看活跃势力，`/causality objects 10` 查询历史对象。详见 [数据包、时间顺序和性能说明](CIVILIZATION.md)。

## 历法、闭关与跳时

在 Test Client 新建世界选择 **闭关推演（历法测试）**。执行 `/causality time` 查询年月日和日内刻。管理员（`COMMANDS_ADMIN`）用 `/causality skip 100y` 推进**全服**时间线，或 `/causality skip cancel` 停在已结算位置。Boss 条按已推进的逻辑时间计进度，不是剩余计算耗时估计；结束后保留 40 个服务端刻。世界和在线玩家不会冻结，原版昼夜、作物、其他模组的计时不会跟着跳时。存档包含目标、起点、流速余数及未完成预约，重载继续。取消不撤销已发生事件，已部分提交的同刻预约仍会结算完。

- 时间线 `calendar` 指向 [历法定义](../src/test-mod/datapack/data/example/causality/calendar/retreat.json)，`simulation` 指向 [模拟定义](../src/test-mod/datapack/data/example/causality/simulation/accelerated.json)。原先平铺的历法参数已移入 `system`、`epoch`，流速移至 `simulation` 注册项的 `time_scale`；请更新数据包并新建测试档。
- 时间戳统一为有符号 `long` 绝对逻辑刻。T0 是后台第 0 年配置日期的零点，前史为负值；纪元和改元只影响显示。默认历法 `{}` 为固定历（24000 刻/日、30 日/月、12 月/年），起点 1 月 1 日。`time_scale` 默认 `{"rate":1,"divisor":1}`，整数余数随账本保存。倍率不参与日期换算。
- [公历测试](../src/test-mod/datapack/data/example/causality/calendar/gregorian.json) 使用 `{"system":{"type":"causality:gregorian","ticks_per_day":20},"epoch":{"month":1,"day":31}}`。采用延伸公历，后台第 0 年为闰年。Test Client 选「公历（月末与闰年测试）」，在 1 月 31 日执行 `/causality skip 1mo` 到 2 月 29 日，再执行一次到 3 月 29 日；以 T0 为锚点的月度事件则落在 3 月 31 日。
- `skip` 和 `schedule` 从请求或触发刻加时长；前史长度与章节 `before` 从 T0 向前减；`every` 从 T0 计算第 n 个边界；成长从对象出生刻计算。目标月没有对应日期时夹到月末，后续周期仍使用原始锚点。`duration(tick, "1y")` 返回从指定刻往后 1 年的刻数，单参数 `duration` 默认从 T0 起算。
- `history.chapters[].before`、`schedule` 的延时、`every`、`skip` 均接受正整数逻辑刻或带单位时长，如 `20t`、`3d`、`6mo`、`1y`。只支持单一单位。`every` 适用于 world 和 object 规则，按 T0 对齐；默认不回算前史，连续模式从历史起点之后的首个整周期边界开始。示例 [炼丹规则](../src/test-mod/datapack/data/example/causality/event/retreat.json)：每月采药，每年消耗十二份药材，三天后开炉。
- 跳过空白区间，到期预约先于 `world_tick`，再按周期从短到长、同周期按完整规则 ID 执行。跳时遵守单刻工作量和软时间预算。跳时跳过新的现场采样，但不跳过已预约的任务；高频周期、空间采样及大量历史记录会增加耗时和存档体积，建议先小范围试跑。
- 其他模组在服务端主线程调用 `CausalityTime.now()`、`date()`、`calendar().at(tick)`。`CausalityTime.skip("1y")` 异步推进并返回目标刻，`skipping()`、`target()`、`cancel()` 查询或停止。调用方负责权限和多人确认。

### 纪元与改元

[山门三纪](../src/test-mod/datapack/data/example/causality/calendar/eras.json) 的 `eras` 按 `start_year` 严格递增，每项包含唯一 `id`、显示名 `name`、起始年 `start_year`。以建档年为 0，前史用负数，按该年一月一日改元。示例：-100 太初元年、-50 承平元年、0 承平51年、2 昭明元年。没有匹配纪元时用初始纪年；自定义起始年请显式声明 `eras`。改元不改变周期、预约和时间戳。

`when: {"type":"causality:era","value":"renewal"}` 按事件实际发生时的纪元过滤，不会主动触发事件。`CausalityTime.date()` 的 `year()` 是后台年，`era()` 为当前纪元（未匹配时可空），`eraYear()` 是纪元年，`toString()` 用于显示。事件图保留 Tick 供对照。测试选择“山门三纪（改元测试）”，执行 `/causality skip 2y` 后查看史书或导出。

### 事件驱动改元

新建 **万古兴替（动态改元）**，执行 `/causality skip 10000y`，导出后搜索“颁历天下”。[历法](../src/test-mod/datapack/data/example/causality/calendar/cycle.json) 的 `"reform": {"names":"example:dynasties"}` 引用[名称池](../src/test-mod/datapack/data/example/saturn/name_pool/dynasties.json)，可选 `min_years` 默认 3000 整年。省略 `reform` 即关闭动态改元，不再支持内联词素。动态年号按词条组合去重，达到重试上限后加编号。命名使用独立随机流，不消耗事件抽签序列。词池属于时间线定义，不依赖 Sect。

[事件](../src/test-mod/datapack/data/example/causality/event/cycle.json) 通过 `{"type":"causality:change_era","value":"dynasty"}` 尝试改元。参数是纪元类别 ID，不是显示名。首次无纪元时可立即建立；此后未满间隔只跳过这个效果，原事件照常提交。成功后派发 `causality:era_changed`，建议在这个信号下写 `{"type":"causality:chronicle","value":"改元{era}。"}`，不要在尝试事件中无条件写。`{"type":"causality:era","value":"dynasty"}` 匹配当前类别。使用纯动态模式时不配置固定 `eras`；若混用，后续固定改元仍按预定年份生效，不受动态冷却限制。改元自该事件序号生效，既往记录不改写。未来日期前的 ≈ 表示以已知纪元推算，实际日期以到期时为准。

样例每 500 年判定一次局势，35% 发生会盟，即使会盟也要满 3000 年才能改元；并非定时改元。前史由章节触发。`/causality signal example:unify` 可人为测试会盟结果。

## 管理员导出事件图

使用拥有 `COMMANDS_ADMIN` 权限的账号执行 `/causality export`，或在服务端控制台执行 `causality export`。导出到服务端工作目录 `causality-exports/`，每次新增 `events-yyyyMMdd-HHmmss.json`（同秒追加序号），共用一份 `viewer.html`。Test Client 默认在 `../run-test-client/causality-exports`。双击网页后拖入 JSON，离线使用，无需安装依赖。专服管理员需要自己复制文件，命令不会将内容发给玩家。请勿公开文件：包括未揭示事件、玩家 UUID、署名与效果。

「卡片 · 自适应」按事件列分配空间，不表示真实时间间隔；「点 · 等比例」按当前页首尾 Tick 线性定位，密集事件只做纵向避让。点击点可查看双时间，使用下方 +/− 以选中事件为中心横向缩放。新导出同时标注历法日期和 Tick，旧文件缺少日期时需重新导出。

这里展示已提交事件而不是所有潜在规则。绿色为触发关系，紫色为读取事实的最后写入者，橙色为尚未执行的预约。搜索 `#5` 定位序号，选定节点后清空搜索或点重置再追溯前因、查看后果。滑块切换卡片和点。每页默认最多 750 个节点，可输入 1–10000，回车生效并定位当前选中事件，跨页通过详情跳转。服务端主线程复制账本快照，后台解压与写盘，同一时刻只允许一份导出。大存档请预留内存。

## 方案翻译

建档按钮与 `/causality status` 共用 `causality.profile.<命名空间>.<路径>`，路径中的 `/` 替换为 `.`。例如 `example:cup` 对应 `causality.profile.example.cup`，`example:story/river` 对应 `causality.profile.example.story.river`。在客户端资源包 `assets/example/lang/zh_cn.json` 写入 `{"causality.profile.example.cup":"河港杯"}` 即可。没有翻译时显示完整 ID，悬停建档按钮也能看到 ID。配置和存档始终写原始 ID。仅安装服务端数据包不会自动加载客户端语言文件。

## 数据包契约

`data/<namespace>/causality/{profile,event,history,simulation,calendar,object_type}/<path>.json`。不再需要 `format`、`revision`，按实际定义计算指纹。以 [完整方案](../src/test-mod/datapack/data/example/causality/profile/cup.json) 和 [赛制](../src/test-mod/datapack/data/example/causality/event/cup.json) 为例。

最小时间线为 `{}`，没有事件、前史和加载提示。`identity` 默认开启，`max_codepoints` 为 16。写入 `history.definition` 即启用史书；连续前史另填 `history.simulation.duration`。`facts` 默认为空，连续前史允许省略 `chapters`。旧档升级见上方说明。

以下基础注册表与下文三个规则注册表供其他模组通过 `DeferredRegister` 按 `CausalityResourceKeys` 注册代码实现，数据包只选择实现 ID。未知 ID 会报错，不会回退到默认值。

| 注册表 | 数据包字段 | 内置值 |
|---|---|---|
| `causality:calendar_system` | calendar 中的 `system.type` | `causality:fixed` 或 `causality:gregorian`，注册 `MapCodec<? extends CalendarSystem>`。 |
| `causality:name_fallback` | profile 中的 `identity.fallback` | 默认 `causality:profile_name`，或 `causality:anonymous`（佚名）。自定义姓名优先；不改 UUID。 |
| `causality:region_provider` | simulation 中的 `provider` | 默认 `causality:dimension`（32 区块方格）、`causality:whole_dimension`（每维度一个区域）、`sect:atlas`（界域）。 |

`RegionProvider.locate` 接收区块坐标，返回稳定的区域键和代表区块；键须避免与其他作用域冲突，代表区块必须映射回同一键。它可能在工作线程执行，不得访问世界。`NameFallback.resolve` 不能依赖在线玩家、系统时间或随机状态。simulation 默认 `sample_ticks=20`、`world_ticks=0`、`local_radius=0`。

- Profile 只展开 `entries` 及显式选择的 `history.definition`、`simulation`、`calendar`、`objects`、`name_pools`。`triggers` 从自定义信号映射至 Saturn Trigger；玩家实体重建时重新订阅。`presentation.loading=causality:history` 在本地世界加载界面尝试显示实际生成进度，短任务可能在一帧内完成。
- `scope.kind`：`world/player/dimension/region/local`。事实按主体和事件 ID 隔离。`region_chunks` 为方格边长，负坐标向下取整。`sample_ticks` 控制活跃采样，`local_radius` 为 0–8 区块，默认仅玩家所在区块；只查已存在区块。`world_ticks=0` 关闭周期信号。远期预约不依赖区块加载。`causality:world_ready` 仅初始化一次；首位玩家登录后开始计时；`player_ready` 每次登录；`world_tick`、`dimension_active`、`region_active`、`local_active` 均用 `causality:` 前缀。
- `facts` 支持布尔、32 位整数、字符串初值。规则用 `on`、`changed`、`every` 三选一，`changed` 仅实际变化时派发。`when` 可省略，支持 `fact/ne/lt/le/gt/ge` 的 `[键,值]`、`all/any/not`、`online`、`member/winner/claimed`、`saturn` 实体条件。
- `then` 依序执行，下面的“操作名:参数”分别表示 `type`（加 `causality:` 前缀）及 `value`：`set/add:[键,值]`，`add_fact:[目标,来源]`，`emit:信号`，`schedule:[名称,正延时,信号]`，`cancel:名称`。同主体同事件同名预约覆盖。`roll:[目标,槽,轮次键,上界]` 范围左闭右开；`rank:[字符串目标,分数键数组]` 同分按键名。空字符串可作专用名单，`join/withdraw/claim` 接名单键，`attendance:[名单,人数键]`，`standings:[名单,轮次键,上界]` 累加 UUID 分数，最多 64 人，同分 UUID 排序。名单不要与普通文本混写。
- `cost` 只接受 Saturn `saturn:resource`，按链合并做精确结算；`saturn` 实体动作在提交后执行，需要在线玩家，不属于可回滚事务。`chronicle` 仅发布作者明确写出的文本，`{name}` 在提交时固化。物品仅携带作者和时段等索引。多作者、分卷、版本及借阅详见 [BOOKS.md](BOOKS.md)。前史 `before` 为 T0 前的刻数，章节按时间与 ID 排序，每章从 `choices` 等概率抽一个并派发可选信号。

- 托管：`{"type":"causality:deposit","key":"entry","amount":2}`、`{"type":"causality:refund","value":"entry"}`、`{"type":"causality:refund_all","value":"entry"}`、`{"type":"causality:collect","value":"entry"}`。名称按事件和主体隔离，限 64 名付款人，只接受普通绿宝石，不与 Saturn 消耗混用。退款可以离线入账；每次领取至多 64，背包容不下的部分留在账本。`collect` 结清托管，不向另一个账户转账。

## 性能和边界

Jupiter `causality-common.json` 控制编史并发、空间采样并发、任务数、预约单位和微秒软预算。工作线程仅处理不可变章节或位置，按确定顺序归并；运行时 128 个位置样本以上才考虑并行，冻结输入可跨帧异步计算，存档恢复时从冻结输入重算，结果稳定归并进入下一逻辑刻预约队列。规则及游戏对象操作仍在主线程。预约按到期时间和稳定键排序，超预算保持逻辑刻不前进，外部通知排队，主动选择需要重试。单链 4096 步上限。快照按 128 条封存一个 NBT 压缩块，读取时缓存最近解压的块。仍是单个 SavedData，保存仍复制完整账本，非磁盘增量写入。

`runGameTestServer` 覆盖首次登录、循环回滚、快照、前史、延期/取消、三轮比赛、模拟玩家领奖、书籍版本、负坐标隔离、远期及突发负载。压力测试仅计 `Ledger.tick`，不代表整个游戏 MSPT。未验证客户端画面、真实多人跨进程存取、进程崩溃下的外部动作交付。不支持任意剧情版本自动迁移、跨存储崩溃原子性。不要用于唯一正式存档。

## Sect 地理联动（可选）

开发环境默认使用 `curse.maven:sect-1839146:10542943`。正式发布不内置 Sect；如安装，最低版本为 1.1。原 `causality:dimension` 方案仍使用方格；只有选择 `sect:atlas` 的方案需要安装 Sect。示例见 [山河舆图](../src/test-mod/datapack/data/example/causality/simulation/atlas.json)。

Test Client 新建世界选「山河舆图（Sect 联动）」。在使用 Sect 生成器的主世界可直接测试；原版主世界请先切旁观模式，执行 `/execute in sect:cultivation run tp @s 0 150 0` 后寻找陆地。管理员使用 `/causality geo` 查看当前位置，`/causality geo sects` 查看界域内宗门及其规划/生成状态。规划信息不作为宗门兴亡事件。

- 每 `sample_ticks` 逻辑刻按玩家所在方块列采样，`local_radius` 为额外区块半径（0–8），邻区只取已加载区块中心。按生成器能力而非维度名识别，不扫描全图。主动跳时不新增玩家采样，已冻结输入先完成。
- `continent`、`domain`、`local` 分别订阅 `causality:continent_active`、`causality:domain_active`、`causality:local_active`；兼容的 `region` 对应界域。缺少实际归属时不生成对应层事件。每帧按层和归属去重，下一逻辑刻提交。
- 采样事件可使用 `theme`、`zone` 条件和 `{continent}`、`{domain}`、`{theme}`、`{zone}` 占位符。名称按 `language` 取值，不用作身份键。普通手动信号不自动查询地理。
- `gradlew runGameTestServer` 仅在测试服务端恢复数据包维度，用真实 Sect 生成器验证地理与快照。`gradlew -PwithoutSect runGameTestServer` 验证无 Sect 运行时。

## 宗门兴亡与山门（可选）

新建「宗门兴亡（Sect 联动）」`example:lineage`，启用结构生成。原「山河舆图」方案不变。`sect:atlas` 的 `sect_type` 指向 profile.objects 中的对象类型，需要连续前史。示例：[事件](../src/test-mod/datapack/data/example/causality/event/lineage.json)、[前史](../src/test-mod/datapack/data/example/causality/history/lineage.json)。

- 启动时通过 `Ledger.bootstrapWorld` 为每个支持的维度查询 (0,0) 所属板块对应的宗门目录；只按宗门自身位置确定真实地理。按稳定键排序，在 `history_start` 前登记。`born` 对初始住持宗门表示进入模拟的时间下界，不是考据出的建宗日期。预览任意种子不能复用当前世界山门，故此方案不支持 `/causality preview`。
- 其他大陆随玩家活动登记，不向已封存的前史补写事件。活动大陆每 24000 逻辑刻最多成功复查一次，时间戳随账本保存。身份键由大陆 ID、结构 ID 和起始区块组成。校正位置、规划变生成只更新物理记录；预测消失不构成灭门证据。达到对象上限时暂缓导入。关闭结构生成或目录为空时不会虚构山门。
- `/causality geo sects` 是当前位置的 Sect 物理目录；`/causality geo sites [all|ruin|succession|virtual|occupied|planned|generated]` 按逻辑归属或物理生成状态筛选账本，默认全部。查废址用 `/causality geo sites ruin`。`Ledger.sects(plan)` 包含历代身份，`Ledger.holdings(plan)` 每址只返回最后一任。`RUIN` 表示末任已灭且无人承继，并不代表区块内已有残垣。`SUCCESSION` 为新宗门接掌，`OCCUPIED` 为原宗门仍存，`VIRTUAL` 为独立势力、暂无实体山门。`PLANNED/GENERATED` 是另一维度，不能用来判定兴亡。
- 示例管理员指令：`/causality signal example:destroy` 灭门留址；`/causality signal example:inherit` 使用 `{"type":"causality:succeed_sect","value":"self"}` 同一事务灭旧立新，保留前身 ID 和旧址，不继承属性与关系；`/causality signal example:found` 使用普通 spawn 另立无建筑宗门。示例随机抽取全局存活宗门，不限当前界域。可用 `/causality export` 查看。上述操作不重写已生成的建筑、地图原名或 NPC；未锁定外观的起点可以使用新状态。

### 废弃山门联调

直接在 Causality 运行 `./gradlew.bat runTestClient` 或 `./gradlew.bat build runGameTestServer`，无需本地发布 Sect。`-PwithoutSect` 仅移除运行时 Sect，编译仍使用 10542943 的 API。

选择「宗门兴亡」，开启结构生成。先用 `/causality geo sites` 找 `RUIN / PLANNED`，再旁观传送到标出的维度与 X/Z。新档前史在 ServerStartingEvent 完成后按维度批量发布 `causality:history`，旧档在 LevelEvent.Load 读取已有账本提前发布。首次发布前已锁定的出生区起点不会补改。RUIN 使用 `sect:abandoned`，易主为 OCCUPIED 并覆盖展示名，独立势力不发布。物理锁与实时逻辑独立，非实时改建。原地恢复需由恢复方协调 Sect.invalidate、区块与 SavedData 恢复并重新发布；单独清空 Sect 的快照不等于替换账本。

## Saturn 命名（1.6.1 起）

- 词池：`data/<namespace>/saturn/name_pool/<path>.json`，词条和格式：`data/<namespace>/name_lang/<locale>.json`。必须提供 `en_us`，其他语言按需添加。参见 [年号](../src/test-mod/datapack/data/example/saturn/name_pool/dynasties.json)、[英文](../src/test-mod/datapack/data/example/name_lang/en_us.json)、[中文](../src/test-mod/datapack/data/example/name_lang/zh_cn.json)。
- Profile 的 `name_language` 默认 `en_us`，决定日志和默认史料的名称语言。`name_pools` 列出对象、事件直接引用的完整词池；`reform.names` 单独引用年号池。已保存的名称和译文不会因重载重新抽取。词池定义、算法版本和 Profile 参与时间线指纹，语言文件不改变抽签结果。
- 对象（含退场对象）与动态年号分别按 Saturn `TERMS` 去重，不保证不同词条的翻译不同。Sect 提供的既有山门沿用原名，不参与结构化名称分配。事件标题允许重复。史书根据读者语言选择已冻结的名称和标题，原文不机翻。离线图谱的名称菜单切换参与者、年号、标题及史料中的名称；调试日志保留存档原文。
- 旧版自有词池、事件标题格式和相关存档未提供兼容转换。测试请新建世界，不要覆盖旧存档。

事件标题示例（见 [politics.json](../src/test-mod/datapack/data/example/causality/event/politics.json)）：

```json
{
  "type": "causality:event_name",
  "value": {
    "pool": "example:wars",
    "patterns": [
      {
        "en_us": "Battle of {stem}",
        "zh_cn": "{stem}会战"
      }
    ]
  }
}
```

每次事件只选择一次模板，语言切换不重抽。省略 `patterns` 时直接使用 `{stem}`。事件占位符由 Causality 解析，与 Saturn 词槽分开。

## 分层模拟、地方志与大会

完整示例见 `../src/test-mod/datapack/data/example/causality` 的 `profile/assembly.json`、`event/assembly.json`、`event/hosts.json`、`simulation/tiers.json` 和 `simulation/lineage.json`。测试数据不随核心 JAR 发布。

- 条件 `when`、效果 `then` 中的对象以及对象范围 `select` 可用 `type` 指定注册 ID。通过 `DeferredRegister` 把 MapCodec 注册到 CausalityResourceKeys 的 CONDITION_TYPE、EFFECT_TYPE、SELECTOR_TYPE。见 CausalityConditionTypes、CausalityEffectTypes、CausalitySelectorTypes 和测试 FixtureRuleTypes。不支持旧版单键简写。扩展须确定性执行，只通过 RuleApi.Write 暂存写入，不能在规则求值时发物品或写外部状态。
- `causality:instance` 支持 `series + key + edition`，同系列可并行；到期规则用 `key: "$due"` 定位。全届领取与逐人领取不能混用。参见 [实例示例](event-instances.md)。
- `causality:link` 支持 kind、from、to、mutual、strength、duration、remove；`causality:linked` 检查关系。WorldHistory 提供 instances、relations(id,tick)、relationHistory，关系左闭右开，closedBy 可追溯解除事件。
- simulation 的 `tiers` 可按 world、continent、domain、dimension、region、local 配置 `interval`（逻辑刻）和 `budget`（每服务端刻派发上限）。未配层沿用 world_ticks 或 sample_ticks。超额保留队列，不跳过事件。只计算活动采样，不遍历世界。
- `regional_history` 以 every 定间隔，choices 为默认候选，milestones 按已提交的世界信号切换候选，limit 默认 1024。首次发现后封存，用 WorldHistory.regionalHistory(key) 读取。仅补地方志，不逆写主事件链。

- `offline_ticks` 和 `regional_history.entities` 见 [升级与运维](UPGRADE.md)、[地方历史示例](../examples/hist03/README.md)。
- [百万条账本基准](PERF-01.md) · [开发独服与双身份复验](../benchmarks/release01/README.md)。
