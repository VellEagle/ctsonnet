package com.velleagle.ctsonnet.net;

import com.velleagle.ctsonnet.client.DesignClient;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * CT Sonnet のパケットの登録と送り口（NeoForge 26.3 版）。Forge 版・Fabric 版にも、同じ名前・同じメソッドの
 * このクラスがある。頼みごとの中身の処理は {@link ServerRequests}。
 */
public final class SonnetNetwork {

    /** 中身の形を変えたら上げる。揃っていない同士は、接続のときに弾かれる。 */
    private static final String PROTOCOL_VERSION = "2";

    private SonnetNetwork() {
    }

    /** MOD イベントバスの {@link RegisterPayloadHandlersEvent} で呼ぶ。処理はメインスレッドで走る。 */
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        SonnetPayload.TO_SERVER.forEach(kind -> toServer(registrar, kind));
        SonnetPayload.TO_CLIENT.forEach(kind -> toClient(registrar, kind));
    }

    private static <T> void toServer(PayloadRegistrar registrar, SonnetPayload.Kind<T> kind) {
        registrar.playToServer(kind.type, kind.codec, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                ServerRequests.handle(player, payload.packet());
            }
        });
    }

    private static <T> void toClient(PayloadRegistrar registrar, SonnetPayload.Kind<T> kind) {
        // 画面のクラスは、クライアントで届いたときに初めて読まれる
        registrar.playToClient(kind.type, kind.codec, (payload, context) -> DesignClient.receive(payload.packet()));
    }

    public static void toPlayer(ServerPlayer player, Object packet) {
        PacketDistributor.sendToPlayer(player, SonnetPayload.wrap(SonnetPayload.TO_CLIENT, packet));
    }

    /** クライアントから呼ぶ。 */
    public static void toServer(Object packet) {
        ClientPacketDistributor.sendToServer(SonnetPayload.wrap(SonnetPayload.TO_SERVER, packet));
    }
}
