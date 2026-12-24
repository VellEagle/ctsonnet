package com.velleagle.ctsonnet.client;

import com.jdmmc.kurumamod.client.ui.UiGraphics;

import java.util.List;

/**
 * 設定画面が Minecraft に触る口（サーバーへ送る・車の絵を描く）。中身は {@link SonnetClient} が置く。
 */
public interface SetupBridge {

    /** 受付中のレースに、このメンバーをエントリーさせる（前に出した AI とは入れ替え）。 */
    void enter(List<Lineup.Slot> slots, double strength);

    /** レースに出ている AI を片付ける。 */
    void removeAll();

    /** 車の絵。まだ用意できていなければ何も描かない。 */
    void drawCar(UiGraphics graphics, String car, String paint, int x, int y, int size);

    /** コースのルートを探す。結果は {@link CheckpointScreen} の accept に届く。 */
    void searchRoutes(String course, List<double[]> through, boolean rescan);

    /** ルート index のチェックポイントの数を変える。 */
    void changeCount(String course, int index, int count);

    /** ルート index のチェックポイントを置く。 */
    void applyRoute(String course, int index);

    /** コースのチェックポイントを全部消す。 */
    void clearCheckpoints(String course);

    /** チェックポイントの画面を閉じた。 */
    void closeDesigner();

    final class Holder {
        private static SetupBridge bridge;

        private Holder() {
        }
    }

    static SetupBridge get() {
        return Holder.bridge;
    }

    static void set(SetupBridge bridge) {
        Holder.bridge = bridge;
    }
}
