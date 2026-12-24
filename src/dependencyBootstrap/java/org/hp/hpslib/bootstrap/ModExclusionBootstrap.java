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

/** 在常规模组目录扫描前匹配独立文件。所有启用的附属共享一次匹配。 */
public final class ModExclusionBootstrap extends AbstractJarFileModLocator {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String TOML = "META-INF/mods.toml";
    private final String owner;

    record Rule(String target, String marker, String versionRange, String sha256,
                          String whenPresent, boolean exclude, String requiredFile) {}

    private record Candidate(Path file, String version, boolean protectedJar) {}

    ModExclusionBootstrap(String owner) {
        this.owner = owner;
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

    // 不同附属的服务由不同模块加载。只共享字符串形式的选择结果，不跨加载器传递对象。
    private void discover(Exclude exclude) {
        synchronized (System.getProperties()) {
            if (System.getProperty(RuntimeProvider.KEY + owner) != null) return;
            try {
                discoverAll(exclude);
            } catch (Exception failure) {
                throw new IllegalStateException("HPSlib compatibility discovery failed: " + failure.getMessage(), failure);
            }
        }
    }

    private void discoverAll(Exclude exclude) throws Exception {
        List<Path> jars;
        try (var paths = Files.list(FMLPaths.MODSDIR.get())) {
            jars = paths.filter(p -> p.getFileName().toString().endsWith(".jar"))
                    .filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).sorted().toList();
        }
        var configs = new ArrayList<RuntimeProvider.Config>();
        var owners = new HashSet<String>();
        var exclusive = new HashMap<String, String>();
        var dependents = new HashMap<String, String>();
        Set<String> wanted = new HashSet<>();
        for (var path : jars) {
            try (var jar = new JarFile(path.toFile(), false)) {
                var config = RuntimeProvider.read(jar);
                if (config == null) continue;
                if (!owners.add(config.owner())) throw new IOException("Duplicate add-on " + config.owner());
                configs.add(config);
                if (!config.target().isEmpty()) claim(dependents, config.target(), config.owner());
                for (var rule : config.rules()) {
                    wanted.add(rule.target());
                    if (!rule.whenPresent().isEmpty()) wanted.add(rule.whenPresent());
                    if (rule.exclude()) claim(exclusive, rule.target(), config.owner());
                }
            } catch (java.util.zip.ZipException badZip) {
                LOGGER.debug("Skipping unreadable file {}", path, badZip);
            }
        }
        if (!owners.contains(owner)) throw new IOException("Missing active add-on " + owner);
        for (String id : exclusive.keySet()) {
            if (dependents.containsKey(id)) throw new IOException("Conflicting HPSlib rules for " + id
                    + " from " + exclusive.get(id) + " and " + dependents.get(id));
        }
        LOGGER.info("HPSlib runtime 1.11.0 shared discovery for {}", owners);
        Map<String, List<Candidate>> index = new HashMap<>();
        if (!wanted.isEmpty()) for (Path path : jars) inspect(path, wanted, index);
        var choices = new java.util.LinkedHashMap<Selection, Path>();
        for (var config : configs) {
            for (var rule : config.rules()) {
                System.clearProperty(key(config.owner(), rule));
                var candidates = index.getOrDefault(rule.target(), List.of());
                boolean valid = candidates.size() == 1 && !candidates.get(0).protectedJar()
                        && (rule.whenPresent().isEmpty() || index.containsKey(rule.whenPresent()))
                        && matches(rule, candidates.get(0));
                if (!rule.requiredFile().isEmpty() && (!valid ||
                        !rule.requiredFile().equals(candidates.get(0).file().getFileName().toString()))) {
                    throw new IOException(config.owner() + " requires exactly one unmodified mods/" + rule.requiredFile()
                            + ". Remove duplicates and restore the original filename.");
                }
                if (valid) choices.put(new Selection(config.owner(), rule), candidates.get(0).file());
                else if (!candidates.isEmpty()) LOGGER.info("[{}] Skipped protected, ambiguous or unmatched archive {}", config.owner(), rule.target());
            }
        }
        Set<String> active = new HashSet<>();
        for (var entry : choices.entrySet()) {
            var selection = entry.getKey();
            Rule rule = selection.rule();
            Path file = entry.getValue();
            String descriptor = Files.size(file) + ":" + Files.getLastModifiedTime(file).toMillis() + ":" + file.toAbsolutePath();
            if (rule.exclude() && !exclude.apply(file)) throw new IOException("Archive already claimed: " + file);
            System.setProperty(key(selection.owner(), rule), descriptor);
            active.add(selection.owner());
            LOGGER.info("[{}] {} original archive {} ({})", selection.owner(),
                    rule.exclude() ? "Excluded" : "Selected", rule.target(), file.getFileName());
        }
        for (String name : owners) System.setProperty(RuntimeProvider.KEY + name, Boolean.toString(active.contains(name)));
    }

    private record Selection(String owner, Rule rule) {}

    private static void claim(Map<String, String> claims, String id, String owner) throws IOException {
        String old = claims.putIfAbsent(id, owner);
        if (old != null) throw new IOException("Conflicting HPSlib rules for " + id + " from " + old + " and " + owner);
    }

    private static String key(String owner, Rule rule) {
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
