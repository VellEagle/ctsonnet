package com.velleagle.ctsonnet.client;

import com.jdmmc.kurumamod.client.race.RaceClient;
import com.velleagle.ctsonnet.net.DesignNoticePacket;
import com.velleagle.ctsonnet.net.GatesPacket;
import com.velleagle.ctsonnet.net.OpenDesignPacket;
import com.velleagle.ctsonnet.net.RoutesPacket;

/** サーバーから届いた知らせを、チェックポイントの画面に渡す（クライアントだけ）。 */
public final class DesignClient {

    private DesignClient() {
    }

    public static void receive(Object packet) {
        if (packet instanceof OpenDesignPacket open) {
            RaceClient.get().setScreen(new CheckpointScreen(open.courses(), null));
            return;
        }
        if (!(RaceClient.get().raceScreen() instanceof CheckpointScreen screen)) {
            // もう閉じている
            return;
        }
        if (packet instanceof RoutesPacket found) {
            screen.accept(found.routes());
        } else if (packet instanceof GatesPacket changed) {
            screen.accept(changed.index(), changed.gates());
        } else if (packet instanceof DesignNoticePacket notice) {
            screen.accept(notice.message().getString(), notice.error());
        }
    }
}
