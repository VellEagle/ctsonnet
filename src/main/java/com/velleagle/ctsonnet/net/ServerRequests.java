package com.velleagle.ctsonnet.net;

import com.jdmmc.kurumamod.car.CarId;
import com.jdmmc.kurumamod.car.CarTypes;
import com.velleagle.ctsonnet.CTSonnet;
import com.velleagle.ctsonnet.CTSonnetConfig;
import com.velleagle.ctsonnet.ai.RoadGraph;
import com.velleagle.ctsonnet.platform.Mc;
import com.velleagle.ctsonnet.race.AiManager;
import com.velleagle.ctsonnet.race.CarStacks;
import com.velleagle.ctsonnet.race.CourseDesigner;
import com.velleagle.ctsonnet.race.KurumaLink;
import com.velleagle.ctsonnet.race.TrackStore;
import com.velleagle.ctsonnet.world.CourseEditor;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * AI の設定画面とチェックポイントの画面から届いた頼みごとを、サーバーで処理する。
 *
 * <p>どれもサーバーのスレッドで呼ぶこと。届け方（パケットの登録と送り口）はローダーごとの {@link SonnetNetwork} にある。</p>
 */
public final class ServerRequests {

    private ServerRequests() {
    }

    /** 届いた頼みごとを、種類ごとの処理へ渡す。 */
    public static void handle(ServerPlayer player, Object packet) {
        if (packet instanceof EnterAiPacket enter) {
            enter(player, enter);
        } else if (packet instanceof RemoveAiPacket) {
            remove(player);
        } else if (packet instanceof DesignRequestPacket design) {
            design(player, design);
        }
    }

    // ------------------------------------------------------------------
    // チェックポイントの画面
    // ------------------------------------------------------------------

    /** チェックポイントの画面を開かせる。 */
    public static void openDesigner(ServerPlayer player, List<String> courses) {
        SonnetNetwork.toPlayer(player, new OpenDesignPacket(courses));
    }

    private static void design(ServerPlayer player, DesignRequestPacket packet) {
        UUID who = player.getUUID();
        if (packet.action() == DesignRequestPacket.Action.CLOSE) {
            CourseDesigner.forget(who);
            return;
        }
        // コースを作るのは Kuruma と同じく OP だけ
        if (!Mc.isOp(player)) {
            notice(player, Component.translatable("ctsonnet.design.not_op"), true);
            return;
        }
        ServerLevel level = Mc.level(player);
        String course = packet.course();
        Consumer<RoadGraph.BuildException> failed =
                e -> notice(player, Component.translatable(e.key, e.args), true);
        try {
            switch (packet.action()) {
                case SEARCH, RESCAN -> CourseDesigner.search(who, level, course, packet.through(),
                        packet.action() == DesignRequestPacket.Action.RESCAN,
                        routes -> SonnetNetwork.toPlayer(player, new RoutesPacket(routes)), failed);
                case COUNT -> CourseDesigner.count(who, packet.index(), packet.count(),
                        gates -> SonnetNetwork.toPlayer(player, new GatesPacket(packet.index(), gates)), failed);
                case APPLY -> {
                    TrackStore.Checkpoints made = CourseDesigner.apply(who, level, course, packet.index());
                    notice(player, Component.translatable("ctsonnet.checkpoints.placed", course, made.count(),
                            Math.round(made.track().track().length())), false);
                    AiManager.showLine(player, course, 60);
                }
                case CLEAR -> {
                    CourseEditor.replaceCheckpoints(level, course, List.of());
                    notice(player, Component.translatable("ctsonnet.checkpoints.cleared", course), false);
                }
                default -> {
                }
            }
        } catch (RoadGraph.BuildException e) {
            failed.accept(e);
        } catch (RuntimeException e) {
            CTSonnet.LOGGER.error("CT Sonnet: could not edit the course", e);
            notice(player, Component.translatable("ctsonnet.error.unexpected", String.valueOf(e)), true);
        }
    }

    private static void notice(ServerPlayer player, Component message, boolean error) {
        SonnetNetwork.toPlayer(player, new DesignNoticePacket(message, error));
    }

    // ------------------------------------------------------------------
    // AI の設定画面
    // ------------------------------------------------------------------

    /** レースの主催者（設定で許しているとき）か、OP か。 */
    private static boolean allowed(ServerPlayer player) {
        return Mc.isOp(player)
                || CTSonnetConfig.HOST_CAN_ADD_AI.get() && KurumaLink.canManage(player);
    }

    private static void enter(ServerPlayer player, EnterAiPacket packet) {
        if (!allowed(player)) {
            fail(player, Component.translatable("ctsonnet.race.not_host"));
            return;
        }
        ServerLevel level = Mc.level(player);
        if (KurumaLink.openCourse(level) == null) {
            fail(player, Component.translatable("ctsonnet.race.no_open_race"));
            return;
        }
        List<ItemStack> cars = new ArrayList<>();
        for (EnterAiPacket.Car car : packet.cars()) {
            CarId id = CarId.parse(car.car());
            // サーバーに無い車種は飛ばす（カーパックが手元にだけ入っている、など）
            if (id != null && CarTypes.has(id)) {
                cars.add(CarStacks.painted(id, car.paint()));
            }
        }
        double strength = Double.isFinite(packet.strength()) ? Math.max(0.0, Math.min(1.0, packet.strength())) : 0.8;
        try {
            // 前に出した AI とは入れ替える（押すたびに増えていかないように）
            AiManager.removeRaceAis(level.getServer(), level);
            AiManager.RaceEntry entry = AiManager.joinKurumaRace(level, cars, strength);
            if (entry == null || entry.joined() == 0) {
                fail(player, Component.translatable("ctsonnet.race.none_joined"));
                return;
            }
            Mc.chat(player, Component.translatable("ctsonnet.race.joined", entry.joined(), entry.course()));
        } catch (RoadGraph.BuildException e) {
            fail(player, Component.translatable(e.key, e.args));
        } catch (RuntimeException e) {
            CTSonnet.LOGGER.error("CT Sonnet: could not enter the AI drivers", e);
            fail(player, Component.translatable("ctsonnet.error.unexpected", String.valueOf(e)));
        }
    }

    private static void remove(ServerPlayer player) {
        if (allowed(player)) {
            ServerLevel level = Mc.level(player);
            int count = AiManager.removeRaceAis(level.getServer(), level);
            Mc.overlay(player, Component.translatable("ctsonnet.removed", count));
        } else {
            fail(player, Component.translatable("ctsonnet.race.not_host"));
        }
    }

    /** うまくいかなかったことを、画面の上（アクションバー）とチャットの両方へ出す。 */
    private static void fail(ServerPlayer player, MutableComponent message) {
        message.withStyle(ChatFormatting.RED);
        Mc.overlay(player, message);
        Mc.chat(player, message);
    }
}
