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

## 定向放宽前置依赖（Forge 1.20.1）

附属可在构建时使用 [DependencyBootstrap](src/dependencyBootstrap/java/org/hp/hpslib/bootstrap/DependencyBootstrap.java)。普通 HPSlib 包不注册发现服务。只使用此构建模块时，玩家安装附属的完整包即可。若附属还调用了 HPSlib 的游戏 API，仍须声明 HPSlib 运行时依赖。

可直接提取发布包内 `META-INF/hpslib/dependency-bootstrap/` 的全部内容，将 `hpslibDir` 指向包含脚本的目录，也可使用对应版本的 HPSlib 源码。

在附属的 ForgeGradle 工程中配置 `mod_id`、`minecraft_version` 和 `forge_version`，在 `gradle.properties` 中指定 `hpslibDir`，在 `build.gradle` 末尾加入以下示例。

```groovy
apply from: file("${hpslibDir}/dependency-bootstrap.gradle")
hpsDependencyBootstrap(
    target: 'dummmmmmy',
    marker: 'net/mehvahdjukaar/dummmmmmy/Dummmmmmy.class',
    dependencies: ['moonlight']
)
```

- 每个附属指定一个目标和一个或多个前置 ID。目标 ID、包内入口类路径和强制依赖同时匹配时，Forge 才加载附属的游戏模块。已有同类发现服务的工程需替换旧入口及其外层打包任务。
- 对发现阶段未找到的指定前置，只把目标声明中的 `mandatory` 改为 `false`。其他模组的依赖、版本范围、加载顺序、适用端和磁盘原包保持原样。禁止匹配通配符、Minecraft、加载器和 HPSlib。
- 附属自行补齐缺失 API，并根据最终加载列表决定是否启用替代实现，兼顾稍后发现的嵌套前置。仅放宽检查可能导致缺类崩溃。
- 在附属工程执行 `./gradlew hpsCompatJar`，分发 `build/libs` 下的完整包。`build/internal` 中的游戏包仅供嵌套使用。开发环境直接运行源码和启动器启动前的依赖预检不经过此服务。
- HPSlib 工程可用 `./gradlew compileDependencyBootstrapJava` 独立编译发现层。升级 Forge 时需复核 `ModFile.parser` 和依赖的 `mandatory` 字段，并测试缺少前置、已装前置、其他模组仍强依赖三种情况。

## 排除模组与读取原包资源（1.10.0 起）

沿用上面的脚本和 `hpsCompatJar` 任务。按需添加以下声明，可各自使用、重复登记不同目标，也可和其他目标的 `hpsDependencyBootstrap` 组合。每个附属只应用一次脚本。

```groovy
hpsModExclusion(target: 'legacyalpha', marker: 'example/Legacy.class',
        versionRange: '[1.0,2.0)', whenPresent: 'replacement')
hpsOriginalArchive(target: 'legacybeta')
```

- `hpsModExclusion` 阻止匹配原包进入普通扫描，并允许读取其资源。`hpsOriginalArchive` 只选中资源来源，原模组仍会加载。仅使用这两项时，至少一条规则匹配才加载附属游戏包。
- `target` 必填，精确匹配模组 ID。可选条件同时生效。建议填写入口类 `marker` 和 Maven 版本范围 `versionRange`，指定原版文件可加 64 位十六进制 `sha256`。`whenPresent` 以同目录原包清单中存在指定模组为准，不代表该模组已经启动。
- 只扫描 `mods` 目录下有本加载器清单的独立常规 JAR，不跟随符号链接。重复目标、多模组包、包含嵌套依赖清单、模块描述、启动服务或核心模组声明的包跳过。其他模组声明的强依赖保持有效。其他定位器提前加载的文件、嵌套包和启动器预检不在排除范围内。
- 读取接口在构建时生成到 `org.hp.hpslib.archive.addon_<附属ID>`，无需玩家额外安装 HPSlib。以附属 `examplefix` 为例，导入 `org.hp.hpslib.archive.addon_examplefix.OriginalArchive`，在允许抛出 `IOException` 的方法中调用。

```java
if (OriginalArchive.available("legacyalpha")) {
    try (var original = OriginalArchive.open("legacyalpha")) {
        for (String path : original.list("assets/legacyalpha/models/")) {
            byte[] model = original.read(path);
        }
    }
}
```

仅能读取 `assets/`、`data/` 和 `pack.mcmeta`。可用 `contains(path)` 检查资源。`read(path)` 限制单文件 64 MiB，大文件用 `openStream(path)` 并及时关闭。资源不会自动注册到资源管理器，原包的类不会通过读取接口执行。避免在渲染帧或每个 tick 重复开包。

