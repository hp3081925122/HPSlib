package org.hp.hpslib.render;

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

// 统一管理 HPSlib 共享界面外观主题（默认使用可被资源包替换的半透明九宫格贴图，并支持热重载配置与单模组局部覆写）。
public final class HpslibUiTheme {
    public static final String DEFAULT_PANEL_TEXTURE = "hpslib:textures/gui/panel_background.png";
    public static final String DEFAULT_SLOT_TEXTURE = "hpslib:textures/gui/slot_frame.png";
    public static final String DEFAULT_SCROLLBAR_TRACK_TEXTURE = "hpslib:textures/gui/scrollbar_track.png";
    public static final String DEFAULT_SCROLLBAR_THUMB_TEXTURE = "hpslib:textures/gui/scrollbar_thumb.png";

    private static final long RELOAD_CHECK_INTERVAL_MS = 500L;

    private static final String DEFAULT_CONFIG_CONTENT = """
            # HPSlib 共享界面外观配置 / HPSlib shared UI appearance configuration
            # 修改保存后约 0.5 秒自动生效，无需重启游戏 / Changes apply automatically within ~0.5s without restarting
            #
            # 资源包作者可直接覆盖以下内置半透明九宫格贴图以适配深色或主题材质包：
            # Resource pack authors can directly override these built-in translucent nine-slice textures:
            #   assets/hpslib/textures/gui/panel_background.png (16x16, 2px border)
            #   assets/hpslib/textures/gui/slot_frame.png (18x18)
            #   assets/hpslib/textures/gui/scrollbar_track.png (14x14, 2px border)
            #   assets/hpslib/textures/gui/scrollbar_thumb.png (12x14, 2px border)

            # 面板背景模式：texture（可替换贴图，默认半透明自适应）、transparent（完全透明）、color（自定义 ARGB 颜色）
            # Panel background mode: texture (resource-pack replaceable, translucent by default), transparent, or color
            panel_background_mode=texture

            # 面板背景贴图：填资源包路径（namespace:path）或放在 config/hpslib/textures/ 下的本地 PNG 文件名
            # Panel background texture: resource location (namespace:path) or PNG filename inside config/hpslib/textures/
            panel_background_texture=hpslib:textures/gui/panel_background.png

            # color 模式下的面板填充与边框颜色（ARGB 十六进制，支持 #AARRGGBB 或 #RRGGBB）
            # Panel fill and border colors for color mode (ARGB hex: #AARRGGBB or #RRGGBB)
            panel_background_color=#1A000000
            panel_border_top_left_color=#4C000000
            panel_border_bottom_right_color=#44FFFFFF

            # 滚动条样式模式：auto（JEI 下优先使用 JEI 原生材质，无 JEI 时用可替换贴图）、texture（强制用贴图）、color（自定义颜色）
            # Scrollbar mode: auto (JEI native texture first, fallback to replaceable texture), texture, or color
            scrollbar_mode=auto

            # 滚动条轨道与滑块贴图（texture 模式或纯 EMI 无 JEI 回退时使用）
            # Scrollbar track & thumb textures (used in texture mode or EMI fallback without JEI)
            scrollbar_track_texture=hpslib:textures/gui/scrollbar_track.png
            scrollbar_thumb_texture=hpslib:textures/gui/scrollbar_thumb.png

            # color 模式下的滚动条轨道、滑块与滑块描边颜色（ARGB 十六进制）
            # Scrollbar colors for color mode (ARGB hex)
            scrollbar_track_color=#48000000
            scrollbar_thumb_color=#A0C0C0C0
            scrollbar_thumb_border_color=#88FFFFFF

            # 标题与分组小标题文字颜色（留空使用各模组默认色；深色材质包配合透明背景时可设为例如 #FFE5E5E5 / #FFBBBBBB）
            # Header and section text colors (leave empty for mod default; e.g. #FFE5E5E5 / #FFBBBBBB for dark packs)
            header_text_color=
            section_text_color=
            """;

    private static volatile CachedTheme cachedTheme;
    private static volatile long lastCheckMillis;

    private HpslibUiTheme() {
    }

    // 面板背景绘制模式。
    public enum BackgroundMode {
        TEXTURE,
        TRANSPARENT,
        COLOR;

