# 定向放宽前置依赖（NeoForge 1.21.1）

附属可在构建时使用 [DependencyBootstrap](src/dependencyBootstrap/java/org/hp/hpslib/bootstrap/DependencyBootstrap.java)。普通 HPSlib 包不注册发现服务。只使用此构建模块时，玩家安装附属的完整包即可。若附属还调用了 HPSlib 的游戏 API，仍须声明 HPSlib 运行时依赖。

可直接提取发布包内 `META-INF/hpslib/dependency-bootstrap/` 的全部内容，将 `hpslibDir` 指向包含脚本的目录，也可使用对应版本的 HPSlib 源码。

在附属的 NeoForge ModDevGradle 工程中配置 `mod_id`、`minecraft_version` 和 `neo_version`，在 `gradle.properties` 中将 `hpslibDir` 指向本文件所在目录，在 `build.gradle` 末尾加入以下示例。

```groovy
apply from: file("${hpslibDir}/dependency-bootstrap.gradle")
hpsDependencyBootstrap(
    target: 'dummmmmmy',
    marker: 'net/mehvahdjukaar/dummmmmmy/Dummmmmmy.class',
    dependencies: ['moonlight']
)
```

- 每个附属指定一个目标和一个或多个前置 ID。目标 ID、包内入口类路径和强制依赖同时匹配时，NeoForge 才加载附属的游戏模块。已有同类发现服务的工程需替换旧入口及其外层打包任务。
- 对发现阶段未找到的指定前置，只把目标声明中的 `REQUIRED` 改为 `OPTIONAL`。其他模组的依赖、版本范围、加载顺序、适用端和磁盘原包保持原样。禁止匹配通配符、Minecraft、加载器和 HPSlib。
- 附属自行补齐缺失 API，并根据最终加载列表决定是否启用替代实现，兼顾稍后发现的嵌套前置。仅放宽检查可能导致缺类崩溃。
- 在附属工程执行 `./gradlew hpsCompatJar`，分发 `build/libs` 下的完整包。`build/internal` 中的游戏包仅供嵌套使用。开发环境直接运行源码和启动器启动前的依赖预检不经过此服务。
- HPSlib 工程可用 `./gradlew compileDependencyBootstrapJava` 独立编译发现层。升级 NeoForge 时需复核 `ModFile.parser` 和依赖的 `type` 字段，并测试缺少前置、已装前置、其他模组仍强依赖三种情况。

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
