# 天衍外部事件 API

入口为 com.iafenvoy.causality.api.CausalityEvents，所有调用都在服务端主线程进行。每次调用重新取得当前世界账本。请求、阶段历史和回执随天衍 SavedData 一起回退。消费方也要把游标与自身结算记录存进当前世界。

## 北门接入

```java
var id = Identifier.parse("rbcc:north_gate");
var session = CausalityEvents.session(server);
if (session.isEmpty() || !session.get().ready() || !session.get().profileId().equals(id)) return;
var request = new CausalityEvents.Request(id, id, "", Identifier.parse("rbcc:rescue"),
        "player:" + player.getUUID(), edition, "pending", interactionId.toString(), Map.of());
var response = CausalityEvents.submit(server, request);
var page = CausalityEvents.committed(server, id, savedCursor, 128, Set.of(id));
var tick = CausalityEvents.effectiveTick(server, id, "", edition, "finished");
```

第一个 id 是时间线，第二个是事件系列。scope 是 instance 的 key，缺省为空串，不能填 world。edition 是预期的实际届次。尚未开届可使用 0 和 absent。actorId 使用 player:UUID 或稳定 NPC ID。上层必须先核验权限、玩家身份和交互条件。离线玩家没有在线实体上下文。

## 提交约定

- choices 已声明的信号可直接携带空 Map 提交。其他输入在 profile 声明，例如 `"inputs":{"example:task_done":{"count":"int","witness":"string"}}`。字段要求精确匹配，支持 Integer、Long、Boolean 和不超过 512 字符的 String，对应 int、long、boolean、string。RuleApi.Read.inputs() 与 actorId() 读取本次事务参数，不覆盖世界事实。
- 同步在当前已提交刻执行。请求应在规则链中更新指定系列、作用域和届次的实例，纯事实写入且没有对应实例更新会被拒绝。一个请求只能修改同系列的指定实例。预演不产生回执。
- ACCEPTED 与 DUPLICATE 的 receipt() 包含原始 eventId 和 tick。使用稳定的业务请求号，重试不得生成新号。相同 ID 不同参数返回 REJECTED。STALE 需重查届次及阶段。BUSY 在下一个可用时刻按原请求重试，不会自动排队。第三方副作用不在天衍事务范围内。
- session 在未绑定时为空。ready 表示初始化完成且未处于执行或排空中，跳时另查 skipping。entryTick 为 0，前史使用负刻。settledThrough 是当前已排空水位，跳时不应使用目标时间代替。

## 增量消费

- committed 按实例变更读取，非全量规则日志。同一条规则对同一届的多次操作仅保留最终结果。包含取消后的正式状态。cursor 从 0 开始，eventId 是因果图日志号，二者不可互换。空 Set 表示全部系列，limit 取 1 至 1024。每次最多扫描 4096 行，即使结果为空也要采用 nextCursor。固定过滤条件，消费成功后再推进游标。
- 越界游标返回 gap 和 0。旧存档缺少增量历史时首次读取也会报 gap，需通过 WorldHistory 对账。当前实现不主动裁剪。发生分支回档时必须一并回退消费方游标，单靠数字游标不能辨别等长的另一条分支。
- effectiveTick 返回指定届次首次进入该阶段的实际绝对刻，缺失则为空。不要用 due 或 updated 补值。旧档升级前未记录的阶段无法完整重建。


## 地方史 API 与迁宗

在服务端主线程调用。先确认 CausalityEvents.session(server) 已 ready，完整刻对账以 settledThrough 为准。

```java
WorldHistory history = new WorldHistory();
var fact = history.historicalFact(eventId);
var lives = history.objectChanges(lifeCursor, 256);
var changes = history.residenceChanges(fromTick, throughTick, siteCursor, 256);
var stays = history.residenceHistory(sectId);
```