        public static @Nullable BackgroundMode parse(@Nullable String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "texture" -> TEXTURE;
                case "transparent", "none" -> TRANSPARENT;
                case "color", "solid" -> COLOR;
                default -> null;
            };
        }
    }

    // 滚动条绘制模式。
    public enum ScrollbarMode {
        AUTO,
        TEXTURE,
        COLOR;

        public static @Nullable ScrollbarMode parse(@Nullable String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "auto", "jei" -> AUTO;
                case "texture" -> TEXTURE;
                case "color", "solid" -> COLOR;
                default -> null;
            };
        }
    }

    // 不可变外观主题快照。
    public record PanelTheme(
            BackgroundMode panelBackgroundMode,
            String panelBackgroundTexture,
            int panelBackgroundColor,
            int panelBorderTopLeftColor,
            int panelBorderBottomRightColor,
            ScrollbarMode scrollbarMode,
            String scrollbarTrackTexture,
            String scrollbarThumbTexture,
            int scrollbarTrackColor,
            int scrollbarThumbColor,
            int scrollbarThumbBorderColor,
            @Nullable Integer headerTextColor,
            @Nullable Integer sectionTextColor,
            @Nullable Path localTextureDirectory
    ) {
        public static PanelTheme defaults() {
            return new PanelTheme(
                    BackgroundMode.TEXTURE,
                    DEFAULT_PANEL_TEXTURE,
                    0x1A000000,
                    0x4C000000,
                    0x44FFFFFF,
                    ScrollbarMode.AUTO,
                    DEFAULT_SCROLLBAR_TRACK_TEXTURE,
                    DEFAULT_SCROLLBAR_THUMB_TEXTURE,
                    0x48000000,
                    0xA0C0C0C0,
                    0x88FFFFFF,
                    null,
                    null,
                    getLocalTexturesDir()
            );
        }

        // 返回解析后的标题文字颜色，未配置时回退到调用方默认值。
        public int resolveHeaderTextColor(int fallback) {
            return headerTextColor != null ? headerTextColor : fallback;
        }

        // 返回解析后的分组小标题文字颜色，未配置时回退到调用方默认值。
        public int resolveSectionTextColor(int fallback) {
            return sectionTextColor != null ? sectionTextColor : fallback;
        }
    }

    // 返回全局 UI 配置文件路径。
    public static Path getConfigPath() {
        return FMLPaths.CONFIGDIR.get().resolve("hpslib").resolve("ui.toml");
    }

    // 返回全局本地自定义图片目录路径。
    public static Path getLocalTexturesDir() {
        return FMLPaths.CONFIGDIR.get().resolve("hpslib").resolve("textures");
    }

    // 获取当前生效的全局主题（带 500ms 节流热重载，零每帧磁盘 IO）。
    public static PanelTheme current() {
        long now = System.currentTimeMillis();
        CachedTheme snapshot = cachedTheme;
        if (snapshot != null && now - lastCheckMillis < RELOAD_CHECK_INTERVAL_MS) {
            return snapshot.theme;
        }
        lastCheckMillis = now;
        Path path = getConfigPath();
        long lastModified = 0L;
        try {
            if (Files.exists(path)) {
                lastModified = Files.getLastModifiedTime(path).toMillis();
            }
        } catch (Exception ignored) {
        }
        if (snapshot != null && snapshot.lastModified == lastModified) {
            return snapshot.theme;
        }
        synchronized (HpslibUiTheme.class) {
            snapshot = cachedTheme;
            if (snapshot == null || snapshot.lastModified != lastModified) {
                PanelTheme loaded = loadGlobal();
                long finalModified = lastModified;
                try {
                    if (Files.exists(path)) {
                        finalModified = Files.getLastModifiedTime(path).toMillis();
                    }
                } catch (Exception ignored) {
                }
                cachedTheme = new CachedTheme(loaded, finalModified);
            }
            return cachedTheme.theme;
        }
    }

    // 将单个模组配置中的非空键值覆写到基础主题之上（空值或缺失键自动继承基础主题）。
    public static PanelTheme merge(PanelTheme base, Map<String, String> overrides, @Nullable Path extraLocalTextureDir) {
        PanelTheme source = base != null ? base : PanelTheme.defaults();
        if (overrides == null || overrides.isEmpty()) {
            if (extraLocalTextureDir == null || extraLocalTextureDir.equals(source.localTextureDirectory)) {
                return source;
            }
            return new PanelTheme(
                    source.panelBackgroundMode,
                    source.panelBackgroundTexture,
                    source.panelBackgroundColor,
                    source.panelBorderTopLeftColor,
                    source.panelBorderBottomRightColor,
                    source.scrollbarMode,
                    source.scrollbarTrackTexture,
                    source.scrollbarThumbTexture,
                    source.scrollbarTrackColor,
                    source.scrollbarThumbColor,
                    source.scrollbarThumbBorderColor,
                    source.headerTextColor,
                    source.sectionTextColor,
                    extraLocalTextureDir
            );
        }

        BackgroundMode bgMode = BackgroundMode.parse(overrides.get("panel_background_mode"));
        String bgTexture = nonBlankOrNull(overrides.get("panel_background_texture"));
        Integer bgColor = parseColor(overrides.get("panel_background_color"));
        Integer borderTl = parseColor(overrides.get("panel_border_top_left_color"));
        Integer borderBr = parseColor(overrides.get("panel_border_bottom_right_color"));

        ScrollbarMode sbMode = ScrollbarMode.parse(overrides.get("scrollbar_mode"));
        String sbTrackTex = nonBlankOrNull(overrides.get("scrollbar_track_texture"));
        String sbThumbTex = nonBlankOrNull(overrides.get("scrollbar_thumb_texture"));
        Integer sbTrackColor = parseColor(overrides.get("scrollbar_track_color"));
        Integer sbThumbColor = parseColor(overrides.get("scrollbar_thumb_color"));
        Integer sbThumbBorder = parseColor(overrides.get("scrollbar_thumb_border_color"));

        Integer headerColor = parseColor(overrides.get("header_text_color"));
        Integer sectionColor = parseColor(overrides.get("section_text_color"));

        return new PanelTheme(
                bgMode != null ? bgMode : source.panelBackgroundMode,
                bgTexture != null ? bgTexture : source.panelBackgroundTexture,
                bgColor != null ? bgColor : source.panelBackgroundColor,
                borderTl != null ? borderTl : source.panelBorderTopLeftColor,
                borderBr != null ? borderBr : source.panelBorderBottomRightColor,
                sbMode != null ? sbMode : source.scrollbarMode,
                sbTrackTex != null ? sbTrackTex : source.scrollbarTrackTexture,
                sbThumbTex != null ? sbThumbTex : source.scrollbarThumbTexture,
                sbTrackColor != null ? sbTrackColor : source.scrollbarTrackColor,
                sbThumbColor != null ? sbThumbColor : source.scrollbarThumbColor,
                sbThumbBorder != null ? sbThumbBorder : source.scrollbarThumbBorderColor,
                headerColor != null ? headerColor : source.headerTextColor,
                sectionColor != null ? sectionColor : source.sectionTextColor,
                extraLocalTextureDir != null ? extraLocalTextureDir : source.localTextureDirectory
        );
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

    // 解析简单 key=value 配置文件，自动剥离可选成对引号。
    public static Map<String, String> parseKeyValueLines(List<String> lines) {
        Map<String, String> values = new HashMap<>();
        if (lines == null) {
            return values;
        }
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int separator = trimmed.indexOf('=');
            if (separator <= 0) {
                continue;
            }
            String key = trimmed.substring(0, separator).trim();
            String value = trimmed.substring(separator + 1).trim();
            if (value.length() >= 2 && ((value.startsWith("\"") && value.endsWith("\"")) || (value.startsWith("'") && value.endsWith("'")))) {
                value = value.substring(1, value.length() - 1).trim();
            }
            values.put(key, value);
        }
        return values;
    }

    private static PanelTheme loadGlobal() {
        Path path = getConfigPath();
        try {
            Files.createDirectories(path.getParent());
            if (!Files.exists(path)) {
                Files.writeString(path, DEFAULT_CONFIG_CONTENT, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
                return PanelTheme.defaults();
            }
            Map<String, String> values = parseKeyValueLines(Files.readAllLines(path, StandardCharsets.UTF_8));
            return merge(PanelTheme.defaults(), values, getLocalTexturesDir());
        } catch (Exception exception) {
            Hpslib.LOGGER.warn("Failed to load HPSlib UI theme configuration: {}", path, exception);
            return PanelTheme.defaults();
        }
    }

    private static @Nullable String nonBlankOrNull(@Nullable String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record CachedTheme(PanelTheme theme, long lastModified) {
    }
}
