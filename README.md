# HPJlib（1.21.1 NeoForge）

面向 HP 系列 JEI / EMI 内容展示型附属模组的独立前置库，集中封装 JEI 内部接口、自定义滚动控件、配方区自适应高度、运行时热同步与 EMI 滚动转发基础设施。

- **当前分支**：`1.21.1-neoforge`（Minecraft 1.21.1 / NeoForge 21.1.267 / JEI 19.70.0.469 / 可选 EMI 1.1.24+1.21.1 / Java 21）
- **Mod ID**：`hpjlib`
- **Maven 坐标**：`org.hp.hpjlib:hpjlib`
- **包名**：`org.hp.hpjlib`

## 仓库分支说明

| 分支 | Minecraft | 加载器 | JEI | EMI | Java |
| --- | --- | --- | --- | --- | --- |
| `1.20.1-forge` | 1.20.1 | Forge 47.4.23 | 15.74.0.234 | 1.1.24+1.20.1（可选） | 17 |
| `1.21.1-neoforge` | 1.21.1 | NeoForge 21.1.267 | 19.70.0.469 | 1.1.24+1.21.1（可选） | 21 |
| `26.1.2-neoforge` | 26.1.2 | NeoForge 26.1.2.116 | 29.53.0.115+（仅支持 29.53+） | 无 | 25 |
| `26.2-neoforge` | 26.2 | NeoForge 26.2.0.95 | 30.48.0.244 | 无 | 25 |
| `26.3-neoforge` | 26.3 | NeoForge 26.3.0.110 | 31.17.0.113 | 无 | 25 |

## 公开 API 模块

- `org.hp.hpjlib.layout`：`JeiLayout`、`EmiLayout` —— GUI 缩放自适应高度、视口与网格行数计算。
- `org.hp.hpjlib.render`：`JeiScrollbarAssets`、`PanelRenderer`、`TextWrapUtil` —— JEI 原生滚动条材质（含降级兜底）、统一凹陷面板与槽位框、多行换行/省略号绘制与语言键检查。
- `org.hp.hpjlib.jei.widget`：`ScrollableSlotPanelWidget`、`StaticPanelWidget`、`ScrollGridHelper`、`SlotPlacement`、`ScrollContentDrawer` —— 通用滚动槽位面板与带边框原生滚动网格。
- `org.hp.hpjlib.jei.compat`：`JeiRecipeKey`、`AbstractJeiCategory`、`JeiSlotCompat` —— 统一屏蔽跨版本 JEI 类别、槽位与注册 API 差异。
- `org.hp.hpjlib.jei.runtime`：`RuntimeRecipeSync`、`IndexedLookupPlugin` —— 运行时安全去重热同步与倒排索引查询基类。
- `org.hp.hpjlib.emi`：`EmiScrollableWidget`、`EmiScrollEntry`、`EmiScrollPanelWidget` —— 共享 EMI 滚动面板与全局唯一 `RecipeScreenMixin` 转发。

## 本地构建

```powershell
$env:JAVA_HOME = 'C:\Users\30819\.jdks\ms-21.0.11'
.\gradlew.bat compileJava processResources --no-daemon
```
