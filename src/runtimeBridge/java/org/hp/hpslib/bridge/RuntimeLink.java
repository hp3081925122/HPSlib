package org.hp.hpslib.bridge;

import net.neoforged.fml.loading.FMLPaths;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.jar.JarFile;

/** 只连接本机同一游戏版本的 HPSlib。公共实现与游戏层隔离，附属不复制实现。 */
final class RuntimeLink extends ClassLoader {
    private static final String ROOT = "META-INF/hpslib/runtime/v1/1.21.1-neoforge/";
    private static final String KEY = "hpslib.bridge.v1.1.21.1-neoforge";
    private static Object[] locators;
    private final Map<String, byte[]> classes = new HashMap<>();

    static synchronized Object get(int index) {
        if (locators == null) {
            try {
                var loader = new RuntimeLink();
                locators = (Object[]) loader.loadClass("org.hp.hpslib.bootstrap.RuntimeProvider")
                        .getMethod("connect", Class.class).invoke(null, RuntimeLink.class);
            } catch (ReflectiveOperationException | IOException | LinkageError error) {
                throw new IllegalStateException("__OWNER__ requires HPSlib __MIN_VERSION__+ (1.21.1-neoforge) in mods/", error);
            }
        }
        return locators[index];
    }

    private RuntimeLink() throws IOException {
        super(RuntimeLink.class.getClassLoader());
        Path mods = FMLPaths.MODSDIR.get().toAbsolutePath().normalize();
        synchronized (System.getProperties()) {
            String cached = System.getProperty(KEY);
            Path found = null;
            if (cached == null) {
                try (var paths = Files.list(mods)) {
                    for (Path file : paths.filter(RuntimeLink::regularJar).toList()) {
                        try (var jar = new JarFile(file.toFile(), false)) {
                            if (!provider(jar)) continue;
                        } catch (IOException ignored) {
                            continue;
                        }
                        if (found != null) throw new IOException("Multiple HPSlib providers: " + found + " and " + file);
                        found = file;
                    }
                }
            } else {
                found = Path.of(cached);
            }
            if (found == null || !mods.equals(found.getParent()) || !regularJar(found)) {
                throw new IOException("Missing HPSlib runtime for 1.21.1-neoforge");
            }
            try (var jar = new JarFile(found.toFile(), false)) {
                if (!provider(jar)) throw new IOException("Invalid HPSlib runtime " + found);
                // 先核对旧版清单支持，避免把库版本不匹配误报为原包损坏。
                if ("true".equals("__FORGE_TOML__") && (jar.getManifest() == null ||
                        !"true".equals(jar.getManifest().getMainAttributes().getValue("HPSlib-Forge-Toml")))) {
                    throw new IOException("HPSlib lacks Forge archive support: " + found);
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

    private static boolean provider(JarFile jar) {
        return jar.getEntry(ROOT + "org/hp/hpslib/bootstrap/RuntimeProvider.class") != null
                && jar.getEntry("org/hp/hpslib/Hpslib.class") != null
                && jar.getEntry("META-INF/neoforge.mods.toml") != null;
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        byte[] bytes = classes.remove(name);
        if (bytes == null) throw new ClassNotFoundException(name);
        return defineClass(name, bytes, 0, bytes.length);
    }
}
