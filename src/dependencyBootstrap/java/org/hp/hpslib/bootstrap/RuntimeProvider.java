package org.hp.hpslib.bootstrap;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.jar.JarFile;

/** 服务层协议第一版。只允许规则描述指定的游戏包参与发现。 */
public final class RuntimeProvider {
    static final String RULES = "META-INF/hpslib/v1/26.1.2-neoforge/rules.properties";
    static final String SERVICE = "META-INF/services/net.neoforged.neoforgespi.locating.IModFileCandidateLocator";
    static final String KEY = "hpslib.selection.26.1.2-neoforge.";
    private static final Set<String> PROTECTED = Set.of("minecraft", "forge", "neoforge", "hpslib");

    private RuntimeProvider() {}

    public static Object[] connect(Class<?> anchor) throws IOException {
        try (var input = anchor.getResourceAsStream("/" + RULES)) {
            var config = parse(input);
            if (!anchor.getName().equals(config.namespace() + ".RuntimeLink") ||
                    anchor.getResource("/" + config.game()) == null) throw new IOException("Invalid add-on " + config.owner());
            return new Object[]{new ModExclusionBootstrap(config.owner()), new DependencyBootstrap(anchor, config)};
        }
    }

    record Config(String owner, String ownerDisplayName, String target, String marker, Set<String> dependencies,
                  List<ModExclusionBootstrap.Rule> rules) {
        String namespace() { return "org.hp.hpslib.bootstrap.addon_" + owner; }
        String game() { return "META-INF/hpslib/" + owner + "/game.jar"; }
        Config withOwnerDisplayName(String displayName) {
            return new Config(owner, displayName, target, marker, dependencies, rules);
        }
    }

    static Config read(JarFile jar) throws IOException {
        var entry = jar.getJarEntry(RULES);
        if (entry == null || jar.getJarEntry(SERVICE) == null) return null;
        Config config;
        try (var in = jar.getInputStream(entry)) {
            config = parse(in);
        }
        String locator = config.namespace() + ".ArchiveLocator";
        try (var in = jar.getInputStream(jar.getJarEntry(SERVICE))) {
            if (!new String(in.readNBytes(512), StandardCharsets.UTF_8).strip().equals(locator)
                    || jar.getEntry(locator.replace('.', '/') + ".class") == null
                    || jar.getEntry(config.game()) == null) throw new IOException("Incomplete HPSlib add-on " + config.owner());
        }
        if (config.ownerDisplayName().isEmpty()) {
            String embedded = ArchiveDiagnostic.readEmbeddedDisplayName(jar, config.game(), config.owner());
            if (!embedded.isEmpty()) config = config.withOwnerDisplayName(embedded);
        }
        return config;
    }

    private static String id(String value) throws IOException {
        if (!value.matches("[a-z][a-z0-9_]{1,63}") || PROTECTED.contains(value)) throw new IOException("Protected or invalid ID: " + value);
        return value;
    }

    private static Config parse(InputStream stream) throws IOException {
        if (stream == null) throw new IOException("Missing HPSlib rules");
        Properties p = new Properties();
        p.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        String owner = id(p.getProperty("owner", ""));
        String ownerDisplayName = ArchiveDiagnostic.clean(p.getProperty("ownerDisplayName", ""), 96);
        String target = p.getProperty("target", "");
        String marker = p.getProperty("marker", "");
        Set<String> dependencies = new HashSet<>();
        if (!target.isEmpty()) {
            if (owner.equals(id(target)) || !marker.endsWith(".class")) throw new IOException("Invalid dependency target");
            for (String dep : p.getProperty("dependencies", "").split(",")) {
                if (owner.equals(id(dep)) || target.equals(dep) || !dependencies.add(dep)) throw new IOException("Invalid dependency " + dep);
            }
        }
        var rules = new ArrayList<ModExclusionBootstrap.Rule>();
        var seen = new HashSet<String>();
        int count = Integer.parseInt(p.getProperty("count", "0"));
        for (int i = 0; i < count; i++) {
            String[] r = p.getProperty("rule." + i, "").split("\\|", -1);
            String allowNestedRaw = p.getProperty("rule." + i + ".allowNested", "false");
            if (r.length != 7 || owner.equals(id(r[0])) || !seen.add(r[0]) ||
                    (!r[4].isEmpty() && id(r[4]).equals(r[0])) || !Set.of("true","false").contains(r[5]) ||
                    !Set.of("true","false").contains(allowNestedRaw)) {
                throw new IOException("Invalid archive rule " + owner + "/" + i);
            }
            rules.add(new ModExclusionBootstrap.Rule(r[0], r[1], r[2], r[3], r[4], Boolean.parseBoolean(r[5]), r[6],
                    Boolean.parseBoolean(allowNestedRaw), ArchiveDiagnostic.Info.read(p, i, r)));
        }
        if (rules.isEmpty() && dependencies.isEmpty()) throw new IOException("No rules for " + owner);
        return new Config(owner, ownerDisplayName, target, marker, Set.copyOf(dependencies), List.copyOf(rules));
    }
}
