package org.hp.hpslib.bootstrap;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.toml.TomlFormat;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModLoadingIssue;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.ILaunchContext;
import net.neoforged.neoforgespi.locating.IDiscoveryPipeline;
import net.neoforged.neoforgespi.locating.IModFileCandidateLocator;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;
import org.slf4j.Logger;

import org.hp.hpslib.bootstrap.ArchiveDiagnostic.Problem;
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
public final class ModExclusionBootstrap implements IModFileCandidateLocator {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String TOML = "META-INF/neoforge.mods.toml";
    static final String FAILURE = RuntimeProvider.KEY + "!archiveError";
    static final String ERROR_SEP = "\u001E";
    private final String owner;

    record Rule(String target, String marker, String versionRange, String sha256,
                          String whenPresent, boolean exclude, String requiredFile, ArchiveDiagnostic.Info info) {}

    record Candidate(Path file, String version, String displayName, boolean protectedJar) {}

    ModExclusionBootstrap(String owner) {
        this.owner = owner;
    }

    @Override
    public int getPriority() {
        return HIGHEST_SYSTEM_PRIORITY + 1;
    }

    @Override
    public void findCandidates(ILaunchContext context, IDiscoveryPipeline pipeline) {
        discover(context::addLocated, pipeline);
    }

    @FunctionalInterface
    private interface Exclude {
        boolean apply(Path path) throws ReflectiveOperationException;
    }

    // 不同附属的服务由不同模块加载。只共享字符串形式的选择结果，不跨加载器传递对象。
    private void discover(Exclude exclude, IDiscoveryPipeline pipeline) {
        synchronized (System.getProperties()) {
            if (System.getProperty(FAILURE) != null || System.getProperty(RuntimeProvider.KEY + owner) != null) return;
            try {
                List<String> errors = discoverAll(exclude);
                if (!errors.isEmpty()) {
                    System.setProperty(FAILURE, String.join(ERROR_SEP, errors));
                    for (String item : errors) {
                        pipeline.addIssue(ModLoadingIssue.error("{0}", item));
                    }
                }
            } catch (Exception failure) {
                throw new IllegalStateException("HPSlib compatibility discovery failed: " + failure.getMessage(), failure);
            }
        }
    }

