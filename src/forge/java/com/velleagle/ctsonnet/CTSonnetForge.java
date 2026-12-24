package com.velleagle.ctsonnet;

import com.velleagle.ctsonnet.client.SonnetClient;
import com.velleagle.ctsonnet.net.SonnetNetwork;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderNameTagEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.server.ServerLifecycleHooks;

/** Forge 1.20.1 の入り口。Forge のイベントを受けて、共通の {@link CTSonnet} と {@link SonnetClient} へ渡す。 */
@Mod(CTSonnet.MODID)
public final class CTSonnetForge {

    public CTSonnetForge() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, CTSonnetConfig.SPEC);
        SonnetNetwork.register();
        // 設定画面はクライアントだけ（専用サーバーでは画面のクラスを読まない）
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> Client::init);
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(this::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(this::onEntityJoin);
        MinecraftForge.EVENT_BUS.addListener(this::onLogout);
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        CTSonnet.registerCommands(event.getDispatcher());
    }

    private void onServerTick(TickEvent.ServerTickEvent event) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (event.phase == TickEvent.Phase.START && server != null) {
            CTSonnet.serverTick(server);
        }
    }

    private void onServerStopping(ServerStoppingEvent event) {
        CTSonnet.serverStopping(event.getServer());
    }

    private void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        CTSonnet.playerLeft(event.getEntity().getUUID());
    }

    /** 保存から読み込まれた、主のいない AI の車（前回落ちたときの残り）は出さない。 */
    private void onEntityJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && CTSonnet.isStray(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** クライアントだけの受け口。 */
    private static final class Client {

        static void init() {
            SonnetClient.init();
            MinecraftForge.EVENT_BUS.addListener(Client::onClientTick);
            MinecraftForge.EVENT_BUS.addListener(Client::onNameTag);
        }

        private static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase == TickEvent.Phase.END) {
                SonnetClient.tick();
            }
        }

        private static void onNameTag(RenderNameTagEvent event) {
            if (SonnetClient.hidesName(event.getEntity())) {
                event.setResult(Event.Result.DENY);
            }
        }
    }
}
