package com.iafenvoy.causality.network;

import com.iafenvoy.causality.network.payload.ReadingS2CPayload;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.MainThreadPayloadHandler;

@EventBusSubscriber(Dist.CLIENT)
public final class ClientNetworkManager {
    @SubscribeEvent
    public static void registerHandlers(RegisterClientPayloadHandlersEvent event) {
        event.register(ReadingS2CPayload.TYPE, new MainThreadPayloadHandler<>(ClientNetworkHandler::onReading));
    }
}
