package org.hp.hpslib.archive;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/** 按附属和目标模组共同定位已验证的原包。按需打开，使用完毕后关闭。 */
public final class OriginalArchive implements AutoCloseable {
    private static final String PREFIX = "hpslib.original.";
    private static final int NESTED_ENTRY_LIMIT = 16 * 1024 * 1024;
    private static final long NESTED_TOTAL_LIMIT = 128L * 1024 * 1024;
    private final Path path;
    private final ZipFile zip;

    private OriginalArchive(Path path, ZipFile zip) {
        this.path = path;
        this.zip = zip;
    }

    /** 判断发现阶段是否选中了这个原包。 */
    public static boolean available(String owner, String target) {
        return System.getProperty(key(owner, target)) != null;
    }

    public static OriginalArchive open(String owner, String target) throws IOException {
        String selection = System.getProperty(key(owner, target));
        if (selection == null) throw new FileNotFoundException("No selected archive for " + target);
        String[] fields = selection.split(":", 3);
        if (fields.length != 3) throw new IOException("Invalid archive selection");
        Path path = Path.of(fields[2]).toAbsolutePath().normalize();
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                || !fields[0].equals(Long.toString(Files.size(path)))
                || !fields[1].equals(Long.toString(Files.getLastModifiedTime(path).toMillis()))) {
            throw new IOException("Original archive changed: " + target);
        }
        return new OriginalArchive(path, new ZipFile(path.toFile()));
    }

    private static String key(String owner, String target) {
        if (!owner.matches("[a-z][a-z0-9_]{1,63}") || !target.matches("[a-z][a-z0-9_]{1,63}")) throw new IllegalArgumentException("Invalid mod ID");
        return PREFIX + owner + "." + target;
    }

    private static boolean allowed(String path) {
        return (path.startsWith("assets/") || path.startsWith("data/") || path.equals("pack.mcmeta"))
                && !path.contains("\\") && !path.contains("//") && !path.contains(":")
                && !path.contains("/./") && !path.contains("/../") && !path.endsWith("/..")
                && !path.endsWith("/.") && !path.endsWith(".class") && !path.endsWith(".jar")
                && path.indexOf('\0') < 0;
    }

    private static boolean validNestedJarPath(String nestedJarPath) {
        return nestedJarPath != null
                && nestedJarPath.startsWith("META-INF/jarjar/")
                && nestedJarPath.endsWith(".jar")
                && nestedJarPath.length() > "META-INF/jarjar/.jar".length()
                && !nestedJarPath.contains("..")
                && !nestedJarPath.contains("\\")
                && !nestedJarPath.contains("//")
                && !nestedJarPath.contains(":")
                && nestedJarPath.indexOf('\0') < 0;
    }

    /** 返回经 HPSlib 校验（非符号链接、大小与修改时间一致、锁定哈希通过）的原包本地只读路径。 */
    public Path verifiedPath() {
        return path;
    }

    public boolean contains(String path) {
        if (!allowed(path)) return false;
        ZipEntry entry = zip.getEntry(path);
        return entry != null && !entry.isDirectory();
    }

    /** 目录前缀示例为 assets/ 或 data/example/。空前缀列出全部允许的资源。 */
    public List<String> list(String prefix) {
        return zip.stream().filter(e -> !e.isDirectory()).map(ZipEntry::getName)
                .filter(name -> name.startsWith(prefix) && allowed(name)).sorted().toList();
    }

    public InputStream openStream(String path) throws IOException {
        if (!allowed(path)) throw new IllegalArgumentException("Invalid resource path: " + path);
        ZipEntry entry = zip.getEntry(path);
        if (entry == null || entry.isDirectory()) throw new FileNotFoundException(path);
        return zip.getInputStream(entry);
    }

    /** 大文件应通过流读取。 */
    public byte[] read(String path) throws IOException {
        try (var input = openStream(path)) {
            int limit = 64 * 1024 * 1024;
            byte[] data = input.readNBytes(limit + 1);
            if (data.length > limit) throw new IOException("Resource exceeds 64 MiB: " + path);
            return data;
        }
    }

    /**
     * 流式读取已校验原包中指定 META-INF/jarjar/*.jar 内的允许资源条目（仅限 assets/、data/、pack.mcmeta），
     * 绝不提取 .class 或再嵌套的 .jar，单条目上限 16 MiB，总计上限 128 MiB，返回按键名有序的只读映射。
     */
    public Map<String, byte[]> readNestedAssets(String nestedJarPath, String prefix) throws IOException {
        if (!validNestedJarPath(nestedJarPath)) {
            throw new IllegalArgumentException("Invalid nested archive path: " + nestedJarPath);
        }
        if (prefix == null) {
            throw new IllegalArgumentException("Invalid resource prefix");
        }
        ZipEntry nested = zip.getEntry(nestedJarPath);
        if (nested == null || nested.isDirectory()) {
            throw new FileNotFoundException(nestedJarPath);
        }
        Map<String, byte[]> assets = new TreeMap<>();
        long total = 0L;
        try (var zin = new ZipInputStream(zip.getInputStream(nested))) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                if (!name.startsWith(prefix) || !allowed(name)) continue;
                long remaining = NESTED_TOTAL_LIMIT - total;
                int readCap = (int) Math.min(NESTED_ENTRY_LIMIT + 1L, remaining + 1L);
                byte[] data = zin.readNBytes(readCap);
                if (data.length > NESTED_ENTRY_LIMIT) {
                    throw new IOException("Nested resource exceeds 16 MiB: " + name);
                }
                total += data.length;
                if (total > NESTED_TOTAL_LIMIT) {
                    throw new IOException("Nested resources exceed 128 MiB: " + nestedJarPath);
                }
                assets.put(name, data);
            }
        }
        return Collections.unmodifiableMap(assets);
    }

    @Override
    public void close() throws IOException {
        zip.close();
    }
}
