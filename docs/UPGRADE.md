# 时间线升级与运维

## 存档格式

当前账本不读取旧版扁平 NBT。测试请新建世界；已有世界保留原模组及数据包。下文的内容更新策略仅适用于同一存储格式，不提供跨格式迁移。

## 迁移规则定义

多参数规则使用具名字段，不再读取位置数组。例如 `{"type":"causality:add","fact":"n","amount":1}`。`all`、`any` 的 `value` 仍是子条件列表。对象增长规则使用 `every`、`amount`，可选的 `threshold` 与 `signal` 必须成对出现。迁移后内容指纹可能变化，请先在副本上验证。

Java 扩展须实现 `codec()`，返回注册时使用的同一个 `MapCodec` 实例。未注册的类型在数据包解码阶段即被拒绝。

## 更换数据包

1. 关服，备份整个世界、所有锚点和原模组/数据包。先在副本验证，切勿删除账本来通过检查。
2. `config/causality-server.json` 的 `content.updatePolicy` 默认 `compatible`，可改为 `strict`。缺省键可手动加在 `profile` 同级。重开世界才编译，不在运行中的世界热切换。
3. `strict` 要求内容指纹完全相同。`compatible` 先核对方案、存储与模拟版本、历法、前史设置、地理布局及流速，再核对现有对象定义、事件作用域、事实类型、订阅和未完成预约。可增加规则或调整通过上述检查的未来效果，既往账本不重算。不能承诺修改规则后未来仍和旧包完全相同。内容更新也会影响同一旧锚点恢复后的未来。
4. 已绑定的时间线必须有内容清单。无法读取已有账本时拒绝新建覆盖，恢复原模组和备份后再试。
5. 启动副本后 `/causality validate`，核对 `/causality time`、`/causality export`、失败预约及保留物品，再实测重开和恢复锚点。独立发布不依赖回档模组。

## 规则

旧单键操作已移除。`when`、`then` 中的节点和 `scope.select` 都用 `type`。示例：

```json
{
  "scope": {
    "kind": "world"
  },
  "facts": {
    "count": 0
  },
  "rules": [
    {
      "id": "count_once",
      "on": "causality:world_ready",
      "when": {
        "type": "causality:fact",
        "fact": "count",
        "value": 0
      },
      "then": [
        {
          "type": "causality:add",
          "fact": "count",
          "amount": 1
        }
      ]
    }
  ]
}
```

第三方通过 `DeferredRegister` 注册 `CONDITION_TYPE`、`EFFECT_TYPE`、`SELECTOR_TYPE` 的 MapCodec。参见 [测试扩展](../src/test-mod/java/com/iafenvoy/causalitytest/testmod/FixtureRuleTypes.java)。通过 `validate(References)` 报告动态引用；条件只收到 Read，效果通过 Write 暂存。编译诊断包含规则路径。数据包需自行声明订阅；`on_due` 不可指向未绑定的信号。到期 handler 必须推进、结束或重新预约该实例，否则隔离并回滚本次规则链。按人结算与 `$due` 见[实例](event-instances.md)。

## 失败任务

- 管理员 `/causality failed list [after]` 按 ID 翻页，每页至多 20 条。`/causality failed inspect <id>` 查原因、时间、原预约、来源、重试次数。
- 排除原因后 `/causality failed retry <id>` 在当前逻辑刻重新执行一次，保留原触发来源；不会把时间拨回到失败时。失败继续隔离，已替换、取消或正在跳时等情况拒绝重试。没有自动重试循环。
- `/causality failed discard <id>` 仅移除隔离项，不自动退款、取消大会或撤回已经提交的历史。请先备份并核对实例。旧版本的 `failed_*` 未自动转为可执行任务。
- 管理员导出的 `events-*.json` 共用导出根目录的 `viewer.html`，旧目录中的 `events.json` 仍可打开。“预约与来源”关联预约、失败、对象、关系和实例；导出可能含参与者标识，勿公开上传原始文件。

## 无人大陆与闭关

`offline_ticks` 默认 0。Sect 地理方案设置正数且订阅 `causality:continent_active` 时，已发现大陆由独立周期统一调度（周期边界下一刻执行），不再叠加玩家采样的大陆通知。已发现地理快照随同一份 ledger.dat 保存。不会为未发现的大陆加载区块。显式 skip 不新增现场采样；既有冻结帧、预约、世界及历法周期、离线大陆照常结算。依赖现场采样的剧情和站在现场逐刻等待不等价。

`regional_history.entities` 生成地方史中的人物、遗址、传承，`requires` / `forbids` 引用全局规则的已提交信号，`predecessor` 指向前序模板。首次生成后封存，不反向修改主历史，不在地图放置物理结构。例见[地方志](../examples/hist03/README.md)。