## 公开 API 模块

- `org.hp.hpslib.item`：`HpsItems`、`DuelStickItem` —— 仅可通过 `/give @s hpslib:duel_stick` 获取的斗兽棒（木棍贴图，右键先后选中两个生物令其互相索敌，潜行右键空气清除选中）。
- `org.hp.hpslib.command`：`HpTestCommands` —— `/hptest protect [targets]` 快捷保护指令（给予无粒子的无限抗性 V、瞬间恢复与无限夜视）。
- `org.hp.hpslib.creative` 提供按创造标签页注册的筛选按钮、刷怪蛋和工具预设，以及 JEI / EMI 界面避让。适用于本分支 1.7.0 起的版本。
- `org.hp.hpslib.layout`：`JeiLayout`、`EmiLayout` —— GUI 缩放自适应高度、视口与网格行数计算。
- `org.hp.hpslib.render`：`JeiScrollbarAssets`、`PanelRenderer`、`TextWrapUtil` —— JEI 原生滚动条材质（含降级兜底）、统一凹陷面板与槽位框、多行换行/省略号绘制与语言键检查。
- `org.hp.hpslib.jei.widget`：`ScrollableSlotPanelWidget`、`StaticPanelWidget`、`ScrollGridHelper`、`SlotPlacement`、`ScrollContentDrawer` —— 通用滚动槽位面板与带边框原生滚动网格。
- `org.hp.hpslib.jei.compat`：`JeiRecipeKey`、`AbstractJeiCategory`、`JeiSlotCompat` —— 统一屏蔽跨版本 JEI 类别、槽位与注册 API 差异。
- `org.hp.hpslib.jei.runtime`：`RuntimeRecipeSync`、`IndexedLookupPlugin` —— 运行时安全去重热同步与倒排索引查询基类。
- `org.hp.hpslib.emi`：`EmiScrollableWidget`、`EmiScrollEntry`、`EmiScrollPanelWidget` —— 共享 EMI 滚动面板与全局唯一 `RecipeScreenMixin` 转发（仅在安装 EMI 时生效）。
- `org.hp.hpslib.tinkers`：`HpslibTinkers`、`HpslibTinkersTags`、`StructureEyeRegistry`、`HpsMaterialProperties` —— 可选匠魂 3 扩展支持，包含通用结构定位跃迁能力（`hpslib:structure_eye`、`hpslib:structure_eyes`）、材料物性三围与属性/部件公式系统及网络同步（仅在同时安装匠魂与 Mantle 时启用）。

- org.hp.hpslib.config：HpsHotConfig —— 通用 500ms 节流热重载键值配置缓存器与颜色/数值解析工具。
- org.hp.hpslib.camera：HpsCameraShake —— 全局统一客户端镜头震动引擎（支持 config/hpslib/camera.toml 热重载开关与封顶）。
- org.hp.hpslib.data：PlayerPersistentDataUtil、KubeJSPersistentDataBridge —— 实体/玩家持久化 NBT 读写、一次性标记与可选 KubeJS 桥接。
- org.hp.hpslib.entity：HpsCombatUtil、HpsEntityAttributes、HpsFlightAvoidance —— 受击退抗性折减的推拉击退、基于基础攻击力的倍率伤害、百分比血量、一次性属性初始化、空间索敌、精确地面探测与飞行避障转向器。
- org.hp.hpslib.render.vfx：HpsVfxRenderTypes、HpsShaderCompat、HpsVfxGeometry、HpsWorldVfx、HpsWorldEffect —— 跨版本 3D 特效管线、零硬依赖 Iris/Oculus 光影安全检测与自动切换、丰富几何原语（含折线闪电、拖尾丝带、弧形斩击、扇形/直线预警、立面、贴地形网格、螺旋、圆锥与穹顶）以及客户端定时世界特效调度器。
- org.hp.hpslib.render.screen：HpsScreenFx、HpsNoiseTexture、HpsSceneCopy —— 全局统一屏幕闪光/暗角/脉冲/染色引擎（带 config/hpslib/screen_fx.toml 光敏安全封顶）、共享 256×256 三通道 FBM+Voronoi 程序化噪声纹理与共享单帧主缓冲快照。
- org.hp.hpslib.render.bossbar：HpsBossBar、HpsBossBarCanvas、BossBarGaugeTracker —— 跨版本自定义 Boss 血条统一分发、掉血延迟残影/闪白追踪器与屏蔽 GuiGraphics/GuiGraphicsExtractor 差异的平铺绘制画布。
- org.hp.hpslib.sound：HpsBossMusic —— 零 Mixin 全局 Boss 战斗音乐优先级/距离仲裁器，自动压制原版背景音乐并支持平滑淡入淡出与 config/hpslib/music.toml 热重载配置。

