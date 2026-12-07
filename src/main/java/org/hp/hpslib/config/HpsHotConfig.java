package org.hp.hpslib.config;

import net.minecraft.util.Mth;
import net.minecraftforge.fml.loading.FMLPaths;
import org.hp.hpslib.Hpslib;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

// 通用轻量键值热重载配置器（1.20.1 Forge）：
// 首次读取自动生成默认配置文件，之后按 500ms 节流检查文件修改时间与大小，无改动时零磁盘 IO，解析异常自动回退默认值。
public final class HpsHotConfig<T> {
    public static final long DEFAULT_RELOAD_INTERVAL_MS = 500L;

    private final Path filePath;
    private final String defaultContent;
    private final Supplier<T> defaultsSupplier;
    private final Function<Map<String, String>, T> parser;
    private final long reloadIntervalMs;

    private volatile CachedSnapshot<T> cached;
    private volatile long lastCheckMillis;

    public HpsHotConfig(
            Path filePath,
            String defaultContent,
            Supplier<T> defaultsSupplier,
            Function<Map<String, String>, T> parser
    ) {
        this(filePath, defaultContent, defaultsSupplier, parser, DEFAULT_RELOAD_INTERVAL_MS);
    }

    public HpsHotConfig(
            Path filePath,
            String defaultContent,
            Supplier<T> defaultsSupplier,
            Function<Map<String, String>, T> parser,
            long reloadIntervalMs
    ) {
        this.filePath = Objects.requireNonNull(filePath, "filePath");
        this.defaultContent = Objects.requireNonNull(defaultContent, "defaultContent");
        this.defaultsSupplier = Objects.requireNonNull(defaultsSupplier, "defaultsSupplier");
        this.parser = Objects.requireNonNull(parser, "parser");
        this.reloadIntervalMs = Math.max(50L, reloadIntervalMs);
    }

    // 返回位于 config/hpslib/ 目录下的标准配置文件路径。
    public static Path hpslibFile(String fileName) {
        return FMLPaths.CONFIGDIR.get().resolve(Hpslib.MOD_ID).resolve(Objects.requireNonNull(fileName, "fileName"));
    }

    // 返回当前配置文件路径。
    public Path path() {
        return this.filePath;
    }

    // 获取最新配置快照（带节流缓存与文件变更热重载）。
    public T get() {
        long now = System.currentTimeMillis();
        CachedSnapshot<T> snapshot = this.cached;
        if (snapshot != null && now - this.lastCheckMillis < this.reloadIntervalMs) {
            return snapshot.value();
        }
        this.lastCheckMillis = now;
        try {
            if (!Files.exists(this.filePath)) {
                ensureDefaultFile();
            }
            long mtime = Files.exists(this.filePath) ? Files.getLastModifiedTime(this.filePath).toMillis() : -1L;
            long size = Files.exists(this.filePath) ? Files.size(this.filePath) : -1L;
            if (snapshot != null && snapshot.lastModifiedMillis() == mtime && snapshot.fileSize() == size) {
                return snapshot.value();
            }
            synchronized (this) {
                snapshot = this.cached;
                if (snapshot != null && snapshot.lastModifiedMillis() == mtime && snapshot.fileSize() == size) {
                    return snapshot.value();
                }
                T loaded = parseFile();
                long finalMtime = Files.exists(this.filePath) ? Files.getLastModifiedTime(this.filePath).toMillis() : mtime;
                long finalSize = Files.exists(this.filePath) ? Files.size(this.filePath) : size;
                this.cached = new CachedSnapshot<>(loaded, finalMtime, finalSize);
                return loaded;
            }
        } catch (Exception e) {
            Hpslib.LOGGER.warn("Failed to read hot config {}, falling back to defaults: {}", this.filePath, e.getMessage());
            T fallback = this.defaultsSupplier.get();
            this.cached = new CachedSnapshot<>(fallback, -1L, -1L);
            return fallback;
        }
    }

    // 主动失效缓存，强制下次读取重新加载文件。
    public void invalidate() {
        this.cached = null;
        this.lastCheckMillis = 0L;
    }

