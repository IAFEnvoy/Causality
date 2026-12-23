# EVENT-02 / STORE-01 integration

Public queries use derived indices rebuilt after loading. GameTests: `parallel_instances`, `instance_due`, `assembly`.

## Rule fields

Registered `type` codecs remain MapCodec values: `causality:instance`, `causality:stage`, `causality:link`, `causality:linked`.

Instance effects and stage conditions accept `key` (default empty) and `edition` (0 means current edition within that key). Literal custom keys run in parallel. `$region` / `$domain` resolve to stable continent/domain geography keys; `$continent` resolves to the continent key. Geography must exist on the Origin. Each key has its own monotonically increasing edition. Opening an active key is rejected.

Instance actions additionally accept `join` and `result`; both require `participant`. `result` requires a nonempty `result` string and existing membership. Record results while active, then finish. Participant references accept `actor`, `player:<UUID>`, or live object references. `claim` with a participant requires a finished edition and a recorded result. Claims are persisted per participant per edition; duplicate claims fail. Omitting participant preserves legacy whole-edition claim behavior. `stage:unclaimed` with participant checks membership, result and claim status.

Nonempty keys reserve independent timers per instance edition. The empty legacy key keeps its existing timer path for saved-world compatibility. Join/result/claim do not modify reservations, including when targeting a previous edition. Due signals are broadcast. Guard the handler with stage and `$due` and use `$due` for the transition. A deadline that never advances its instance is quarantined. Do not include an explicit edition with `$due`.

EventInstance and Relation expose MAP_CODEC plus compatible CODEC aliases. Added state defaults on old saves. Indices are derived, never serialized, and reconstructed by ObjectStore decoding. Relation indices retain history and filter half-open activity intervals at query time.

## 同一系列的两场比赛

以下为世界作用域的 `rules`。触发 `demo:open` 后，第 3 刻仅北场结束，第 7 刻才轮到南场。`$due` 仅用于预约处理。具体报名、排名写入和跨届补领见 [InstanceTests](../src/test-mod/java/com/iafenvoy/causalitytest/probe/InstanceTests.java)。

```json
[
  {"id":"open","on":"demo:open","then":[
    {"type":"causality:instance","series":"demo:cup","action":"open","key":"north","delay":"3t","on_due":"demo:finish"},
    {"type":"causality:instance","series":"demo:cup","action":"open","key":"south","delay":"7t","on_due":"demo:finish"}
  ]},
  {"id":"finish","on":"demo:finish","when":{"type":"causality:stage","series":"demo:cup","stage":"active","key":"$due"},
   "then":[{"type":"causality:instance","series":"demo:cup","action":"finish","key":"$due"}]}
]
```

`WorldHistory.instances(series,key)` 列出历届，`currentInstance(series,key)` 取最新，`instance(series,key,edition)` 查指定届。`relations(id,tick)` 查询该时刻的关系，`relationHistory(id)` 包含历史关系。
