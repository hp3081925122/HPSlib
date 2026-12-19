package org.hp.hpslib.dev;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.resource.ResourcePackLoader;
import org.hp.hpslib.Hpslib;

/** 只响应本次开发客户端的两种重载请求，不接收命令文本或操作系统输入。 */
@EventBusSubscriber(modid = Hpslib.MOD_ID, value = Dist.CLIENT)
public final class RunnerReloadBridge {
    private RunnerReloadBridge() {}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        if (FMLEnvironment.isProduction()) return;
        String session = System.getenv("HPSLIB_RUNNER_DIR");
        if (session == null || session.isBlank()) return;
        event.enqueueWork(() -> {
            Thread watcher = new Thread(() -> listen(session), "HPSlib-Runner-Reload");
            watcher.setDaemon(true);
            watcher.start();
        });
    }

    private static void listen(String session) {
        try {
            Path root = Path.of(session);
            if (!root.isAbsolute() || root.getParent() == null || root.getParent().getFileName() == null
                    || !root.getParent().getFileName().toString().equals(".hpslib-reload")
                    || !root.getFileName().toString().matches("[a-f0-9]{32}") || !Files.isDirectory(root)) return;
            try (var watcher = root.getFileSystem().newWatchService()) {
                root.register(watcher, StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_DELETE);
                Path ready = Files.createFile(root.resolve("ready"));
                Hpslib.LOGGER.info("Gradle Runner reload bridge ready");
                try {
                    while (true) {
                        var key = watcher.take();
                        boolean scan = false;
                        for (var event : key.pollEvents()) {
                            if (event.kind() == StandardWatchEventKinds.OVERFLOW) scan = true;
                            if (event.kind() == StandardWatchEventKinds.ENTRY_CREATE
                                    && event.context().toString().endsWith(".request")) scan = true;
                        }
                        if (!key.reset() || !Files.exists(ready)) return;
                        if (!scan) continue;
                        // 仅在有新请求或系统合并事件时读目录。游戏主线程不轮询文件。
                        try (var entries = Files.newDirectoryStream(root, "*.request")) {
                            for (Path file : entries) handle(file);
                        }
                    }
                } finally {
                    Files.deleteIfExists(ready);
                }
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException ex) {
            Hpslib.LOGGER.warn("Gradle Runner reload bridge stopped", ex);
        }
    }

    private static void handle(Path request) throws InterruptedException {
        String name = request.getFileName().toString();
        if (!name.matches("(assets|data)-[a-f0-9]{32}\\.request")) return;
        String id = name.substring(0, name.length() - ".request".length());
        try {
            if (!Files.deleteIfExists(request)) return;
            String status = reload(id.startsWith("assets-"));
            Path tmp = request.resolveSibling(id + ".tmp");
            Files.writeString(tmp, status);
            Files.move(tmp, request.resolveSibling(id + ".result"));
        } catch (IOException ex) {
            Hpslib.LOGGER.warn("Failed to process Gradle Runner signal {}", id, ex);
        }
    }

    private static String reload(boolean assets) throws InterruptedException {
        CompletableFuture<String> reply = new CompletableFuture<>();
        try {
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                if (reply.isDone()) return;
                try {
                    if (assets) {
                        mc.reloadResourcePacks().whenComplete((unused, error) -> finish(reply, error));
                        return;
                    }
                    MinecraftServer server = mc.getSingleplayerServer();
                    if (server == null || mc.level == null || !server.isRunning()) {
                        reply.complete("no_world");
                        return;
                    }
                    server.execute(() -> reloadData(server, reply));
                } catch (RuntimeException ex) {
                    reply.completeExceptionally(ex);
                }
            });
            // 只让监听线程等回执，渲染线程与内置服务器仍然可以推进重载。
            return reply.get(120, TimeUnit.SECONDS);
        } catch (TimeoutException ex) {
            reply.cancel(false);
            Hpslib.LOGGER.warn("Timed out waiting for Gradle Runner reload, assets={}", assets);
            return "timeout";
        } catch (ExecutionException | RuntimeException ex) {
            Hpslib.LOGGER.warn("Gradle Runner reload failed, assets={}", assets, ex);
            return "failed";
        }
    }

    private static void reloadData(MinecraftServer server, CompletableFuture<String> reply) {
        if (reply.isDone()) return;
        try {
            if (!server.isRunning()) {
                reply.complete("no_world");
                return;
            }
            // 沿用重载命令的发现顺序，包含新加入的数据包并尊重手动禁用的包。
            var packs = server.getPackRepository();
            var current = packs.getSelectedIds();
            packs.reload();
            var selected = new ArrayList<>(current);
            var disabled = server.getWorldData().getDataConfiguration().dataPacks().getDisabled();
            for (String pack : packs.getAvailableIds()) {
                if (!disabled.contains(pack) && !selected.contains(pack)) selected.add(pack);
            }
            ResourcePackLoader.reorderNewlyDiscoveredPacks(selected, current, packs);
            server.reloadResources(selected).whenComplete((unused, error) -> finish(reply, error));
        } catch (RuntimeException ex) {
            reply.completeExceptionally(ex);
        }
    }

    private static void finish(CompletableFuture<String> reply, Throwable error) {
        if (error == null) reply.complete("ok");
        else reply.completeExceptionally(error);
    }
}
