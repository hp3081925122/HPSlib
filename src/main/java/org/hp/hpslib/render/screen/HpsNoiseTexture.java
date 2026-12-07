package org.hp.hpslib.render.screen;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import org.hp.hpslib.Hpslib;
import org.hp.hpslib.media.DynamicTextureUtil;

// 全模组共享的 256x256 三通道可平铺程序化噪声纹理（26.3 NeoForge / RenderPearl）：
// R 通道为高频分形噪声（FBM），G 通道为低频分形噪声，B 通道为 Voronoi 细胞裂纹场，延迟生成并全局复用同一张 GPU 纹理。
public final class HpsNoiseTexture {
    public static final int SIZE = 256;
    public static final Identifier TEXTURE_ID = Identifier.fromNamespaceAndPath(Hpslib.MOD_ID, "dynamic/shared_noise");

    private static DynamicTexture texture;

    private HpsNoiseTexture() {
    }

    // 返回共享噪声纹理的 Identifier（首次调用时自动生成并注册到 TextureManager）。
    public static Identifier location() {
        ensureCreated();
        return TEXTURE_ID;
    }

    // 返回共享噪声纹理的底层 GPU 纹理视图。
    public static GpuTextureView textureView() {
        ensureCreated();
        return texture.getTextureView();
    }

    // 主动释放已生成的噪声纹理资源（通常无需手动调用）。
    public static void release() {
        if (texture != null) {
            texture.close();
            texture = null;
        }
    }

    private static void ensureCreated() {
        if (texture != null) {
            return;
        }
        float[] fbmHigh = generateFbm(8, 5, 1234L);
        float[] fbmLow = generateFbm(4, 5, 5678L);
        float[] cellular = generateVoronoi(10, 91011L);

        NativeImage image = new NativeImage(NativeImage.Format.RGBA, SIZE, SIZE, false);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int idx = y * SIZE + x;
                int r = Mth.clamp((int) (fbmHigh[idx] * 255.0F), 0, 255);
                int g = Mth.clamp((int) (fbmLow[idx] * 255.0F), 0, 255);
                int b = Mth.clamp((int) (cellular[idx] * 255.0F), 0, 255);
                DynamicTextureUtil.setPixelArgb(image, x, y, 0xFF000000 | (r << 16) | (g << 8) | b);
            }
        }
        texture = DynamicTextureUtil.createDynamicTexture("hpslib_shared_noise", image, true);
        Minecraft.getInstance().getTextureManager().register(TEXTURE_ID, texture);
        Hpslib.LOGGER.debug("Generated HPSlib shared 256x256 procedural noise texture");
    }

    private static float[] generateFbm(int basePeriod, int octaves, long seed) {
        float[] out = new float[SIZE * SIZE];
        float amplitude = 0.5F;
        int period = basePeriod;
        RandomSource random = RandomSource.create(seed);
        for (int o = 0; o < octaves; o++) {
            float[] lattice = new float[period * period];
            for (int i = 0; i < lattice.length; i++) {
                lattice[i] = random.nextFloat();
            }
            for (int y = 0; y < SIZE; y++) {
                float fy = y * period / (float) SIZE;
                int y0 = (int) fy;
                float ty = smooth(fy - y0);
                int y1 = (y0 + 1) % period;
                for (int x = 0; x < SIZE; x++) {
                    float fx = x * period / (float) SIZE;
                    int x0 = (int) fx;
                    float tx = smooth(fx - x0);
                    int x1 = (x0 + 1) % period;
                    float a = Mth.lerp(tx, lattice[y0 * period + x0], lattice[y0 * period + x1]);
                    float b = Mth.lerp(tx, lattice[y1 * period + x0], lattice[y1 * period + x1]);
                    out[y * SIZE + x] += Mth.lerp(ty, a, b) * amplitude;
                }
            }
            amplitude *= 0.5F;
            period *= 2;
        }
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (float v : out) {
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        float range = Math.max(max - min, 1.0E-4F);
        for (int i = 0; i < out.length; i++) {
            out[i] = (out[i] - min) / range;
        }
        return out;
    }

    private static float[] generateVoronoi(int grid, long seed) {
        RandomSource random = RandomSource.create(seed);
        float[] px = new float[grid * grid];
        float[] py = new float[grid * grid];
        for (int i = 0; i < px.length; i++) {
            px[i] = random.nextFloat();
            py[i] = random.nextFloat();
        }
        float[] out = new float[SIZE * SIZE];
        for (int y = 0; y < SIZE; y++) {
            float fy = y * grid / (float) SIZE;
            int cy = (int) fy;
            for (int x = 0; x < SIZE; x++) {
                float fx = x * grid / (float) SIZE;
                int cx = (int) fx;
                float f1 = Float.MAX_VALUE;
                float f2 = Float.MAX_VALUE;
                for (int oy = -1; oy <= 1; oy++) {
                    for (int ox = -1; ox <= 1; ox++) {
                        int gx = Math.floorMod(cx + ox, grid);
                        int gy = Math.floorMod(cy + oy, grid);
                        float sx = cx + ox + px[gy * grid + gx];
                        float sy = cy + oy + py[gy * grid + gx];
                        float d = Mth.sqrt((sx - fx) * (sx - fx) + (sy - fy) * (sy - fy));
                        if (d < f1) {
                            f2 = f1;
                            f1 = d;
                        } else if (d < f2) {
                            f2 = d;
                        }
                    }
                }
                out[y * SIZE + x] = Mth.clamp((f2 - f1) * 1.5F, 0.0F, 1.0F);
            }
        }
        return out;
    }

    private static float smooth(float t) {
        return t * t * (3.0F - 2.0F * t);
    }
}
