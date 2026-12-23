# 史书物品接口 · v1

物品组件 `causality:book_index` 是一个**当前世界的公开出版物查询**。无需读取 SavedData、模拟玩家、调用指令或创建专用物品。组件可以写在普通书、纸张或其他模组物品上。请选不依赖自身右键行为的载体，组件会接管对空使用。书架、讲台和原版签名书复制机制不自动解析这个索引。

## 外部模组 / 数据包

以下是完整的 ItemStack JSON（不是物品注册定义）。示例使用测试方案 `example:cup`，`example:boatman` 是该方案的第二位作者。

```json
{
  "id": "minecraft:paper",
  "count": 1,
  "components": {
    "causality:book_index": {"author":"example:boatman", "from":-2400, "to":-1}
  }
}
```

```mcfunction
/give @s minecraft:book[causality:book_index={author:"example:boatman",from:-2400L,to:-1L}]
```

```java
import com.iafenvoy.causality.BookIndex;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

// 在注册完成后，对实际输出的 ItemStack 设置组件即可。
var index = new BookIndex(Identifier.parse("example:boatman"), -2400L, -1L);
var book = new ItemStack(Items.BOOK);
book.set(BookIndex.TYPE.get(), index); // 等价于 index.apply(book)
```

| 字段 | 含义 | 省略时 |
| --- | --- | --- |
| `author` | 当前方案声明的作者资源 ID，不是显示名，也不是玩家 UUID | 必填 |
| `from` / `to` | 含首含尾的逻辑刻，T0 为 0，负数是前史 | 无界，实际不超过当前时刻 |
| `edition` | 纳入的最后一条事件序号，含该序号；用于锁定同刻版次 | 不设序号上限 |
| `volume` | 从 1 开始，每卷 64 条公开材料，客户端按自身字体分页 | 1 |
| `expires` | 到此逻辑刻起不再允许打开，不追溯撤回已读信息 | 永久 |

只有作者时是活页本；只限定过去的时间段适合地方志。购买和借阅会同时锁定截止时间与版次。**索引不保存原世界的正文**：携带到另一条世界线后，以那条线现存的材料解析；材料不存在时不能凭索引还原消失的内容，也不能用它证明另一条线的事实。需要永久保留另一世界线的文字时，必须另做摘录，不应把跨线来源写进普通书。没有隐藏的唯一凭证；同组件可复制、交易。

## 书目和多种说法

主作者 ID 默认就是 `history.definition`，主作者的显示名、书名和定价沿用 `author/title/price`。附加作者在同一 history 定义的 `authors` 中声明，每个作者有独立的书名、价格及可选借期。`loan_ticks` 默认 0，表示不开放借阅。总计最多 64 位作者。

```json
"authors": {
  "example:boatman": {"name":"老舟子", "title":"渡口见闻", "price":1, "loan_ticks":2400}
}
```

前史在实际抽中的 `choices[]` 里用 `text` 写主作者说法，`views` 补充其他作者的说法。运行期用 `chronicle` 字符串向主作者发布，或显式逐位指定：

```json
{"type":"causality:chronicle","value":{"views":{
  "example:archive":"{name} 在河港杯登记参赛。",
  "example:boatman":"有人说，{name} 也来渡口试船了。"
}}}
```

**没写就是不知道**。不会用其他作者的说法补缺。传闻和偏见由作者文案明确表达，不对权威事实随机改字。每位作者每条事件最多一篇，最多 240 个 UTF-16 单元；运行期 `{name}` 固化为事发时的署名。书的正文是纯文本，不执行命令。所有列出的作者都属于公开发行目录，不适合存放需专门授权的档案。

## 发行与验证

- `/causality book` 查书目、价格和借期。`/causality book buy [作者ID] [卷号]` 使用普通绿宝石；无匹配材料不扣款。
- `/causality book borrow [作者ID] [卷号]` 交一本普通书换取限期阅读本；主手持借阅本执行 `/causality book return` 去掉索引和书名，恢复普通书，到期后也可归还。借期跟随物品，不绑定借阅人。
- 服务端在右键时读取实际手持组件，仅发所选卷的公开纯文本；客户端用原版阅读屏幕展示。不发隐藏事实、规则、未选的故事分支或完整事件日志。
- 同一存档的旧式公开记录首次读取时建立索引。已生成的原版成书保留原有正文，不转换。改过内容指纹的旧测试档仍须原包或显式迁移，请用新档验证新示例。
