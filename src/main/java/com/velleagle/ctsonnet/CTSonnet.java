package com.velleagle.ctsonnet;

import com.jdmmc.kurumamod.entity.CarEntity;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.logging.LogUtils;
import com.velleagle.ctsonnet.command.SonnetCommands;
import com.velleagle.ctsonnet.platform.Mc;
import com.velleagle.ctsonnet.race.AiManager;
import com.velleagle.ctsonnet.race.CourseDesigner;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * CT Sonnet — Kuruma Mod 用の AI ドライバー。
 *
 * <p>Craft Turismo（CT）のための、ルールベースの AI。コースのライン（ゲート）と路面のブロックから
 * レーシングラインを自動で作り、Kuruma の物理そのままで車を走らせる。</p>
 *
 * <p>ここは、どのマイクラの版・どのローダーでも同じ部分。ローダーごとの入り口（Forge 1.20.1 は
 * {@code src/forge}、NeoForge・Fabric は {@code versions/}）が、それぞれの場面でここのメソッドを呼ぶ。</p>
 */
public final class CTSonnet {

    public static final String MODID = "ctsonnet";
    public static final Logger LOGGER = LogUtils.getLogger();

    /** 保存から読み込まれた、主のいない AI の車。次のティックで片付ける。 */
    private static final List<Entity> STRAYS = new ArrayList<>();

    private CTSonnet() {
    }

    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        SonnetCommands.register(dispatcher);
    }

    /** ティックの頭で呼ぶ。ここで操作を決めておくと、続く車のティックがその操作で物理を解く。 */
    public static void serverTick(MinecraftServer server) {
        if (!STRAYS.isEmpty()) {
            List<Entity> strays = List.copyOf(STRAYS);
            STRAYS.clear();
            strays.forEach(Entity::discard);
        }
        AiManager.tick(server);
    }

    public static void serverStopping(MinecraftServer server) {
        STRAYS.clear();
        CourseDesigner.clear();
        AiManager.shutdown(server);
    }

    public static void playerLeft(UUID player) {
        CourseDesigner.forget(player);
    }

    /** 前回落ちたときなどに残った、主のいない AI の車か。 */
    public static boolean isStray(Entity entity) {
        return entity instanceof CarEntity && Mc.isMarkedAi(entity) && !AiManager.isManaged(entity.getUUID());
    }

    /** サーバーのワールドに実体が現れた。主のいない AI の車なら片付ける。 */
    public static void entityLoaded(Entity entity) {
        if (isStray(entity)) {
            STRAYS.add(entity);
        }
    }
}
