package com.velleagle.ctsonnet.net;

import com.velleagle.ctsonnet.client.DesignClient;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

/**
 * CT Sonnet のパケットの登録と送り口（Fabric 26.3 版）。Forge 版・NeoForge 版にも、同じ名前・同じメソッドの
 * このクラスがある。頼みごとの中身の処理は {@link ServerRequests}。
 */
public final class SonnetNetwork {

    private SonnetNetwork() {
    }

    /** 両側で 1 度だけ呼ぶ。種類の登録と、サーバーでの受け口（Fabric API の受け口はメインスレッドで走る）。 */
    public static void register() {
        SonnetPayload.TO_SERVER.forEach(SonnetNetwork::toServer);
        SonnetPayload.TO_CLIENT.forEach(SonnetNetwork::toClient);
    }

    private static <T> void toServer(SonnetPayload.Kind<T> kind) {
        PayloadTypeRegistry.serverboundPlay().register(kind.type, kind.codec);
        ServerPlayNetworking.registerGlobalReceiver(kind.type,
                (payload, context) -> ServerRequests.handle(context.player(), payload.packet()));
    }

    private static <T> void toClient(SonnetPayload.Kind<T> kind) {
        PayloadTypeRegistry.clientboundPlay().register(kind.type, kind.codec);
    }

    public static void toPlayer(ServerPlayer player, Object packet) {
        ServerPlayNetworking.send(player, SonnetPayload.wrap(SonnetPayload.TO_CLIENT, packet));
    }

    /** クライアントから呼ぶ。 */
    public static void toServer(Object packet) {
        Client.send(packet);
    }

    /** クライアントだけのクラスに触る部分。専用サーバーでは読まれない。 */
    public static final class Client {

        private Client() {
        }

        /** クライアントで 1 度だけ呼ぶ。 */
        public static void register() {
            SonnetPayload.TO_CLIENT.forEach(Client::receive);
        }

        private static <T> void receive(SonnetPayload.Kind<T> kind) {
            ClientPlayNetworking.registerGlobalReceiver(kind.type,
                    (payload, context) -> DesignClient.receive(payload.packet()));
        }

        static void send(Object packet) {
            ClientPlayNetworking.send(SonnetPayload.wrap(SonnetPayload.TO_SERVER, packet));
        }
    }
}