    private void ensureDefaultFile() {
        try {
            Path parent = this.filePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(this.filePath, this.defaultContent, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        } catch (Exception ignored) {
        }
    }

    private T parseFile() {
        if (!Files.exists(this.filePath)) {
            return this.defaultsSupplier.get();
        }
        try {
            List<String> lines = Files.readAllLines(this.filePath, StandardCharsets.UTF_8);
            Map<String, String> map = parseKeyValueLines(lines, true);
            T parsed = this.parser.apply(map);
            return parsed != null ? parsed : this.defaultsSupplier.get();
        } catch (Exception e) {
            Hpslib.LOGGER.warn("Failed to parse hot config {}: {}", this.filePath, e.getMessage());
            return this.defaultsSupplier.get();
        }
    }

    // ==================== 通用键值与类型解析工具 ====================

    // 解析简单 key=value 文本行，自动忽略注释、空行并剥离引号与行尾 # 注释。
    public static Map<String, String> parseKeyValueLines(@Nullable List<String> lines, boolean lowercaseKeys) {
        Map<String, String> values = new HashMap<>();
        if (lines == null) {
            return values;
        }
        for (String rawLine : lines) {
            if (rawLine == null) {
                continue;
            }
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq).trim();
            if (lowercaseKeys) {
                key = key.toLowerCase(Locale.ROOT);
            }
            String val = stripValue(line.substring(eq + 1).trim());
            values.put(key, val);
        }
        return values;
    }

    // 解析布尔配置项（兼容 true/false、1/0、yes/no、on/off）。
    public static boolean parseBoolean(@Nullable String raw, boolean fallback) {
        if (raw == null || raw.isEmpty()) {
            return fallback;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "true", "1", "yes", "on" -> true;
            case "false", "0", "no", "off" -> false;
            default -> fallback;
        };
    }

    // 解析整型配置项并限制在 [min, max] 范围内。
    public static int parseInt(@Nullable String raw, int fallback, int min, int max) {
        if (raw == null || raw.isEmpty()) {
            return fallback;
        }
        try {
            return Mth.clamp(Integer.parseInt(raw.trim()), min, max);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    // 解析浮点配置项并限制在 [min, max] 范围内（过滤 NaN 与无穷大）。
    public static float parseFloat(@Nullable String raw, float fallback, float min, float max) {
        if (raw == null || raw.isEmpty()) {
            return fallback;
        }
        try {
            float parsed = Float.parseFloat(raw.trim());
            if (!Float.isFinite(parsed)) {
                return fallback;
            }
            return Mth.clamp(parsed, min, max);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    // 解析双精度浮点配置项并限制在 [min, max] 范围内（过滤 NaN 与无穷大）。
    public static double parseDouble(@Nullable String raw, double fallback, double min, double max) {
        if (raw == null || raw.isEmpty()) {
            return fallback;
        }
        try {
            double parsed = Double.parseDouble(raw.trim());
            if (!Double.isFinite(parsed)) {
                return fallback;
            }
            return Mth.clamp(parsed, min, max);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    // 解析 ARGB/RGB 十六进制颜色（支持 #AARRGGBB、#RRGGBB、0xAARRGGBB、0xRRGGBB）。
    public static @Nullable Integer parseColor(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return null;
        }
        if (text.startsWith("#")) {
            text = text.substring(1);
        } else if (text.startsWith("0x") || text.startsWith("0X")) {
            text = text.substring(2);
        }
        if (text.length() == 6) {
            text = "FF" + text;
        } else if (text.length() != 8) {
            return null;
        }
        try {
            return (int) Long.parseLong(text, 16);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String stripValue(String raw) {
        String s = raw;
        if (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'")))) {
            return s.substring(1, s.length() - 1).trim();
        }
        int hash = s.indexOf('#');
        if (hash >= 0 && !(hash == 0 && isHexColorPrefix(s))) {
            s = s.substring(0, hash).trim();
        }
        return s;
    }

    private static boolean isHexColorPrefix(String s) {
        int len = s.length();
        return len == 7 || len == 9;
    }

    private record CachedSnapshot<T>(T value, long lastModifiedMillis, long fileSize) {
    }
}
