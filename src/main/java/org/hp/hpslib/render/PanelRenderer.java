package org.hp.hpslib.render;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.hp.hpslib.Hpslib;
import org.hp.hpslib.media.LocalImageAssets;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// 提供各 JEI/EMI 附属统一使用的背景面板与标准槽位框绘制方法：默认使用可被资源包替换的半透明九宫格贴图，支持透明与自定义颜色/本地图。
public final class PanelRenderer {
    public static final int STANDARD_SLOT_SIZE = 18;
    public static final int PANEL_TEXTURE_SIZE = 16;
    public static final int PANEL_NINE_SLICE_BORDER = 2;

    @SuppressWarnings("removal")
    private static final ResourceLocation BUILTIN_PANEL_TEXTURE =
            new ResourceLocation(Hpslib.MOD_ID, "textures/gui/panel_background.png");
    @SuppressWarnings("removal")
    private static final ResourceLocation BUILTIN_SLOT_TEXTURE =
            new ResourceLocation(Hpslib.MOD_ID, "textures/gui/slot_frame.png");

    private static volatile ResourceManager lastResourceManager;
    private static final Map<ResourceLocation, Boolean> RESOURCE_EXISTS_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, LocalTextureEntry> LOCAL_TEXTURE_CACHE = new ConcurrentHashMap<>();

    private PanelRenderer() {
    }

    // 使用全局外观主题绘制背景面板（向后兼容旧签名）。
    public static void drawPanel(GuiGraphics guiGraphics, int x, int y, int width, int height) {
        drawPanel(guiGraphics, x, y, width, height, HpslibUiTheme.current());
    }

    // 使用指定外观主题绘制背景面板（支持透明、资源包九宫格贴图、本地 PNG 背景图与自定义 ARGB 颜色）。
    public static void drawPanel(GuiGraphics guiGraphics, int x, int y, int width, int height, @Nullable HpslibUiTheme.PanelTheme theme) {
        if (width <= 0 || height <= 0) {
            return;
        }
        HpslibUiTheme.PanelTheme resolved = theme != null ? theme : HpslibUiTheme.current();
        switch (resolved.panelBackgroundMode()) {
            case TRANSPARENT -> {
            }
            case COLOR -> drawColoredPanel(
                    guiGraphics,
                    x,
                    y,
                    width,
                    height,
                    resolved.panelBackgroundColor(),
                    resolved.panelBorderTopLeftColor(),
                    resolved.panelBorderBottomRightColor()
            );
            case TEXTURE -> drawTexturedPanel(guiGraphics, x, y, width, height, resolved);
        }
    }

    // 使用全局外观主题绘制 18x18 标准凹陷物品槽位边框（向后兼容旧签名）。
    public static void drawSlotFrame(GuiGraphics guiGraphics, int x, int y) {
        drawSlotFrame(guiGraphics, x, y, HpslibUiTheme.current());
    }

    // 使用指定外观主题绘制 18x18 标准凹陷物品槽位边框（优先使用可被资源包替换的 slot_frame.png）。
    public static void drawSlotFrame(GuiGraphics guiGraphics, int x, int y, @Nullable HpslibUiTheme.PanelTheme theme) {
        if (hasPackResource(BUILTIN_SLOT_TEXTURE)) {
            RenderSystem.enableBlend();
            guiGraphics.blit(BUILTIN_SLOT_TEXTURE, x, y, STANDARD_SLOT_SIZE, STANDARD_SLOT_SIZE, 0.0F, 0.0F, STANDARD_SLOT_SIZE, STANDARD_SLOT_SIZE, STANDARD_SLOT_SIZE, STANDARD_SLOT_SIZE);
            return;
        }
        drawColoredPanel(guiGraphics, x, y, STANDARD_SLOT_SIZE, STANDARD_SLOT_SIZE, 0x2C000000, 0x70000000, 0x60FFFFFF);
    }

