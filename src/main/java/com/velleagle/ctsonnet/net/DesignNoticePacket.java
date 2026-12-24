package com.velleagle.ctsonnet.net;

import com.velleagle.ctsonnet.platform.Mc;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;

/** サーバー → クライアント: チェックポイントの画面に出すお知らせ（{@code error} なら、うまくいかなかった）。 */
public record DesignNoticePacket(Component message, boolean error) {

    public void encode(FriendlyByteBuf buf) {
        Mc.writeText(buf, message);
        buf.writeBoolean(error);
    }

    public static DesignNoticePacket decode(FriendlyByteBuf buf) {
        return new DesignNoticePacket(Mc.readText(buf), buf.readBoolean());
    }
}
