package com.velleagle.ctsonnet.net;

import com.jdmmc.kurumamod.car.CarId;
import com.jdmmc.kurumamod.platform.McIds;
import com.velleagle.ctsonnet.CTSonnet;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * CT Sonnet のパケットを、1.20.5 より後のマイクラの形（{@link CustomPacketPayload}）に包んだもの。
 *
 * @param kind   パケットの種類
 * @param packet 中身
 */
public record SonnetPayload<T>(Kind<T> kind, T packet) implements CustomPacketPayload {

    /** パケットの種類。名前・中身の読み書き。 */
    public static final class Kind<T> {

        final Class<T> packet;
        public final CustomPacketPayload.Type<SonnetPayload<T>> type;
        public final StreamCodec<FriendlyByteBuf, SonnetPayload<T>> codec;

        private Kind(String name, Class<T> packet, BiConsumer<T, FriendlyByteBuf> encoder,
                     Function<FriendlyByteBuf, T> decoder) {
            this.packet = packet;
            this.type = new CustomPacketPayload.Type<>(McIds.mc(CarId.of(CTSonnet.MODID, name)));
            this.codec = StreamCodec.of((buf, payload) -> encoder.accept(payload.packet(), buf),
                    buf -> new SonnetPayload<>(this, decoder.apply(buf)));
        }
    }

    /** クライアント → サーバー。 */
    public static final List<Kind<?>> TO_SERVER = List.of(
            new Kind<>("enter_ai", EnterAiPacket.class, EnterAiPacket::encode, EnterAiPacket::decode),
            new Kind<>("remove_ai", RemoveAiPacket.class, (packet, buf) -> {
            }, buf -> new RemoveAiPacket()),
            new Kind<>("design_request", DesignRequestPacket.class, DesignRequestPacket::encode,
                    DesignRequestPacket::decode));

    /** サーバー → クライアント。 */
    public static final List<Kind<?>> TO_CLIENT = List.of(
            new Kind<>("open_design", OpenDesignPacket.class, OpenDesignPacket::encode, OpenDesignPacket::decode),
            new Kind<>("routes", RoutesPacket.class, RoutesPacket::encode, RoutesPacket::decode),
            new Kind<>("gates", GatesPacket.class, GatesPacket::encode, GatesPacket::decode),
            new Kind<>("design_notice", DesignNoticePacket.class, DesignNoticePacket::encode,
                    DesignNoticePacket::decode));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return kind.type;
    }

    static SonnetPayload<?> wrap(List<Kind<?>> kinds, Object packet) {
        for (Kind<?> kind : kinds) {
            if (kind.packet.isInstance(packet)) {
                return wrap(kind, packet);
            }
        }
        throw new IllegalArgumentException("Unknown packet: " + packet);
    }

    private static <T> SonnetPayload<T> wrap(Kind<T> kind, Object packet) {
        return new SonnetPayload<>(kind, kind.packet.cast(packet));
    }
}
