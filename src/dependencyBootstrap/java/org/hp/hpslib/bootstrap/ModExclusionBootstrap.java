package org.hp.hpslib.bootstrap;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.toml.TomlFormat;
import com.mojang.logging.LogUtils;
import cpw.mods.modlauncher.api.NamedPath;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.fml.loading.ModDirTransformerDiscoverer;
import net.minecraftforge.fml.loading.moddiscovery.AbstractJarFileModLocator;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;

/** 在常规模组目录扫描前匹配独立文件。每个附属的定位器拥有独立命名空间。 */
public abstract class ModExclusionBootstrap extends AbstractJarFileModLocator {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String TOML = "META-INF/mods.toml";
    private final String owner;
    private final List<Rule> rules;
    protected static boolean selected;

    protected record Rule(String target, String marker, String versionRange, String sha256,
                          String whenPresent, boolean exclude) {}

    private record Candidate(Path file, String version, boolean protectedJar) {}

    protected ModExclusionBootstrap(String owner, Rule... rules) {
        this.owner = owner;
        this.rules = List.of(rules);
    }

    @Override
    public String name() {
        return "HPSlib archive selector (" + owner + ")";
    }

    @Override
    public void initArguments(Map<String, ?> arguments) {
        discover(this::excludeFile);
    }

    // Forge 47 的目录定位器从此列表排除启动层已接管的路径。
    @SuppressWarnings("unchecked")
    private boolean excludeFile(Path path) throws ReflectiveOperationException {
        if (ModDirTransformerDiscoverer.allExcluded().contains(path)) return false;
        var field = ModDirTransformerDiscoverer.class.getDeclaredField("found");
        if (!field.trySetAccessible()) throw new IllegalAccessException("Inaccessible Forge discovery list");
        var found = (List<NamedPath>) field.get(null);
        var entry = new NamedPath(owner + ".original." + found.size(), path);
        found.add(entry);
        if (ModDirTransformerDiscoverer.allExcluded().contains(path)) return true;
        found.remove(entry);
        return false;
    }

    @Override
    public java.util.stream.Stream<Path> scanCandidates() {
        return java.util.stream.Stream.empty();
    }

    @FunctionalInterface
    private interface Exclude {
        boolean apply(Path path) throws ReflectiveOperationException;
    }

    private void discover(Exclude exclude) {
        selected = false;
        Set<String> wanted = new HashSet<>();
        for (Rule rule : rules) {
            System.clearProperty(key(rule));
            wanted.add(rule.target());
            if (!rule.whenPresent().isEmpty()) wanted.add(rule.whenPresent());
        }
        if (getClass().getResource("/META-INF/hpslib/" + owner + "/game.jar") == null) {
            LOGGER.warn("[{}] Missing embedded game module, skipping archive selection", owner);
            return;
        }
        Map<String, List<Candidate>> index = new HashMap<>();
        try (var paths = Files.list(FMLPaths.MODSDIR.get())) {
            paths.filter(p -> p.getFileName().toString().endsWith(".jar"))
                    .filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    .forEach(file -> inspect(file, wanted, index));
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("[{}] Cannot scan mod directory, keeping original files", owner, failure);
            return;
        }

        for (Rule rule : rules) {
            var candidates = index.getOrDefault(rule.target(), List.of());
            if (candidates.isEmpty()) continue;
            if (candidates.size() != 1 || candidates.get(0).protectedJar()) {
                LOGGER.warn("[{}] Skipping ambiguous or protected archive for {}", owner, rule.target());
                continue;
            }
            if (!rule.whenPresent().isEmpty() && !index.containsKey(rule.whenPresent())) continue;
            var candidate = candidates.get(0);
            Path file = candidate.file();
            try {
                if (!matches(rule, candidate)) {
                    LOGGER.info("[{}] Archive filters did not match {}", owner, file.getFileName());
                    continue;
                }
                // 只在本次进程内向游戏层传递选中的文件，不更改原包或用户配置。
                String descriptor = Files.size(file) + ":" + Files.getLastModifiedTime(file).toMillis()
                        + ":" + file.toAbsolutePath();
                if (rule.exclude() && !exclude.apply(file)) {
                    LOGGER.warn("[{}] Archive already located, cannot exclude {}", owner, file.getFileName());
                    continue;
                }
                System.setProperty(key(rule), descriptor);
                selected = true;
                LOGGER.info("[{}] {} original archive {} ({})", owner,
                        rule.exclude() ? "Excluded" : "Selected", rule.target(), file.getFileName());
            } catch (Exception failure) {
                LOGGER.error("[{}] Cannot select archive {}", owner, file, failure);
            }
        }
    }

    private String key(Rule rule) {
        return "hpslib.original." + owner + "." + rule.target();
    }

    private static void inspect(Path file, Set<String> wanted, Map<String, List<Candidate>> index) {
        try (JarFile jar = new JarFile(file.toFile(), false)) {
            var metadata = jar.getJarEntry(TOML);
            if (metadata == null || metadata.getSize() > 1024 * 1024) return;
            String text;
            try (var stream = jar.getInputStream(metadata)) {
                text = new String(stream.readNBytes(1024 * 1024), StandardCharsets.UTF_8);
            }
            if (wanted.stream().noneMatch(text::contains)) return;
            List<? extends UnmodifiableConfig> mods = TomlFormat.instance().createParser()
                    .parse(text).get("mods");
            if (mods == null) return;
            var manifest = jar.getManifest();
            boolean protectedJar = mods.size() != 1 || jar.getEntry("META-INF/jarjar/metadata.json") != null
                    || jar.getEntry("META-INF/coremods.json") != null || jar.getEntry("module-info.class") != null
                    || (manifest != null && manifest.getMainAttributes().getValue("FMLCorePlugin") != null)
                    || jar.stream().anyMatch(e -> !e.isDirectory() && e.getName().startsWith("META-INF/services/"));
            for (var mod : mods) {
                String id = mod.get("modId");
                if (id == null || !wanted.contains(id)) continue;
                String version = mod.getOrElse("version", "");
                if ("${file.jarVersion}".equals(version) && manifest != null) {
                    version = manifest.getMainAttributes().getValue("Implementation-Version");
                }
                index.computeIfAbsent(id, ignored -> new ArrayList<>()).add(new Candidate(file, version, protectedJar));
            }
        } catch (IOException | RuntimeException failure) {
            LOGGER.debug("Skipping unreadable archive {}", file, failure);
        }
    }

    private static boolean matches(Rule rule, Candidate candidate) throws Exception {
        if (!rule.versionRange().isEmpty()) {
            String version = candidate.version();
            if (version == null || version.isBlank() || version.contains("${")) return false;
            var range = VersionRange.createFromVersionSpec(rule.versionRange());
            if (!range.containsVersion(new DefaultArtifactVersion(version))) return false;
        }
        if (!rule.marker().isEmpty()) {
            try (JarFile jar = new JarFile(candidate.file().toFile(), false)) {
                if (jar.getEntry(rule.marker()) == null) return false;
            }
        }
        if (!rule.sha256().isEmpty()) {
            var digest = MessageDigest.getInstance("SHA-256");
            try (var stream = new DigestInputStream(Files.newInputStream(candidate.file()), digest)) {
                stream.transferTo(java.io.OutputStream.nullOutputStream());
            }
            return rule.sha256().equalsIgnoreCase(HexFormat.of().formatHex(digest.digest()));
        }
        return true;
    }
}
