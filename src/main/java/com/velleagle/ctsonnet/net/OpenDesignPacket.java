package com.velleagle.ctsonnet.net;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/** サーバー → クライアント: チェックポイントの画面を開く（{@code /ctsonnet checkpoints}）。 */
public record OpenDesignPacket(List<String> courses) {

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(courses.size());
        for (String course : courses) {
            buf.writeUtf(course, 256);
        }
    }

    public static OpenDesignPacket decode(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        List<String> courses = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            courses.add(buf.readUtf(256));
        }
        return new OpenDesignPacket(courses);
    }
}
