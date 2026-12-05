package org.hp.hpslib.media;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.hp.hpslib.Hpslib;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

// 安全的本地目录图片转动态纹理加载器：校验目录越界并缓存已注册与缺失状态，避免每帧重复读取磁盘。
public final class LocalImageAssets {
    private static final Set<ResourceLocation> REGISTERED_TEXTURES = new HashSet<>();
    private static final Set<ResourceLocation> MISSING_TEXTURES = new HashSet<>();

    private LocalImageAssets() {
    }

    // 确保指定资源标识对应的本地图片已作为 DynamicTexture 注册到客户端纹理管理器。
    public static synchronized boolean ensureRegistered(Path assetRoot, ResourceLocation resourceLocation) {
        if (assetRoot == null || resourceLocation == null) {
            return false;
        }
        if (REGISTERED_TEXTURES.contains(resourceLocation)) {
            return true;
        }

        Path normalizedRoot = assetRoot.toAbsolutePath().normalize();
        Path imagePath = normalizedRoot.resolve(resourceLocation.getPath()).normalize();
        if (!imagePath.startsWith(normalizedRoot) || !Files.isRegularFile(imagePath)) {
            if (MISSING_TEXTURES.add(resourceLocation)) {
                Hpslib.LOGGER.debug("Local image texture was not found: resource={}, path={}", resourceLocation, imagePath);
            }
            return false;
        }

        return registerFromFile(resourceLocation, imagePath);
    }

    // 直接从指定本地图片文件注册或覆盖动态纹理（适用于剪贴板落盘后立刻生效）。
    public static synchronized boolean registerFromFile(ResourceLocation resourceLocation, Path imagePath) {
        if (resourceLocation == null || imagePath == null || !Files.isRegularFile(imagePath)) {
            return false;
        }
        try (InputStream inputStream = Files.newInputStream(imagePath)) {
            NativeImage nativeImage = NativeImage.read(inputStream);
            Minecraft.getInstance().getTextureManager().register(
                    resourceLocation,
                    DynamicTextureUtil.createDynamicTexture(resourceLocation.toString(), nativeImage)
            );
            REGISTERED_TEXTURES.add(resourceLocation);
            MISSING_TEXTURES.remove(resourceLocation);
            Hpslib.LOGGER.debug("Registered local image texture: resource={}, path={}", resourceLocation, imagePath);
            return true;
        } catch (IOException | RuntimeException exception) {
            if (MISSING_TEXTURES.add(resourceLocation)) {
                Hpslib.LOGGER.warn("Failed to register local image texture {}", resourceLocation, exception);
            }
            return false;
        }
    }

    // 失效单个资源标识的本地注册缓存，便于文件更新后重新加载。
    public static synchronized void invalidate(ResourceLocation resourceLocation) {
        REGISTERED_TEXTURES.remove(resourceLocation);
        MISSING_TEXTURES.remove(resourceLocation);
    }

    // 清空本地图片注册状态跟踪集合。
    public static synchronized void clearTracking() {
        REGISTERED_TEXTURES.clear();
        MISSING_TEXTURES.clear();
    }
}
