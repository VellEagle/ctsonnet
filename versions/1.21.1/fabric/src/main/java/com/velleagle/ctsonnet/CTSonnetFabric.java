package com.velleagle.ctsonnet;

import com.velleagle.ctsonnet.net.SonnetNetwork;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;

/** Fabric 1.21.1 の入り口。Fabric API のイベントを受けて、共通の {@link CTSonnet} へ渡す。 */
public final class CTSonnetFabric implements ModInitializer {

    @Override
    public void onInitialize() {
        CTSonnetConfig.load(FabricLoader.getInstance().getConfigDir());
        SonnetNetwork.register();
        CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) ->
                CTSonnet.registerCommands(dispatcher));
        ServerTickEvents.START_SERVER_TICK.register(CTSonnet::serverTick);
        ServerLifecycleEvents.SERVER_STOPPING.register(CTSonnet::serverStopping);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                CTSonnet.playerLeft(handler.getPlayer().getUUID()));
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> CTSonnet.entityLoaded(entity));
    }
}
