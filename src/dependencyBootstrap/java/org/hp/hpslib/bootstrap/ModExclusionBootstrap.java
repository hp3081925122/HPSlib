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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/** 在常规模组目录扫描前匹配独立文件。所有启用的附属共享一次匹配。 */
public final class ModExclusionBootstrap extends AbstractJarFileModLocator {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String TOML = "META-INF/mods.toml";
    private static final String ALT_TOML = "META-INF/neoforge.mods.toml";
    private static final String MCMOD_INFO = "mcmod.info";
    private static final int MAX_METADATA_BYTES = 1024 * 1024;
    static final String FAILURE = RuntimeProvider.KEY + "!archiveError";
    static final String ERROR_SEP = "\u001E";
    private final String owner;

    record Rule(String target, String marker, String versionRange, String sha256,
                          String whenPresent, boolean exclude, String requiredFile, boolean allowNested,
                          ArchiveDiagnostic.Info info) {}

    record Candidate(Path file, String version, String displayName, boolean hardProtected, boolean hasNested) {}

    private record ModMeta(String id, String version, String displayName) {}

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
            if (System.getProperty(FAILURE) != null || System.getProperty(RuntimeProvider.KEY + owner) != null) return;
            try {
                List<String> errors = discoverAll(exclude);
                if (!errors.isEmpty()) {
                    System.setProperty(FAILURE, String.join(ERROR_SEP, errors));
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
        LOGGER.info("HPSlib runtime 1.13.0 shared discovery for {}", owners);
        Map<String, List<Candidate>> index = new HashMap<>();
        // 跨加载器或旧版原包仅作为锁定哈希的原包候选，不能满足条件模组检查。
        Map<String, List<Candidate>> legacy = new HashMap<>();
        if (!wanted.isEmpty()) for (Path path : jars) inspect(path, wanted, pinned, index, legacy);
        var errors = new ArrayList<String>();
        var choices = new LinkedHashMap<Selection, Path>();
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

    private static boolean isBaseHardProtected(JarFile jar, Manifest manifest) {
        return jar.getEntry("META-INF/coremods.json") != null
                || jar.getEntry("module-info.class") != null
                || (manifest != null && manifest.getMainAttributes().getValue("FMLCorePlugin") != null)
                || jar.stream().anyMatch(e -> !e.isDirectory() && e.getName().startsWith("META-INF/services/"));
    }

    private static String readLimitedUtf8(JarFile jar, JarEntry entry) throws IOException {
        if (entry.getSize() > MAX_METADATA_BYTES) return null;
        try (var stream = jar.getInputStream(entry)) {
            byte[] data = stream.readNBytes(MAX_METADATA_BYTES + 1);
            if (data.length > MAX_METADATA_BYTES) return null;
            return new String(data, StandardCharsets.UTF_8);
        }
    }

    private static void inspect(Path file, Set<String> nativeIds, Set<String> pinned,
                                Map<String, List<Candidate>> nativeIndex, Map<String, List<Candidate>> legacy) {
        try (JarFile jar = new JarFile(file.toFile(), false)) {
            var metadata = jar.getJarEntry(TOML);
            if (metadata != null) {
                inspectToml(file, jar, metadata, nativeIds, nativeIndex);
                return;
            }
            if (pinned.isEmpty()) return;
            var altToml = jar.getJarEntry(ALT_TOML);
            if (altToml != null) {
                inspectToml(file, jar, altToml, pinned, legacy);
                return;
            }
            var mcmodInfo = jar.getJarEntry(MCMOD_INFO);
            if (mcmodInfo != null) {
                inspectMcmodInfo(file, jar, mcmodInfo, pinned, legacy);
            }
        } catch (IOException | RuntimeException failure) {
            LOGGER.debug("Skipping unreadable archive {}", file, failure);
        }
    }

    private static void inspectToml(Path file, JarFile jar, JarEntry metadata, Set<String> wanted,
                                    Map<String, List<Candidate>> index) throws IOException {
        String text = readLimitedUtf8(jar, metadata);
        if (text == null || wanted.stream().noneMatch(text::contains)) return;
        List<? extends UnmodifiableConfig> mods = TomlFormat.instance().createParser()
                .parse(text).get("mods");
        if (mods == null) return;
        var manifest = jar.getManifest();
        boolean hardProtected = mods.size() != 1 || isBaseHardProtected(jar, manifest);
        boolean hasNested = hasNestedJars(jar);
        for (var mod : mods) {
            String id = mod.get("modId");
            if (id == null || !wanted.contains(id)) continue;
            String version = mod.getOrElse("version", "");
            if ("${file.jarVersion}".equals(version) && manifest != null) {
                version = manifest.getMainAttributes().getValue("Implementation-Version");
            }
            String displayName = mod.getOrElse("displayName", "");
            index.computeIfAbsent(id, ignored -> new ArrayList<>())
                    .add(new Candidate(file, version, displayName, hardProtected, hasNested));
        }
    }

    private static void inspectMcmodInfo(Path file, JarFile jar, JarEntry metadata, Set<String> wanted,
                                         Map<String, List<Candidate>> index) throws IOException {
        String text = readLimitedUtf8(jar, metadata);
        if (text == null || wanted.stream().noneMatch(text::contains)) return;
        var manifest = jar.getManifest();
        List<ModMeta> mods = parseMcmodInfo(text, manifest);
        if (mods.isEmpty()) return;
        boolean hardProtected = mods.size() != 1 || isBaseHardProtected(jar, manifest);
        boolean hasNested = hasNestedJars(jar);
        for (var mod : mods) {
            if (!wanted.contains(mod.id())) continue;
            index.computeIfAbsent(mod.id(), ignored -> new ArrayList<>())
                    .add(new Candidate(file, mod.version(), mod.displayName(), hardProtected, hasNested));
        }
    }

    /** 解析 1.12.2 Forge 的 mcmod.info（纯 JDK，支持数组根与 {"modList":[...]} 对象根）。 */
    static List<ModMeta> parseMcmodInfo(String text, Manifest manifest) {
        Object root = McmodJson.parse(text);
        List<?> rawList = null;
        if (root instanceof List<?> list) {
            rawList = list;
        } else if (root instanceof Map<?, ?> map && map.get("modList") instanceof List<?> list) {
            rawList = list;
        }
        if (rawList == null) return List.of();
        List<ModMeta> result = new ArrayList<>();
        for (Object item : rawList) {
            if (!(item instanceof Map<?, ?> entry)) continue;
            if (!(entry.get("modid") instanceof String id) || id.isBlank()) continue;
            String version = entry.get("version") instanceof String v ? v : "";
            if (("${file.jarVersion}".equals(version) || "${version}".equals(version)) && manifest != null) {
                String impl = manifest.getMainAttributes().getValue("Implementation-Version");
                if (impl != null && !impl.isBlank()) version = impl;
            }
            String displayName = entry.get("name") instanceof String n ? n : "";
            result.add(new ModMeta(id, version, displayName));
        }
        return result;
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
        if (candidate.hardProtected() || (candidate.hasNested() && (!rule.allowNested() || rule.sha256().isEmpty()))) {
            return Problem.PROTECTED;
        }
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

    /** 极简纯 JDK JSON 解析器，仅用于读取 1.12.2 mcmod.info，不引入额外运行期依赖。 */
    private static final class McmodJson {
        private static final int MAX_DEPTH = 32;
        private final String src;
        private int pos;

        private McmodJson(String src) {
            this.src = src;
        }

        static Object parse(String text) {
            McmodJson parser = new McmodJson(text);
            parser.skipWs();
            return parser.readValue(0);
        }

        private void skipWs() {
            while (pos < src.length()) {
                char c = src.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '\uFEFF') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        private Object readValue(int depth) {
            if (depth > MAX_DEPTH) throw new IllegalArgumentException("JSON nesting too deep");
            skipWs();
            if (pos >= src.length()) throw new IllegalArgumentException("Unexpected end of JSON");
            char c = src.charAt(pos);
            return switch (c) {
                case '{' -> readObject(depth + 1);
                case '[' -> readArray(depth + 1);
                case '"' -> readString();
                case 't' -> readLiteral("true", Boolean.TRUE);
                case 'f' -> readLiteral("false", Boolean.FALSE);
                case 'n' -> readLiteral("null", null);
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) yield readNumber();
                    throw new IllegalArgumentException("Unexpected character in JSON: " + c);
                }
            };
        }

        private Map<String, Object> readObject(int depth) {
            pos++;
            Map<String, Object> map = new LinkedHashMap<>();
            skipWs();
            if (pos < src.length() && src.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (pos < src.length()) {
                skipWs();
                if (pos >= src.length() || src.charAt(pos) != '"') {
                    throw new IllegalArgumentException("Expected string key in JSON object");
                }
                String key = readString();
                skipWs();
                if (pos >= src.length() || src.charAt(pos) != ':') {
                    throw new IllegalArgumentException("Expected ':' in JSON object");
                }
                pos++;
                Object value = readValue(depth);
                map.put(key, value);
                skipWs();
                if (pos >= src.length()) throw new IllegalArgumentException("Unterminated JSON object");
                char next = src.charAt(pos);
                if (next == ',') {
                    pos++;
                    skipWs();
                    if (pos < src.length() && src.charAt(pos) == '}') {
                        pos++;
                        return map;
                    }
                } else if (next == '}') {
                    pos++;
                    return map;
                } else {
                    throw new IllegalArgumentException("Expected ',' or '}' in JSON object");
                }
            }
            throw new IllegalArgumentException("Unterminated JSON object");
        }

        private List<Object> readArray(int depth) {
            pos++;
            List<Object> list = new ArrayList<>();
            skipWs();
            if (pos < src.length() && src.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (pos < src.length()) {
                list.add(readValue(depth));
                skipWs();
                if (pos >= src.length()) throw new IllegalArgumentException("Unterminated JSON array");
                char next = src.charAt(pos);
                if (next == ',') {
                    pos++;
                    skipWs();
                    if (pos < src.length() && src.charAt(pos) == ']') {
                        pos++;
                        return list;
                    }
                } else if (next == ']') {
                    pos++;
                    return list;
                } else {
                    throw new IllegalArgumentException("Expected ',' or ']' in JSON array");
                }
            }
            throw new IllegalArgumentException("Unterminated JSON array");
        }

        private String readString() {
            pos++;
            StringBuilder out = new StringBuilder();
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == '"') return out.toString();
                if (c == '\\') {
                    if (pos >= src.length()) throw new IllegalArgumentException("Unterminated JSON escape");
                    char esc = src.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> out.append(esc);
                        case 'b' -> out.append('\b');
                        case 'f' -> out.append('\f');
                        case 'n' -> out.append('\n');
                        case 'r' -> out.append('\r');
                        case 't' -> out.append('\t');
                        case 'u' -> {
                            if (pos + 4 > src.length()) throw new IllegalArgumentException("Invalid unicode escape");
                            out.append((char) Integer.parseInt(src.substring(pos, pos + 4), 16));
                            pos += 4;
                        }
                        default -> out.append(esc);
                    }
                } else {
                    out.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string");
        }

        private Object readLiteral(String literal, Object value) {
            if (!src.startsWith(literal, pos)) throw new IllegalArgumentException("Expected " + literal);
            pos += literal.length();
            return value;
        }

        private String readNumber() {
            int start = pos;
            if (src.charAt(pos) == '-') pos++;
            int digitsStart = pos;
            while (pos < src.length() && src.charAt(pos) >= '0' && src.charAt(pos) <= '9') pos++;
            if (pos == digitsStart) throw new IllegalArgumentException("Invalid JSON number");
            if (pos < src.length() && src.charAt(pos) == '.') {
                pos++;
                int fracStart = pos;
                while (pos < src.length() && src.charAt(pos) >= '0' && src.charAt(pos) <= '9') pos++;
                if (pos == fracStart) throw new IllegalArgumentException("Invalid JSON number fraction");
            }
            if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                pos++;
                if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) pos++;
                int expStart = pos;
                while (pos < src.length() && src.charAt(pos) >= '0' && src.charAt(pos) <= '9') pos++;
                if (pos == expStart) throw new IllegalArgumentException("Invalid JSON number exponent");
            }
            return src.substring(start, pos);
        }
    }
}
