package org.hp.hpslib.media;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import org.hp.hpslib.Hpslib;
import org.jetbrains.annotations.Nullable;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

// 纯 Java GIF 动图解码与 DynamicTexture LRU 显存缓存器，支持透明通道、逐帧延迟与 disposal 合成，带帧数与尺寸安全上限。
public final class AnimatedGifCache {
    private static final int MAX_CACHED_GIFS = 32;
    private static final int MAX_FRAMES = 120;
    private static final int MAX_DIMENSION = 1024;
    private static final int DEFAULT_DELAY_MS = 100;
    private static final String RESOURCE_KEY_PREFIX = "hpslib_res_gif|";

    private static final Map<String, DecodedGif> CACHE = new LinkedHashMap<>(16, 0.75F, true);
    private static final AtomicInteger COUNTER = new AtomicInteger(0);

    private AnimatedGifCache() {
    }

    // 单帧动态纹理与停留时长（毫秒）。
    public record GifFrame(ResourceLocation textureId, int delayMs) {
    }

    // 解码后的 GIF 帧序列与逻辑尺寸。
    public record DecodedGif(
            List<GifFrame> frames,
            int width,
            int height,
            int totalDurationMs,
            @Nullable String errorMessage
    ) {
        public boolean isReady() {
            return !frames.isEmpty() && width > 0 && height > 0 && errorMessage == null;
        }

        // 返回原始宽高比（宽 / 高），尺寸异常时回退 1.0。
        public double aspectRatio() {
            return width > 0 && height > 0 ? (double) width / height : 1.0D;
        }

        // 按当前时间戳返回应当绘制的帧纹理标识。
        public ResourceLocation currentFrameTexture() {
            if (frames.size() == 1 || totalDurationMs <= 0) {
                return frames.get(0).textureId();
            }
            long elapsed = System.currentTimeMillis() % totalDurationMs;
            int acc = 0;
            for (GifFrame frame : frames) {
                acc += frame.delayMs();
                if (elapsed < acc) {
                    return frame.textureId();
                }
            }
            return frames.get(0).textureId();
        }

        public static DecodedGif error(String message) {
            return new DecodedGif(List.of(), 0, 0, 0, message == null ? "GIF decode error" : message);
        }
    }

    // 检查字节数组头部是否为合法 GIF87a / GIF89a 魔数。
    public static boolean isGifBytes(@Nullable byte[] bytes) {
        return bytes != null && bytes.length >= 6
                && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F'
                && bytes[3] == '8' && (bytes[4] == '7' || bytes[4] == '9') && bytes[5] == 'a';
    }

    // 按自定义缓存键读取或解码字节流 GIF。
    public static synchronized DecodedGif getOrDecode(String cacheKey, byte[] gifBytes) {
        DecodedGif existing = CACHE.get(cacheKey);
        if (existing != null) {
            return existing;
        }
        DecodedGif decoded = decodeInternal(gifBytes);
        putWithEviction(cacheKey, decoded);
        return decoded;
    }

    // 从客户端资源包读取并缓存指定 ResourceLocation 对应的 GIF。
    public static synchronized DecodedGif getOrDecodeResource(ResourceLocation resourceLocation) {
        String cacheKey = RESOURCE_KEY_PREFIX + resourceLocation;
        DecodedGif existing = CACHE.get(cacheKey);
        if (existing != null) {
            return existing;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) {
            return DecodedGif.error("ResourceManager unavailable");
        }
        Optional<Resource> resource = mc.getResourceManager().getResource(resourceLocation);
        if (resource.isEmpty()) {
            DecodedGif missing = DecodedGif.error("GIF resource not found: " + resourceLocation);
            putWithEviction(cacheKey, missing);
            return missing;
        }
        try (InputStream stream = resource.get().open()) {
            byte[] bytes = stream.readAllBytes();
            DecodedGif decoded = decodeInternal(bytes);
            putWithEviction(cacheKey, decoded);
            return decoded;
        } catch (Throwable throwable) {
            Hpslib.LOGGER.warn("Failed to read GIF resource {}: {}", resourceLocation, throwable.getMessage());
            DecodedGif err = DecodedGif.error(throwable.getMessage());
            putWithEviction(cacheKey, err);
            return err;
        }
    }

