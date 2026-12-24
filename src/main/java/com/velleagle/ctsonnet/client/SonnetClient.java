package com.velleagle.ctsonnet.client;

import com.jdmmc.kurumamod.car.CarId;
import com.jdmmc.kurumamod.client.race.RaceLobby;
import com.jdmmc.kurumamod.client.ui.UiGraphics;
import com.jdmmc.kurumamod.entity.CarEntity;
import com.jdmmc.kurumamod.network.RaceLobbyPacket;
import com.jdmmc.kurumamod.platform.McIds;
import com.jdmmc.kurumamod.render.CarIcons;
import com.velleagle.ctsonnet.CTSonnetConfig;
import com.velleagle.ctsonnet.net.DesignRequestPacket;
import com.velleagle.ctsonnet.net.EnterAiPacket;
import com.velleagle.ctsonnet.net.RemoveAiPacket;
import com.velleagle.ctsonnet.net.SonnetNetwork;
import com.velleagle.ctsonnet.platform.Mc;
import com.velleagle.ctsonnet.race.CarStacks;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * クライアントだけで動く部分。設定画面と Minecraft のつなぎと、「レースを開いたら自動で参加」。
 */
public final class SonnetClient implements SetupBridge {

    private static final SonnetClient INSTANCE = new SonnetClient();

    /** 車と色ごとのアイテム（絵を引く鍵）。毎フレーム作らないように覚えておく。 */
    private final Map<String, ItemStack> stacks = new HashMap<>();
    /** 前のティックで、自分の主催するレースが受付中だったか。 */
    private boolean wasOpen;

    private SonnetClient() {
    }

    /** MOD の読み込みのときに 1 度だけ呼ぶ（クライアントだけ）。 */
    public static void init() {
        SetupBridge.set(INSTANCE);
    }

    /** クライアントのティックの終わりに呼ぶ。 */
    public static void tick() {
        INSTANCE.watchLobby();
    }

    /** AI の車の名前は、近くにいるときだけ出す（遠くの車にまで出ていると、景色の中で浮いて見える）。隠すなら true。 */
    public static boolean hidesName(Entity entity) {
        // 名前の付いた車は AI の車だけ（Kuruma は車に名前を付けない）
        if (!(entity instanceof CarEntity car) || !car.isCustomNameVisible()) {
            return false;
        }
        // 自分から車までの距離で見る。観戦で誰かの視点になっていれば、その人から
        Entity viewer = Minecraft.getInstance().getCameraEntity();
        double distance = CTSonnetConfig.NAME_DISTANCE.get();
        return viewer != null && viewer.distanceToSqr(car) > distance * distance;
    }

    /** 自分の主催するレースの受付が始まったら、前に選んだメンバーを自動で参加させる（設定しているときだけ）。 */
    private void watchLobby() {
        RaceLobbyPacket lobby = RaceLobby.lobby();
        boolean open = lobby != null && lobby.isHost() && lobby.phase() == RaceLobbyPacket.Phase.OPEN;
        if (open && !wasOpen) {
            Lineup lineup = Lineup.get();
            if (lineup.autoEnter && !lineup.slots.isEmpty()) {
                enter(List.copyOf(lineup.slots), lineup.strength);
            }
        }
        wasOpen = open;
    }

    @Override
    public void enter(List<Lineup.Slot> slots, double strength) {
        List<EnterAiPacket.Car> cars = slots.stream()
                .map(slot -> new EnterAiPacket.Car(slot.car(), slot.paint())).toList();
        SonnetNetwork.toServer(new EnterAiPacket(cars, strength));
    }

    @Override
    public void removeAll() {
        SonnetNetwork.toServer(new RemoveAiPacket());
    }

    @Override
    public void searchRoutes(String course, List<double[]> through, boolean rescan) {
        design(rescan ? DesignRequestPacket.Action.RESCAN : DesignRequestPacket.Action.SEARCH, course, 0, 0, through);
    }

    @Override
    public void changeCount(String course, int index, int count) {
        design(DesignRequestPacket.Action.COUNT, course, index, count, List.of());
    }

    @Override
    public void applyRoute(String course, int index) {
        design(DesignRequestPacket.Action.APPLY, course, index, 0, List.of());
    }

    @Override
    public void clearCheckpoints(String course) {
        design(DesignRequestPacket.Action.CLEAR, course, 0, 0, List.of());
    }

    @Override
    public void closeDesigner() {
        // ワールドから抜けるときに閉じた場合は、もう送る相手がいない
        if (Minecraft.getInstance().getConnection() != null) {
            design(DesignRequestPacket.Action.CLOSE, "", 0, 0, List.of());
        }
    }

    private static void design(DesignRequestPacket.Action action, String course, int index, int count,
                               List<double[]> through) {
        SonnetNetwork.toServer(new DesignRequestPacket(action, course, index, count, through));
    }

    @Override
    public void drawCar(UiGraphics graphics, String car, String paint, int x, int y, int size) {
        CarId id = CarId.parse(car);
        if (id == null) {
            return;
        }
        ItemStack stack = stacks.computeIfAbsent(car + "|" + paint, key -> CarStacks.painted(id, paint));
        // Kuruma が車のモデルから作るアイコン（色つき）。初めて出す車は、次のフレームに用意される
        var icon = CarIcons.iconFor(stack);
        if (icon == null) {
            return;
        }
        Mc.blend(true);
        graphics.blit(McIds.of(icon), x, y, size, size, 0.0F, 0.0F, 16, 16, 16, 16);
        Mc.blend(false);
    }
}
