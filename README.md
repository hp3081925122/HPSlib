# HPSlib（1.20.1 Forge）

面向 HP 旗下全部 Minecraft 模组的统一独立前置库，提供可复用的通用界面控件、自适应视口布局以及可选的跨版本 JEI / EMI 兼容适配基础设施。对不使用 JEI / EMI 的普通模组不引入额外硬依赖。

- **当前分支**：`1.20.1-forge`（Minecraft 1.20.1 / Forge 47.4.23 / 可选 JEI 15.20.0.100+（开发基线 15.74.0.234） / 可选 EMI 1.1.24+1.20.1 / Java 17）
- **Mod ID**：`hpslib`
- **Maven 坐标**：`org.hp.hpslib:hpslib`
- **包名**：`org.hp.hpslib`
- **CurseForge**：https://www.curseforge.com/minecraft/mc-mods/hpslib （Project ID：`1852767`）

## 仓库分支说明

| 分支 | Minecraft | 加载器 | 兼容 JEI（可选） | EMI（可选） | Java |
| --- | --- | --- | --- | --- | --- |
| `1.20.1-forge` | 1.20.1 | Forge 47.4.23 | 15.20.0.100+（开发基线 15.74.0.234） | 1.1.24+1.20.1 | 17 |
| `1.21.1-neoforge` | 1.21.1 | NeoForge 21.1.267 | 19.19.3.226+（开发基线 19.70.0.469） | 1.1.24+1.21.1 | 21 |
| `26.1.2-neoforge` | 26.1.2 | NeoForge 26.1.2.116 | 29.5.0.24+（开发基线 29.53.0.115） | 无 | 25 |
| `26.2-neoforge` | 26.2 | NeoForge 26.2.0.95 | 30.0.0.1+（开发基线 30.48.0.244） | 无 | 25 |
| `26.3-neoforge` | 26.3 | NeoForge 26.3.0.110 | 31.0.0.3+（开发基线 31.17.0.113） | 无 | 25 |

## 公开 API 模块

- `org.hp.hpslib.layout`：`JeiLayout`、`EmiLayout` —— GUI 缩放自适应高度、视口与网格行数计算。
- `org.hp.hpslib.render`：`JeiScrollbarAssets`、`PanelRenderer`、`TextWrapUtil` —— JEI 原生滚动条材质（含降级兜底）、统一凹陷面板与槽位框、多行换行/省略号绘制与语言键检查。
- `org.hp.hpslib.jei.widget`：`ScrollableSlotPanelWidget`、`StaticPanelWidget`、`ScrollGridHelper`、`SlotPlacement`、`ScrollContentDrawer` —— 通用滚动槽位面板与带边框原生滚动网格。
- `org.hp.hpslib.jei.compat`：`JeiRecipeKey`、`AbstractJeiCategory`、`JeiSlotCompat` —— 统一屏蔽跨版本 JEI 类别、槽位与注册 API 差异。
- `org.hp.hpslib.jei.runtime`：`RuntimeRecipeSync`、`IndexedLookupPlugin` —— 运行时安全去重热同步与倒排索引查询基类。
- `org.hp.hpslib.emi`：`EmiScrollableWidget`、`EmiScrollEntry`、`EmiScrollPanelWidget` —— 共享 EMI 滚动面板与全局唯一 `RecipeScreenMixin` 转发（仅在安装 EMI 时生效）。
- `org.hp.hpslib.tinkers`：`HpslibTinkers`、`HpslibTinkersTags`、`StructureEyeRegistry`、`HpsMaterialProperties` —— 可选匠魂 3 扩展支持，包含通用结构定位跃迁能力（`hpslib:structure_eye`、`hpslib:structure_eyes`）、材料物性三围与属性/部件公式系统及网络同步（仅在同时安装匠魂与 Mantle 时启用）。

## 本地构建

```powershell
$env:JAVA_HOME = 'C:\Users\30819\.jdks\ms-17.0.18'
.\gradlew.bat compileJava processResources --no-daemon "-Dnet.minecraftforge.gradle.check.certs=false"
```
