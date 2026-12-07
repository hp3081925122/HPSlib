package org.hp.hpslib.media;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;

import java.awt.image.BufferedImage;

// 统一封装跨版本 BufferedImage 转 NativeImage 与 DynamicTexture 创建（1.21.1 NeoForge 实现）。
public final class DynamicTextureUtil {
    private DynamicTextureUtil() {
    }

    // 将 Java2D ARGB 图像转换为 Minecraft NativeImage（ABGR 像素布局）。
    public static NativeImage toNativeImage(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        NativeImage nativeImage = new NativeImage(NativeImage.Format.RGBA, width, height, false);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int argb = image.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                int r = (argb >>> 16) & 0xFF;
                int g = (argb >>> 8) & 0xFF;
                int b = argb & 0xFF;
                nativeImage.setPixelRGBA(x, y, (a << 24) | (b << 16) | (g << 8) | r);
            }
        }
        return nativeImage;
    }

    // 按统一 0xAARRGGBB 格式向 NativeImage 写入像素（自动处理 1.21.1 ABGR 字节序转换）。
    public static void setPixelArgb(NativeImage image, int x, int y, int argb) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        image.setPixelRGBA(x, y, (a << 24) | (b << 16) | (g << 8) | r);
    }

    // 创建默认采样模式的 DynamicTexture（label 在 26.x 供调试标识使用，1.21.1 保持签名一致）。
    public static DynamicTexture createDynamicTexture(String label, NativeImage nativeImage) {
        return new DynamicTexture(nativeImage);
    }

    // 创建可指定是否开启双线性平滑过滤的 DynamicTexture。
    public static DynamicTexture createDynamicTexture(String label, NativeImage nativeImage, boolean smoothFilter) {
        DynamicTexture texture = new DynamicTexture(nativeImage);
        texture.setFilter(smoothFilter, false);
        return texture;
    }
}
