package org.hp.hpslib.bootstrap;

import com.mojang.logging.LogUtils;
import cpw.mods.jarhandling.JarContents;
import net.neoforged.fml.loading.moddiscovery.ModFile;
import net.neoforged.neoforgespi.locating.ModFileInfoParser;
import net.neoforged.neoforgespi.language.IModFileInfo;
import net.neoforged.neoforgespi.language.IModInfo.DependencyType;
import net.neoforged.neoforgespi.locating.IDependencyLocator;
import net.neoforged.neoforgespi.locating.IDiscoveryPipeline;
import net.neoforged.neoforgespi.locating.IModFile;
import net.neoforged.neoforgespi.locating.ModFileDiscoveryAttributes;
import org.slf4j.Logger;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 由运行时按附属建立独立定位器，嵌入游戏包由附属自身的模块提供。 */
public final class DependencyBootstrap implements IDependencyLocator {
    private static final Logger LOGGER = LogUtils.getLogger();
    private final String owner;
    private final String target;
    private final String marker;
    private final Set<String> dependencies;

    private final Class<?> anchor;

    DependencyBootstrap(Class<?> anchor, RuntimeProvider.Config config) {
        this.anchor = anchor;
        this.owner = config.owner();
        this.target = config.target();
        this.marker = config.marker();
        this.dependencies = config.dependencies();
    }

    private boolean hasSelectedArchive() {
        return Boolean.getBoolean(RuntimeProvider.KEY + owner);
    }

    @Override
    public void scanMods(List<IModFile> candidates, IDiscoveryPipeline pipeline) {
        if (System.getProperty(ModExclusionBootstrap.FAILURE) != null) return;
        ModFile match = null;
        Set<String> present = new HashSet<>();
        Set<String> required = new HashSet<>();
        for (var candidate : candidates) {
            if (candidate.getModFileInfo() == null) continue;
            for (var info : candidate.getModInfos()) {
                String id = info.getModId();
                if (dependencies.contains(id)) present.add(id);
                if (!target.equals(id)) continue;
                if (match != null || !(candidate instanceof ModFile file)
                        || !Files.isRegularFile(file.findResource(marker))) {
                    LOGGER.warn("[{}] Ambiguous or unrecognized target {}, keeping dependencies unchanged", owner, target);
                    return;
                }
                match = file;
                for (var dependency : info.getDependencies()) {
                    if (dependency.getType() == DependencyType.REQUIRED && dependencies.contains(dependency.getModId())) {
                        required.add(dependency.getModId());
                    }
                }
            }
        }
        if ((match == null || required.isEmpty()) && !hasSelectedArchive()) return;

        // 先验证附属游戏包，缺包或打包错误时保留原始依赖检查。
        try {
            var game = pipeline.readModFile(JarContents.of(openGameModule()), ModFileDiscoveryAttributes.DEFAULT);
            if (game == null || game.getModInfos().stream().noneMatch(info -> owner.equals(info.getModId()))) {
                throw new IOException("Missing expected mod " + owner + " in embedded game module");
            }
            if (!pipeline.addModFile(game)) throw new IOException("Rejected embedded game module " + owner);
            required.removeAll(present);
            if (required.isEmpty()) {
                if (target.isEmpty() || match == null) return;
                LOGGER.info("[{}] Dependencies already present for {}, keeping original checks", owner, target);
            } else {
                installParser(match, Set.copyOf(required));
            }
        } catch (ReflectiveOperationException | URISyntaxException | IOException | RuntimeException failure) {
            if (hasSelectedArchive()) throw new IllegalStateException("Cannot load selected add-on " + owner, failure);
            LOGGER.error("[{}] Cannot prepare dependency compatibility for {}, keeping original checks", owner, target, failure);
        }
    }

    private Path openGameModule() throws IOException, URISyntaxException {
        String path = "/META-INF/hpslib/" + owner + "/game.jar";
        var resource = anchor.getResource(path);
        if (resource == null) throw new IOException("Missing " + path);
        var file = Path.of(resource.toURI());
        var id = new URI("jij:" + file.toAbsolutePath().toUri().getRawSchemeSpecificPart()).normalize();
        return FileSystems.newFileSystem(id, Map.of("packagePath", file)).getPath("/");
    }

    // NeoForge 21.1 在校验时重新读取清单。串接已有解析器，仅对匹配文件的重新解析结果生效。
    private void installParser(ModFile targetFile, Set<String> missing) throws ReflectiveOperationException {
        var parser = ModFile.class.getDeclaredField("parser");
        if (!parser.trySetAccessible()) throw new IllegalAccessException("Inaccessible ModFile.parser");
        var original = (ModFileInfoParser) parser.get(targetFile);
        ModFileInfoParser scoped = file -> {
            var parsed = original.build(file);
            if (file == targetFile && parsed != null) relax(parsed, missing);
            return parsed;
        };
        parser.set(targetFile, scoped);
    }

    private void relax(IModFileInfo parsed, Set<String> missing) {
        for (var mod : parsed.getMods()) {
            if (!target.equals(mod.getModId())) continue;
            for (var dependency : mod.getDependencies()) {
                String id = dependency.getModId();
                if (!missing.contains(id) || dependency.getType() != DependencyType.REQUIRED) continue;
                try {
                    // 只改依赖类型。稍后发现的嵌套前置仍须符合原版本范围。
                    var type = dependency.getClass().getDeclaredField("type");
                    if (!type.trySetAccessible()) throw new IllegalAccessException("Inaccessible dependency type");
                    type.set(dependency, DependencyType.OPTIONAL);
                    if (dependency.getType() != DependencyType.OPTIONAL) throw new IllegalStateException("Dependency is still required");
                    LOGGER.info("[{}] {} -> {} is now optional", owner, target, id);
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    LOGGER.error("[{}] Failed to relax {} -> {}", owner, target, id, failure);
                }
            }
        }
    }
}
