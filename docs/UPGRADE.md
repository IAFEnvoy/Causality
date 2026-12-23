# 时间线升级与运维

## 更换数据包

1. 关服，备份整个世界、所有锚点和原模组/数据包。先在副本验证，切勿删除账本来通过检查。
2. `config/causality-server.json` 的 `content.updatePolicy` 默认 `compatible`，可改为 `strict`。缺省键可手动加在 `profile` 同级。重开世界才编译，不在运行中的世界热切换。
3. `strict` 要求内容指纹完全相同。`compatible` 先核对方案、存储与模拟版本、历法、前史设置、地理布局及流速，再核对现有对象定义、事件作用域、事实类型、订阅和未完成预约。可增加规则或调整通过上述检查的未来效果，既往账本不重算。不能承诺修改规则后未来仍和旧包完全相同。内容更新也会影响同一旧锚点恢复后的未来。
4. 首次升级没有清单时，指纹相同可补清单；指纹不同仅定向处理实测的旧默认空时间线。未知版本、缺失内容和已变化的旧非空档不会猜测迁移。被拒绝时恢复旧包和原存档，勿强制修改指纹。
5. 启动副本后 `/causality validate`，核对 `/causality time`、`/causality export`、失败预约及保留物品，再实测重开和恢复锚点。独立发布不依赖回档模组。

## 规则

旧单键操作已移除。`when`、`then` 中的节点和 `scope.select` 都用 `type`。示例：

```json
{
  "scope":{"kind":"world"},
  "facts":{"count":0},
  "rules":[{
    "id":"count_once","on":"causality:world_ready",
    "when":{"type":"causality:fact","value":["count",0]},
    "then":[{"type":"causality:add","value":["count",1]}]
  }]
}
```

第三方通过 RegisterEvent 注册 `CONDITION_TYPE`、`EFFECT_TYPE`、`SELECTOR_TYPE` 的 MapCodec。参见 [测试扩展](../src/test-mod/java/com/iafenvoy/causalitytest/probe/WorldTests.java)。通过 `validate(References)` 报告动态引用；条件只收到 Read，效果通过 Write 暂存。编译诊断包含规则路径。数据包需自行声明订阅；`on_due` 不可指向未绑定的信号。到期 handler 必须推进、结束或重新预约该实例，否则隔离并回滚本次规则链。按人结算与 `$due` 见[实例](event-instances.md)。

## 失败任务

- 管理员 `/causality failed list [after]` 按 ID 翻页，每页至多 20 条。`/causality failed inspect <id>` 查原因、时间、原预约、来源、重试次数。
- 排除原因后 `/causality failed retry <id>` 在当前逻辑刻重新执行一次，保留原触发来源；不会把时间拨回到失败时。失败继续隔离，已替换、取消或正在跳时等情况拒绝重试。没有自动重试循环。
- `/causality failed discard <id>` 仅移除隔离项，不自动退款、取消大会或撤回已经提交的历史。请先备份并核对实例。旧版本的 `failed_*` 未自动转为可执行任务。
- 管理员导出的 `events.json` 和 `viewer.html` 配套使用。“预约与来源”关联预约、失败、对象、关系和实例；导出可能含参与者标识，勿公开上传原始文件。

## 无人大陆与闭关

`offline_ticks` 默认 0。Sect 地理方案设置正数且订阅 `causality:continent_active` 时，已发现大陆由独立周期统一调度（周期边界下一刻执行），不再叠加玩家采样的大陆通知。已发现地理快照随同一份 ledger.dat 保存。不会为未发现的大陆加载区块。显式 skip 不新增现场采样；既有冻结帧、预约、世界及历法周期、离线大陆照常结算。依赖现场采样的剧情和站在现场逐刻等待不等价。

`regional_history.entities` 生成地方史中的人物、遗址、传承，`requires` / `forbids` 引用全局规则的已提交信号，`predecessor` 指向前序模板。首次生成后封存，不反向修改主历史，不在地图放置物理结构。例见[地方志](../examples/hist03/README.md)。