## 为创造标签页添加筛选按钮

在客户端模组事件总线的 `FMLClientSetupEvent` 中，每个普通分类标签页注册一次。示例中的 `MOD_ID`、`"main"` 与物品引用换成调用方的注册值。

```java
import org.hp.hpslib.creative.HpsCreativeTabFilters;

@SubscribeEvent
public static void creativeFilters(FMLClientSetupEvent event) {
    event.enqueueWork(() -> HpsCreativeTabFilters.register(
            new ResourceLocation(MOD_ID, "main"),
            HpsCreativeTabFilters.spawnEggs(MY_SPAWN_EGG.get()),
            HpsCreativeTabFilters.tools(MY_PICKAXE.get(), MY_GRAPPLE.get())));
}
```

预设的第一个参数是按钮图标。`tools` 识别常用工具和盔甲标签、分级工具、盔甲、盾牌、远程武器和三叉戟。后面可以传入钩索等自定义物品。也可以直接构造自定义分类，匹配条件只读取当前标签页的物品栈。

```java
new HpsCreativeTabFilters.Filter(
        Component.translatable("example.filter.materials"),
        new ItemStack(MY_INGOT.get()),
        stack -> stack.is(MY_MATERIALS_TAG))
```

筛选只更新当前界面的展示列表。关闭创造物品栏后，在同一世界重新打开同一标签页会恢复上次选中的分组和类型，并按最新物品列表重新筛选。再次点击已选按钮会取消对应条件，切换标签、翻页或退出世界会清空筛选。带搜索框的标签和原版特殊页面不会显示按钮。此功能使用 Forge 界面事件和访问转换器，无需新增 Mixin。JEI 和 EMI 安装时会自动获取可见按钮的避让区域。

### 叠加分组筛选（1.9.0 起）

需要按来源、地区或系列继续细分时，用 `registerGrouped` 替换该页的 `register` 调用。同一标签页只注册一次。调用方提供分组的本地化名称、图标和匹配条件。

```java
HpsCreativeTabFilters.registerGrouped(
        new ResourceLocation(MOD_ID, "main"),
        Component.translatable("example.filter.region"),
        java.util.List.of(
                new HpsCreativeTabFilters.Filter(Component.translatable("example.filter.ocean"),
                        new ItemStack(OCEAN_ICON.get()), stack -> stack.is(OCEAN_ITEMS)),
                new HpsCreativeTabFilters.Filter(Component.translatable("example.filter.forest"),
                        new ItemStack(FOREST_ICON.get()), stack -> stack.is(FOREST_ITEMS))),
        HpsCreativeTabFilters.spawnEggs(MY_SPAWN_EGG.get()),
        HpsCreativeTabFilters.tools(MY_PICKAXE.get()));
```

左上角箭头展开分组列表，下面是类型按钮。分组和类型各选一项，物品必须同时符合两个条件。再点已选项只取消对应的筛选，切换页签或翻页清除两项。原来的 `register` 不显示箭头。

## Gradle Runner 开发重载（1.9.0 起）

从新版 Gradle Runner 启动 `runClient`，等日志出现 `Gradle Runner reload bridge ready`。已引用当前 HPSlib 的项目无需添加测试模组。更新脚本或库后，已打开的 Runner 和客户端需要重新启动一次。

- F6 或「重载资源包」同步 `assets`，在客户端线程刷新资源。游戏可以停留在背包或其他界面，原版加载画面仍会出现，具体界面可能自行重新初始化。
- F7 或「重载数据包」同步 `data`，由当前单人世界的内置服务器重新发现并加载数据包。主菜单和远程服务器不执行此操作。新注册项和 Java 改动仍需重启。
- Runner 在 `run/.hpslib-reload` 下为每次启动单独创建目录，通过环境变量 `HPSLIB_RUNNER_DIR` 传给开发客户端。仅接受两种固定请求，不开放端口。正式环境不启动监听线程。
- 日志会分别报告文件同步与游戏内重载结果。重载进行中重复请求会被拦下，未连接时默认只同步。旧项目可主动开启「无桥接时模拟按键」，此方式会切换窗口，需提前关闭游戏内界面。

## 本地构建

```powershell
$env:JAVA_HOME = 'C:\Users\30819\.jdks\ms-17.0.18'
.\gradlew.bat compileJava processResources --no-daemon "-Dnet.minecraftforge.gradle.check.certs=false"
```