    // 仅清理指定前缀的缓存条目并释放其显存纹理，避免影响其他模组的 GIF 缓存。
    public static synchronized void clearPrefix(String keyPrefix) {
        if (keyPrefix == null || keyPrefix.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Iterator<Map.Entry<String, DecodedGif>> it = CACHE.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, DecodedGif> entry = it.next();
            if (entry.getKey().startsWith(keyPrefix)) {
                releaseGif(mc, entry.getValue());
                it.remove();
            }
        }
    }

    // 清理全部已缓存 GIF 并释放对应动态纹理。
    public static synchronized void clearAll() {
        Minecraft mc = Minecraft.getInstance();
        for (DecodedGif gif : CACHE.values()) {
            releaseGif(mc, gif);
        }
        CACHE.clear();
    }

    private static DecodedGif decodeInternal(byte[] gifBytes) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getTextureManager() == null) {
            return DecodedGif.error("TextureManager unavailable");
        }

        ImageReader reader = null;
        try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(gifBytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
            if (!readers.hasNext()) {
                return DecodedGif.error("No GIF ImageReader available");
            }
            reader = readers.next();
            reader.setInput(stream, false);

            int frameCount = Math.min(MAX_FRAMES, reader.getNumImages(true));
            if (frameCount <= 0) {
                return DecodedGif.error("GIF contains no frames");
            }

            int canvasW = reader.getWidth(0);
            int canvasH = reader.getHeight(0);
            IIOMetadata streamMeta = reader.getStreamMetadata();
            if (streamMeta != null) {
                Node root = streamMeta.getAsTree(streamMeta.getNativeMetadataFormatName());
                Node lsd = findChild(root, "LogicalScreenDescriptor");
                if (lsd != null) {
                    canvasW = Math.max(canvasW, parseIntAttr(lsd, "logicalScreenWidth", canvasW));
                    canvasH = Math.max(canvasH, parseIntAttr(lsd, "logicalScreenHeight", canvasH));
                }
            }
            if (canvasW <= 0 || canvasH <= 0) {
                return DecodedGif.error("Invalid GIF dimensions");
            }

            float scale = 1.0F;
            int maxDim = Math.max(canvasW, canvasH);
            if (maxDim > MAX_DIMENSION) {
                scale = (float) MAX_DIMENSION / maxDim;
            }
            int targetW = Math.max(1, Math.round(canvasW * scale));
            int targetH = Math.max(1, Math.round(canvasH * scale));

            BufferedImage master = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_ARGB);
            Graphics2D masterG = master.createGraphics();
            masterG.setBackground(new Color(0, 0, 0, 0));

            List<GifFrame> frames = new ArrayList<>(frameCount);
            int totalDuration = 0;

            for (int i = 0; i < frameCount; i++) {
                BufferedImage rawFrame = reader.read(i);
                IIOMetadata frameMeta = reader.getImageMetadata(i);

                int offsetX = 0;
                int offsetY = 0;
                int delayMs = DEFAULT_DELAY_MS;
                String disposal = "none";

                if (frameMeta != null) {
                    Node root = frameMeta.getAsTree(frameMeta.getNativeMetadataFormatName());
                    Node desc = findChild(root, "ImageDescriptor");
                    if (desc != null) {
                        offsetX = parseIntAttr(desc, "imageLeftPosition", 0);
                        offsetY = parseIntAttr(desc, "imageTopPosition", 0);
                    }
                    Node gce = findChild(root, "GraphicControlExtension");
                    if (gce != null) {
                        int delayCs = parseIntAttr(gce, "delayTime", 10);
                        delayMs = delayCs <= 1 ? DEFAULT_DELAY_MS : delayCs * 10;
                        disposal = parseStrAttr(gce, "disposalMethod", "none");
                    }
                }

                BufferedImage backup = null;
                if ("restoreToPrevious".equals(disposal)) {
                    backup = copyImage(master);
                }

                masterG.setComposite(AlphaComposite.SrcOver);
                masterG.drawImage(rawFrame, offsetX, offsetY, null);

                BufferedImage frameSnapshot = scale < 0.999F ? scaleImage(master, targetW, targetH) : copyImage(master);
                ResourceLocation texId = uploadFrame(mc, frameSnapshot);
                frames.add(new GifFrame(texId, delayMs));
                totalDuration += delayMs;

                if ("restoreToBackgroundColor".equals(disposal)) {
                    masterG.setComposite(AlphaComposite.Clear);
                    masterG.fillRect(offsetX, offsetY, rawFrame.getWidth(), rawFrame.getHeight());
                } else if ("restoreToPrevious".equals(disposal) && backup != null) {
                    masterG.setComposite(AlphaComposite.Src);
                    masterG.drawImage(backup, 0, 0, null);
                }
            }
            masterG.dispose();

            return new DecodedGif(frames, targetW, targetH, totalDuration, null);
        } catch (Throwable throwable) {
            Hpslib.LOGGER.warn("Failed to decode GIF: {}", throwable.getMessage());
            return DecodedGif.error(throwable.getMessage());
        } finally {
            if (reader != null) {
                reader.dispose();
            }
        }
    }

    private static ResourceLocation uploadFrame(Minecraft mc, BufferedImage image) {
        int seq = COUNTER.incrementAndGet();
        boolean smoothFilter = Math.max(image.getWidth(), image.getHeight()) >= 64;
        NativeImage nativeImage = DynamicTextureUtil.toNativeImage(image);
        DynamicTexture texture = DynamicTextureUtil.createDynamicTexture("hpslib_gif_" + seq, nativeImage, smoothFilter);
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(Hpslib.MOD_ID, "gif/frame_" + seq + ".png");
        mc.getTextureManager().register(id, texture);
        return id;
    }

    private static BufferedImage copyImage(BufferedImage src) {
        BufferedImage dst = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = dst.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return dst;
    }

    private static BufferedImage scaleImage(BufferedImage src, int targetW, int targetH) {
        BufferedImage dst = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = dst.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, targetW, targetH, null);
        g.dispose();
        return dst;
    }

    private static void putWithEviction(String key, DecodedGif value) {
        CACHE.put(key, value);
        if (CACHE.size() <= MAX_CACHED_GIFS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Iterator<Map.Entry<String, DecodedGif>> it = CACHE.entrySet().iterator();
        while (CACHE.size() > MAX_CACHED_GIFS && it.hasNext()) {
            Map.Entry<String, DecodedGif> oldest = it.next();
            releaseGif(mc, oldest.getValue());
            it.remove();
        }
    }

    private static void releaseGif(Minecraft mc, DecodedGif gif) {
        if (mc == null || mc.getTextureManager() == null) {
            return;
        }
        for (GifFrame frame : gif.frames()) {
            mc.getTextureManager().release(frame.textureId());
        }
    }

    @Nullable
    private static Node findChild(Node root, String name) {
        for (Node child = root.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (name.equals(child.getNodeName())) {
                return child;
            }
        }
        return null;
    }

    private static int parseIntAttr(Node node, String attrName, int fallback) {
        NamedNodeMap attrs = node.getAttributes();
        if (attrs == null) {
            return fallback;
        }
        Node item = attrs.getNamedItem(attrName);
        if (item == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(item.getNodeValue());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String parseStrAttr(Node node, String attrName, String fallback) {
        NamedNodeMap attrs = node.getAttributes();
        if (attrs == null) {
            return fallback;
        }
        Node item = attrs.getNamedItem(attrName);
        return item != null && item.getNodeValue() != null ? item.getNodeValue() : fallback;
    }
}
