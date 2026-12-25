package org.hp.hpslib.bootstrap;

import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.loading.EarlyLoadingException;
import net.minecraftforge.fml.loading.moddiscovery.AbstractJarFileDependencyLocator;
import net.minecraftforge.fml.loading.moddiscovery.ModFile;
import net.minecraftforge.forgespi.language.IModFileInfo;
import net.minecraftforge.forgespi.locating.IModFile;
import net.minecraftforge.forgespi.locating.ModFileFactory.ModFileInfoParser;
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
public final class DependencyBootstrap extends AbstractJarFileDependencyLocator {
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
    public String name() {
        return "HPSlib dependency bootstrap (" + owner + ")";
    }

    @Override
    public void initArguments(Map<String, ?> arguments) {
    }

    @Override
    public List<IModFile> scanMods(Iterable<IModFile> candidates) {
        // Forge 在依赖扫描阶段才收集 EarlyLoadingException。按每条缺失原包独立生成错误卡片，不同附属之间只报告一次。
        String error = System.getProperty(ModExclusionBootstrap.FAILURE);
        if (error != null) {
            if (System.setProperty(ModExclusionBootstrap.FAILURE + ".reported", "true") != null) return List.of();
            String[] items = error.split(ModExclusionBootstrap.ERROR_SEP);
            List<EarlyLoadingException.ExceptionData> data = java.util.Arrays.stream(items)
                    .filter(s -> !s.isEmpty())
                    .map(item -> new EarlyLoadingException.ExceptionData("{3}", item))
                    .toList();
            String summary = java.util.Arrays.stream(items)
                    .filter(s -> !s.isEmpty())
                    .map(item -> ArchiveDiagnostic.stripFormatting(item).replace('\n', ' '))
                    .collect(java.util.stream.Collectors.joining(" | "));
            throw new EarlyLoadingException("HPSlib: " + summary, null, data);
        }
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
                    return List.of();
                }
                match = file;
                for (var dependency : info.getDependencies()) {
                    if (dependency.isMandatory() && dependencies.contains(dependency.getModId())) {
                        required.add(dependency.getModId());
                    }
                }
            }
        }
        if ((match == null || required.isEmpty()) && !hasSelectedArchive()) return List.of();

        // 先验证附属游戏包，缺包或打包错误时保留原始依赖检查。
        try {
            var game = createMod(openGameModule());
            if (game.ex() != null) throw game.ex();
            if (game.file() == null || game.file().getModInfos().stream().noneMatch(info -> owner.equals(info.getModId()))) {
                throw new IOException("Missing expected mod " + owner + " in embedded game module");
            }
            required.removeAll(present);
            if (required.isEmpty()) {
                if (target.isEmpty() || match == null) return List.of(game.file());
                LOGGER.info("[{}] Dependencies already present for {}, keeping original checks", owner, target);
            } else {
                installParser(match, Set.copyOf(required));
            }
            return List.of(game.file());
        } catch (ReflectiveOperationException | IOException | URISyntaxException | RuntimeException failure) {
            if (hasSelectedArchive()) throw new IllegalStateException("Cannot load selected add-on " + owner, failure);
            LOGGER.error("[{}] Cannot prepare dependency compatibility for {}, keeping original checks", owner, target, failure);
            return List.of();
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

    // Forge 47 在校验时重新读取清单。串接已有解析器，仅对匹配文件的重新解析结果生效。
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
                if (!missing.contains(id) || !dependency.isMandatory()) continue;
                try {
                    // 只改强制标记。稍后发现的嵌套前置仍须符合原版本范围。
                    var mandatory = dependency.getClass().getDeclaredField("mandatory");
                    if (!mandatory.trySetAccessible()) throw new IllegalAccessException("Inaccessible mandatory flag");
                    mandatory.setBoolean(dependency, false);
                    if (dependency.isMandatory()) throw new IllegalStateException("Dependency is still mandatory");
                    LOGGER.info("[{}] {} -> {} is now optional", owner, target, id);
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    LOGGER.error("[{}] Failed to relax {} -> {}", owner, target, id, failure);
                }
            }
        }
    }
}
