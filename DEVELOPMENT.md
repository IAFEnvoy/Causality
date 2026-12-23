
## 因果图查看器

`src/main/resources/causality-viewer.html` 是唯一维护源。JAR 保留该资源，`/causality export` 在 `causality-exports/` 维护一份共享的 `viewer.html`，仅在缺失或内容变化时写入。文档站的 `static/tools/causality-viewer/index.html` 是同一文件的发行副本；修改后请原样同步，不要在站点维护第二套翻译。站点通过 `?lang=en` 或 `?lang=zh-CN` 设置界面初始语言。离线版按浏览器语言或本地偏好打开；导出里的名称、历法和史料版本不由此参数决定。
