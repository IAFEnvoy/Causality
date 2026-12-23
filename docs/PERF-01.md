# PERF-01：独立百万级真实账本基准

2026-12-23 本机实测，三次各 1,000,000 条事件，生成/保存/新 JVM 恢复/全量因果与轨迹检查全部 PASS。没有修改现有源码或构建文件，没有在主项目目录运行 Gradle。

## 复现

需要 PowerShell 7、Java 25、项目所需 Gradle/NeoForge/模组依赖缓存。默认离线构建，缺依赖会失败；首次环境准备不计入本基准。

```powershell
pwsh -NoProfile -File E:/Java/Causality/benchmarks/perf01/run.ps1
# 小规模烟测
pwsh -NoProfile -File E:/Java/Causality/benchmarks/perf01/run.ps1 -Count 1000 -Repeats 1
```

脚本只把 src、gradle、构建配置和基准复制到 `build/perf01/<时间>/project`，在副本 cwd 运行 wrapper。Gradle 构建目录为副本 `gradle-build`，项目缓存为该次运行的 `project-cache`；用户级依赖缓存仍共享。编译真实 main 与独立 perf01 source set，不复用主目录旧 class，不挂到普通 check、GameTest 或发布 jar。

每次重新启动生成 JVM 和恢复 JVM。默认三次重复、`-Xms128m -Xmx768m`、metaspace 256 MiB、direct buffer 64 MiB、ActiveProcessorCount=4、OOM 退出；每个测量 JVM 默认 600 秒超时终止。Gradle 单 worker、768 MiB 堆、384 MiB metaspace，完成退出后才启动测量。`-HeapMiB` 范围 256..1024，`-Count` 范围 129..2000000，`-Repeats` 范围 1..5，超时可用 `-TimeoutSeconds` 调整。内存上限不保证任意输入都成功；超限失败而不自动加堆，线程、JIT、原生库等额外开销未受这些参数统一硬限制。

输入文件哈希写入 source-manifest.json；检查副本与输入一致，运行后再检查输入未变。日志、JVM 参数文件、环境、进程退出码、采样峰值工作集和账本保留在 build 下。脚本失败会直接报错，不把未完成运行当作成功。

本次主目录存在并行改动：首次副本缺少正在新增的 Compatibility，另一次副本遇到 EventDefinition 类型不一致。本基准没有修复它们。实际采用先前完整编译成功、未经修补的副本作为固定输入：

```powershell
pwsh -NoProfile -File E:/Java/Causality/benchmarks/perf01/run.ps1 `
  -Count 1000000 -Repeats 3 -TimeoutSeconds 1200 `
  -SourceProject E:/Java/Causality/build/perf01/20261223-161214-684/project
```

正式输出：`E:/Java/Causality/build/perf01/20261223-161718-563`。副本是本地运行产物，不随基准发布；跨机器精确复现需要与附带 source-manifest.json 匹配的源文件。默认命令测量运行时当前源码，不承诺并行开发中的源码随时可编译。目录不是 Git 仓库，因此没有创建 Git commit。

## 工作负载与校验

基准在 runtime 同包中构造一个编译后 Program.Rule fixture，走真实 `Ledger.fire → Turn → JournalEntry.CODEC` 事务链。每个事件读取并递增 world 计数，依赖上一个事件，附带由固定 seed=20261222 与事件序号生成的约 64 个十六进制字符 payload，以免只有完全重复文本。这里的随机数仅用于稳定生成测试文本。

预热单独账本 2048 次。正式生成不复用预热账本。每 128 条通过基准专用反射只读取 Ledger.journal 并调用原有 Journal.seal；这与 advanceHistory 使用同一封块实现，避免堆积百万份原始 NBT。没有反射写字段，没有伪造事件标签，也没有用替代账本实现。生成耗时包含事务、编码和封块。最终为 7812 个压缩块、64 条未封块尾记录；snapshot 再走真实 Ledger.CODEC。

保存测量拆为 snapshot 和 NbtIo.writeCompressed 到实际文件；恢复拆为 NbtIo.readCompressed（含磁盘读取/解压，NBT 计费上限 512 MiB）与 new Ledger(snapshot)。不是只测内存对象引用的“恢复”。

校验生成/恢复 serial、profile、最终计数、封块及尾部数量；恢复后逐条遍历百万条事件，检查 causes 精确等于前一条事件（第一条为空），trace 含规则、信号、payload、事实读取标记；不存在 ID 的 causes 返回空。没有把全量 trace 留在集合内。另计三组各 4096 次查询：固定 seed 的随机 ID 首轮、重复同序列、同一 128 条块内循环。每次查询计时包含 trace 字符串渲染及 causes，并消费结果防消除；输出 p50/p95/p99。

