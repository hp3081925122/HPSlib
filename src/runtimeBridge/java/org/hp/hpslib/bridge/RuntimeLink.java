package org.hp.hpslib.bridge;

import net.neoforged.fml.ModLoadingIssue;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.locating.IDiscoveryPipeline;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 只连接本机同一游戏版本的 HPSlib。公共实现与游戏层隔离，附属不复制实现。 */
final class RuntimeLink extends ClassLoader {
    private static final String ROOT = "META-INF/hpslib/runtime/v1/1.21.1-neoforge/";
    private static final String KEY = "hpslib.bridge.v1.1.21.1-neoforge";
    private static final String OWNER_NAME = "__OWNER_NAME__";
    private static final String MIN_VERSION = "__MIN_VERSION__";
    private static final Pattern VERSION_LINE = Pattern.compile("(?m)^\\s*version\\s*=\\s*\"([^\"]+)\"");
    private static Object[] locators;
    private static String failureMessage;
    private static boolean reported;
    private final Map<String, byte[]> classes = new HashMap<>();

    private static final class FriendlyError extends IOException {
        FriendlyError(String message) { super(message); }
    }

    static synchronized Object tryGet(int index, IDiscoveryPipeline pipeline) {
        if (locators != null) return locators[index];
        if (failureMessage == null) {
            try {
                var loader = new RuntimeLink();
                locators = (Object[]) loader.loadClass("org.hp.hpslib.bootstrap.RuntimeProvider")
                        .getMethod("connect", Class.class).invoke(null, RuntimeLink.class);
                return locators[index];
            } catch (FriendlyError friendly) {
                failureMessage = friendly.getMessage();
            } catch (ReflectiveOperationException | IOException | LinkageError error) {
                failureMessage = formatError(chinese(), null, null);
            }
        }
        if (failureMessage != null && !reported && pipeline != null) {
            reported = true;
            pipeline.addIssue(ModLoadingIssue.error("{0}", failureMessage));
        }
        return null;
    }

    private RuntimeLink() throws IOException {
        super(RuntimeLink.class.getClassLoader());
        Path mods = FMLPaths.MODSDIR.get().toAbsolutePath().normalize();
        boolean zh = chinese();
        synchronized (System.getProperties()) {
            String cached = System.getProperty(KEY);
            Path found = null;
            if (cached == null) {
                List<Path> matches = new ArrayList<>();
                try (var paths = Files.list(mods)) {
                    for (Path file : paths.filter(RuntimeLink::regularJar).sorted().toList()) {
                        try (var jar = new JarFile(file.toFile(), false)) {
                            if (isHpslib(jar)) matches.add(file);
                        } catch (IOException ignored) {
                            // 跳过无法打开的文件。
                        }
                    }
                }
                if (matches.size() > 1) {
                    String names = matches.stream().map(p -> p.getFileName().toString())
                            .collect(Collectors.joining(zh ? "、" : ", "));
                    throw new FriendlyError(formatDuplicate(zh, names));
                }
                if (!matches.isEmpty()) found = matches.get(0);
            } else {
                found = Path.of(cached);
            }
            if (found == null || !mods.equals(found.getParent()) || !regularJar(found)) {
                throw new FriendlyError(formatError(zh, null, null));
            }
            try (var jar = new JarFile(found.toFile(), false)) {
                if (!isHpslib(jar)) throw new FriendlyError(formatError(zh, null, null));
                // 先核对运行时入口、旧版清单和扩展原包支持，避免把库版本过低误报为原包损坏或直接崩溃。
                var manifest = jar.getManifest();
                boolean forgeTomlOk = !"true".equals("__FORGE_TOML__") || (manifest != null
                        && "true".equals(manifest.getMainAttributes().getValue("HPSlib-Forge-Toml")));
                boolean extendedArchiveOk = !"true".equals("__EXTENDED_ARCHIVE__") || (manifest != null
                        && "true".equals(manifest.getMainAttributes().getValue("HPSlib-Extended-Archive")));
                if (!provider(jar) || !forgeTomlOk || !extendedArchiveOk) {
                    throw new FriendlyError(formatError(zh, readVersion(jar), found.getFileName().toString()));
                }
                String prefix = ROOT + "org/hp/hpslib/bootstrap/";
                for (var entry : jar.stream().filter(e -> e.getName().startsWith(prefix)
                        && e.getName().endsWith(".class")).toList()) {
                    String name = entry.getName();
                    try (var input = jar.getInputStream(entry)) {
                        classes.put(name.substring(ROOT.length(), name.length() - 6).replace('/', '.'), input.readAllBytes());
                    }
                }
            }
            System.setProperty(KEY, found.toString());
        }
    }