    // 按九宫格切片绘制任意尺寸的资源包贴图，确保边缘不拉伸变形。
    public static void drawNineSlice(
            GuiGraphics guiGraphics,
            ResourceLocation texture,
            int x,
            int y,
            int width,
            int height,
            int texWidth,
            int texHeight,
            int border
    ) {
        if (texture == null || width <= 0 || height <= 0 || texWidth <= 0 || texHeight <= 0) {
            return;
        }
        int b = Math.max(0, Math.min(border, Math.min(Math.min(width, height) / 2, Math.min(texWidth, texHeight) / 2)));
        RenderSystem.enableBlend();
        if (b == 0) {
            guiGraphics.blit(texture, x, y, width, height, 0.0F, 0.0F, texWidth, texHeight, texWidth, texHeight);
            return;
        }
        int centerW = width - b * 2;
        int centerH = height - b * 2;
        int srcCenterW = texWidth - b * 2;
        int srcCenterH = texHeight - b * 2;

        // 四角
        guiGraphics.blit(texture, x, y, b, b, 0.0F, 0.0F, b, b, texWidth, texHeight);
        guiGraphics.blit(texture, x + width - b, y, b, b, texWidth - b, 0.0F, b, b, texWidth, texHeight);
        guiGraphics.blit(texture, x, y + height - b, b, b, 0.0F, texHeight - b, b, b, texWidth, texHeight);
        guiGraphics.blit(texture, x + width - b, y + height - b, b, b, texWidth - b, texHeight - b, b, b, texWidth, texHeight);

        // 四边与中心
        if (centerW > 0 && srcCenterW > 0) {
            guiGraphics.blit(texture, x + b, y, centerW, b, b, 0.0F, srcCenterW, b, texWidth, texHeight);
            guiGraphics.blit(texture, x + b, y + height - b, centerW, b, b, texHeight - b, srcCenterW, b, texWidth, texHeight);
        }
        if (centerH > 0 && srcCenterH > 0) {
            guiGraphics.blit(texture, x, y + b, b, centerH, 0.0F, b, b, srcCenterH, texWidth, texHeight);
            guiGraphics.blit(texture, x + width - b, y + b, b, centerH, texWidth - b, b, b, srcCenterH, texWidth, texHeight);
        }
        if (centerW > 0 && centerH > 0 && srcCenterW > 0 && srcCenterH > 0) {
            guiGraphics.blit(texture, x + b, y + b, centerW, centerH, b, b, srcCenterW, srcCenterH, texWidth, texHeight);
        }
    }

    // 尝试将配置里的贴图字符串绘制为九宫格资源包贴图或本地 PNG（成功返回 true）。
    static boolean drawConfiguredTexture(
            GuiGraphics guiGraphics,
            @Nullable String rawTexture,
            @Nullable Path localTextureDir,
            int x,
            int y,
            int width,
            int height,
            int texWidth,
            int texHeight,
            int border,
            ResourceLocation fallbackBuiltin
    ) {
        String spec = rawTexture == null ? "" : rawTexture.trim();
        if (!spec.isEmpty() && spec.indexOf(':') < 0) {
            ResourceLocation localId = resolveLocalTexture(spec, localTextureDir);
            if (localId != null) {
                RenderSystem.enableBlend();
                guiGraphics.blit(localId, x, y, width, height, 0.0F, 0.0F, 1, 1, 1, 1);
                return true;
            }
        } else if (!spec.isEmpty()) {
            ResourceLocation parsed = ResourceLocation.tryParse(spec);
            if (parsed != null && hasPackResource(parsed)) {
                drawNineSlice(guiGraphics, parsed, x, y, width, height, texWidth, texHeight, border);
                return true;
            }
        }
        if (fallbackBuiltin != null && hasPackResource(fallbackBuiltin)) {
            drawNineSlice(guiGraphics, fallbackBuiltin, x, y, width, height, texWidth, texHeight, border);
            return true;
        }
        return false;
    }