## 实际结果

环境：Windows 10.0.26300、Intel Core Ultra 9 285H、物理内存约 31.50 GiB、Java Microsoft OpenJDK 25+36-LTS。JVM 最大堆实际为 805306368 字节。时间单位均为毫秒，查询分位数另列微秒。

| 指标 | 第一次 | 第二次 | 第三次 |
|---|---:|---:|---:|
| 生成并封块 | 6375.156 | 6438.034 | 11913.154 |
| snapshot | 75.541 | 53.663 | 80.653 |
| NBT 压缩并写文件 | 2678.920 | 2451.101 | 4125.560 |
| 读文件并解压 NBT | 707.662 | 703.722 | 822.022 |
| Ledger 恢复 | 252.486 | 269.093 | 235.827 |
| 全量百万条 causes+trace 校验 | 2990.348 | 4406.052 | 4525.875 |
| 随机首轮 4096 次 | 805.804 | 1106.998 | 988.877 |
| 随机重复 4096 次 | 690.703 | 1001.678 | 973.029 |
| 同块 4096 次 | 10.079 | 9.635 | 10.234 |
| 生成进程峰值工作集 MiB | 298.95 | 304.10 | 328.42 |
| 恢复进程峰值工作集 MiB | 423.24 | 436.94 | 426.82 |

| 查询（每次 trace+causes），微秒 | 第一次 p50/p95/p99 | 第二次 p50/p95/p99 | 第三次 p50/p95/p99 |
|---|---|---|---|
| 随机首轮 | 168.5 / 385.0 / 807.0 | 191.3 / 545.5 / 1584.8 | 213.8 / 360.9 / 923.9 |
| 随机重复 | 149.5 / 266.5 / 558.5 | 187.8 / 513.3 / 1292.4 | 210.8 / 360.8 / 967.0 |
| 同块 | 1.7 / 3.6 / 8.3 | 2.0 / 3.0 / 5.3 | 2.2 / 2.7 / 5.0 |

三次文件均 59,106,678 字节（约 56.37 MiB）；哈希见原始记录。所有测量 JVM exit_code=0，无 OOM。生成 GC 分别 150/144/146 次、174/166/212 ms；恢复 GC 分别 99/99/98 次、94/108/115 ms。恢复总读取+解码约 0.96–1.06 秒。第三次生成明显变慢，原样报告，不剔除离群值。

## 限制

- 这是受控、确定性合成工作负载上的真实账本集成基准，不是生产玩家数据回放。没有模拟百万对象、定时器、玩家索引、出版物/Archive、完整地理与多语言内容，也没测 objectHistory、GraphExport、全世界保存或服务器 tick。单规则、单 world、tick=0，不能据此外推复杂模组整服表现。
- 绕过 datapack 编译与 FML 服务器启动；直接构造编译后 fixture。manifest 留空，使用既有 bind(String,String)，因此不覆盖内容兼容性检查。反射依赖 journal 字段名称，API 改动时应显式失败并更新基准。
- 定期封块是重要内存前提；不能推论把百万条 fire 全部积压到首次 snapshot 也可保持同等内存。堆、metaspace 与 direct cap 不是进程总 RSS 硬上限。工作集每 250 ms 读取 OS 进程峰值计数，最后退出附近可能漏采，内存池峰值亦不能简单相加当同一时刻堆峰值。
- 新 JVM 不等于冷磁盘缓存；没有清 OS 文件缓存、fsync 或断电持久性验证。写文件耗时包含压缩与写入 OS 缓冲，不含保证落盘。读取处在刚保存之后。恢复同时保留 snapshot，贴近调用持有快照场景。
- 随机查询在全量验证之后，JIT 已预热，random_first_pass 只表示该随机序列首轮，不是进程首次查询或冷启动。单块查询体现 Journal 单块缓存；随机重复不代表完整热缓存。未使用 JMH，三次结果不足以形成稳定性能门槛或跨机 SLA，其他并行任务会影响耗时。

原始六份测量日志、六份进程记录、空 stderr、环境、Gradle 日志、源码 manifest 及账本/基准哈希位于 [perf01-results-20261223](perf01-results-20261223/)。大型账本、复制源码、编译产物均仅在 build 下。

## 合并阶段复测

`build/perf01/20261223-162618-725`，100 万条，1 次。生成及封块 10208 ms、快照 55 ms、压缩写盘 2275 ms、文件 59,106,678 字节。新 JVM 读取解压 715 ms、重建 449 ms、全量因果与轨迹校验 5933 ms。仅测账本，不代表游戏帧时间、实体或百万预约的开销。
