package com.velleagle.ctsonnet.net;

import com.velleagle.ctsonnet.race.AiManager;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * クライアント → サーバー: 設定画面の出走リストを、受付中のレースへエントリーさせる。
 *
 * @param cars     グリッドの前から順に、車種と色
 * @param strength 強さ（0〜1）
 */
public record EnterAiPacket(List<Car> cars, double strength) {

    /** 1 台。{@code paint} は塗装の id（空なら新車の色）。 */
    public record Car(String car, String paint) {
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(cars.size());
        for (Car car : cars) {
            buf.writeUtf(car.car(), 256);
            buf.writeUtf(car.paint(), 64);
        }
        buf.writeDouble(strength);
    }

    public static EnterAiPacket decode(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > AiManager.MAX_RACE_AIS) {
            throw new IllegalArgumentException("Too many AI cars: " + count);
        }
        List<Car> cars = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            cars.add(new Car(buf.readUtf(256), buf.readUtf(64)));
        }
        return new EnterAiPacket(cars, buf.readDouble());
    }
}
