package com.velleagle.ctsonnet.net;

import com.velleagle.ctsonnet.ai.Gate;
import net.minecraft.network.FriendlyByteBuf;

import java.util.List;

/** サーバー → クライアント: 数を変えたあとの、ルート {@code index} のチェックポイント。 */
public record GatesPacket(int index, List<Gate> gates) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(index);
        RoutesPacket.writeGates(buf, gates);
    }

    public static GatesPacket decode(FriendlyByteBuf buf) {
        return new GatesPacket(buf.readVarInt(), RoutesPacket.readGates(buf));
    }
}