    private static boolean regularJar(Path file) {
        return file.getFileName().toString().endsWith(".jar") && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS);
    }

    private static boolean isHpslib(JarFile jar) {
        return jar.getEntry("org/hp/hpslib/Hpslib.class") != null
                && jar.getEntry("META-INF/neoforge.mods.toml") != null;
    }

    private static boolean provider(JarFile jar) {
        return jar.getEntry(ROOT + "org/hp/hpslib/bootstrap/RuntimeProvider.class") != null;
    }

    private static String readVersion(JarFile jar) {
        try {
            var entry = jar.getJarEntry("META-INF/neoforge.mods.toml");
            if (entry != null && entry.getSize() <= 256 * 1024) {
                String text;
                try (var in = jar.getInputStream(entry)) {
                    text = new String(in.readNBytes(256 * 1024), StandardCharsets.UTF_8);
                }
                Matcher m = VERSION_LINE.matcher(text);
                if (m.find()) {
                    String v = m.group(1).strip();
                    if (!v.isEmpty() && !v.contains("${")) return v;
                }
            }
            var manifest = jar.getManifest();
            if (manifest != null) {
                String v = manifest.getMainAttributes().getValue("Implementation-Version");
                if (v != null && !v.isBlank()) return v.strip();
            }
        } catch (IOException ignored) {
            // 读取版本号失败时按版本过低处理。
        }
        return "";
    }

    private static boolean chinese() {
        Path options = FMLPaths.MODSDIR.get().resolveSibling("options.txt");
        if (Files.isRegularFile(options)) {
            try (var lines = Files.lines(options)) {
                var lang = lines.limit(2048).filter(s -> s.startsWith("lang:")).findFirst();
                if (lang.isPresent()) return lang.get().toLowerCase(Locale.ROOT).startsWith("lang:zh");
            } catch (IOException | java.io.UncheckedIOException ignored) {
                // 配置不可读时回退系统语言。
            }
        }
        return "zh".equals(Locale.getDefault().getLanguage());
    }

    private static String formatError(boolean zh, String actualVersion, String fileName) {
        String addon = OWNER_NAME.isBlank() ? "__OWNER__" : OWNER_NAME;
        if (actualVersion == null) {
            return zh
                    ? "模组 §e" + addon + "§r 需要 §6HPSlib§r §o" + MIN_VERSION + " 及以上§r\n§7目前 §6HPSlib§r§7 是 §o未安装§r"
                    : "Mod §e" + addon + "§r requires §6HPSlib§r §o" + MIN_VERSION + " or above§r\n§7Currently, §6HPSlib§r§7 is §onot installed§r";
        }
        String shown = actualVersion.isBlank()
                ? (zh ? (fileName == null ? "版本过低" : fileName + "（版本过低）") : (fileName == null ? "outdated" : fileName + " (outdated)"))
                : actualVersion;
        return zh
                ? "模组 §e" + addon + "§r 需要 §6HPSlib§r §o" + MIN_VERSION + " 及以上§r\n§7目前 §6HPSlib§r§7 是 §o" + shown + "§r"
                : "Mod §e" + addon + "§r requires §6HPSlib§r §o" + MIN_VERSION + " or above§r\n§7Currently, §6HPSlib§r§7 is §o" + shown + "§r";
    }

    private static String formatDuplicate(boolean zh, String files) {
        String addon = OWNER_NAME.isBlank() ? "__OWNER__" : OWNER_NAME;
        return zh
                ? "模组 §e" + addon + "§r 检测到多个 §6HPSlib§r 文件\n§7目前重复文件：§o" + files + "§r"
                : "Mod §e" + addon + "§r found multiple §6HPSlib§r files\n§7Currently found duplicates: §o" + files + "§r";
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        byte[] bytes = classes.remove(name);
        if (bytes == null) throw new ClassNotFoundException(name);
        return defineClass(name, bytes, 0, bytes.length);
    }
}
