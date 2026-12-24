package com.velleagle.ctsonnet;

import com.velleagle.ctsonnet.client.SonnetClient;
import com.velleagle.ctsonnet.net.SonnetNetwork;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

/** Fabric 1.21.1 のクライアントの入り口。 */
public final class CTSonnetFabricClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        SonnetNetwork.Client.register();
        SonnetClient.init();
        ClientTickEvents.END_CLIENT_TICK.register(client -> SonnetClient.tick());
    }
}
