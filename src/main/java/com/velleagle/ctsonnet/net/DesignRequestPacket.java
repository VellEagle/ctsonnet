package com.velleagle.ctsonnet.net;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * クライアント → サーバー: チェックポイントの画面からの頼みごと。
 *
 * @param course  コースの名前
 * @param index   ルートの番号（{@link Action#COUNT}・{@link Action#APPLY}）
 * @param count   チェックポイントの数（{@link Action#COUNT}）
 * @param through 必ず通ってほしい所 {x, z}（{@link Action#SEARCH}・{@link Action#RESCAN}）
 */
public record DesignRequestPacket(Action action, String course, int index, int count, List<double[]> through) {

    /** 通ってほしい所の数の上限。 */
    public static final int MAX_THROUGH = 8;

    public enum Action {
        /** ルートを探す。 */
        SEARCH,
        /** 路面から読み直して探す。 */
        RESCAN,
        /** チェックポイントの数を変える。 */
        COUNT,
        /** 選んだルートのチェックポイントを置く。 */
        APPLY,
        /** 今あるチェックポイントを全部消す。 */
        CLEAR,
        /** 画面を閉じた。 */
        CLOSE
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(action.ordinal());
        buf.writeUtf(course, 256);
        buf.writeVarInt(index);
        buf.writeVarInt(count);
        buf.writeVarInt(through.size());
        for (double[] point : through) {
            buf.writeDouble(point[0]);
            buf.writeDouble(point[1]);
        }
    }

    public static DesignRequestPacket decode(FriendlyByteBuf buf) {
        int kind = buf.readVarInt();
        if (kind < 0 || kind >= Action.values().length) {
            throw new IllegalArgumentException("Unknown request: " + kind);
        }
        String course = buf.readUtf(256);
        int index = buf.readVarInt();
        int count = buf.readVarInt();
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_THROUGH) {
            throw new IllegalArgumentException("Too many points: " + size);
        }
        List<double[]> through = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            through.add(new double[]{buf.readDouble(), buf.readDouble()});
        }
        return new DesignRequestPacket(Action.values()[kind], course, index, count, through);
    }
}