    // 绘制带立体描边的纯色/半透明面板。
    static void drawColoredPanel(
            GuiGraphics guiGraphics,
            int x,
            int y,
            int width,
            int height,
            int fillColor,
            int topLeftBorder,
            int bottomRightBorder
    ) {
        if ((fillColor >>> 24) != 0) {
            guiGraphics.fill(x, y, x + width, y + height, fillColor);
        }
        if ((topLeftBorder >>> 24) != 0) {
            guiGraphics.fill(x, y, x + width, y + 1, topLeftBorder);
            guiGraphics.fill(x, y, x + 1, y + height, topLeftBorder);
        }
        if ((bottomRightBorder >>> 24) != 0) {
            guiGraphics.fill(x + width - 1, y, x + width, y + height, bottomRightBorder);
            guiGraphics.fill(x, y + height - 1, x + width, y + height, bottomRightBorder);
        }
    }

    private static void drawTexturedPanel(GuiGraphics guiGraphics, int x, int y, int width, int height, HpslibUiTheme.PanelTheme theme) {
        if (drawConfiguredTexture(
                guiGraphics,
                theme.panelBackgroundTexture(),
                theme.localTextureDirectory(),
                x,
                y,
                width,
                height,
                PANEL_TEXTURE_SIZE,
                PANEL_TEXTURE_SIZE,
                PANEL_NINE_SLICE_BORDER,
                BUILTIN_PANEL_TEXTURE
        )) {
            return;
        }
        drawColoredPanel(
                guiGraphics,
                x,
                y,
                width,
                height,
                theme.panelBackgroundColor(),
                theme.panelBorderTopLeftColor(),
                theme.panelBorderBottomRightColor()
        );
    }

    private static boolean hasPackResource(ResourceLocation location) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return false;
        }
        ResourceManager manager = minecraft.getResourceManager();
        if (manager == null) {
            return false;
        }
        if (manager != lastResourceManager) {
            RESOURCE_EXISTS_CACHE.clear();
            lastResourceManager = manager;
        }
        return RESOURCE_EXISTS_CACHE.computeIfAbsent(location, key -> manager.getResource(key).isPresent());
    }

    @SuppressWarnings("removal")
    private static @Nullable ResourceLocation resolveLocalTexture(String relativePath, @Nullable Path preferredDir) {
        Path file = findLocalTextureFile(relativePath, preferredDir);
        if (file == null) {
            return null;
        }
        String cacheKey = file.toAbsolutePath().normalize().toString();
        long modified = 0L;
        try {
            modified = Files.getLastModifiedTime(file).toMillis();
        } catch (Exception ignored) {
        }
        LocalTextureEntry cached = LOCAL_TEXTURE_CACHE.get(cacheKey);
        if (cached != null && cached.lastModified == modified) {
            return cached.valid ? cached.textureId : null;
        }
        String sanitized = relativePath.replace('\\', '/').toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_");
        while (sanitized.startsWith("/")) {
            sanitized = sanitized.substring(1);
        }
        if (sanitized.isEmpty()) {
            return null;
        }
        ResourceLocation textureId = new ResourceLocation(
                Hpslib.MOD_ID,
                "local_ui/" + Integer.toHexString(cacheKey.hashCode()) + "_" + sanitized
        );
        boolean ok = LocalImageAssets.registerFromFile(textureId, file);
        LOCAL_TEXTURE_CACHE.put(cacheKey, new LocalTextureEntry(textureId, modified, ok));
        return ok ? textureId : null;
    }

    private static @Nullable Path findLocalTextureFile(String relativePath, @Nullable Path preferredDir) {
        if (preferredDir != null) {
            Path candidate = resolveSafely(preferredDir, relativePath);
            if (candidate != null) {
                return candidate;
            }
        }
        return resolveSafely(HpslibUiTheme.getLocalTexturesDir(), relativePath);
    }

    private static @Nullable Path resolveSafely(Path root, String relativePath) {
        try {
            Path normalizedRoot = root.toAbsolutePath().normalize();
            Path candidate = normalizedRoot.resolve(relativePath).normalize();
            if (candidate.startsWith(normalizedRoot) && Files.isRegularFile(candidate)) {
                return candidate;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private record LocalTextureEntry(ResourceLocation textureId, long lastModified, boolean valid) {
    }
}
