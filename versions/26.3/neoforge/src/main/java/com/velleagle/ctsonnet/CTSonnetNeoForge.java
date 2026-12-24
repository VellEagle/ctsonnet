package com.velleagle.ctsonnet;

import com.velleagle.ctsonnet.client.SonnetClient;
import com.velleagle.ctsonnet.net.SonnetNetwork;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** NeoForge 26.3 の入り口。NeoForge のイベントを受けて、共通の {@link CTSonnet} と {@link SonnetClient} へ渡す。 */
@Mod(CTSonnet.MODID)
public final class CTSonnetNeoForge {

    public CTSonnetNeoForge(IEventBus modBus) {
        CTSonnetConfig.load(FMLPaths.CONFIGDIR.get());
        modBus.addListener(SonnetNetwork::register);
        IEventBus bus = NeoForge.EVENT_BUS;
        bus.addListener((RegisterCommandsEvent event) -> CTSonnet.registerCommands(event.getDispatcher()));
        bus.addListener((ServerTickEvent.Pre event) -> CTSonnet.serverTick(event.getServer()));
        bus.addListener((ServerStoppingEvent event) -> CTSonnet.serverStopping(event.getServer()));
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> CTSonnet.playerLeft(event.getEntity().getUUID()));
        bus.addListener((EntityJoinLevelEvent event) -> {
            if (!event.getLevel().isClientSide()) {
                CTSonnet.entityLoaded(event.getEntity());
            }
        });
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            // 専用サーバーでは、画面のクラスを読まない
            Client.init(bus);
        }
    }

    /** クライアントだけの受け口。 */
    private static final class Client {

        static void init(IEventBus bus) {
            SonnetClient.init();
            bus.addListener((ClientTickEvent.Post event) -> SonnetClient.tick());
        }
    }
}