- eventId 取 submit 回执或 committed 条目。Fact 包含 requestId、eventId、occurredTick、committedTick 和原始 facts。输入声明 long 类型的 occurred 即可补录，默认等于入账刻，拒绝未来刻。补录只在当前刻执行规则，不改写过去。effectiveTick 仍表示实际结算刻。非外部提交和升级前缺少结构化参数的事件返回空。
- Life 包含 id、type、tick、eventId 和 born。出生为 true，退出为 false。迁宗保持身份，不产生生灭记录。
- Address 包含 sect、site、tick、eventId、arrived、firstVisible。时间范围两端均包含。首次可见的行以 tick 标记首次登记刻。离开与入驻各占一行，同事件先离后入，可以跨页。residences(tick) 返回该刻最终状态。
- 两类 HistoryPage 分别从 0 开始。highWater 是整条流的行数，nextCursor 是已扫描行数。limit 为 1 至 1024，每页最多扫描 4096 行。即使空页也推进到 nextCursor，直到到达水位。固定区间查询更换区间后从 0 重新读取。连续订阅使用 Long.MIN_VALUE 至 Long.MAX_VALUE 并持久化游标。越界游标返回 gap 和 0，需要重建。游标必须与业务存档一起还真，数字相同无法识别分支。
- Stay 以 site 标识驻地，区间从 (fromTick, fromEvent) 起，到 (toTick, toEvent) 前结束，仍在驻地时结束值为空。同刻以事件号区分先后。

### 三路地址索引

每份消费方世界状态持有一个 `new AddressIndex()`。在已就绪的服务端主线程调用 `history.poll(atlas)`。首次调用、任一流游标缺口或账本替换返回 `REBUILT`，并重放对象、驻地和地理三路。此时需重建依赖索引的派生状态，即使 `pending()` 为空。其他调用返回 `ADVANCED` 或 `UNCHANGED`。

```java
var update = history.poll(atlas);
var cursor = atlas.cursor();
if (update != AddressIndex.Update.UNCHANGED) {
    root.putLong("lifeCursor", cursor.life());
    root.putLong("siteCursor", cursor.residence());
    root.putLong("geographyCursor", cursor.geography());
    setDirty();
}
```

- `ids()`、`firstVisible()`、`pending()` 是有序只读视图。首次可见保留源记录的刻，待处理刻对负数取 0 并去重。
- 建好当前刻的派生状态后用 `acknowledgeThrough(current)` 清除已覆盖的刻。单独处理一个刻后用 `acknowledge(tick)`。迟到记录可以再次排入已处理过的刻。
- 上例保留原有 NBT 键供兼容和检查。新索引从三路起点重放。游戏重进时用消费方存档的处理水位恢复派生状态。

```java
var picks = SeededSelection.byRegion(seed, houses.values(), Annals::region,
        h -> h.site().key(), 3);
for (var group : picks.entrySet()) {
    String land = group.getKey();
    String key = "annals/" + SeededSelection.stableId(land);
    if (root.contains(key)) continue; // 已存的册继续走原有读取流程
    var book = new CompoundTag();
    int rotation = Math.floorMod(SeededSelection.regionSeed(seed, land), 3);
    for (int i = 0; i < group.getValue().size(); i++) {
        var pick = group.getValue().get(i);
        book.put("case" + i, create(pick.candidate(), pick.next(), pick.random(),
                tick, i, (rotation + i) % 3, windowPercent));
    }
    root.put(key, book);
}
```

保留原候选的遍历顺序，以便站点键重复时维持原排序。旧 token 可用 `SeededSelection.stableId(land + "/" + site + "/" + house).toString()` 生成。时间窗、既存册的发布和剧情结算继续由消费方处理。

### 世界创建预设按钮

在客户端初始化的 `event.enqueueWork` 中注册。过滤器作用于世界创建表单，并接收完整的已加载预设列表。底图渲染器按注册顺序调用，第一个返回 true 的渲染器绘制底图，按钮保留原有文字、提示和行为。

