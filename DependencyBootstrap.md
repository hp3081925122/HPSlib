# 运行时兼容功能（NeoForge 26.1.2）

自 1.11.0 起，新协议附属在运行时需要对应平台的 HPSlib 1.11.0 或兼容的新版本。附属只带发现入口、规则和自己的游戏模块。HPSlib 单独安装时不会注册这些发现服务。协议不变时，只更新 HPSlib 就能获得公共实现修复。1.10.0 及以前已打包的旧附属继续使用原实现，需要重新接入才能使用运行时版本。

## 构建

从对应版本 HPSlib 成品的 `META-INF/hpslib/dependency-bootstrap/` 提取全部文件到 `hpslibDir`，也可指定对应分支源码目录。将 `hpslibJar` 指向完整 HPSlib 成品。设置 `mod_id`、`minecraft_version` 和 `neo_version`。在 `build.gradle` 里选用下列规则，目标和标记类必须对应实际原包。

```groovy
dependencies { compileOnly files(hpslibJar) }
apply from: file("${hpslibDir}/dependency-bootstrap.gradle")

hpsDependencyBootstrap(target: 'dummmmmmy', marker: 'net/mehvahdjukaar/dummmmmmy/Dummmmmmy.class', dependencies: ['moonlight'])
hpsModExclusion(target: 'legacyalpha', marker: 'example/Entry.class', versionRange: '[1.0,2.0)')
hpsOriginalArchive(target: 'legacybeta', whenPresent: 'examplehelper')
```

在 `META-INF/neoforge.mods.toml` 添加必需依赖，将 `examplefix` 换成附属 ID。发布时为 CurseForge 设置 HPSlib 必需关系。运行 `gradlew hpsCompatJar`，分发 `build/libs` 的完整包。HPSlib 和附属都需要作为独立 JAR 放入 `mods/` 根目录。

```toml
[[dependencies.examplefix]]
modId="hpslib"
type="required"
versionRange="[1.11.0,)"
ordering="AFTER"
side="BOTH"
```

## 规则

- `hpsDependencyBootstrap` 只放宽匹配目标当前缺失的指定强制依赖，保留版本范围、顺序和适用端。附属负责替代接口、Mixin 和行为兼容。其他模组的前置检查保持开启。
- `hpsModExclusion` 排除整个匹配文件并允许只读访问。`hpsOriginalArchive` 只选取资源，保持原模组运行。两者可选 `marker`、`versionRange`、`sha256` 和 `whenPresent`。原包必须存在时同时指定 `requiredFile` 原文件名与 `sha256`，勿同时使用 `whenPresent`。
- 同一目标只能有一个排除者，不能同时排除和放宽前置。不同附属可只读同一原包。重复声明同一目标的前置处理会报冲突。必需原包缺失、重复或校验失败时启动报错。可选条件不匹配则跳过。仅当命中任一原包规则或目标声明指定前置时才提交附属游戏模块。
- 仅匹配顶层独立 JAR，跳过多模组包、含服务或嵌套声明的受保护包。启动器的独立预检、其他定位器提前加载的原包需要单独处理。验证时使用正式发布包，并测试缺包、混装、无附属和冲突场景。

## NeoForge 读取旧 Forge 原包

从 1.11.1 起，缺少 NeoForge 清单的 Forge 原包可以通过 `META-INF/mods.toml` 识别。接入时为此目标指定 `legacyForge: true` 和 `sha256`，并在附属的运行时依赖中使用 `[1.11.1,)`。启动入口按此标志检查旧包支持。推荐同时锁定 `marker` 和 `requiredFile`。优先识别 NeoForge 清单，旧 Forge 文件不会满足 `whenPresent`。原包与其他同 ID 候选并存时按重复处理。

## 资源读取

导入 `org.hp.hpslib.archive.OriginalArchive`。在可抛出 `IOException` 的方法中传入附属 ID 和原包 ID。

```java
if (OriginalArchive.available("examplefix", "legacyalpha")) {
    try (var archive = OriginalArchive.open("examplefix", "legacyalpha")) {
        for (String path : archive.list("assets/legacyalpha/models/")) {
            byte[] model = archive.read(path);
        }
    }
}
```

只读范围是 `assets/`、`data/` 和 `pack.mcmeta`。可用 `contains(path)` 检查资源。`read(path)` 限制单文件 64 MiB，大文件用 `openStream(path)` 并及时关闭。附属负责白名单、格式转换和资源包挂载。避免每帧或每刻反复开包。
