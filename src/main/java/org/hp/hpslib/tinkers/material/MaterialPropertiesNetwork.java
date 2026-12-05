package org.hp.hpslib.tinkers.material;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import org.hp.hpslib.Hpslib;

import java.util.Map;

/** 服务端向客户端同步材料三围与部件公式的网络通道，对未安装 HPSlib 的对端保持可选握手兼容。 */
public final class MaterialPropertiesNetwork {
    private static final String VERSION = "1";
    private static final int MAX_JSON = 1 << 20;
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(Hpslib.MOD_ID, "material_properties"),
            () -> VERSION,
            NetworkRegistry.acceptMissingOr(VERSION),
            NetworkRegistry.acceptMissingOr(VERSION));

    private MaterialPropertiesNetwork() {
    }

    /** 注册同步数据包并监听数据包重载与玩家进服同步事件。 */
    public static void register() {
        CHANNEL.messageBuilder(SyncPacket.class, 0, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncPacket::encode)
                .decoder(SyncPacket::decode)
                .consumerMainThread((packet, context) -> HpsMaterialProperties.acceptSync(packet.properties(), packet.partFormulas()))
                .add();
        MinecraftForge.EVENT_BUS.addListener(MaterialPropertiesNetwork::onDatapackSync);
    }

    /** 在数据包同步时仅向支持本频道的客户端推送材料三围与部件公式。 */
    private static void onDatapackSync(OnDatapackSyncEvent event) {
        SyncPacket packet = new SyncPacket(HpsMaterialProperties.getRawProperties(), HpsMaterialProperties.getRawPartFormulas());
        if (event.getPlayer() == null) {
            for (ServerPlayer player : event.getPlayerList().getPlayers()) {
                sendIfPresent(player, packet);
            }
        } else {
            sendIfPresent(event.getPlayer(), packet);
        }
    }

    /** 仅当目标玩家客户端存在本频道时发送同步数据包。 */
    private static void sendIfPresent(ServerPlayer player, SyncPacket packet) {
        if (player.connection != null && CHANNEL.isRemotePresent(player.connection.connection)) {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
        }
    }

    /** 携带原始材料三围与部件公式 JSON 的下行同步数据包。 */
    public record SyncPacket(Map<ResourceLocation, JsonObject> properties, Map<ResourceLocation, JsonObject> partFormulas) {
        private void encode(FriendlyByteBuf buffer) {
            write(buffer, this.properties);
            write(buffer, this.partFormulas);
        }

        private static SyncPacket decode(FriendlyByteBuf buffer) {
            return new SyncPacket(read(buffer), read(buffer));
        }

        private static void write(FriendlyByteBuf buffer, Map<ResourceLocation, JsonObject> map) {
            buffer.writeMap(map, FriendlyByteBuf::writeResourceLocation, (buf, json) -> buf.writeUtf(json.toString(), MAX_JSON));
        }

        private static Map<ResourceLocation, JsonObject> read(FriendlyByteBuf buffer) {
            return buffer.readMap(FriendlyByteBuf::readResourceLocation, buf -> JsonParser.parseString(buf.readUtf(MAX_JSON)).getAsJsonObject());
        }
    }
}