```java
var crossing = Identifier.parse("rbcc:crossing");
var fallback = Identifier.fromNamespaceAndPath(Causality.MOD_ID, "default");
ProfileButton.addVisibilityFilter((id, all) -> !id.equals(fallback) || !all.contains(crossing));
ProfileButton.addBackgroundRenderer((graphics, button) -> {
    if (!JourneyScreens.themedMenu()) return false;
    JourneyControls.draw(graphics, button);
    return true;
});
```

过滤器可替换 `JourneyProfilesMixin`。ProfileButton 的底图可走上面的渲染器。整套菜单的按钮底图和文字仍分别由现有 `JourneyButtonMixin` 和 `JourneyTextMixin` 覆盖。

### 迁宗

```java
var snapshot = history.residences(tick).orElseThrow();
var source = snapshot.forSect(sectId).orElseThrow();
var target = snapshot.site(destinationKey).orElseThrow();
var response = CausalityEvents.relocate(server, sectId, target.key(),
        source.version(), target.version());
```

迁宗仅供可信服务端逻辑调用，调用方负责权限和业务条件。仅允许在世宗门迁到已登记的空址。BUSY 等结算结束再试，STALE 重新读取双方占用版本。成功时返回迁宗事件回执并更新 Sect 逻辑外观，不搬移已生成建筑或 NPC 实体。

## 跳时联合结算、重复事件和地理修订

在 ServerStartedEvent 中检查当前 profile 后调用 SkipSettlement.register(server, id, callback)。每个服务器实例重新注册一次。回调 (start, water, target) 在主线程运行，每个服务器刻最多调用一个参与者一次，先满足显式依赖，再按 Identifier 顺序执行。在回调中只推进一批，返回已完成的绝对刻，范围为 [water, target]。未完成可返回原值，业务断点和幂等键应随世界保存。回调允许 submit 和 relocate，其他调用者在跳时期间仍收到 BUSY。回调不要等待 skipping 变成 false。

- session().settledThrough() 是引擎水位，可用于追账。SkipSettlement.state(server).settledThrough() 是所有参与者和引擎的最小值。state 还提供 targetTick、participants、blocked。
- 引擎到达目标后暂停推进，所有参与者追平才结束跳时。取消仅停止继续推进，已发生的工作仍要追平。读档后缺失参与者或回调异常时保留进度，显示对应 ID，每 20 刻重试。移除提供参与者的模组前须结束结算。
- 同系列再次 open 时 Request 带当前届次和当前阶段，规则使用 edition=0，成功后进入下一届。新事件使用新的 requestId。需要分域时，把实例条件和效果的 key 都写成 `$input.house`，并把 Request.scope 设为输入 house 的非空字符串值。独立域初始使用 0 和 absent。
- WorldHistory.geographyRevision() 是独立地理水位。geographyChanges(after, limit) 返回同键坐标或地理校准，包含 revision、site、tick、before、after。与驻地流分别保存游标。校准不改变占用版本，不触发迁宗。residences(tick) 使用当刻校准后的地理信息。旧存档从升级时的地理状态开始记录。

### 多个系统按依赖结算

旧版三参数 register 仍然有效。需要读取上游最终结果时，用四参数重载声明前置参与者。下面的示例要求地方经济完成后才计算委托。

```java
SkipSettlement.register(server, Identifier.parse("example:offers"),
        Set.of(Identifier.parse("example:economy")), (start, water, target) ->
                offers.advanceBatch(water, target));
```

- 注册顺序不限。循环依赖在注册时拒绝，缺失依赖在启动跳时前拒绝。可选模块未加载时应省略对应依赖。
- 每次开服重新注册相同的依赖关系。读档缺少尚未完成的参与者时保留原进度，补注册后继续。存档只保存各自已完成的刻，不保存处理器。
- SkipSettlement.pending(server) 返回下一个等待结算的 ID。它可能还在等待引擎推进。blocked 仅表示异常或缺少处理器。返回原水位不会触发异常，也不会绕过该系统。不要在回调中等待全局完成。
- 上游完成后的新写入不会自动触发上游重算。需要反向反馈的业务应排入后续事件，避免形成依赖环。
