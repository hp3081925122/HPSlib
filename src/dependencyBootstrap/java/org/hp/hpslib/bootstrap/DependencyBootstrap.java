package org.hp.hpslib.bootstrap;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.language.IModFileInfo;
import net.neoforged.neoforgespi.language.IModInfo.DependencyType;
import net.neoforged.neoforgespi.locating.IDependencyLocator;
import net.neoforged.neoforgespi.locating.IDiscoveryPipeline;
import net.neoforged.neoforgespi.locating.IModFile;
import net.neoforged.neoforgespi.locating.ModFileDiscoveryAttributes;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.FileAlreadyExistsException;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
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
        IModFile match = null;
        Set<String> present = new HashSet<>();
        Set<String> required = new HashSet<>();
        for (var candidate : candidates) {
            if (candidate.getModFileInfo() == null) continue;
            for (var info : candidate.getModInfos()) {
                String id = info.getModId();
                if (dependencies.contains(id)) present.add(id);
                if (!target.equals(id)) continue;
                if (match != null || !candidate.getContents().containsFile(marker)) {
                    LOGGER.warn("[{}] Ambiguous or unrecognized target {}, keeping dependencies unchanged", owner, target);
                    return;
                }
                match = candidate;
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
            var game = pipeline.readModFile(JarContents.ofPath(openGameModule()), ModFileDiscoveryAttributes.DEFAULT);
            if (game == null || game.getModInfos().stream().noneMatch(info -> owner.equals(info.getModId()))) {
                throw new IOException("Missing expected mod " + owner + " in embedded game module");
            }
            if (!pipeline.addModFile(game)) throw new IOException("Rejected embedded game module " + owner);
            required.removeAll(present);
            if (required.isEmpty()) {
                if (target.isEmpty() || match == null) return;
                LOGGER.info("[{}] Dependencies already present for {}, keeping original checks", owner, target);
            } else {
                // 26.x 直接复用发现阶段解析的清单。
                relax(match.getModFileInfo(), required);
            }
        } catch (NoSuchAlgorithmException | IOException | RuntimeException failure) {
            if (hasSelectedArchive()) throw new IllegalStateException("Cannot load selected add-on " + owner, failure);
            LOGGER.error("[{}] Cannot prepare dependency compatibility for {}, keeping original checks", owner, target, failure);
        }
    }

    // 26.x 的文件读取器需要真实路径。采用加载器的嵌套包缓存，每个版本按内容隔离。
    private Path openGameModule() throws IOException, NoSuchAlgorithmException {
        String path = "/META-INF/hpslib/" + owner + "/game.jar";
        Path cache = FMLPaths.JIJ_CACHEDIR.get();
        Path temp = Files.createTempFile(cache, "hpslib-", ".tmp");
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            try (var input = anchor.getResourceAsStream(path)) {
                if (input == null) throw new IOException("Missing " + path);
                try (var output = Files.newOutputStream(temp)) {
                    new DigestInputStream(input, digest).transferTo(output);
                }
            }
            Path jar = cache.resolve(owner + "-" + HexFormat.of().formatHex(digest.digest()) + ".jar");
            try {
                Files.move(temp, jar);
            } catch (FileAlreadyExistsException exists) {
                if (Files.mismatch(temp, jar) != -1) throw new IOException("Invalid cached game module " + jar);
            }
            return jar;
        } finally {
            Files.deleteIfExists(temp);
        }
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
