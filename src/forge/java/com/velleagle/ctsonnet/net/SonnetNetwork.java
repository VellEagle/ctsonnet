package com.velleagle.ctsonnet.net;

import com.velleagle.ctsonnet.CTSonnet;
import com.velleagle.ctsonnet.client.DesignClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * CT Sonnet のパケットの登録と送り口（Forge 1.20.1 版）。NeoForge 版・Fabric 版にも、同じ名前・同じメソッドの
 * このクラスがある（{@code versions/}）。頼みごとの中身の処理は {@link ServerRequests}。
 */
public final class SonnetNetwork {

    /** 中身の形を変えたら上げる。揃っていない同士は、接続のときに弾かれる。 */
    private static final String PROTOCOL_VERSION = "2";

    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(CTSonnet.MODID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals);

    private SonnetNetwork() {
    }

    /** 登録。MOD の読み込みのときに 1 度だけ呼ぶ。番号の並びは変えないこと。 */
    public static void register() {
        int id = 0;
        toServer(id++, EnterAiPacket.class, EnterAiPacket::encode, EnterAiPacket::decode);
        toServer(id++, RemoveAiPacket.class, (packet, buf) -> {
        }, buf -> new RemoveAiPacket());
        toServer(id++, DesignRequestPacket.class, DesignRequestPacket::encode, DesignRequestPacket::decode);
        toClient(id++, OpenDesignPacket.class, OpenDesignPacket::encode, OpenDesignPacket::decode);
        toClient(id++, RoutesPacket.class, RoutesPacket::encode, RoutesPacket::decode);
        toClient(id++, GatesPacket.class, GatesPacket::encode, GatesPacket::decode);
        toClient(id++, DesignNoticePacket.class, DesignNoticePacket::encode, DesignNoticePacket::decode);
    }

    private static <M> void toServer(int id, Class<M> type, BiConsumer<M, FriendlyByteBuf> encoder,
                                     Function<FriendlyByteBuf, M> decoder) {
        CHANNEL.messageBuilder(type, id, NetworkDirection.PLAY_TO_SERVER)
                .encoder(encoder)
                .decoder(decoder)
                .consumerMainThread((packet, ctx) -> {
                    ServerPlayer player = ctx.get().getSender();
                    if (player != null) {
                        ServerRequests.handle(player, packet);
                    }
                    ctx.get().setPacketHandled(true);
                })
                .add();
    }

    private static <M> void toClient(int id, Class<M> type, BiConsumer<M, FriendlyByteBuf> encoder,
                                     Function<FriendlyByteBuf, M> decoder) {
        CHANNEL.messageBuilder(type, id, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(encoder)
                .decoder(decoder)
                .consumerMainThread((packet, ctx) -> {
                    // 専用サーバーでは、画面のクラスを読まない
                    DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> DesignClient.receive(packet));
                    ctx.get().setPacketHandled(true);
                })
                .add();
    }

    public static void toPlayer(ServerPlayer player, Object packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    /** クライアントから呼ぶ。 */
    public static void toServer(Object packet) {
        CHANNEL.sendToServer(packet);
    }
}