    private List<String> discoverAll(Exclude exclude) throws Exception {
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
        Set<String> pinned = new HashSet<>();
        for (var path : jars) {
            try (var jar = new JarFile(path.toFile(), false)) {
                var config = RuntimeProvider.read(jar);
                if (config == null) continue;
                if (!owners.add(config.owner())) throw new IOException("Duplicate add-on " + config.owner());
                configs.add(config);
                if (!config.target().isEmpty()) claim(dependents, config.target(), config.owner());
                for (var rule : config.rules()) {
                    wanted.add(rule.target());
                    if (!rule.sha256().isEmpty()) pinned.add(rule.target());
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
        LOGGER.info("HPSlib runtime 1.12.0 shared discovery for {}", owners);
        Map<String, List<Candidate>> index = new HashMap<>();
        // 旧 Forge 文件仅作为锁定哈希的原包候选，不能满足 NeoForge 的条件模组检查。
        Map<String, List<Candidate>> legacy = new HashMap<>();
        if (!wanted.isEmpty()) for (Path path : jars) inspect(path, wanted, pinned, index, legacy);
        var errors = new ArrayList<String>();
        var choices = new java.util.LinkedHashMap<Selection, Path>();
        for (var config : configs) {
            for (var rule : config.rules()) {
                System.clearProperty(key(config.owner(), rule));
                var candidates = index.getOrDefault(rule.target(), List.of());
                if (!rule.sha256().isEmpty() && legacy.containsKey(rule.target())) {
                    candidates = new ArrayList<>(candidates);
                    candidates.addAll(legacy.get(rule.target()));
                }
                Problem problem = check(rule, candidates, index);
                if (problem != null && !rule.requiredFile().isEmpty()) {
                    boolean zh = ArchiveDiagnostic.chinese(FMLPaths.MODSDIR.get().resolveSibling("options.txt"));
                    String english = ArchiveDiagnostic.message(config.owner(), config.ownerDisplayName(), rule, candidates, problem, false);
                    LOGGER.error("[HPSlib/{}] {}", problem, ArchiveDiagnostic.stripFormatting(english).replace('\n', ' '));
                    errors.add(zh
                            ? ArchiveDiagnostic.message(config.owner(), config.ownerDisplayName(), rule, candidates, problem, true)
                            : english);
                } else if (problem == null) {
                    choices.put(new Selection(config.owner(), rule), candidates.get(0).file());
                } else if (!candidates.isEmpty()) LOGGER.info("[{}] Skipped protected, ambiguous or unmatched archive {}", config.owner(), rule.target());
            }
        }
        // 全部必需项有效后才交付路径，避免部分附属先行加载。
        if (!errors.isEmpty()) return errors;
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
        return List.of();
    }

    private record Selection(String owner, Rule rule) {}

    private static void claim(Map<String, String> claims, String id, String owner) throws IOException {
        String old = claims.putIfAbsent(id, owner);
        if (old != null) throw new IOException("Conflicting HPSlib rules for " + id + " from " + old + " and " + owner);
    }

    private static String key(String owner, Rule rule) {
        return "hpslib.original." + owner + "." + rule.target();
    }

    /** 检查 jarjar 清单是否包含实际嵌套包；空数组 {"jars":[]}（如 ForgeGradle 默认生成）视为无嵌套包。 */
    private static boolean hasNestedJars(JarFile jar) {
        var entry = jar.getJarEntry("META-INF/jarjar/metadata.json");
        if (entry == null) return false;
        if (entry.getSize() > 64 * 1024) return true;
        try (var stream = jar.getInputStream(entry)) {
            String compact = new String(stream.readNBytes(64 * 1024), StandardCharsets.UTF_8)
                    .replaceAll("\\s+", "");
            return !"{\"jars\":[]}".equals(compact);
        } catch (IOException failure) {
            return true;
        }
    }

    private static void inspect(Path file, Set<String> nativeIds, Set<String> pinned,
                                Map<String, List<Candidate>> nativeIndex, Map<String, List<Candidate>> legacy) {
        try (JarFile jar = new JarFile(file.toFile(), false)) {
            var metadata = jar.getJarEntry(TOML);
            boolean forge = metadata == null;
            if (forge && !pinned.isEmpty()) metadata = jar.getJarEntry("META-INF/mods.toml");
            var wanted = forge ? pinned : nativeIds;
            var index = forge ? legacy : nativeIndex;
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
            boolean protectedJar = mods.size() != 1 || hasNestedJars(jar)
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
                String displayName = mod.getOrElse("displayName", "");
                index.computeIfAbsent(id, ignored -> new ArrayList<>()).add(new Candidate(file, version, displayName, protectedJar));
            }
        } catch (IOException | RuntimeException failure) {
            LOGGER.debug("Skipping unreadable archive {}", file, failure);
        }
    }

    private static Problem check(Rule rule, List<Candidate> candidates, Map<String, List<Candidate>> index) throws Exception {
        if (candidates.isEmpty()) {
            if (!rule.requiredFile().isEmpty() && Files.exists(FMLPaths.MODSDIR.get().resolve(rule.requiredFile()), LinkOption.NOFOLLOW_LINKS)) {
                return Problem.INVALID;
            }
            return Problem.MISSING;
        }
        if (candidates.size() > 1) return Problem.DUPLICATE;
        if (!rule.whenPresent().isEmpty() && !index.containsKey(rule.whenPresent())) return Problem.MISSING;
        var candidate = candidates.get(0);
        if (candidate.protectedJar()) return Problem.PROTECTED;
        try {
            return verify(rule, candidate);
        } catch (IOException failure) {
            if (rule.requiredFile().isEmpty()) throw failure;
            LOGGER.debug("Cannot verify original archive {}", candidate.file(), failure);
            return Problem.UNREADABLE;
        }
    }

    private static Problem verify(Rule rule, Candidate candidate) throws Exception {
        if (!rule.versionRange().isEmpty()) {
            String version = candidate.version();
            if (version == null || version.isBlank() || version.contains("${")) return Problem.VERSION;
            var range = VersionRange.createFromVersionSpec(rule.versionRange());
            if (!range.containsVersion(new DefaultArtifactVersion(version))) return Problem.VERSION;
        }
        if (!rule.marker().isEmpty()) {
            try (JarFile jar = new JarFile(candidate.file().toFile(), false)) {
                if (jar.getEntry(rule.marker()) == null) return Problem.MARKER;
            }
        }
        if (!rule.sha256().isEmpty()) {
            var digest = MessageDigest.getInstance("SHA-256");
            try (var stream = new DigestInputStream(Files.newInputStream(candidate.file()), digest)) {
                stream.transferTo(java.io.OutputStream.nullOutputStream());
            }
            if (!rule.sha256().equalsIgnoreCase(HexFormat.of().formatHex(digest.digest()))) {
                String declared = rule.info().version();
                String actual = candidate.version();
                if (rule.versionRange().isEmpty() && !declared.isBlank() && actual != null && !actual.isBlank()
                        && !actual.contains("$") && !declared.equals(actual)) return Problem.VERSION;
                return Problem.HASH;
            }
        }
        if (!rule.requiredFile().isEmpty() && !rule.requiredFile().equals(candidate.file().getFileName().toString())) {
            return Problem.NAME;
        }
        return null;
    }
}
