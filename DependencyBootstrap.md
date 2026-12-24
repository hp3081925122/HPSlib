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
