package org.hp.hpslib.media;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.renderer.texture.DynamicTexture;

import java.awt.image.BufferedImage;

// 统一封装跨版本 BufferedImage 转 NativeImage 与 DynamicTexture 创建（26.x NeoForge 实现）。
public final class DynamicTextureUtil {
    private DynamicTextureUtil() {
    }

    // 将 Java2D ARGB 图像转换为 Minecraft NativeImage。
    public static NativeImage toNativeImage(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        NativeImage nativeImage = new NativeImage(NativeImage.Format.RGBA, width, height, false);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                nativeImage.setPixel(x, y, image.getRGB(x, y));
            }
        }
        return nativeImage;
    }

    // 按统一 0xAARRGGBB 格式向 NativeImage 写入像素（26.x NativeImage#setPixel 直接接受 ARGB）。
    public static void setPixelArgb(NativeImage image, int x, int y, int argb) {
        image.setPixel(x, y, argb);
    }

    // 创建默认采样模式的 26.x DynamicTexture。
    public static DynamicTexture createDynamicTexture(String label, NativeImage nativeImage) {
        return new DynamicTexture(() -> label, nativeImage);
    }

    // 创建指定采样模式（双线性平滑或最近邻像素）的 26.x DynamicTexture。
    public static DynamicTexture createDynamicTexture(String label, NativeImage nativeImage, boolean smoothFilter) {
        return new DynamicTexture(() -> label, nativeImage) {
            {
                this.sampler = RenderSystem.getSamplerCache().getClampToEdge(
                        smoothFilter ? FilterMode.LINEAR : FilterMode.NEAREST
                );
            }
        };
    }
}
